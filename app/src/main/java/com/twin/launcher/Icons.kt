package com.twin.launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/**
 * Small line icons for the options menu (Y), Settings and the Now playing screen: drawn in code
 * (no image files) on a 24 × 24 grid, in one color, at any size.
 *
 * Each icon is a few parts: lines through points, circles, round boxes, arcs and filled slices.
 */
object Icons {
    private sealed class Part
    /** A line through the points (x, y, x, y …); [closed] joins the end to the start; [fill] fills it. */
    private class Line(val pts: FloatArray, val closed: Boolean = false, val fill: Boolean = false, val w: Float = 2f) : Part()
    private class Circle(val x: Float, val y: Float, val r: Float, val fill: Boolean = false) : Part()
    private class Box(val l: Float, val t: Float, val r: Float, val b: Float, val rad: Float, val fill: Boolean = false) : Part()
    /** Part of a circle: [start] / [sweep] in degrees (0 = right, clockwise). [pie] = a filled slice. */
    private class Arc(val x: Float, val y: Float, val r: Float, val start: Float, val sweep: Float, val pie: Boolean = false) : Part()
    /** A curve from (x0, y0) to (x1, y1), pulled toward (cx, cy). */
    private class Curve(val x0: Float, val y0: Float, val cx: Float, val cy: Float, val x1: Float, val y1: Float) : Part()

    private fun ln(vararg p: Float) = Line(p)
    private fun shape(vararg p: Float) = Line(p, closed = true)
    private fun solid(vararg p: Float) = Line(p, closed = true, fill = true)

    private fun starPoints(): FloatArray {
        val out = FloatArray(20)
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) 8.8f else 3.9f
            val a = Math.toRadians((-90 + i * 36).toDouble())
            out[i * 2] = 12f + (r * cos(a)).toFloat()
            out[i * 2 + 1] = 12.6f + (r * sin(a)).toFloat()
        }
        return out
    }

    private val icons: Map<String, List<Part>> = mapOf(
        "play" to listOf(solid(8f, 5.5f, 8f, 18.5f, 18.5f, 12f)),
        "star" to listOf(Line(starPoints(), closed = true)),
        "starF" to listOf(Line(starPoints(), closed = true, fill = true)),
        "move" to listOf(ln(12f, 3f, 12f, 21f), ln(3f, 12f, 21f, 12f), ln(9f, 6f, 12f, 3f, 15f, 6f), ln(9f, 18f, 12f, 21f, 15f, 18f),
            ln(6f, 9f, 3f, 12f, 6f, 15f), ln(18f, 9f, 21f, 12f, 18f, 15f)),
        "grid" to listOf(Box(3.5f, 3.5f, 10.5f, 10.5f, 1.5f), Box(13.5f, 3.5f, 20.5f, 10.5f, 1.5f), Box(3.5f, 13.5f, 10.5f, 20.5f, 1.5f),
            ln(17f, 14f, 17f, 20f), ln(14f, 17f, 20f, 17f)),
        "image" to listOf(Box(3.5f, 4.5f, 20.5f, 19.5f, 2.5f), Circle(15.5f, 9.5f, 1.8f), ln(4f, 17f, 9f, 11.5f, 13f, 15.5f, 15.5f, 13f, 20f, 17.5f)),
        "frame" to listOf(ln(4f, 8f, 4f, 4f, 8f, 4f), ln(16f, 4f, 20f, 4f, 20f, 8f), ln(20f, 16f, 20f, 20f, 16f, 20f), ln(8f, 20f, 4f, 20f, 4f, 16f),
            Box(8f, 8f, 16f, 16f, 1.5f)),
        "swap" to listOf(ln(4f, 8f, 19f, 8f), ln(15f, 4f, 19f, 8f, 15f, 12f), ln(20f, 16f, 5f, 16f), ln(9f, 12f, 5f, 16f, 9f, 20f)),
        "pad" to listOf(Box(2.5f, 7f, 21.5f, 18f, 5.5f), ln(7f, 10.5f, 7f, 14.5f), ln(5f, 12.5f, 9f, 12.5f),
            Circle(15.5f, 11.5f, 1f, fill = true), Circle(18f, 14f, 1f, fill = true)),
        "folder" to listOf(shape(3.5f, 6f, 9.5f, 6f, 11.5f, 8f, 20.5f, 8f, 20.5f, 19f, 3.5f, 19f)),
        "hide" to listOf(Curve(3f, 12f, 12f, 3.5f, 21f, 12f), Curve(3f, 12f, 12f, 20.5f, 21f, 12f), Circle(12f, 12f, 2.8f), ln(4.5f, 19.5f, 19.5f, 4.5f)),
        "info" to listOf(Circle(12f, 12f, 8.5f), ln(12f, 11f, 12f, 16.5f), Circle(12f, 7.9f, 0.9f, fill = true)),
        "pin" to listOf(shape(9f, 3.5f, 15f, 3.5f, 14f, 9.5f, 17.5f, 13f, 6.5f, 13f, 10f, 9.5f), ln(12f, 13f, 12f, 20.5f)),
        "top" to listOf(Box(4f, 3.5f, 20f, 11f, 1.5f, fill = true), Box(6f, 13.5f, 18f, 20.5f, 1.5f)),
        "bottom" to listOf(Box(4f, 3.5f, 20f, 11f, 1.5f), Box(6f, 13.5f, 18f, 20.5f, 1.5f, fill = true)),
        "theme" to listOf(Circle(12f, 12f, 8.5f), Arc(12f, 12f, 8.5f, 90f, 180f, pie = true)),
        "drop" to listOf(ln(6f, 14f, 12f, 3.5f, 18f, 14f), Arc(12f, 14f, 6f, 0f, 180f)),
        "corner" to listOf(ln(5f, 20f, 5f, 12f), Arc(12f, 12f, 7f, 180f, 90f), ln(12f, 5f, 20f, 5f)),
        "size" to listOf(Box(3.5f, 3.5f, 10.5f, 10.5f, 1f), Box(13.5f, 3.5f, 20.5f, 10.5f, 1f), Box(3.5f, 13.5f, 10.5f, 20.5f, 1f),
            Box(13.5f, 13.5f, 20.5f, 20.5f, 1f)),
        "scroll" to listOf(Box(3f, 5f, 21f, 19f, 2f), ln(9f, 5f, 9f, 19f), ln(15f, 5f, 15f, 19f)),
        "square" to listOf(Box(5f, 5f, 19f, 19f, 2.5f)),
        "text" to listOf(ln(5f, 6f, 19f, 6f), ln(12f, 6f, 12f, 19f), ln(9f, 19f, 15f, 19f)),
        "wall" to listOf(Box(3.5f, 4.5f, 20.5f, 19.5f, 2.5f), ln(3.5f, 15.5f, 8.5f, 11.5f, 12.5f, 14.5f, 15.5f, 12.5f, 20.5f, 16.5f)),
        "sound" to listOf(shape(4f, 9.5f, 7.5f, 9.5f, 12f, 5.5f, 12f, 18.5f, 7.5f, 14.5f, 4f, 14.5f),
            Arc(13f, 12f, 3.6f, -55f, 110f), Arc(13f, 12f, 7f, -55f, 110f)),
        "chev" to listOf(ln(9f, 5f, 16f, 12f, 9f, 19f)),
        "back" to listOf(ln(15f, 5f, 8f, 12f, 15f, 19f)),
        "up" to listOf(ln(12f, 19f, 12f, 5f), ln(6f, 11f, 12f, 5f, 18f, 11f)),
        "down" to listOf(ln(12f, 5f, 12f, 19f), ln(6f, 13f, 12f, 19f, 18f, 13f)),
        "check" to listOf(ln(5f, 12.5f, 9.5f, 17f, 19f, 7.5f)),
        "home" to listOf(shape(4f, 11f, 12f, 4f, 20f, 11f, 20f, 20f, 15f, 20f, 15f, 14f, 9f, 14f, 9f, 20f, 4f, 20f)),
        "key" to listOf(Circle(8f, 12f, 4f), ln(12f, 12f, 20.5f, 12f), ln(17f, 12f, 17f, 15f), ln(20f, 12f, 20f, 14.5f)),
        "refresh" to listOf(Arc(12f, 12f, 7f, 0f, 300f), ln(19f, 4.5f, 19f, 9f, 14.5f, 9f)),
        "sort" to listOf(ln(7f, 4f, 7f, 20f), ln(4f, 7f, 7f, 4f, 10f, 7f), ln(17f, 20f, 17f, 4f), ln(14f, 17f, 17f, 20f, 20f, 17f)),
        "trash" to listOf(ln(4.5f, 7f, 19.5f, 7f), ln(9.5f, 7f, 9.5f, 4.5f, 14.5f, 4.5f, 14.5f, 7f), ln(6.5f, 7f, 7.5f, 20f, 16.5f, 20f, 17.5f, 7f)),
        "android" to listOf(Box(5f, 10f, 19f, 19.5f, 2f), Arc(12f, 10f, 4.5f, 180f, 180f), ln(8.3f, 4.8f, 9.6f, 6.8f), ln(15.7f, 4.8f, 14.4f, 6.8f)),
        "plus" to listOf(ln(12f, 5f, 12f, 19f), ln(5f, 12f, 19f, 12f)),
        "apps" to listOf(Circle(6f, 12f, 2.3f, fill = true), Circle(12f, 12f, 2.3f, fill = true), Circle(18f, 12f, 2.3f, fill = true)),
        "compress" to listOf(ln(9f, 4f, 9f, 9f, 4f, 9f), ln(15f, 4f, 15f, 9f, 20f, 9f), ln(9f, 20f, 9f, 15f, 4f, 15f), ln(15f, 20f, 15f, 15f, 20f, 15f)),
        "clock" to listOf(Circle(12f, 12f, 8.5f), ln(12f, 7.5f, 12f, 12f, 15f, 14f)),
        "heart" to listOf(Curve(12f, 19.5f, 3.5f, 13f, 4.5f, 8.5f), Curve(4.5f, 8.5f, 7f, 4f, 12f, 8.2f),
            Curve(12f, 8.2f, 17f, 4f, 19.5f, 8.5f), Curve(19.5f, 8.5f, 20.5f, 13f, 12f, 19.5f)),
        "bt" to listOf(Circle(12f, 12f, 8f), Arc(12f, 12f, 8f, -90f, 180f, pie = true)),
        "battery" to listOf(Box(3f, 7.5f, 19f, 16.5f, 2.5f), Box(19.8f, 10.2f, 21.5f, 13.8f, 0.8f, fill = true), Box(5.5f, 10f, 13f, 14f, 1f, fill = true)),
        "x" to listOf(ln(6f, 6f, 18f, 18f), ln(18f, 6f, 6f, 18f)),
        // RetroAchievements: a trophy (filled = every achievement of the game unlocked)
        "trophy" to listOf(shape(6.5f, 4f, 17.5f, 4f, 17.2f, 8.5f, 15.8f, 11.8f, 12f, 14.5f, 8.2f, 11.8f, 6.8f, 8.5f),
            Arc(6.5f, 7.5f, 3f, 90f, 180f), Arc(17.5f, 7.5f, 3f, -90f, 180f), ln(12f, 14.5f, 12f, 18f),
            Box(8f, 18f, 16f, 20.5f, 1f, fill = true)),
        "trophyF" to listOf(solid(6.5f, 4f, 17.5f, 4f, 17.2f, 8.5f, 15.8f, 11.8f, 12f, 14.5f, 8.2f, 11.8f, 6.8f, 8.5f),
            Arc(6.5f, 7.5f, 3f, 90f, 180f), Arc(17.5f, 7.5f, 3f, -90f, 180f), ln(12f, 14.5f, 12f, 18f),
            Box(8f, 18f, 16f, 20.5f, 1f, fill = true)),
        // Twin keyboard: the keyboard itself (dock, Settings), and its Shift, caps, Backspace, Enter and hide keys
        "keyboard" to listOf(Box(2.5f, 5.5f, 21.5f, 18.5f, 2.5f),
            Circle(6.5f, 9.5f, 0.9f, fill = true), Circle(10.2f, 9.5f, 0.9f, fill = true), Circle(13.8f, 9.5f, 0.9f, fill = true),
            Circle(17.5f, 9.5f, 0.9f, fill = true), Circle(6.5f, 12.5f, 0.9f, fill = true), Circle(10.2f, 12.5f, 0.9f, fill = true),
            Circle(13.8f, 12.5f, 0.9f, fill = true), Circle(17.5f, 12.5f, 0.9f, fill = true), ln(8f, 15.5f, 16f, 15.5f)),
        "shift" to listOf(shape(12f, 3.5f, 20f, 12f, 15.5f, 12f, 15.5f, 19.5f, 8.5f, 19.5f, 8.5f, 12f, 4f, 12f)),
        "shiftF" to listOf(solid(12f, 3.5f, 20f, 12f, 15.5f, 12f, 15.5f, 19.5f, 8.5f, 19.5f, 8.5f, 12f, 4f, 12f)),
        "bksp" to listOf(shape(9f, 5f, 20f, 5f, 21f, 6f, 21f, 18f, 20f, 19f, 9f, 19f, 3f, 12f), ln(12.5f, 9.5f, 17.5f, 14.5f), ln(17.5f, 9.5f, 12.5f, 14.5f)),
        "enter" to listOf(ln(19f, 5f, 19f, 14f, 5f, 14f), ln(9f, 10f, 5f, 14f, 9f, 18f)),
        "kbhide" to listOf(ln(6f, 9f, 12f, 15f, 18f, 9f)),
        "gear" to listOf(Circle(12f, 12f, 6f), Circle(12f, 12f, 2.3f),
            Line(floatArrayOf(12f, 2.6f, 12f, 5.6f), w = 3.4f), Line(floatArrayOf(12f, 18.4f, 12f, 21.4f), w = 3.4f),
            Line(floatArrayOf(2.6f, 12f, 5.6f, 12f), w = 3.4f), Line(floatArrayOf(18.4f, 12f, 21.4f, 12f), w = 3.4f),
            Line(floatArrayOf(5.4f, 5.4f, 7.5f, 7.5f), w = 3.4f), Line(floatArrayOf(16.5f, 16.5f, 18.6f, 18.6f), w = 3.4f),
            Line(floatArrayOf(5.4f, 18.6f, 7.5f, 16.5f), w = 3.4f), Line(floatArrayOf(16.5f, 7.5f, 18.6f, 5.4f), w = 3.4f)),
    )

    fun has(name: String) = icons.containsKey(name)

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val oval = RectF()

    /** Draws icon [name] centered on ([cx], [cy]), [size] px tall, in [color]. Unknown names draw nothing. */
    fun draw(c: Canvas, name: String, cx: Float, cy: Float, size: Float, color: Int) {
        val parts = icons[name] ?: return
        val k = size / 24f
        c.save()
        c.translate(cx - 12f * k, cy - 12f * k)
        c.scale(k, k)
        line.color = color
        fill.color = color
        for (p in parts) when (p) {
            is Line -> {
                path.reset()
                path.moveTo(p.pts[0], p.pts[1])
                var i = 2
                while (i + 1 < p.pts.size) { path.lineTo(p.pts[i], p.pts[i + 1]); i += 2 }
                if (p.closed) path.close()
                line.strokeWidth = p.w
                c.drawPath(path, if (p.fill) fill else line)
                if (p.fill) { line.strokeWidth = 1f; c.drawPath(path, line) }   // (rounder corners)
            }
            is Circle -> { line.strokeWidth = 2f; c.drawCircle(p.x, p.y, p.r, if (p.fill) fill else line) }
            is Box -> { line.strokeWidth = 2f; oval.set(p.l, p.t, p.r, p.b); c.drawRoundRect(oval, p.rad, p.rad, if (p.fill) fill else line) }
            is Arc -> {
                line.strokeWidth = 2f
                oval.set(p.x - p.r, p.y - p.r, p.x + p.r, p.y + p.r)
                c.drawArc(oval, p.start, p.sweep, p.pie, if (p.pie) fill else line)
            }
            is Curve -> {
                line.strokeWidth = 2f
                path.reset(); path.moveTo(p.x0, p.y0); path.quadTo(p.cx, p.cy, p.x1, p.y1)
                c.drawPath(path, line)
            }
        }
        c.restore()
    }
}
