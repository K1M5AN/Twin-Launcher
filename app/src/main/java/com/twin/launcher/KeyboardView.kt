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
    /** Shift, Backspace, ?123, F1 … and the top line's buttons. */
    fun key2() = t.pick(0xFFB9C0CA.toInt(), 0xFF1C1C1F.toInt(), 0xFF000000.toInt())
    fun edge() = t.pick(0xFFB9C0CA.toInt(), 0xFF3A3A3F.toInt(), 0xFF3A3A3F.toInt())
}

/**
 * Twin keyboard on screen: a top line (where the keys go, the "Sent" note, ABC / ?123 / PC, Copy / Paste / Cut, Close)
 * and 4 rows of keys.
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
    /** Copy, Paste, Cut on the top line ([KbLayout.EDITS]). */
    private val editRects = Array(KbLayout.EDITS.size) { RectF() }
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
        editRects.forEachIndexed { i, t ->
            if (t.contains(x, y)) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                KeyboardPanel.tapEdit(i)
                return
            }
        }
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

        // ---- top line, from the right: Close · [Copy | Paste | Cut] · [L1 ABC ?123 PC R1] · where the keys go.
        // Every part the same height with round ends, its buttons inside it a little smaller, the same letters,
        // the same space between the parts.
        val ctlH = min(56f * u, barH)              // a part of the line
        val inH = ctlH - 10f * u                   // a button inside a part
        val inset = (ctlH - inH) / 2
        val space = 12f * u                        // between the parts
        val label = 22f * u                        // the buttons' letters
        val divider = SheetStyle.mix(KbColors.key2(), ink, 0.22f)

        // Close (SELECT does it too): the hide sign and its name
        bold.textSize = label
        val closeLabel = "Close"
        val closeW = 16f * u + 30f * u + 8f * u + bold.measureText(closeLabel) + 20f * u
        hideRect.set(w - padX - closeW, cy - ctlH / 2, w - padX, cy + ctlH / 2)
        p.color = KbColors.key2()
        c.drawRoundRect(hideRect, ctlH / 2, ctlH / 2, p)
        Icons.draw(c, "kbhide", hideRect.left + 16f * u + 15f * u, cy, 30f * u, ink)
        bold.color = ink
        Ui.textLeft(c, closeLabel, hideRect.left + 16f * u + 30f * u + 8f * u, cy, bold)

        // Copy | Paste | Cut: one part, thin lines between them; the one touched lights up a moment, like a key
        val editW = KbLayout.EDITS.map { bold.measureText(it.label) + 30f * u }
        val editsRight = hideRect.left - space
        val editsLeft = editsRight - editW.sum() - 2 * inset
        r.set(editsLeft, cy - ctlH / 2, editsRight, cy + ctlH / 2)
        p.color = KbColors.key2()
        c.drawRoundRect(r, ctlH / 2, ctlH / 2, p)
        var ex = editsLeft + inset
        for ((i, k) in KbLayout.EDITS.withIndex()) {
            editRects[i].set(ex, cy - ctlH / 2, ex + editW[i], cy + ctlH / 2)      // (the whole height can be touched)
            val lit = KeyboardPanel.isEditFlash(i)
            if (lit) {
                p.color = ink
                c.drawRoundRect(ex, cy - inH / 2, ex + editW[i], cy + inH / 2, inH / 2, inH / 2, p)
            } else if (i > 0 && !KeyboardPanel.isEditFlash(i - 1)) {
                p.color = divider
                c.drawRect(ex - 1f * u, cy - inH * 0.28f, ex + 1f * u, cy + inH * 0.28f, p)
            }
            bold.textSize = label
            bold.color = if (lit) Palette.bg() else ink
            Ui.textCentered(c, k.label, ex + editW[i] / 2, cy, bold)
            ex += editW[i]
        }

        // The sets: L1 [ABC ?123 PC] R1 in one part (L1 / R1 change them)
        val badgeSize = 15f * u
        val badgeH = 26f * u
        val l1W = badgeWidth("L1", badgeSize)
        val r1W = badgeWidth("R1", badgeSize)
        val tabW = 78f * u
        val setsRight = editsLeft - space
        val setsLeft = setsRight - (inset + 4f * u + l1W + 6f * u + 3 * tabW + 6f * u + r1W + 4f * u + inset)
        r.set(setsLeft, cy - ctlH / 2, setsRight, cy + ctlH / 2)
        p.color = KbColors.key2()
        c.drawRoundRect(r, ctlH / 2, ctlH / 2, p)
        badge(c, "L1", setsLeft + inset + 4f * u, cy, badgeSize, badgeH)
        badge(c, "R1", setsRight - inset - 4f * u - r1W, cy, badgeSize, badgeH)
        val tabsLeft = setsLeft + inset + 4f * u + l1W + 6f * u
        for (l in 0 until 3) {
            val tl = tabsLeft + l * tabW
            tabRects[l].set(tl, cy - ctlH / 2, tl + tabW, cy + ctlH / 2)            // (the whole height can be touched)
            val on = KbLayout.tabOf(st.layer) == l
            if (on) { p.color = accent; c.drawRoundRect(tl, cy - inH / 2, tl + tabW, cy + inH / 2, inH / 2, inH / 2, p) }
            bold.textSize = label
            bold.color = if (on) Palette.onAccent() else ink
            Ui.textCentered(c, KbLayout.NAMES[l], tl + tabW / 2, cy, bold)
        }

        // Where the keys go: the app you type in, what you typed (games), or what to do
        val pillLeft = padX
        val pillRight = setsLeft - space
        if (pillRight - pillLeft > 60f * u) {
            r.set(pillLeft, cy - ctlH / 2, pillRight, cy + ctlH / 2)
            p.color = KbColors.key()
            c.drawRoundRect(r, ctlH / 2, ctlH / 2, p)
            drawLine(c, pillLeft + 18f * u, pillRight - inset, cy, u, accent, ink)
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

    /**
     * The top line's text, between [x0] and [x1]: a keyboard sign, then where the keys go ("Typing in Google Play
     * Store"), what you typed into a game, or what to do; on the right, Ctrl / Alt waiting for a key, or the last key sent.
     */
    private fun drawLine(c: Canvas, x0: Float, x1: Float, cy: Float, u: Float, accent: Int, ink: Int) {
        val info = KeyboardPanel.barInfo(context)
        var x = x0
        var right = x1
        // On the right: Ctrl / Alt waiting for a key, or the last key that typed nothing you can see
        bold.textSize = 20f * u
        val chipText = when {
            info.mods.isNotEmpty() -> info.mods.trimEnd()
            info.sent.isNotEmpty() -> "Sent: " + info.sent
            else -> null
        }
        if (chipText != null) {
            val t = Ui.ellipsize(chipText, bold, 220f * u)
            val cw = bold.measureText(t) + 28f * u
            val ch = 40f * u
            if (right - cw > x + 120f * u) {
                r.set(right - cw, cy - ch / 2, right, cy + ch / 2)
                p.color = if (info.mods.isNotEmpty()) accent else KbColors.key2()
                c.drawRoundRect(r, ch / 2, ch / 2, p)
                bold.color = if (info.mods.isNotEmpty()) Palette.onAccent() else ink
                Ui.textCentered(c, t, r.centerX(), cy, bold)
                right -= cw + 12f * u
            }
        }
        // A keyboard sign in your color: this line is the keyboard's
        if (right - x > 60f * u) {
            Icons.draw(c, "keyboard", x + 15f * u, cy, 30f * u, accent)
            x += 30f * u + 12f * u
        }
        if (info.echo.isNotEmpty()) {
            // A game: what you typed (there's no text box to see it in), then a thin cursor; the game's name before it, small
            info.app?.let { name ->
                plain.textSize = 20f * u
                plain.color = Palette.subText()
                val t = Ui.ellipsize(name, plain, min(180f * u, (right - x) * 0.35f))
                Ui.textLeft(c, t, x, cy, plain)
                x += plain.measureText(t) + 14f * u
            }
            bold.textSize = 32f * u
            bold.color = ink
            val t = fitEnd(info.echo, bold, right - x - 10f * u)
            Ui.textLeft(c, t, x, cy, bold)
            x += bold.measureText(t) + 4f * u
            p.color = accent
            c.drawRect(x, cy - 18f * u, x + 4f * u, cy + 18f * u, p)
        } else if (info.app != null) {
            // "Typing in Google Play Store" / "Keys go to Winlator": the words in grey, the app in bold
            plain.textSize = 24f * u
            plain.color = Palette.subText()
            bold.textSize = 24f * u
            bold.color = ink
            val lead = info.hint + " "
            val lw = plain.measureText(lead)
            if (right - x - lw > bold.measureText("Abc…")) {
                Ui.textLeft(c, lead, x, cy, plain)
                Ui.textLeft(c, Ui.ellipsize(info.app, bold, right - x - lw), x + lw, cy, bold)
            } else {
                Ui.textLeft(c, Ui.ellipsize(info.app, bold, right - x), x, cy, bold)     // (narrow: only the app)
            }
        } else if (info.hint.isNotEmpty()) {
            plain.textSize = 24f * u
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
                val s = if (st.shift > 0 && k.isLetter) k.label.uppercase() else k.label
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

    /** How wide [badge] draws [s] at [size]. */
    private fun badgeWidth(s: String, size: Float): Float {
        bold.textSize = size
        return bold.measureText(s) + 18f * (size / 17f)
    }

    /** A button's name in a dark pill (L1, R1), [x] = its left edge. */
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
