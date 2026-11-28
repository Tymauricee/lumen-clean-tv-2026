package app.lumen.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class AppEntry(
    val pkg: String,
    val activity: String,
    val label: String,
    val leanback: Boolean,
) {
    val component: ComponentName get() = ComponentName(pkg, activity)
    /** Stable id, the same text ComponentName.flattenToShortString() gives. */
    val key: String = if (activity.startsWith("$pkg.")) "$pkg/${activity.removePrefix(pkg)}" else "$pkg/$activity"
}

/** Every installed app: TV apps first, phone-style apps added so nothing is lost. */
class AppRepository(private val context: Context) {
    private val pm = context.packageManager

    fun load(): List<AppEntry> {
        val out = LinkedHashMap<String, AppEntry>()
        for (ri in query(Intent.CATEGORY_LEANBACK_LAUNCHER)) add(out, ri, true)
        for (ri in query(Intent.CATEGORY_LAUNCHER)) {
            if (!out.containsKey(ri.activityInfo.packageName)) add(out, ri, false)
        }
        val collator = Collator.getInstance()
        return out.values
            .filter { it.pkg != context.packageName && it.pkg !in HIDDEN }
            .sortedWith(compareBy(collator) { it.label })
    }

    fun launchIntent(e: AppEntry): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(if (e.leanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER)
            .setComponent(e.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    @Suppress("DEPRECATION")
    private fun query(category: String): List<ResolveInfo> =
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)

    private fun add(out: MutableMap<String, AppEntry>, ri: ResolveInfo, leanback: Boolean) {
        val ai = ri.activityInfo
        val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { ai.packageName }
        out[ai.packageName] = AppEntry(ai.packageName, ai.name, label, leanback)
    }

    private companion object {
        /** Internal test entries that are not real apps. */
        val HIDDEN = setOf("com.mediatek.wwtv.webview")
    }
}

/** Ordered favourites, stored by package name so they survive app updates. */
class FavoriteStore(context: Context) {
    private val prefs = context.getSharedPreferences("lumen", Context.MODE_PRIVATE)

    val initialized: Boolean get() = prefs.contains(KEY)

    var packages: List<String>
        get() = prefs.getString(KEY, null)?.split('|')?.filter { it.isNotEmpty() } ?: emptyList()
        set(value) = prefs.edit().putString(KEY, value.joinToString("|")).apply()

    /** Swaps two favourites (used to move one step left or right). */
    fun swap(a: String, b: String) {
        packages = FavoriteList.swap(packages, a, b)
    }

    /** @return true if added, false if removed. */
    fun toggle(pkg: String): Boolean {
        val (list, added) = FavoriteList.toggle(packages, pkg)
        packages = list
        return added
    }

    /** The first start: a sensible row of favourites from what is installed. */
    fun seed(all: List<AppEntry>) {
        if (initialized) return
        packages = FavoriteList.seed(all, PREFERRED, NOT_FAVORITES)
    }

    private companion object {
        const val KEY = "favorites"
        val PREFERRED = listOf(
            "com.google.android.youtube.tv",
            "com.netflix.ninja",
            "com.amazon.amazonvideo.livingroom",
            "com.disney.disneyplus",
            "com.google.android.youtube.tvmusic",
            "com.spotify.tv.android",
            "com.google.android.videos",
            "com.ted.android.tv",
            "com.plexapp.android",
            "org.xbmc.kodi",
        )
        val NOT_FAVORITES = setOf("com.android.tv.settings", "com.android.vending", "com.xgimi.filemanager")
    }
}

/**
 * Loads banners and icons off the main thread and extracts each app's
 * signature colour. The colour tints the card glow and the live background,
 * so YouTube glows red, Prime Video blue, and so on.
 */
class ArtLoader(context: Context) {
    class Art(val drawable: Drawable, val isBanner: Boolean, val color: Int)

    private val pm = context.packageManager
    private val res = context.resources
    private val cache = ConcurrentHashMap<String, Art>()
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun load(e: AppEntry, callback: (Art) -> Unit) {
        cache[e.key]?.let { callback(it); return }
        pool.execute {
            val art = resolve(e)
            cache[e.key] = art
            main.post { callback(art) }
        }
    }

    fun cached(e: AppEntry): Art? = cache[e.key]

    /** Fresh copy for one view, because shared drawables would fight over bounds. */
    fun copy(art: Art): Drawable =
        art.drawable.constantState?.newDrawable(res)?.mutate() ?: art.drawable

    fun invalidate(pkg: String) {
        cache.keys.removeAll { it.startsWith("$pkg/") }
    }

    fun shutdown() {
        pool.shutdownNow()
    }

    private fun resolve(e: AppEntry): Art {
        val banner = runCatching { pm.getActivityBanner(e.component) }.getOrNull()
            ?: runCatching { pm.getApplicationBanner(e.pkg) }.getOrNull()
        if (banner != null) return Art(banner, true, signature(banner, 32, 18))
        val icon = runCatching { pm.getActivityIcon(e.component) }.getOrNull() ?: pm.defaultActivityIcon
        return Art(icon, false, signature(icon, 16, 16))
    }

    /** Average of the saturated pixels: a white logo on a red tile reads as red. */
    private fun signature(d0: Drawable, w: Int, h: Int): Int {
        val d = d0.constantState?.newDrawable(res)?.mutate() ?: return DEFAULT
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        runCatching { d.draw(Canvas(bmp)) }
        var r = 0f; var g = 0f; var b = 0f; var wt = 0f
        val hsv = FloatArray(3)
        for (y in 0 until h) for (x in 0 until w) {
            val c = bmp.getPixel(x, y)
            val a = Color.alpha(c) / 255f
            if (a < .4f) continue
            Color.colorToHSV(c, hsv)
            val weight = a * (.05f + hsv[1] * hsv[1]) * (.2f + hsv[2])
            r += Color.red(c) * weight; g += Color.green(c) * weight; b += Color.blue(c) * weight; wt += weight
        }
        bmp.recycle()
        if (wt == 0f) return DEFAULT
        Color.colorToHSV(Color.rgb((r / wt).toInt(), (g / wt).toInt(), (b / wt).toInt()), hsv)
        if (hsv[1] < .18f) return DEFAULT
        hsv[1] = hsv[1].coerceIn(.45f, .85f)
        hsv[2] = .85f
        return Color.HSVToColor(hsv)
    }

    private companion object {
        const val DEFAULT = 0xFF6A5CFF.toInt()
    }
}

/** The favourite rules on plain lists, apart from the storage (and so testable on their own). */
object FavoriteList {
    fun swap(list: List<String>, a: String, b: String): List<String> {
        val i = list.indexOf(a)
        val j = list.indexOf(b)
        if (i < 0 || j < 0) return list
        return list.toMutableList().apply {
            this[i] = b
            this[j] = a
        }
    }

    /** @return the new list and true if [pkg] was added, false if it was removed. */
    fun toggle(list: List<String>, pkg: String): Pair<List<String>, Boolean> =
        if (pkg in list) list.filter { it != pkg } to false else list + pkg to true

    /** Well-known apps first, then other TV apps, at most seven. */
    fun seed(all: List<AppEntry>, preferred: List<String>, excluded: Set<String>): List<String> {
        val installed = all.map { it.pkg }.toSet()
        val picks = preferred.filter { it in installed }.toMutableList()
        for (e in all) {
            if (picks.size >= 6) break
            if (e.leanback && e.pkg !in picks && e.pkg !in excluded) picks += e.pkg
        }
        return picks.take(7)
    }
}
