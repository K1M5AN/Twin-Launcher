package com.twin.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.min

/**
 * Bottom screen while you move a game's picture (Y → Move the top picture): a touch pad.
 * Drag on it to move the picture on the top screen, pinch to zoom, and buttons for the rest.
 * The controller works at the same time (see the hints on the top screen).
 *
 * The bottom screen's wallpaper is moved right where it is: the games hide, it fills this view,
 * and you drag the picture itself.
 */
class FramePadView(ctx: Context) : View(ctx), LauncherState.Listener {
    private val p = Ui.paint()
    private val ring = Ui.paint(android.graphics.Paint.Style.STROKE)
    private val title = Ui.textPaint(bold = true)
    private val body = Ui.textPaint(bold = false)
    private val btnText = Ui.textPaint(bold = true)
    private val pad = RectF()
    private val card = RectF()
    private val full = RectF()

    private class Btn(val label: String, val strong: Boolean, val action: () -> Unit) { val r = RectF() }
    private val btns = listOf(
        Btn("−", false) { Framing.zoomBy(1f / 1.15f) },
        Btn("+", false) { Framing.zoomBy(1.15f) },
        Btn("Whole / fill", false) { Framing.toggleWhole() },
        Btn("Reset", false) { Framing.resetLive() },
        Btn("Cancel", false) { Framing.cancel() },
        Btn("Save", true) { Framing.save() },
    )
    private var pressed: Btn? = null
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    private val scale = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            Framing.zoomBy(d.scaleFactor)
            return true
        }
    })

    init { visibility = GONE }

    /** Moving the wallpaper (it's behind the games on this screen): right here. */
    private val direct: Boolean
        get() = Framing.editingWall == Wallpapers.Screen.BOTTOM

    private val moved: () -> Unit = { if (visibility == VISIBLE) invalidate() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); LauncherState.addListener(this); Framing.listeners += moved; sync() }
    override fun onDetachedFromWindow() { Framing.listeners -= moved; LauncherState.removeListener(this); super.onDetachedFromWindow() }
    override fun onStyleChanged() = sync()

    private fun sync() {
        val v = if (Framing.active) VISIBLE else GONE
        if (visibility != v) visibility = v
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val u = min(w, h)
        val m = u * 0.05f
        val bh = u * 0.1f
        if (direct) { drawDirect(c, w, h, u, m, bh); return }
        c.drawColor(0xE6101216.toInt())

        title.color = 0xFFFFFFFF.toInt()
        title.textSize = u * 0.05f
        Ui.textCentered(c, "Move the picture", w / 2, m + u * 0.035f, title)
        body.color = 0xB3FFFFFF.toInt()
        body.textSize = u * 0.032f
        val g = Framing.editing
        Ui.textCentered(c, Ui.ellipsize(g?.title ?: "", body, w - m * 2), w / 2, m + u * 0.1f, body)

        // The pad: drag to move, pinch to zoom
        pad.set(m, m + u * 0.16f, w - m, h - m - bh - m * 0.6f)
        p.color = 0x14FFFFFF
        c.drawRoundRect(pad, u * 0.04f, u * 0.04f, p)
        ring.color = 0x33FFFFFF
        ring.strokeWidth = u * 0.004f
        c.drawRoundRect(pad, u * 0.04f, u * 0.04f, ring)
        body.textSize = u * 0.04f
        body.color = 0x99FFFFFF.toInt()
        Ui.textCentered(c, "Drag here to move it  ·  pinch to zoom", pad.centerX(), pad.centerY() - u * 0.03f, body)
        body.textSize = u * 0.03f
        body.color = 0x66FFFFFF
        Ui.textCentered(c, "D-pad: move  ·  L / R: zoom  ·  X: whole / fill  ·  A: save  ·  B: cancel", pad.centerX(), pad.centerY() + u * 0.04f, body)
        // Four little arrows at the edges of the pad
        Ui.textCentered(c, "▲", pad.centerX(), pad.top + u * 0.04f, body)
        Ui.textCentered(c, "▼", pad.centerX(), pad.bottom - u * 0.04f, body)
        Ui.textCentered(c, "◀", pad.left + u * 0.04f, pad.centerY(), body)
        Ui.textCentered(c, "▶", pad.right - u * 0.04f, pad.centerY(), body)
        drawButtons(c, w, h, u, m, bh)
    }

    /** The wallpaper itself, the way it will look behind the games; what to do on dark strips over it. */
    private fun drawDirect(c: Canvas, w: Float, h: Float, u: Float, m: Float, bh: Float) {
        val s = Framing.editingWall ?: return
        full.set(0f, 0f, w, h)
        if (!Wallpapers.drawBehind(c, full, s)) {
            c.drawColor(0xFF101216.toInt())
            body.color = 0x99FFFFFF.toInt()
            body.textSize = u * 0.04f
            Ui.textCentered(c, "Loading…", w / 2, h / 2, body)
        }
        card.set(m * 0.5f, m * 0.5f, w - m * 0.5f, m * 0.5f + u * 0.17f)
        p.color = 0xB3101216.toInt()
        c.drawRoundRect(card, u * 0.03f, u * 0.03f, p)
        title.color = 0xFFFFFFFF.toInt()
        title.textSize = u * 0.045f
        Ui.textCentered(c, "Move the wallpaper", w / 2, card.top + u * 0.05f, title)
        body.color = 0xCCFFFFFF.toInt()
        body.textSize = u * 0.03f
        Ui.textCentered(c, Ui.ellipsize("Drag anywhere to move it  ·  pinch to zoom", body, card.width() - m), w / 2, card.top + u * 0.1f, body)
        body.color = 0x99FFFFFF.toInt()
        Ui.textCentered(c, Ui.ellipsize("D-pad: move  ·  L / R: zoom  ·  X: whole / fill  ·  A: save  ·  B: cancel", body, card.width() - m),
            w / 2, card.top + u * 0.14f, body)
        val gap = u * 0.02f
        card.set(m * 0.5f, h - m - bh - gap, w - m * 0.5f, h - m + gap)
        p.color = 0xB3101216.toInt()
        c.drawRoundRect(card, bh / 2 + gap, bh / 2 + gap, p)
        drawButtons(c, w, h, u, m, bh)
    }

    private fun drawButtons(c: Canvas, w: Float, h: Float, u: Float, m: Float, bh: Float) {
        val gap = u * 0.02f
        val top = h - m - bh
        val widths = btns.map { if (it.label.length <= 1) bh * 1.2f else 0f }
        val fixed = widths.sum()
        btnText.textSize = u * 0.036f
        // (The words: each as wide as its text, plus the same share of the room that's left)
        val words = btns.map { if (it.label.length <= 1) 0f else btnText.measureText(it.label) }
        val share = (w - m * 2 - fixed - words.sum() - gap * (btns.size - 1)) / words.count { it > 0f }
        var x = m
        for ((i, b) in btns.withIndex()) {
            val bw = if (widths[i] > 0f) widths[i] else words[i] + share
            b.r.set(x, top, x + bw, top + bh)
            p.color = when {
                b.strong -> LauncherState.accent
                else -> 0x26FFFFFF
            }
            if (b === pressed) p.alpha = 160
            c.drawRoundRect(b.r, bh / 2, bh / 2, p)
            btnText.color = 0xFFFFFFFF.toInt()
            btnText.textSize = if (b.label.length <= 1) u * 0.055f else u * 0.036f
            Ui.textCentered(c, b.label, b.r.centerX(), b.r.centerY(), btnText)
            x += bw + gap
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scale.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = btns.firstOrNull { it.r.contains(e.x, e.y) }
                dragging = pressed == null && (direct || pad.contains(e.x, e.y))
                lastX = e.x; lastY = e.y
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> { dragging = false; pressed = null }
            MotionEvent.ACTION_MOVE -> if (dragging && e.pointerCount == 1 && !scale.isInProgress) {
                // Finger right → the picture moves right (as if you pushed it)
                val wall = Framing.editingWall
                if (direct && wall != null) {
                    // Right on the picture: it follows the finger
                    full.set(0f, 0f, width.toFloat(), height.toFloat())
                    Wallpapers.picture(wall)?.let { Framing.dragOn(e.x - lastX, e.y - lastY, it, full) }
                } else Framing.drag((e.x - lastX) / pad.width(), (e.y - lastY) / pad.height())
                lastX = e.x; lastY = e.y
            }
            MotionEvent.ACTION_UP -> {
                val b = pressed
                pressed = null
                dragging = false
                if (b != null && b.r.contains(e.x, e.y)) { Sounds.ok(); b.action() }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; dragging = false; invalidate() }
        }
        return true     // nothing behind it gets touches while it's up
    }
}
