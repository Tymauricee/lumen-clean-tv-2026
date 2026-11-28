package app.lumen.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

private fun Context.label(sizeSp: Float, color: Int, family: String = "sans-serif") = TextView(this).apply {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(color)
    typeface = Typeface.create(family, Typeface.NORMAL)
}

/**
 * Anything that sits above the home screen and takes the keys while it is open.
 * [open] turns false the moment [close] is called, not when the fade-out ends,
 * so whoever reacts to the close already sees it closed.
 */
interface Modal {
    val open: Boolean
    fun close()
}

/** A pill button in the glass language: white when focused, OK presses it. */
class GlassButton(context: Context, text: String, action: () -> Unit) : TextView(context) {
    private val d = resources.displayMetrics.density
    private val bg = GradientDrawable().apply { cornerRadius = 100 * d }

    init {
        id = View.generateViewId()
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        isFocusable = true
        isSoundEffectsEnabled = false
        defaultFocusHighlightEnabled = false
        background = bg
        setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        paint(false)
        setOnFocusChangeListener { _, f -> paint(f) }
        setOnClickListener { action() }
    }

    private fun paint(focused: Boolean) {
        bg.setColor(if (focused) Color.WHITE else 0x1FFFFFFF)
        setTextColor(if (focused) 0xFF0B0D14.toInt() else Color.WHITE)
    }
}

/** One row in a glass list: title, optional detail and value. The focused row turns into a white pill. */
class GlassRow(context: Context) : LinearLayout(context) {
    private val d = resources.displayMetrics.density
    val title = context.label(12.5f, Color.WHITE, "sans-serif-medium")
    val detail = context.label(10f, 0xA6FFFFFF.toInt())
    val value = context.label(11.5f, 0xB3FFFFFF.toInt(), "sans-serif-medium").apply { gravity = Gravity.END }
    private val bg = GradientDrawable().apply { cornerRadius = 12 * d; setColor(Color.WHITE); alpha = 0 }
    var onLeft: (() -> Unit)? = null
    var onRight: (() -> Unit)? = null
    var onOk: (() -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = true
        isSoundEffectsEnabled = false
        defaultFocusHighlightEnabled = false
        background = bg
        setPadding((14 * d).toInt(), (9 * d).toInt(), (14 * d).toInt(), (9 * d).toInt())
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        col.addView(title)
        col.addView(detail)
        addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(value, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = (12 * d).toInt() })
        detail.visibility = GONE
        paint(false)
        setOnFocusChangeListener { _, f -> paint(f) }
        setOnKeyListener { _, code, e ->
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                // left/right never leave the panel
                KeyEvent.KEYCODE_DPAD_LEFT -> { onLeft?.invoke(); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { onRight?.invoke(); true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                    if (e.repeatCount == 0) onOk?.let { it(); true } ?: false else true
                else -> false
            }
        }
    }

    fun set(t: String, v: String = "", det: String = "") {
        title.text = t
        value.text = v
        detail.text = det
        detail.visibility = if (det.isEmpty()) GONE else VISIBLE
    }

    private fun paint(focused: Boolean) {
        bg.alpha = if (focused) 255 else 0
        val ink = 0xFF0B0D14.toInt()
        title.setTextColor(if (focused) ink else Color.WHITE)
        detail.setTextColor(if (focused) 0xB30B0D14.toInt() else 0xA6FFFFFF.toInt())
        value.setTextColor(if (focused) 0xCC0B0D14.toInt() else 0xB3FFFFFF.toInt())
    }
}

/**
 * A floating panel of smoky glass with a list of rows. Used for the Lumen
 * settings and the small menus under the dock (inputs, sound, projector).
 * The home screen behind it is dimmed by the activity, so text stays readable
 * over any app banner.
 */
open class GlassPanel(context: Context, private val widthDp: Int, private val gravity: Int) : FrameLayout(context), Modal {
    protected val d = resources.displayMetrics.density
    val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    protected val header = context.label(9f, 0x99FFFFFF.toInt(), "sans-serif-medium").apply {
        letterSpacing = .24f
        isAllCaps = true
        setPadding((14 * d).toInt(), 0, 0, (8 * d).toInt())
    }
    protected val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(rows) }
    protected val footer = context.label(9f, 0x80FFFFFF.toInt()).apply {
        setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), 0)
        visibility = GONE
    }
    var onClosed: (() -> Unit)? = null
    override val open: Boolean get() = opening

    private var opening = false

    init {
        visibility = GONE
        panel.background = GlassDrawable(20 * d, 1 * d, 1.1f, dark = .78f)
        panel.setPadding((10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt(), (14 * d).toInt())
        panel.addView(header)
        panel.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        panel.addView(footer)
        addView(panel, LayoutParams((widthDp * d).toInt(), LayoutParams.WRAP_CONTENT, gravity))
    }

    fun place(top: Int, side: Int, bottom: Int = -1) {
        val lp = panel.layoutParams as LayoutParams
        lp.topMargin = top
        lp.marginEnd = side
        lp.marginStart = side
        if (bottom >= 0) { lp.height = LayoutParams.MATCH_PARENT; lp.bottomMargin = bottom }
        panel.layoutParams = lp
    }

    fun row(t: String, v: String = "", det: String = "", ok: (() -> Unit)? = null): GlassRow {
        val r = GlassRow(context)
        r.set(t, v, det)
        r.onOk = ok
        rows.addView(r, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (2 * d).toInt() })
        return r
    }

    fun show() {
        opening = true
        // the whole layer may have been faded out under a card on top: always come back fully
        animate().cancel()
        alpha = 1f
        visibility = VISIBLE
        val fromRight = gravity and Gravity.END == Gravity.END
        panel.animate().cancel()   // a closing fade must not hide the panel again when it ends
        panel.alpha = 0f
        panel.translationX = if (fromRight) 24 * d else 0f
        panel.translationY = if (fromRight) 0f else -8 * d
        panel.animate().alpha(1f).translationX(0f).translationY(0f).setDuration(360).setInterpolator(Motion.EASE).start()
        // keep up/down inside the list
        val n = rows.childCount
        for (i in 0 until n) rows.getChildAt(i).id = View.generateViewId()
        if (n > 0) {
            rows.getChildAt(0).nextFocusUpId = rows.getChildAt(0).id
            rows.getChildAt(n - 1).nextFocusDownId = rows.getChildAt(n - 1).id
        }
        rows.getChildAt(0)?.requestFocus()
    }

    /** Focus on the last row, e.g. the language after the screen was rebuilt in it. */
    fun focusLast() {
        rows.getChildAt(rows.childCount - 1)?.requestFocus()
    }

    override fun close() {
        if (!opening) return
        opening = false
        panel.animate().alpha(0f).translationX(if (gravity and Gravity.END == Gravity.END) 16 * d else 0f)
            .setDuration(200).setInterpolator(Motion.EASE).withEndAction { visibility = GONE }.start()
        onClosed?.invoke()
    }

    /** Panel bounds in window pixels, written into [out] without allocating. */
    fun windowRect(out: FloatArray, offset: Int, loc: IntArray) {
        panel.getLocationInWindow(loc)   // already includes the panel's translation while it slides
        out[offset] = loc[0].toFloat()
        out[offset + 1] = loc[1].toFloat()
        out[offset + 2] = loc[0] + panel.width.toFloat()
        out[offset + 3] = loc[1] + panel.height.toFloat()
        out[offset + 4] = 20 * d
    }
}

/** A short menu that drops down below the dock. */
class GlassMenu(context: Context) : GlassPanel(context, 300, Gravity.TOP or Gravity.END) {
    fun build(title: String, note: String = "") {
        header.text = title
        rows.removeAllViews()
        footer.text = note
        footer.visibility = if (note.isEmpty()) GONE else VISIBLE
    }
}

/**
 * Text entry in the same glass language as the rest (instead of a system dialog).
 * It saves with the keyboard's ✓ or with the Speichern button, which stays
 * reachable after the keyboard is closed. An optional check runs before saving
 * and can answer with a message, e.g. a place that does not exist.
 */
class GlassInput(context: Context) : FrameLayout(context), Modal {
    private val d = resources.displayMetrics.density
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GlassDrawable(22 * d, 1 * d, 1.1f, dark = .82f)
        setPadding((28 * d).toInt(), (22 * d).toInt(), (28 * d).toInt(), (20 * d).toInt())
    }
    private val title = context.label(9f, 0x99FFFFFF.toInt(), "sans-serif-medium").apply { letterSpacing = .24f; isAllCaps = true }
    private val field = EditText(context).apply {
        id = View.generateViewId()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setTextColor(Color.WHITE)
        setHintTextColor(0x66FFFFFF)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        background = GradientDrawable().apply { setColor(0x14FFFFFF); cornerRadius = 10 * d; setStroke((1 * d).toInt(), 0x33FFFFFF) }
        setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE
    }
    private val save = GlassButton(context, tr("Speichern", "Save")) { commit() }
    private val cancel = GlassButton(context, tr("Abbrechen", "Cancel")) { close() }
    private val note = context.label(9.5f, NOTE)
    private var done: ((String) -> Unit)? = null
    private var check: ((String, (String?) -> Unit) -> Unit)? = null
    private var opening = false
    private var token = 0
    override val open: Boolean get() = opening
    var onClosed: (() -> Unit)? = null

    init {
        visibility = GONE
        card.addView(title)
        card.addView(field, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (12 * d).toInt() })
        val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(save)
        buttons.addView(cancel, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = (10 * d).toInt() })
        card.addView(buttons, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (14 * d).toInt() })
        card.addView(note, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (12 * d).toInt() })
        addView(card, LayoutParams((420 * d).toInt(), LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = (90 * d).toInt() })
        field.nextFocusDownId = save.id
        save.nextFocusUpId = field.id
        cancel.nextFocusUpId = field.id
        // the on-screen ✓ sends DONE; an Enter key (keyboard, some remotes) arrives as IME_NULL
        field.setOnEditorActionListener { _, action, event ->
            val enter = action == EditorInfo.IME_NULL && event?.action == KeyEvent.ACTION_DOWN
            if (action == EditorInfo.IME_ACTION_DONE || enter) { commit(); true } else false
        }
    }

    /** [check], if given, is asked before saving; it answers null (fine) or a message to show instead. */
    fun show(heading: String, current: String, hint: String, check: ((String, (String?) -> Unit) -> Unit)? = null, onDone: (String) -> Unit) {
        token++
        opening = true
        done = onDone
        this.check = check
        title.text = heading
        field.setText(current)
        field.hint = hint
        field.setSelection(current.length)
        say(HINT, error = false)
        visibility = VISIBLE
        card.animate().cancel()
        card.alpha = 0f
        card.translationY = -8 * d
        card.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(Motion.EASE).start()
        field.requestFocus()
        post { context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0) }
    }

    private fun commit() {
        if (!opening) return
        val v = field.text.toString().trim()
        val c = check
        if (c == null || v.isEmpty()) { finish(v); return }
        val t = token
        say(tr("Suche „$v“ …", "Looking up “$v” …"), error = false)
        c(v) { error ->
            if (!opening || t != token) return@c   // closed or reopened meanwhile
            if (error == null) finish(v) else { say(error, error = true); field.requestFocus() }
        }
    }

    private fun finish(v: String) {
        val callback = done
        done = null
        callback?.invoke(v)
        close()
    }

    private fun say(text: String, error: Boolean) {
        note.text = text
        note.setTextColor(if (error) 0xFFFFB27A.toInt() else NOTE)
    }

    override fun close() {
        if (!opening) return
        opening = false
        token++
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
        done = null
        check = null
        card.animate().cancel()
        card.animate().alpha(0f).setDuration(180).withEndAction { visibility = GONE }.start()
        onClosed?.invoke()
    }

    private companion object {
        const val NOTE = 0x80FFFFFF.toInt()
        val HINT get() = tr("✓ auf der Tastatur oder „Speichern“ · Zurück bricht ab", "✓ on the keyboard or “Save” · Back cancels")
    }
}

/** Lumen's own settings, sliding in from the right. Left/right changes a value, OK toggles or opens. */
class SettingsPanel(context: Context, private val prefs: Prefs, private val host: Host) : GlassPanel(context, 340, Gravity.TOP or Gravity.END) {

    interface Host {
        fun previewScene(s: Scene)
        fun startShowcase()
        fun showGreetingNow()
        fun editText(title: String, current: String, hint: String, check: ((String, (String?) -> Unit) -> Unit)?, done: (String) -> Unit)
        /** Looks a place up; answers null if it was found, otherwise a message for the user. */
        fun findPlace(name: String, answer: (String?) -> Unit)
        fun placeChanged()
        fun spaceClipsChanged()
        fun hiddenCount(): Int
        fun showHiddenApps()
        fun openSystem(action: String)
        fun clipStatus(): String
        fun placeStatus(): String
        /** The language setting changed; the screen is rebuilt in it shortly after. */
        fun languageChanged()
    }

    fun rebuild() {
        header.text = "Lumen"
        rows.removeAllViews()
        footer.visibility = VISIBLE
        footer.text = tr(
            "Wetter: Open-Meteo.com · Weltraumvideos: ESA/Webb und ESA/Hubble, CC BY 4.0",
            "Weather: Open-Meteo.com · Space videos: ESA/Webb and ESA/Hubble, CC BY 4.0",
        )

        val scenes = Scene.values()
        lateinit var bg: GlassRow
        bg = row(tr("Hintergrund", "Background"), prefs.homeScene.title, tr("Live-Szene auf dem Startbildschirm", "Live scene on the home screen"))
        fun cycleScene(step: Int) {
            val i = Math.floorMod(prefs.homeScene.ordinal + step, scenes.size)
            prefs.homeScene = scenes[i]
            bg.value.text = scenes[i].title
            host.previewScene(scenes[i])
        }
        bg.onLeft = { cycleScene(-1) }; bg.onRight = { cycleScene(1) }; bg.onOk = { cycleScene(1) }

        val minutes = intArrayOf(1, 3, 5, 10, 15, 30, 0)
        fun minLabel(m: Int) = if (m == 0) tr("Aus", "Off") else tr("$m Min.", "$m min")
        lateinit var standby: GlassRow
        standby = row(
            tr("Standby-Show nach", "Standby show after"), minLabel(prefs.standbyMinutes),
            tr("Ohne Eingabe startet der Showcase", "Starts the showcase when the remote is idle"),
        )
        fun cycleMin(step: Int) {
            val i = Math.floorMod(minutes.indexOf(prefs.standbyMinutes).coerceAtLeast(0) + step, minutes.size)
            prefs.standbyMinutes = minutes[i]
            standby.value.text = minLabel(minutes[i])
        }
        standby.onLeft = { cycleMin(-1) }; standby.onRight = { cycleMin(1) }; standby.onOk = { cycleMin(1) }

        toggle(tr("Live-Szenen im Showcase", "Live scenes in the showcase"), tr("Galaxie, Polarlicht, Kosmos", "Galaxy, aurora, cosmos"), { prefs.liveActs }) { prefs.liveActs = it }
        toggle(tr("Weltraum in 4K", "Space in 4K"), host.clipStatus(), { prefs.spaceClips }) { prefs.spaceClips = it; host.spaceClipsChanged() }
        toggle(
            tr("Eigene Videos", "Your own videos"),
            tr("Ordner „Lumen“ auf USB-Stick oder Speicher", "A folder named “Lumen” on a USB stick or the storage"),
            { prefs.ownClips },
        ) { prefs.ownClips = it }
        toggle(
            tr("Begrüßung beim Einschalten", "Greeting when switched on"),
            tr("Mit Wetter und dem Wichtigsten für heute", "With the weather and what matters today"),
            { prefs.greeting },
        ) { prefs.greeting = it }

        lateinit var nameRow: GlassRow
        nameRow = row("Name", prefs.name.ifEmpty { "–" }, tr("Für die Begrüßung", "For the greeting")) {
            host.editText("Name", prefs.name, tr("Vorname", "First name"), null) { prefs.name = it; nameRow.value.text = it.ifEmpty { "–" } }
        }
        val auto = tr("Automatisch", "Automatic")
        lateinit var placeRow: GlassRow
        placeRow = row(tr("Ort fürs Wetter", "Place for the weather"), prefs.city.ifEmpty { auto }, host.placeStatus()) {
            host.editText(
                tr("Ort fürs Wetter (leer = automatisch)", "Place for the weather (empty = automatic)"),
                prefs.city, tr("z. B. Köln", "e.g. London"), host::findPlace,
            ) {
                prefs.city = it
                placeRow.value.text = it.ifEmpty { auto }
                host.placeChanged()
            }
        }
        toggle(tr("Klänge", "Sounds"), tr("Leise Töne beim Navigieren", "Soft tones while you navigate"), { prefs.sounds }) { prefs.sounds = it }
        val hidden = host.hiddenCount()
        row(
            tr("Ausgeblendete Apps", "Hidden apps"), if (hidden == 0) tr("Keine", "None") else "$hidden ›",
            tr("OK lange auf einer App blendet sie aus", "Hold OK on an app to hide it"),
        ) {
            if (host.hiddenCount() > 0) host.showHiddenApps()
        }
        row(tr("Showcase jetzt starten", "Start the showcase now"), "›") { host.startShowcase() }
        row(tr("Begrüßung jetzt zeigen", "Show the greeting now"), "›") { host.showGreetingNow() }
        row(tr("Datum & Uhrzeit", "Date & time"), "›", tr("Zeitzone: ", "Time zone: ") + java.util.TimeZone.getDefault().id) {
            host.openSystem(android.provider.Settings.ACTION_DATE_SETTINGS)
        }
        row(tr("Bildschirmschoner", "Screensaver"), "›", tr("Lumen Showcase als Bildschirmschoner wählen", "Choose Lumen Showcase as the screensaver")) {
            host.openSystem("android.settings.DREAM_SETTINGS")
        }

        // named in both languages, so it can be found from either
        fun langLabel(l: Language) = when (l) {
            Language.AUTO -> auto
            Language.DE -> "Deutsch"
            Language.EN -> "English"
        }
        val system = java.util.Locale.getDefault().let { it.getDisplayLanguage(it) }.replaceFirstChar { it.uppercase() }
        lateinit var lang: GlassRow
        lang = row(
            tr("Sprache · Language", "Language · Sprache"), langLabel(prefs.language),
            tr("Automatisch: wie das System ($system)", "Automatic: like the system ($system)"),
        )
        fun cycleLang(step: Int) {
            val all = Language.values()
            prefs.language = all[Math.floorMod(prefs.language.ordinal + step, all.size)]
            lang.value.text = langLabel(prefs.language)
            host.languageChanged()
        }
        lang.onLeft = { cycleLang(-1) }; lang.onRight = { cycleLang(1) }; lang.onOk = { cycleLang(1) }
    }

    private fun toggle(t: String, det: String, get: () -> Boolean, set: (Boolean) -> Unit) {
        lateinit var r: GlassRow
        fun onOff() = if (get()) tr("An", "On") else tr("Aus", "Off")
        r = row(t, onOff(), det)
        val flip = { set(!get()); r.value.text = onOff() }
        r.onOk = flip; r.onLeft = flip; r.onRight = flip
    }
}
