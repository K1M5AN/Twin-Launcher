package com.twin.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Top screen.
 *  - Both screens on: big preview of the selected game (3DS style); the grid is on the bottom screen.
 *  - Bottom screen off (single-screen mode): the grid moves up here.
 */
class MainActivity : Activity(), LauncherState.Listener, ImagePicking {

    private val st = LauncherState
    private lateinit var root: FrameLayout
    private var status: StatusStripView? = null
    private var layoutKey: String? = null
    /** Around the Card (top screen): the same background style as the bottom screen, so they match. */
    private val bg = BackdropDrawable().apply { top = true }
    private val artListener: () -> Unit = { if (bg.usesArt()) { bg.invalidateSelf(); plainBg.invalidateSelf() } }
    /** Minimal look's background: one plain color (follows dark / light). */
    /**
     * Behind the games on the top screen (an app is on the bottom screen, or there's no bottom screen):
     * the style's own background for the themed styles (Departure board, Galaxy, Postcard …) so it matches
     * their tiles; plain otherwise.
     */
    private val plainBg = object : android.graphics.drawable.Drawable() {
        override fun draw(canvas: android.graphics.Canvas) {
            if (Skins.themed()) { bg.bounds = bounds; bg.draw(canvas) } else canvas.drawColor(Palette.bg())
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
    }
    private val main = Handler(Looper.getMainLooper())

    /** The status bar's clock: drawn again right as each minute starts (not up to 20 s late). */
    private val tickRun = object : Runnable {
        override fun run() {
            status?.invalidate()
            main.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L + 30L)
        }
    }

    /** Refresh apps (and installed emulators) when something is installed, removed or updated. */
    private val pkgReceiver = object : BroadcastReceiver() {
        // (Android's shortcut watch tells Twin too when it's on: then one reload, not two)
        override fun onReceive(c: Context, i: Intent) { if (!st.watchingApps) st.reloadAppsSoon() }
    }

    /** Bottom screen turned on/off → switch layout. */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = displaysChanged()
        override fun onDisplayRemoved(id: Int) = displaysChanged()
        override fun onDisplayChanged(id: Int) = displaysChanged()
    }

    /** This screen is showing (not behind a game or app). */
    private var started = false

    private fun displaysChanged() {
        if (started) { checkLayout(); return }
        main.removeCallbacks(bottomBack)
        main.postDelayed(bottomBack, 1500)
    }

    /**
     * A game is up here: Twin opens nothing, that would take the controller from it (the layout is looked at when Twin is
     * back, see [checkLayout]). Except when the bottom screen was off and came back without Twin on it: Android puts
     * it back by itself; if it didn't, it's put there again.
     */
    private val bottomBack = Runnable {
        if (started || isFinishing || isDestroyed || st.bottomBusy || Rest.on || BottomActivity.shownOnDisplay != -1) return@Runnable
        if (getSystemService(android.os.PowerManager::class.java)?.isInteractive == false) return@Runnable
        if (getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) return@Runnable     // (it's back after that)
        val d = Launch.secondaryDisplay(this) ?: return@Runnable
        if (d.state == android.view.Display.STATE_ON && (d.flags and android.view.Display.FLAG_PRESENTATION) == 0) Launch.showBottom(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        st.init(this, restored = savedInstanceState != null)     // (Twin stopped by Android while you played: see init)
        Sounds.init()
        root = FrameLayout(this).apply { background = bg }
        setContentView(root)
        checkLayout()

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pkgReceiver, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(pkgReceiver, f)
        getSystemService(DisplayManager::class.java)?.registerDisplayListener(displayListener, main)

        st.addListener(this)
        Art.listeners.add(artListener)
        st.reloadApps()
        st.rescan()
    }

    private fun checkLayout() {
        if (!started && layoutKey != null) return        // behind a game: when Twin is back (see [onResume])
        val hasBottom = Launch.secondaryDisplay(this) != null
        // Bottom screen covered by another app → the grid comes up here (like single-screen mode).
        val busy = hasBottom && st.bottomBusy
        val nowDual = hasBottom && !busy
        val banner = nowDual && st.shownTop != LauncherState.TopStyle.CARD    // (a style you're looking at, too)
        st.screenButtonShown = false     // no "Move grid to bottom" button: Home on the bottom screen brings the grid back
        val key = "$nowDual-$banner-$busy"
        if (key == layoutKey) return
        layoutKey = key
        root.removeAllViews()
        Menus.forget(this)      // its old menus / Settings are gone (single screen sets new ones below)
        // Games up here (an app is on the bottom screen, or there's no bottom screen): a minimal look, in the style's colors
        // (Full-screen styles cover all of it: nothing behind them, so it isn't drawn for nothing.)
        root.background = if (banner) null else if (nowDual) bg else plainBg
        val status = StatusStripView(this).also { this.status = it }
        status.onArt = banner
        status.minimal = !nowDual
        val hints = HintStripView(this).also { it.onArt = banner }
        fun lp(weight: Float) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, weight)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (banner) {
            // Showcase: the game art fills the whole screen; status + hints float on top.
            root.addView(PreviewView(this), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        column.addView(status, lp(if (nowDual) 0.12f else 0.11f))
        if (banner) {
            column.addView(View(this), lp(0.77f))
        } else if (nowDual) {
            column.addView(PreviewView(this), lp(0.77f))
        } else {
            val grid = TileGridView(this)
            grid.onLaunch = { st.play(this, it) }
            grid.onLongPress = { item -> Menus.forItem(this, item) }
            grid.onEmptyTap = {
                // Only the permission: game folders are added in Settings → Games & folders
                if (!st.hasFileAccess) Launch.requestFileAccess(this)
            }
            // Clean grid: 2 rows of games, then the name and system underneath. No button hints.
            column.addView(grid, lp(0.68f))
            column.addView(CaptionView(this).apply { twoLines = true }, lp(0.17f))
            column.addView(View(this), lp(0.04f))
        }
        if (nowDual) column.addView(hints, lp(0.11f))
        root.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        options = if (nowDual) null else OptionsView(this).also {
            it.background = BackdropDrawable().apply { wallpaper = false }
            it.onAddFolder = { pickFolder() }
            it.visibility = if (st.optionsOpen) View.VISIBLE else View.GONE
            root.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        if (!nowDual) {
            // Single-screen mode: the long-press menu and the art picker show up here.
            val picker = ArtPickerView(this).apply { background = StripeDrawable() }
            root.addView(picker, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val sheet = ItemSheetView(this)
            root.addView(sheet, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val menu = MenuView(this)
            root.addView(menu, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            Menus.host = menu
            Menus.sheet = sheet
            Picker.host = picker
            OptionsView.host = options
        }
        // (Moving a picture: it doesn't show up here now, and the buttons would still go to that)
        if (!nowDual && Framing.active) Framing.cancel()
        if (nowDual && !Rest.on) Launch.showBottom(this)
    }

    override fun onDestroy() {
        st.removeListener(this)
        Menus.forget(this)
        if (current === this) current = null
        Art.listeners.remove(artListener)
        try { unregisterReceiver(pkgReceiver) } catch (_: Exception) { }
        getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayListener)
        main.removeCallbacks(bottomBack)
        super.onDestroy()
    }

    /** When this screen came back from a game or app (Home brought it back: [onNewIntent] comes right after). */
    private var backAt = 0L

    override fun onStart() {
        super.onStart()
        started = true
        val played = st.topBusy  // a game or app was up here
        if (played) backAt = android.os.SystemClock.uptimeMillis()
        st.onTopShown()
        st.onTopHome()
        PlayTime.topBack()      // back from a game: add its play time
        Ra.topBack(played)      // … and your achievements are asked for again
    }

    /** Home pressed while the launcher is already showing: leave ••• Apps, back to your games. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (android.os.SystemClock.uptimeMillis() - backAt < 1000L) Launch.leftWithHome()
        st.onTopHome()
        st.backToGames()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        GameMode.trim(level)
    }

    override fun onStop() {
        started = false
        st.saveNow()            // a game is starting (or the screen went off): nothing waits to be saved
        st.homeVisible = false
        // A game or app now covers the top screen: new apps will open on the bottom screen.
        if (!isFinishing) st.onTopHidden(this)
        PlayTime.topCovered()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        Notes.inFront(this)     // Twin's messages may show up here again
        st.endLaunch()      // back from a game: stop the Play button animation
        hideBars()
        // Came back from the "All files access" page with permission? Scan right away.
        // Coming back from a game or the apps screen changes nothing in your folders: no scan.
        // (New ROMs: Settings → Games & folders → Rescan games.)
        st.homeVisible = true
        if (st.refreshAccess()) st.rescan() else st.scanIfDirty()
        st.checkShortcuts()
        when {
            // Nothing else down there: put our grid on the bottom screen.
            !st.bottomBusy -> if (!Rest.comingBack(this)) { Launch.showBottom(this); st.checkBottomSoon(this) }
            // A game left its second screen down there (e.g. a DS emulator): take the bottom screen back.
            st.bottomTakenByGame -> st.reclaimBottom(this)
            // You put an app on the bottom screen yourself: leave it there. The grid is up here now.
        }
        checkLayout()
        main.removeCallbacks(tickRun)
        main.post(tickRun)
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        Dialogs.front(this, isTopResumedActivity)
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) Dialogs.touched(this)
        return super.dispatchTouchEvent(ev)
    }

    override fun onPause() {
        main.removeCallbacks(tickRun)
        Notes.notInFront(this)  // a game or app is coming up here: a message showing moves to the bottom screen
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) Controls.releaseSticks()      // a stick held as a game opens never keeps pressing
        if (hasFocus) hideBars()
        // Back from Android's keyboard pages or its "Choose keyboard" list (it may open up here while Settings is on the
        // bottom screen): Settings, on either screen, shows Twin keyboard's steps as they are now
        if (hasFocus && st.optionsOpen) (options ?: OptionsView.host)?.let { TwinKeyboard.forgetStatus(); it.invalidate() }
    }

    override fun onSelectionChanged() {
        if (bg.followsSelection()) { bg.invalidateSelf(); plainBg.invalidateSelf() }
    }

    /** (Nothing up here shows where the controller is on the bottom screen: its own views redraw.) */
    override fun onZoneChanged() {}

    override fun onStyleChanged() {
        bg.invalidateSelf()
        plainBg.invalidateSelf()
        checkLayout()   // Banner ↔ Card
        options?.visibility = if (st.optionsOpen) View.VISIBLE else View.GONE
        root.invalidate()
    }

    private fun hideBars() {
        window.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }



    private var onArtFolder: ((String) -> Unit)? = null

    override fun pickArtFolder(onPicked: (String) -> Unit) {
        onArtFolder = onPicked
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, PICK_ART_FOLDER, ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle())
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, PICK_ART_FOLDER)
            } catch (_: Exception) {
                Notes.show(this, "Folder picker not available")
            }
        }
    }

    // ---- your own pictures for the art screen
    private var onImage: ((android.net.Uri) -> Unit)? = null

    override fun pickImage(onPicked: (android.net.Uri) -> Unit) {
        onImage = onPicked
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, PICK_IMAGE, ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle())
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, PICK_IMAGE)
            } catch (_: Exception) {
                Notes.show(this, "No file picker found")
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        Controls.onKeyDown(this, keyCode, event) || super.onKeyDown(keyCode, event)

    /** Analog L2 / R2 → dock. The stick still moves like the D-pad. */
    override fun onGenericMotionEvent(event: android.view.MotionEvent): Boolean =
        Controls.onMotion(this, event) || super.onGenericMotionEvent(event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        Controls.onKeyUp(keyCode) || super.onKeyUp(keyCode, event)

    // ---- single-screen mode: Options + folder picker live up here too

    private var options: OptionsView? = null

    /**
     * Android's folder picker. It always opens from here (the top screen), even when you tap
     * "+ Add a folder" on the bottom screen, so the bottom screen stays in Settings.
     */
    fun pickFolder() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION), PICK_FOLDER)
        } catch (_: Exception) {
            Notes.show(this, "Folder picker not available")
        }
    }

    // ---- folder access for emulators (RomAccess)
    private var onRomAccess: ((Boolean) -> Unit)? = null

    /**
     * Android's folder picker, opened at [start], so you can share your games folder with emulators.
     * [done] gets true if you picked a folder. False if the picker isn't available.
     */
    fun askRomAccess(start: java.io.File?, done: (Boolean) -> Unit): Boolean {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        start?.let { RomAccess.initialUri(it) }?.let { i.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, it) }
        onRomAccess = done
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()
        val opened = try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, PICK_ROM_ACCESS, opts); true
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, PICK_ROM_ACCESS); true
            } catch (_: Exception) { false }
        }
        if (!opened) { onRomAccess = null; return false }
        Notes.show(this, "Let emulators open your games: pick your games folder, then “Use this folder” → Allow", long = true, orAndroid = true)
        return true
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_ROM_ACCESS) {
            val tree = if (resultCode == RESULT_OK) data?.data else null
            val ok = tree != null && RomAccess.keep(this, tree, data?.flags ?: 0)
            val done = onRomAccess
            onRomAccess = null
            OptionsView.host?.invalidate()
            done?.invoke(ok)
            return
        }
        if (requestCode == PICK_ART_FOLDER) {
            val path = if (resultCode == RESULT_OK) data?.data?.let { Launch.treeToPath(it) } else null
            if (path != null) onArtFolder?.invoke(path)
            onArtFolder = null
            return
        }
        if (requestCode == PICK_IMAGE) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) onImage?.invoke(uri)
            onImage = null
            return
        }
        if (requestCode != PICK_FOLDER || resultCode != RESULT_OK) return
        val path = data?.data?.let { Launch.treeToPath(it) } ?: return
        data.data?.let { RomAccess.keep(this, it, data.flags) }   // emulators can open games from it too
        st.chooseSystemFor(path)
        if (!st.hasFileAccess) Launch.requestFileAccess(this)
    }

    companion object {
        /** The top screen, if it's running (the bottom screen opens pickers through it). */
        var current: MainActivity? = null; private set
        private const val PICK_FOLDER = 8
        private const val PICK_ART_FOLDER = 12
        private const val PICK_IMAGE = 10
        private const val PICK_ROM_ACCESS = 14
    }
}
