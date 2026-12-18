package com.twin.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.os.Bundle
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Bottom screen (3DS style): a touch grid with all your games, filters on top.
 * Options open over it.
 */
class BottomActivity : Activity(), LauncherState.Listener, ImagePicking {

    companion object {
        /** Display id we are currently visible on, or -1. Stops the top screen relaunching us. */
        @JvmStatic var shownOnDisplay = -1
        /** The bottom screen that is showing right now. */
        private var shownBy: BottomActivity? = null
        /** The newest bottom screen. Android may start a fresh one when you press Home down there; only one lives. */
        private var live: BottomActivity? = null
        /** The bottom screen (for Android's keyboard list, which opens only from the screen with the focus), or null. */
        fun current(): BottomActivity? = live
        private const val PICK_FOLDER = 7
        private const val PICK_ART_FOLDER = 11
        private const val PICK_IMAGE = 9
    }

    private val st = LauncherState
    private lateinit var root: FrameLayout
    private lateinit var options: OptionsView
    private lateinit var menu: MenuView
    private lateinit var sheet: ItemSheetView
    private lateinit var picker: ArtPickerView
    /** The dock, filters and games. */
    private lateinit var column: LinearLayout
    private val bg = BackdropDrawable()
    private val artListener: () -> Unit = { if (bg.usesArt()) bg.invalidateSelf() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val onDisplay = try { display?.displayId } catch (_: Exception) { null }
        if (onDisplay == Display.DEFAULT_DISPLAY && Launch.secondaryDisplay(this) != null) {
            // Android put us on the TOP screen (it didn't take us as the bottom screen's home).
            // Leave, and put the bottom screen on the bottom display the plain way.
            Launch.homeIntentRefused = true
            finish()
            Launch.showBottom(this)
            return
        }
        // Only one bottom screen at a time.
        live?.let { if (it !== this && !it.isFinishing) it.finish() }
        live = this
        st.init(this, restored = savedInstanceState != null)     // (Twin stopped by Android while you played: see init)
        Sounds.init()

        val dock = DockView(this)
        val bar = BottomBarView(this)
        val grid = TileGridView(this, dense = true)
        menu = MenuView(this)
        sheet = ItemSheetView(this)
        picker = ArtPickerView(this).apply { background = StripeDrawable() }
        grid.onLaunch = { st.play(this, it) }
        grid.onLongPress = { item -> Menus.forItem(this, item) }
        dock.onMenu = { app -> Menus.forDock(this, app) }
        grid.onEmptyTap = {
            // Only the permission: game folders are added in Settings → Games & folders
            if (!st.hasFileAccess) Launch.requestFileAccess(this)
        }
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // The selected game's ring and marks (a big tile in the top row) may reach over the filter row: not
            // cut at the games' top edge. The games keep everything else inside (TileGridView), and the dock and
            // filter row stay cut at their own edges, exactly as before.
            clipChildren = false
            addView(dock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.13f))
            addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.095f))
            addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.775f))
        }
        for (v in listOf<View>(dock, bar)) {
            v.addOnLayoutChangeListener { x, l, t, r, b, _, _, _, _ -> x.clipBounds = android.graphics.Rect(0, 0, r - l, b - t) }
        }
        // No filter row (only "All games"): the games take its place, the dock stays the same size
        bar.onShown = { shown ->
            (grid.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                val wgt = if (shown) 0.775f else 0.87f
                if (lp.weight != wgt) { lp.weight = wgt; grid.layoutParams = lp }
            }
        }
        options = OptionsView(this).apply {
            background = BackdropDrawable().apply { wallpaper = false }    // the look's own background, solid
            onAddFolder = { pickFolder() }
            visibility = View.GONE
        }
        root = FrameLayout(this).apply {
            background = bg
            addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            // While a game plays up there and your games show: the "Playing …" button back to Now playing
            addView(NowPlayingPillView(this@BottomActivity), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(options, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(picker, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(sheet, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))      // Y: a game's or app's options
            // While a game plays up there: Now playing, and changing it (list menus show over both)
            // Its Achievements widget, tapped: your achievements over it, as an options card of their own (B / Y / a tap
            // beside it: back to Now playing)
            val npAchievements = ItemSheetView(this@BottomActivity).apply { onClosed = { NowPlaying.closeAchievements() } }
            addView(NowPlayingView(this@BottomActivity).apply { achList = npAchievements },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(npAchievements, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(NowPlayingEditView(this@BottomActivity), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(menu, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            // Moving a game's picture: a touch pad over everything (hidden the rest of the time)
            addView(FramePadView(this@BottomActivity), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        Menus.host = menu
        Menus.sheet = sheet
        Picker.host = picker
        OptionsView.host = options
        setContentView(root)
        coverCheck()
        st.addListener(this)
        Art.listeners.add(artListener)

        // Android may start us on its own (as the secondary-screen home) before the top screen loads.
        if (st.tabs.isEmpty()) {
            st.reloadApps()
            st.rescan()
        }
    }

    override fun onDestroy() {
        if (live === this) live = null
        if (shownBy === this) { shownBy = null; shownOnDisplay = -1 }
        st.removeListener(this)
        Art.listeners.remove(artListener)
        Menus.forget(this)
        super.onDestroy()
    }

    /** The backdrop follows the selected game. */
    override fun onSelectionChanged() { if (bg.followsSelection()) bg.invalidateSelf() }

    override fun onStyleChanged() {
        bg.invalidateSelf()
        options.visibility = if (st.optionsOpen) View.VISIBLE else View.GONE
        coverCheck()
        root.invalidate()
    }
    /** (The background doesn't show where the controller is: the dock, filters and games redraw themselves.) */
    override fun onZoneChanged() {}

    /**
     * While Now playing (or changing it) covers the whole screen, the dock, filters and games under it aren't drawn
     * (nor kept in graphics memory). They come back as they were when it goes.
     */
    private fun coverCheck() {
        val covered = NowPlaying.showing || NowPlaying.editing
        val v = if (covered) View.INVISIBLE else View.VISIBLE
        if (column.visibility != v) column.visibility = v
        // Under Now playing (it covers all of it) the look's background isn't painted every frame for nothing
        val b = if (covered) null else bg
        if (root.background !== b) root.background = b
    }

    override fun onStart() {
        super.onStart()
        shownOnDisplay = try { display?.displayId ?: -1 } catch (_: Exception) { -1 }
        shownBy = this
        st.onBottomShown()
    }

    /** Home pressed on the bottom screen while we're showing: leave ••• Apps, back to your games. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        st.backToGames()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) Controls.releaseSticks()      // a stick held as something else opens never keeps pressing
        // Back from Android's keyboard pages or its "Choose keyboard" list: Settings shows Twin keyboard's steps as they are now
        if (hasFocus && st.optionsOpen && ::options.isInitialized) { TwinKeyboard.forgetStatus(); options.invalidate() }
    }

    override fun onPause() {
        Notes.notInFront(this)  // an app or a game is coming up here: a message showing moves to the top screen
        super.onPause()
    }

    override fun onStop() {
        st.saveNow()            // an app or a game is taking this screen (or it went off): nothing waits to be saved
        if (shownBy === this) { shownBy = null; shownOnDisplay = -1 }
        // Another app now covers the bottom screen → the top screen shows the grid instead.
        if (!isFinishing && live === this) st.onBottomHidden(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        Notes.inFront(this)     // Twin's messages may show up here again
        window.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        if (st.refreshAccess()) st.rescan()
        Menus.host = menu
        Menus.sheet = sheet
        Picker.host = picker
        OptionsView.host = options
        onStyleChanged()
    }

    /**
     * The top screen opens Android's pickers for us. If they opened from here, Android would take our
     * bottom screen along to the top display and the old AYN screen would show down here instead.
     */
    private fun top(): MainActivity? = MainActivity.current?.takeIf { !it.isFinishing && !it.isDestroyed }

    /** Android's folder picker, shown on the big top screen. Then: "What's in this folder?" */
    fun pickFolder() {
        top()?.let { it.pickFolder(); return }
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, PICK_FOLDER, opts.toBundle())
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, PICK_FOLDER)
            } catch (_: Exception) {
                Notes.show(this, "Folder picker not available")
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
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



    private var onArtFolder: ((String) -> Unit)? = null

    override fun pickArtFolder(onPicked: (String) -> Unit) {
        top()?.let { it.pickArtFolder(onPicked); return }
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
        top()?.let { it.pickImage(onPicked); return }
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

    /** Any touch down here while your games show over Now playing: they stay a while longer. */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) NowPlaying.activity()
        return super.dispatchTouchEvent(ev)
    }

    /** Analog L2 / R2 → dock. The stick still moves like the D-pad. */
    override fun onGenericMotionEvent(event: android.view.MotionEvent): Boolean =
        Controls.onMotion(this, event) || super.onGenericMotionEvent(event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        Controls.onKeyUp(keyCode) || super.onKeyUp(keyCode, event)
}
