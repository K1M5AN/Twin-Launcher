package com.twin.launcher

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout

/**
 * Twin keyboard: Twin's own Android keyboard, set up in Settings → Home & system → Keyboard (3 steps: turn it on,
 * let it open on the bottom screen, make it your main keyboard). [KeyboardPanel] shows it; this sends its keys to
 * the app: into a text box, or (a game with no text box) as key presses, like a USB keyboard's.
 * Nothing you type is kept, and nothing is sent anywhere but to the app you type in.
 */
class TwinKeyboard : InputMethodService() {

    companion object {
        /** Twin keyboard while Android is using it, or null. */
        @Volatile var current: TwinKeyboard? = null
            private set

        /** Twin keyboard's id in Android's list of keyboards ("com.twin.launcher/.TwinKeyboard"). */
        fun id(ctx: Context): String = ComponentName(ctx, TwinKeyboard::class.java).flattenToShortString()

        /** The 3 setup steps: turned on (1), the main keyboard (3), allowed over other apps on the bottom screen (2). */
        class Status(val on: Boolean, val main: Boolean, val overlay: Boolean) {
            val ready: Boolean get() = on && main && overlay
        }

        private var cached: Status? = null
        private var cachedAt = 0L

        /** The 3 steps as they are now. Each look is a call to Android, so a drawn list asks at most once a second. */
        fun status(ctx: Context, fresh: Boolean = false): Status {
            val now = SystemClock.uptimeMillis()
            cached?.let { if (!fresh && now - cachedAt < 1000L) return it }
            val s = Status(enabled(ctx), isMain(ctx), overlayAllowed(ctx))
            cached = s
            cachedAt = now
            return s
        }

        /** Back from Android's pages: look again next time. */
        fun forgetStatus() { cached = null }

        fun enabled(ctx: Context): Boolean = try {
            val id = id(ctx)
            ctx.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.any { it.id == id } == true
        } catch (_: Throwable) { false }

        fun isMain(ctx: Context): Boolean = try {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) == id(ctx)
        } catch (_: Throwable) { false }

        /** Another keyboard that's turned on in Android's list and types (not voice typing): its id, or null. */
        fun other(ctx: Context): String? = try {
            val id = id(ctx)
            ctx.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.firstOrNull { m ->
                m.id != id && (m.subtypeCount == 0 ||
                    (0 until m.subtypeCount).any { m.getSubtypeAt(it).let { s -> !s.isAuxiliary && s.mode != "voice" } })
            }?.id
        } catch (_: Throwable) { null }

        fun overlayAllowed(ctx: Context): Boolean = try { Settings.canDrawOverlays(ctx) } catch (_: Throwable) { false }

        /**
         * Step 3: Android's "Choose keyboard" list. Android opens it only when the screen it types into asks: the one
         * with the focus (where you touched last; the controller goes there too), and that may be the other screen,
         * not the one showing Settings. So Twin asks from its screen with the focus, a moment later (so a tap that
         * just moved the focus has landed). [ctx]: the screen with Settings.
         */
        fun choose(ctx: Context) {
            later.postDelayed({
                val b = BottomActivity.current()
                if (b != null && !isMain(ctx) && Rest.keepsFocus(b)) {
                    chooseOver(b)
                    return@postDelayed
                }
                for (c in askFrom(ctx, listOf(MainActivity.current, BottomActivity.current()), isMain(ctx))) {
                    try { c.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker() } catch (_: Throwable) { }
                }
            }, 150L)
        }

        /**
         * A Windows game is up and keeps the focus (see [Rest.sync]): Android wouldn't answer. So [a]'s screen gets the
         * place in front, and a window that can't be seen takes the focus there, only while the list is open. After that
         * the game gets it back by itself.
         */
        private fun chooseOver(a: Activity) {
            FrontActivity.start(a, FrontActivity::class.java, a.display?.displayId ?: return)
            later.postDelayed({ askOver(a) }, 250L)
        }

        private fun askOver(a: Activity) {
            if (a.isFinishing || a.isDestroyed) return
            val d = android.app.Dialog(a, android.R.style.Theme_Translucent_NoTitleBar)
            val close = Runnable {
                try { d.dismiss() } catch (_: Exception) { }
                LauncherState.refreshUi()          // (Settings: "Main ✓". Its own window doesn't get the focus back, that's the game's)
            }
            var asked = false
            d.setContentView(object : View(a) {
                override fun onWindowFocusChanged(has: Boolean) {
                    super.onWindowFocusChanged(has)
                    if (!has) { later.removeCallbacks(close); return }          // (the list is open)
                    if (asked) { later.post(close); return }                    // (and closed again)
                    asked = true
                    later.postDelayed({
                        try { a.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker() } catch (_: Throwable) { }
                    }, 100L)
                    later.postDelayed(close, 1500L)
                }
            })
            d.window?.run {
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
                setLayout(1, 1)
                setGravity(Gravity.TOP or Gravity.START)
            }
            try { d.show() } catch (_: WindowManager.BadTokenException) { }
        }

        /**
         * Who asks Android for its list: Twin's screens that have the focus (one; both when each screen keeps its own –
         * Android answers only the one it types into, and quietly ignores the other). None has it (a window of Twin's
         * own over one): [ctx] and every screen of Twin's ask, and Android answers the right one. Twin keyboard already
         * the main keyboard: Android answers any of them, so just one asks (one list): the one with the focus, or [ctx].
         */
        fun askFrom(ctx: Context, screens: List<Activity?>, main: Boolean): List<Context> {
            val alive = screens.filterNotNull().distinct().filter { !it.isFinishing && !it.isDestroyed }
            val focused = alive.filter { it.hasWindowFocus() }
            if (main) return listOf(focused.firstOrNull() ?: ctx)
            if (focused.isNotEmpty()) return focused
            return (listOf(ctx) + alive).distinct()
        }

        private val later by lazy { Handler(Looper.getMainLooper()) }

        private const val FLAGS = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        /** Ctrl, Alt, Shift: the key that goes down first, and what it adds to the keys after it. */
        private val MODS = listOf(
            KeyEvent.KEYCODE_CTRL_LEFT to KbState.CTRL,
            KeyEvent.KEYCODE_ALT_LEFT to KbState.ALT,
            KeyEvent.KEYCODE_SHIFT_LEFT to KbState.SHIFT,
        )
    }

    /** The keyboard's own window: empty (the keys are on the bottom screen), or the keys themselves. */
    private var holder: FrameLayout? = null

    override fun onCreate() {
        super.onCreate()
        current = this
        LauncherState.lookOnly(this)
        Sounds.init()
        KeyboardPanel.started(this)
    }

    /**
     * Turned off in Twin's Settings: the keyboard you had before takes over (or another one that's turned on). False:
     * there is no other keyboard, so this one stays – a text box always gets one.
     */
    fun stepAside(): Boolean {
        val to = other(this) ?: return false
        return try {
            if (!switchToPreviousInputMethod()) switchInputMethod(to)
            KeyboardPanel.left(this)
            true
        } catch (_: Throwable) { false }
    }

    override fun onDestroy() {
        // (Android may already have started the next one, e.g. for the other screen: then that one is in charge)
        if (current === this) {
            KeyboardPanel.serviceGone()
            current = null
        }
        keysInWindow(false)
        super.onDestroy()
    }

    /**
     * Never the whole screen (Android does that on landscape screens otherwise: a white box covers the app). The Thor's
     * Android doesn't ask the first one: there every keyboard on a landscape screen counts as full-screen, and apps don't
     * make room for it. So these say it too.
     */
    override fun onEvaluateFullscreenMode(): Boolean = false
    override fun isFullscreenMode(): Boolean = false
    override fun isExtractViewShown(): Boolean = false
    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) =
        super.onConfigureWindow(win, false, isCandidatesOnly)

    /** Android's bar under (or without) the keys is black, whatever the app behind it looks like. */
    @Suppress("DEPRECATION")
    private fun blackBar() {
        val w = window?.window ?: return
        w.navigationBarColor = android.graphics.Color.BLACK
        w.insetsController?.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
    }

    /** Always shown when a text box asks (with the controller plugged in, Android could think a keyboard is there). */
    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onCreateInputView(): View {
        val h = FrameLayout(this)
        holder = h
        blackBar()
        if (KeyboardPanel.visible && KeyboardPanel.inImeWindow) keysInWindow(true)
        return h
    }

    /** The screen the keyboard's own window is on (Android puts it with the text box when that screen can have it), or -1. */
    fun windowDisplayId(): Int = try { display?.displayId ?: -1 } catch (_: Throwable) { -1 }

    /** Puts the keys in the keyboard's own window ([on]), or leaves it empty (they're on the bottom screen). */
    fun keysInWindow(on: Boolean) {
        val h = holder ?: return
        if (on == (h.childCount > 0)) return
        h.removeAllViews()
        if (on) {
            val height = (resources.displayMetrics.heightPixels / 2).coerceAtLeast(1)
            h.addView(KeyboardView(this), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, height))
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        KeyboardPanel.inputChanged()       // another app or text box: the line on top says where the keys go
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (!KeyboardPanel.isOn(this) && stepAside()) return
        KeyboardPanel.showForText(this)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        if (current === this) KeyboardPanel.textFinished()
        super.onFinishInputView(finishingInput)
    }

    /** Keys on the bottom screen: the app keeps its whole screen, and touches there all go to it. */
    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        if ((holder?.childCount ?: 0) == 0) {
            val h = window?.window?.decorView?.height ?: 0
            outInsets.contentTopInsets = h
            outInsets.visibleTopInsets = h
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.setEmpty()
        }
    }

    // ---- the Thor's buttons while the keyboard shows (the app doesn't get them meanwhile)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        KeyboardPanel.padKey(keyCode, event.repeatCount) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        KeyboardPanel.padKeyUp(keyCode) || super.onKeyUp(keyCode, event)

    override fun onGenericMotionEvent(event: MotionEvent): Boolean =
        KeyboardPanel.motion(event) || super.onGenericMotionEvent(event)

    // ---- sending

    /**
     * Sends [out] to the app. [asKeys]: as key presses (a game with no text box), else into the text box.
     * False if there's nothing to send it to.
     */
    fun send(out: KbState.Out, asKeys: Boolean): Boolean {
        currentInputConnection ?: return false
        when (out) {
            is KbState.Out.Text ->
                if (!asKeys && out.meta == 0) sendKeyChar(out.c) else return charKeys(out.c, out.meta)
            is KbState.Out.Code -> keys(out.code, out.meta)
            is KbState.Out.Backspace ->
                if (!asKeys && out.meta == 0) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) else keys(KeyEvent.KEYCODE_DEL, out.meta)
            // In a text box Enter does what the box wants (Search, Next, a new line …)
            is KbState.Out.Enter ->
                if (!asKeys && out.meta == 0) sendKeyChar('\n') else keys(KeyEvent.KEYCODE_ENTER, out.meta)
        }
        return true
    }

    private fun ev(t: Long, action: Int, code: Int, meta: Int) =
        KeyEvent(t, t, action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, FLAGS)

    /** [code] with Ctrl / Alt / Shift held ([meta]), like a real keyboard: those go down first and up last. */
    private fun keys(code: Int, meta: Int) {
        val ic = currentInputConnection ?: return
        val t = SystemClock.uptimeMillis()
        val mods = MODS.filter { (meta and it.second) != 0 }
        var m = 0
        for ((k, bits) in mods) { m = m or bits; ic.sendKeyEvent(ev(t, KeyEvent.ACTION_DOWN, k, m)) }
        ic.sendKeyEvent(ev(t, KeyEvent.ACTION_DOWN, code, m))
        ic.sendKeyEvent(ev(t, KeyEvent.ACTION_UP, code, m))
        for ((k, bits) in mods.asReversed()) { m = m and bits.inv(); ic.sendKeyEvent(ev(t, KeyEvent.ACTION_UP, k, m)) }
    }

    /**
     * A character as key presses (its key, with Shift if it needs it), plus Ctrl / Alt if [meta] has them:
     * a US PC keyboard's key first (what a game gets from a USB keyboard), else Android's own map, else as text.
     */
    private fun charKeys(c: Char, meta: Int): Boolean {
        val ic = currentInputConnection ?: return false
        KbLayout.usKey(c)?.let { (code, shift) ->
            keys(code, meta or (if (shift) KbState.SHIFT else 0))
            return true
        }
        val evs = try { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(charArrayOf(c)) } catch (_: Throwable) { null }
        val down = evs?.firstOrNull { it.action == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(it.keyCode) }
        if (down == null) {
            if (meta != 0) return false
            ic.commitText(c.toString(), 1)        // no key types it: as text
            return true
        }
        var need = 0
        if ((down.metaState and KeyEvent.META_SHIFT_ON) != 0) need = need or KbState.SHIFT
        if ((down.metaState and KeyEvent.META_ALT_ON) != 0) need = need or KbState.ALT
        if ((down.metaState and KeyEvent.META_CTRL_ON) != 0) need = need or KbState.CTRL
        keys(down.keyCode, meta or need)
        return true
    }
}
