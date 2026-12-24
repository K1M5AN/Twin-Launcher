package com.twin.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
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
 * "Galaxy": deep space with stars and soft nebulas. On the top screen the selected game is a big
 * planet with a ring (its art wrapped on it), and the next games are small moons on its orbit.
 * On the bottom screen every game is a planet; the selected one gets the ring.
 */
object Space {
    // Its own look is dark (night sky); Light = a pale dawn sky, OLED = black with only the stars
    val tone get() = LauncherState.toneFor(Tone.DARK)
    val BG get() = tone.pick(0xFFECE6FA.toInt(), 0xFF06040F.toInt(), 0xFF000000.toInt())
    val LAVENDER get() = tone.pick(0xFF6E50C8.toInt(), 0xFFC8B4FF.toInt(), 0xFFC8B4FF.toInt())
    /** Text and lines (white at night, deep indigo at dawn). */
    val INK get() = tone.pick(0xFF2C1E60.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt())
    val SUB get() = tone.pick(0xFF463C6E.toInt(), 0xE6FFFFFF.toInt(), 0xE6FFFFFF.toInt())
    val FAINT get() = tone.pick(0xFF8278A0.toInt(), 0x8CFFFFFF.toInt(), 0x8CFFFFFF.toInt())
    private val stars = arrayOf(Skins.scatter(260, 11), Skins.scatter(90, 12), Skins.scatter(28, 13))
    private val starPaint = Ui.paint(Paint.Style.STROKE).apply { strokeCap = Paint.Cap.ROUND }
    private val neb = Paint()
    private var pts = FloatArray(0)

    /** Background: black-violet, three nebulas (one in the selected game's system color), stars. */
    fun draw(c: Canvas, w: Float, h: Float, tint: Int) {
        c.drawColor(BG)
        val big = max(w, h)
        when (tone) {
            Tone.LIGHT -> {      // dawn: pink and blue haze
                nebula(c, w * 0.22f, h * 0.28f, big * 0.42f, 0x96FFC8E1.toInt())
                nebula(c, w * 0.82f, h * 0.78f, big * 0.38f, 0x96B9D2FF.toInt())
                nebula(c, w * 0.62f, h * 0.12f, big * 0.3f, tint.withAlpha(0x28))
            }
            Tone.DARK -> {
                nebula(c, w * 0.22f, h * 0.28f, big * 0.42f, 0x5A46207A)
                nebula(c, w * 0.82f, h * 0.78f, big * 0.38f, 0x4A1E3C8C)
                nebula(c, w * 0.62f, h * 0.12f, big * 0.3f, tint.withAlpha(0x38))
            }
            Tone.OLED -> {}      // only the stars on black
        }
        val unit = min(w, h) / 1080f
        for ((k, s) in stars.withIndex()) {
            if (pts.size < s.size) pts = FloatArray(s.size)
            for (i in s.indices step 2) { pts[i] = s[i] * w; pts[i + 1] = s[i + 1] * h }
            starPaint.strokeWidth = floatArrayOf(2.2f, 3.6f, 5.4f)[k] * unit
            val star = if (tone == Tone.LIGHT) 0xFFAA96D7.toInt() else 0xFFFFFFFF.toInt()
            starPaint.color = star.withAlpha(intArrayOf(0x99, 0xCC, 0xFF)[k])
            c.drawPoints(pts, 0, s.size, starPaint)
        }
    }

    private fun nebula(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        neb.shader = RadialGradient(x, y, r, intArrayOf(color, color and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, neb)
        neb.shader = null
    }

    private val clip = Path()
    private val shade = Paint()
    private val ring = Ui.paint(Paint.Style.STROKE)
    private val rim = Ui.paint(Paint.Style.STROKE)
    private val box = RectF()

    /**
     * A planet: [paint] draws its surface into the square around it, then light from the top left,
     * a thin glowing rim, and (if [ringColor] != 0) a tilted ring passing behind and in front.
     */
    fun planet(c: Canvas, cx: Float, cy: Float, r: Float, ringColor: Int, ringSize: Float = 1.85f, paint: (RectF) -> Unit) {
        val tilt = -14f
        val rw = r * ringSize
        val rh = r * 0.42f
        ring.strokeWidth = max(2f, r * 0.07f)
        if (ringColor != 0) {
            ring.color = ringColor
            c.save(); c.rotate(tilt, cx, cy)
            box.set(cx - rw, cy - rh, cx + rw, cy + rh)
            c.drawArc(box, 180f, 180f, false, ring)          // back half, behind the planet
            c.restore()
        }
        c.save()
        clip.reset()
        clip.addCircle(cx, cy, r, Path.Direction.CW)
        c.clipPath(clip)
        box.set(cx - r, cy - r, cx + r, cy + r)
        paint(box)
        shade.shader = RadialGradient(cx - r * 0.35f, cy - r * 0.35f, r * 1.55f,
            intArrayOf(0x00000000, 0x14000008, 0xD6000008.toInt()), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, shade)
        shade.shader = null
        c.restore()
        rim.color = if (tone == Tone.LIGHT) 0x8C6E5ABE.toInt() else 0x55C8B4FF
        rim.strokeWidth = max(1.5f, r * 0.03f)
        c.drawCircle(cx, cy, r, rim)
        if (ringColor != 0) {
            c.save(); c.rotate(tilt, cx, cy)
            box.set(cx - rw, cy - rh, cx + rw, cy + rh)
            c.drawArc(box, 0f, 180f, false, ring)            // front half
            c.restore()
        }
    }
}

object GalaxySkin : Skin() {
    override val hi get() = Space.LAVENDER
    override val light get() = Space.tone == Tone.LIGHT
    override val text get() = Space.INK
    override val subText get() = Space.FAINT

    override fun background(c: Canvas, w: Float, h: Float) = Space.draw(c, w, h, bgKey())

    // One nebula takes the selected game's system color
    override val bgFollowsSelection = true
    override fun bgKey(): Int {
        val item = LauncherState.selectedItem()
        return (item as? GameItem)?.system?.color ?: (item as? FolderItem)?.sys?.color ?: 0xFF4A3AA0.toInt()
    }

    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        if (r.width() > r.height() * 1.2f || r.height() > r.width() * 1.2f) { card(c, item, r, sel, focused, mixed); return }
        val pr = r.width() * if (sel) 0.4f else 0.43f
        val ringC = if (!sel) 0 else if (focused) hi else (hi and 0x00FFFFFF) or (0x66 shl 24)
        if (sel && focused) {
            stroke.color = Space.LAVENDER.withAlpha(0x33)
            stroke.strokeWidth = pr * 0.16f
            c.drawCircle(r.centerX(), r.centerY(), pr * 1.1f, stroke)
        }
        Space.planet(c, r.centerX(), r.centerY(), pr, ringC, 1.5f) { box -> content(c, item, box, mixed, 0xFF2A2350.toInt()) }
        favStar(c, item, r.centerX() + pr * 0.75f, r.centerY() - pr * 0.75f, pr * 0.15f,
            if (light) 0xFFFAF8FF.toInt() else 0xFF140F2A.toInt(), hi)
    }

    /** Free style 2×1 / 1×2: the picture on a glass card with a lavender edge (a planet is round). */
    private fun card(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean) {
        val s = min(r.width(), r.height())
        val rad = max(s * 0.08f, min(s * LauncherState.cornerFrac, s * 0.3f))
        if (sel && focused) {
            stroke.color = Space.LAVENDER.withAlpha(0x33)
            stroke.strokeWidth = s * 0.08f
            val o = s * 0.07f
            c.drawRoundRect(r.left - o, r.top - o, r.right + o, r.bottom + o, rad + o, rad + o, stroke)
        }
        c.save()
        clip.reset()
        clip.addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW)
        c.clipPath(clip)
        content(c, item, r, mixed, 0xFF2A2350.toInt())
        c.restore()
        stroke.color = if (sel) (if (focused) hi else (hi and 0x00FFFFFF) or (0x66 shl 24)) else Space.LAVENDER.withAlpha(0x59)
        stroke.strokeWidth = if (sel) s * 0.035f else max(1.5f, s * 0.012f)
        c.drawRoundRect(r, rad, rad, stroke)
        favStar(c, item, r.right - s * 0.13f, r.top + s * 0.13f, s * 0.065f,
            if (light) 0xFFFAF8FF.toInt() else 0xFF140F2A.toInt(), hi)
    }

    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        val rad = r.height() / 2
        p.color = Space.INK.withAlpha(when { pressed -> 0x55; active -> 0x3D; else -> 0x0F })
        c.drawRoundRect(r, rad, rad, p)
        stroke.color = if (active) hi else Space.INK.withAlpha(0x8C)
        stroke.strokeWidth = max(2f, r.height() * 0.04f)
        c.drawRoundRect(r, rad, rad, stroke)
    }

    override fun chipText(active: Boolean, index: Int) = Space.INK

    override fun shelf(c: Canvas, r: RectF) {
        p.color = Space.INK.withAlpha(0x14)
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
    }

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        p.color = when {
            on -> hi
            pressed -> Space.tone.pick(0xFFE6E0F8.toInt(), 0xFF2E2858.toInt(), 0xFF1E1A34.toInt())
            else -> Space.tone.pick(0xFFFAF8FF.toInt(), 0xFF15122C.toInt(), 0xFF0A0A0C.toInt())
        }
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
        stroke.color = Space.INK.withAlpha(0x66)
        stroke.strokeWidth = max(1.5f, r.width() * 0.03f)
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, stroke)
    }
}

/**
 * Galaxy top screen:
 *   left: the name, "PLANET PS2 · ORBIT NETHERSX2", time in orbit (play time), and (A) Land
 *   right: the game as a big ringed planet, the next two games as moons on its orbit.
 */
class GalaxyTop(view: View) : TopPainter(view) {
    private val title = Ui.textPaint(bold = true)
    private val body = Ui.textPaint(bold = false)
    private val mono = Board.monoPaint()
    private val p = Ui.paint()
    private val line = Ui.paint(Paint.Style.STROKE)
    private val path = Path()
    private val r = RectF()
    private val logoBox = RectF()

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        val list = st.visible
        val item = st.selectedItem()                 // (a selected widget's game too)
        val sel = st.selectedIndex()                 // the moons: the games after it in the list
        val tint = (item as? GameItem)?.system?.color ?: (item as? FolderItem)?.sys?.color ?: 0xFF4A3AA0.toInt()
        backdrop(c, w, h, tint) { Space.draw(it, w, h, tint) }
        pressRect.setEmpty()
        if (item == null) {
            title.color = Space.INK; title.textSize = h * 0.07f
            Ui.textCentered(c, empty.first, w / 2, h * 0.45f, title)
            body.color = Space.SUB; body.textSize = h * 0.035f
            Ui.textCentered(c, empty.second, w / 2, h * 0.56f, body)
            return
        }

        // ---- orbit, moons, planet
        val pcx = w * 0.7f
        val pcy = h * 0.5f
        val pr = h * 0.25f * (0.92f + 0.08f * appear)
        line.color = Space.tone.pick(0xFFB4AAD7.toInt(), 0x2EFFFFFF, 0x2EFFFFFF)
        line.strokeWidth = max(1.5f, h * 0.002f)
        r.set(pcx - w * 0.26f, pcy - h * 0.34f, pcx + w * 0.26f, pcy + h * 0.34f)
        c.drawOval(r, line)
        // The next two games: moons on the orbit, both clear of the text on the left
        for ((k, ang) in floatArrayOf(300f, 125f).withIndex()) {
            val moon = list.getOrNull(sel + 1 + k)?.takeIf { it.key != item.key } ?: continue
            val a = Math.toRadians(ang.toDouble())
            val mx = pcx + (w * 0.26f * cos(a)).toFloat()
            val my = pcy + (h * 0.34f * sin(a)).toFloat()
            val mr = h * if (k == 0) 0.05f else 0.04f
            Space.planet(c, mx, my, mr, 0) { box -> surface(c, moon, box, big = false) }
        }
        val launch = launching(item)
        val ringC = if (launch) alpha(Space.LAVENDER, pulse()) else Space.tone.pick(0xDC6E50C8.toInt(), 0xD9DCD0FF.toInt(), 0xD9DCD0FF.toInt())
        Space.planet(c, pcx, pcy, pr, ringC) { box -> surface(c, item, box) }

        // ---- text, left
        val a = appear
        val slide = (1f - a) * h * 0.02f
        val tx = w * 0.06f
        val maxW = w * 0.36f
        title.color = alpha(Space.INK, a)
        title.textSize = h * 0.062f
        var y = h * 0.4f + slide
        val logo = Logos.of(item)
        if (logo != null) {
            // The game's logo instead of its name (the dawn sky: a thin dark edge, so a white one still shows)
            val (lw, lh) = Logos.fit(logo, maxW, h * 0.2f)
            val bottom = y + h * 0.045f
            logoBox.set(tx, bottom - lh, tx + lw, bottom)
            Logos.draw(c, logo, logoBox, (255 * a).toInt(),
                edges = if (Space.tone == Tone.LIGHT) listOf(0xFF2C1E60.toInt() to h * 0.003f) else Logos.edgeOn(logo, Space.BG, h * 0.003f))
        } else {
            if (Space.tone != Tone.LIGHT) title.setShadowLayer(h * 0.012f, 0f, 0f, 0xAA000000.toInt())
            fullName(c, item.title, title, tx, y, maxW)          // always in full: smaller, or two lines
            title.clearShadowLayer()
        }
        y += title.textSize * 1.15f

        y += h * 0.01f
        mono.textSize = h * 0.03f
        val emu = emulator(item)
        val sys = when (item) {
            is GameItem -> if (item.game.isApp) item.game.appKind.uppercase() else item.system?.short ?: "?"
            is FolderItem -> item.sys.short
            is AppItem -> "APP"
        }.uppercase()
        mono.color = alpha(Space.LAVENDER, a)
        val orbit = when {
            emu == null -> "NO EMULATOR – PRESS Y"
            emu.isEmpty() -> ""
            else -> "  ·  ORBIT " + emu.uppercase()
        }
        val planetLine = "PLANET $sys"
        Ui.textLeft(c, Ui.ellipsize(planetLine, mono, maxW), tx, y, mono)
        if (orbit.isNotEmpty()) {
            val ox = tx + mono.measureText(planetLine) + if (emu == null) h * 0.02f else 0f
            mono.color = alpha(if (emu == null) Space.tone.pick(0xFFD84030.toInt(), 0xFFFF8A80.toInt(), 0xFFFF8A80.toInt()) else Space.LAVENDER, a)
            Ui.textLeft(c, Ui.ellipsize(orbit, mono, tx + maxW - ox), ox, y, mono)
        }
        y += h * 0.058f
        body.textSize = h * 0.034f
        body.color = alpha(Space.SUB, a)
        Ui.textLeft(c, Ui.ellipsize(orbitText(item), body, maxW), tx, y, body)
        fileLine(item)?.let {
            y += h * 0.05f
            body.textSize = h * 0.028f
            body.color = alpha(Space.FAINT, a)
            Ui.textLeft(c, Ui.ellipsize(it, body, maxW), tx, y, body)
        }

        // ---- (A) Land
        val bh = h * 0.09f
        val by = y + h * 0.075f
        val label = when {
            launch -> "Landing…"
            item is GameItem -> "Land"
            else -> "Open"
        }
        title.textSize = bh * 0.4f
        val bw = bh * 1.25f + title.measureText("Landing…") + bh * 0.45f
        pressRect.set(tx, by, tx + bw, by + bh)
        c.save()
        if (pressed && !launch) c.scale(0.94f, 0.94f, pressRect.centerX(), pressRect.centerY())
        val rad = bh / 2
        p.color = if (launch) alpha(Space.LAVENDER, 0.35f * pulse()) else Space.INK.withAlpha(0x1F)
        c.drawRoundRect(pressRect, rad, rad, p)
        line.color = if (launch) Space.LAVENDER else Space.INK
        line.strokeWidth = max(2f, bh * 0.045f)
        c.drawRoundRect(pressRect, rad, rad, line)
        p.color = Space.INK
        c.drawCircle(tx + bh * 0.55f, by + bh / 2, bh * 0.29f, p)
        title.color = if (Space.tone == Tone.LIGHT) 0xFFFFFFFF.toInt() else 0xFF2A2350.toInt()
        title.textSize = bh * 0.32f
        Ui.textCentered(c, "A", tx + bh * 0.55f, by + bh / 2, title)
        title.color = Space.INK
        title.textSize = bh * 0.4f
        Ui.textLeft(c, label, tx + bh * 1.05f, by + bh / 2, title)
        c.restore()
        if (st.isFavorite(item)) {
            p.color = Space.LAVENDER
            Ui.star(path, pressRect.right + bh * 0.55f, by + bh / 2, bh * 0.28f)
            c.drawPath(path, p)
        }
        if (launch) view.postInvalidateOnAnimation()
    }

    private fun orbitText(item: Item): String = when (item) {
        is GameItem -> {
            val total = PlayTime.total(item.key)
            val last = PlayTime.last(item.key)
            if (total <= 0L) "Never visited – first landing"
            else PlayTime.totalText(total) + " in orbit" + if (last > 0L) "  ·  last visit " + PlayTime.lastText(last) else ""
        }
        is FolderItem -> "${item.count} world${if (item.count == 1) "" else "s"} in this system"
        is AppItem -> "An app – open it from orbit"
    }

    /** What's painted on a planet: the game's picture, else its tile look. */
    /** The planet's picture: the game's square art, so all of it fits (small moons use the grid's tile picture). */
    private fun surface(c: Canvas, item: Item, box: RectF, big: Boolean = true) {
        val bmp: Bitmap? = if (big) squarePicture(item) else (item as? GameItem)?.game?.let { Art.tile(it) }
        if (bmp != null) { if (big) framed(c, item, bmp, box) else crop(c, bmp, box) } else tileLook(c, item, box, 0xFF2A2350.toInt())
    }
}
