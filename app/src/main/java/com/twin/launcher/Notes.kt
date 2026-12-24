package com.twin.launcher

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * Twin's short messages (what Android calls toasts), drawn inside Twin's own screen – never over a game or an app.
 *  - A message shows on the screen it came from.
 *  - A game or app is in front there: on Twin's other screen instead.
 *  - Twin is on neither screen: it waits (only as long as it would have shown) for one of Twin's screens to come back.
 *  - Its screen gets covered while it shows: it moves to Twin's other screen for the rest of its time.
 * (Android's own toasts can land on the top screen over a game, whichever screen asked for them.)
 */
object Notes {
    private const val SHORT_MS = 2000L
    private const val LONG_MS = 3500L

    private val main = Handler(Looper.getMainLooper())
    /** Twin's screens that are in front right now (resumed). Main thread only. */
    private val front = ArrayList<WeakReference<Activity>>()
    private var text: CharSequence? = null
    private var until = 0L
    /** The screen the message came from (null: from no screen, e.g. a picture saved in the background). */
    private var from: WeakReference<Activity>? = null
    private var view: View? = null
    private var shownIn: WeakReference<Activity>? = null
    /** Twin is on neither screen: Android's own toast instead (only for what Twin itself just opened, see [show]). */
    private var orAndroid: Context? = null
    private val endRun = Runnable { clear() }

    /**
     * Shows [s] for 2 s ([long]: 3.5 s, like Android's toasts). Any thread.
     * [orAndroid]: for a message about a system page Twin opened over itself (the folder picker): if that leaves Twin
     * on no screen, Android's own toast shows it over that page instead of nothing.
     */
    fun show(ctx: Context, s: CharSequence, long: Boolean = false, orAndroid: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { show(ctx, s, long, orAndroid) }; return }
        clear()
        text = s
        until = SystemClock.uptimeMillis() + if (long) LONG_MS else SHORT_MS
        from = activityOf(ctx)?.let { WeakReference(it) }
        this.orAndroid = if (orAndroid) ctx else null
        place()
        main.postDelayed(endRun, until - SystemClock.uptimeMillis())
    }

    /** A screen of Twin's came to the front (onResume): a message waiting for a screen shows there. */
    fun inFront(a: Activity) {
        front.removeAll { it.get().let { x -> x == null || x === a } }
        front += WeakReference(a)
        if (text != null && view == null) place()
    }

    /** A screen of Twin's left the front (onPause): its message moves to Twin's other screen, if that's in front. */
    fun notInFront(a: Activity) {
        front.removeAll { it.get().let { x -> x == null || x === a } }
        if (shownIn?.get() === a) { detach(); place() }
    }

    internal fun isFront(a: Activity) = !a.isFinishing && !a.isDestroyed && front.any { it.get() === a }

    /** The screen for the message now: where it came from, else the one you're using, else any of Twin's in front. */
    private fun place() {
        val s = text ?: return
        if (SystemClock.uptimeMillis() >= until) { clear(); return }
        val alive = front.mapNotNull { it.get() }.filter { isFront(it) }
        val a = from?.get()?.takeIf { isFront(it) }
            ?: alive.lastOrNull { it.hasWindowFocus() }
            ?: alive.lastOrNull()
        if (a == null) {
            // Twin is on no screen: wait for one (or, for the folder picker's message, Android's toast over it)
            orAndroid?.let { c ->
                val left = until - SystemClock.uptimeMillis()
                clear()
                try { android.widget.Toast.makeText(c, s, if (left > SHORT_MS) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show() } catch (_: Exception) { }
            }
            return
        }
        attach(a, s)
    }

    private fun attach(a: Activity, s: CharSequence) {
        val decor = a.window?.decorView as? ViewGroup ?: return
        val dm = a.resources.displayMetrics
        val d = dm.density
        val tv = TextView(a).apply {
            text = s
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Palette.text())
            gravity = Gravity.CENTER
            maxWidth = (dm.widthPixels * 0.8f).toInt()
            setPadding((20 * d).toInt(), (12 * d).toInt(), (20 * d).toInt(), (12 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 22 * d
                setColor(Palette.card())
                setStroke((1.5f * d).toInt().coerceAtLeast(1), Palette.subText())
            }
            isClickable = false
            isFocusable = false
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (dm.heightPixels * 0.12f).toInt() }
        try { decor.addView(tv, lp) } catch (_: Exception) { return }
        view = tv
        shownIn = WeakReference(a)
    }

    private fun detach() {
        view?.let { v -> (v.parent as? ViewGroup)?.let { p -> try { p.removeView(v) } catch (_: Exception) { } } }
        view = null
        shownIn = null
    }

    private fun clear() {
        main.removeCallbacks(endRun)
        detach()
        text = null
        from = null
        orAndroid = null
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
