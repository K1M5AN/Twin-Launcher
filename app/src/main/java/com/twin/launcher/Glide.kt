package com.twin.launcher

import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How a list moves by itself: it goes on after a flick, as fast as the finger was and slower and slower ([flick]), and
 * it slides to the row the controller's ring went to ([slide]). Its view asks [next] for the place before each drawing.
 * Nothing runs while the list is still. [again] draws the view once more, on the next frame.
 */
class Glide(
    private val view: View, private val horizontal: Boolean = false,
    private val again: () -> Unit = { view.postInvalidateOnAnimation() },
) {
    private val scroller = OverScroller(view.context, DecelerateInterpolator(1.5f))
    /** Where [next] last put the list: somewhere else now, something else moved it (a new page …), and this is over. */
    private var at = 0f
    /** The exact place a slide ends (the scroller counts whole pixels); NaN: a flick. */
    private var end = Float.NaN
    private var finger: VelocityTracker? = null

    val running get() = !scroller.isFinished
    val flicked get() = running && end.isNaN()

    /** From [from] to [to], quickly (with a held D-pad the next step comes 50 ms later: it goes on from where it is). */
    fun slide(from: Float, to: Float) {
        scroller.forceFinished(true)
        scroller.startScroll(0, from.roundToInt(), 0, (to - from).roundToInt(), SLIDE_MS)
        at = from
        end = to
        again()
    }

    /** Goes on from [from] at [velocity] (pixels a second, + = further down the list), up to [max]. False: too slow for it. */
    fun flick(from: Float, velocity: Float, max: Float): Boolean {
        if (abs(velocity) < ViewConfiguration.get(view.context).scaledMinimumFlingVelocity || max <= 0f) return false
        scroller.forceFinished(true)
        scroller.fling(0, from.roundToInt(), 0, velocity.roundToInt(), 0, 0, 0, max.toInt())
        at = from
        end = Float.NaN
        again()
        return true
    }

    fun stop() = scroller.forceFinished(true)

    /** The list's new place ([now]: where it is), or null when it isn't moving by itself. */
    fun next(now: Float): Float? {
        if (!running) return null
        if (now != at) { stop(); return null }
        scroller.computeScrollOffset()
        at = if (scroller.isFinished && !end.isNaN()) end else scroller.currY.toFloat()
        if (running) again()
        return at
    }

    /** Where the list will be: a slide's end, else [now]. */
    fun settled(now: Float) = if (running && !end.isNaN() && now == at) end else now

    /** Every touch goes here, for [lift]. */
    fun finger(e: MotionEvent) {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { finger?.recycle(); finger = VelocityTracker.obtain() }
        finger?.addMovement(e)
    }

    /** The finger is up: how fast it was, in pixels a second (+ = further down the list). */
    fun lift(): Float {
        val f = finger ?: return 0f
        finger = null
        f.computeCurrentVelocity(1000, ViewConfiguration.get(view.context).scaledMaximumFlingVelocity.toFloat())
        val v = if (horizontal) f.xVelocity else f.yVelocity
        f.recycle()
        return -v
    }

    private companion object { const val SLIDE_MS = 120 }
}
