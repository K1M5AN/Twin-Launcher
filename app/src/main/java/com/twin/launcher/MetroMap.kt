package com.twin.launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * "Metro map": a subway map. On the top screen the selected game is the big interchange station
 * where four lines meet; the stations around it are the games before and after it in the grid.
 * A station board on the right shows the picture, a line badge with the system, and "(A) Board →".
 * On the bottom screen colored lines run through each row of games, and a yellow line runs down
 * the selected game's column.
 */
object Metro {
    // Its own look is a white map; Dark = a dark grey map, OLED = black (the lines keep their colors)
    val tone get() = LauncherState.toneFor(Tone.LIGHT)
    val BG get() = tone.pick(0xFFF6F6F4.toInt(), 0xFF18191D.toInt(), 0xFF000000.toInt())
    val INK get() = tone.pick(0xFF1C1C1E.toInt(), 0xFFEEEEF2.toInt(), 0xFFEEEEF2.toInt())
    val GREY get() = tone.pick(0xFF46464A.toInt(), 0xFFAAAAB2.toInt(), 0xFFAAAAB2.toInt())
    val FAINT get() = tone.pick(0xFF8C8C92.toInt(), 0xFF787880.toInt(), 0xFF787880.toInt())
    /** Stations, tile frames, chips, dock spots (white on the white map). */
    val CARD get() = tone.pick(0xFFFFFFFF.toInt(), 0xFF28292F.toInt(), 0xFF121215.toInt())
    val STATION get() = tone.pick(0xFFFFFFFF.toInt(), 0xFF18191D.toInt(), 0xFF000000.toInt())
    val PRESSED get() = tone.pick(0xFFE6E6EA.toInt(), 0xFF3A3B42.toInt(), 0xFF26262A.toInt())
    val LINES = intArrayOf(0xFFE2283C.toInt(), 0xFF1E78DC.toInt(), 0xFF28A05A.toInt(), 0xFFFAB41E.toInt())
    const val YELLOW = 0xFFFAB41E.toInt()

    private val line = Ui.paint(Paint.Style.STROKE).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Ui.paint()
    private val path = Path()

    fun route(c: Canvas, pts: FloatArray, color: Int, width: Float) {
        path.reset()
        path.moveTo(pts[0], pts[1])
        for (i in 2 until pts.size step 2) path.lineTo(pts[i], pts[i + 1])
        line.color = color
        line.strokeWidth = width
        c.drawPath(path, line)
    }

    fun station(c: Canvas, x: Float, y: Float, r: Float, ring: Float) {
        fill.color = STATION
        c.drawCircle(x, y, r, fill)
        line.color = INK
        line.strokeWidth = ring
        c.drawCircle(x, y, r, line)
    }
}

object MetroSkin : Skin() {
    override val hi = Metro.LINES[1]
    override val light get() = Metro.tone == Tone.LIGHT
    override val text get() = Metro.INK
    override val subText get() = Metro.GREY
    private val track = Ui.paint()

    override fun background(c: Canvas, w: Float, h: Float) = c.drawColor(Metro.BG)

    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())      // (Free style: 2×1 / 1×2 tiles keep the same borders)
        val rows = max(1, LauncherState.gridRows)
        // The line through this row (and the yellow one down the selected game's column), reaching
        // halfway into the gaps so the tiles look like stations along it.
        if (index >= 0) {
            val t = s * 0.1f
            // The selected tile is drawn a little bigger, so its piece of line reaches less far out
            val ext = s * if (sel) 0.07f else 0.105f
            track.color = Metro.LINES[(index % rows) % 3]
            c.drawRect(r.left - ext, r.centerY() - t / 2, r.right + ext, r.centerY() + t / 2, track)
            if (index / rows == LauncherState.gridSelSlot / rows) {
                track.color = Metro.YELLOW
                c.drawRect(r.centerX() - t / 2, r.top - ext, r.centerX() + t / 2, r.bottom + ext, track)
            }
        }
        val rad = min(s * LauncherState.cornerFrac, s * 0.2f)
        p.color = Metro.CARD
        c.drawRoundRect(r, rad, rad, p)
        val b = s * 0.045f
        tmp.set(r.left + b, r.top + b, r.right - b, r.bottom - b)
        val art = RectF(tmp)
        c.save()
        clip.reset()
        clip.addRoundRect(art, max(0f, rad - b), max(0f, rad - b), Path.Direction.CW)
        c.clipPath(clip)
        content(c, item, art, mixed, 0xFFE8E8EC.toInt())
        c.restore()
        stroke.color = if (sel && !focused) Metro.INK.withAlpha(0x80) else Metro.INK
        stroke.strokeWidth = if (sel) s * 0.045f else max(1.5f, s * 0.012f)
        c.drawRoundRect(r, rad, rad, stroke)
        favStar(c, item, r.right - s * 0.13f, r.top + s * 0.13f, s * 0.065f, Metro.CARD, Metro.YELLOW)
    }

    /** Filters look like line signs: filled in the line's color when on, outlined when off. */
    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        val col = when (index) { -1 -> Metro.GREY; -2 -> Metro.LINES[1]; else -> Metro.LINES[index % 4] }
        val rad = r.height() / 2
        p.color = when { active -> col; pressed -> Metro.PRESSED; else -> Metro.CARD }
        c.drawRoundRect(r, rad, rad, p)
        if (!active) {
            stroke.color = col
            stroke.strokeWidth = max(2f, r.height() * 0.08f)
            c.drawRoundRect(r, rad, rad, stroke)
        }
    }

    override fun chipText(active: Boolean, index: Int) = if (active) 0xFFFFFFFF.toInt() else Metro.INK

    /** The dock is a grey track with the apps as stations on it. */
    override fun shelf(c: Canvas, r: RectF) {
        track.color = Metro.tone.pick(0xFFC8C8CC.toInt(), 0xFF46464E.toInt(), 0xFF323238.toInt())
        val t = r.height() * 0.14f
        c.drawRect(r.left, r.centerY() - t / 2, r.right, r.centerY() + t / 2, track)
    }

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        p.color = when { on -> Metro.LINES[1]; pressed -> Metro.PRESSED; else -> Metro.CARD }
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
        stroke.color = Metro.INK
        stroke.strokeWidth = max(2f, r.width() * 0.07f)
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, stroke)
    }

    override fun spotInk(on: Boolean) = if (on) 0xFFFFFFFF.toInt() else Metro.INK
}

/**
 * Metro map top screen:
 *   left: four lines meeting at the big interchange = the selected game; the other stations are named
 *         after the games around it in the grid
 *   right: a station board – the picture, the system as a line badge, the name, "Platform NetherSX2 ·
 *          travelled 2 h 15 min", and the (A) Board → sign.
 */
class MetroTop(view: View) : TopPainter(view) {
    private val label = Ui.textPaint(bold = true)
    private val title = Ui.textPaint(bold = true)
    private val body = Ui.textPaint(bold = false)
    private val p = Ui.paint()
    private val clip = Path()
    private val path = Path()
    private val r = RectF()
    private val logoBox = RectF()

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        c.drawColor(Metro.BG)
        pressRect.setEmpty()
        val list = st.visible
        val item = st.selectedItem()                 // (a selected widget's game too)
        val sel = st.selectedIndex()                 // the stations: the games around it in the list

        // ---- the map
        val ix = w * 0.29f; val iy = h * 0.52f
        val lw = h * 0.02f
        fun X(f: Float) = f * w
        fun Y(f: Float) = f * h
        Metro.route(c, floatArrayOf(X(0.042f), Y(0.28f), X(0.156f), Y(0.28f), ix, iy, X(0.55f), iy), Metro.LINES[0], lw)
        Metro.route(c, floatArrayOf(ix, Y(0.17f), ix, Y(0.86f)), Metro.LINES[1], lw)
        Metro.route(c, floatArrayOf(X(0.06f), Y(0.83f), X(0.156f), Y(0.83f), ix, iy, X(0.43f), Y(0.28f), X(0.55f), Y(0.28f)), Metro.LINES[2], lw)
        Metro.route(c, floatArrayOf(X(0.042f), Y(0.65f), X(0.21f), Y(0.65f), ix, iy), Metro.LINES[3], lw)
        // Stations named after the games around the selected one: (x, y, offset in the list, label on the right?)
        val stops = arrayOf(
            floatArrayOf(ix, Y(0.21f), -1f, 1f), floatArrayOf(X(0.43f), iy, 1f, 0f), floatArrayOf(ix, Y(0.8f), 2f, 1f),
            floatArrayOf(X(0.1f), Y(0.28f), -2f, 0f), floatArrayOf(X(0.5f), Y(0.28f), 3f, 0f),
            floatArrayOf(X(0.11f), Y(0.83f), -3f, 0f), floatArrayOf(X(0.12f), Y(0.65f), 4f, 0f),
        )
        label.textSize = h * 0.025f
        label.color = Metro.GREY
        for (s in stops) {
            Metro.station(c, s[0], s[1], h * 0.013f, h * 0.005f)
            val other = list.getOrNull(sel + s[2].toInt())?.takeIf { it.key != item?.key } ?: continue
            val name = Ui.ellipsize(other.title, label, w * 0.13f)
            if (s[3] > 0f) Ui.textLeft(c, name, s[0] + h * 0.03f, s[1], label)
            else Ui.textCentered(c, name, s[0], s[1] - h * 0.04f, label)
        }
        Metro.station(c, ix, iy, h * 0.032f, h * 0.009f)

        if (item == null) {
            title.color = Metro.INK; title.textSize = h * 0.06f
            Ui.textLeft(c, empty.first, w * 0.6f, h * 0.45f, title)
            body.color = Metro.GREY; body.textSize = h * 0.032f
            Ui.textLeft(c, Ui.ellipsize(empty.second, body, w * 0.36f), w * 0.6f, h * 0.53f, body)
            return
        }
        label.color = Metro.INK
        label.textSize = h * 0.028f
        fullName(c, item.title, label, ix + h * 0.05f, iy + h * 0.055f, w * 0.2f)

        // ---- the station board, right
        val x0 = w * 0.61f
        val x1 = w * 0.95f
        r.set(x0, h * 0.16f, x1, h * 0.52f)
        c.save()
        clip.reset()
        clip.addRoundRect(r, h * 0.022f, h * 0.022f, Path.Direction.CW)
        c.clipPath(clip)
        val bmp = picture(item)
        if (bmp != null) framed(c, item, bmp, r) else tileLook(c, item, r, 0xFFE8E8EC.toInt())
        c.restore()

        val a = appear
        val br = h * 0.042f
        var by = h * 0.6f
        val sys = (item as? GameItem)?.system ?: (item as? FolderItem)?.sys
        // The game's logo instead of its name (Settings: Sign or Flat)
        val logo = Logos.of(item)
        val sign = logo != null && st.metroLogo == 0
        var bx = x0 + br
        val signBottom = h * 0.66f
        val strip = h * 0.0093f
        if (sign) {
            // A black station sign (like the Board sign): the line badge and the logo on it, the line's color along its bottom
            val top = h * 0.53f
            r.set(x0, top, x1, signBottom)
            c.save()
            clip.reset()
            clip.addRoundRect(r, h * 0.0148f, h * 0.0148f, Path.Direction.CW)
            c.clipPath(clip)
            p.color = Metro.tone.pick(0xFF1C1C1E.toInt(), 0xFF2C2D33.toInt(), 0xFF1C1C1E.toInt())
            c.drawRect(r, p)
            p.color = sys?.color ?: Metro.GREY
            c.drawRect(x0, signBottom - strip, x1, signBottom, p)
            c.restore()
            by = (top + signBottom - strip) / 2
            bx = x0 + h * 0.022f + br
        }
        p.color = sys?.color ?: Metro.GREY
        c.drawCircle(bx, by, br, p)
        val badge = when (item) {
            is GameItem -> if (item.game.isApp) item.game.appKind.uppercase() else sys?.short ?: "?"
            is FolderItem -> item.sys.short
            is AppItem -> "APP"
        }
        label.color = 0xFFFFFFFF.toInt()
        label.textSize = br * 0.7f
        val bw = label.measureText(badge)
        if (bw > br * 1.6f) label.textSize *= br * 1.6f / bw          // long names shrink to fit the badge
        Ui.textCentered(c, badge, bx, by, label)
        val tx = if (sign) bx + br + h * 0.02f else x0 + br * 2 + h * 0.02f
        title.color = alpha(Metro.INK, a)
        title.textSize = h * 0.045f
        if (logo != null) {
            // On the sign: as tall as the sign lets it be. Flat: beside the badge, a thin line round it (a white logo on the white map)
            val maxH = if (sign) signBottom - strip - h * 0.53f - h * 0.016f else h * 0.11f
            val (lw, lh) = Logos.fit(logo, x1 - tx - (if (sign) h * 0.022f else 0f), maxH)
            logoBox.set(tx, by - lh / 2, tx + lw, by + lh / 2)
            Logos.draw(c, logo, logoBox, (255 * a).toInt(),
                edges = if (sign) Logos.edgeOn(logo, 0xFF1C1C1E.toInt(), h * 0.002f) else listOf(Metro.INK to h * 0.003f))
        } else {
            fullName(c, item.title, title, tx, by, x1 - tx)      // always in full: smaller, or two lines
        }
        var y = if (sign) signBottom + h * 0.032f else by + br + h * 0.04f
        body.textSize = h * 0.03f
        val emu = emulator(item)
        body.color = alpha(if (emu == null) 0xFFE2283C.toInt() else Metro.GREY, a)
        var trip = journey(item, emu)
        // Too long (a RetroArch core): the short name, so the time you travelled still shows
        if (body.measureText(trip) > x1 - x0) trip = journey(item, emu?.substringAfter("RetroArch · ")).removePrefix("Platform ")
        Ui.textLeft(c, Ui.ellipsize(trip, body, x1 - x0), x0, y, body)
        fileLine(item)?.let {
            y += h * 0.045f
            body.textSize = h * 0.025f
            body.color = alpha(Metro.FAINT, a)
            Ui.textLeft(c, Ui.ellipsize(it, body, x1 - x0), x0, y, body)
        }

        // ---- (A) Board →
        val launch = launching(item)
        val sh = h * 0.09f
        val sy = h * 0.765f          // always here, below the lines above (they never reach it)
        title.textSize = sh * 0.42f
        val word = when { launch -> "Boarding…"; item is GameItem -> "(A) Board"; else -> "(A) Open" }
        val sw = sh * 0.5f + title.measureText("Boarding…") + sh * 1.2f
        pressRect.set(x0, sy, x0 + sw, sy + sh)
        c.save()
        if (pressed && !launch) c.scale(0.94f, 0.94f, pressRect.centerX(), pressRect.centerY())
        p.color = Metro.INK                         // a black sign (a light one on the dark maps)
        c.drawRoundRect(pressRect, sh * 0.16f, sh * 0.16f, p)
        title.color = if (Metro.tone == Tone.LIGHT) 0xFFFFFFFF.toInt() else Metro.BG
        Ui.textLeft(c, word, x0 + sh * 0.4f, sy + sh / 2, title)
        // The arrow (it slides along while you board)
        val ax = pressRect.right - sh * 0.6f + if (launch) sh * 0.15f * pulse() else 0f
        p.color = Metro.YELLOW
        path.reset()
        path.moveTo(ax - sh * 0.22f, sy + sh * 0.44f); path.lineTo(ax + sh * 0.02f, sy + sh * 0.44f)
        path.lineTo(ax + sh * 0.02f, sy + sh * 0.3f); path.lineTo(ax + sh * 0.26f, sy + sh * 0.5f)
        path.lineTo(ax + sh * 0.02f, sy + sh * 0.7f); path.lineTo(ax + sh * 0.02f, sy + sh * 0.56f)
        path.lineTo(ax - sh * 0.22f, sy + sh * 0.56f); path.close()
        c.drawPath(path, p)
        c.restore()
        if (st.isFavorite(item)) {
            p.color = Metro.YELLOW
            Ui.star(path, pressRect.right + sh * 0.5f, sy + sh / 2, sh * 0.28f)
            c.drawPath(path, p)
        }
        if (launch) view.postInvalidateOnAnimation()
    }

    private fun journey(item: Item, emu: String?): String {
        val platform = when {
            emu == null -> "No emulator – press Y → Emulator"
            emu.isEmpty() -> if (item is AppItem) "App" else "Android"
            else -> "Platform $emu"
        }
        val time = (item as? GameItem)?.let {
            val t = PlayTime.total(it.key)
            if (t > 0L) "travelled " + PlayTime.inText(t) else "first trip"
        } ?: (item as? FolderItem)?.let { counted(it.count, "stop") }
        return listOfNotNull(platform, time).joinToString("  ·  ")
    }
}
