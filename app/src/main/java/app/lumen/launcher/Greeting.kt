package app.lumen.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

/**
 * A headline revealed by a soft light front that travels from left to right
 * while the line settles upwards. The whole line is drawn in one call, so the
 * font's kerning stays intact.
 */
class RevealText @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        letterSpacing = -.025f
    }
    // a unit gradient (opaque -> transparent over x = 0..1), moved by a matrix: no allocation per frame
    private val front = LinearGradient(0f, 0f, 1f, 0f, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
    private val frontMatrix = android.graphics.Matrix()
    private var text = ""
    private var progress = 1f
    private var anim: ValueAnimator? = null

    /** The size the line is set in; a line too long for the screen is drawn smaller. */
    var textSizePx: Float
        get() = baseSize
        set(v) { baseSize = v; paint.textSize = v; requestLayout() }
    private var baseSize = paint.textSize

    val durationMs = 1400L

    fun play(t: String, delay: Long) {
        text = t
        progress = 0f
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            startDelay = delay
            interpolator = Motion.EASE
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
        requestLayout()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val max = MeasureSpec.getSize(widthMeasureSpec)
        // a long name: the line gets smaller rather than cut off
        paint.textSize = baseSize
        if (max > 0) {
            val full = paint.measureText(text) + paint.textSize * .2f
            if (full > max) paint.textSize = baseSize * max / full
        }
        val fm = paint.fontMetrics
        val want = (paint.measureText(text) + paint.textSize * .2f).toInt()
        setMeasuredDimension(if (max > 0) min(want, max) else want, ((fm.descent - fm.ascent) * 1.2f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (text.isEmpty() || progress <= 0f) return
        val fm = paint.fontMetrics
        val base = -fm.ascent + (fm.descent - fm.ascent) * .08f
        val w = paint.measureText(text)
        val feather = w * .35f
        // the light front: fully visible behind it, fading out over 2 x [feather] ahead of it
        val x = -feather + progress * (w + feather * 2)
        frontMatrix.setScale(feather * 2, 1f)
        frontMatrix.postTranslate(x - feather, 0f)
        front.setLocalMatrix(frontMatrix)
        paint.shader = front
        canvas.save()
        canvas.translate(0f, (1 - progress) * paint.textSize * .18f)
        canvas.drawText(text, 0f, base, paint)
        canvas.restore()
        paint.shader = null
    }
}

/**
 * The welcome sequence: the date, a greeting, today's weather and up to three
 * facts that matter today. Shown when the projector is switched on or when
 * you come back after a long standby; any key dismisses it.
 */
class GreetingOverlay(context: Context) : FrameLayout(context) {
    private val d = resources.displayMetrics.density
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val kicker = text(9.5f, 0x99FFFFFF.toInt(), "sans-serif-medium").apply { letterSpacing = .24f; isAllCaps = true }
    private val title = RevealText(context).apply { textSizePx = sp(52f) }
    private val weatherRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val wIcon = WeatherIconView(context)
    private val wTemp = text(30f, Color.WHITE, "sans-serif-light")
    private val wDesc = text(12.5f, 0xE6FFFFFF.toInt(), "sans-serif-medium")
    private val wMore = text(10.5f, 0x99FFFFFF.toInt(), "sans-serif")
    private val hints = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var done: (() -> Unit)? = null
    private val dismissRunnable = Runnable { dismiss(false) }
    var showing = false
        private set

    init {
        visibility = GONE
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START)
        lp.marginStart = (64 * d).toInt()
        lp.marginEnd = (64 * d).toInt()
        addView(content, lp)
        content.addView(kicker, wrap())
        content.addView(title, wrap(2f))
        weatherRow.addView(wIcon, LinearLayout.LayoutParams((36 * d).toInt(), (36 * d).toInt()))
        weatherRow.addView(wTemp, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = (12 * d).toInt() })
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(wDesc, wrap())
        col.addView(wMore, wrap())
        weatherRow.addView(col, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = (16 * d).toInt() })
        content.addView(weatherRow, wrap(10f))
        content.addView(hints, wrap(22f))
    }

    private fun wrap(top: Float = 0f) =
        LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (top * d).toInt() }

    private fun text(sizeSp: Float, color: Int, family: String) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = Typeface.create(family, Typeface.NORMAL)
        setShadowLayer(14f, 0f, 2f, 0x4D000000)
    }

    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    fun show(now: LocalDateTime, greeting: String, w: Weather?, place: String, list: List<Hint>, onDone: () -> Unit) {
        removeCallbacks(dismissRunnable)
        done = onDone
        showing = true
        visibility = VISIBLE
        alpha = 1f
        content.animate().cancel()   // a fade-out still running would hide the new greeting when it ends
        content.alpha = 1f
        content.translationY = 0f

        kicker.text = now.format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMANY))
        enter(kicker, 200)
        title.play(greeting, 420)

        val after = 420 + title.durationMs * 2 / 3
        if (w != null) {
            weatherRow.visibility = VISIBLE
            wIcon.kind = WeatherIconView.kindFor(w.now.code, w.now.isDay)
            wTemp.text = Weather.deg(w.now.temp)
            wDesc.text = Weather.describe(w.now.code, w.now.isDay) + "  ·  gefühlt " + Weather.deg(w.now.feels)
            val day = w.day(now.toLocalDate())
            wMore.text = listOfNotNull(
                day?.let { "${Weather.deg(it.min)} bis ${Weather.deg(it.max)}" },
                place.takeIf { it.isNotEmpty() },
            ).joinToString("  ·  ")
            enter(weatherRow, after)
        } else {
            weatherRow.visibility = GONE
        }

        hints.removeAllViews()
        list.forEachIndexed { i, h ->
            val row = hintRow(h)
            hints.addView(row, wrap(if (i == 0) 0f else 10f))
            enter(row, after + 380 + i * 160L)
        }
        postDelayed(dismissRunnable, after + 6500 + list.size * 1200L)
    }

    /** Typography only: a small topic line, the statement, the detail. */
    private fun hintRow(h: Hint): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GlassDrawable(14 * d, 1 * d, 1f, dark = .35f)
            setPadding((16 * d).toInt(), (10 * d).toInt(), (22 * d).toInt(), (11 * d).toInt())
        }
        row.addView(text(9f, 0x8CFFFFFF.toInt(), "sans-serif-medium").apply { this.text = h.topic; letterSpacing = .22f; isAllCaps = true }, wrap())
        row.addView(text(13f, Color.WHITE, "sans-serif-medium").apply { this.text = h.title }, wrap(2f))
        if (h.detail.isNotEmpty()) row.addView(text(10.5f, 0xA6FFFFFF.toInt(), "sans-serif").apply { this.text = h.detail }, wrap())
        return row
    }

    private fun enter(v: View, delay: Long) {
        v.alpha = 0f
        v.translationY = 10 * d
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(700).setInterpolator(Motion.EASE).start()
    }

    /** Fade out and hand over to the home screen. */
    fun dismiss(fast: Boolean) {
        if (!showing) return
        showing = false
        removeCallbacks(dismissRunnable)
        content.animate().alpha(0f).translationY(-14 * d)
            .setStartDelay(0).setDuration(if (fast) 300 else 700).setInterpolator(Motion.EASE)
            .withEndAction { visibility = GONE }
            .start()
        done?.invoke()
        done = null
    }

    fun cancel() {
        removeCallbacks(dismissRunnable)
        showing = false
        done = null
        visibility = GONE
    }
}
