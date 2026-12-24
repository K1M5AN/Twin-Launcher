package com.twin.launcher

import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * "Treasure map": old parchment with burnt edges, faint coastlines and a compass rose.
 * Top screen: the game's picture framed like a drawing on the map, a red dotted route to an X on it,
 * and a red wax seal to set sail (Launch). Bottom screen: the games in sepia, the selected one in full
 * color with a red X; the filters are ribbon banners.
 */
object MapArt {
    // Its own look is light parchment; Dark = a night map in gold ink, OLED = gold ink on black
    val tone get() = LauncherState.toneFor(Tone.LIGHT)
    val PARCH get() = tone.pick(0xFFE9D5A5.toInt(), 0xFF362E24.toInt(), 0xFF0A0806.toInt())
    val INK get() = tone.pick(0xFF5C3416.toInt(), 0xFFE8CC96.toInt(), 0xFFDCBA7E.toInt())
    val INK_SOFT get() = tone.pick(0xFF825A32.toInt(), 0xFFC4A674.toInt(), 0xFFAA8E64.toInt())
    val RED get() = tone.pick(0xFFAA1E1E.toInt(), 0xFFE25040.toInt(), 0xFFD64638.toInt())
    const val SEAL_DARK = 0xFF780F0F.toInt()
    const val CREAM = 0xFFFFECD2.toInt()
    val TAN get() = tone.pick(0xFFC8B080.toInt(), 0xFF60503A.toInt(), 0xFF382E22.toInt())
    /** Small print (the file name). */
    val FAINT get() = tone.pick(0xFF967850.toInt(), 0xFFA08862.toInt(), 0xFF826E50.toInt())

    private val vignette = Paint()
    private val stain = Paint()
    private val coast = Ui.paint(Paint.Style.STROKE)
    private val path = Path()

    /** Parchment, a few stains, faint coastlines, darker burnt edges. */
    fun parchment(c: Canvas, w: Float, h: Float, seed: Int) {
        c.drawColor(PARCH)
        val rnd = java.util.Random(seed.toLong())
        for (k in 0 until 4) {
            val x = rnd.nextFloat() * w
            val y = rnd.nextFloat() * h
            val r = (0.12f + rnd.nextFloat() * 0.15f) * max(w, h)
            val sc = tone.pick(0x22A07840, 0x33000000, 0)
            stain.shader = RadialGradient(x, y, r, intArrayOf(sc, sc and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            if (sc != 0) c.drawCircle(x, y, r, stain)
        }
        stain.shader = null
        coast.color = INK.withAlpha(0x40)
        coast.strokeWidth = max(2f, min(w, h) * 0.0028f)
        for (k in 0 until 3) {
            val cx = rnd.nextFloat() * w
            val cy = rnd.nextFloat() * h
            val r = (0.12f + rnd.nextFloat() * 0.12f) * min(w, h)
            path.reset()
            for (i in 0..24) {
                val a = i / 24.0 * Math.PI * 2
                val rr = r * (1f + 0.22f * sin(i * 1.7 + k).toFloat() + 0.1f * cos(i * 3.1).toFloat())
                val x = cx + (rr * cos(a)).toFloat()
                val y = cy + (rr * 0.62f * sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            c.drawPath(path, coast)
        }
        // Burnt edges (brown on parchment, black on the night map; nothing needed on black)
        if (tone != Tone.OLED) {
            val burn = if (tone == Tone.LIGHT) intArrayOf(0x00000000, 0x00000000, 0x5A603C1A, 0xB04A2A10.toInt())
                else intArrayOf(0x00000000, 0x00000000, 0x5A000000, 0xB0000000.toInt())
            vignette.shader = RadialGradient(w / 2, h / 2, max(w, h) * 0.72f, burn, floatArrayOf(0f, 0.5f, 0.82f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, vignette)
        }
    }

    private val fill = Ui.paint()
    private val line = Ui.paint(Paint.Style.STROKE).apply { strokeCap = Paint.Cap.ROUND }

    /** A red X (marks the spot). */
    fun cross(c: Canvas, cx: Float, cy: Float, r: Float) {
        line.color = RED
        line.strokeWidth = r * 0.32f
        c.drawLine(cx - r, cy - r, cx + r, cy + r, line)
        c.drawLine(cx + r, cy - r, cx - r, cy + r, line)
    }

    /** Compass rose: 8 points, a ring, and N on top. */
    fun compass(c: Canvas, cx: Float, cy: Float, r: Float, text: Paint) {
        for (k in 0 until 8) {
            val a = Math.PI / 4 * k - Math.PI / 2
            val len = if (k % 2 == 0) r else r * 0.55f
            path.reset()
            path.moveTo(cx, cy)
            path.lineTo(cx + (r * 0.2f * cos(a - Math.PI / 4)).toFloat(), cy + (r * 0.2f * sin(a - Math.PI / 4)).toFloat())
            path.lineTo(cx + (len * cos(a)).toFloat(), cy + (len * sin(a)).toFloat())
            path.lineTo(cx + (r * 0.2f * cos(a + Math.PI / 4)).toFloat(), cy + (r * 0.2f * sin(a + Math.PI / 4)).toFloat())
            path.close()
            fill.color = if (k % 2 == 0) INK else tone.pick(0x998C5A32.toInt(), 0x99C8AA78.toInt(), 0x99AA8C60.toInt())
            c.drawPath(path, fill)
        }
        line.color = INK
        line.strokeWidth = max(1.5f, r * 0.03f)
        c.drawCircle(cx, cy, r * 0.62f, line)
        text.color = INK
        text.textSize = r * 0.34f
        Ui.textCentered(c, "N", cx, cy - r * 1.22f, text)
    }

    /** A red wax seal with rough edges and [letter] pressed into it. */
    fun seal(c: Canvas, cx: Float, cy: Float, r: Float, letter: String, text: Paint) {
        path.reset()
        val rnd = java.util.Random(5)
        for (i in 0 until 28) {
            val a = i / 28.0 * Math.PI * 2
            val rr = r * (0.93f + rnd.nextFloat() * 0.14f)
            val x = cx + (rr * cos(a)).toFloat()
            val y = cy + (rr * sin(a)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        fill.color = RED
        fill.setShadowLayer(r * 0.12f, r * 0.03f, r * 0.08f, 0x66301008)
        c.drawPath(path, fill)
        fill.clearShadowLayer()
        line.color = SEAL_DARK
        line.strokeWidth = r * 0.07f
        c.drawCircle(cx, cy, r * 0.7f, line)
        text.color = CREAM
        text.textSize = r * 0.8f
        Ui.textCentered(c, letter, cx, cy, text)
    }

    /** The game's logo inked on the map: half way to sepia, a little less color (still its own colors, aged). */
    val aged: ColorMatrixColorFilter by lazy {
        val half = floatArrayOf(
            0.6965f, 0.3845f, 0.0945f, 0f, 0f,
            0.1745f, 0.8430f, 0.0840f, 0f, 0f,
            0.1360f, 0.2670f, 0.5655f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f)
        ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.85f); postConcat(ColorMatrix(half)) })
    }

    /** Old-map coloring for pictures that aren't the selected one (darker on the night map and on black). */
    val sepia: Paint get() = sepias[tone.ordinal]
    private val sepias = arrayOf(
        floatArrayOf(0.36f, 0.70f, 0.17f, 0f, 8f, 0.31f, 0.62f, 0.15f, 0f, 4f, 0.24f, 0.48f, 0.12f, 0f, -6f, 0f, 0f, 0f, 1f, 0f),
        floatArrayOf(0.218f, 0.428f, 0.083f, 0f, 18f, 0.197f, 0.387f, 0.075f, 0f, 12f, 0.152f, 0.299f, 0.058f, 0f, 6f, 0f, 0f, 0f, 1f, 0f),
        floatArrayOf(0.218f, 0.428f, 0.083f, 0f, 0f, 0.188f, 0.368f, 0.072f, 0f, 0f, 0.136f, 0.267f, 0.052f, 0f, 0f, 0f, 0f, 0f, 1f, 0f),
    ).map { Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(it)) } }
}

object MapSkin : Skin() {
    override val hi get() = MapArt.RED
    override val light get() = MapArt.tone == Tone.LIGHT
    override val text get() = MapArt.INK
    override val subText get() = MapArt.INK_SOFT
    private val dash = Ui.paint(Paint.Style.STROKE)

    override fun background(c: Canvas, w: Float, h: Float) = MapArt.parchment(c, w, h, 7)

    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())      // (Free style: 2×1 / 1×2 tiles keep the same borders)
        val rad = min(s * LauncherState.cornerFrac, s * 0.05f)
        c.save()
        clip.reset()
        clip.addRoundRect(r, rad, rad, Path.Direction.CW)
        c.clipPath(clip)
        if (sel) content(c, item, r, mixed, 0xFFDCC594.toInt())
        else {
            val layer = c.saveLayer(r, MapArt.sepia)      // drawn as an old sepia print
            content(c, item, r, mixed, 0xFFDCC594.toInt())
            c.restoreToCount(layer)
        }
        c.restore()
        stroke.color = MapArt.INK
        stroke.strokeWidth = if (sel) s * 0.025f else max(1.5f, s * 0.012f)
        c.drawRoundRect(r, rad, rad, stroke)
        if (sel) {
            // A dashed red line around it, and X marks the spot
            dash.color = if (focused) MapArt.RED else (MapArt.RED and 0x00FFFFFF) or (0x80 shl 24)
            dash.strokeWidth = s * 0.022f
            dash.pathEffect = DashPathEffect(floatArrayOf(s * 0.06f, s * 0.04f), 0f)
            val o = s * 0.06f
            tmp.set(r.left - o, r.top - o, r.right + o, r.bottom + o)
            c.drawRoundRect(tmp, rad + o, rad + o, dash)
            MapArt.cross(c, r.right - s * 0.13f, r.top + s * 0.13f, s * 0.07f)
        }
        favStar(c, item, r.left + s * 0.13f, r.top + s * 0.13f, s * 0.06f, MapArt.PARCH, MapArt.RED)
    }

    /** Ribbon banners with notched ends. */
    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        val n = r.height() * 0.3f
        path.reset()
        path.moveTo(r.left - n * 0.4f, r.top)
        path.lineTo(r.right + n * 0.4f, r.top)
        path.lineTo(r.right - n * 0.4f, r.centerY())
        path.lineTo(r.right + n * 0.4f, r.bottom)
        path.lineTo(r.left - n * 0.4f, r.bottom)
        path.lineTo(r.left + n * 0.4f, r.centerY())
        path.close()
        p.color = when { pressed -> darker(if (active) MapArt.RED else MapArt.TAN, 0.85f); active -> MapArt.RED; else -> MapArt.TAN }
        c.drawPath(path, p)
    }

    override fun chipText(active: Boolean, index: Int) = if (active) MapArt.CREAM else MapArt.INK

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        p.color = when {
            on -> MapArt.RED
            pressed -> MapArt.tone.pick(0xFFDCC594.toInt(), 0xFF5A4E3C.toInt(), 0xFF2C261C.toInt())
            else -> MapArt.tone.pick(0xFFF2E4BE.toInt(), 0xFF483E30.toInt(), 0xFF1C1812.toInt())
        }
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
        stroke.color = MapArt.INK
        stroke.strokeWidth = max(1.5f, r.width() * 0.035f)
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, stroke)
    }

    override fun spotInk(on: Boolean) = if (on) MapArt.CREAM else MapArt.INK
}

/**
 * Treasure map top screen:
 *   left: a compass rose, the name in old ink, "~ the PlayStation 2 isles · NetherSX2 bay ~", the voyage (play time)
 *   right: the game's picture framed on the map; a red dotted route runs to an X on it
 *   bottom right: a red wax seal with A – "Set sail" (Launch)
 */
class MapTop(view: View) : TopPainter(view) {
    private val serifBold = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Skins.serifBold }
    private val serif = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Skins.serif }
    private val italic = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Skins.serifItalic }
    private val p = Ui.paint()
    private val line = Ui.paint(Paint.Style.STROKE)
    private val route = Ui.paint(Paint.Style.STROKE).apply { strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private val r = RectF()
    private val logoBox = RectF()
    private val body = RectF()

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        backdrop(c, w, h, 0) {
            MapArt.parchment(it, w, h, 3)
            MapArt.compass(it, w * 0.11f, h * 0.29f, h * 0.085f, serifBold)
        }
        pressRect.setEmpty()
        val item = st.selectedItem()
        if (item == null) {
            serifBold.color = MapArt.INK; serifBold.textSize = h * 0.065f
            Ui.textCentered(c, empty.first, w / 2, h * 0.47f, serifBold)
            italic.color = MapArt.INK_SOFT; italic.textSize = h * 0.032f
            Ui.textCentered(c, Ui.ellipsize(empty.second, italic, w * 0.7f), w / 2, h * 0.57f, italic)
            return
        }
        val a = appear
        val launch = launching(item)

        // ---- the picture, framed like a drawing on the map
        r.set(w * 0.53f, h * 0.16f, w * 0.93f, h * 0.66f)
        val bmp = picture(item)
        c.save()
        c.clipRect(r)
        if (bmp != null) framed(c, item, bmp, r) else tileLook(c, item, r, 0xFFDCC594.toInt())
        p.color = MapArt.PARCH.withAlpha(0x38)            // a little of the parchment shows through
        c.drawRect(r, p)
        c.restore()
        line.color = MapArt.INK
        line.strokeWidth = max(2f, h * 0.004f)
        c.drawRect(r, line)
        line.strokeWidth = max(1f, h * 0.0015f)
        c.drawRect(r.left - h * 0.012f, r.top - h * 0.012f, r.right + h * 0.012f, r.bottom + h * 0.012f, line)

        // ---- the route to the X
        val xx = r.left + r.width() * 0.12f
        val xy = r.bottom - r.height() * 0.14f
        path.reset()
        path.moveTo(w * 0.05f, h * 0.83f)
        path.cubicTo(w * 0.16f, h * 0.74f, w * 0.26f, h * 0.9f, w * 0.36f, h * 0.82f)
        path.cubicTo(w * 0.45f, h * 0.75f, w * 0.5f, h * 0.84f, xx, xy)
        route.color = MapArt.RED
        route.strokeWidth = h * 0.007f
        val dashLen = h * 0.022f
        // While setting sail the dashes march along the route
        val phase = if (launch) -((now() - st.launchStart) * h * 0.00012f) else 0f
        route.pathEffect = DashPathEffect(floatArrayOf(dashLen, dashLen * 0.8f), phase)
        c.drawPath(path, route)
        MapArt.cross(c, xx, xy, h * 0.03f)

        // ---- left: the name and the voyage
        val tx = w * 0.06f
        val maxW = w * 0.42f
        serifBold.color = alpha(MapArt.INK, a)
        serifBold.textSize = h * 0.058f
        var y = h * 0.5f
        val logo = Logos.of(item)
        when {
            // The game's logo instead of its name (Settings: Inked or Scroll); the lines under a scroll go under it
            logo != null && st.mapLogo == 1 -> y = scroll(c, logo, tx, maxW, h, a) - serifBold.textSize * 1.15f - h * 0.005f
            logo != null -> {
                // Inked on the map: aged, a thin ink line round it, a little tilted (clear of the compass above)
                val (lw, lh) = Logos.fit(logo, maxW, h * 0.15f)
                val bottom = y + h * 0.025f
                logoBox.set(tx, bottom - lh, tx + lw, bottom)
                c.save()
                c.rotate(-1.5f, logoBox.centerX(), logoBox.centerY())
                Logos.draw(c, logo, logoBox, (255 * a).toInt(), edges = listOf(MapArt.INK to h * 0.003f), filter = MapArt.aged)
                c.restore()
            }
            else -> fullName(c, item.title, serifBold, tx, y, maxW)      // always in full: smaller, or two lines
        }
        y += serifBold.textSize * 1.15f
        y += h * 0.005f
        italic.textSize = h * 0.032f
        italic.color = alpha(MapArt.INK_SOFT, a)
        val emu = emulator(item)
        val isles = when (item) {
            is GameItem -> if (item.game.isApp) "~ the ${item.game.appKind} isles ~" else "~ the ${systemName(item)} isles" + (if (!emu.isNullOrEmpty()) " · $emu bay ~" else " ~")
            is FolderItem -> "~ the ${item.sys.name} isles: ${counted(item.count, "island")} ~"
            is AppItem -> "~ an app ~"
        }
        Ui.textLeft(c, Ui.ellipsize(isles, italic, maxW), tx, y, italic)
        y += h * 0.052f
        serif.textSize = h * 0.032f
        serif.color = alpha(MapArt.INK, a)
        Ui.textLeft(c, Ui.ellipsize(voyage(item), serif, maxW), tx, y, serif)
        if (emu == null) {
            y += h * 0.048f
            italic.color = alpha(MapArt.RED, a)
            Ui.textLeft(c, Ui.ellipsize("No emulator to sail with – press Y → Emulator", italic, maxW), tx, y, italic)
        }
        fileLine(item)?.let {
            y += h * 0.045f
            serif.textSize = h * 0.025f
            serif.color = alpha(MapArt.FAINT, a)
            Ui.textLeft(c, Ui.ellipsize(it, serif, maxW), tx, y, serif)
        }

        // ---- the wax seal: Set sail
        val sr = h * 0.072f
        val scx = w * 0.9f
        val scy = h * 0.79f
        italic.textSize = h * 0.046f
        val label = when { launch -> "Setting sail…"; item is GameItem -> "Set sail"; else -> "Open" }
        val lw = italic.measureText("Setting sail…")
        pressRect.set(scx - sr - h * 0.03f - lw, scy - sr, scx + sr, scy + sr)
        c.save()
        val k = when { launch -> 1f + 0.06f * pulse(); pressed -> 0.92f; else -> 1f }
        c.scale(k, k, scx, scy)
        MapArt.seal(c, scx, scy, sr, "A", serifBold)
        c.restore()
        italic.color = if (launch) alpha(MapArt.RED, pulse()) else MapArt.INK
        Ui.textLeft(c, label, scx - sr - h * 0.03f - italic.measureText(label), scy, italic)
        if (st.isFavorite(item)) {
            p.color = MapArt.RED
            Ui.star(path, scx, scy - sr * 1.55f, h * 0.022f)
            c.drawPath(path, p)
        }
        if (launch) view.postInvalidateOnAnimation()
    }

    /**
     * The logo in full color on a paper scroll with rolled ends (an old map's title), where the name goes. Its shadow
     * is a plain offset copy (no blur). Returns where the line under it goes.
     */
    private fun scroll(c: Canvas, logo: android.graphics.Bitmap, tx: Float, maxW: Float, h: Float, a: Float): Float {
        val padX = h * 0.07f
        val padY = h * 0.02f
        val rollW = h * 0.033f
        val over = h * 0.013f
        val (lw, lh) = Logos.fit(logo, maxW - padX * 2 - rollW, h * 0.13f)
        val bw = lw + padX * 2
        val bh = lh + padY * 2
        val left = tx + rollW * 0.5f
        val top = h * 0.47f - bh / 2
        body.set(left, top, left + bw, top + bh)
        val tone = MapArt.tone
        val faded = a < 1f
        if (faded) c.saveLayerAlpha(left - rollW, top - over, left + bw + rollW + h * 0.01f, top + bh + over + h * 0.01f, (255 * a).toInt())
        val sx = h * 0.0056f
        val sy = h * 0.0074f
        fun rolls(dx: Float, dy: Float, fill: Int, edge: Boolean) {
            for (rx in floatArrayOf(left - rollW * 0.78f, left + bw - rollW * 0.22f)) {
                r.set(rx + dx, top - over + dy, rx + rollW + dx, top + bh + over + dy)
                p.color = fill
                c.drawRoundRect(r, rollW / 2, rollW / 2, p)
                if (edge) {
                    c.drawRoundRect(r, rollW / 2, rollW / 2, line)
                    c.drawLine(r.centerX(), r.top + over * 0.5f, r.centerX(), r.bottom - over * 0.5f, line)
                }
            }
        }
        // Its shadow on the map
        val shade = tone.pick(0x405C3416, 0x59000000, 0x59000000)
        p.color = shade
        c.drawRect(body.left + sx, body.top + sy, body.right + sx, body.bottom + sy, p)
        rolls(sx, sy, shade, edge = false)
        // The paper, a couple of old creases, the rolled ends
        line.color = MapArt.INK
        line.strokeWidth = max(1.5f, h * 0.0028f)
        val paper = tone.pick(0xFFF4E7C3.toInt(), 0xFF4A3F31.toInt(), 0xFF1E1913.toInt())
        p.color = paper
        c.drawRect(body, p)
        c.drawRect(body, line)
        line.color = MapArt.TAN
        c.drawLine(body.left + bw * 0.1f, body.bottom - bh * 0.12f, body.left + bw * 0.28f, body.bottom - bh * 0.12f, line)
        c.drawLine(body.right - bw * 0.28f, body.top + bh * 0.1f, body.right - bw * 0.1f, body.top + bh * 0.1f, line)
        line.color = MapArt.INK
        rolls(0f, 0f, tone.pick(0xFFDCC48E.toInt(), 0xFF5E5040.toInt(), 0xFF2E261D.toInt()), edge = true)
        logoBox.set(left + padX, top + padY, left + padX + lw, top + padY + lh)
        Logos.draw(c, logo, logoBox, edges = Logos.edgeOn(logo, paper, h * 0.0025f))
        if (faded) c.restore()
        return top + bh + over + h * 0.04f
    }

    private fun voyage(item: Item): String = when (item) {
        is GameItem -> {
            val total = PlayTime.total(item.key)
            val last = PlayTime.last(item.key)
            val n = PlayTime.count(item.key)
            if (total <= 0L) "Uncharted – no voyage yet"
            else listOfNotNull(
                "Voyage logged: " + PlayTime.inText(total),
                if (n > 0) "$n trip${if (n == 1) "" else "s"}" else null,
                if (last > 0L) "last " + PlayTime.lastText(last) else null,
            ).joinToString("  ·  ")
        }
        is FolderItem -> "Open the chart to pick an island"
        is AppItem -> item.app.label
    }
}
