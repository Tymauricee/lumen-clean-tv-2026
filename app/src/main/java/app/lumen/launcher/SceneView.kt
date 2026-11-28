package app.lumen.launcher

import android.content.Context
import android.content.res.AssetManager
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-screen live scene behind the UI (and behind the showcase).
 *
 * The GL surface is 960x540, and SurfaceFlinger scales it to the screen while
 * it composes the layers; the Android UI above is always drawn at the native
 * 1920x1080. This projector composes every layer on its GPU (one Mali-G52
 * core), so the scale-up costs nothing, while each extra full-HD pass of our
 * own costs 3-12 ms of the 16.7 ms a frame has (measured on the device). At
 * 960x540 the galaxy holds 60 fps at its full buffer size and the soft scenes
 * hold 324 lines; a 1920x1080 surface would get 47 fps and 216 lines.
 */
class SceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs) {

    val renderer = SceneRenderer(context.assets)

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(RgbChooser())
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        // while a video covers everything, no GL frames at all (the GPU also composes the video)
        renderer.onIdle = { idle -> renderMode = if (idle) RENDERMODE_WHEN_DIRTY else RENDERMODE_CONTINUOUSLY }
        holder.setFixedSize(surfaceWidth, surfaceHeight)
    }

    /** Change the surface size at runtime (used to measure what the GPU can hold). */
    fun setSurfaceSize(w: Int, h: Int) {
        surfaceWidth = w
        surfaceHeight = h
        holder.setFixedSize(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        renderer.viewW = w.toFloat()
        renderer.viewH = h.toFloat()
    }

    companion object {
        var surfaceWidth = 960
        var surfaceHeight = 540
    }

    private class RgbChooser : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val spec = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL10.EGL_NONE,
            )
            val count = IntArray(1)
            egl.eglChooseConfig(display, spec, null, 0, count)
            require(count[0] > 0) { "No RGB888 ES3 EGL config" }
            val configs = arrayOfNulls<EGLConfig>(count[0])
            egl.eglChooseConfig(display, spec, configs, count[0], count)
            val v = IntArray(1)
            fun attr(c: EGLConfig, a: Int): Int { egl.eglGetConfigAttrib(display, c, a, v); return v[0] }
            // Exactly 8/8/8, no alpha, no depth: the smallest, fastest buffer.
            return configs.filterNotNull().minBy { c ->
                abs(attr(c, EGL10.EGL_RED_SIZE) - 8) + abs(attr(c, EGL10.EGL_GREEN_SIZE) - 8) +
                    abs(attr(c, EGL10.EGL_BLUE_SIZE) - 8) + attr(c, EGL10.EGL_ALPHA_SIZE) +
                    attr(c, EGL10.EGL_DEPTH_SIZE) / 8 + attr(c, EGL10.EGL_STENCIL_SIZE)
            }
        }

        private companion object {
            const val EGL_OPENGL_ES3_BIT = 0x40
        }
    }
}

/**
 * Renders the live scenes.
 *
 * - Soft procedural scenes (Silk, Kosmos, Tageszeit, Polarlicht) are shaded into
 *   a small buffer whose height adapts to the GPU (405 down to 216 pixels) and
 *   are scaled up to the surface. Stars are drawn afterwards at surface
 *   resolution so they stay sharp.
 * - The galaxy accumulates its light in a 16-bit float buffer and is then
 *   tone-mapped (ACES), so the bright core rolls off smoothly instead of
 *   clipping to a flat white disc. It follows the parallax camera, but keeps
 *   its own colours instead of taking on the focused app's tint.
 * - While nothing is visible on purpose (fade 0, a video plays above), the
 *   renderer asks its view to stop drawing until something wakes it again.
 *
 * All public fields are written by the UI thread and read once per frame.
 */
class SceneRenderer(private val assets: AssetManager) : GLSurfaceView.Renderer {

    enum class Transition { CUT, CROSS, DIP }

    @Volatile var tint = floatArrayOf(.24f, .18f, .68f)
    @Volatile var cam = floatArrayOf(0f, 0f)
    @Volatile var ui = 1f
    @Volatile var gain = 1f
    /** External brightness (video hand-off, wake-up dawn). 0 lets the renderer go idle. */
    @Volatile var fade = 1f
        set(v) {
            field = v
            if (v > 0f) setIdle(false)
        }
    @Volatile var fadeSeconds = 1.2f
    /** Two frosted-glass panels in view pixels: left, top, right, bottom, radius. right <= left = off. */
    @Volatile var glass = FloatArray(10)
    /** Showcase: the colour drifts slowly through the spectrum instead of following an app. */
    @Volatile var autoTint = false
    @Volatile var viewW = 1920f
    @Volatile var viewH = 1080f
    @Volatile var latitude = 51.0
    @Volatile var longitude = 10.0
    @Volatile var current: Scene = Scene.SILK
        private set
    /** Debug only (adb "level:N"): pin the buffer level, -1 = adaptive. */
    @Volatile var forceLevel = -1

    /** Set by the view: true when nothing needs drawing (a video plays above), false to draw again. */
    var onIdle: ((Boolean) -> Unit)? = null

    @Volatile private var request: Pair<Scene, Transition>? = null
    @Volatile private var snapDark = false
    private val idleLock = Any()
    private var idleState = false
    /** Time the activity spent paused, to be skipped so the scene continues where it was. */
    private val clockShift = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var pausedAt = 0L

    fun show(scene: Scene, transition: Transition) {
        request = scene to transition
    }

    /** The activity is leaving: stop the scene clock, so it continues where it was. */
    fun pauseClock() {
        pausedAt = System.nanoTime()
    }

    fun resumeClock() {
        val at = pausedAt
        if (at != 0L) clockShift.addAndGet(System.nanoTime() - at)
        pausedAt = 0L
    }

    /** Frees the offscreen buffers while the activity is in the background; they come back on the next frame. */
    fun releaseBuffers() {
        for (t in arrayOf(sceneBuf, hdrBuf)) {
            if (t.fbo == 0) continue
            GLES20.glDeleteFramebuffers(1, intArrayOf(t.fbo), 0)
            GLES20.glDeleteTextures(1, intArrayOf(t.tex), 0)
            t.fbo = 0
            t.w = 0
        }
    }

    /** Idle stops the GL loop (the view switches to drawing on demand); any visible change wakes it. */
    private fun setIdle(v: Boolean) = synchronized(idleLock) {
        if (idleState == v) return@synchronized
        if (v && fade > 0f) return@synchronized   // woken meanwhile
        idleState = v
        onIdle?.invoke(v)
    }

    /** Start from black and let the scene rise like a sunrise. */
    fun dawn(seconds: Float) {
        fadeSeconds = seconds
        snapDark = true
        fade = 1f
    }

    // ------------------------------------------------------------ GL thread state

    private var classic: GlProgram? = null
    private var aurora: GlProgram? = null
    private var composite: GlProgram? = null
    private var stars: GlProgram? = null
    private var galaxy: GlProgram? = null
    private var tonemap: GlProgram? = null
    private var broken = false

    private var quadVbo = 0
    private var idVbo = 0
    private var noiseTex = 0
    private val sceneBuf = Target()
    private val hdrBuf = Target()
    private var hdrFailed = false
    private var w = 1
    private var h = 1

    private var sceneA = Scene.SILK
    private var sceneB = Scene.SILK
    private var mix = 1f
    private var pending: Scene? = null
    private var dip = 1f
    private var dipDir = 0
    private var sceneStart = System.nanoTime()
    private var last = System.nanoTime()

    private val eTint = floatArrayOf(.24f, .18f, .68f)
    private val eCam = floatArrayOf(0f, 0f)
    private var eUi = 1f
    private var eGain = 1f
    private var eFade = 1f

    private var sunE = -.5f
    private var sunX = .6f
    private var moon = 3f
    private var skyAt = 0L

    // adaptive resolution, remembered per kind of scene
    private val level = IntArray(Scene.Kind.values().size)
    private val retries = IntArray(Scene.Kind.values().size)
    private var slowStreak = 0
    private var fastTime = 0.0
    private var frameSum = 0.0
    private var frameCount = 0
    private var logSum = 0.0
    private var logCount = 0

    /** An offscreen colour buffer. */
    private class Target {
        var fbo = 0
        var tex = 0
        var w = 0
        var h = 0
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            val quad = ShaderSource.vertex(assets, "quad.vert")
            classic = GlProgram(quad, ShaderSource.fragment(assets, "classic.frag"), "classic")
            aurora = GlProgram(quad, ShaderSource.fragment(assets, "aurora.frag"), "aurora")
            composite = GlProgram(quad, ShaderSource.fragment(assets, "composite.frag"), "composite")
            tonemap = GlProgram(quad, ShaderSource.fragment(assets, "tonemap.frag"), "tonemap")
            stars = GlProgram(ShaderSource.vertex(assets, "stars.vert"), ShaderSource.fragment(assets, "stars.frag"), "stars")
            galaxy = GlProgram(ShaderSource.vertex(assets, "galaxy.vert"), ShaderSource.fragment(assets, "galaxy.frag"), "galaxy")
            broken = false
        } catch (e: Exception) {
            Log.e(TAG, "shader setup failed", e)
            broken = true
        }
        val buf = IntArray(2)
        GLES20.glGenBuffers(2, buf, 0)
        quadVbo = buf[0]
        idVbo = buf[1]
        upload(quadVbo, floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        upload(idVbo, FloatArray(MAX_POINTS) { it.toFloat() })
        noiseTex = makeNoise()
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        // the context may be new: forget every old buffer
        sceneBuf.fbo = 0; sceneBuf.w = 0
        hdrBuf.fbo = 0; hdrBuf.w = 0
        hdrFailed = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        w = width
        h = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val shift = clockShift.getAndSet(0L)
        if (shift > 0L) {
            sceneStart += shift
            last += shift
        }
        val now = System.nanoTime()
        val dt = ((now - last) / 1e9).toFloat().coerceIn(0f, .1f)
        last = now
        advance(dt, now)
        measure(dt, now)

        val f = dip * eFade
        if (broken || f < .002f) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            // faded out on purpose and settled: a video plays above, nothing to draw until woken
            if (fade == 0f && eFade <= .002f && dipDir == 0 && request == null) setIdle(true)
            return
        }
        val t = ((now - sceneStart) / 1e9).toFloat()
        if (sceneA.kind == Scene.Kind.GALAXY) drawGalaxy(t, f) else drawBuffered(t, f)
    }

    // ------------------------------------------------------------ animation state

    private fun advance(dt: Float, now: Long) {
        request?.let { (scene, tr) ->
            request = null
            current = scene
            val both = scene.kind == Scene.Kind.CLASSIC && sceneA.kind == Scene.Kind.CLASSIC && pending == null
            when {
                scene == sceneA && pending == null -> Unit
                tr == Transition.CUT -> { switchTo(scene, now); dip = 1f; dipDir = 0 }
                tr == Transition.CROSS && both -> { sceneB = sceneA; sceneA = scene; mix = 0f }
                else -> { pending = scene; dipDir = -1 }
            }
        }
        if (dipDir < 0) {
            dip -= dt / .9f
            if (dip <= 0f) {
                dip = 0f
                pending?.let { switchTo(it, now) }
                pending = null
                dipDir = 1
            }
        } else if (dipDir > 0) {
            dip += dt / 1.8f
            if (dip >= 1f) { dip = 1f; dipDir = 0 }
        }
        if (mix < 1f) mix = min(1f, mix + dt / 1.6f)

        val k = 1f - exp(-dt * 2.4f)
        val tt = if (autoTint) hueTint((now - sceneStart) / 1e9) else tint
        for (i in 0..2) eTint[i] += (tt[i] - eTint[i]) * k
        val c = cam
        val kc = 1f - exp(-dt * 1.6f)
        eCam[0] += (c[0] - eCam[0]) * kc
        eCam[1] += (c[1] - eCam[1]) * kc
        eUi += (ui - eUi) * (1f - exp(-dt * 2.5f))
        eGain += (gain - eGain) * (1f - exp(-dt * 1.8f))
        if (snapDark) { snapDark = false; eFade = 0f }
        val step = dt / max(.05f, fadeSeconds)
        eFade = if (fade > eFade) min(fade, eFade + step) else max(fade, eFade - step)

        if (now - skyAt > 10_000_000_000L || skyAt == 0L) {
            skyAt = now
            val ms = System.currentTimeMillis()
            val s = Sky.sun(ms, latitude, longitude)
            sunE = (s.elevationDeg / 35.0).coerceIn(-1.0, 1.0).toFloat()
            sunX = (.5 + s.hourAngleDeg / 150.0).coerceIn(.08, .92).toFloat()
            moon = Sky.moonPhase(ms).toFloat()
        }
    }

    private val hsv = FloatArray(3)
    private val hueOut = FloatArray(3)

    private fun hueTint(t: Double): FloatArray {
        hsv[0] = ((250.0 + t * 2.4) % 360.0).toFloat()   // one full turn every 2.5 minutes
        hsv[1] = .72f
        hsv[2] = .78f
        val c = android.graphics.Color.HSVToColor(hsv)
        hueOut[0] = android.graphics.Color.red(c) / 255f
        hueOut[1] = android.graphics.Color.green(c) / 255f
        hueOut[2] = android.graphics.Color.blue(c) / 255f
        return hueOut
    }

    private fun switchTo(scene: Scene, now: Long) {
        sceneA = scene
        sceneB = scene
        mix = 1f
        sceneStart = now
    }

    /**
     * Adaptive resolution: two slow measurements in a row shade fewer pixels;
     * a long stretch of headroom tries one step finer again (twice at most).
     * Hiccups right after a scene change or resume are ignored.
     */
    private fun measure(dt: Float, now: Long) {
        logSum += dt; logCount++
        if (now - sceneStart < 3_000_000_000L || dipDir != 0 || mix < 1f) {
            frameSum = 0.0; frameCount = 0
        } else {
            frameSum += dt; frameCount++
        }
        val kind = sceneA.kind.ordinal
        val steps = if (sceneA.kind == Scene.Kind.GALAXY) GALAXY_HEIGHTS else BUFFER_HEIGHTS
        if (forceLevel >= 0) { level[kind] = forceLevel.coerceIn(0, steps.size - 1); frameSum = 0.0; frameCount = 0 }
        if (frameSum > 2.0) {
            val fps = frameCount / frameSum
            if (fps < 57.0) {
                slowStreak++
                fastTime = 0.0
                if (slowStreak >= 2 && level[kind] < steps.size - 1) {
                    level[kind]++
                    slowStreak = 0
                    Log.i(TAG, "slow frames (${"%.1f".format(fps)} fps), buffer height -> ${steps[level[kind]]}")
                }
            } else {
                slowStreak = 0
                fastTime += frameSum
                if (fps > 59.0 && fastTime > 30.0 && level[kind] > 0 && retries[kind] < 2) {
                    level[kind]--
                    retries[kind]++
                    fastTime = 0.0
                    Log.i(TAG, "headroom, buffer height -> ${steps[level[kind]]}")
                }
            }
            frameSum = 0.0; frameCount = 0
        }
        if (logSum > (if (forceLevel >= 0) 4.0 else 10.0)) {
            val b = if (sceneA.kind == Scene.Kind.GALAXY) hdrBuf else sceneBuf
            Log.i(TAG, "fps=${"%.1f".format(logCount / logSum)} scene=${sceneA.name} surface=${w}x$h buffer=${b.w}x${b.h}")
            logSum = 0.0; logCount = 0
        }
    }

    /** (Re)creates [t] at the given size. Returns false if the GPU refuses the format. */
    private fun ensure(t: Target, tw: Int, th: Int, hdr: Boolean): Boolean {
        if (t.fbo != 0 && t.w == tw && t.h == th) return true
        if (t.fbo != 0) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(t.fbo), 0)
            GLES20.glDeleteTextures(1, intArrayOf(t.tex), 0)
            t.fbo = 0
        }
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        t.tex = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t.tex)
        if (hdr) {
            // 16-bit float: thousands of faint points add up without rounding away
            GLES30.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, tw, th, 0, GLES20.GL_RGBA, GLES30.GL_HALF_FLOAT, null)
        } else {
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, tw, th, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        }
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glGenFramebuffers(1, ids, 0)
        t.fbo = ids[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, t.fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t.tex, 0)
        val ok = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        t.w = tw
        t.h = th
        if (!ok) {
            Log.w(TAG, "offscreen buffer ${tw}x$th (hdr=$hdr) not supported")
            GLES20.glDeleteFramebuffers(1, intArrayOf(t.fbo), 0)
            GLES20.glDeleteTextures(1, intArrayOf(t.tex), 0)
            t.fbo = 0
        }
        return ok
    }

    /** Buffer size for a target height, never larger than the surface. */
    private fun sizeFor(targetH: Int): Pair<Int, Int> {
        val bh = min(h, targetH)
        return max(16, w * bh / h) to max(16, bh)
    }

    // ------------------------------------------------------------ passes

    private fun drawBuffered(t: Float, f: Float) {
        val (bw, bh) = sizeFor(BUFFER_HEIGHTS[level[sceneA.kind.ordinal]])
        if (!ensure(sceneBuf, bw, bh, hdr = false)) return
        // 1) the scene, into the small buffer
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, sceneBuf.fbo)
        GLES20.glViewport(0, 0, bw, bh)
        val p = (if (sceneA.kind == Scene.Kind.AURORA) aurora else classic) ?: return
        p.use()
        common(p, t, f, w, h)
        p.f2("uRes", bw.toFloat(), bh.toFloat())
        p.f3("uTint", eTint[0], eTint[1], eTint[2])
        p.f2("uCam", eCam[0], eCam[1])
        p.f4("uRipple", .5f, .5f, 99f, 0f)
        p.f1("uSceneA", sceneA.classicId.toFloat())
        p.f1("uSceneB", sceneB.classicId.toFloat())
        p.f1("uMix", mix)
        p.f1("uSun", sunE)
        p.f1("uSunX", sunX)
        p.f1("uMoon", moon)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, noiseTex)
        p.i1("uNoise", 1)
        drawQuad()

        // 2) scale up, frost the glass panels, dither
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, w, h)
        val c = composite ?: return
        c.use()
        common(c, t, f, w, h)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sceneBuf.tex)
        c.i1("uScene", 0)
        c.i1("uNoise", 1)   // still bound to unit 1 from the scene pass
        c.f2("uSceneTexel", 1f / bw, 1f / bh)
        c.f1("uGain", eGain)
        drawQuad()

        // 3) stars at surface resolution, hidden where the scene is opaque
        val gainA = starGain(sceneA)
        val gainB = starGain(sceneB)
        val sg = gainB + (gainA - gainB) * mix
        if (sg > .003f) {
            val s = stars ?: return
            s.use()
            common(s, t, f, w, h)
            s.f2("uCam", eCam[0], eCam[1])
            s.f1("uCount", max(starCount(sceneA), starCount(sceneB)).toFloat())
            s.f1("uSpikes", if ((if (mix > .5f) sceneA else sceneB) == Scene.COSMOS) 1f else 0f)
            s.f1("uGain", sg * eGain)
            s.i1("uScene", 0)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
            drawPoints(STAR_POINTS)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun drawGalaxy(t: Float, f: Float) {
        val g = galaxy ?: return
        val (bw, bh) = sizeFor(GALAXY_HEIGHTS[level[sceneA.kind.ordinal]])
        val hdr = !hdrFailed && ensure(hdrBuf, bw, bh, hdr = true)
        if (!hdr) hdrFailed = true
        val rw = if (hdr) bw else w
        val rh = if (hdr) bh else h
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, if (hdr) hdrBuf.fbo else 0)
        GLES20.glViewport(0, 0, rw, rh)
        GLES20.glClearColor(.002f, .002f, .006f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        g.use()
        common(g, t, if (hdr) 1f else f, rw, rh)
        // the camera drifts on its own; navigating turns it a little (parallax, as in the other scenes)
        g.f4("uCam", .4f + t * .016f + eCam[0] * .05f, .42f + .12f * sin(t * .019f) + eCam[1] * .06f, 1.6f + .25f * sin(t * .011f + 1f), 1.55f)
        g.f3("uView", .30f * eUi, .04f + .10f * eUi, .18f + .05f * sin(t * .01f))
        g.f1("uGain", eGain)
        g.f1("uPointScale", 1f)
        GLES20.glEnable(GLES20.GL_BLEND)
        pass(g, 3f, 1500, false)
        pass(g, 4f, 800, false)
        pass(g, 0f, 22000, false)
        pass(g, 1f, 1300, true)
        pass(g, 2f, 800, false)
        GLES20.glDisable(GLES20.GL_BLEND)
        if (!hdr) return

        // tone-map the accumulated light onto the surface
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, w, h)
        val tm = tonemap ?: return
        tm.use()
        common(tm, t, f, w, h)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, noiseTex)
        tm.i1("uNoise", 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hdrBuf.tex)
        tm.i1("uHdr", 0)
        tm.f1("uExposure", 1.1f)
        drawQuad()
    }

    private fun pass(g: GlProgram, kind: Float, n: Int, dust: Boolean) {
        g.f1("uKind", kind)
        if (dust) GLES20.glBlendFunc(GLES20.GL_ZERO, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        else GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        drawPoints(n)
    }

    /** Uniforms every pass shares; [rw] x [rh] is the size of the target being drawn. */
    private fun common(p: GlProgram, t: Float, f: Float, rw: Int, rh: Int) {
        p.f1("uTime", t)
        p.f1("uFade", f)
        p.f1("uUi", eUi)
        p.f2("uScreen", rw.toFloat(), rh.toFloat())
        val g = glass
        val sx = rw / viewW
        val sy = rh / viewH
        p.f4("uGlass0", g[0] * sx, rh - g[3] * sy, g[2] * sx, rh - g[1] * sy)
        p.f4("uGlass1", g[5] * sx, rh - g[8] * sy, g[7] * sx, rh - g[6] * sy)
        p.f2("uGlassR", g[4] * sy, g[9] * sy)
        p.f1("uGlassOn", if (g[2] > g[0] || g[7] > g[5]) 1f else 0f)
    }

    private fun starGain(s: Scene) = when (s) {
        Scene.COSMOS -> 1f
        Scene.AURORA -> .9f
        Scene.DUSK -> 1f - smooth(-.12f, .45f, sunE)
        else -> 0f
    }

    private fun starCount(s: Scene) = when (s) {
        Scene.COSMOS -> 1500
        Scene.SILK -> 0
        else -> 1100
    }

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val k = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return k * k * (3 - 2 * k)
    }

    private fun drawQuad() {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVbo)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(0)
    }

    private fun drawPoints(n: Int) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, idVbo)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 1, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, n)
        GLES20.glDisableVertexAttribArray(1)
    }

    /** 256x256 random bytes from a fixed seed (the browser lab builds the same table). */
    private fun makeNoise(): Int {
        val data = ByteArray(256 * 256)
        var x = 0x2545F491
        for (i in data.indices) {
            x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
            data[i] = (x and 0xFF).toByte()
        }
        val buf = ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder())
        buf.put(data).position(0)
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, 256, 256, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
        return ids[0]
    }

    private fun upload(vbo: Int, data: FloatArray) {
        val b = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        b.put(data).position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, b, GLES20.GL_STATIC_DRAW)
    }

    private companion object {
        const val TAG = "Lumen"
        const val MAX_POINTS = 30000
        const val STAR_POINTS = 1500
        /** Height of the soft-scene buffer in pixels, finest first; the GPU picks the first one that holds 60 fps. */
        val BUFFER_HEIGHTS = intArrayOf(405, 324, 270, 216)
        /** Height of the galaxy's light buffer, finest first (never above the surface). */
        val GALAXY_HEIGHTS = intArrayOf(540, 450, 360)
    }
}
