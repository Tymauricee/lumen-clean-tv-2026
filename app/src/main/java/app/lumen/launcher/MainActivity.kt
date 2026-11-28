package app.lumen.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.time.LocalDateTime
import java.util.concurrent.Executors

/**
 * The home screen: live scene, clock and weather, the dock and the app rows, and
 * the greeting and showcase that take over the screen. What opens above it lives
 * in [Overlays], the dock's device menus in [DeviceMenus], the app menu in [AppActions].
 */
class MainActivity : Activity(), SettingsPanel.Host {

    private lateinit var prefs: Prefs
    private lateinit var scene: SceneView
    private val renderer get() = scene.renderer
    private lateinit var root: FrameLayout
    private lateinit var home: View
    private lateinit var topLeft: View
    private lateinit var clock: RollingClock
    private lateinit var date: TextView
    private lateinit var chip: LinearLayout
    private lateinit var chipIcon: WeatherIconView
    private lateinit var chipText: TextView
    private lateinit var dock: DockView
    private lateinit var dockBox: View
    private lateinit var dockTip: TextView
    private lateinit var heroBox: FrameLayout
    private lateinit var rowsBox: View
    private lateinit var favLabel: View
    private lateinit var favRow: RecyclerView
    private lateinit var appsRow: RecyclerView
    private lateinit var showcaseOverlay: ShowcaseOverlay
    private lateinit var greeting: GreetingOverlay
    private lateinit var settings: SettingsPanel
    private lateinit var menu: GlassMenu
    private lateinit var input: GlassInput
    private lateinit var toastView: TextView
    private lateinit var overlays: Overlays
    private lateinit var devices: DeviceMenus
    private lateinit var actions: AppActions

    private lateinit var repo: AppRepository
    private lateinit var favorites: FavoriteStore
    private lateinit var loader: ArtLoader
    private lateinit var favAdapter: AppAdapter
    private lateinit var appsAdapter: AppAdapter
    private lateinit var sound: UiSound
    private lateinit var weather: WeatherRepo
    private lateinit var clips: ClipCache
    private lateinit var video: VideoLayer
    private lateinit var showcase: Showcase

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var allApps: List<AppEntry> = emptyList()
    private var firstLoad = true
    private var resumed = false
    // time spans use the clock since boot: it never jumps with network time or time zones
    private var greetPending = true
    private var greetPendingAt = SystemClock.elapsedRealtime()
    private var screenOffAt = 0L
    private var lastInput = SystemClock.elapsedRealtime()
    private var lastFav = 0
    private var lastApp = 0
    private var heroKey = ""
    private var focusKey = ""
    /** The showcase ran for hours without input on a projector that never sleeps: dark until a key. */
    private var resting = false
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    // glass rectangles for the shader: two buffers, swapped only when something moved
    private val glassA = FloatArray(10)
    private val glassB = FloatArray(10)
    private var glassUseA = true
    private val glassScratch = FloatArray(10)
    private val glassLoc = IntArray(2)
    private val d by lazy { resources.displayMetrics.density }

    private val dockItems = listOf(
        Glyph.SHOWCASE, Glyph.INPUT, Glyph.PROJECTOR,
        Glyph.WIFI, Glyph.BLUETOOTH, Glyph.SETTINGS, Glyph.LUMEN,
    )
    private val dockLabels
        get() = listOf(
            "Showcase", tr("Eingang", "Input"), tr("Projektor", "Projector"), tr("WLAN", "Wi-Fi"), "Bluetooth",
            tr("Einstellungen", "Settings"), "Lumen",
        )

    private val idle = Runnable { onIdle() }

    /** A language picked in the settings: the whole screen is rebuilt in it, and the settings open again. */
    private val applyLanguage = Runnable {
        if (Lang.mode != prefs.language) {
            Lang.mode = prefs.language
            rebuilding = true
            reopenSettings = settings.open
            recreate()
        }
    }
    private var rebuilding = false
    private var reopenSettings = false
    private var pendingSettings = false
    private val hideToast = Runnable { toastView.animate().alpha(0f).translationY(-8 * d).setDuration(300).start() }

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            updateClock(animate = true)
            weather.refresh()
            sleepGuard()
        }
    }
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            i.data?.schemeSpecificPart?.let(loader::invalidate)
            reloadApps()
        }
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOffAt = SystemClock.elapsedRealtime()
                    if (showcase.active) stopShowcase(instant = true, wake = false)
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (screenOffAt > 0 && SystemClock.elapsedRealtime() - screenOffAt > 60_000) {
                        greetPending = true
                        greetPendingAt = SystemClock.elapsedRealtime()
                        if (resumed) maybeGreet()
                    }
                }
            }
        }
    }

    /**
     * Test commands from the computer:
     * `adb shell am broadcast -a app.lumen.launcher.CMD --es cmd "act:GALAXY"` (several: "a;b").
     * Only a sender holding DUMP, which is the adb shell, can reach this receiver; apps cannot.
     * A broadcast also leaves the activity running (an `am start` would pause it and end the showcase).
     */
    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            i.getStringExtra("cmd")?.let(::runCommands)
        }
    }

    // ================================================================ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Lang.mode = prefs.language
        Units.country = prefs.placeCountry
        if (savedInstanceState?.getBoolean(KEY_REBUILT) == true) {
            // rebuilt for a new language, not switched on: no greeting, back to the settings
            greetPending = false
            pendingSettings = savedInstanceState.getBoolean(KEY_REOPEN_SETTINGS)
        }
        setContentView(R.layout.activity_main)

        root = findViewById(R.id.root)
        scene = findViewById(R.id.scene)
        home = findViewById(R.id.home)
        topLeft = findViewById(R.id.topLeft)
        clock = findViewById(R.id.clock)
        date = findViewById(R.id.date)
        chip = findViewById(R.id.chip)
        chipIcon = findViewById(R.id.chipIcon)
        chipText = findViewById(R.id.chipText)
        dock = findViewById(R.id.dock)
        dockBox = dock.parent as View
        dockTip = findViewById(R.id.dockTip)
        heroBox = findViewById(R.id.hero)
        rowsBox = findViewById(R.id.rows)
        favLabel = findViewById(R.id.favLabel)
        favRow = findViewById(R.id.favRow)
        appsRow = findViewById(R.id.appsRow)
        findViewById<TextView>(R.id.favLabel).text = tr("Favoriten", "Favorites")
        findViewById<TextView>(R.id.appsLabel).text = tr("Alle Apps", "All apps")

        clock.textSize = 40 * resources.displayMetrics.scaledDensity
        chip.background = GlassDrawable(-1f, 1 * d, 1.1f)

        sound = UiSound(this, prefs)
        repo = AppRepository(this)
        favorites = FavoriteStore(this)
        loader = ArtLoader(this)
        weather = WeatherRepo(this, prefs)
        clips = ClipCache(this) { prefs.spaceClips }
        video = VideoLayer(findViewById(R.id.video), findViewById(R.id.shade), clips)

        val backdrop = BackdropBlurView(this)
        root.addView(backdrop, root.indexOfChild(home) + 1, FrameLayout.LayoutParams(-1, -1))
        showcaseOverlay = ShowcaseOverlay(this)
        root.addView(showcaseOverlay, FrameLayout.LayoutParams(-1, -1))
        greeting = GreetingOverlay(this)
        root.addView(greeting, FrameLayout.LayoutParams(-1, -1))
        menu = GlassMenu(this)
        root.addView(menu, FrameLayout.LayoutParams(-1, -1))
        menu.place(top = (92 * d).toInt(), side = (48 * d).toInt())
        settings = SettingsPanel(this, prefs, this)
        root.addView(settings, FrameLayout.LayoutParams(-1, -1))
        settings.place(top = (22 * d).toInt(), side = (22 * d).toInt(), bottom = (22 * d).toInt())
        input = GlassInput(this)
        root.addView(input, FrameLayout.LayoutParams(-1, -1))
        toastView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = GlassDrawable(-1f, 1 * d, 1.6f)
            setPadding((18 * d).toInt(), (9 * d).toInt(), (18 * d).toInt(), (9 * d).toInt())
            alpha = 0f
        }
        root.addView(toastView, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (30 * d).toInt() })

        overlays = Overlays(home, backdrop, settings, menu, input) { focusRow(1) }
        devices = DeviceMenus(this, overlays, ::toast)
        actions = AppActions(this, overlays, favorites, prefs, sound, object : AppActions.Host {
            override val favouritesShown: List<AppEntry> get() = favAdapter.currentList
            override var lastFavourite: Int
                get() = lastFav
                set(v) { lastFav = v }
            override fun applyLists(done: (() -> Unit)?) = this@MainActivity.applyLists(done)
            override fun focusRow(row: Int) = this@MainActivity.focusRow(row)
            override fun hero(key: String, kicker: String, title: String, sub: String) = this@MainActivity.hero(key, kicker, title, sub)
            override fun toast(text: String) = this@MainActivity.toast(text)
            override fun focused(): View? = currentFocus
        })
        showcase = Showcase(this, renderer, video, showcaseOverlay, prefs, clips)

        favAdapter = AppAdapter(AppAdapter.Size.LARGE, loader, ::launch, ::showAppMenu) { e, pos -> onCardFocus(1, e, pos) }
        appsAdapter = AppAdapter(AppAdapter.Size.SMALL, loader, ::launch, ::showAppMenu) { e, pos -> onCardFocus(2, e, pos) }
        setupRow(favRow, favAdapter)
        setupRow(appsRow, appsAdapter)
        setupDock()

        if (!prefs.placeLat.isNaN()) {
            renderer.latitude = prefs.placeLat
            renderer.longitude = prefs.placeLon
        }
        renderer.show(prefs.homeScene, SceneRenderer.Transition.CUT)
        weather.listen(::onWeather)
        onWeather(weather.current())

        root.viewTreeObserver.addOnPreDrawListener { updateGlass(); true }

        register(packageReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        register(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
        registerCommands()
        reloadApps()
        OwnClips.refresh(this)
        // space clips download whenever a network is (back): also after a boot without Wi-Fi
        netCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                main.postDelayed({ startClipDownloads() }, 25_000)
            }
        }.also { cb -> runCatching { getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(cb) } }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        scene.onResume()
        renderer.resumeClock()
        register(timeReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        updateClock(animate = false)
        weather.refresh()
        resetIdle()
        // the Lumen screensaver ran a long time and just ended: welcome back
        val sp = getSharedPreferences("lumen", MODE_PRIVATE)
        val dreamEnd = sp.getLong("dreamEnd", 0)
        val since = SystemClock.elapsedRealtime() - dreamEnd
        if (dreamEnd > 0 && since in 0..20_000 && dreamEnd - sp.getLong("dreamStart", dreamEnd) > LONG_AWAY) {
            sp.edit().putLong("dreamEnd", 0).apply()
            greetPending = true
            greetPendingAt = SystemClock.elapsedRealtime()
        }
        if (!maybeGreet() && !showcase.active) showHome(animated = false)
        if (pendingSettings) {
            pendingSettings = false
            // queued after showHome's own focus request, so the settings keep the focus
            home.post { openSettings(); settings.focusLast() }
        }
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        renderer.pauseClock()
        scene.queueEvent { renderer.releaseBuffers() }
        scene.onPause()
        runCatching { unregisterReceiver(timeReceiver) }
        main.removeCallbacks(idle)
        if (showcase.active) stopShowcase(instant = true, wake = false)
        if (greeting.showing) {
            greeting.cancel()
            renderer.ui = 1f
            renderer.fade = 1f
        }
        if (resting) {
            resting = false
            renderer.fade = 1f
        }
        actions.endMove()
        overlays.closeAll()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(packageReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(commandReceiver) }
        netCallback?.let { cb -> runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        sound.release()
        io.shutdown()
        loader.shutdown()
        weather.shutdown()
        super.onDestroy()
    }

    /** Home pressed while already home: back to the start position. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (greeting.showing) greeting.dismiss(fast = true)
        if (showcase.active) stopShowcase(instant = false, wake = false)
        overlays.closeAll()
        goHome()
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerCommands() {
        val filter = IntentFilter(ACTION_COMMAND)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(commandReceiver, filter, Manifest.permission.DUMP, null, Context.RECEIVER_EXPORTED)
        else registerReceiver(commandReceiver, filter, Manifest.permission.DUMP, null)
    }

    /** scene:GALAXY | act:AURORA (its 4K video if rendered) | live:AURORA | showcase | clips | greet | home | name:Max | lang:de/en/auto | surface:WxH | level:N */
    private fun runCommands(all: String) {
        for (cmd in all.split(';').map { it.trim() }) when {
            cmd.startsWith("scene:") -> sceneOf(cmd)?.let {
                if (showcase.active) stopShowcase(instant = true, wake = false)
                renderer.show(it, SceneRenderer.Transition.DIP)
            }
            cmd == "showcase" -> beginShowcase()
            cmd == "clips" -> beginShowcase(videosFirst = true)
            cmd.startsWith("act:") || cmd.startsWith("live:") -> sceneOf(cmd)?.let {
                beginShowcase()
                showcase.jump(it, live = cmd.startsWith("live:"))
            }
            cmd == "greet" -> playGreeting()
            cmd.startsWith("name:") -> prefs.name = cmd.substringAfter(':')
            cmd.startsWith("lang:") -> {
                prefs.language = when (cmd.substringAfter(':').lowercase()) {
                    "de" -> Language.DE
                    "en" -> Language.EN
                    else -> Language.AUTO
                }
                main.post(applyLanguage)
            }
            cmd.startsWith("surface:") -> cmd.substringAfter(':').split('x').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }?.let {
                scene.setSurfaceSize(it[0], it[1])
            }
            cmd.startsWith("level:") -> renderer.forceLevel = cmd.substringAfter(':').toIntOrNull() ?: -1
            cmd == "home" -> {
                if (showcase.active) stopShowcase(instant = false, wake = false)
                if (greeting.showing) greeting.dismiss(fast = true)
                showHome(animated = true)
                goHome()
            }
        }
    }

    private fun sceneOf(cmd: String) = runCatching { Scene.valueOf(cmd.substringAfter(':')) }.getOrNull()

    // ================================================================ keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code in PASS_THROUGH) return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down) {
            lastInput = SystemClock.elapsedRealtime()
            resetIdle()
            if (!showcase.active) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        // Greeting, showcase and the dark rest end with any key. Lumen's own keys stop there;
        // every other key (XGIMI's settings, focus, input, assistant …) still does its job.
        if (greeting.showing) {
            if (down && event.repeatCount == 0) greeting.dismiss(fast = true)
            return code in OWN_KEYS || super.dispatchKeyEvent(event)
        }
        if (showcase.active) {
            if (down && event.repeatCount == 0) stopShowcase(instant = false, wake = true)
            return code in OWN_KEYS || super.dispatchKeyEvent(event)
        }
        if (resting) {
            if (down && event.repeatCount == 0) wakeFromRest()
            return code in OWN_KEYS || super.dispatchKeyEvent(event)
        }
        if (input.open) {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (!down) input.close()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (settings.open || menu.open) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU) {
                if (!down) { sound.back(); overlays.closeAll() }
                return true
            }
            if (down && code in DPAD) sound.tick(3)
            return super.dispatchKeyEvent(event)
        }
        if (actions.onKey(code, down)) return true
        if (code == KeyEvent.KEYCODE_MENU) {
            if (!down) openSettings()
            return true
        }
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down) goHome()
            return true
        }
        if (down) {
            // moving between rows returns to the card you left there
            when {
                code == KeyEvent.KEYCODE_DPAD_DOWN && dock.hasFocus() -> { focusRow(1); return true }
                code == KeyEvent.KEYCODE_DPAD_UP && favRow.hasFocus() -> { dock.requestFocus(); return true }
                code == KeyEvent.KEYCODE_DPAD_DOWN && favRow.hasFocus() -> { focusRow(2); return true }
                code == KeyEvent.KEYCODE_DPAD_UP && appsRow.hasFocus() -> {
                    if (favRow.visibility == View.VISIBLE && favAdapter.itemCount > 0) focusRow(1) else dock.requestFocus()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ================================================================ home screen

    private fun setupRow(rv: RecyclerView, adapter: AppAdapter) {
        rv.layoutManager = KeylineLayoutManager(this)
        rv.adapter = adapter
        rv.itemAnimator = null
        rv.setHasFixedSize(true)
        rv.setItemViewCacheSize(12)
    }

    private fun setupDock() {
        dock.items = dockItems
        dock.onSelect = { i ->
            renderer.tint = floatArrayOf(.24f, .18f, .68f)
            renderer.cam = floatArrayOf(-.3f, -.25f)
            dockTip.text = "${dockLabels[i]}  ·  ${dockStatus(i)}"
            dockTip.animate().alpha(1f).setDuration(220).start()
            hero("dock$i", tr("Steuerung", "Controls"), dockLabels[i], dockStatus(i))
            if (focusKey != "dock$i") { focusKey = "dock$i"; sound.tick(i + 5) }
        }
        dock.onActivate = { i -> sound.select(); activateDock(i) }
    }

    private fun onCardFocus(rowIndex: Int, e: AppEntry, pos: Int) {
        if (rowIndex == 1) lastFav = pos else lastApp = pos
        val color = loader.cached(e)?.color ?: 0xFF6A5CFF.toInt()
        renderer.tint = floatArrayOf(Color.red(color) / 255f * .8f, Color.green(color) / 255f * .8f, Color.blue(color) / 255f * .8f)
        renderer.cam = floatArrayOf(pos.coerceAtMost(8) * .22f, (rowIndex - 1) * .25f)
        dockTip.animate().alpha(0f).setDuration(160).start()
        if (!actions.moveHero(e)) hero(e.key, if (rowIndex == 1) tr("Favorit", "Favorite") else "App", e.label, "")
        if (focusKey != e.key) {
            focusKey = e.key
            sound.tick(pos + if (rowIndex == 1) 2 else 0)
        }
    }

    /** Big title above the rows: slides out upwards, the new one rises in. */
    private fun hero(key: String, kicker: String, title: String, sub: String) {
        if (key == heroKey) return
        heroKey = key
        for (i in 0 until heroBox.childCount) {
            val old = heroBox.getChildAt(i)
            old.animate().alpha(0f).translationY(-14 * d).setDuration(280).setInterpolator(Motion.EASE)
                .withEndAction { heroBox.removeView(old) }.start()
        }
        val block = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        block.addView(label(9f, 0x8CFFFFFF.toInt(), "sans-serif-medium").apply {
            text = kicker; letterSpacing = .24f; isAllCaps = true
        })
        block.addView(label(44f, Color.WHITE, "sans-serif").apply {
            text = title
            typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            letterSpacing = -.03f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setShadowLayer(24f, 0f, 3f, 0x55000000)
        })
        if (sub.isNotEmpty()) block.addView(label(12f, 0x99FFFFFF.toInt(), "sans-serif").apply { text = sub })
        heroBox.addView(block, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        block.alpha = 0f
        block.translationY = 18 * d
        block.animate().alpha(1f).translationY(0f).setStartDelay(90).setDuration(620).setInterpolator(Motion.EASE).start()
    }

    private fun label(sizeSp: Float, color: Int, family: String) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = Typeface.create(family, Typeface.NORMAL)
        setShadowLayer(14f, 0f, 2f, 0x59000000)
    }

    private fun reloadApps() {
        io.execute {
            val list = repo.load()
            main.post {
                allApps = list
                favorites.seed(list)
                applyLists {
                    if (firstLoad) {
                        firstLoad = false
                        // not while a panel is open (e.g. the settings, reopened after a language switch)
                        if (home.visibility == View.VISIBLE && home.alpha > .5f && !overlays.anyOpen) focusRow(1)
                    }
                }
            }
        }
    }

    /** Shows the apps (without the hidden ones); [done] runs once both rows show the new lists. */
    private fun applyLists(done: (() -> Unit)? = null) {
        val hidden = prefs.hiddenApps
        val shown = allApps.filter { it.pkg !in hidden }
        val byPkg = shown.associateBy { it.pkg }
        val favs = favorites.packages.mapNotNull { byPkg[it] }
        var pending = 2
        val both = { if (--pending == 0) done?.invoke() }
        favAdapter.submit(favs, both)
        appsAdapter.submit(shown, both)
        val vis = if (favs.isEmpty()) View.GONE else View.VISIBLE
        // the row with the focus is about to disappear: hand the focus on first
        if (vis == View.GONE && favRow.hasFocus()) focusRow(2)
        favLabel.visibility = vis
        favRow.visibility = vis
    }

    private fun focusRow(r: Int) {
        val rv = if (r == 1 && favRow.visibility == View.VISIBLE && favAdapter.itemCount > 0) favRow else appsRow
        val count = rv.adapter?.itemCount ?: 0
        if (count == 0) { dock.requestFocus(); return }
        val p = (if (rv === favRow) lastFav else lastApp).coerceIn(0, count - 1)
        val vh = rv.findViewHolderForAdapterPosition(p)
        if (vh != null) vh.itemView.requestFocus()
        else {
            rv.scrollToPosition(p)
            // a panel that opened meanwhile keeps the focus
            rv.post { if (!overlays.anyOpen) rv.findViewHolderForAdapterPosition(p)?.itemView?.requestFocus() }
        }
    }

    private fun goHome() {
        lastFav = 0
        lastApp = 0
        favRow.scrollToPosition(0)
        appsRow.scrollToPosition(0)
        favRow.post { focusRow(1) }
    }

    private fun launch(e: AppEntry, from: View) {
        sound.select()
        val opts = ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.width, from.height)
        try {
            startActivity(repo.launchIntent(e), opts.toBundle())
        } catch (_: Exception) {
            toast(tr("App konnte nicht gestartet werden", "The app could not be started"))
        }
    }

    private fun showAppMenu(e: AppEntry) = actions.showMenu(e, currentFocus)

    private fun hideHome(instant: Boolean) {
        home.animate().cancel()
        overlays.hideBackdrop()
        dockTip.alpha = 0f
        if (instant) { home.alpha = 0f; home.visibility = View.INVISIBLE; return }
        home.animate().alpha(0f).setDuration(900).setInterpolator(Motion.EASE)
            .withEndAction { home.visibility = View.INVISIBLE }.start()
    }

    /** The home screen assembles itself: clock, dock, title, then the rows. */
    private fun showHome(animated: Boolean) {
        home.animate().cancel()
        home.visibility = View.VISIBLE
        home.alpha = 1f
        renderer.ui = 1f
        val parts = listOf(topLeft, dockBox, heroBox, rowsBox)
        parts.forEachIndexed { i, v ->
            v.animate().cancel()
            if (!animated) { v.alpha = 1f; v.translationY = 0f; return@forEachIndexed }
            v.alpha = 0f
            v.translationY = (if (i == 3) 26 else 12) * d
            v.animate().alpha(1f).translationY(0f).setStartDelay(i * 110L).setDuration(700).setInterpolator(Motion.EASE).start()
        }
        // after the greeting or the showcase, start on the cards (not on the dock)
        if (animated || currentFocus == null) home.post { if (!favRow.hasFocus() && !appsRow.hasFocus()) focusRow(1) }
    }

    // ================================================================ greeting

    /** @return true if a greeting started. */
    private fun maybeGreet(): Boolean {
        if (!greetPending) return false
        greetPending = false
        // switched on while another app was open: don't greet hours later
        if (SystemClock.elapsedRealtime() - greetPendingAt > 120_000) return false
        if (!prefs.greeting) return false
        playGreeting()
        return true
    }

    private fun playGreeting() {
        overlays.closeAll()
        if (showcase.active) showcase.stop(instant = true)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideHome(instant = true)
        renderer.show(prefs.homeScene, SceneRenderer.Transition.CUT)
        renderer.ui = 0f
        renderer.gain = 1.05f
        renderer.dawn(2.8f)
        sound.wake()
        val now = LocalDateTime.now()
        val w = weather.current()
        val g = Greeter.pick(now, w, prefs.name, weather.state, prefs.recentGreetings, germany = weather.inGermany)
        prefs.recentGreetings = prefs.recentGreetings + g.key
        val hints = Briefing.build(now, w, weather.state, Sky.moonLight(System.currentTimeMillis()), germany = weather.inGermany)
        greeting.show(now, g.title, w, weather.place, hints) {
            renderer.gain = 1f
            showHome(animated = true)
            resetIdle()
        }
    }

    // ================================================================ showcase

    private fun onIdle() {
        if (!resumed || showcase.active || greeting.showing || resting) return
        overlays.closeAll()
        beginShowcase()
    }

    private fun resetIdle() {
        main.removeCallbacks(idle)
        val m = prefs.standbyMinutes
        if (m > 0) main.postDelayed(idle, m * 60_000L)
    }

    private fun beginShowcase(videosFirst: Boolean = false) {
        if (showcase.active) return
        if (greeting.showing) greeting.cancel()   // never both on screen (e.g. a wake-up greeting racing a start)
        actions.endMove()
        resting = false
        overlays.closeAll()
        hideHome(instant = false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showcase.start(videosFirst)
        showcaseOverlay.tick(LocalDateTime.now(), weather.current(), animate = false)
    }

    private fun stopShowcase(instant: Boolean, wake: Boolean) {
        val ran = showcase.stop(instant)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (wake && ran >= LONG_AWAY && prefs.greeting) {
            playGreeting()
            return
        }
        renderer.show(prefs.homeScene, if (instant) SceneRenderer.Transition.CUT else SceneRenderer.Transition.DIP)
        renderer.ui = 1f
        showHome(animated = !instant)
        resetIdle()
    }

    /**
     * Respect the projector's own sleep timer, and never keep the lamp on longer
     * than [MAX_AWAKE] without input: if the projector is set to never sleep, the
     * showcase ends there and the picture goes dark until a key is pressed.
     */
    private fun sleepGuard() {
        if (!showcase.active) return
        val sleepMs = runCatching { Settings.Secure.getInt(contentResolver, "sleep_timeout") }.getOrDefault(-1)
        val limit = if (sleepMs > 0) minOf(sleepMs.toLong(), MAX_AWAKE) else MAX_AWAKE
        if (SystemClock.elapsedRealtime() - lastInput < limit) return
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (sleepMs <= 0 || sleepMs > MAX_AWAKE) rest()
    }

    private fun rest() {
        showcase.stop(instant = false)
        resting = true
        renderer.fadeSeconds = 4f
        renderer.fade = 0f
    }

    private fun wakeFromRest() {
        resting = false
        renderer.fadeSeconds = 1.2f
        renderer.fade = 1f
        renderer.show(prefs.homeScene, SceneRenderer.Transition.CUT)
        renderer.ui = 1f
        showHome(animated = true)
        resetIdle()
    }

    // ================================================================ dock

    private fun activateDock(i: Int) {
        when (dockItems[i]) {
            Glyph.SHOWCASE -> beginShowcase()
            Glyph.INPUT -> devices.showInputs(currentFocus)
            Glyph.PROJECTOR -> devices.showProjector(currentFocus)
            Glyph.WIFI -> devices.openSystem(Settings.ACTION_WIFI_SETTINGS)
            Glyph.BLUETOOTH -> devices.openBluetooth()
            Glyph.SETTINGS -> devices.openSystem(Settings.ACTION_SETTINGS)
            Glyph.LUMEN -> openSettings()
        }
    }

    private fun dockStatus(i: Int): String = when (dockItems[i]) {
        Glyph.SHOWCASE -> tr("Live-Szenen und echte 4K-Aufnahmen", "Live scenes and real 4K footage") + " (${clips.ready().size}/${SpaceClips.ALL.size})"
        Glyph.INPUT -> devices.inputSummary()
        Glyph.PROJECTOR -> tr("Trapezkorrektur, Helligkeit, Ton, Bildschirmschoner", "Keystone, brightness, sound, screensaver")
        Glyph.WIFI -> devices.wifiStatus()
        Glyph.BLUETOOTH -> tr("Fernbedienung, Kopfhörer, Lautsprecher", "Remote, headphones, speakers")
        Glyph.SETTINGS -> tr("Alle Android-Einstellungen", "All Android settings")
        Glyph.LUMEN -> tr("Szene, Standby, Begrüßung, Sprache", "Scene, standby, greeting, language")
    }

    private fun openSettings() {
        settings.rebuild()
        overlays.open(settings, currentFocus)
    }

    // ================================================================ weather and clock

    private fun onWeather(w: Weather?) {
        if (!prefs.placeLat.isNaN()) {
            renderer.latitude = prefs.placeLat
            renderer.longitude = prefs.placeLon
        }
        if (w == null) {
            chip.visibility = View.GONE
            return
        }
        chip.visibility = View.VISIBLE
        chipIcon.kind = WeatherIconView.kindFor(w.now.code, w.now.isDay)
        val top = Briefing.build(LocalDateTime.now(), w, weather.state, Sky.moonLight(System.currentTimeMillis()), germany = weather.inGermany)
            .firstOrNull()
        chipText.text = "${Weather.deg(w.now.temp)}  ${Weather.describe(w.now.code, w.now.isDay)}" + (top?.let { "  ·  ${it.title}" } ?: "")
        if (showcase.active) showcaseOverlay.tick(LocalDateTime.now(), w, animate = false)
    }

    private fun updateClock(animate: Boolean) {
        val now = LocalDateTime.now()
        clock.setTime("%02d:%02d".format(now.hour, now.minute), animate)
        date.text = Lang.dateLine(now)
        if (showcase.active) showcaseOverlay.tick(now, weather.current(), animate)
    }

    /** Tell the scene shader where the glass panels are, so it can frost the picture behind them. */
    private fun updateGlass() {
        val g = glassScratch
        g.fill(0f)
        when {
            input.open -> Unit   // the text card on top: the panel under it is faded out
            settings.open -> settings.windowRect(g, 5, glassLoc)
            menu.open -> menu.windowRect(g, 5, glassLoc)
            home.visibility == View.VISIBLE && home.alpha > .5f -> {
                dock.windowRect(g, 0, glassLoc)
                if (chip.visibility == View.VISIBLE && chip.isLaidOut) {
                    chip.getLocationInWindow(glassLoc)
                    g[5] = glassLoc[0].toFloat(); g[6] = glassLoc[1].toFloat()
                    g[7] = glassLoc[0] + chip.width.toFloat(); g[8] = glassLoc[1] + chip.height.toFloat()
                    g[9] = chip.height / 2f
                }
            }
        }
        val shown = if (glassUseA) glassA else glassB
        if (g.contentEquals(shown)) return
        val next = if (glassUseA) glassB else glassA
        g.copyInto(next)
        glassUseA = !glassUseA
        renderer.glass = next
    }

    // ================================================================ settings host

    override fun previewScene(s: Scene) = renderer.show(s, SceneRenderer.Transition.CROSS)

    override fun startShowcase() {
        overlays.closeAll()
        main.postDelayed({ beginShowcase() }, 250)
    }

    override fun showGreetingNow() {
        overlays.closeAll()
        main.postDelayed({ playGreeting() }, 250)
    }

    override fun editText(title: String, current: String, hint: String, check: ((String, (String?) -> Unit) -> Unit)?, done: (String) -> Unit) =
        overlays.openCard(currentFocus) { input.show(title, current, hint, check, done) }

    override fun findPlace(name: String, answer: (String?) -> Unit) = weather.findPlace(name) { r ->
        answer(
            if (r == WeatherRepo.Lookup.NOT_FOUND) tr(
                "„$name“ nicht gefunden. Schreibweise prüfen oder leer lassen für den Standort des Projektors.",
                "“$name” not found. Check the spelling, or leave it empty for the projector's location.",
            ) else null,
        )
    }

    override fun placeChanged() = weather.refresh(force = true)

    override fun languageChanged() {
        // a short pause, so stepping through the languages does not rebuild the screen at every step
        main.removeCallbacks(applyLanguage)
        main.postDelayed(applyLanguage, 900)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (rebuilding) {
            outState.putBoolean(KEY_REBUILT, true)
            outState.putBoolean(KEY_REOPEN_SETTINGS, reopenSettings)
        }
    }

    override fun spaceClipsChanged() = startClipDownloads()

    override fun hiddenCount() = prefs.hiddenApps.size

    override fun showHiddenApps() = actions.showHidden(allApps)

    override fun openSystem(action: String) = devices.openSystem(action)

    override fun clipStatus(): String {
        val n = clips.ready().size
        val all = SpaceClips.ALL.size
        return if (n == all) tr("Alle $all Videos bereit (James Webb, Hubble)", "All $all videos ready (James Webb, Hubble)")
        else tr("$n von $all Videos geladen, der Rest lädt im Hintergrund", "$n of $all videos loaded, the rest is loading in the background")
    }

    override fun placeStatus(): String =
        if (weather.place.isNotEmpty()) tr("Aktuell: ", "Now: ") + weather.place else tr("Standort des Projektors", "The projector's location")

    private fun startClipDownloads() {
        if (prefs.spaceClips) clips.start()
    }

    // ================================================================ utils

    private fun toast(text: String) {
        toastView.text = text
        toastView.translationY = -8 * d
        toastView.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(Motion.EASE).start()
        main.removeCallbacks(hideToast)
        main.postDelayed(hideToast, 2200)
    }

    // system broadcasts reach a not-exported receiver too; the flag only exists from Android 13
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun register(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    private companion object {
        const val ACTION_COMMAND = "app.lumen.launcher.CMD"
        const val KEY_REBUILT = "rebuilt"
        const val KEY_REOPEN_SETTINGS = "reopenSettings"
        const val LONG_AWAY = 15 * 60_000L
        /** Four hours without input is the longest the showcase keeps the lamp on. */
        const val MAX_AWAKE = 4 * 60 * 60_000L
        val PASS_THROUGH = setOf(
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_POWER,
        )
        /** Keys Lumen itself uses on its full-screen layers; all others go on to the system. */
        val OWN_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_ESCAPE,
        )
        val DPAD = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        )
    }
}
