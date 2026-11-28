package app.lumen.launcher

import android.view.View

/**
 * Everything that opens above the home screen: the Lumen settings, the dock and
 * app menus, and the text card on top of the settings. One rule for all of them:
 * while anything is open the home screen is frosted glass, and when the last one
 * closes it comes back with the focus where it was. A card on top of a panel
 * fades that panel out meanwhile, so nothing shows through the card's glass.
 */
class Overlays(
    private val home: View,
    private val backdrop: BackdropBlurView,
    val settings: SettingsPanel,
    val menu: GlassMenu,
    val input: GlassInput,
    /** Where the focus goes when the view it came from is gone meanwhile. */
    private val fallbackFocus: () -> Unit,
) {
    private val all = listOf<Modal>(input, menu, settings)
    private val panels = listOf<View>(settings, menu)
    private var focusBefore: View? = null
    private var focusInPanel: View? = null

    val anyOpen: Boolean get() = all.any { it.open }

    init {
        menu.onClosed = ::lastClosed
        settings.onClosed = ::lastClosed
        input.onClosed = ::cardClosed
    }

    /** Opens a panel (a menu or the settings); [focus] gets the focus back when everything is closed. */
    fun open(panel: GlassPanel, focus: View?) {
        if (!anyOpen) focusBefore = focus
        scrim(true)
        panel.show()
    }

    /** One panel replaces another, without the home screen flashing up in between. */
    fun swap(from: GlassPanel, to: GlassPanel) {
        to.show()
        from.close()
    }

    /** The text card. Over a panel, the panel fades out while the card is open. */
    fun openCard(focus: View?, show: () -> Unit) {
        if (settings.open || menu.open) {
            focusInPanel = focus
            fadePanels(hide = true)
        } else if (!anyOpen) {
            focusBefore = focus
        }
        scrim(true)
        show()
    }

    fun closeAll() {
        for (m in all) if (m.open) m.close()
    }

    /** The home screen is about to hide (greeting, showcase): no frosted copy may stay behind. */
    fun hideBackdrop() = backdrop.hide()

    private fun cardClosed() {
        // always: a panel that closed while the card was open must not stay faded out
        fadePanels(hide = false)
        if (settings.open || menu.open) focusInPanel?.takeIf { it.isAttachedToWindow }?.requestFocus()
        focusInPanel = null
        lastClosed()
    }

    private fun lastClosed() {
        if (anyOpen) return
        scrim(false)
        val v = focusBefore
        focusBefore = null
        if (home.visibility != View.VISIBLE) return
        // the card may be gone meanwhile (hidden, removed from the favourites): then the row
        if (v == null || !v.isAttachedToWindow || !v.isShown || !v.requestFocus()) fallbackFocus()
    }

    /** Behind a panel the home screen turns to frosted glass: blurred cards over the live scene. */
    private fun scrim(on: Boolean) {
        if (home.visibility != View.VISIBLE) return
        home.animate().cancel()
        if (on) {
            if (home.alpha > .5f) backdrop.showOver(home)
            home.animate().alpha(0f).setDuration(260).setInterpolator(Motion.EASE).start()
        } else {
            backdrop.hide()
            home.animate().alpha(1f).setDuration(220).setInterpolator(Motion.EASE).start()
        }
    }

    private fun fadePanels(hide: Boolean) {
        for (p in panels) {
            p.animate().cancel()
            if (p.visibility != View.VISIBLE) {
                p.alpha = 1f
                continue
            }
            p.animate().alpha(if (hide) 0f else 1f).setDuration(if (hide) 200 else 260).setInterpolator(Motion.EASE).start()
        }
    }
}
