package com.twin.launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RenderNode
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * For a thread doing background work (downloads, making pictures): it runs at low priority, so a game or app on a
 * screen always gets the CPU first. (Twin's own screens' pictures stay at normal priority: they're what you look at.)
 */
internal fun lowPriority() {
    try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) } catch (_: Throwable) { }
}

/**
 * Something slow to draw that rarely changes (a style's background with its stars, dots, hills or
 * paper stains): drawn once into a picture kept on the graphics chip, then shown from there until
 * its [key] or size changes. Showing it again costs almost nothing.
 */
class Cached(name: String) {
    private val node = RenderNode(name).apply { setUseCompositingLayer(true, null) }
    private var key: Any? = null
    private var w = 0
    private var h = 0

    fun draw(c: Canvas, w: Int, h: Int, key: Any, paint: (Canvas) -> Unit) {
        if (!c.isHardwareAccelerated || w <= 0 || h <= 0) { paint(c); return }
        if (key != this.key || w != this.w || h != this.h || !node.hasDisplayList()) {
            this.key = null
            node.setPosition(0, 0, w, h)
            val rc = node.beginRecording(w, h)
            try { paint(rc) } finally { node.endRecording() }
            this.key = key; this.w = w; this.h = h
        }
        c.drawRenderNode(node)
    }

    /** Not shown any more (another style): give the memory back. */
    fun release() {
        key = null
        node.discardDisplayList()
    }
}

/**
 * Parts of the top screen that move by themselves for a little while (rising bubbles, a blinking
 * cursor). Each one is its own small picture: while it moves only that part is drawn again, not the
 * whole screen around it (the screen keeps the rest as it was, see PreviewView).
 */
class MovingParts {
    private class Part {
        val node = RenderNode("part")
        var left = 0
        var top = 0
        var draw: ((Canvas) -> Long)? = null
    }

    private val all = ArrayList<Part>()
    private var used = 0

    /** When a part has to move again, in ms: -1 = nothing moves, 0 = next frame. */
    var wake = -1L
        private set

    /** The whole screen is drawn again: forget the parts from last time. */
    fun begin() {
        for (i in 0 until used) all[i].draw = null
        used = 0
        wake = -1L
    }

    /** Only the parts move: draw each of them again where it is now. */
    fun move() {
        wake = -1L
        for (i in 0 until used) record(all[i])
    }

    /**
     * A part of the screen (inside [left], [top], [right], [bottom]) that moves by itself, drawn by [draw]
     * (in screen positions), which returns when it has to move again (ms; 0 = next frame, -1 = it stays still now).
     */
    fun live(c: Canvas, left: Float, top: Float, right: Float, bottom: Float, draw: (Canvas) -> Long) {
        if (!c.isHardwareAccelerated) { later(draw(c)); return }
        val o = if (used < all.size) all[used] else Part().also { all.add(it) }
        used++
        o.draw = draw
        o.left = floor(left).toInt()
        o.top = floor(top).toInt()
        o.node.setPosition(o.left, o.top, ceil(right).toInt(), ceil(bottom).toInt())
        record(o)
        c.drawRenderNode(o.node)
    }

    private fun record(o: Part) {
        val d = o.draw ?: return
        val rc = o.node.beginRecording()
        try {
            rc.translate(-o.left.toFloat(), -o.top.toFloat())
            later(d(rc))
        } finally {
            o.node.endRecording()
        }
    }

    private fun later(next: Long) {
        if (next < 0) return
        wake = if (wake < 0) next else min(wake, next)
    }
}

/**
 * A game's name, always in full and standing still: as it is if it fits; a little smaller if it's too
 * long; on two smaller lines in the same space if it's very long. It never takes more room than
 * one line of the normal size, so nothing around it moves (Launch button, file name …).
 */
object Fit {
    /** Smallest size for one line, as a part of the normal size; below it two lines are used. */
    private const val ONE_LINE_MIN = 0.62f
    /** Two lines together fit in the height of one normal line (with its gap): each at most this size. */
    private const val TWO_LINES_MAX = 0.56f
    private const val TWO_LINES_MIN = 0.3f

    private val tmp = Paint()

    /**
     * Draw [text] starting at [x] (or centered on [x] if [center]), vertically centered on [y], at most
     * [maxW] wide. [draw] paints one line at (x, y) with the given paint (for outlined lettering);
     * by default it's plain text.
     */
    fun draw(c: Canvas, text: String, paint: Paint, x: Float, y: Float, maxW: Float, center: Boolean = false,
             draw: ((Canvas, String, Float, Float, Paint) -> Unit)? = null) {
        val size = paint.textSize
        val tw = paint.measureText(text)
        if (tw <= maxW || maxW <= 0f || size <= 0f) { line(c, text, paint, x, y, maxW, center, draw); return }
        tmp.set(paint)
        val k = maxW / tw
        if (k >= ONE_LINE_MIN) {
            tmp.textSize = size * k * 0.99f
            line(c, text, tmp, x, y, maxW, center, draw)
            return
        }
        // Very long: two lines, as even as possible, as big as fits
        var t = size * TWO_LINES_MAX
        while (t >= size * TWO_LINES_MIN) {
            tmp.textSize = t
            val two = split(text, tmp, maxW)
            if (two != null) {
                val gap = t * 0.56f
                line(c, two.first, tmp, x, y - gap, maxW, center, draw)
                line(c, two.second, tmp, x, y + gap, maxW, center, draw)
                return
            }
            t *= 0.94f
        }
        // Extremely long (hardly ever): one small line, the end cut off
        tmp.textSize = size * max(k, TWO_LINES_MIN)
        line(c, Ui.ellipsize(text, tmp, maxW), tmp, x, y, maxW, center, draw)
    }

    private fun line(c: Canvas, s: String, p: Paint, x: Float, y: Float, maxW: Float, center: Boolean,
                     draw: ((Canvas, String, Float, Float, Paint) -> Unit)?) {
        val lx = if (center) x - min(maxW, p.measureText(s)) / 2 else x
        if (draw != null) draw(c, s, lx, y, p) else Ui.textLeft(c, s, lx, y, p)
    }

    /** Two lines that both fit in [maxW]: broken at the space that makes them most even, else inside a word. */
    private fun split(text: String, p: Paint, maxW: Float): Pair<String, String>? {
        var best: Pair<String, String>? = null
        var bestW = Float.MAX_VALUE
        for (i in text.indices) {
            if (text[i] != ' ') continue
            val a = text.substring(0, i).trimEnd()
            val b = text.substring(i + 1).trimStart()
            if (a.isEmpty() || b.isEmpty()) continue
            val m = max(p.measureText(a), p.measureText(b))
            if (m <= maxW && m < bestW) { best = a to b; bestW = m }
        }
        if (best != null) return best
        val n = p.breakText(text, true, maxW, null)
        if (n in 1 until text.length) {
            val b = text.substring(n).trimStart()
            if (b.isNotEmpty() && p.measureText(b) <= maxW) return text.substring(0, n).trimEnd() to b
        }
        return null
    }
}
