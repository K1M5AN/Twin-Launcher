package com.twin.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/** Twin keyboard's colors: solid ones from the theme (light, dark, OLED), nothing see-through. */
object KbColors {
    private val t get() = LauncherState.uiTone
    fun panel() = t.pick(0xFFD5DAE1.toInt(), 0xFF2C2C31.toInt(), 0xFF141416.toInt())
    /** Letters and space. */
    fun key() = t.pick(0xFFFFFFFF.toInt(), 0xFF45454C.toInt(), 0xFF2C2C31.toInt())
    /** Shift, Backspace, Esc, F1 … and the top line's buttons. */
    fun key2() = t.pick(0xFFB9C0CA.toInt(), 0xFF1C1C1F.toInt(), 0xFF000000.toInt())
    fun edge() = t.pick(0xFFB9C0CA.toInt(), 0xFF3A3A3F.toInt(), 0xFF3A3A3F.toInt())
}

/**
 * Twin keyboard on screen: a top line (where the keys go, the "Sent" note, ABC / ?123 / PC, hide) and 4 rows of keys.
 * Drawn in code like the rest of Twin. It sits on the bottom screen ([KeyboardPanel]'s own window), or in the
 * keyboard's window when there's no bottom screen to use; both show the same keyboard ([KeyboardPanel.state]).
 * A key works the moment it's touched (two thumbs at once work); holding Backspace keeps deleting.
 * Laid out for the Thor's bottom half (1240 × 540) and stretched to the real size.
 */
class KeyboardView(ctx: Context) : View(ctx) {
    private val p = Ui.paint()
    private val ringPaint = Ui.paint(Paint.Style.STROKE)
    private val bold = Ui.textPaint(bold = true)
    private val plain = Ui.textPaint()
    private val r = RectF()

    // Where things were drawn (touches use these)
    private val keyRects = ArrayList<RectF>()
    private val keyAt = ArrayList<IntArray>()          // (row, index) for each of keyRects
    private var rectsLayer = -1
    private val tabRects = Array(3) { RectF() }
    private val hideRect = RectF()

    // Holding Backspace
    private val main = Handler(Looper.getMainLooper())
    private var holdPointer = -1
    private var holdRow = -1
    private var holdIndex = -1
    private var holdLayer = -1
    private val holdRun = object : Runnable {
        override fun run() {
            if (holdPointer < 0) return
            val st = KeyboardPanel.state
            // Still the same Backspace key (the set didn't change meanwhile)
            if (st.layer != holdLayer || st.rows.getOrNull(holdRow)?.getOrNull(holdIndex)?.kind != KbLayout.Kind.DEL) { stopHold(); return }
            KeyboardPanel.tapKey(holdRow, holdIndex, moveRing = false)
            main.postDelayed(this, 60)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); KeyboardPanel.views.add(this) }
    override fun onDetachedFromWindow() {
        KeyboardPanel.views.remove(this)
        stopHold()
        super.onDetachedFromWindow()
    }

    private fun stopHold() { holdPointer = -1; main.removeCallbacks(holdRun) }

    // ---- touch -------------------------------------------------------------------

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                down(e.getX(i), e.getY(i), e.getPointerId(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == holdPointer) stopHold()
            MotionEvent.ACTION_CANCEL -> stopHold()
        }
        return true
    }

    private fun down(x: Float, y: Float, pointer: Int) {
        if (hideRect.contains(x, y)) { KeyboardPanel.hide(); return }
        tabRects.forEachIndexed { l, t -> if (t.contains(x, y)) { KeyboardPanel.tapLayer(l); return } }
        if (rectsLayer != KeyboardPanel.state.layer) return       // (drawn for another set: wait for the redraw)
        keyRects.forEachIndexed { n, kr ->
            if (!kr.contains(x, y)) return@forEachIndexed
            val (row, index) = keyAt[n].let { it[0] to it[1] }
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val del = KeyboardPanel.state.rows.getOrNull(row)?.getOrNull(index)?.kind == KbLayout.Kind.DEL
            KeyboardPanel.tapKey(row, index, moveRing = true)
            if (del) {
                stopHold()
                holdPointer = pointer; holdRow = row; holdIndex = index; holdLayer = KeyboardPanel.state.layer
                main.postDelayed(holdRun, 420)
            }
            return
        }
    }

    // ---- drawing -----------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val sx = w / 1240f
        val sy = h / 540f
        val u = min(sx, sy)
        val st = KeyboardPanel.state
        val accent = LauncherState.accent
        val ink = Palette.text()

        c.drawColor(KbColors.panel())
        p.color = KbColors.edge()
        c.drawRect(0f, 0f, w, 2f * u, p)

        val padX = 16f * sx
        val top = 14f * sy
        val barH = 64f * sy
        val cy = top + barH / 2

        // ---- top line, from the right: hide (SELECT), R1, ABC ?123 PC, L1, then where the keys go
        bold.textSize = 17f * u
        val selW = bold.measureText("SELECT") + 18f * u
        val hideW = 10f * u + 36f * u + 6f * u + selW + 12f * u
        val hideH = min(60f * u, barH)
        hideRect.set(w - padX - hideW, cy - hideH / 2, w - padX, cy + hideH / 2)
        p.color = KbColors.key2()
        c.drawRoundRect(hideRect, hideH / 2, hideH / 2, p)
        Icons.draw(c, "kbhide", hideRect.left + 10f * u + 18f * u, cy, 36f * u, ink)
        badge(c, "SELECT", hideRect.right - 12f * u - selW, cy, 17f * u, 30f * u)

        val r1W = bold.measureText("R1") + 18f * u
        val r1Left = hideRect.left - 16f * u - r1W
        badge(c, "R1", r1Left, cy, 17f * u, 30f * u)
        val tabW = 96f * u
        val tabH = min(52f * u, barH - 12f * u)
        val segW = 4f * u + 3 * tabW + 2 * 4f * u + 4f * u
        val segRight = r1Left - 8f * u
        val segLeft = segRight - segW
        p.color = KbColors.key2()
        r.set(segLeft, cy - tabH / 2 - 4f * u, segRight, cy + tabH / 2 + 4f * u)
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
        bold.textSize = 24f * u
        for (l in 0 until 3) {
            val tl = segLeft + 4f * u + l * (tabW + 4f * u)
            tabRects[l].set(tl, cy - tabH / 2, tl + tabW, cy + tabH / 2)
            val on = st.layer == l
            if (on) { p.color = accent; c.drawRoundRect(tabRects[l], tabH / 2, tabH / 2, p) }
            bold.color = if (on) Palette.onAccent() else ink
            Ui.textCentered(c, KbLayout.NAMES[l], tabRects[l].centerX(), cy, bold)
        }
        bold.textSize = 17f * u
        val l1W = bold.measureText("L1") + 18f * u
        val l1Left = segLeft - 8f * u - l1W
        badge(c, "L1", l1Left, cy, 17f * u, 30f * u)

        // Where the keys go: the app's name, what you typed (games), or what to do
        val pillLeft = padX
        val pillRight = l1Left - 16f * u
        if (pillRight - pillLeft > 40f * u) {
            r.set(pillLeft, top, pillRight, top + barH)
            p.color = KbColors.key()
            c.drawRoundRect(r, barH / 2, barH / 2, p)
            drawLine(c, pillLeft + 20f * u, pillRight - 20f * u, cy, u, accent, ink)
        }

        // ---- the keys
        val gap = 8f * u
        val gridTop = top + barH + 10f * sy
        val gridBottom = h - 16f * sy
        val rows = st.rows
        val rowH = (gridBottom - gridTop - gap * (rows.size - 1)) / rows.size
        val unitW = (w - 2 * padX - gap * 9) / 10f
        val rad = min(20f * u, rowH / 3)
        keyRects.clear(); keyAt.clear(); rectsLayer = st.layer
        rows.forEachIndexed { ri, row ->
            val y0 = gridTop + ri * (rowH + gap)
            row.forEachIndexed { i, k ->
                val left = padX + k.c0 * (unitW + gap)
                val kr = RectF(left, y0, left + k.u * unitW + (k.u - 1) * gap, y0 + rowH)
                keyRects.add(kr); keyAt.add(intArrayOf(ri, i))
                drawKey(c, k, kr, rad, u, accent, ink, KeyboardPanel.isFlash(st.layer, ri, i))
                if (ri == st.row && i == st.index) {
                    ringPaint.color = accent
                    ringPaint.strokeWidth = 4f * u
                    r.set(kr.left - 5f * u, kr.top - 5f * u, kr.right + 5f * u, kr.bottom + 5f * u)
                    c.drawRoundRect(r, rad + 5f * u, rad + 5f * u, ringPaint)
                }
            }
        }
    }

    /** The top line's text, between [x0] and [x1]. */
    private fun drawLine(c: Canvas, x0: Float, x1: Float, cy: Float, u: Float, accent: Int, ink: Int) {
        val info = KeyboardPanel.barInfo(context)
        var x = x0
        var right = x1
        // On the right: Ctrl / Alt waiting for a key, or the last key that typed nothing you can see
        bold.textSize = 22f * u
        val chipText = when {
            info.mods.isNotEmpty() -> info.mods.trimEnd()
            info.sent.isNotEmpty() -> "Sent: " + info.sent
            else -> null
        }
        if (chipText != null) {
            val t = Ui.ellipsize(chipText, bold, 240f * u)
            val cw = bold.measureText(t) + 32f * u
            if (right - cw > x + 60f * u) {
                r.set(right - cw, cy - 20f * u, right, cy + 20f * u)
                p.color = if (info.mods.isNotEmpty()) accent else KbColors.key2()
                c.drawRoundRect(r, 20f * u, 20f * u, p)
                bold.color = if (info.mods.isNotEmpty()) Palette.onAccent() else ink
                Ui.textCentered(c, t, r.centerX(), cy, bold)
                right -= cw + 10f * u
            }
        }
        // On the left: the app the keys go to
        info.app?.let { name ->
            bold.textSize = 22f * u
            val t = Ui.ellipsize(name, bold, min(260f * u, (right - x) * 0.45f))
            val cw = bold.measureText(t) + 28f * u
            r.set(x, cy - 20f * u, x + cw, cy + 20f * u)
            p.color = KbColors.key2()
            c.drawRoundRect(r, 20f * u, 20f * u, p)
            bold.color = ink
            Ui.textCentered(c, t, r.centerX(), cy, bold)
            x += cw + 12f * u
        }
        // What you typed (a game: there's no text box to see it in), then a thin cursor
        if (info.echo.isNotEmpty()) {
            bold.textSize = 34f * u
            bold.color = ink
            val t = fitEnd(info.echo, bold, right - x - 10f * u)
            Ui.textLeft(c, t, x, cy, bold)
            x += bold.measureText(t) + 4f * u
            p.color = accent
            c.drawRect(x, cy - 20f * u, x + 4f * u, cy + 20f * u, p)
        } else if (info.hint.isNotEmpty()) {
            plain.textSize = 26f * u
            plain.color = if (info.hintAccent) accent else Palette.subText()
            Ui.textLeft(c, Ui.ellipsize(info.hint, plain, right - x), x, cy, plain)
        }
    }

    /** The end of [s] that fits in [maxW] (the newest letters stay in sight). */
    private fun fitEnd(s: String, paint: Paint, maxW: Float): String {
        if (maxW <= 0f) return ""
        var t = s
        while (t.isNotEmpty() && paint.measureText(t) > maxW) t = t.substring(1)
        return t
    }

    private fun drawKey(c: Canvas, k: KbLayout.Key, kr: RectF, rad: Float, u: Float, accent: Int, ink: Int, flash: Boolean) {
        val st = KeyboardPanel.state
        val active = (k.kind == KbLayout.Kind.SHIFT && st.shift > 0) ||
            (k.kind == KbLayout.Kind.MOD && (if (k.label == "Ctrl") st.ctrl else st.alt))
        var bg = if (k.kind == KbLayout.Kind.CH || k.kind == KbLayout.Kind.SPACE) KbColors.key() else KbColors.key2()
        var fg = if (k.kind == KbLayout.Kind.SPACE) Palette.subText() else ink
        if (k.kind == KbLayout.Kind.ENTER || active) { bg = accent; fg = Palette.onAccent() }
        if (flash) { bg = ink; fg = Palette.bg() }
        p.color = bg
        c.drawRoundRect(kr, rad, rad, p)

        val cx = kr.centerX()
        val cy = kr.centerY()
        when (k.kind) {
            KbLayout.Kind.CH -> {
                plain.textSize = 40f * u
                plain.color = fg
                val s = if (st.shift > 0 && k.label[0].isLetter()) k.label.uppercase() else k.label
                Ui.textCentered(c, s, cx, cy, plain)
            }
            KbLayout.Kind.SHIFT -> {
                val icon = if (st.shift == 2) "shiftF" else "shift"
                if (k.u > 1) {
                    bold.textSize = 26f * u
                    bold.color = fg
                    val label = if (st.shift == 2) "Caps" else "Shift"
                    val tw = bold.measureText(label)
                    val total = 38f * u + 10f * u + tw
                    Icons.draw(c, icon, cx - total / 2 + 19f * u, cy, 38f * u, fg)
                    Ui.textLeft(c, label, cx - total / 2 + 48f * u, cy, bold)
                } else Icons.draw(c, icon, cx, cy, 38f * u, fg)
            }
            KbLayout.Kind.DEL -> Icons.draw(c, "bksp", cx, cy, 44f * u, fg)
            KbLayout.Kind.ENTER -> Icons.draw(c, "enter", cx, cy, 40f * u, fg)
            KbLayout.Kind.ARROW -> {
                c.save()
                c.rotate(k.rot, cx, cy)
                Icons.draw(c, "up", cx, cy, 38f * u, fg)
                c.restore()
            }
            else -> {
                bold.textSize = 26f * u
                bold.color = fg
                Ui.textCentered(c, Ui.ellipsize(k.label, bold, kr.width() - 8f * u), cx, cy, bold)
            }
        }
        // The Thor button that does this key's job
        val pad = KbLayout.padLabel(k)
        if (pad.isNotEmpty()) {
            bold.textSize = 15f * u
            val bw = bold.measureText(pad) + 14f * u
            val bh = 26f * u
            if (bw < kr.width() * 0.6f && bh < kr.height() * 0.45f) {
                r.set(kr.right - 7f * u - bw, kr.top + 7f * u, kr.right - 7f * u, kr.top + 7f * u + bh)
                p.color = ink
                c.drawRoundRect(r, bh / 2, bh / 2, p)
                bold.color = KbColors.panel()
                Ui.textCentered(c, pad, r.centerX(), r.centerY(), bold)
            }
        }
    }

    /** A button's name in a dark pill (L1, R1, SELECT), [x] = its left edge. */
    private fun badge(c: Canvas, s: String, x: Float, cy: Float, size: Float, h: Float) {
        bold.textSize = size
        val bw = bold.measureText(s) + 18f * (size / 17f)
        r.set(x, cy - h / 2, x + bw, cy + h / 2)
        p.color = Palette.text()
        c.drawRoundRect(r, h / 2, h / 2, p)
        bold.color = KbColors.panel()
        Ui.textCentered(c, s, r.centerX(), cy, bold)
    }
}
