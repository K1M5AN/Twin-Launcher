package com.twin.launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * "Kawaii pastel": pink polka dots with little stars and hearts. The game's picture is a sticker
 * (white border, a little tilted), the info sits in pastel pills, and the Launch button says
 * "Let's play ♡". On the bottom screen every game is a sticker; the selected one gets a heart.
 */
object Cute {
    // Its own look is pink; Dark = deep plum with the same pastel stickers, OLED = black with plum dots
    val tone get() = LauncherState.toneFor(Tone.LIGHT)
    val PINK get() = tone.pick(0xFFFFE2EC.toInt(), 0xFF2C1A32.toInt(), 0xFF000000.toInt())
    val DOT get() = tone.pick(0xFFFFF0F6.toInt(), 0xFF3C2644.toInt(), 0xFF1A101E.toInt())
    /** Shelf, chips, the outline around the big letters (white on pink). */
    val PANEL get() = tone.pick(0xFFFFFFFF.toInt(), 0xFF422C4C.toInt(), 0xFF160E1A.toInt())
    val SPOT get() = tone.pick(0xFFFFF4F8.toInt(), 0xFF50385C.toInt(), 0xFF24182A.toInt())
    val OUTLINE get() = tone.pick(0xFFFFFFFF.toInt(), 0xFF2C1A32.toInt(), 0xFF000000.toInt())
    /** Words next to the pills (dark on pink, light on plum). */
    val TEXT get() = tone.pick(0xFF5A4670.toInt(), 0xFFF0E6FA.toInt(), 0xFFF0E6FA.toInt())
    const val LAV = 0xFFAA8CE6.toInt()
    const val LAV_DARK = 0xFF8C6ECC.toInt()
    const val MINT = 0xFF96DCBE.toInt()
    const val LEMON = 0xFFFFE682.toInt()
    const val PEACH = 0xFFFFB4AA.toInt()
    val INK get() = tone.pick(0xFF785A96.toInt(), 0xFFDECCF0.toInt(), 0xFFDECCF0.toInt())
    const val PILL_TEXT = 0xFF5A4670.toInt()

    private val fill = Ui.paint()
    private val path = Path()
    private val spots = Skins.scatter(18, 41)

    /** Pink with polka dots, and a few stars and hearts sprinkled around. */
    fun background(c: Canvas, w: Float, h: Float) {
        c.drawColor(PINK)
        val step = min(w, h) * 0.056f
        val r = step * 0.1f
        fill.color = DOT
        var row = 0
        var y = 0f
        while (y < h + step) {
            var x = if (row % 2 == 0) 0f else step / 2
            while (x < w + step) { c.drawCircle(x, y, r, fill); x += step }
            y += step; row++
        }
        val unit = min(w, h)
        for (i in spots.indices step 2) {
            val x = spots[i] * w
            val yy = spots[i + 1] * h
            if (i % 4 == 0) { fill.color = LEMON; Ui.star(path, x, yy, unit * 0.018f); c.drawPath(path, fill) }
            else heart(c, x, yy, unit * 0.014f, PEACH)
        }
    }

    /** A heart centered at ([cx], [cy]) about 2×[s] wide. */
    fun heart(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        fill.color = color
        path.reset()
        path.moveTo(cx, cy + s)
        path.cubicTo(cx - s * 2.1f, cy - s * 0.35f, cx - s * 0.9f, cy - s * 1.65f, cx, cy - s * 0.55f)
        path.cubicTo(cx + s * 0.9f, cy - s * 1.65f, cx + s * 2.1f, cy - s * 0.35f, cx, cy + s)
        path.close()
        c.drawPath(path, fill)
    }

    /** Text with a thick white outline (sticker lettering). */
    fun outlined(c: Canvas, s: String, x: Float, y: Float, paint: Paint, color: Int, outline: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = outline
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = OUTLINE
        Ui.textLeft(c, s, x, y, paint)
        paint.style = Paint.Style.FILL
        paint.color = color
        Ui.textLeft(c, s, x, y, paint)
    }

    /** A small tilt for each sticker, the same every time for the same game. */
    fun tilt(key: String) = ((abs(key.hashCode()) % 7) - 3) * 0.9f
}

object KawaiiSkin : Skin() {
    override val hi = Cute.LAV
    override val light get() = Cute.tone == Tone.LIGHT
    override val text get() = Cute.TEXT
    override val subText get() = Cute.INK
    private val card = Ui.paint()

    override fun background(c: Canvas, w: Float, h: Float) = Cute.background(c, w, h)

    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())      // (Free style: 2×1 / 1×2 tiles keep the same borders)
        val rad = max(s * 0.1f, min(s * LauncherState.cornerFrac * 0.7f, s * 0.3f))
        c.save()
        c.rotate(if (sel) 0f else Cute.tilt(item.key), r.centerX(), r.centerY())
        card.color = 0xFFFFFFFF.toInt()
        card.setShadowLayer(s * if (sel) 0.06f else 0.035f, 0f, s * if (sel) 0.04f else 0.02f, 0x40783C64)
        c.drawRoundRect(r, rad, rad, card)
        card.clearShadowLayer()
        val b = s * 0.06f
        tmp.set(r.left + b, r.top + b, r.right - b, r.bottom - b)
        val art = RectF(tmp)
        c.save()
        clip.reset()
        clip.addRoundRect(art, rad - b * 0.6f, rad - b * 0.6f, Path.Direction.CW)
        c.clipPath(clip)
        content(c, item, art, mixed, 0xFFF6EAF2.toInt())
        c.restore()
        if (sel) {
            stroke.color = if (focused) Cute.LAV else (Cute.LAV and 0x00FFFFFF) or (0x70 shl 24)
            stroke.strokeWidth = s * 0.03f
            val o = s * 0.035f
            tmp.set(r.left - o, r.top - o, r.right + o, r.bottom + o)
            c.drawRoundRect(tmp, rad + o, rad + o, stroke)
        }
        c.restore()
        if (sel) Cute.heart(c, r.right - s * 0.02f, r.top + s * 0.04f, s * 0.085f, Cute.PEACH)
        favStar(c, item, r.left + s * 0.14f, r.top + s * 0.14f, s * 0.06f, 0xFFFFFFFF.toInt(), Cute.LEMON)
    }

    private val pillColors = intArrayOf(Cute.LAV, Cute.MINT, Cute.LEMON, Cute.PEACH)

    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        val col = if (index < 0) Cute.PEACH else pillColors[index % pillColors.size]
        val rad = r.height() / 2
        p.color = when { active -> Cute.LAV; pressed -> Cute.SPOT; else -> Cute.PANEL }
        c.drawRoundRect(r, rad, rad, p)
        if (!active) {
            stroke.color = col
            stroke.strokeWidth = max(2f, r.height() * 0.07f)
            c.drawRoundRect(r, rad, rad, stroke)
        }
    }

    override fun chipText(active: Boolean, index: Int) = if (active) 0xFFFFFFFF.toInt() else Cute.TEXT

    override fun shelf(c: Canvas, r: RectF) {
        p.color = Cute.PANEL
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
    }

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        p.color = when { on -> Cute.LAV; pressed -> Cute.DOT; else -> Cute.SPOT }
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
    }

    override fun spotInk(on: Boolean) = if (on) 0xFFFFFFFF.toInt() else Cute.INK
}

/**
 * Kawaii pastel top screen:
 *   left: the name in lavender sticker letters, pastel pills (system · emulator · play time), "Let's play ♡"
 *   right: the game's picture as a tilted sticker, with a big heart and a star.
 */
class KawaiiTop(view: View) : TopPainter(view) {
    private val title = Ui.textPaint(bold = true)
    private val pill = Ui.textPaint(bold = true)
    private val body = Ui.textPaint(bold = false)
    private val p = Ui.paint()
    private val path = Path()
    private val clip = Path()
    private val r = RectF()
    private val pic = RectF()
    private val logoBox = RectF()

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        backdrop(c, w, h, 0) { Cute.background(it, w, h) }
        pressRect.setEmpty()
        val item = st.selectedItem()
        if (item == null) {
            title.textSize = h * 0.07f
            Cute.outlined(c, empty.first, w / 2 - title.measureText(empty.first) / 2, h * 0.45f, title, Cute.LAV, h * 0.014f)
            body.color = Cute.INK; body.textSize = h * 0.034f
            Ui.textCentered(c, Ui.ellipsize(empty.second, body, w * 0.8f), w / 2, h * 0.56f, body)
            return
        }
        val launch = launching(item)

        // ---- the sticker
        r.set(w * 0.51f, h * 0.17f, w * 0.93f, h * 0.7f)
        c.save()
        c.rotate(-4f + (1f - appear) * 3f, r.centerX(), r.centerY())
        p.color = 0xFFFFFFFF.toInt()
        p.setShadowLayer(h * 0.02f, 0f, h * 0.014f, 0x45783C64)
        c.drawRoundRect(r, h * 0.05f, h * 0.05f, p)
        p.clearShadowLayer()
        val b = h * 0.02f
        pic.set(r.left + b, r.top + b, r.right - b, r.bottom - b)
        c.save()
        clip.reset()
        clip.addRoundRect(pic, h * 0.035f, h * 0.035f, Path.Direction.CW)
        c.clipPath(clip)
        val bmp = picture(item)
        if (bmp != null) framed(c, item, bmp, pic) else tileLook(c, item, pic, 0xFFF6EAF2.toInt())
        c.restore()
        c.restore()
        Cute.heart(c, w * 0.925f, h * 0.17f, h * 0.045f, Cute.PEACH)
        p.color = Cute.LEMON
        Ui.star(path, w * 0.52f, h * 0.71f, h * 0.04f)
        c.drawPath(path, p)

        // ---- the name in sticker letters
        val tx = w * 0.06f
        val maxW = w * 0.4f
        title.textSize = h * 0.085f
        var y = h * 0.36f
        val ty = y
        val logo = Logos.of(item)
        if (logo != null) {
            // The game's logo instead of its name: a sticker (a white edge, a lavender line round it), tilted a little
            val white = h * 0.009f
            val edge = h * 0.013f
            val (lw, lh) = Logos.fit(logo, maxW - edge * 2, h * 0.2f)
            val bottom = y + h * 0.025f
            logoBox.set(tx + edge, bottom - lh, tx + edge + lw, bottom)
            c.save()
            c.rotate(-3f, logoBox.centerX(), logoBox.centerY())
            // (a white logo: the lavender inside, the white line round it)
            Logos.draw(c, logo, logoBox, edges = if (Logos.pale(logo)) listOf(0xFFFFFFFF.toInt() to edge, Cute.LAV_DARK to white)
                else listOf(Cute.LAV to edge, 0xFFFFFFFF.toInt() to white),
                shadow = 0x45783C64, shadowW = edge, sy = h * 0.009f)
            c.restore()
        } else {
            fullName(c, item.title, title, tx, y, maxW) { cv, s, x, yy, pt -> Cute.outlined(cv, s, x, yy, pt, Cute.LAV, pt.textSize * 0.165f) }
        }
        y += title.textSize * 1.1f

        // ---- pastel pills: system · emulator · play time
        y += h * 0.01f
        val ph = h * 0.06f
        pill.textSize = ph * 0.52f
        val emu = emulator(item)
        val pills = ArrayList<Pair<String, Int>>()
        pills.add((when (item) {
            is GameItem -> if (item.game.isApp) item.game.appKind else item.system?.short ?: "Game"
            is FolderItem -> item.sys.short + " · ${item.count}"
            is AppItem -> "App"
        }) to Cute.MINT)
        when {
            emu == null -> pills.add("No emulator – press Y" to 0xFFFF9E99.toInt())
            emu.isNotEmpty() -> pills.add(emu to Cute.LEMON)
        }
        if (item is GameItem) {
            val total = PlayTime.total(item.key)
            pills.add((if (total > 0L) PlayTime.totalText(total) else "New ♡") to Cute.PEACH)
        }
        var x = tx
        for ((i, one) in pills.withIndex()) {
            val (t, col) = one
            // A long emulator name leaves room for the play time after it
            val keep = if (i == 1 && pills.size == 3) pill.measureText(pills[2].first) + ph * 1.15f + 1f else 0f
            val label = Ui.ellipsize(t, pill, tx + maxW - x - ph - keep)
            val pw = pill.measureText(label) + ph * 0.9f
            if (x + pw > tx + maxW + 1f) break
            r.set(x, y - ph / 2, x + pw, y + ph / 2)
            p.color = col
            c.drawRoundRect(r, ph / 2, ph / 2, p)
            pill.color = Cute.PILL_TEXT
            Ui.textCentered(c, label, r.centerX(), r.centerY(), pill)
            x += pw + ph * 0.25f
        }
        fileLine(item)?.let {
            y += h * 0.06f
            body.textSize = h * 0.026f
            body.color = Cute.INK
            Ui.textLeft(c, Ui.ellipsize(it, body, maxW), tx, y, body)
        }

        // ---- Let's play ♡ (a squishy button)
        val bh = h * 0.1f
        val by = y + h * 0.075f
        pill.textSize = bh * 0.4f
        val label = when { launch -> "Here we go! ♡"; item is GameItem -> "Let's play ♡"; else -> "Open ♡" }
        val bw = bh * 1.15f + pill.measureText("Here we go! ♡") + bh * 0.45f
        pressRect.set(tx, by, tx + bw, by + bh)
        c.save()
        val k = when { launch -> 1f + 0.05f * pulse(); pressed -> 0.94f; else -> 1f }
        c.scale(k, k, pressRect.centerX(), pressRect.centerY())
        p.color = Cute.LAV_DARK
        c.drawRoundRect(pressRect.left, pressRect.top + bh * 0.08f, pressRect.right, pressRect.bottom + bh * 0.08f, bh / 2, bh / 2, p)
        p.color = Cute.LAV
        c.drawRoundRect(pressRect, bh / 2, bh / 2, p)
        p.color = 0xFFFFFFFF.toInt()
        val ax = tx + bh * 0.55f
        c.drawCircle(ax, by + bh / 2, bh * 0.32f, p)
        pill.color = Cute.LAV
        pill.textSize = bh * 0.38f
        Ui.textCentered(c, "A", ax, by + bh / 2, pill)
        pill.color = 0xFFFFFFFF.toInt()
        pill.textSize = bh * 0.4f
        Ui.textLeft(c, label, tx + bh * 1.05f, by + bh / 2, pill)
        c.restore()
        if (st.isFavorite(item)) {
            p.color = Cute.LEMON
            Ui.star(path, pressRect.right + bh * 0.5f, by + bh / 2, bh * 0.3f)
            c.drawPath(path, p)
        }
        if (launch) view.postInvalidateOnAnimation()
    }

}
