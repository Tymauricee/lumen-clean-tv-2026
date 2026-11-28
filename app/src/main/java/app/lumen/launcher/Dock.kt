package app.lumen.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

enum class Glyph { SHOWCASE, INPUT, PROJECTOR, WIFI, BLUETOOTH, SETTINGS, LUMEN }

/** Monochrome line icons in a 24x24 box, drawn still (the dock itself is the only motion). */
object Glyphs {
    private val path = Path()
    private val rect = RectF()

    fun draw(c: Canvas, g: Glyph, s: Paint, f: Paint) {
        when (g) {
            Glyph.SHOWCASE -> {
                sparkle(c, 11.5f, 12.8f, 7.6f, s)
                sparkle(c, 18.6f, 5.4f, 2.8f, s)
            }
            Glyph.INPUT -> {
                rect.set(3f, 4.5f, 21f, 16.5f)
                c.drawRoundRect(rect, 2.2f, 2.2f, s)
                c.drawLine(9f, 20f, 15f, 20f, s)
                c.drawLine(12f, 7.4f, 12f, 12.6f, s)
                path.reset(); path.moveTo(9.6f, 10.4f); path.lineTo(12f, 12.8f); path.lineTo(14.4f, 10.4f)
                c.drawPath(path, s)
            }
            Glyph.PROJECTOR -> {
                // keystone: a slightly tapered picture
                path.reset()
                path.moveTo(7.2f, 6f); path.lineTo(16.8f, 6f)
                path.lineTo(20f, 18f); path.lineTo(4f, 18f); path.close()
                c.drawPath(path, s)
                c.drawCircle(12f, 12f, 2.3f, s)
                c.drawLine(8f, 21f, 16f, 21f, s)
            }
            Glyph.WIFI -> {
                for (i in 0..2) {
                    val r = 3.4f + i * 3.6f
                    rect.set(12f - r, 19f - r, 12f + r, 19f + r)
                    c.drawArc(rect, 225f, 90f, false, s)
                }
                f.alpha = s.alpha
                c.drawCircle(12f, 19f, 1.25f, f)
            }
            Glyph.BLUETOOTH -> {
                path.reset()
                path.moveTo(7.5f, 7.6f); path.lineTo(16.5f, 16f); path.lineTo(12f, 20.5f); path.lineTo(12f, 3.5f)
                path.lineTo(16.5f, 8f); path.lineTo(7.5f, 16.4f)
                c.drawPath(path, s)
            }
            Glyph.SETTINGS -> {
                for (i in 0..2) {
                    val y = SLIDER_Y[i]
                    val x = SLIDER_X[i]
                    c.drawLine(4f, y, x - 2.3f, y, s)
                    c.drawLine(x + 2.3f, y, 20f, y, s)
                    c.drawCircle(x, y, 2.2f, s)
                }
            }
            Glyph.LUMEN -> {
                c.drawCircle(12f, 12f, 7f, s)
                c.drawCircle(12f, 12f, 2.4f, f)
                c.drawCircle(19f, 12f, 1.4f, f)
            }
        }
    }

    private val SLIDER_Y = floatArrayOf(7f, 12f, 17f)
    private val SLIDER_X = floatArrayOf(9f, 15f, 7.5f)

    private fun sparkle(c: Canvas, x: Float, y: Float, r: Float, p: Paint) {
        val k = r * .2f
        path.reset()
        path.moveTo(x, y - r)
        path.quadTo(x + k, y - k, x + r, y)
        path.quadTo(x + k, y + k, x, y + r)
        path.quadTo(x - k, y + k, x - r, y)
        path.quadTo(x - k, y - k, x, y - r)
        path.close()
        c.drawPath(path, p)
    }
}

/**
 * The glass dock: one focusable view with its own selection. A white bubble
 * glides to the selected icon (stretching slightly while it travels); the icon
 * on the bubble turns dark. Monochrome throughout, no colour gradients.
 */
class DockView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var items: List<Glyph> = emptyList()
        set(v) { field = v; requestLayout(); invalidate() }

    var onSelect: ((Int) -> Unit)? = null
    var onActivate: ((Int) -> Unit)? = null
    var selected = 0
        private set

    private val d = context.resources.displayMetrics.density
    private val itemSize = 36 * d
    private val gap = 6 * d
    private val pad = 6 * d
    private val glass = GlassDrawable(-1f, 1 * d, 1.15f)
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 1.75f
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    private var bubbleX = 0f
    private var stretch = 0f
    private var focusAmount = 0f
    private var moveAnim: ValueAnimator? = null
    private var focusAnim: ValueAnimator? = null

    override fun onDetachedFromWindow() {
        moveAnim?.cancel()
        focusAnim?.cancel()
        super.onDetachedFromWindow()
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        isSoundEffectsEnabled = false
        defaultFocusHighlightEnabled = false
    }

    private fun slotX(i: Int) = pad + i * (itemSize + gap)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val n = max(1, items.size)
        setMeasuredDimension((pad * 2 + n * itemSize + (n - 1) * gap).toInt(), (pad * 2 + itemSize).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        glass.setBounds(0, 0, w, h)
        bubbleX = slotX(selected)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        focusAnim?.cancel()
        focusAnim = ValueAnimator.ofFloat(focusAmount, if (gainFocus) 1f else 0f).apply {
            duration = Motion.FOCUS_MS
            interpolator = Motion.EASE
            addUpdateListener { focusAmount = it.animatedValue as Float; invalidate() }
            start()
        }
        if (gainFocus) onSelect?.invoke(selected)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (selected > 0) select(selected - 1); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (selected < items.size - 1) select(selected + 1); return true }
            KeyEvent.KEYCODE_DPAD_UP -> return true
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (event.repeatCount == 0) onActivate?.invoke(selected)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    fun select(i: Int) {
        val from = bubbleX
        val to = slotX(i)
        selected = i
        moveAnim?.cancel()
        moveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = LinearInterpolator()
            addUpdateListener {
                val p = it.animatedValue as Float
                bubbleX = from + (to - from) * Motion.EASE.getInterpolation(p)
                stretch = sin(PI.toFloat() * p) * (if (abs(to - from) > 1) .55f else 0f)
                invalidate()
            }
            start()
        }
        onSelect?.invoke(i)
    }

    /** Rectangle of the dock in window coordinates, for the glass frosting in the shader. */
    fun windowRect(out: FloatArray, offset: Int, loc: IntArray) {
        getLocationInWindow(loc)
        out[offset] = loc[0].toFloat()
        out[offset + 1] = loc[1].toFloat()
        out[offset + 2] = loc[0] + width.toFloat()
        out[offset + 3] = loc[1] + height.toFloat()
        out[offset + 4] = height / 2f
    }

    override fun onDraw(canvas: Canvas) {
        glass.draw(canvas)
        val fa = focusAmount.coerceIn(0f, 1f)
        // bubble
        if (fa > .01f) {
            val grow = 18 * d * stretch
            val left = bubbleX - grow * .5f
            val top = pad
            val sz = itemSize * (.9f + .1f * fa.coerceAtMost(1f))
            val off = (itemSize - sz) / 2
            bubblePaint.alpha = (255 * fa).toInt()
            canvas.drawRoundRect(left + off, top + off, left + off + sz + grow, top + off + sz, sz / 2, sz / 2, bubblePaint)
        }
        // icons
        val s = itemSize / 24f * .62f
        for (i in items.indices) {
            val g = items[i]
            val cx = slotX(i) + itemSize / 2
            val cy = pad + itemSize / 2
            val onBubble = i == selected && fa > .5f
            canvas.save()
            canvas.translate(cx - 12 * s, cy - 12 * s)
            canvas.scale(s, s)
            val ink = if (onBubble) 0xFF0B0D14.toInt() else 0xD9FFFFFF.toInt()
            stroke.color = ink; fill.color = ink
            stroke.strokeWidth = 1.75f
            Glyphs.draw(canvas, g, stroke, fill)
            canvas.restore()
        }
    }
}
