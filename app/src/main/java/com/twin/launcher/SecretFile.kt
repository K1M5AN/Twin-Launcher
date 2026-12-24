package com.twin.launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * "Secret file": a classified case file on a dark desk. A typed sheet lists the game like a dossier
 * (subject, platform, handler = emulator, time logged, sessions, last seen) with blacked-out notes;
 * the picture is a paper-clipped photo, a red CLASSIFIED stamp and a coffee ring finish it.
 * On the bottom screen the games are photos on the manila folder and the filters are folder tabs.
 */
object Dossier {
    // Its own look: a manila folder on a dark desk; Light = on a light oak desk, OLED = a dark folder on black
    val tone get() = LauncherState.toneFor(Tone.DARK)
    val DESK get() = tone.pick(0xFFD6C09A.toInt(), 0xFF2E241E.toInt(), 0xFF000000.toInt())
    val MANILA get() = if (tone == Tone.OLED) 0xFF2E261A.toInt() else 0xFFE2C488.toInt()
    val MANILA_LIGHT get() = if (tone == Tone.OLED) 0xFF3E3424.toInt() else 0xFFF4DCA6.toInt()
    val MANILA_DARK get() = if (tone == Tone.OLED) 0xFF241E14.toInt() else 0xFFC8AA6E.toInt()
    val PAPER get() = if (tone == Tone.OLED) 0xFF141311.toInt() else 0xFFFAF6EA.toInt()
    val INK get() = if (tone == Tone.OLED) 0xFFE2DCCC.toInt() else 0xFF282624.toInt()
    const val RED = 0xFFC41E24.toInt()
    /** Clock and hints on the desk: dark on the light oak, else white (null). */
    val deskInk: Int? get() = if (tone == Tone.LIGHT) 0xFF3C2C1E.toInt() else null
    val typewriter: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
    val typewriterBold: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    private val clipPaint = Ui.paint(Paint.Style.STROKE).apply { color = 0xFF9696A0.toInt(); strokeCap = Paint.Cap.ROUND }
    private val r = RectF()

    /** A paper clip [h] tall at ([x], [y]). */
    fun clip(c: Canvas, x: Float, y: Float, h: Float) {
        val w = h * 0.3f
        clipPaint.strokeWidth = max(2f, h * 0.045f)
        r.set(x, y, x + w, y + h)
        c.drawRoundRect(r, w / 2, w / 2, clipPaint)
        r.set(x + w * 0.25f, y + h * 0.15f, x + w * 0.75f, y + h * 0.85f)
        c.drawRoundRect(r, w / 4, w / 4, clipPaint)
    }
}

object SecretSkin : Skin() {
    override val hi = Dossier.RED
    override val light get() = Dossier.tone != Tone.OLED
    override val text get() = Dossier.INK
    override val subText get() = if (Dossier.tone == Tone.OLED) 0xFFAAA08C.toInt() else 0xFF6E5A3C.toInt()
    private val photo = Ui.paint()
    private val tabPath = Path()

    override fun background(c: Canvas, w: Float, h: Float) {
        c.drawColor(Dossier.MANILA)
        stroke.color = 0x14000000
        stroke.strokeWidth = max(1f, h * 0.0015f)
        var y = h * 0.03f
        while (y < h) { c.drawLine(0f, y, w, y + h * 0.004f, stroke); y += h * 0.021f }    // paper fibers
    }

    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())      // (Free style: 2×1 / 1×2 tiles keep the same borders)
        c.save()
        c.rotate(if (sel) 0f else ((Math.abs(item.key.hashCode()) % 5) - 2) * 0.7f, r.centerX(), r.centerY())
        photo.color = 0xFFFFFFFF.toInt()
        photo.setShadowLayer(s * 0.03f, s * 0.01f, s * 0.02f, 0x59000000)
        c.drawRect(r, photo)
        photo.clearShadowLayer()
        val b = s * 0.05f
        tmp.set(r.left + b, r.top + b, r.right - b, r.bottom - b)
        val art = RectF(tmp)
        c.save()
        c.clipRect(art)
        content(c, item, art, mixed, 0xFFE8E0D0.toInt())
        c.restore()
        c.restore()
        if (sel) {
            stroke.color = if (focused) Dossier.RED else (Dossier.RED and 0x00FFFFFF) or (0x80 shl 24)
            stroke.strokeWidth = s * 0.028f
            val o = s * 0.05f
            c.drawRect(r.left - o, r.top - o, r.right + o, r.bottom + o, stroke)
            Dossier.clip(c, r.right - s * 0.24f, r.top - s * 0.13f, s * 0.36f)
        }
        favStar(c, item, r.left + s * 0.14f, r.top + s * 0.14f, s * 0.06f, 0xFFFFFFFF.toInt(), Dossier.RED)
    }

    /** Folder tabs along a lighter strip: rounded on top, the active one taller and lighter. */
    override fun barDecor(c: Canvas, w: Float, h: Float) {
        p.color = Dossier.MANILA_LIGHT
        c.drawRect(0f, h * 0.83f, w, h, p)
    }

    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        p.color = when { pressed -> darker(Dossier.MANILA_DARK, 0.9f); active -> Dossier.MANILA_LIGHT; else -> Dossier.MANILA_DARK }
        val top = if (active) r.top - r.height() * 0.14f else r.top
        val rad = r.height() * 0.22f
        tabPath.reset()
        tabPath.moveTo(r.left, r.bottom)
        tabPath.lineTo(r.left, top + rad)
        tabPath.quadTo(r.left, top, r.left + rad, top)
        tabPath.lineTo(r.right - rad, top)
        tabPath.quadTo(r.right, top, r.right, top + rad)
        tabPath.lineTo(r.right, r.bottom)
        tabPath.close()
        c.drawPath(tabPath, p)
    }

    override fun chipText(active: Boolean, index: Int) = Dossier.INK

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        p.color = when { on -> Dossier.RED; pressed -> Dossier.MANILA_DARK; else -> Dossier.MANILA_LIGHT }
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
        stroke.color = Dossier.RED
        stroke.strokeWidth = max(2f, r.width() * 0.06f)
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, stroke)
    }

    override fun spotInk(on: Boolean) = if (on) 0xFFFAF6EA.toInt() else Dossier.INK
}

/**
 * Secret file top screen: the case file open on the desk.
 *   left: the typed sheet – CONFIDENTIAL, SUBJECT / PLATFORM / HANDLER / TIME LOGGED / SESSIONS / LAST SEEN,
 *         blacked-out notes, and "> PRESS A TO OPEN FILE_" (the cursor blinks; tap it too)
 *   right: the picture as a paper-clipped photo, the CLASSIFIED stamp, a coffee ring.
 */
class SecretTop(view: View) : TopPainter(view) {
    private val cursorPaint = android.graphics.Paint()
    private val type = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Dossier.typewriter }
    private val typeBold = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Dossier.typewriterBold }
    private val p = Ui.paint()
    private val line = Ui.paint(Paint.Style.STROKE)
    private val r = RectF()
    private val pic = RectF()
    private var active = 0L

    override fun onSelectionChanged() { active = now() }

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        // ---- desk and folder
        backdrop(c, w, h, 0) { d ->
            d.drawColor(Dossier.DESK)
            line.color = 0x22000000
            line.strokeWidth = max(2f, h * 0.003f)
            var gy = 0f
            while (gy < h) { d.drawLine(0f, gy, w, gy + h * 0.008f, line); gy += h * 0.018f }
        }
        val item = st.selectedItem()                 // (a selected widget's game too)
        val sel = st.selectedIndex()                 // its case file number
        p.color = Dossier.MANILA
        r.set(w * 0.06f, h * 0.13f, w * 0.27f, h * 0.2f)
        c.drawRoundRect(r, h * 0.015f, h * 0.015f, p)
        c.drawRect(w * 0.06f, h * 0.17f, w * 0.94f, h * 0.88f, p)
        typeBold.color = Dossier.INK
        typeBold.textSize = h * 0.028f
        Ui.textLeft(c, "CASE FILE " + (if (item != null) "%03d".format(sel + 1) else "000"), w * 0.075f, h * 0.152f, typeBold)
        pressRect.setEmpty()

        // ---- the typed sheet
        r.set(w * 0.1f, h * 0.2f, w * 0.6f, h * 0.855f)
        p.color = Dossier.PAPER
        p.setShadowLayer(h * 0.014f, h * 0.005f, h * 0.01f, 0x66000000)
        c.drawRect(r, p)
        p.clearShadowLayer()
        val sx = r.left + w * 0.03f
        val sw = r.width() - w * 0.06f
        typeBold.textSize = h * 0.04f
        Ui.textCentered(c, "CONFIDENTIAL", r.centerX(), r.top + h * 0.06f, typeBold)
        line.color = Dossier.INK
        line.strokeWidth = max(1.5f, h * 0.002f)
        c.drawLine(sx, r.top + h * 0.1f, sx + sw, r.top + h * 0.1f, line)
        type.color = Dossier.INK
        type.textSize = h * 0.031f
        if (item == null) {
            Ui.textLeft(c, Ui.ellipsize(empty.first.uppercase(), type, sw), sx, r.top + h * 0.17f, type)
            Ui.textLeft(c, Ui.ellipsize(empty.second, type, sw), sx, r.top + h * 0.23f, type)
            return
        }
        val launch = launching(item)
        val emu = emulator(item)
        val total = (item as? GameItem)?.let { PlayTime.total(it.key) } ?: 0L
        val last = (item as? GameItem)?.let { PlayTime.last(it.key) } ?: 0L
        val count = (item as? GameItem)?.let { PlayTime.count(it.key) } ?: 0
        val rows = ArrayList<Pair<String, String>>()
        rows.add("SUBJECT" to item.title.uppercase())
        rows.add("PLATFORM" to systemName(item).uppercase())
        rows.add("HANDLER" to when { emu == null -> "NONE – PRESS Y"; emu.isEmpty() -> "ANDROID"; else -> emu.uppercase() })
        when (item) {
            is GameItem -> {
                rows.add("TIME LOGGED" to if (total > 0L) PlayTime.totalText(total).uppercase() else "NONE")
                rows.add("SESSIONS" to "%02d".format(count))
                rows.add("LAST SEEN" to if (last > 0L) PlayTime.lastText(last).uppercase() else "NEVER")
            }
            is FolderItem -> rows.add("CONTENTS" to counted(item.count, "FILE").uppercase())
            is AppItem -> {}
        }
        fileLine(item)?.let { rows.add("FILE" to it) }
        val labelW = type.measureText("TIME LOGGED ..")
        val py = r.bottom - h * 0.06f            // where "> PRESS A TO OPEN FILE_" goes
        val step = min(h * 0.052f, (py - h * 0.15f - (r.top + h * 0.15f)) / rows.size)
        var y = r.top + h * 0.15f
        for ((k, v) in rows) {
            val dots = k + " " + ".".repeat(max(2, 13 - k.length))
            type.color = Dossier.INK
            Ui.textLeft(c, dots, sx, y, type)
            type.color = if (k == "HANDLER" && emu == null) Dossier.RED else Dossier.INK
            if (k == "SUBJECT") fullName(c, v, type, sx + labelW + h * 0.01f, y, sw - labelW - h * 0.01f)
            else Ui.textLeft(c, Ui.ellipsize(v, type, sw - labelW - h * 0.01f), sx + labelW + h * 0.01f, y, type)
            y += step
        }
        // Notes, partly blacked out (only what fits above the PRESS A line)
        y += h * 0.01f
        type.color = Dossier.INK
        if (y < py - h * 0.06f) Ui.textLeft(c, "NOTES: handle with care.", sx, y, type)
        p.color = if (Dossier.tone == Tone.OLED) 0xFF464440.toInt() else 0xFF101010.toInt()     // blacked out
        y += h * 0.048f
        if (y < py - h * 0.065f) {
            c.drawRect(sx, y - h * 0.018f, sx + sw * 0.34f, y + h * 0.018f, p)
            c.drawRect(sx + sw * 0.4f, y - h * 0.018f, sx + sw * 0.85f, y + h * 0.018f, p)
        }

        // > PRESS A TO OPEN FILE_  (the cursor blinks; it types OPENING FILE… while starting)
        typeBold.textSize = h * 0.036f
        typeBold.color = Dossier.RED
        // The cursor blinks for a little while after you move (then stays, to save battery)
        if (active == 0L) active = now()
        val lw = typeBold.measureText("> PRESS A TO OPEN FILE_")
        pressRect.set(sx - h * 0.01f, py - h * 0.035f, sx + lw + h * 0.01f, py + h * 0.035f)
        c.save()
        if (pressed && !launch) c.scale(0.95f, 0.95f, pressRect.centerX(), pressRect.centerY())
        if (launch) {
            Ui.textLeft(c, "> OPENING FILE" + ".".repeat((((now() - st.launchStart) / 250) % 4).toInt()), sx, py, typeBold)
        } else {
            // Its own little picture: only the cursor line is drawn again while it blinks
            cursorPaint.set(typeBold)
            parts.live(c, sx - h * 0.01f, py - h * 0.035f, sx + lw + h * 0.03f, py + h * 0.035f) { d ->
                val t = now()
                val blinking = t - active < 10_000L
                val blink = !blinking || ((t / 530) % 2 == 0L)
                Ui.textLeft(d, "> PRESS A TO OPEN FILE" + if (blink) "_" else " ", sx, py, cursorPaint)
                if (blinking) 530L - t % 530L else -1L
            }
        }
        c.restore()
        if (launch) view.postInvalidateOnAnimation()

        // ---- the photo, paper-clipped
        r.set(w * 0.635f, h * 0.22f, w * 0.925f, h * 0.6f)
        c.save()
        c.rotate(5f - (1f - appear) * 3f, r.centerX(), r.centerY())
        p.color = 0xFFFFFFFF.toInt()
        p.setShadowLayer(h * 0.016f, h * 0.006f, h * 0.012f, 0x73000000)
        c.drawRect(r, p)
        p.clearShadowLayer()
        val b = h * 0.018f
        pic.set(r.left + b, r.top + b, r.right - b, r.bottom - b)
        c.save()
        c.clipRect(pic)
        val bmp = picture(item)
        if (bmp != null) framed(c, item, bmp, pic) else tileLook(c, item, pic, 0xFFE8E0D0.toInt())
        c.restore()
        c.restore()
        Dossier.clip(c, r.left + r.width() * 0.25f, r.top - h * 0.05f, h * 0.13f)

        // ---- CLASSIFIED stamp and a coffee ring
        c.save()
        c.rotate(-12f, w * 0.77f, h * 0.72f)
        typeBold.textSize = h * 0.06f
        typeBold.color = 0xD9C41E24.toInt()
        val tw = typeBold.measureText("CLASSIFIED")
        line.color = 0xD9C41E24.toInt()
        line.strokeWidth = h * 0.007f
        c.drawRect(w * 0.77f - tw / 2 - h * 0.025f, h * 0.72f - h * 0.05f, w * 0.77f + tw / 2 + h * 0.025f, h * 0.72f + h * 0.05f, line)
        Ui.textCentered(c, "CLASSIFIED", w * 0.77f, h * 0.72f, typeBold)
        c.restore()
        line.color = 0x55784A28
        line.strokeWidth = h * 0.009f
        r.set(w * 0.82f, h * 0.76f, w * 0.91f, h * 0.84f)
        c.drawOval(r, line)
        if (st.isFavorite(item)) {
            typeBold.textSize = h * 0.028f
            typeBold.color = Dossier.RED
            Ui.textLeft(c, "★ PRIORITY", w * 0.64f, h * 0.65f, typeBold)
        }
    }
}
