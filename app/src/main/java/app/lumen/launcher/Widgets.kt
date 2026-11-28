package app.lumen.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * One motion language for the whole launcher: critically damped curves only.
 * Things arrive quickly and settle softly; nothing bounces or wobbles.
 */
object Motion {
    /** Emphasised decelerate: quick start, long soft landing, no overshoot. */
    val EASE = PathInterpolator(0.2f, 0f, 0f, 1f)
    /** Symmetric ease for fades and cross-fades. */
    val SOFT = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    const val FOCUS_MS = 320L
    const val SCROLL_MS = 480
}

/** Clock whose changing digits glide into place; the colon stays still. */
class RollingClock @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textSize = 76f
        setShadowLayer(22f, 0f, 3f, 0x55000000)
    }
    private val chars = CharArray(5) { ' ' }
    private val prev = CharArray(5) { ' ' }
    private val progress = FloatArray(5) { 1f }
    private val anims = arrayOfNulls<ValueAnimator>(5)

    var textSize: Float
        get() = paint.textSize
        set(v) { paint.textSize = v; requestLayout(); invalidate() }

    fun setTypeface(tf: Typeface) { paint.typeface = tf; requestLayout(); invalidate() }

    fun setTime(text: String, animate: Boolean) {
        for (i in 0 until 5) {
            val c = text.getOrElse(i) { ' ' }
            if (c == chars[i]) continue
            prev[i] = chars[i]
            chars[i] = c
            anims[i]?.cancel()
            if (!animate || prev[i] == ' ' || !isAttachedToWindow) { progress[i] = 1f; continue }
            progress[i] = 0f
            anims[i] = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 700
                startDelay = (4 - i) * 60L
                interpolator = Motion.EASE
                addUpdateListener { progress[i] = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        anims.forEach { it?.cancel() }
        super.onDetachedFromWindow()
    }

    private val digitW get() = paint.measureText("0")
    private val colonW get() = paint.measureText(":") * 1.15f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fm = paint.fontMetrics
        setMeasuredDimension((digitW * 4 + colonW).toInt() + 2, (fm.descent - fm.ascent).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val fm = paint.fontMetrics
        val lineH = fm.descent - fm.ascent
        val base = -fm.ascent
        var x = 0f
        for (i in 0 until 5) {
            if (i == 2) {
                paint.alpha = 190
                canvas.drawText(":", x + colonW * .06f, base - lineH * .04f, paint)
                paint.alpha = 255
                x += colonW
                continue
            }
            val p = progress[i]
            canvas.save()
            canvas.clipRect(x - 4, 0f, x + digitW + 4, height.toFloat())
            if (p < 1f && prev[i] != ' ') {
                paint.alpha = ((1 - p) * 255).toInt()
                canvas.drawText(prev[i].toString(), x, base - p * lineH * .45f, paint)
            }
            paint.alpha = (p * 255).toInt()
            canvas.drawText(chars[i].toString(), x, base + (1 - p) * lineH * .45f, paint)
            paint.alpha = 255
            canvas.restore()
            x += digitW
        }
    }
}

/**
 * Glass surface: a faint vertical sheen, a hairline edge and a bright rim
 * along the top, like light catching the edge of a glass plate. [dark] adds a
 * smoky base so text on it stays readable over anything behind.
 */
class GlassDrawable(
    private val radius: Float,
    private val hairline: Float,
    private val strength: Float = 1f,
    private val dark: Float = 0f,
) : Drawable() {
    private val base = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    override fun onBoundsChange(b: android.graphics.Rect) {
        val a = strength
        base.color = Color.argb((dark.coerceIn(0f, 1f) * 255).toInt(), 10, 12, 20)
        fill.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
            argb(.10f * a), argb(.03f * a), Shader.TileMode.CLAMP)
        edge.strokeWidth = hairline
        edge.color = argb(.12f * a)
        rim.strokeWidth = hairline
        rim.shader = LinearGradient(b.left.toFloat(), 0f, b.right.toFloat(), 0f,
            intArrayOf(0, argb(.34f * a), argb(.34f * a), 0), floatArrayOf(0f, .3f, .7f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        rect.set(bounds)
        val r = if (radius < 0) rect.height() / 2 else radius
        if (dark > 0f) canvas.drawRoundRect(rect, r, r, base)
        canvas.drawRoundRect(rect, r, r, fill)
        rect.inset(hairline / 2, hairline / 2)
        canvas.drawRoundRect(rect, r, r, edge)
        canvas.save()
        canvas.clipRect(rect.left, rect.top - hairline, rect.right, rect.top + min(r, rect.height() / 2) * .9f)
        canvas.drawRoundRect(rect, r, r, rim)
        canvas.restore()
    }

    private fun argb(a: Float) = Color.argb((a.coerceIn(0f, 1f) * 255).toInt(), 255, 255, 255)
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A soft, pre-blurred rounded rectangle, tinted per card to make it glow. */
object Glow {
    private var cached: Bitmap? = null

    fun bitmap(): Bitmap = cached ?: make().also { cached = it }

    private fun make(): Bitmap {
        val w = 120
        val h = 80
        val pad = 26f
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).drawRoundRect(RectF(pad, pad, w - pad, h - pad), 9f, 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        val a = IntArray(w * h) { px[it] ushr 24 }
        repeat(3) { boxBlur(a, w, h, 8) }
        for (i in px.indices) px[i] = (a[i] shl 24) or 0xFFFFFF
        b.setPixels(px, 0, w, 0, 0, w, h)
        return b
    }
}

/**
 * Monochrome weather symbol with a slow, quiet motion (drifting cloud,
 * falling rain or snow). It only animates while it is actually on screen.
 */
class WeatherIconView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    enum class Kind { CLEAR_DAY, CLEAR_NIGHT, PARTLY_DAY, PARTLY_NIGHT, CLOUDY, FOG, RAIN, SNOW, THUNDER }

    var kind = Kind.CLOUDY
        set(v) {
            field = v
            update()
            invalidate()
        }

    /**
     * Only rain, snow and fog move (the motion is what tells them apart); sun,
     * moon and clouds stand still. false = always still, for places where a
     * moving icon would force the whole screen to be composed 60 times a second
     * (over the 4K videos of the showcase).
     */
    var animated = true
        set(v) {
            field = v
            update()
        }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = Color.WHITE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val path = Path()
    private val oval = RectF()
    // the two crescents never change: cut out once instead of every frame
    private val moonBig = crescent(12f, 12f, 6.5f)
    private val moonSmall = crescent(9f, 9f, 4.3f)
    private var t = 0f
    private var anim: ValueAnimator? = null
    private var shown = false

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        update()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun update() {
        if (shown && animated && kind in MOVING) start() else stop()
    }

    private fun start() {
        if (anim != null) return
        anim = ValueAnimator.ofFloat(0f, 1000f).apply {
            duration = 1_000_000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun stop() {
        anim?.cancel()
        anim = null
    }

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height) / 24f
        canvas.save()
        canvas.translate((width - 24 * s) / 2, (height - 24 * s) / 2)
        canvas.scale(s, s)
        stroke.strokeWidth = 1.5f
        when (kind) {
            Kind.CLEAR_DAY -> sun(canvas, 12f, 12f, 4f)
            Kind.CLEAR_NIGHT -> canvas.drawPath(moonBig, fill)
            Kind.PARTLY_DAY -> { sun(canvas, 9f, 9f, 3.2f); cloud(canvas, 13.5f, 15f, 1f, 0f, 1f) }
            Kind.PARTLY_NIGHT -> { canvas.drawPath(moonSmall, fill); cloud(canvas, 13.5f, 15f, 1f, 0f, 1f) }
            Kind.CLOUDY -> { cloud(canvas, 9.5f, 10f, .75f, 1.3f, .45f); cloud(canvas, 13.5f, 14.5f, 1f, 0f, 1f) }
            Kind.FOG -> fog(canvas)
            Kind.RAIN -> { cloud(canvas, 12f, 10f, 1f, 0f, 1f); rain(canvas) }
            Kind.SNOW -> { cloud(canvas, 12f, 10f, 1f, 0f, 1f); snow(canvas) }
            Kind.THUNDER -> { cloud(canvas, 12f, 10f, 1f, 0f, 1f); bolt(canvas) }
        }
        canvas.restore()
    }

    private fun sun(c: Canvas, x: Float, y: Float, r: Float) {
        c.drawCircle(x, y, r, fill)
        stroke.alpha = 200
        for (i in 0 until 8) {
            val a = Math.toRadians((i * 45).toDouble())
            val r1 = r + 2f
            val r2 = r + 3.6f
            c.drawLine(x + r1 * cos(a).toFloat(), y + r1 * sin(a).toFloat(), x + r2 * cos(a).toFloat(), y + r2 * sin(a).toFloat(), stroke)
        }
        stroke.alpha = 255
    }

    private fun crescent(x: Float, y: Float, r: Float): Path {
        val p = Path()
        p.addCircle(x, y, r, Path.Direction.CW)
        val cut = Path()
        cut.addCircle(x + r * .55f, y - r * .35f, r * .85f, Path.Direction.CW)
        p.op(cut, Path.Op.DIFFERENCE)
        return p
    }

    private fun cloud(c: Canvas, cx: Float, cy: Float, scale: Float, phase: Float, alpha: Float) {
        val dx = sin(phase) * .6f
        c.save()
        c.translate(cx + dx, cy)
        c.scale(scale, scale)
        path.reset()
        path.addCircle(-3.2f, 1.2f, 3.2f, Path.Direction.CW)
        path.addCircle(.6f, -1.4f, 4.4f, Path.Direction.CW)
        path.addCircle(4.4f, 1.4f, 3f, Path.Direction.CW)
        oval.set(-6.4f, 1f, 7.4f, 4.4f)
        path.addRoundRect(oval, 1.7f, 1.7f, Path.Direction.CW)
        fill.alpha = (alpha * 235).toInt()
        c.drawPath(path, fill)
        fill.alpha = 255
        c.restore()
    }

    private fun rain(c: Canvas) {
        for (i in 0 until 4) {
            val p = ((t * .9f + i * .27f) % 1f)
            val x = 7.5f + i * 3.1f - p * .8f
            val y = 15.5f + p * 6f
            stroke.alpha = ((1 - p) * 210).toInt()
            c.drawLine(x, y, x - .5f, y + 2f, stroke)
        }
        stroke.alpha = 255
    }

    private fun snow(c: Canvas) {
        for (i in 0 until 5) {
            val p = ((t * .3f + i * .21f) % 1f)
            val x = 6.5f + i * 2.8f + sin(t * 1.1f + i) * .6f
            val y = 15.5f + p * 7f
            fill.alpha = ((1 - p * .8f) * 255).toInt()
            c.drawCircle(x, y, .8f, fill)
        }
        fill.alpha = 255
    }

    private fun bolt(c: Canvas) {
        path.reset()
        path.moveTo(12.5f, 13.5f); path.lineTo(9.6f, 18.5f); path.lineTo(12f, 18.5f)
        path.lineTo(10.6f, 23f); path.lineTo(15f, 16.8f); path.lineTo(12.5f, 16.8f); path.close()
        c.drawPath(path, fill)
    }

    private fun fog(c: Canvas) {
        stroke.alpha = 200
        for (i in 0 until 4) {
            val dx = sin(t * .5f + i * 1.3f) * 1f
            val y = 7.5f + i * 3.2f
            c.drawLine(4f + dx + (i % 2) * 1.5f, y, 20f + dx - (i % 2) * 2f, y, stroke)
        }
        stroke.alpha = 255
    }

    companion object {
        private val MOVING = setOf(Kind.RAIN, Kind.SNOW, Kind.FOG)

        fun kindFor(code: Int, isDay: Boolean): Kind = when (code) {
            0, 1 -> if (isDay) Kind.CLEAR_DAY else Kind.CLEAR_NIGHT
            2 -> if (isDay) Kind.PARTLY_DAY else Kind.PARTLY_NIGHT
            3 -> Kind.CLOUDY
            45, 48 -> Kind.FOG
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> Kind.RAIN
            71, 73, 75, 77, 85, 86 -> Kind.SNOW
            95, 96, 99 -> Kind.THUNDER
            else -> Kind.CLOUDY
        }
    }
}


/**
 * Frosted glass for Android 11, where a view cannot blur what lies behind it.
 * When a panel opens, the home screen is drawn once at 1/8 size and blurred
 * with its transparency intact, so the live scene keeps moving behind the
 * blurred cards; it replaces the sharp home screen until the panel closes.
 * (Idea from a review by Gemini; this version keeps the alpha channel.)
 */
class BackdropBlurView(context: Context) : View(context) {
    // A light dim, so a panel on top reads cleanly; transparent areas stay untouched.
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = android.graphics.LightingColorFilter(0xC4C4C4, 0) }
    private val dst = android.graphics.Rect()
    private var bmp: Bitmap? = null

    init {
        visibility = GONE
        alpha = 0f
    }

    fun showOver(target: View) {
        val w = target.width / 8
        val h = target.height / 8
        if (w < 8 || h < 8) return
        val b = bmp?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp?.recycle(); bmp = it }
        b.eraseColor(Color.TRANSPARENT)
        val c = Canvas(b)
        c.scale(w / target.width.toFloat(), h / target.height.toFloat())
        runCatching { target.draw(c) }
        blur(b, 4)
        animate().cancel()
        visibility = VISIBLE
        animate().alpha(1f).setDuration(260).setInterpolator(Motion.EASE).start()
        invalidate()
    }

    fun hide() {
        animate().cancel()
        animate().alpha(0f).setDuration(220).setInterpolator(Motion.EASE).withEndAction { visibility = GONE }.start()
    }

    override fun onDraw(canvas: Canvas) {
        val b = bmp ?: return
        dst.set(0, 0, width, height)
        canvas.drawBitmap(b, null, dst, paint)
    }

    override fun onDetachedFromWindow() {
        bmp?.recycle()
        bmp = null
        super.onDetachedFromWindow()
    }

    // scratch arrays, kept between panels (the size only changes with the screen)
    private var px = IntArray(0)
    private var ch = Array(4) { IntArray(0) }
    private var tmp = IntArray(0)

    /** Box blur (3 passes) on premultiplied colour, so transparent areas leave no dark fringes. */
    private fun blur(b: Bitmap, r: Int) {
        val w = b.width
        val h = b.height
        val n = w * h
        if (px.size != n) {
            px = IntArray(n)
            ch = Array(4) { IntArray(n) }
            tmp = IntArray(n)
        }
        val (a, rr, gg, bb) = ch
        b.getPixels(px, 0, w, 0, 0, w, h)
        for (i in 0 until n) {
            val c = px[i]
            val al = c ushr 24
            a[i] = al
            rr[i] = ((c shr 16) and 0xFF) * al / 255
            gg[i] = ((c shr 8) and 0xFF) * al / 255
            bb[i] = (c and 0xFF) * al / 255
        }
        for (k in ch) repeat(3) { boxBlur(k, w, h, r, tmp) }
        for (i in 0 until n) {
            val al = a[i]
            px[i] = if (al == 0) 0 else (al shl 24) or
                ((rr[i] * 255 / al).coerceAtMost(255) shl 16) or
                ((gg[i] * 255 / al).coerceAtMost(255) shl 8) or
                (bb[i] * 255 / al).coerceAtMost(255)
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
    }
}

/** One pass of a box blur over one channel (horizontal, then vertical). [tmp] is scratch space of the same size. */
internal fun boxBlur(a: IntArray, w: Int, h: Int, r: Int, tmp: IntArray = IntArray(a.size)) {
    val div = 2 * r + 1
    for (y in 0 until h) {
        var sum = 0
        for (i in -r..r) sum += a[y * w + i.coerceIn(0, w - 1)]
        for (x in 0 until w) {
            tmp[y * w + x] = sum / div
            sum += a[y * w + (x + r + 1).coerceAtMost(w - 1)] - a[y * w + (x - r).coerceAtLeast(0)]
        }
    }
    for (x in 0 until w) {
        var sum = 0
        for (i in -r..r) sum += tmp[i.coerceIn(0, h - 1) * w + x]
        for (y in 0 until h) {
            a[y * w + x] = sum / div
            sum += tmp[(y + r + 1).coerceAtMost(h - 1) * w + x] - tmp[(y - r).coerceAtLeast(0) * w + x]
        }
    }
}
