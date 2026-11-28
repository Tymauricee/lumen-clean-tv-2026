package app.lumen.launcher

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import kotlin.concurrent.thread
import kotlin.math.roundToInt

class Clip(
    val id: String,
    val title: String,
    val subtitle: String,
    val credit: String,
    val url: String?,
    val uri: Uri? = null,
    val kicker: String? = null,
)

/**
 * Lumen's own scenes, rendered offline on a PC in 3840x2160 at 60 fps
 * (render.html + tools/render_server.py) and copied to the projector, so they
 * play on the 4K video plane instead of the 1080p graphics layer.
 */
object RenderedClips {
    fun find(context: Context): Map<Scene, Clip> {
        val dir = File(context.getExternalFilesDir(null) ?: return emptyMap(), "rendered")
        val out = HashMap<Scene, Clip>()
        File(dir, "galaxy-4k60.mp4").takeIf { it.exists() }?.let {
            out[Scene.GALAXY] = Clip(
                "r-galaxy", Scene.GALAXY.title,
                tr("120.000 Sterne · in 3840×2160 aus Lumens eigener Simulation vorgerendert", "120,000 stars · pre-rendered in 3840×2160 from Lumen's own simulation"),
                "", null, Uri.fromFile(it), "4K · 60 fps",
            )
        }
        File(dir, "aurora-4k60.mp4").takeIf { it.exists() }?.let {
            out[Scene.AURORA] = Clip(
                "r-aurora", Scene.AURORA.title,
                tr("In 3840×2160 aus Lumens eigener Simulation vorgerendert", "Pre-rendered in 3840×2160 from Lumen's own simulation"),
                "", null, Uri.fromFile(it), "4K · 60 fps",
            )
        }
        return out
    }
}

/**
 * Real Ultra-HD footage from the James Webb and Hubble space telescopes
 * (CC BY 4.0). The credit is shown in full while a clip plays, as the
 * licence requires. The clips carry a music track that is not part of the
 * licence, so they always play muted.
 */
object SpaceClips {
    private const val WEBB = "https://cdn.esawebb.org/archives/videos/ultra_hd/"
    private const val HUBBLE = "https://cdn.esahubble.org/archives/videos/ultra_hd/"
    private val JWST get() = tr("James-Webb-Weltraumteleskop", "James Webb Space Telescope")
    private val HST get() = tr("Hubble-Weltraumteleskop", "Hubble Space Telescope")

    /** Built on each use, so the titles follow the language. */
    val ALL: List<Clip>
        get() = listOf(
            Clip(
                "weic2417a", tr("Krebsnebel", "Crab Nebula"), tr("Überrest einer Supernova", "What is left of a supernova") + " · $JWST",
                "NASA, ESA, CSA, STScI, T. Temim (Princeton University)", WEBB + "weic2417a.mp4",
            ),
            Clip(
                "weic2518a", "Pismis 24", tr("Sternentstehung im Hummernebel", "Stars forming in the Lobster Nebula") + " · $JWST",
                "NASA, ESA, CSA, and STScI, N. Bartmann (ESA/Webb)", WEBB + "weic2518a.mp4",
            ),
            Clip(
                "weic2315a", tr("Orionnebel", "Orion Nebula"), tr("Die Orion Bar", "The Orion Bar") + " · $JWST",
                "ESA/Webb, NASA, CSA, M. Zamani (ESA/Webb), N. Bartmann (ESA/Webb), O. Berné and the PDRs4All ERS Team", WEBB + "weic2315a.mp4",
            ),
            Clip(
                "potm2512a", "Westerlund 2", tr("Junger Sternhaufen", "A young star cluster") + " · $JWST",
                "ESA/Webb, NASA & CSA, V. Almendros-Abad, M. Guarcello, K. Monsch, the EWOCS team, N. Bartmann (ESA/Webb)", WEBB + "potm2512a.mp4",
            ),
            Clip(
                "potm2303a", tr("Kosmisches Seepferdchen", "Cosmic Seahorse"), tr("Licht, gekrümmt von einer Gravitationslinse", "Light bent by a gravitational lens") + " · $JWST",
                "ESA/Webb, NASA & CSA, J. Rigby", WEBB + "potm2303a.mp4",
            ),
            Clip(
                "weic2328a", "Sagittarius C", tr("Im Zentrum der Milchstraße", "At the center of the Milky Way") + " · $JWST",
                "NASA, ESA, CSA, STScI, S. Crowe (UVA), N. Bartmann (ESA/Webb).", WEBB + "weic2328a.mp4",
            ),
            Clip(
                "heic1712a", tr("NGC 1512 und NGC 1510", "NGC 1512 and NGC 1510"), tr("Zwei Galaxien im Tanz", "Two galaxies in a dance") + " · $HST",
                "ESA/Hubble, Digitized Sky Survey, Nick Risinger (skysurvey.org)", HUBBLE + "heic1712a.mp4",
            ),
            Clip(
                "heic1711b", "Abell 370", tr("Galaxienhaufen und gekrümmtes Licht", "A galaxy cluster and bent light") + " · $HST",
                "ESA/Hubble", HUBBLE + "heic1711b.mp4",
            ),
        )
}

/**
 * Downloads the space clips once, in the background, so they always play
 * smoothly from local storage instead of stuttering over Wi-Fi. Only while
 * [enabled] (the "Weltraum in 4K" setting) says so.
 */
class ClipCache(context: Context, private val enabled: () -> Boolean = { true }) {
    private val app = context.applicationContext
    private val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "clips").apply { mkdirs() }
    @Volatile private var running = false

    /** The clips on disk; refreshed when a download finishes, so the UI thread never touches the disk. */
    @Volatile private var readyList: List<Clip>? = null

    fun file(c: Clip) = File(dir, "${c.id}.mp4")

    /** Clips that are no longer in the list (removed for quality) free their space. */
    private fun prune() {
        val keep = SpaceClips.ALL.map { "${it.id}.mp4" }.toSet()
        dir.listFiles()?.filter { it.name.endsWith(".mp4") && it.name !in keep }?.forEach { it.delete() }
    }
    fun ready(): List<Clip> = readyList ?: scan()

    private fun scan(): List<Clip> = SpaceClips.ALL.filter { file(it).exists() }.also { readyList = it }

    fun start() {
        if (running) return
        running = true
        thread(name = "lumen-clips", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            try {
                prune()
                for (c in SpaceClips.ALL) {
                    if (file(c).exists()) continue
                    if (!enabled() || !networkOk() || dir.usableSpace < 3L * 1024 * 1024 * 1024) break
                    download(c)
                }
            } catch (e: Exception) {
                Log.w("Lumen", "clip download stopped: ${e.message}")
            } finally {
                running = false
            }
        }
    }

    private fun networkOk(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.activeNetwork != null && !cm.isActiveNetworkMetered
    }

    private fun download(c: Clip) {
        val part = File(dir, "${c.id}.part")
        val conn = URL(c.url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 30_000
        if (part.exists() && part.length() > 0) conn.setRequestProperty("Range", "bytes=${part.length()}-")
        try {
            val code = conn.responseCode
            if (code == 416) {
                // nothing left to fetch: the part is either complete or broken
                val total = conn.getHeaderField("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull()
                if (total != null && part.length() == total) { part.renameTo(file(c)); scan() } else part.delete()
                return
            }
            val append = code == 206
            if (code != 200 && code != 206) return
            val already = if (append) part.length() else 0L
            val expected = conn.contentLengthLong.let { if (it > 0) it + already else -1L }
            conn.inputStream.use { input ->
                FileOutputStream(part, append).use { out -> input.copyTo(out, 256 * 1024) }
            }
            // only a complete file becomes a clip; a cut-off download resumes next time
            if (expected > 0 && part.length() != expected) {
                Log.w("Lumen", "clip ${c.id} incomplete (${part.length()} of $expected)")
                return
            }
            part.renameTo(file(c))
            scan()
            Log.i("Lumen", "clip ready: ${c.id}")
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Your own videos: any video in a folder named "Lumen" (USB stick or internal
 * storage). The MediaStore query runs on a background thread; the showcase uses
 * the last result.
 */
object OwnClips {
    @Volatile var cached: List<Clip> = emptyList()
        private set

    fun refresh(context: Context) {
        val app = context.applicationContext
        thread(name = "lumen-own-clips", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            cached = runCatching { find(app) }.getOrDefault(emptyList())
        }
    }

    private fun find(context: Context): List<Clip> {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val out = mutableListOf<Clip>()
        for (vol in runCatching { MediaStore.getExternalVolumeNames(context) }.getOrDefault(emptySet())) {
            val base = MediaStore.Video.Media.getContentUri(vol)
            runCatching {
                context.contentResolver.query(
                    base,
                    arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME),
                    "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
                    arrayOf("%Lumen%"),
                    null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val name = c.getString(1).orEmpty().substringBeforeLast('.')
                        out += Clip("own$id", name, tr("Eigenes Video", "Your video"), "", null, ContentUris.withAppendedId(base, id))
                    }
                }
            }
        }
        return out
    }
}

/**
 * Plays clips on a SurfaceView, so the video goes through the projector's
 * dedicated video path in full 4K instead of the 1080p graphics layer.
 * A black shade fades between clips.
 */
class VideoLayer(private val surface: SurfaceView, private val shade: View, private val cache: ClipCache) : SurfaceHolder.Callback {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var queue = ArrayDeque<Clip>()
    private var onClip: ((Clip) -> Unit)? = null
    private var onDone: ((Int) -> Unit)? = null
    /** How many clips of the current batch actually started. */
    private var started = 0
    private var ready = false
    private var waiting = false
    private val fadeOut = Runnable { shade.animate().alpha(1f).setDuration(1100).setInterpolator(Motion.SOFT).start() }
    var playing = false
        private set

    init {
        surface.holder.addCallback(this)
        surface.setZOrderMediaOverlay(true)
    }

    /** [onDone] gets the number of clips that started (0 = every one failed). */
    fun play(clips: List<Clip>, onClip: (Clip) -> Unit, onDone: (Int) -> Unit) {
        this.onClip = onClip
        this.onDone = onDone
        started = 0
        queue = ArrayDeque(clips)
        playing = true
        // fade to black together with the live scene; only then does the video surface come up,
        // hidden behind the black, so the cut is never hard
        shade.animate().cancel()
        if (shade.visibility != View.VISIBLE) {
            shade.alpha = 0f
            shade.visibility = View.VISIBLE
        }
        shade.animate().alpha(1f).setDuration(((1f - shade.alpha) * 1200).toLong()).setInterpolator(Motion.SOFT)
            .withEndAction {
                if (!playing) return@withEndAction
                surface.visibility = View.VISIBLE
                if (ready) next() else waiting = true
            }.start()
    }

    fun stop() {
        playing = false
        waiting = false
        queue.clear()
        main.removeCallbacks(fadeOut)
        release()
        surface.visibility = View.GONE
        shade.animate().cancel()
        shade.animate().alpha(0f).setDuration(300).withEndAction { shade.visibility = View.GONE }.start()
    }

    private fun next() {
        release()
        main.removeCallbacks(fadeOut)
        if (!playing) return
        val c = queue.removeFirstOrNull()
        if (c == null) {
            playing = false
            onDone?.invoke(started)
            return
        }
        val mp = MediaPlayer()
        player = mp
        try {
            if (c.uri != null) mp.setDataSource(surface.context, c.uri) else mp.setDataSource(cache.file(c).absolutePath)
            mp.setSurface(surface.holder.surface)
            mp.setVolume(0f, 0f)
            mp.setOnVideoSizeChangedListener { _, vw, vh -> fit(vw, vh) }
            mp.setOnPreparedListener {
                if (player !== it) return@setOnPreparedListener
                started++
                it.start()
                onClip?.invoke(c)
                shade.animate().alpha(0f).setDuration(1400).setInterpolator(Motion.SOFT).start()
                val d = it.duration
                if (d > 3000) main.postDelayed(fadeOut, d - 1300L)
            }
            mp.setOnCompletionListener { main.post { next() } }
            mp.setOnErrorListener { _, what, extra ->
                Log.w("Lumen", "video error $what/$extra on ${c.id}")
                main.post { next() }
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.w("Lumen", "video failed: ${e.message}")
            main.post { next() }
        }
    }

    private fun release() {
        player?.let { runCatching { it.reset(); it.release() } }
        player = null
    }

    /** Letterbox or pillarbox the video inside its parent instead of stretching it. */
    private fun fit(vw: Int, vh: Int) {
        val parent = surface.parent as? View ?: return
        val pw = parent.width
        val ph = parent.height
        if (vw <= 0 || vh <= 0 || pw <= 0 || ph <= 0) return
        val scale = minOf(pw.toFloat() / vw, ph.toFloat() / vh)
        val lp = surface.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.width = (vw * scale).toInt()
        lp.height = (vh * scale).toInt()
        lp.gravity = Gravity.CENTER
        surface.layoutParams = lp
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        ready = true
        if (waiting) { waiting = false; next() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        ready = false
        release()
    }
}

/** Captions and the quiet clock on top of the showcase. */
class ShowcaseOverlay(context: Context) : FrameLayout(context) {
    private val d = resources.displayMetrics.density
    private val caption = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val kicker = text(9f, 0xB3FFFFFF.toInt(), "sans-serif-medium").apply { letterSpacing = .26f; isAllCaps = true }
    private val title = text(26f, Color.WHITE, "sans-serif").apply { typeface = Typeface.create(Typeface.DEFAULT, 700, false); letterSpacing = -.02f }
    private val subtitle = text(11f, 0xCCFFFFFF.toInt(), "sans-serif")
    private val credit = text(9f, 0x99FFFFFF.toInt(), "sans-serif").apply { maxWidth = (520 * d).toInt() }
    private val clockBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
    val clock = RollingClock(context).apply { textSize = 44 * resources.displayMetrics.scaledDensity; setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL)) }
    private val date = text(10.5f, 0xB3FFFFFF.toInt(), "sans-serif")
    private val weatherRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val wIcon = WeatherIconView(context).apply { animated = false }   // still over 4K video
    private val wText = text(10.5f, 0xCCFFFFFF.toInt(), "sans-serif")
    private val hideCaption = Runnable { caption.animate().alpha(0f).setDuration(1500).start() }
    private val dimCredit = Runnable {
        kicker.animate().alpha(0f).setDuration(1500).start()
        title.animate().alpha(0f).setDuration(1500).start()
        subtitle.animate().alpha(0f).setDuration(1500).start()
        credit.animate().alpha(.8f).setDuration(1500).start()
    }

    private fun wrap(top: Float = 0f) = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (top * d).toInt() }

    init {
        visibility = GONE
        // every child wraps its own text; MATCH_PARENT children would be squeezed to the widest WRAP child
        caption.addView(kicker, wrap())
        caption.addView(title, wrap())
        caption.addView(subtitle, wrap())
        caption.addView(credit, wrap(6f))
        addView(caption, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            marginStart = (48 * d).toInt(); bottomMargin = (36 * d).toInt()
        })
        clockBox.addView(clock, wrap())
        clockBox.addView(date, wrap())
        weatherRow.addView(wIcon, LinearLayout.LayoutParams((18 * d).toInt(), (18 * d).toInt()))
        weatherRow.addView(wText, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = (6 * d).toInt() })
        clockBox.addView(weatherRow, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (4 * d).toInt() })
        addView(clockBox, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = (48 * d).toInt(); bottomMargin = (34 * d).toInt()
        })
    }

    private fun text(sizeSp: Float, color: Int, family: String) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = Typeface.create(family, Typeface.NORMAL)
        setShadowLayer(18f, 0f, 2f, 0x80000000.toInt())
    }

    fun show() {
        visibility = VISIBLE
        alpha = 0f
        animate().alpha(1f).setStartDelay(600).setDuration(1600).start()
    }

    fun hide(instant: Boolean) {
        removeCallbacks(hideCaption)
        removeCallbacks(dimCredit)
        animate().cancel()
        if (instant) { visibility = GONE; return }
        animate().alpha(0f).setStartDelay(0).setDuration(300).withEndAction { visibility = GONE }.start()
    }

    fun caption(k: String, t: String, s: String, creditLine: String) {
        removeCallbacks(hideCaption)
        removeCallbacks(dimCredit)
        kicker.text = k; title.text = t; subtitle.text = s
        credit.text = if (creditLine.isEmpty()) "" else "Credit: $creditLine · CC BY 4.0"
        credit.visibility = if (creditLine.isEmpty()) GONE else VISIBLE
        // a fade from the previous caption must not carry over to this one
        caption.animate().cancel()
        caption.alpha = 0f
        caption.translationY = 10 * d
        for (v in listOf(kicker, title, subtitle, credit)) {
            v.animate().cancel()
            v.alpha = 1f
        }
        caption.animate().alpha(1f).translationY(0f).setStartDelay(1200).setDuration(1400).setInterpolator(Motion.EASE).start()
        // live scenes: caption fades away; videos: the credit stays readable the whole time
        if (creditLine.isEmpty()) postDelayed(hideCaption, 14_000) else postDelayed(dimCredit, 11_000)
    }

    fun tick(now: LocalDateTime, w: Weather?, animate: Boolean) {
        clock.setTime("%02d:%02d".format(now.hour, now.minute), animate)
        date.text = Lang.dateLine(now)
        if (w != null) {
            weatherRow.visibility = VISIBLE
            wIcon.kind = WeatherIconView.kindFor(w.now.code, w.now.isDay)
            wText.text = "${Weather.deg(w.now.temp)}  ${Weather.describe(w.now.code, w.now.isDay)}"
        } else {
            weatherRow.visibility = GONE
        }
    }
}

/**
 * The standby programme: live scenes rendered in real time at 60 fps,
 * alternating with real 4K footage from space and your own videos.
 */
class Showcase(
    private val context: Context,
    private val renderer: SceneRenderer,
    private val video: VideoLayer,
    private val overlay: ShowcaseOverlay,
    private val prefs: Prefs,
    private val cache: ClipCache,
) {
    private sealed class Act {
        class Live(val scene: Scene, val seconds: Int) : Act()
        class Videos(val clips: List<Clip>) : Act()
    }

    var active = false
        private set
    var startedAt = 0L
        private set

    private val main = Handler(Looper.getMainLooper())
    private val program = ArrayDeque<Act>()
    private val advance = Runnable { next() }
    private var lastScene: Scene? = null
    /** Video acts in a row where no clip would play (broken files, a decoder that refuses). */
    private var failedActs = 0

    fun start(videosFirst: Boolean = false) {
        if (active) return
        if (prefs.ownClips) OwnClips.refresh(context)   // ready for the next round
        active = true
        startedAt = SystemClock.elapsedRealtime()
        renderer.ui = 0f
        renderer.gain = 1.06f
        renderer.autoTint = true
        overlay.show()
        program.clear()
        if (videosFirst) {
            val clips = cache.ready().shuffled().take(3)
            if (clips.isNotEmpty()) program += Act.Videos(clips)
        }
        next()
    }

    /** Jump straight to one live scene (used by the adb test commands). */
    /** Plays one act now (debug): its 4K version if there is one, as in the normal program, unless [live]. */
    fun jump(scene: Scene, live: Boolean = false) {
        if (!active) return
        main.removeCallbacks(advance)
        program.clear()
        val r = if (live || !prefs.liveActs) null else RenderedClips.find(context)[scene]
        program += if (r != null) Act.Videos(listOf(r)) else Act.Live(scene, seconds(scene))
        next()
    }

    /** @return how long the showcase ran, in milliseconds. */
    fun stop(instant: Boolean): Long {
        if (!active) return 0
        active = false
        main.removeCallbacks(advance)
        video.stop()
        overlay.hide(instant)
        renderer.fadeSeconds = .8f
        renderer.fade = 1f
        renderer.gain = 1f
        renderer.autoTint = false
        return SystemClock.elapsedRealtime() - startedAt
    }

    private fun build() {
        val live = if (prefs.liveActs) LIVE.shuffled().toMutableList() else mutableListOf()
        if (live.firstOrNull() == lastScene && live.size > 1) live.add(live.removeAt(0))
        val space = if (prefs.spaceClips) cache.ready().shuffled() else emptyList()
        val own = if (prefs.ownClips) OwnClips.cached.shuffled() else emptyList()
        val rendered = if (prefs.liveActs) RenderedClips.find(context) else emptyMap()
        val videos = (space.chunked(3) + own.chunked(3)).shuffled().toMutableList()
        if (live.isEmpty() && videos.isEmpty()) live += Scene.GALAXY
        while (live.isNotEmpty() || videos.isNotEmpty()) {
            live.removeFirstOrNull()?.let { s ->
                // the 4K version of a scene wins over drawing it live
                val r = rendered[s]
                program += if (r != null) Act.Videos(listOf(r)) else Act.Live(s, seconds(s))
            }
            videos.removeFirstOrNull()?.let { program += Act.Videos(it) }
        }
    }

    private fun next() {
        if (!active) return
        if (program.isEmpty()) build()
        when (val a = program.removeFirst()) {
            is Act.Live -> {
                video.stop()
                renderer.fadeSeconds = 1.2f
                renderer.fade = 1f
                renderer.show(a.scene, SceneRenderer.Transition.DIP)
                lastScene = a.scene
                val (k, t, s) = caption(a.scene)
                overlay.caption(k, t, s, "")
                main.postDelayed(advance, a.seconds * 1000L)
            }
            is Act.Videos -> {
                renderer.fadeSeconds = 1.2f
                renderer.fade = 0f
                video.play(a.clips, onClip = { c ->
                    val kicker = c.kicker ?: if (c.url != null) tr("4K · echte Aufnahme", "4K · real footage") else tr("Eigenes Video", "Your video")
                    overlay.caption(kicker, c.title, c.subtitle, c.credit)
                }, onDone = { started ->
                    failedActs = if (started == 0) failedActs + 1 else 0
                    if (failedActs >= 2) {
                        // the videos keep failing: a live scene instead of trying them again and again
                        failedActs = 0
                        program.clear()
                        program += Act.Live(Scene.GALAXY, seconds(Scene.GALAXY))
                    }
                    main.postDelayed(advance, if (started == 0) 1500L else 0L)
                })
            }
        }
    }

    private fun seconds(s: Scene) = when (s) {
        Scene.GALAXY -> 240
        Scene.AURORA -> 200
        else -> 150
    }

    private fun caption(s: Scene): Triple<String, String, String> {
        val moon = (Sky.moonLight(System.currentTimeMillis()) * 100).roundToInt()
        return when (s) {
            Scene.GALAXY -> Triple(
                "Live · 60 fps", s.title,
                tr("22.000 Sterne in Echtzeit · Spiralarme aus dem Dichtewellen-Modell", "22,000 stars in real time · spiral arms from the density wave model"),
            )
            Scene.AURORA -> Triple(
                "Live · 60 fps", s.title,
                tr("Sauerstoff leuchtet grün, Stickstoff violett · in Echtzeit berechnet", "Oxygen glows green, nitrogen violet · computed in real time"),
            )
            Scene.COSMOS -> Triple("Live · 60 fps", s.title, tr("Nebel, Staub und Sterne · in Echtzeit berechnet", "Nebulae, dust and stars · computed in real time"))
            Scene.DUSK -> Triple(
                "Live · 60 fps", tr("Der Himmel gerade", "The sky right now"),
                tr("Echter Sonnenstand und echte Mondphase · Mond zu $moon % beleuchtet", "The real sun and moon phase · moon $moon% lit"),
            )
            Scene.SILK -> Triple("Live · 60 fps", "Silk", tr("Fließende Farben · in Echtzeit berechnet", "Flowing colors · computed in real time"))
        }
    }

    private companion object {
        val LIVE = listOf(Scene.GALAXY, Scene.AURORA, Scene.COSMOS, Scene.DUSK, Scene.SILK)
    }
}
