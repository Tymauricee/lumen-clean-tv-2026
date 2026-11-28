package app.lumen.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

/**
 * Horizontal row that keeps the focused card pinned on the left keyline.
 * The content glides under a stationary focus instead of the focus jumping
 * around, which is what makes D-pad navigation feel calm.
 */
class KeylineLayoutManager(context: Context) : LinearLayoutManager(context, HORIZONTAL, false) {

    init {
        isItemPrefetchEnabled = true
        initialPrefetchItemCount = 6
    }

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView,
        child: View,
        rect: Rect,
        immediate: Boolean,
        focusedChildVisible: Boolean,
    ): Boolean {
        val dx = child.left - paddingLeft
        if (dx == 0) return false
        if (immediate) parent.scrollBy(dx, 0)
        else parent.smoothScrollBy(dx, 0, Motion.EASE, Motion.SCROLL_MS)
        return true
    }

    override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
        extraLayoutSpace[0] = width / 2
        extraLayoutSpace[1] = width
    }
}

/**
 * App cards with the app's own banner (or its icon on a gradient in the app's
 * colour). Focus is one calm gesture: the card grows a little, brightens and
 * casts a soft glow in its own colour. Nothing tilts, bounces or keeps moving.
 */
class AppAdapter(
    private val size: Size,
    private val loader: ArtLoader,
    private val onClick: (AppEntry, View) -> Unit,
    private val onLongClick: (AppEntry) -> Unit,
    private val onFocus: (AppEntry, Int) -> Unit,
) : ListAdapter<AppEntry, AppAdapter.Holder>(DIFF) {

    enum class Size(val w: Int, val h: Int, val radius: Float, val gap: Int, val scale: Float) {
        LARGE(200, 112, 13f, 20, 1.08f),
        SMALL(112, 63, 9f, 13, 1.1f),
    }

    init {
        setHasStableIds(true)
    }

    /** Applies the list (diffed off the main thread) and runs [done] once it is visible to the RecyclerView. */
    fun submit(list: List<AppEntry>, done: (() -> Unit)? = null) = submitList(list) { done?.invoke() }

    override fun getItemId(position: Int) = getItem(position).key.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
        val d = parent.resources.displayMetrics.density
        view.findViewById<View>(R.id.tilt).layoutParams.apply {
            width = (size.w * d).toInt(); height = (size.h * d).toInt()
        }
        if (size == Size.SMALL) {
            view.findViewById<View>(R.id.icon).layoutParams.apply { width = (30 * d).toInt(); height = (30 * d).toInt() }
            view.findViewById<TextView>(R.id.name).visibility = View.GONE
        } else {
            view.findViewById<View>(R.id.label).visibility = View.GONE
        }
        (view.layoutParams as ViewGroup.MarginLayoutParams).marginEnd = (size.gap * d).toInt()
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    inner class Holder(view: View) : RecyclerView.ViewHolder(view), View.OnFocusChangeListener {
        private val lift: View = view.findViewById(R.id.tilt)
        private val glow: ImageView = view.findViewById(R.id.glow)
        private val card: View = view.findViewById(R.id.card)
        private val banner: ImageView = view.findViewById(R.id.banner)
        private val icon: ImageView = view.findViewById(R.id.icon)
        private val name: TextView = view.findViewById(R.id.name)
        private val dim: View = view.findViewById(R.id.dim)
        private val rim: View = view.findViewById(R.id.rim)
        private val label: TextView = view.findViewById(R.id.label)
        private val d = view.resources.displayMetrics.density
        private val radius = size.radius * d
        private var entry: AppEntry? = null

        init {
            card.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, radius)
            }
            card.clipToOutline = true
            rim.background = GradientDrawable().apply {
                cornerRadius = radius
                setStroke((1 * d).toInt().coerceAtLeast(1), 0x1FFFFFFF)
            }
            glow.setImageBitmap(Glow.bitmap())
            glow.scaleX = 1.45f; glow.scaleY = 1.6f
            view.onFocusChangeListener = this
            view.setOnClickListener { entry?.let { onClick(it, card) } }
            view.setOnLongClickListener { entry?.let(onLongClick); true }
        }

        fun bind(e: AppEntry) {
            entry = e
            label.text = e.label
            name.text = e.label
            itemView.contentDescription = e.label
            banner.setImageDrawable(null)
            icon.setImageDrawable(null)
            name.visibility = View.GONE
            card.background = GradientDrawable().apply { setColor(0x1AFFFFFF) }
            applyFocus(itemView.isFocused, animate = false)
            loader.load(e) { art ->
                if (entry?.key != e.key) return@load
                glow.setColorFilter(art.color, PorterDuff.Mode.SRC_IN)
                if (art.isBanner) {
                    card.background = GradientDrawable().apply { setColor(Color.BLACK) }
                    banner.setImageDrawable(loader.copy(art))
                } else {
                    card.background = iconBackground(art.color)
                    icon.setImageDrawable(loader.copy(art))
                    if (size == Size.LARGE) name.visibility = View.VISIBLE
                }
                val pos = bindingAdapterPosition
                if (itemView.isFocused && pos != RecyclerView.NO_POSITION) onFocus(e, pos)
            }
        }

        /** Deep gradient in the app's own colour, lit softly from the top left. */
        private fun iconBackground(c: Int): GradientDrawable {
            return GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                colors = intArrayOf(blend(c, Color.WHITE, .18f), blend(c, 0xFF04050A.toInt(), .45f), blend(c, 0xFF04050A.toInt(), .82f))
                gradientRadius = size.w * d * 1.25f
                setGradientCenter(.12f, 0f)
            }
        }

        override fun onFocusChange(v: View, hasFocus: Boolean) {
            applyFocus(hasFocus, animate = true)
            val pos = bindingAdapterPosition
            if (hasFocus && pos != RecyclerView.NO_POSITION) entry?.let { onFocus(it, pos) }
        }

        private fun applyFocus(focused: Boolean, animate: Boolean) {
            val scale = if (focused) size.scale else 1f
            val glowA = if (focused) .55f else 0f
            val dimA = if (focused) 0f else .34f
            val labelA = if (focused && size == Size.SMALL) 1f else 0f
            itemView.translationZ = if (focused) 6f * d else 0f
            if (!animate) {
                lift.scaleX = scale; lift.scaleY = scale
                glow.alpha = glowA; dim.alpha = dimA; label.alpha = labelA
                return
            }
            lift.animate().scaleX(scale).scaleY(scale).setDuration(Motion.FOCUS_MS).setInterpolator(Motion.EASE).start()
            glow.animate().alpha(glowA).setDuration(Motion.FOCUS_MS).setInterpolator(Motion.EASE).start()
            dim.animate().alpha(dimA).setDuration(Motion.FOCUS_MS).setInterpolator(Motion.EASE).start()
            label.animate().alpha(labelA).setDuration(Motion.FOCUS_MS).setInterpolator(Motion.EASE).start()
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<AppEntry>() {
            override fun areItemsTheSame(a: AppEntry, b: AppEntry) = a.key == b.key
            override fun areContentsTheSame(a: AppEntry, b: AppEntry) = a == b
        }

        fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
        )
    }
}
