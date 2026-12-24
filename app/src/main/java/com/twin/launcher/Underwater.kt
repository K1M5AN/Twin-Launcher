package com.twin.launcher

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * "Underwater": deep blue water with light rays from the surface, bubbles and seaweed.
 * The top screen shows the game through a brass porthole; on the bottom screen the
 * selected game turns into a porthole too.
 */
object Ocean {
    // Its own look is the deep sea; Light = a bright lagoon with sand, OLED = the black deep
    val tone get() = LauncherState.toneFor(Tone.DARK)
    val TOP get() = tone.pick(0xFFC4F2F6.toInt(), 0xFF0E568C.toInt(), 0xFF00101C.toInt())
    val DEEP get() = tone.pick(0xFF46B4CD.toInt(), 0xFF04122E.toInt(), 0xFF000000.toInt())
    const val BRASS = 0xFFBA9248.toInt()
    const val BRASS_DARK = 0xFF785A28.toInt()
    val AQUA get() = tone.pick(0xFF0B6E99.toInt(), 0xFF8CE1FF.toInt(), 0xFF8CE1FF.toInt())
    /** Bubbles' rings. */
    val BUB get() = tone.pick(0xFFFFFFFF.toInt(), 0xFFC8EBFA.toInt(), 0xFF6EBEDC.toInt())
    /** Text: names, the line under them, the rest, the file name. */
    val INK get() = tone.pick(0xFF083454.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt())
    val FOAM get() = tone.pick(0xFF146482.toInt(), 0xFFC8EBFA.toInt(), 0xFFC8EBFA.toInt())
    val BODY get() = tone.pick(0xFF144060.toInt(), 0xE6FFFFFF.toInt(), 0xE6FFFFFF.toInt())
    val FAINT get() = tone.pick(0xFF3C7896.toInt(), 0x99C8EBFA.toInt(), 0x99C8EBFA.toInt())

    private val bg = Paint()
    private val ray = Paint()
    private val ring = Ui.paint(Paint.Style.STROKE)
    private val fill = Ui.paint()
    private val weed = Ui.paint(Paint.Style.STROKE).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val box = RectF()
    private val bubbles = Skins.scatter(26, 21)

    /** Water, rays, a few still bubbles; seaweed along the bottom if [weeds]. */
    fun draw(c: Canvas, w: Float, h: Float, weeds: Boolean) {
        bg.shader = LinearGradient(0f, 0f, 0f, h, TOP, DEEP, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, bg)
        // Sun rays (brighter in the lagoon, none in the black deep)
        val rayA = when (tone) { Tone.LIGHT -> 0x4AFFFFFF; Tone.DARK -> 0x2EDCF5FF; Tone.OLED -> 0 }
        ray.shader = LinearGradient(0f, 0f, 0f, h * 0.9f, rayA, rayA and 0x00FFFFFF, Shader.TileMode.CLAMP)
        for (k in 0 until (if (rayA == 0) 0 else 5)) {
            val x = w * (0.08f + k * 0.21f)
            path.reset()
            path.moveTo(x - w * 0.015f, 0f)
            path.lineTo(x + w * 0.03f, 0f)
            path.lineTo(x + w * (0.13f - k * 0.02f), h)
            path.lineTo(x + w * (0.06f - k * 0.02f), h)
            path.close()
            c.drawPath(path, ray)
        }
        ray.shader = null
        val unit = min(w, h) / 1080f
        for (i in bubbles.indices step 2) bubble(c, bubbles[i] * w, bubbles[i + 1] * h, (4f + (i % 7) * 2.2f) * unit, 0.55f)
        if (weeds) seaweed(c, w, h)
    }

    fun bubble(c: Canvas, x: Float, y: Float, r: Float, a: Float) {
        ring.color = BUB.withAlpha((150 * a).toInt())
        ring.strokeWidth = max(1.2f, r * 0.18f)
        c.drawCircle(x, y, r, ring)
        fill.color = (0xFFFFFF) or ((120 * a).toInt() shl 24)
        c.drawCircle(x - r * 0.35f, y - r * 0.35f, r * 0.25f, fill)
    }

    private fun seaweed(c: Canvas, w: Float, h: Float) {
        val unit = min(w, h) / 1080f
        for (k in 0 until 16) {
            val x = w * ((k * 0.37f + 0.05f) % 1f)
            val tall = h * (0.12f + (k % 5) * 0.045f)
            path.reset()
            path.moveTo(x, h)
            var y = h
            var i = 0
            while (y > h - tall) { y -= h * 0.02f; i++; path.lineTo(x + 14f * unit * sin(i / 2.2f + k), y) }
            weed.color = if (k % 2 == 0) tone.pick(0xFF28966E.toInt(), 0xFF0A3C32.toInt(), 0xFF04221C.toInt())
                else tone.pick(0xFF1E7D5F.toInt(), 0xFF0E4A3C.toInt(), 0xFF062A22.toInt())
            weed.strokeWidth = (10f + (k % 3) * 4f) * unit
            c.drawPath(path, weed)
        }
        fill.color = tone.pick(0xFFEEDAAA.toInt(), 0xFF14282A.toInt(), 0xFF000000.toInt())    // sand / sea floor
        c.drawRect(0f, h - h * 0.025f, w, h, fill)
    }

    private val clip = Path()

    /**
     * A brass porthole of radius [r]: thick ring, bolts, the picture behind the glass with a blue tint,
     * and a shine on the glass. [paint] draws the picture into the square behind it.
     */
    fun porthole(c: Canvas, cx: Float, cy: Float, r: Float, glowA: Float, paint: (RectF) -> Unit) {
        val band = r * 0.17f
        if (glowA > 0f) {
            ring.color = (AQUA and 0x00FFFFFF) or ((110 * glowA).toInt() shl 24)
            ring.strokeWidth = band * 0.9f
            c.drawCircle(cx, cy, r + band * 1.5f, ring)
        }
        c.save()
        clip.reset()
        clip.addCircle(cx, cy, r, Path.Direction.CW)
        c.clipPath(clip)
        box.set(cx - r, cy - r, cx + r, cy + r)
        paint(box)
        fill.color = 0x2E1E64A0
        c.drawCircle(cx, cy, r, fill)
        c.restore()
        ring.color = BRASS
        ring.strokeWidth = band
        c.drawCircle(cx, cy, r + band / 2, ring)
        ring.color = BRASS_DARK
        ring.strokeWidth = max(1.5f, band * 0.12f)
        c.drawCircle(cx, cy, r + band, ring)
        c.drawCircle(cx, cy, r, ring)
        fill.color = BRASS_DARK
        for (k in 0 until 10) {
            val a = Math.toRadians(k * 36.0 + 18.0)
            c.drawCircle(cx + ((r + band / 2) * cos(a)).toFloat(), cy + ((r + band / 2) * sin(a)).toFloat(), band * 0.17f, fill)
        }
        ring.color = 0x66FFFFFF
        ring.strokeWidth = r * 0.05f
        box.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f)
        c.drawArc(box, 200f, 50f, false, ring)
    }
}

object SeaSkin : Skin() {
    override val hi get() = Ocean.AQUA
    override val light get() = Ocean.tone == Tone.LIGHT
    override val text get() = Ocean.INK
    override val subText get() = Ocean.FAINT

    override fun background(c: Canvas, w: Float, h: Float) = Ocean.draw(c, w, h, weeds = false)

    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())
        val square = r.width() < r.height() * 1.2f && r.height() < r.width() * 1.2f
        if (sel && square) {
            val pr = r.width() * 0.4f
            Ocean.porthole(c, r.centerX(), r.centerY(), pr, if (focused) 1f else 0f) { box -> content(c, item, box, mixed, 0xFF1C5A82.toInt()) }
            favStar(c, item, r.centerX() + pr * 0.95f, r.centerY() - pr * 0.95f, pr * 0.14f, Ocean.DEEP, Ocean.BRASS)
            return
        }
        val rad = s * LauncherState.cornerFrac
        c.save()
        clip.reset()
        clip.addRoundRect(r, rad, rad, Path.Direction.CW)
        c.clipPath(clip)
        content(c, item, r, mixed, 0xFF1C5A82.toInt())
        if (!sel) {
            p.color = Ocean.tone.pick(0x4D96DCEB, 0x4D145A8C, 0x4D001E32)     // seen through the water
            c.drawRect(r, p)
        }
        c.restore()
        if (sel) {
            // A wide / tall tile can't sit in a round porthole: a brass frame instead
            stroke.color = if (focused) Ocean.BRASS else Ocean.BRASS.withAlpha(0x80)
            stroke.strokeWidth = s * 0.06f
            val o = s * 0.03f
            c.drawRoundRect(r.left - o, r.top - o, r.right + o, r.bottom + o, rad + o, rad + o, stroke)
        } else {
            stroke.color = Ocean.BUB.withAlpha(0x40)
            stroke.strokeWidth = max(1.5f, s * 0.01f)
            c.drawRoundRect(r, rad, rad, stroke)
        }
        favStar(c, item, r.right - s * 0.13f, r.top + s * 0.13f, s * 0.07f, Ocean.DEEP, Ocean.AQUA)
    }

    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        p.color = when {
            active -> if (light) Ocean.INK else 0xF0FFFFFF.toInt()
            pressed -> Ocean.INK.withAlpha(0x59)
            else -> Ocean.INK.withAlpha(0x2E)
        }
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
    }

    override fun chipText(active: Boolean, index: Int) = when {
        active && light -> 0xFFFFFFFF.toInt()
        active -> 0xFF0A3C64.toInt()
        else -> Ocean.INK
    }

    override fun shelf(c: Canvas, r: RectF) {
        p.color = Ocean.INK.withAlpha(0x1F)
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
    }

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        val cx = r.centerX(); val cy = r.centerY(); val rr = r.width() / 2
        p.color = when { on -> hi; pressed -> Ocean.INK.withAlpha(0x4D); else -> if (light) Ocean.INK.withAlpha(0x29) else 0x29C8EBFA }
        c.drawCircle(cx, cy, rr, p)
        stroke.color = Ocean.INK.withAlpha(0xB3)
        stroke.strokeWidth = max(1.5f, rr * 0.07f)
        c.drawCircle(cx, cy, rr, stroke)
        p.color = 0x99FFFFFF.toInt()
        c.drawCircle(cx - rr * 0.45f, cy - rr * 0.45f, rr * 0.14f, p)
    }

    override fun spotInk(on: Boolean) = if (on) (if (light) 0xFFFFFFFF.toInt() else 0xFF0A3C64.toInt()) else Ocean.INK
}

/**
 * Underwater top screen:
 *   left: the name, system · emulator, "Dived 2 h 15 min · 7 dives", and a bubble button (A) Dive in
 *   right: the game seen through a brass porthole. Bubbles rise for a few seconds after you move.
 */
class SeaTop(view: View) : TopPainter(view) {
    private val title = Ui.textPaint(bold = true)
    private val body = Ui.textPaint(bold = false)
    private val p = Ui.paint()
    private val ring = Ui.paint(Paint.Style.STROKE)
    private val path = Path()
    private val logoBox = RectF()
    private val rising = Skins.scatter(14, 31)
    private var active = 0L
    /** How far the bubbles have risen before the current burst (so they never jump back). */
    private var risen = 0L

    private companion object { const val BUBBLE_MS = 8000L }

    override fun onSelectionChanged() {
        val t = now()
        if (active != 0L) risen += (t - active).coerceAtMost(BUBBLE_MS)
        active = t
    }

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        backdrop(c, w, h, 0) { Ocean.draw(it, w, h, weeds = true) }
        if (active == 0L) active = now()
        // Rising bubbles (only for a little while after you move, to save battery). They are their own
        // little picture: while they rise only they are drawn again, not the porthole and text.
        val unit = min(w, h) / 1080f
        parts.live(c, 0f, 0f, w, h) { d ->
            val t = now()
            val run = risen + (t - active).coerceAtMost(BUBBLE_MS)      // stands still between two bursts
            for (i in rising.indices step 2) {
                val speed = h * (0.05f + (i % 5) * 0.012f) / 1000f
                val r = (6f + (i % 4) * 4f) * unit
                val span = h + r * 4
                val y = h + r * 2 - ((rising[i + 1] * span + run * speed) % span)
                val x = rising[i] * w + 10f * unit * sin((run / 600.0) + i).toFloat()
                Ocean.bubble(d, x, y, r, 0.9f)
            }
            if (t - active < BUBBLE_MS) 40L else -1L
        }
        pressRect.setEmpty()
        val item = st.selectedItem()
        if (item == null) {
            title.color = Ocean.INK; title.textSize = h * 0.07f
            Ui.textCentered(c, empty.first, w / 2, h * 0.45f, title)
            body.color = Ocean.BODY; body.textSize = h * 0.035f
            Ui.textCentered(c, empty.second, w / 2, h * 0.56f, body)
            return
        }
        val launch = launching(item)

        // ---- porthole, right
        val pr = h * 0.25f
        Ocean.porthole(c, w * 0.72f, h * 0.49f, pr * (0.94f + 0.06f * appear), if (launch) pulse() else 0f) { box ->
            val bmp = squarePicture(item)               // square art: the whole picture fits the porthole
            if (bmp != null) framed(c, item, bmp, box) else tileLook(c, item, box, 0xFF1C5A82.toInt())
        }

        // ---- text, left
        val a = appear
        val slide = (1f - a) * h * 0.02f
        val tx = w * 0.06f
        val maxW = w * 0.42f
        title.color = alpha(Ocean.INK, a)
        title.textSize = h * 0.062f
        var y = h * 0.38f + slide
        val logo = Logos.of(item)
        if (logo != null) {
            // The game's logo instead of its name, in a brass rim like the porthole's (a dark brass line round it),
            // its shadow in the deep water under it
            val rim = h * 0.008f
            val edge = h * 0.011f
            val (lw, lh) = Logos.fit(logo, maxW - edge * 2, h * 0.2f)
            val bottom = y + h * 0.022f
            logoBox.set(tx + edge, bottom - lh, tx + edge + lw, bottom)
            Logos.draw(c, logo, logoBox, (255 * a).toInt(), edges = listOf(Ocean.BRASS_DARK to edge, Ocean.BRASS to rim),
                shadow = 0x5C00142E, shadowW = edge, sy = h * 0.008f)
        } else {
            if (Ocean.tone != Tone.LIGHT) title.setShadowLayer(h * 0.01f, 0f, h * 0.004f, 0x99000A1E.toInt())
            fullName(c, item.title, title, tx, y, maxW)          // always in full: smaller, or two lines
            title.clearShadowLayer()
        }
        y += title.textSize * 1.15f

        body.textSize = h * 0.034f
        val emu = emulator(item)
        val sub = systemName(item) + when {
            emu == null -> ""
            emu.isEmpty() -> ""
            else -> "  ·  $emu"
        }
        body.color = alpha(Ocean.FOAM, a)
        Ui.textLeft(c, Ui.ellipsize(sub, body, maxW), tx, y, body)
        if (emu == null) {
            y += h * 0.05f
            body.color = alpha(Ocean.tone.pick(0xFFC83C32.toInt(), 0xFFFF9E99.toInt(), 0xFFFF9E99.toInt()), a)
            Ui.textLeft(c, Ui.ellipsize("No emulator found – press Y → Emulator", body, maxW), tx, y, body)
        }
        y += h * 0.055f
        body.color = alpha(Ocean.BODY, a)
        Ui.textLeft(c, Ui.ellipsize(diveText(item), body, maxW), tx, y, body)
        fileLine(item)?.let {
            y += h * 0.05f
            body.textSize = h * 0.028f
            body.color = alpha(Ocean.FAINT, a)
            Ui.textLeft(c, Ui.ellipsize(it, body, maxW), tx, y, body)
        }

        // ---- (A) Dive in: a big bubble with the A, and the words next to it
        val br = h * 0.06f
        val bcx = tx + br
        val bcy = y + h * 0.1f
        title.textSize = h * 0.045f
        val label = when { launch -> "Diving…"; item is GameItem -> "Dive in"; else -> "Open" }
        pressRect.set(tx, bcy - br, tx + br * 2.4f + title.measureText("Diving…"), bcy + br)
        c.save()
        if (pressed && !launch) c.scale(0.94f, 0.94f, pressRect.centerX(), pressRect.centerY())
        val k = if (launch) 1f + 0.08f * pulse() else 1f
        p.color = if (launch) alpha(Ocean.AQUA, 0.5f) else Ocean.INK.withAlpha(0x40)
        c.drawCircle(bcx, bcy, br * k, p)
        ring.color = Ocean.INK
        ring.strokeWidth = max(2f, br * 0.07f)
        c.drawCircle(bcx, bcy, br * k, ring)
        p.color = 0xCCFFFFFF.toInt()
        c.drawCircle(bcx - br * 0.45f, bcy - br * 0.45f, br * 0.14f, p)
        title.color = Ocean.INK
        title.textSize = br * 0.85f
        Ui.textCentered(c, "A", bcx, bcy, title)
        title.textSize = h * 0.045f
        Ui.textLeft(c, label, bcx + br * 1.4f, bcy, title)
        c.restore()
        if (st.isFavorite(item)) {
            p.color = Ocean.BRASS
            Ui.star(path, pressRect.right + h * 0.04f, bcy, h * 0.025f)
            c.drawPath(path, p)
        }

        if (launch) view.postInvalidateOnAnimation()
    }

    private fun diveText(item: Item): String = when (item) {
        is GameItem -> {
            val total = PlayTime.total(item.key)
            val last = PlayTime.last(item.key)
            val n = PlayTime.count(item.key)
            if (total <= 0L) "Not explored yet"
            else listOfNotNull(
                "Dived " + PlayTime.inText(total),
                if (n > 0) "$n dive${if (n == 1) "" else "s"}" else null,
                if (last > 0L) "last " + PlayTime.lastText(last) else null,
            ).joinToString("  ·  ")
        }
        is FolderItem -> "${item.count} game${if (item.count == 1) "" else "s"} down here"
        is AppItem -> "An app"
    }
}
