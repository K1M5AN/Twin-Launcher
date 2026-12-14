package com.twin.launcher

import android.content.ComponentName
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout

/**
 * Twin keyboard: Twin's own Android keyboard, set up in Settings → Home & system → Keyboard (3 steps: turn it on,
 * make it your main keyboard, let it open on the bottom screen). [KeyboardPanel] shows it; this sends its keys to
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

        /** The 3 setup steps: turned on, the main keyboard, allowed over other apps (on the bottom screen). */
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

        fun overlayAllowed(ctx: Context): Boolean = try { Settings.canDrawOverlays(ctx) } catch (_: Throwable) { false }

        /** Step 2: Android's "Choose keyboard" list (it opens only from the screen you just tapped). */
        fun choose(ctx: Context) {
            try { ctx.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker() } catch (_: Throwable) { }
        }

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
        Sounds.init()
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

    /** Never the whole screen (Android does that on landscape screens otherwise). */
    override fun onEvaluateFullscreenMode(): Boolean = false

    /** Always shown when a text box asks (with the controller plugged in, Android could think a keyboard is there). */
    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onCreateInputView(): View {
        val h = FrameLayout(this)
        holder = h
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
