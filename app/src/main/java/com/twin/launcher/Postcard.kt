package com.twin.launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * "Postcard": an airmail postcard on a desk. The picture side is the game's picture; the writing side says
 * "Greetings from SHADOW QUEST II" and has a stamp (the game's cover) with a postmark (emulator and play
 * time) and a short note ("Spent 2 h 15 min here… Wish you were here!"). On the bottom screen the games are stamps
 * inside an airmail border, and the selected one gets a red PLAY postmark.
 */
object Air {
    // Its own look: a cream card on a light desk; Dark = a dark card on a dark desk, OLED = on black
    val tone get() = LauncherState.toneFor(Tone.LIGHT)
    val CREAM get() = tone.pick(0xFFFAF6EC.toInt(), 0xFF282832.toInt(), 0xFF101014.toInt())
    const val RED = 0xFFC82828.toInt()
    val BLUE get() = tone.pick(0xFF1E46A0.toInt(), 0xFF466EDC.toInt(), 0xFF466EDC.toInt())
    val NAVY get() = tone.pick(0xFF283264.toInt(), 0xFFD6DEF6.toInt(), 0xFFCED6F0.toInt())
    val DESK get() = tone.pick(0xFFCCB896.toInt(), 0xFF221E26.toInt(), 0xFF000000.toInt())
    val STAMP_INK get() = tone.pick(0xC83C3C5A.toInt(), 0xC8B4B8D6.toInt(), 0xC8A0A4C4.toInt())
    /** The line down the card, the writing lines, the file name, pressed chips. */
    val DIVIDER get() = tone.pick(0xFFB4AA96.toInt(), 0xFF545464.toInt(), 0xFF383844.toInt())
    val RULED get() = tone.pick(0xFFD2C8B4.toInt(), 0xFF464656.toInt(), 0xFF2C2C38.toInt())
    val FAINT get() = tone.pick(0xFF8C8270.toInt(), 0xFF8C8C9C.toInt(), 0xFF787888.toInt())
    val PRESSED get() = tone.pick(0xFFE8E2D2.toInt(), 0xFF383844.toInt(), 0xFF1E1E24.toInt())
    /** Clock and hints on the desk. */
    val STATUS get() = tone.pick(0xFF3C2814.toInt(), 0xFFECE8F0.toInt(), 0xFFECE8F0.toInt())

    private val fill = Ui.paint()
    private val path = Path()

    /** Red / blue airmail stripes filling [r] (the caller clips the shape). */
    fun stripes(c: Canvas, r: RectF, band: Float) {
        val h = r.height()
        var k = 0
        var x = r.left - h
        while (x < r.right + h) {
            fill.color = when (k % 4) { 0 -> RED; 2 -> BLUE; else -> CREAM }
            path.reset()
            path.moveTo(x, r.bottom)
            path.lineTo(x + band, r.bottom)
            path.lineTo(x + band + h, r.top)
            path.lineTo(x + h, r.top)
            path.close()
            c.drawPath(path, fill)
            x += band; k++
        }
    }

    /** An airmail border of width [b] around [r]. */
    fun border(c: Canvas, r: RectF, b: Float, inner: Int) {
        c.save()
        c.clipRect(r)
        stripes(c, r, b * 1.3f)
        c.restore()
        fill.color = inner
        c.drawRect(r.left + b, r.top + b, r.right - b, r.bottom - b, fill)
    }

    /** A stamp: white with bitten (perforated) edges in [bg]'s color; [paint] draws its picture. */
    fun stamp(c: Canvas, r: RectF, bg: Int, label: String?, text: Paint, paint: (RectF) -> Unit) {
        fill.color = 0xFFFFFFFF.toInt()
        c.drawRect(r, fill)
        val s = min(r.width(), r.height())
        val pad = s * 0.08f
        val pic = RectF(r.left + pad, r.top + pad, r.right - pad, r.bottom - if (label != null) s * 0.2f else pad)
        c.save()
        c.clipRect(pic)
        paint(pic)
        c.restore()
        if (label != null) {
            text.color = 0xFF3A3A44.toInt()
            text.textSize = s * 0.085f
            Ui.textCentered(c, Ui.ellipsize(label, text, r.width() * 0.8f), r.centerX(), r.bottom - s * 0.105f, text)
        }
        fill.color = bg
        val br = s * 0.035f
        val step = br * 2.9f
        var x = r.left
        while (x <= r.right + 0.5f) { c.drawCircle(x, r.top, br, fill); c.drawCircle(x, r.bottom, br, fill); x += step }
        var y = r.top
        while (y <= r.bottom + 0.5f) { c.drawCircle(r.left, y, br, fill); c.drawCircle(r.right, y, br, fill); y += step }
    }

    private val mark = Ui.paint(Paint.Style.STROKE)

    /** A round postmark with two lines of text, and wavy cancellation lines to its left. */
    fun postmark(c: Canvas, cx: Float, cy: Float, r: Float, line1: String, line2: String, text: Paint, color: Int, waves: Boolean) {
        mark.color = color
        mark.strokeWidth = max(2f, r * 0.05f)
        c.drawCircle(cx, cy, r, mark)
        mark.strokeWidth = max(1.5f, r * 0.03f)
        c.drawCircle(cx, cy, r * 0.84f, mark)
        text.color = color
        text.textSize = r * 0.24f
        Ui.textCentered(c, Ui.ellipsize(line1, text, r * 1.5f), cx, cy - r * 0.18f, text)
        text.textSize = r * 0.28f
        Ui.textCentered(c, Ui.ellipsize(line2, text, r * 1.5f), cx, cy + r * 0.22f, text)
        if (!waves) return
        mark.strokeWidth = max(2f, r * 0.045f)
        for (k in 0 until 4) {
            path.reset()
            val y0 = cy - r * 0.5f + k * r * 0.33f
            var x = cx - r * 3.2f
            path.moveTo(x, y0)
            while (x < cx - r * 1.05f) { x += r * 0.1f; path.lineTo(x, y0 + r * 0.08f * sin(x / (r * 0.18f))) }
            c.drawPath(path, mark)
        }
    }
}

object PostcardSkin : Skin() {
    override val hi get() = Air.BLUE
    override val light get() = Air.tone == Tone.LIGHT
    override val text get() = Air.NAVY
    override val subText get() = Air.tone.pick(0xFF5A6488.toInt(), 0xFFA0AAC8.toInt(), 0xFFA0AAC8.toInt())
    private val label = Ui.textPaint(bold = true)
    private val mono = Board.monoPaint()
    private val frame = RectF()

    override fun background(c: Canvas, w: Float, h: Float) {
        frame.set(0f, 0f, w, h)
        Air.border(c, frame, min(w, h) * 0.022f, Air.CREAM)
    }

    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())      // (Free style: 2×1 / 1×2 tiles keep the same borders)
        p.color = 0x26000000
        c.drawRect(r.left + s * 0.02f, r.top + s * 0.03f, r.right + s * 0.02f, r.bottom + s * 0.03f, p)
        val tag = when (item) {
            is GameItem -> if (item.game.isApp) item.game.appKind.uppercase() else item.system?.short?.uppercase()
            is FolderItem -> item.sys.short.uppercase() + " · " + item.count
            is AppItem -> "APP"
        }
        Air.stamp(c, r, Air.CREAM, tag, label) { pic -> content(c, item, pic, false, 0xFFEDE8DA.toInt()) }
        if (sel) {
            val color = if (focused) Air.RED else (Air.RED and 0x00FFFFFF) or (0x80 shl 24)
            Air.postmark(c, r.right - s * 0.1f, r.top + s * 0.12f, s * 0.24f, "PLAY", "★", mono, color, false)
        }
        favStar(c, item, r.left + s * 0.15f, r.top + s * 0.15f, s * 0.06f, 0xFFFFFFFF.toInt(), Air.RED)
    }

    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        val rad = r.height() * 0.16f
        p.color = when { active -> Air.BLUE; pressed -> Air.PRESSED; else -> Air.CREAM }
        c.drawRoundRect(r, rad, rad, p)
        if (!active) {
            stroke.color = Air.BLUE
            stroke.strokeWidth = max(2f, r.height() * 0.05f)
            c.drawRoundRect(r, rad, rad, stroke)
        }
    }

    override fun chipText(active: Boolean, index: Int) = if (active) 0xFFFFFFFF.toInt() else Air.NAVY

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        p.color = when { on -> Air.BLUE; pressed -> Air.PRESSED; else -> Air.CREAM }
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
        stroke.color = Air.NAVY
        stroke.strokeWidth = max(2f, r.width() * 0.045f)
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, stroke)
    }

    override fun spotInk(on: Boolean) = if (on) 0xFFFFFFFF.toInt() else Air.NAVY
}

/**
 * Postcard top screen: an airmail postcard on the desk, a little tilted.
 *   left: the picture, nothing over it
 *   right: "Greetings from" + the name in big retro letters, the stamp (the game's cover) with a postmark
 *          (emulator · play time) on its corner, a note, and (A) Visit ✈
 */
class PostcardTop(view: View) : TopPainter(view) {
    private val italic = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Skins.serifItalic }
    private val serifBold = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Skins.serifBold }
    private val bold = Ui.textPaint(bold = true)
    private val mono = Board.monoPaint()
    private val p = Ui.paint()
    private val line = Ui.paint(Paint.Style.STROKE)
    private val card = RectF()
    private val pic = RectF()
    private val r = RectF()
    private val starPath = Path()

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        backdrop(c, w, h, 0) { d ->
            d.drawColor(Air.DESK)
            line.color = 0x1A000000
            line.strokeWidth = max(2f, h * 0.002f)
            var gy = 0f
            while (gy < h) { d.drawLine(0f, gy, w, gy + h * 0.008f, line); gy += h * 0.019f }
        }
        pressRect.setEmpty()

        card.set(w * 0.05f, h * 0.14f, w * 0.95f, h * 0.86f)
        c.save()
        c.rotate(1.2f * appear, card.centerX(), card.centerY())
        p.color = Air.CREAM
        p.setShadowLayer(h * 0.018f, h * 0.006f, h * 0.014f, 0x66000000)
        c.drawRect(card, p)
        p.clearShadowLayer()
        val b = h * 0.022f
        Air.border(c, card, b, Air.CREAM)
        val item = st.selectedItem()
        if (item == null) {
            serifBold.color = Air.NAVY; serifBold.textSize = h * 0.06f
            Ui.textCentered(c, empty.first, card.centerX(), card.centerY() - h * 0.04f, serifBold)
            italic.color = Air.NAVY; italic.textSize = h * 0.034f
            Ui.textCentered(c, Ui.ellipsize(empty.second, italic, card.width() * 0.8f), card.centerX(), card.centerY() + h * 0.05f, italic)
            c.restore()
            return
        }
        val launch = launching(item)
        val cw = card.width()
        val m = b * 1.8f

        // ---- the picture side: just the picture (its own logo stays readable)
        pic.set(card.left + m, card.top + m, card.left + cw * 0.49f, card.bottom - m)
        c.save()
        c.clipRect(pic)
        val bmp = picture(item)
        if (bmp != null) framed(c, item, bmp, pic) else tileLook(c, item, pic, 0xFFEDE8DA.toInt())
        c.restore()

        // ---- the writing side
        val dx = card.left + cw * 0.52f
        line.color = Air.DIVIDER
        line.strokeWidth = max(1.5f, h * 0.003f)
        c.drawLine(dx, card.top + h * 0.06f, dx, card.bottom - h * 0.06f, line)
        val nx = dx + w * 0.03f
        val textW = card.right - m - nx

        // The stamp (the game's cover), top right, with the postmark pressed onto its corner
        val sw = w * 0.085f
        r.set(card.right - m - sw, card.top + m, card.right - m, card.top + m + sw * 1.2f)
        val cover = (item as? GameItem)?.game?.let { Art.box(it) }
        val stampTag = when (item) {
            is GameItem -> if (item.game.isApp) item.game.appKind.uppercase() else item.system?.short?.uppercase()
            is FolderItem -> item.sys.short.uppercase()
            is AppItem -> "APP"
        }
        Air.stamp(c, r, Air.CREAM, stampTag, bold) { box ->
            if (cover != null) crop(c, cover, box) else if (bmp != null) crop(c, bmp, box) else tileLook(c, item, box, 0xFFEDE8DA.toInt())
        }
        val emu = emulator(item)
        val total = (item as? GameItem)?.let { PlayTime.total(it.key) } ?: 0L
        val pr = w * 0.04f
        Air.postmark(c, r.left - w * 0.025f, r.bottom - h * 0.025f, pr,
            when { emu == null -> "NO EMULATOR"; emu.isEmpty() -> "ANDROID"; else -> emu.uppercase() },
            if (total > 0L) PlayTime.totalText(total).uppercase() else "NEW", mono, Air.STAMP_INK, false)

        // "Greetings from" + the name in big retro letters, across the top (left of the stamp and postmark)
        val gw = r.left - w * 0.025f - pr * 1.2f - nx
        var ty = card.top + m + h * 0.03f
        italic.textSize = h * 0.04f
        italic.color = Air.NAVY
        Ui.textLeft(c, "Greetings from", nx, ty, italic)
        ty += h * 0.07f
        val name = item.title.uppercase()
        serifBold.textSize = h * 0.05f
        val nameY = ty
        fullName(c, name, serifBold, nx, nameY, gw) { cv, s, x, yy, pt -> outlined(cv, s, x, yy, pt, 0xFFFFD25A.toInt(), 0xFF28203C.toInt(), pt.textSize * 0.16f) }
        ty += serifBold.textSize * 1.12f

        // (A) Visit ✈ goes bottom right; work out where first so the note can go around it
        val bh = h * 0.085f
        bold.textSize = bh * 0.42f
        val bw = bold.measureText("Off we go! ✈") + bh * 1.0f
        pressRect.set(card.right - m - bw, card.bottom - m - bh, card.right - m, card.bottom - m)

        // The note, on ruled lines (as much as fits)
        italic.textSize = h * 0.034f
        line.color = Air.RULED
        line.strokeWidth = max(1.5f, h * 0.002f)
        val file = fileLine(item)
        val fileY = pressRect.top - h * 0.035f            // the file name's own line, just above the button
        val noteEnd = if (file != null) fileY - h * 0.03f else pressRect.top - h * 0.008f
        var ny = max(ty, r.bottom + h * 0.03f) + h * 0.035f
        for (t in note(item, emu)) {
            if (t.isEmpty()) continue
            if (ny + h * 0.03f > noteEnd) break
            Ui.textLeft(c, Ui.ellipsize(t, italic, textW), nx, ny, italic)
            c.drawLine(nx, ny + h * 0.028f, card.right - m, ny + h * 0.028f, line)
            ny += h * 0.062f
        }
        if (file != null) {
            mono.textSize = h * 0.022f
            mono.color = Air.FAINT
            Ui.textLeft(c, Ui.ellipsize(file, mono, textW), nx, fileY, mono)
        }

        // ---- (A) Visit ✈
        bold.textSize = bh * 0.42f
        val word = when { launch -> "Off we go! ✈"; item is GameItem -> "(A) Visit  ✈"; else -> "(A) Open  ✈" }
        c.save()
        val k = when { launch -> 1f + 0.05f * pulse(); pressed -> 0.94f; else -> 1f }
        c.scale(k, k, pressRect.centerX(), pressRect.centerY())
        p.color = Air.RED
        c.drawRoundRect(pressRect, bh * 0.16f, bh * 0.16f, p)
        bold.color = 0xFFFFFFFF.toInt()
        Ui.textCentered(c, word, pressRect.centerX(), pressRect.centerY(), bold)
        c.restore()
        if (st.isFavorite(item)) {
            p.color = Air.RED
            Ui.star(starPath, pressRect.left - bh * 0.5f, pressRect.centerY(), bh * 0.28f)
            c.drawPath(starPath, p)
        }
        c.restore()
        if (launch) view.postInvalidateOnAnimation()
    }

    /** "Spent 2 h 15 min here on 7 trips. / Wish you were here! / — last visit: yesterday" */
    private fun note(item: Item, emu: String?): List<String> = when (item) {
        is GameItem -> {
            val total = PlayTime.total(item.key)
            val last = PlayTime.last(item.key)
            val n = PlayTime.count(item.key)
            if (total > 0L) listOf(
                "Spent ${PlayTime.inText(total)} here" + if (n > 0) " on $n trip${if (n == 1) "" else "s"}." else ".",
                "Wish you were here!",
                if (last > 0L) "— last visit: ${PlayTime.lastText(last)}" else "— see you soon",
            ) else listOf(
                "You haven't visited yet –",
                "it's lovely here, come see!",
                when { emu == null -> "— no emulator yet: press Y"; emu.isEmpty() -> "— see you soon"; else -> "— travel with $emu" },
            )
        }
        is FolderItem -> listOf("${counted(item.count, "place")} to visit here –", "pick one and come along!", "")
        is AppItem -> listOf("${item.app.label} is waiting –", "open it any time!", "")
    }

    /** Text with an outline in [edge]. */
    private fun outlined(c: Canvas, s: String, x: Float, y: Float, paint: Paint, color: Int, edge: Int, width: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = edge
        Ui.textLeft(c, s, x, y, paint)
        paint.style = Paint.Style.FILL
        paint.color = color
        Ui.textLeft(c, s, x, y, paint)
    }
}
