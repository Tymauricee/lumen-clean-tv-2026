package app.lumen.launcher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent
import android.view.View

/**
 * What OK held on an app card offers: favourite on/off, moving a favourite,
 * app info, uninstalling and hiding. Moving is a small mode of its own: left and
 * right move the card, OK (or Back) ends it.
 */
class AppActions(
    private val activity: Activity,
    private val overlays: Overlays,
    private val favorites: FavoriteStore,
    private val prefs: Prefs,
    private val sound: UiSound,
    private val host: Host,
) {
    /** What the actions need from the home screen. */
    interface Host {
        val favouritesShown: List<AppEntry>
        var lastFavourite: Int
        fun applyLists(done: (() -> Unit)? = null)
        fun focusRow(row: Int)
        fun hero(key: String, kicker: String, title: String, sub: String)
        fun toast(text: String)
        fun focused(): View?
    }

    /** Favourite being moved, null when not moving. */
    var moving: String? = null
        private set
    /** OK went down during the move; the release of the OK that started it does not count. */
    private var okDown = false
    private val menu get() = overlays.menu

    fun showMenu(e: AppEntry, focus: View?) {
        val fav = e.pkg in favorites.packages
        menu.build(e.label)
        menu.row(if (fav) "Aus Favoriten entfernen" else "Zu Favoriten hinzufügen") { overlays.closeAll(); toggleFavorite(e) }
        if (fav) menu.row("Verschieben", "›", "Mit ← → an eine andere Stelle") { overlays.closeAll(); startMove(e) }
        menu.row("App-Info", "›", "Speicher, Cache leeren, Berechtigungen") {
            overlays.closeAll()
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", e.pkg, null)))
        }
        if (!isSystemApp(e.pkg)) menu.row("Deinstallieren", "›") {
            overlays.closeAll()
            open(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", e.pkg, null)))
        }
        menu.row("Ausblenden", "", "Zurückholen in den Lumen-Einstellungen") { overlays.closeAll(); hide(e) }
        sound.select()
        overlays.open(menu, focus)
    }

    fun toggleFavorite(e: AppEntry) {
        val added = favorites.toggle(e.pkg)
        host.applyLists { if (host.focused()?.isShown != true) host.focusRow(1) }
        sound.select()
        host.toast(activity.getString(if (added) R.string.fav_added else R.string.fav_removed, e.label))
    }

    /** The hidden apps, over the settings: OK shows one again. */
    fun showHidden(allApps: List<AppEntry>) {
        val byPkg = allApps.associateBy { it.pkg }
        menu.build("Ausgeblendete Apps", "OK blendet eine App wieder ein.")
        for (pkg in prefs.hiddenApps.sortedBy { byPkg[it]?.label ?: it }) {
            val name = byPkg[pkg]?.label ?: pkg
            menu.row(name, "Einblenden") {
                prefs.hiddenApps = prefs.hiddenApps - pkg
                host.applyLists()
                host.toast("„$name“ ist wieder da")
                overlays.closeAll()
            }
        }
        overlays.swap(overlays.settings, menu)
    }

    /** @return true if [e] is the card being moved (the title line then shows how to move it). */
    fun moveHero(e: AppEntry): Boolean {
        if (moving != e.pkg) return false
        host.hero("move:${e.key}", "Verschieben", e.label, MOVE_HINT)
        return true
    }

    /** Keys while a favourite is moving. @return true if the key belongs to the move. */
    fun onKey(code: Int, down: Boolean): Boolean {
        val pkg = moving ?: return false
        when {
            down && code == KeyEvent.KEYCODE_DPAD_LEFT -> move(pkg, -1)
            down && code == KeyEvent.KEYCODE_DPAD_RIGHT -> move(pkg, 1)
            down && code in CONFIRM -> okDown = true
            !down && code in CONFIRM && okDown -> endMove()
        }
        return true   // up/down would leave the row while moving
    }

    fun endMove() {
        if (moving == null) return
        moving = null
        okDown = false
        sound.select()
        val list = host.favouritesShown
        list.getOrNull(host.lastFavourite)?.let { host.hero(it.key, "Favorit", it.label, "") }
    }

    private fun startMove(e: AppEntry) {
        moving = e.pkg
        okDown = false
        host.hero("move:${e.key}", "Verschieben", e.label, MOVE_HINT)
    }

    private fun move(pkg: String, dir: Int) {
        val shown = host.favouritesShown
        val i = shown.indexOfFirst { it.pkg == pkg }
        val j = i + dir
        if (i < 0 || j !in shown.indices) return
        favorites.swap(pkg, shown[j].pkg)
        host.lastFavourite = j
        sound.tick(j + 2)
        host.applyLists { host.focusRow(1) }
    }

    private fun hide(e: AppEntry) {
        prefs.hiddenApps = prefs.hiddenApps + e.pkg
        host.applyLists { if (host.focused()?.isShown != true) host.focusRow(2) }
        host.toast("„${e.label}“ ausgeblendet")
    }

    private fun isSystemApp(pkg: String) = runCatching {
        activity.packageManager.getApplicationInfo(pkg, 0).flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }.getOrDefault(true)

    private fun open(i: Intent) {
        try {
            activity.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            host.toast(activity.getString(R.string.launch_failed))
        }
    }

    private companion object {
        const val MOVE_HINT = "← → verschieben  ·  OK fertig"
        val CONFIRM = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK)
    }
}
