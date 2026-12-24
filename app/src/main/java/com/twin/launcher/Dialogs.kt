package com.twin.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.SeekBar
import java.lang.ref.WeakReference

/**
 * Twin's small windows (a text box, a slider, "Delete …?"): which screen they open on, and the controller in them.
 *
 * The Thor can keep the controller on the top screen whatever you touch (its own setting). A window on the bottom screen
 * then never gets a button: the top screen passes them on here ([key], from [Controls]), so they reach the window (and
 * Twin keyboard, if that shows) and never the game behind it.
 */
object Dialogs {
    private var open: WeakReference<AlertDialog>? = null
    /** Twin's screen that Android has in front of the other one, and the one you touched last. */
    private var top: WeakReference<Activity>? = null
    private var touched: WeakReference<Activity>? = null
    private var touchedAt = 0L

    /** One of Twin's screens is the one in front now, or isn't any more (onTopResumedActivityChanged). */
    fun front(a: Activity, isTop: Boolean) {
        if (isTop) top = WeakReference(a) else if (top?.get() === a) top = null
    }

    /** A finger went down on [a] (Android puts that screen in front, but only a moment later). */
    fun touched(a: Activity) {
        touched = WeakReference(a)
        touchedAt = SystemClock.uptimeMillis()
    }

    /**
     * The screen for a text box: the one you use now. Android opens the keyboard only there, and the controller may have
     * asked from the other one ([ctx]).
     */
    fun screenFor(ctx: Context): Context {
        touched?.get()?.let { if (SystemClock.uptimeMillis() - touchedAt < 1500L && Notes.isFront(it)) return it }
        top?.get()?.let { if (Notes.isFront(it)) return it }
        return ctx
    }

    fun builder(ctx: Context): AlertDialog.Builder = AlertDialog.Builder(ctx,
        if (LauncherState.darkUi) android.R.style.Theme_DeviceDefault_Dialog_Alert
        else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)

    fun show(d: AlertDialog) {
        d.create()          // (it has no window contents before this)
        // Android's bars stay away behind it, as on Twin's screens
        d.window?.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // The controller is on this screen: Android moves between the buttons itself, A and B are ours
        d.setOnKeyListener { _, code, e ->
            when (code) {
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B -> {
                    if (e.action == KeyEvent.ACTION_DOWN) button(d, code, e.repeatCount == 0)
                    true
                }
                else -> false
            }
        }
        // (Its screen can be gone by now: the bottom one was closed while you picked a folder on the top one)
        try { d.show() } catch (_: android.view.WindowManager.BadTokenException) { return }
        open = WeakReference(d)
    }

    /**
     * A Windows game is up and keeps the focus: Android opens no keyboard for [edit] then. So its screen gets the place in
     * front while you type. After that the game gets it back by itself (see [Rest]).
     */
    fun typeIn(edit: EditText) {
        val a = activityOf(edit.context) ?: return
        if (!Rest.keepsFocus(a)) return
        FrontActivity.start(a, FrontActivity::class.java, a.display?.displayId ?: return)
        edit.postDelayed({
            val imm = a.getSystemService(InputMethodManager::class.java)
            imm?.restartInput(edit)
            imm?.showSoftInput(edit, 0)
        }, 300L)
    }

    /** Closes the keyboard over the window of [edit] (it hides what the window says now). */
    fun keysAway(edit: EditText) {
        edit.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(edit.windowToken, 0)
    }

    /** The window that shows now (not one on a screen that a game or an app covers). */
    private fun current(): AlertDialog? = open?.get()?.takeIf { d ->
        d.isShowing && (activityOf(d.context)?.let { Notes.isFront(it) } ?: false)
    }

    val isOpen get() = current() != null

    /** A button that came to one of Twin's screens while a window shows: true if it was for the window. */
    fun key(keyCode: Int, e: KeyEvent): Boolean {
        val d = current() ?: return false
        if (KeyboardPanel.padKey(keyCode, e.repeatCount)) return true
        if (button(d, keyCode, e.repeatCount == 0)) return true
        val way = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            else -> return KeyEvent.isGamepadButton(keyCode)      // (the volume keys stay Android's)
        }
        move(d, way, e)
        return true
    }

    private fun button(d: AlertDialog, keyCode: Int, first: Boolean): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) press(d)
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (first) { d.cancel(); Sounds.move() }
            else -> return false
        }
        return true
    }

    /** A: the button with the ring. No ring yet (you touched the screen): it only shows it. */
    private fun press(d: AlertDialog) {
        val w = d.window ?: return
        when (val v = w.currentFocus) {
            null -> if (w.decorView.requestFocusFromTouch()) Sounds.move()
            is EditText -> v.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(v, 0)
            else -> v.performClick()
        }
    }

    private fun move(d: AlertDialog, way: Int, e: KeyEvent) {
        val w = d.window ?: return
        val cur = w.currentFocus
        if (cur == null) {
            if (!w.decorView.requestFocusFromTouch()) return
            Sounds.move()
            // (a slider shows where it is anyway: the first press moves it already)
            if (way == View.FOCUS_LEFT || way == View.FOCUS_RIGHT) (w.currentFocus as? SeekBar)?.dispatchKeyEvent(e)
            return
        }
        // ◀ ▶ on a slider move it, in a text box they move the cursor
        if ((way == View.FOCUS_LEFT || way == View.FOCUS_RIGHT) && cur.dispatchKeyEvent(e)) return
        if (cur.isInTouchMode) cur.requestFocusFromTouch()          // (after a touch Android has no ring for buttons)
        val next = cur.focusSearch(way) ?: return
        if (next !== cur && next.requestFocus(way)) Sounds.move()
    }

    private fun activityOf(ctx: Context): Activity? {
        var c: Context? = ctx
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }
}
