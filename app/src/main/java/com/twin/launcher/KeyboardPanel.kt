package com.twin.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowManager
import kotlin.math.abs

/**
 * Where Twin keyboard shows, and what its keys do.
 *
 * It opens on the lower half of the bottom screen, in a window of its own that never takes the controller or the
 * text box away from the app you type in (that app keeps it, on either screen). Two ways it opens:
 *  - TEXT: you tap a text box in any app (Twin keyboard is your main keyboard): the keys type into it.
 *  - GAME: the keyboard button in the dock, for a game with no text box (a name to type in a Windows game):
 *    the keys go to the game like a USB keyboard's. Tap the game once first, so it has the controller.
 * Without the bottom screen (it's off, or "Where it opens: With the app"), a text box gets the keyboard in the
 * usual place instead, on the app's own screen; so does a text box on the bottom screen itself (the app there then
 * moves up out of the way). Nothing typed is kept anywhere; the line on top shows what you
 * typed into a game only while the keyboard is open.
 * Main thread only.
 */
object KeyboardPanel {
    enum class Mode { TEXT, GAME }

    val state = KbState()
    var mode = Mode.TEXT; private set
    /** The keyboard is on screen. */
    var visible = false; private set
    /** It's in the keyboard's own window (on the app's screen), not on the bottom screen. */
    var inImeWindow = false; private set
    /** The keyboards on screen (one at a time), redrawn when something changes. */
    val views = HashSet<KeyboardView>()

    /** The last key that types nothing you can see ("Sent: F5"), and what you typed into a game. */
    private var sent = ""
    private var echo = ""
    private var flashAt: Triple<Int, Int, Int>? = null
    /** Copy, Paste or Cut just tapped (its index in [KbLayout.EDITS]; -1 none): it lights up a moment, like a key. */
    private var flashEdit = -1

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val flashRun = Runnable { flashAt = null; flashEdit = -1; redraw() }
    /** A text box let go of the keyboard: it goes, unless another one takes it right away (no flicker). */
    private val closeRun = Runnable { if (mode == Mode.TEXT) closeItself() }
    private var closedAt = 0L
    private fun closeItself() { if (visible) closedAt = android.os.SystemClock.uptimeMillis(); close() }

    private var overlay: KeyboardView? = null
    private var overlayWm: WindowManager? = null

    // ---------------------------------------------------------------- setting: where it opens

    private const val PREF_BOTTOM = "kbBottom"
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("twin", Context.MODE_PRIVATE)

    /** Settings → Home & system → Keyboard → Where it opens: the bottom screen (true) or with the app. */
    fun onBottom(ctx: Context): Boolean = try { prefs(ctx).getBoolean(PREF_BOTTOM, true) } catch (_: Throwable) { true }

    fun setOnBottom(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(PREF_BOTTOM, on).apply()
        if (visible && mode == Mode.TEXT) hide()       // opens in the new place next time
    }

    // ---------------------------------------------------------------- setting: on / off

    private const val PREF_ON = "kbOn"
    /** Turned off, but Android still has it as the main keyboard: it hands over the next time a text box asks. */
    private const val PREF_LEAVING = "kbLeaving"

    /**
     * Settings → Home & system → Keyboard → Twin keyboard (on unless you turned it off). Off: no keyboard button in the
     * dock, and text boxes get your other keyboard.
     */
    fun isOn(ctx: Context): Boolean = try { prefs(ctx).getBoolean(PREF_ON, true) } catch (_: Throwable) { true }

    /**
     * Turns Twin keyboard on or off. Off: it closes, and if it's your main keyboard the one you had before takes over.
     * (On again: only you can make it the main keyboard, in Android's own list, see [TwinKeyboard.choose].)
     */
    fun setOn(ctx: Context, on: Boolean) {
        if (on == isOn(ctx)) return
        val leaving = !on && TwinKeyboard.isMain(ctx)
        prefs(ctx).edit().putBoolean(PREF_ON, on).putBoolean(PREF_LEAVING, leaving).apply()
        if (!on) {
            hide()
            if (leaving) TwinKeyboard.current?.stepAside()
        }
        TwinKeyboard.forgetStatus()
        LauncherState.refreshUi()       // the dock's button comes or goes
    }

    /** Another keyboard has taken over from Twin's (it was turned off). */
    fun left(ctx: Context) = prefs(ctx).edit().putBoolean(PREF_LEAVING, false).apply()

    /** Android starts Twin keyboard. Turned off, and it had handed over: you chose it in Android's list, so it's on again. */
    fun started(ctx: Context) {
        if (isOn(ctx) || prefs(ctx).getBoolean(PREF_LEAVING, false)) return
        prefs(ctx).edit().putBoolean(PREF_ON, true).apply()
        TwinKeyboard.forgetStatus()
        if (LauncherState.ready) LauncherState.refreshUi()
    }

    // ---------------------------------------------------------------- opening and closing

    /** The dock's keyboard button: open it for the game on screen, or close it. */
    fun dockButton(ctx: Context) {
        if (visible) { hide(); return }
        // (The finger going down on the button already closed it: the text box on the other screen let go of it)
        if (android.os.SystemClock.uptimeMillis() - closedAt < 500L) return
        val s = TwinKeyboard.status(ctx, fresh = true)
        if (!s.ready) {
            LauncherState.setOptions(true)
            OptionsView.host?.openKeyboardSetup()
            Notes.show(ctx, "Set up Twin keyboard first: 3 steps here", long = true)
            return
        }
        if (Launch.secondaryDisplay(ctx) == null) {
            Notes.show(ctx, "Twin keyboard opens on the bottom screen, and it's off", long = true)
            return
        }
        main.removeCallbacks(closeRun)
        if (!showOverlay(ctx)) {
            Notes.show(ctx, "Couldn't open Twin keyboard", long = true)
            return
        }
        mode = Mode.GAME
        opened()
        TwinKeyboard.current?.keysInWindow(false)
        inImeWindow = false
        visible = true
        changed()
    }

    /** A text box asked for the keyboard (Twin keyboard is the main keyboard). */
    fun showForText(ime: TwinKeyboard) {
        main.removeCallbacks(closeRun)
        if (!visible || mode != Mode.TEXT) opened()       // (from one text box to the next: as it was)
        mode = Mode.TEXT
        // A text box on the bottom screen itself: the keyboard's own window is down there already, and with it the
        // app moves up out of the way (Android does that only for its keyboard windows, not for one over the app)
        val bottom = Launch.secondaryDisplay(ime)
        val boxBelow = bottom != null && ime.windowDisplayId() == bottom.displayId
        if (onBottom(ime) && !boxBelow && showOverlay(ime)) {
            ime.keysInWindow(false)
            inImeWindow = false
        } else {
            removeOverlay()
            ime.keysInWindow(true)
            inImeWindow = true
        }
        visible = true
        changed()
    }

    /** The text box let go of the keyboard (Android hid it, or the app moved on). */
    fun textFinished() {
        if (mode != Mode.TEXT || !visible) return
        main.removeCallbacks(closeRun)
        main.postDelayed(closeRun, 120)
    }

    /** Android let go of Twin keyboard (it may come straight back, e.g. the other screen took the controller). */
    fun serviceGone() {
        if (mode == Mode.TEXT && visible) closeItself()
    }

    /** Another app or text box has the keyboard now: the line on top says where the keys go. */
    fun inputChanged() {
        if (visible) changed()
    }

    /** Close (top line), SELECT, or the dock button again. */
    fun hide() {
        if (!visible) return
        if (mode == Mode.TEXT) TwinKeyboard.current?.let { try { it.requestHideSelf(0) } catch (_: Throwable) { } }
        close()
    }

    private fun opened() {
        state.reset()
        sent = ""
        echo = ""
        flashAt = null
        flashEdit = -1
        held.clear()
        stickKey = 0
    }

    private fun close() {
        main.removeCallbacks(closeRun)
        visible = false
        removeOverlay()
        if (inImeWindow) TwinKeyboard.current?.keysInWindow(false)
        inImeWindow = false
        sent = ""
        echo = ""
        flashAt = null
        flashEdit = -1
        changed()
    }

    // ---------------------------------------------------------------- the window on the bottom screen

    /** True if it's on the bottom screen now. Needs the bottom screen and "Display over other apps". */
    private fun showOverlay(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val d = Launch.secondaryDisplay(app)
        // (Still on a bottom screen that was turned off meanwhile: not there any more)
        overlay?.let { if (d != null && it.display?.displayId == d.displayId) return true else removeOverlay() }
        if (d == null) return false
        if (!TwinKeyboard.overlayAllowed(app)) return false
        return try {
            val wctx = app.createDisplayContext(d).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            val wm = wctx.getSystemService(WindowManager::class.java) ?: return false
            val height = (wm.currentWindowMetrics.bounds.height() / 2).coerceAtLeast(1)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Never focusable: touching it keeps the text box (and the controller) with the app you type in
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.OPAQUE,
            ).apply {
                gravity = Gravity.BOTTOM
                title = "Twin keyboard"
                windowAnimations = 0
            }
            val v = KeyboardView(wctx)
            wm.addView(v, lp)
            overlay = v
            overlayWm = wm
            true
        } catch (_: Throwable) {
            overlay = null
            overlayWm = null
            false
        }
    }

    private fun removeOverlay() {
        val v = overlay ?: return
        overlay = null
        try { overlayWm?.removeViewImmediate(v) } catch (_: Throwable) { }
        overlayWm = null
    }

    // ---------------------------------------------------------------- keys

    /** A key touched on screen ([moveRing]: the ring goes there too). */
    fun tapKey(row: Int, index: Int, moveRing: Boolean) {
        if (moveRing) state.ringTo(row, index)
        val layer = state.layer
        val out = state.press(row, index)
        if (state.layer == layer) flash(row, index)       // (another set now: another key is in its place)
        deliver(out)
        changed()
    }

    fun tapLayer(l: Int) {
        state.setLayer(l)
        changed()
    }

    /**
     * Copy, Paste or Cut touched on the top line ([i]: its index in [KbLayout.EDITS]): its Ctrl shortcut goes to the
     * app, like any key (into the text box, or to the game), and the line on top says it was sent.
     */
    fun tapEdit(i: Int) {
        val k = KbLayout.EDITS.getOrNull(i) ?: return
        flashEdit = i
        main.removeCallbacks(flashRun)
        main.postDelayed(flashRun, 130)
        deliver(state.shortcut(k))
        changed()
    }

    fun isEditFlash(i: Int): Boolean = flashEdit == i

    fun isFlash(layer: Int, row: Int, index: Int): Boolean = flashAt == Triple(layer, row, index)

    private fun flash(row: Int, index: Int) {
        if (row < 0) return
        flashAt = Triple(state.layer, row, index)
        main.removeCallbacks(flashRun)
        main.postDelayed(flashRun, 130)
    }

    /** Where the keys go now. */
    private enum class Target { NONE, TEXT, APP }

    private fun target(): Target {
        val ime = TwinKeyboard.current ?: return Target.NONE
        val ei = ime.currentInputEditorInfo ?: return Target.NONE
        if (ime.currentInputConnection == null) return Target.NONE
        if ((ei.inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_NULL) return Target.TEXT
        val pkg = ei.packageName ?: return Target.NONE
        // Never Twin itself: its screens use those keys for other things (Enter would start the selected game)
        if (pkg == ime.packageName) return Target.NONE
        return Target.APP
    }

    private fun deliver(out: KbState.Out?) {
        if (out == null) return
        val t = target()
        if (t == Target.NONE) return
        val ime = TwinKeyboard.current ?: return
        if (!ime.send(out, asKeys = t == Target.APP)) return
        val game = t == Target.APP
        when (out) {
            is KbState.Out.Text ->
                if (out.meta != 0) sent = out.label
                else { sent = ""; if (game) echo = (echo + out.c).takeLast(40) }
            is KbState.Out.Backspace ->
                if (out.meta != 0) sent = out.label
                else { sent = ""; if (game) echo = echo.dropLast(1) }
            is KbState.Out.Enter -> { sent = out.label; echo = "" }
            is KbState.Out.Code -> sent = out.label
        }
    }

    /**
     * What the line on top shows. [hint]: with an [app], the words before its name ("Typing in Google Play Store");
     * without one, all of it ("Tap a text box").
     */
    class BarInfo(val app: String?, val echo: String, val hint: String, val hintAccent: Boolean, val mods: String, val sent: String)

    private val labels = HashMap<String, String>()

    private fun appLabel(ctx: Context, pkg: String): String = labels.getOrPut(pkg) {
        try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Throwable) { pkg }
    }

    fun barInfo(ctx: Context): BarInfo {
        val t = target()
        val pkg = TwinKeyboard.current?.currentInputEditorInfo?.packageName
        val app = if (t != Target.NONE && pkg != null) appLabel(ctx, pkg) else null
        val (hint, accent) = when {
            t == Target.NONE -> (if (mode == Mode.GAME) "Tap the game once, then type" else "Tap a text box") to true
            t == Target.TEXT -> (if (app != null) "Typing in" else "Typing in the text box") to false
            else -> (if (app != null) "Keys go to" else "Keys go to the game") to false
        }
        return BarInfo(app, if (t == Target.APP) echo.takeLast(12) else "", hint, accent, state.modsText(), sent)
    }

    // ---------------------------------------------------------------- the Thor's buttons

    /** Buttons used while it shows (so their "let go" doesn't reach the app either). */
    private val held = HashSet<Int>()

    /** A button while Twin keyboard is the keyboard: true if the keyboard used it. */
    fun padKey(keyCode: Int, repeat: Int): Boolean {
        // (Held down after it closed the keyboard: the app gets nothing of that press, neither down nor up)
        if (!visible) { if (repeat == 0) held.remove(keyCode); return keyCode in held }
        val layer = state.layer
        when (val r = state.pad(keyCode, repeat == 0)) {
            KbState.Pad.NotOurs -> return false
            KbState.Pad.Hide -> { if (repeat == 0) held.add(keyCode); hide(); return true }
            KbState.Pad.Used -> {
                if (keyCode in DPAD && repeat == 0) Sounds.move()
            }
            is KbState.Pad.Press -> {
                if (state.layer == layer) flash(r.row, r.index)
                deliver(r.out)
            }
        }
        if (repeat == 0) held.add(keyCode)      // (already held when the keyboard opened: the app gets its release)
        changed()
        return true
    }

    fun padKeyUp(keyCode: Int): Boolean = held.remove(keyCode)

    private val DPAD = setOf(android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN,
        android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT)

    /** Which way the D-pad (on pads that send it as a stick) or the left stick points: a D-pad key, or 0. */
    private var stickKey = 0

    /** The D-pad as a stick, and the left stick: they move the ring (one step per push) while it shows. */
    fun motion(e: MotionEvent): Boolean {
        if (!visible) return false
        if (e.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return false
        if (e.actionMasked != MotionEvent.ACTION_MOVE) return true
        val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val lx = e.getAxisValue(MotionEvent.AXIS_X)
        val ly = e.getAxisValue(MotionEvent.AXIS_Y)
        val (x, y) = if (abs(hx) > 0.5f || abs(hy) > 0.5f) hx to hy else lx to ly
        val ax = abs(x)
        val ay = abs(y)
        val key = when {
            maxOf(ax, ay) < (if (stickKey != 0) 0.35f else 0.55f) -> 0
            ax > ay -> if (x < 0) android.view.KeyEvent.KEYCODE_DPAD_LEFT else android.view.KeyEvent.KEYCODE_DPAD_RIGHT
            else -> if (y < 0) android.view.KeyEvent.KEYCODE_DPAD_UP else android.view.KeyEvent.KEYCODE_DPAD_DOWN
        }
        if (key != stickKey) {
            stickKey = key
            if (key != 0) { state.pad(key, true); Sounds.move(); changed() }
        }
        return true          // the game doesn't move while you type
    }

    // ---------------------------------------------------------------- redraw

    private fun redraw() {
        for (v in views.toList()) v.invalidate()
    }

    private fun changed() {
        redraw()
        DockView.current?.invalidate()
    }
}
