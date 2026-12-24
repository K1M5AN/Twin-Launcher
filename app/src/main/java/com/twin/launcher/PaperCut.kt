package com.twin.launcher

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * "Paper cut-out": a warm sky and hills made of layers of colored paper, each casting a soft shadow.
 * Top screen: the game's picture as a paper card, its name and Launch on another card, a paper sun.
 * Bottom screen: the games are paper-mounted cards; the selected one lifts up on a coral mount.
 */
object Paper {
    // Its own look is a sunset; Dark = night (moon, blue hills, dark paper), OLED = black sky, dark hills
    val tone get() = LauncherState.toneFor(Tone.LIGHT)
    const val CORAL = 0xFFF06E64.toInt()
    val CARD get() = tone.pick(0xFFFCF8F0.toInt(), 0xFF302C42.toInt(), 0xFF14131C.toInt())
    val PLUM get() = tone.pick(0xFF3C2846.toInt(), 0xFFF2EAF8.toInt(), 0xFFECE4F4.toInt())
    val SUB get() = tone.pick(0xFF786478.toInt(), 0xFFB8ACCE.toInt(), 0xFFAAA0BE.toInt())
    val FAINT get() = tone.pick(0xFFA090A0.toInt(), 0xFF968CAC.toInt(), 0xFF827896.toInt())
    /** The sun (a moon at night). */
    val SUN get() = tone.pick(0xFFFFF4D6.toInt(), 0xFFECEAD6.toInt(), 0xFFD2D0BE.toInt())
    /** Pressed cards and the dock's spots. */
    val PRESSED get() = tone.pick(0xFFEDE4D8.toInt(), 0xFF3C3850.toInt(), 0xFF1E1C28.toInt())
    val SPOT get() = tone.pick(0xFFF4EEE4.toInt(), 0xFF403C56.toInt(), 0xFF1C1A26.toInt())
    private val HILLS get() = when (tone) {
        Tone.LIGHT -> intArrayOf(0xFFD66E78.toInt(), 0xFFAA5078.toInt(), 0xFF783C6E.toInt(), 0xFF46285A.toInt())
        Tone.DARK -> intArrayOf(0xFF54468C.toInt(), 0xFF403474.toInt(), 0xFF2E245C.toInt(), 0xFF1C163E.toInt())
        Tone.OLED -> intArrayOf(0xFF2C2448.toInt(), 0xFF221C3A.toInt(), 0xFF18142A.toInt(), 0xFF0E0C1A.toInt())
    }
    private val HILLS_SOFT get() = when (tone) {
        Tone.LIGHT -> intArrayOf(0xFFF0AAA0.toInt(), 0xFFDC8C96.toInt())
        Tone.DARK -> intArrayOf(0xFF3E366E.toInt(), 0xFF30285A.toInt())
        Tone.OLED -> intArrayOf(0xFF1E1A34.toInt(), 0xFF141124.toInt())
    }

    /** A paper shadow with alpha [a] (plum on the sunset, black at night). */
    fun shade(a: Int): Int = if (tone == Tone.LIGHT) 0x280F23 or (a shl 24) else a shl 24

    private val sky = Paint()
    private val fill = Ui.paint()
    private val path = Path()

    private val layer = Ui.paint()

    fun sky(c: Canvas, w: Float, h: Float, soft: Boolean) {
        val (a, b) = when (tone) {
            Tone.LIGHT -> if (soft) 0xFFFCE2BE.toInt() to 0xFFF4BEAA.toInt() else 0xFFFCD6AA.toInt() to 0xFFEE968C.toInt()
            Tone.DARK -> if (soft) 0xFF1A1E40.toInt() to 0xFF382C58.toInt() else 0xFF181C3E.toInt() to 0xFF4A3468.toInt()
            Tone.OLED -> 0xFF000000.toInt() to 0xFF000000.toInt()
        }
        sky.shader = LinearGradient(0f, 0f, 0f, h, a, b, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, sky)
    }

    /** Layers of paper hills from [bases] (fractions of the height), back to front, each with a shadow. */
    fun hills(c: Canvas, w: Float, h: Float, soft: Boolean) {
        val bases = if (soft) floatArrayOf(0.86f, 0.95f) else floatArrayOf(0.55f, 0.66f, 0.78f, 0.9f)
        val colors = if (soft) HILLS_SOFT else HILLS
        val amp = h * if (soft) 0.025f else 0.06f
        for (k in bases.indices) {
            path.reset()
            path.moveTo(0f, h)
            var x = 0f
            while (x <= w + 20f) {
                val y = h * bases[k] - amp * sin(x / (w * 0.12f) + k * 1.9f) - amp * 0.4f * sin(x / (w * 0.05f) + k)
                path.lineTo(x, y)
                x += w / 96f
            }
            path.lineTo(w, h)
            path.close()
            layer.color = colors[k]
            layer.setShadowLayer(h * 0.012f, h * 0.004f, h * 0.008f, shade(0x66))
            c.drawPath(path, layer)
        }
    }

    fun sun(c: Canvas, x: Float, y: Float, r: Float) {
        fill.color = SUN
        fill.setShadowLayer(r * 0.12f, r * 0.04f, r * 0.08f, shade(0x55))
        c.drawCircle(x, y, r, fill)
        fill.clearShadowLayer()
    }
}

object PaperSkin : Skin() {
    override val hi = Paper.CORAL
    override val light get() = Paper.tone == Tone.LIGHT
    override val text get() = Paper.PLUM
    override val subText get() = Paper.SUB
    private val card = Ui.paint()

    override fun background(c: Canvas, w: Float, h: Float) {
        Paper.sky(c, w, h, soft = true)
        Paper.hills(c, w, h, soft = true)
    }

    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())      // (Free style: 2×1 / 1×2 tiles keep the same borders)
        val rad = min(s * LauncherState.cornerFrac * 0.5f, s * 0.12f)
        val lift = sel && focused
        card.color = if (sel) (if (focused) Paper.CORAL else lighter(Paper.CORAL, 0.4f)) else Paper.CARD
        card.setShadowLayer(s * if (lift) 0.07f else 0.035f, s * 0.01f, s * if (lift) 0.06f else 0.025f, Paper.shade(if (lift) 0x80 else 0x5C))
        c.drawRoundRect(r, rad, rad, card)
        card.clearShadowLayer()
        val inset = s * 0.065f
        tmp.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
        val art = RectF(tmp)
        val ir = max(0f, rad - inset * 0.5f)
        c.save()
        clip.reset()
        clip.addRoundRect(art, ir, ir, Path.Direction.CW)
        c.clipPath(clip)
        content(c, item, art, mixed, 0xFFEFE6D8.toInt())
        c.restore()
        favStar(c, item, r.right - s * 0.14f, r.top + s * 0.14f, s * 0.065f, Paper.CARD, Paper.CORAL)
    }

    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        card.color = when { active -> Paper.CORAL; pressed -> Paper.PRESSED; else -> Paper.CARD }
        card.setShadowLayer(r.height() * 0.12f, r.height() * 0.03f, r.height() * 0.08f, Paper.shade(0x55))
        val rad = r.height() * 0.22f
        c.drawRoundRect(r, rad, rad, card)
        card.clearShadowLayer()
    }

    override fun chipText(active: Boolean, index: Int) = if (active) 0xFFFFFFFF.toInt() else Paper.PLUM

    override fun shelf(c: Canvas, r: RectF) {
        card.color = Paper.CARD
        card.setShadowLayer(r.height() * 0.12f, r.height() * 0.03f, r.height() * 0.08f, Paper.shade(0x55))
        c.drawRoundRect(r, r.height() * 0.25f, r.height() * 0.25f, card)
        card.clearShadowLayer()
    }

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        card.color = when { on -> Paper.CORAL; pressed -> Paper.PRESSED; else -> Paper.SPOT }
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, card)
    }

    override fun spotInk(on: Boolean) = if (on) 0xFFFFFFFF.toInt() else Paper.PLUM
}

/**
 * Paper cut-out top screen:
 *   a paper sun and four layers of paper hills;
 *   right: the game's picture on a white paper card, a little tilted;
 *   bottom left: a paper card with the name, system · emulator, the coral Launch tag and play time.
 */
class PaperTop(view: View) : TopPainter(view) {
    private val title = Ui.textPaint(bold = true)
    private val body = Ui.textPaint(bold = false)
    private val bold = Ui.textPaint(bold = true)
    private val p = Ui.paint()
    private val clip = Path()
    private val path = Path()
    private val r = RectF()
    private val pic = RectF()
    private val logoBox = RectF()

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        backdrop(c, w, h, 0) {
            Paper.sky(it, w, h, soft = false)
            Paper.sun(it, w * 0.17f, h * 0.29f, h * 0.1f)
            Paper.hills(it, w, h, soft = false)
        }
        pressRect.setEmpty()
        val item = st.selectedItem()
        if (item == null) {
            drawCard(c, w * 0.25f, h * 0.35f, w * 0.75f, h * 0.65f, h)
            title.color = Paper.PLUM; title.textSize = h * 0.06f
            Ui.textCentered(c, empty.first, w / 2, h * 0.46f, title)
            body.color = Paper.SUB; body.textSize = h * 0.032f
            Ui.textCentered(c, Ui.ellipsize(empty.second, body, w * 0.46f), w / 2, h * 0.56f, body)
            return
        }
        val a = appear
        val launch = launching(item)

        // ---- the picture on a paper card, tilted a little
        r.set(w * 0.5f, h * 0.17f, w * 0.94f, h * 0.71f)
        c.save()
        c.rotate(2f, r.centerX(), r.centerY())
        c.translate(0f, (1f - a) * h * 0.02f)
        drawCard(c, r.left, r.top, r.right, r.bottom, h)
        val inset = h * 0.022f
        pic.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
        c.save()
        clip.reset()
        clip.addRoundRect(pic, h * 0.012f, h * 0.012f, Path.Direction.CW)
        c.clipPath(clip)
        val bmp = picture(item)
        if (bmp != null) framed(c, item, bmp, pic) else tileLook(c, item, pic, 0xFFEFE6D8.toInt())
        c.restore()
        c.restore()

        // ---- the info card, built from the bottom up so it's as tall as it needs
        val x0 = w * 0.06f
        val x1 = w * 0.45f
        val pad = h * 0.04f
        val maxW = x1 - x0 - pad * 2
        title.textSize = h * 0.05f
        val emu = emulator(item)
        val sub = if (emu == null) "No emulator – press Y → Emulator" else systemName(item) + if (emu.isEmpty()) "" else "  ·  $emu"
        val file = fileLine(item)
        val pillH = h * 0.085f
        val lineH = title.textSize * 1.15f
        val need = pad + lineH + h * 0.05f + (if (file != null) h * 0.042f else 0f) + h * 0.03f + pillH + pad
        val y1 = h * 0.865f
        val y0 = y1 - need
        drawCard(c, x0, y0, x1, y1, h)
        var y = y0 + pad + lineH / 2
        title.color = alpha(Paper.PLUM, a)
        val logo = Logos.of(item)
        if (logo != null) {
            // The game's logo instead of its name, cut out of paper: stuck on the card's top edge, tilted a little
            val edge = h * 0.009f
            val (lw, lh) = Logos.fit(logo, x1 - x0 - pad, h * 0.2f)
            val bottom = y0 + h * 0.045f
            logoBox.set(x0 + pad * 0.5f + edge, bottom - lh, x0 + pad * 0.5f + edge + lw, bottom)
            c.save()
            c.rotate(-2f, logoBox.centerX(), logoBox.centerY())
            // (a white logo on the white card: cut out of dark paper instead, and a black one at night out of light paper)
            val lost = if (Paper.tone == Tone.LIGHT) Logos.pale(logo) else Logos.dark(logo)
            Logos.draw(c, logo, logoBox, (255 * a).toInt(), edges = listOf((if (lost) Paper.PLUM else Paper.CARD) to edge),
                shadow = Paper.shade(0x48), shadowW = edge, sx = h * 0.005f, sy = h * 0.011f)
            c.restore()
        } else {
            fullName(c, item.title, title, x0 + pad, y, maxW)     // always in full: smaller, or two lines
        }
        y += lineH
        y += h * 0.012f
        body.textSize = h * 0.031f
        body.color = alpha(if (emu == null) Paper.tone.pick(0xFFC0392B.toInt(), 0xFFFF8A80.toInt(), 0xFFFF8A80.toInt()) else Paper.SUB, a)
        Ui.textLeft(c, Ui.ellipsize(sub, body, maxW), x0 + pad, y, body)
        if (file != null) {
            y += h * 0.042f
            body.textSize = h * 0.026f
            body.color = alpha(Paper.FAINT, a)
            Ui.textLeft(c, Ui.ellipsize(file, body, maxW), x0 + pad, y, body)
        }

        // ---- the coral Launch tag (+ play time beside it)
        val py = y1 - pad - pillH
        bold.textSize = pillH * 0.42f
        val label = when { launch -> "Starting…"; item is GameItem -> "Launch"; else -> "Open" }
        val pw = pillH * 1.15f + bold.measureText("Starting…") + pillH * 0.4f
        pressRect.set(x0 + pad, py, x0 + pad + pw, py + pillH)
        c.save()
        val k = when { launch -> 1f + 0.05f * pulse(); pressed -> 0.94f; else -> 1f }
        c.scale(k, k, pressRect.centerX(), pressRect.centerY())
        p.color = Paper.CORAL
        p.setShadowLayer(pillH * if (pressed && !launch) 0.06f else 0.14f, pillH * 0.03f, pillH * if (pressed && !launch) 0.03f else 0.09f, Paper.shade(0x66))
        c.drawRoundRect(pressRect, pillH / 2, pillH / 2, p)
        p.clearShadowLayer()
        p.color = 0xFFFFFFFF.toInt()
        val ax = pressRect.left + pillH * 0.52f
        c.drawCircle(ax, pressRect.centerY(), pillH * 0.3f, p)
        bold.color = Paper.CORAL
        bold.textSize = pillH * 0.34f
        Ui.textCentered(c, "A", ax, pressRect.centerY(), bold)
        bold.color = 0xFFFFFFFF.toInt()
        bold.textSize = pillH * 0.42f
        Ui.textLeft(c, label, pressRect.left + pillH * 1.0f, pressRect.centerY(), bold)
        c.restore()
        var tx = pressRect.right + pillH * 0.35f
        if (st.isFavorite(item)) {
            p.color = Paper.CORAL
            Ui.star(path, tx + pillH * 0.25f, pressRect.centerY(), pillH * 0.26f)
            c.drawPath(path, p)
            tx += pillH * 0.65f
        }
        if (item is GameItem && x1 - pad - tx > pillH) {
            val total = PlayTime.total(item.key)
            val last = PlayTime.last(item.key)
            bold.textSize = h * 0.028f
            bold.color = Paper.PLUM
            body.textSize = h * 0.024f
            body.color = Paper.SUB
            val room = x1 - pad - tx
            if (total > 0L) {
                Ui.textLeft(c, Ui.ellipsize(PlayTime.totalText(total), bold, room), tx, pressRect.centerY() - h * 0.016f, bold)
                if (last > 0L) Ui.textLeft(c, Ui.ellipsize("Last played " + PlayTime.lastText(last), body, room), tx, pressRect.centerY() + h * 0.019f, body)
            } else Ui.textLeft(c, Ui.ellipsize("Not played yet", body, room), tx, pressRect.centerY(), body)
        }
        if (launch) view.postInvalidateOnAnimation()
    }

    private val cardPaint = Ui.paint()

    /** A white paper card with its shadow. */
    private fun drawCard(c: Canvas, l: Float, t: Float, rr: Float, b: Float, h: Float) {
        cardPaint.color = Paper.CARD
        cardPaint.setShadowLayer(h * 0.018f, h * 0.006f, h * 0.014f, Paper.shade(0x73))
        c.drawRoundRect(l, t, rr, b, h * 0.025f, h * 0.025f, cardPaint)
        cardPaint.clearShadowLayer()
    }
}
