package app.lumen.launcher

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.dreams.DreamService
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import java.time.LocalDateTime

/**
 * The showcase as the system screensaver, so it also starts when the
 * projector sits idle inside another app (a paused video, a menu).
 */
class ShowcaseDream : DreamService() {
    private var scene: SceneView? = null
    private var showcase: Showcase? = null
    private var overlay: ShowcaseOverlay? = null
    private var weather: WeatherRepo? = null
    private val main = Handler(Looper.getMainLooper())
    /** Updates the clock right on the minute (and the weather, which fetches at most every 30 minutes). */
    private val tick = object : Runnable {
        override fun run() {
            weather?.refresh()
            overlay?.tick(LocalDateTime.now(), weather?.current(), animate = true)
            main.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 50)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        val prefs = Prefs(this)
        Lang.mode = prefs.language
        Units.country = prefs.placeCountry
        val root = FrameLayout(this)
        val sv = SceneView(this)
        root.addView(sv, FrameLayout.LayoutParams(-1, -1))
        val surface = SurfaceView(this).apply { visibility = View.GONE }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        val shade = View(this).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))
        val ov = ShowcaseOverlay(this)
        root.addView(ov, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        if (!prefs.placeLat.isNaN()) {
            sv.renderer.latitude = prefs.placeLat
            sv.renderer.longitude = prefs.placeLon
        }
        sv.renderer.ui = 0f
        val clips = ClipCache(this) { false }   // plays what is there; downloading is the launcher's job
        weather = WeatherRepo(this, prefs).also { w ->
            w.listen { now -> overlay?.tick(LocalDateTime.now(), now, animate = false) }
        }
        showcase = Showcase(this, sv.renderer, VideoLayer(surface, shade, clips), ov, prefs, clips)
        scene = sv
        overlay = ov
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        getSharedPreferences("lumen", MODE_PRIVATE).edit().putLong("dreamStart", SystemClock.elapsedRealtime()).apply()
        scene?.onResume()
        scene?.renderer?.resumeClock()
        showcase?.start()
        main.post(tick)
    }

    override fun onDetachedFromWindow() {
        weather?.shutdown()
        weather = null
        super.onDetachedFromWindow()
    }

    override fun onDreamingStopped() {
        getSharedPreferences("lumen", MODE_PRIVATE).edit().putLong("dreamEnd", SystemClock.elapsedRealtime()).apply()
        main.removeCallbacks(tick)
        showcase?.stop(instant = true)
        scene?.renderer?.pauseClock()
        scene?.onPause()
        super.onDreamingStopped()
    }
}
