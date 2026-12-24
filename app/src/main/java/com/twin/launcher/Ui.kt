package com.twin.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Colors. Everything is drawn in code, so a theme switch is just a redraw. */
/** The same color with alpha [a] (0–255). */
fun Int.withAlpha(a: Int): Int = (this and 0x00FFFFFF) or (a shl 24)

/** Light, dark or OLED (pure black backgrounds): how a style is drawn (see LauncherState.toneFor). */
enum class Tone {
    LIGHT, DARK, OLED;

    /** The color for this tone. */
    fun pick(light: Int, dark: Int, oled: Int): Int = when (this) {
        LIGHT -> light
        DARK -> dark
        OLED -> oled
    }
}

object Palette {
    val accents = intArrayOf(
        0xFF27B4E6.toInt(), // Sky
        0xFFFF7849.toInt(), // Coral
        0xFF4CC46A.toInt(), // Leaf
        0xFFE2559F.toInt(), // Berry
        0xFF8B6DFF.toInt(), // Grape
        0xFFF0B429.toInt(), // Honey
    )
    val accentNames = arrayOf("Sky", "Coral", "Leaf", "Berry", "Grape", "Honey")

    private val t get() = LauncherState.uiTone
    fun bg() = t.pick(0xFFEDEFF3.toInt(), 0xFF1C1C1F.toInt(), 0xFF000000.toInt())
    fun stripe() = t.pick(0xFFE4E7EC.toInt(), 0xFF222226.toInt(), 0xFF000000.toInt())
    fun card() = t.pick(0xFFFFFFFF.toInt(), 0xFF2C2C31.toInt(), 0xFF141416.toInt())
    fun cardPressed() = t.pick(0xFFE9ECF1.toInt(), 0xFF3A3A41.toInt(), 0xFF26262A.toInt())
    fun text() = t.pick(0xFF2A2E36.toInt(), 0xFFF1F3F7.toInt(), 0xFFF1F3F7.toInt())
    fun subText() = t.pick(0xFF7C8494.toInt(), 0xFFA3A3AD.toInt(), 0xFF9A9AA4.toInt())
    fun shadow() = t.pick(0x1C2A3446, 0x55000000, 0x55000000)
    fun onAccent() = 0xFFFFFFFF.toInt()

    // Words right on the bottom look's own background, not on a card (Settings' titles, the top screen's Card style): a
    // light look (Postcard …) can have dark cards and a dark one (Galaxy …) light cards, so there they take its own ink.
    private val pageLight get() = Skins.bottom()?.light ?: if (Board.bottom) LauncherState.toneFor(Tone.DARK) == Tone.LIGHT else t == Tone.LIGHT
    private val pageOther get() = pageLight != (t == Tone.LIGHT)
    fun pageText() = if (pageOther) Skins.bottom()?.text ?: Board.TEXT else text()
    fun pageSubText() = if (pageOther) Skins.bottom()?.subText ?: Board.DIM else subText()
    /** The letter in a key hint's round (that is [pageText]). */
    fun pageKey() = if (!pageOther) card() else if (pageLight) 0xFFFFFFFF.toInt() else 0xFF1C1C1F.toInt()
}

object Ui {
    fun paint(style: Paint.Style = Paint.Style.FILL) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.style = style }

    /**
     * The screen [ctx] shows on is a secure one, so a window there can be kept out of screenshots (FLAG_SECURE). On a
     * screen that isn't, Android shows such a window black and ignores every touch and button on it: it can't even be
     * closed. Not known: false (better a box that works).
     */
    fun secureScreen(ctx: Context): Boolean = try {
        (ctx.display.flags and android.view.Display.FLAG_SECURE) != 0
    } catch (_: Exception) { false }        // (a context with no screen of its own)

    fun textPaint(bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    /** Draws text with its vertical middle at [cy]. */
    fun textCentered(c: Canvas, s: String, cx: Float, cy: Float, p: Paint) {
        p.textAlign = Paint.Align.CENTER
        c.drawText(s, cx, cy - (p.descent() + p.ascent()) / 2f, p)
    }

    fun textLeft(c: Canvas, s: String, x: Float, cy: Float, p: Paint) {
        p.textAlign = Paint.Align.LEFT
        c.drawText(s, x, cy - (p.descent() + p.ascent()) / 2f, p)
    }

    fun ellipsize(s: String, p: Paint, maxW: Float): String {
        if (p.measureText(s) <= maxW) return s
        var end = s.length
        while (end > 0 && p.measureText(s, 0, end) + p.measureText("…") > maxW) end--
        return s.substring(0, end).trimEnd() + "…"
    }

    /** Word-wrap into at most [maxLines] lines; the last line gets "…" if text is cut. */
    fun wrap(s: String, p: Paint, maxW: Float, maxLines: Int): List<String> {
        val words = s.split(' ').filter { it.isNotEmpty() }
        val lines = ArrayList<String>()
        var cur = ""
        var i = 0
        while (i < words.size) {
            val t = if (cur.isEmpty()) words[i] else "$cur ${words[i]}"
            if (p.measureText(t) <= maxW || cur.isEmpty()) {
                cur = t
                i++
            } else {
                lines.add(cur)
                cur = ""
                if (lines.size == maxLines) break
            }
        }
        if (cur.isNotEmpty() && lines.size < maxLines) lines.add(cur)
        val cut = i < words.size
        return lines.mapIndexed { idx, l ->
            if (idx == lines.size - 1 && cut) ellipsize("$l…", p, maxW) else ellipsize(l, p, maxW)
        }
    }

    /**
     * While dragging item [drag] over slot [drop], which item should be drawn in [slot]?
     * (The list as if the dragged item were already moved.) Returns -1 for the drop slot itself.
     */
    fun slotItem(slot: Int, drag: Int, drop: Int): Int {
        if (drag < 0) return slot
        if (slot == drop) return -1
        val k = if (slot > drop) slot - 1 else slot
        return if (k >= drag) k + 1 else k
    }

    fun star(path: Path, cx: Float, cy: Float, r: Float) {
        path.reset()
        val inner = r * 0.45f
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else inner
            val a = Math.toRadians((-90 + i * 36).toDouble())
            val x = cx + (rr * cos(a)).toFloat()
            val y = cy + (rr * sin(a)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    fun play(path: Path, cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx - r * 0.6f, cy - r)
        path.lineTo(cx + r, cy)
        path.lineTo(cx - r * 0.6f, cy + r)
        path.close()
    }

    private val tmp = RectF()
    private val bolt = Path()

    /**
     * Battery outline + fill. [h] is the body height. A charger in ([plugged]): a bolt in the middle. [light] 0 … 1:
     * a light running through the charge, from the empty end to its top, at that point of its run (-1: none).
     */
    fun battery(c: Canvas, x: Float, cy: Float, h: Float, pct: Int, charging: Boolean, color: Int, accent: Int, p: Paint,
                plugged: Boolean = false, light: Float = -1f) {
        val w = h * 2f
        val r = h * 0.25f
        p.style = Paint.Style.STROKE
        p.strokeWidth = h * 0.12f
        p.color = color
        tmp.set(x, cy - h / 2, x + w, cy + h / 2)
        c.drawRoundRect(tmp, r, r, p)
        p.style = Paint.Style.FILL
        tmp.set(x + w + h * 0.06f, cy - h * 0.2f, x + w + h * 0.2f, cy + h * 0.2f)
        c.drawRoundRect(tmp, h * 0.05f, h * 0.05f, p)
        val inset = h * 0.2f
        val fillW = (w - inset * 2) * (pct.coerceIn(0, 100) / 100f)
        p.color = when {
            charging -> accent
            pct <= 15 -> 0xFFE5484D.toInt()
            else -> color
        }
        tmp.set(x + inset, cy - h / 2 + inset, x + inset + fillW, cy + h / 2 - inset)
        c.drawRoundRect(tmp, r * 0.5f, r * 0.5f, p)
        if (light >= 0f && fillW > 0f) {
            val band = (w - inset * 2) * 0.22f
            val bx = x + inset - band + (fillW + band) * light.coerceAtMost(1f)
            c.save()
            c.clipRect(tmp)
            p.color = 0x8CFFFFFF.toInt()
            c.drawRect(bx, tmp.top, bx + band, tmp.bottom, p)
            c.restore()
        }
        if (plugged) {
            // The bolt, with a thin dark edge so it reads on the charge and on empty
            val bh = h * 0.96f
            val bw = bh * 0.78f
            val bcx = x + w / 2
            bolt.reset()
            bolt.moveTo(bcx + bw * 0.16f, cy - bh / 2)
            bolt.lineTo(bcx - bw * 0.46f, cy + bh * 0.09f)
            bolt.lineTo(bcx - bw * 0.03f, cy + bh * 0.09f)
            bolt.lineTo(bcx - bw * 0.16f, cy + bh / 2)
            bolt.lineTo(bcx + bw * 0.46f, cy - bh * 0.11f)
            bolt.lineTo(bcx + bw * 0.03f, cy - bh * 0.11f)
            bolt.close()
            p.style = Paint.Style.STROKE
            p.strokeWidth = h * 0.08f
            p.color = 0x99000000.toInt()
            c.drawPath(bolt, p)
            p.style = Paint.Style.FILL
            p.color = 0xFFFFFFFF.toInt()
            c.drawPath(bolt, p)
        }
    }
}

object Status {
    fun time(ctx: Context): String = android.text.format.DateFormat.getTimeFormat(ctx).format(Date())
    fun date(): String = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())

    /** (percent, charging) without registering any receiver. */
    fun battery(ctx: Context): Pair<Int, Boolean> {
        val bm = ctx.getSystemService(BatteryManager::class.java) ?: return 0 to false
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return pct.coerceIn(0, 100) to bm.isCharging
    }
}

/** Soft diagonal stripes, built from one tiny tile so it costs almost nothing. */
class StripeDrawable : Drawable() {
    private val paint = Paint()
    private var builtBg = 0
    private var builtStripe = 0

    override fun draw(canvas: Canvas) {
        val bg = Palette.bg()
        val st = Palette.stripe()
        if (paint.shader == null || bg != builtBg || st != builtStripe) {
            val s = 32
            val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(bg)
            val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st; strokeWidth = 9f }
            c.drawLine(-2f, s + 2f, s + 2f, -2f, lp)
            c.drawLine(-2f, 2f, 2f, -2f, lp)
            c.drawLine(s - 2f, s + 2f, s + 2f, s - 2f, lp)
            paint.shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            builtBg = bg
            builtStripe = st
        }
        canvas.drawRect(bounds, paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/** Draws a game tile: its box art if you have one, otherwise a colored card with the title. */
object TileDraw {
    private val clip = Path()
    private val cellClip = Path()
    private val p = Ui.paint()
    private val tp = Ui.textPaint(bold = true)
    private val src = Rect()
    private val pill = RectF()
    private val cell = RectF()

    /** Center-crop [bmp] into [r]. */
    private fun crop(c: Canvas, bmp: android.graphics.Bitmap, r: RectF) {
        val bw = bmp.width
        val bh = bmp.height
        val want = r.width() / r.height()
        if (bw.toFloat() / bh > want) {
            val w = (bh * want).toInt()
            src.set((bw - w) / 2, 0, (bw + w) / 2, bh)
        } else {
            val h = (bw / want).toInt()
            src.set(0, (bh - h) / 2, bw, (bh + h) / 2)
        }
        p.color = 0xFFFFFFFF.toInt()
        c.drawBitmap(bmp, src, r, p)
    }

    private val grad = Paint()
    private val gradMatrix = android.graphics.Matrix()
    private val gradCache = HashMap<Int, android.graphics.LinearGradient>()

    /**
     * A system folder tile. Its look (Y on the folder → Change icon):
     *  - Platform picture (default): the system's color, a picture of the kind of device
     *    (handheld, disc console, arcade …), its name, and the number of games.
     *  - Game covers: the first 4 games' covers in a 2×2 grid, like a phone folder.
     *  - Your own picture.
     */
    fun folder(c: Canvas, f: FolderItem, r: RectF, radius: Float, label: Boolean = true) {
        val icon = FolderIcons.get(f.sys.id)
        c.save()
        clip.reset()
        clip.addRoundRect(r, radius, radius, Path.Direction.CW)
        c.clipPath(clip)
        if (icon != null) {
            crop(c, icon, r)
        } else if (FolderIcons.style(f.sys.id) == FolderIcons.Style.PLATFORM) {
            // Top-to-bottom: system color → darker
            val g = gradCache.getOrPut(f.sys.color) {
                android.graphics.LinearGradient(0f, 0f, 0f, 1f, f.sys.color, darker(f.sys.color, 0.5f), android.graphics.Shader.TileMode.CLAMP)
            }
            gradMatrix.setScale(1f, r.height())
            gradMatrix.postTranslate(0f, r.top)
            g.setLocalMatrix(gradMatrix)
            grad.shader = g
            c.drawRect(r, grad)
            val u = min(r.width(), r.height())          // Free style: 2×1 / 1×2 tiles size things by the short side
            val sz = u * 0.56f
            val top = r.top + r.height() * 0.10f
            cell.set(r.centerX() - sz / 2, top, r.centerX() + sz / 2, top + sz)
            PlatformIcon.draw(c, f.sys.id, cell, darker(f.sys.color, 0.42f))
            tp.color = 0xFFFFFFFF.toInt()
            tp.textSize = u * 0.15f
            Ui.textCentered(c, Ui.ellipsize(f.sys.short, tp, r.width() * 0.86f), r.centerX(), r.top + r.height() * 0.84f, tp)
            if (label) {
                // Number of games, top right
                tp.textSize = u * 0.09f
                val n = f.count.toString()
                val ph = u * 0.13f
                val pw = tp.measureText(n) + ph * 0.9f
                pill.set(r.right - ph * 0.35f - pw, r.top + ph * 0.35f, r.right - ph * 0.35f, r.top + ph * 1.35f)
                p.color = 0x5A000000
                c.drawRoundRect(pill, ph / 2, ph / 2, p)
                Ui.textCentered(c, n, pill.centerX(), pill.centerY(), tp)
            }
            c.restore()
            return
        } else {
            p.color = darker(f.sys.color, 0.62f)
            c.drawRect(r, p)
            p.color = 0x1FFFFFFF
            c.drawRect(r.left, r.top, r.right, r.top + r.height() * 0.5f, p)      // soft shine on top
            val u = min(r.width(), r.height())          // a square of covers in the middle of any tile shape
            val pad = u * 0.11f
            val g = u * 0.055f
            val sz = (u - pad * 2 - g) / 2
            val cr = radius * 0.45f
            val ox = r.left + (r.width() - u) / 2
            val oy = r.top + (r.height() - u) / 2
            for (k in 0 until 4) {
                val x = ox + pad + (k % 2) * (sz + g)
                val y = oy + pad + (k / 2) * (sz + g)
                cell.set(x, y, x + sz, y + sz)
                val gi = f.games.getOrNull(k)
                val art = gi?.let { Art.tile(it.game) }
                if (art != null) {
                    c.save()
                    cellClip.reset()
                    cellClip.addRoundRect(cell, cr, cr, Path.Direction.CW)
                    c.clipPath(cellClip)
                    crop(c, art, cell)
                    c.restore()
                } else {
                    p.color = if (gi != null) f.sys.color else 0x26FFFFFF
                    c.drawRoundRect(cell, cr, cr, p)
                    if (gi != null) {
                        tp.color = 0xFFFFFFFF.toInt()
                        tp.textSize = sz * 0.2f
                        Ui.textCentered(c, Ui.ellipsize(gi.title, tp, sz * 0.9f), cell.centerX(), cell.centerY(), tp)
                    }
                }
            }
        }
        if (label) {
            // "PS2  24" pill, bottom left (like the system badge on game tiles)
            val u = min(r.width(), r.height())
            tp.textSize = u * 0.1f
            val text = "${f.sys.short}  ${f.count}"
            val tw = tp.measureText(text)
            val ph = u * 0.16f
            pill.set(r.left + ph * 0.4f, r.bottom - ph * 1.4f, r.left + ph * 0.4f + tw + ph, r.bottom - ph * 0.4f)
            p.color = f.sys.color
            c.drawRoundRect(pill, ph / 2, ph / 2, p)
            tp.color = 0xFFFFFFFF.toInt()
            Ui.textCentered(c, text, pill.centerX(), pill.centerY(), tp)
        }
        c.restore()
    }

    // ---- Free style tiles: 1×2 shows the tall grid (box art), 2×1 the background, 1×1 / 2×2 the square picture
    private const val SQUARE = 0
    private const val TALL = 1
    private const val WIDE = 2
    private fun shapeOf(r: RectF) = when {
        r.height() > r.width() * 1.35f -> TALL
        r.width() > r.height() * 1.35f -> WIDE
        else -> SQUARE
    }
    private val sub = Ui.textPaint(bold = false)
    private val shade = Paint()
    private val shadeMatrix = android.graphics.Matrix()
    private val shadeGrad = LinearGradient(0f, 0f, 0f, 1f, 0x00000000, 0xC4000000.toInt(), Shader.TileMode.CLAMP)

    /**
     * A game's tile picture in [r]. [shaped] (grid tiles): a 1×2 tile shows the tall grid, a 2×1 the background,
     * a big square tile the full-size square picture. Without it (the top screen's frames) the picture is just
     * cut to fit, as always.
     */
    fun game(c: Canvas, g: Game, r: RectF, radius: Float, badge: Boolean, title: Boolean = true, shaped: Boolean = false) {
        val title = title && !nameless
        val shape = if (shaped) shapeOf(r) else SQUARE
        c.save()
        clip.reset()
        clip.addRoundRect(r, radius, radius, Path.Direction.CW)
        c.clipPath(clip)
        if (shape == SQUARE) {
            face(c, g, r, badge, title, big = shaped && r.width() > 460f)
        } else {
            val sys = Systems.byId[g.system]
            // Only a picture that really has that shape (a square one would lose half of itself).
            // Square pictures only (Settings): always the square one, with the name beside / under it.
            val pic = if (LauncherState.squarePics) null
                      else if (shape == TALL) Art.box(g)?.takeIf { it.height >= it.width * 1.15f }
                      else Art.wide(g)?.takeIf { it.width >= it.height * 1.3f }
            if (pic != null) {
                crop(c, pic, r)
                if (shape == WIDE) { if (!nameless) nameOverlay(c, g, sys, r) }
                else if (badge && sys != null) sysPill(c, sys, r)
            } else if (shape == TALL) {
                // No tall grid yet: the square picture on top, the name under it
                val sq = RectF(r.left, r.top, r.right, r.top + r.width())
                face(c, g, sq, badge, title = false, big = false)
                namePanel(c, g, sys, RectF(r.left, sq.bottom, r.right, r.bottom), tall = true)
            } else {
                // No background yet: the square picture on the left, the name beside it
                val sq = RectF(r.left, r.top, r.left + r.height(), r.bottom)
                face(c, g, sq, badge, title = false, big = false)
                namePanel(c, g, sys, RectF(sq.right, r.top, r.right, r.bottom), tall = false)
            }
        }
        c.restore()
    }

    /** Under / beside the square picture on a 1×2 / 2×1 tile: the name, the system and the play time. */
    private fun namePanel(c: Canvas, g: Game, sys: GameSystem?, r: RectF, tall: Boolean) {
        p.color = Palette.card()
        c.drawRect(r, p)
        if (nameless) return
        val u = if (tall) r.width() else r.height()
        val pad = u * 0.08f
        tp.color = Palette.text()
        tp.textSize = u * if (tall) 0.115f else 0.13f
        val lines = Ui.wrap(g.title, tp, r.width() - pad * 2, if (tall) 3 else 2)
        val lh = tp.textSize * 1.2f
        sub.color = Palette.subText()
        sub.textSize = u * 0.085f
        val more = subLine(g, sys)
        val block = lines.size * lh + if (more.isNotEmpty()) sub.textSize * 1.6f else 0f
        var y = (if (tall) r.top + pad else r.centerY() - block / 2) + lh / 2
        for (l in lines) { Ui.textLeft(c, l, r.left + pad, y, tp); y += lh }
        if (more.isNotEmpty()) Ui.textLeft(c, Ui.ellipsize(more, sub, r.width() - pad * 2), r.left + pad, y - lh / 2 + sub.textSize * 1.1f, sub)
    }

    /** On a background picture: a soft shadow along the bottom with the name, the system and the play time. */
    private val widgetStrip = RectF()

    /** While a see-through widget's tile is drawn: without the name, [widgetName] writes it (else it's there twice). */
    var nameless = false

    /** A see-through Last played widget: the game's name and play time stay readable along the bottom. */
    fun widgetName(c: Canvas, g: Game, r: RectF, radius: Float) {
        val sh = min(r.height(), kotlin.math.max(r.width(), r.height()) * 0.42f)
        widgetStrip.set(r.left, r.bottom - sh, r.right, r.bottom)
        c.save()
        clip.reset()
        clip.addRoundRect(r, radius, radius, Path.Direction.CW)
        c.clipPath(clip)
        nameOverlay(c, g, Systems.byId[g.system], widgetStrip)
        c.restore()
    }

    private fun nameOverlay(c: Canvas, g: Game, sys: GameSystem?, r: RectF) {
        val h = r.height()
        val top = r.top + h * 0.42f
        shadeMatrix.setScale(1f, r.bottom - top)
        shadeMatrix.postTranslate(0f, top)
        shadeGrad.setLocalMatrix(shadeMatrix)
        shade.shader = shadeGrad
        c.drawRect(r.left, top, r.right, r.bottom, shade)
        val pad = h * 0.08f
        val more = subLine(g, sys)
        tp.color = 0xFFFFFFFF.toInt()
        tp.textSize = h * 0.15f
        sub.color = 0xD9FFFFFF.toInt()
        sub.textSize = h * 0.095f
        val subY = r.bottom - h * 0.11f
        val nameY = if (more.isNotEmpty()) subY - h * 0.15f else r.bottom - h * 0.14f
        Ui.textLeft(c, Ui.ellipsize(g.title, tp, r.width() - pad * 2), r.left + pad, nameY, tp)
        if (more.isNotEmpty()) Ui.textLeft(c, Ui.ellipsize(more, sub, r.width() - pad * 2), r.left + pad, subY, sub)
    }

    private fun subLine(g: Game, sys: GameSystem?): String {
        val kind = if (g.isApp) g.appKind else sys?.short ?: ""
        val ms = PlayTime.total(g.key)
        return if (ms >= 60_000L) (if (kind.isEmpty()) "" else "$kind · ") + PlayTime.totalText(ms) else kind
    }

    /** The system badge (bottom left), sized by the tile's short side. */
    private fun sysPill(c: Canvas, sys: GameSystem, r: RectF) {
        val u = min(r.width(), r.height())
        tp.textSize = u * 0.1f
        val tw = tp.measureText(sys.short)
        val ph = u * 0.16f
        pill.set(r.left + ph * 0.4f, r.bottom - ph * 1.4f, r.left + ph * 0.4f + tw + ph, r.bottom - ph * 0.4f)
        p.color = sys.color
        c.drawRoundRect(pill, ph / 2, ph / 2, p)
        tp.color = 0xFFFFFFFF.toInt()
        Ui.textCentered(c, sys.short, pill.centerX(), pill.centerY(), tp)
    }

    /** A game's face in [r] (already clipped): its picture cut to fit, else its card. */
    private fun face(c: Canvas, g: Game, r: RectF, badge: Boolean, title: Boolean, big: Boolean) {
        val sys = Systems.byId[g.system]
        val color = sys?.color ?: 0xFF90A4AE.toInt()
        // A big (2×2) grid tile uses the full-size square picture, so it stays sharp
        val art = if (big) Art.square(g) ?: Art.tile(g) else Art.tile(g)
        if (art != null) {
            // Center-crop the cover into the square tile.
            val bw = art.width
            val bh = art.height
            val want = r.width() / r.height()
            if (bw.toFloat() / bh > want) {
                val w = (bh * want).toInt()
                src.set((bw - w) / 2, 0, (bw + w) / 2, bh)
            } else {
                val h = (bw / want).toInt()
                src.set(0, (bh - h) / 2, bw, (bh + h) / 2)
            }
            p.color = 0xFFFFFFFF.toInt()
            c.drawBitmap(art, src, r, p)
            if (badge && sys != null) {
                tp.textSize = r.height() * 0.1f
                val tw = tp.measureText(sys.short)
                val ph = r.height() * 0.16f
                pill.set(r.left + ph * 0.4f, r.bottom - ph * 1.4f, r.left + ph * 0.4f + tw + ph, r.bottom - ph * 0.4f)
                p.color = color
                c.drawRoundRect(pill, ph / 2, ph / 2, p)
                tp.color = 0xFFFFFFFF.toInt()
                Ui.textCentered(c, sys.short, pill.centerX(), pill.centerY(), tp)
            }
        } else if (g.isApp) {
            // Android / Windows game without art yet: its own icon, with the name under it.
            p.color = Palette.card()
            c.drawRect(r, p)
            val band = r.height() * 0.22f
            p.color = color
            c.drawRect(r.left, r.top, r.right, r.top + band, p)
            tp.color = 0xFFFFFFFF.toInt()
            tp.textSize = r.height() * 0.1f
            Ui.textCentered(c, g.appKind, r.centerX(), r.top + band / 2, tp)
            val icon = LauncherState.appFor(g)?.icon
            val isz = r.height() * if (title) 0.4f else 0.5f
            val iy = r.top + band + (r.height() - band) * (if (title) 0.42f else 0.5f)
            if (icon != null) c.drawBitmap(icon, null, RectF(r.centerX() - isz / 2, iy - isz / 2, r.centerX() + isz / 2, iy + isz / 2), p)
            if (title) {
                tp.color = Palette.text()
                tp.textSize = r.height() * 0.095f
                Ui.textCentered(c, Ui.ellipsize(g.title, tp, r.width() * 0.86f), r.centerX(), r.bottom - r.height() * 0.12f, tp)
            }
        } else if (!title) {
            // Small spot (bottom screen card): solid system color with its short name.
            p.color = color
            c.drawRect(r, p)
            tp.color = 0xFFFFFFFF.toInt()
            tp.textSize = r.height() * 0.22f
            Ui.textCentered(c, sys?.short ?: "?", r.centerX(), r.centerY(), tp)
        } else {
            p.color = Palette.card()
            c.drawRect(r, p)
            val band = r.height() * 0.3f
            p.color = color
            c.drawRect(r.left, r.top, r.right, r.top + band, p)
            tp.color = 0xFFFFFFFF.toInt()
            tp.textSize = r.height() * 0.13f
            Ui.textCentered(c, sys?.short ?: "?", r.centerX(), r.top + band / 2, tp)
            run {
                tp.color = Palette.text()
                tp.textSize = r.height() * 0.105f
                val lines = Ui.wrap(g.title, tp, r.width() * 0.84f, 3)
                val lh = tp.textSize * 1.25f
                var y = r.top + band + (r.height() - band - lines.size * lh) / 2 + lh / 2
                for (l in lines) {
                    Ui.textCentered(c, l, r.centerX(), y, tp)
                    y += lh
                }
            }
        }
    }
}

/**
 * Bottom-screen background (also around the Card on the top screen), chosen in
 * Settings → Look & sound → Bottom screen:
 *   Match top screen (default) · Blurred game art · Plain · Stripes · System color ·
 *   Departure board · Galaxy · Underwater · Storybook · Treasure map · Paper cut-out
 *   (these come with their top-screen styles).
 * Every style follows the shared theme (dark / light) and the selected game, so the two screens match.
 */
class BackdropDrawable : Drawable() {
    private val stripes = StripeDrawable()
    private val washPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dim = Paint().apply { color = 0xC7000000.toInt() }
    private val oledDim = Paint().apply { color = 0xEE000000.toInt() }
    private val dst = RectF()

    private val grad = Paint()

    private val frost = Paint().apply { color = 0xB8FFFFFF.toInt() }
    /** The skins' backgrounds (stars, parchment, dots, hills …) are drawn once and kept. */
    private val kept = Cached("backdrop")

    /** Changes with the selected game (its art or its system's color), so it has to be redrawn when you move. */
    fun followsSelection(): Boolean = Skins.bottom()?.let { it.bgFollowsSelection } ?: when (LauncherState.bottomLook) {
        LauncherState.BottomStyle.ART, LauncherState.BottomStyle.COLOR -> true
        else -> false
    }

    /** Shows game art (redraw when pictures load). */
    fun usesArt(): Boolean = Skins.bottom() == null && LauncherState.bottomLook == LauncherState.BottomStyle.ART

    /** Behind the top screen: follows a style you're looking at in Settings (a preview), too. */
    var top = false

    /** The bottom screen's wallpaper instead of the look's background while it's on (not in Settings' pictures of the looks). */
    var wallpaper = true
    private val wallRect = RectF()

    override fun draw(canvas: Canvas) {
        if (!top && wallpaper) {
            wallRect.set(bounds)
            if (Wallpapers.drawBehind(canvas, wallRect, Wallpapers.Screen.BOTTOM)) return
        }
        if (top && LauncherState.drawingAs == null) LauncherState.drawAs(LauncherState.shownTop) { drawLook(canvas) }
        else drawLook(canvas)
    }

    private fun drawLook(canvas: Canvas) {
        val st = LauncherState
        val tone = st.uiTone
        val item = st.selectedItem()
        val tint = (item as? GameItem)?.system?.color ?: (item as? FolderItem)?.sys?.color ?: st.accent
        Skins.bottom()?.let { skin ->
            // Galaxy, Underwater, Storybook, Treasure map, Paper cut-out: the skin paints it
            val b = bounds
            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            kept.draw(canvas, b.width(), b.height(), Triple(skin, skin.bgKey(), st.theme)) { skin.background(it, b.width().toFloat(), b.height().toFloat()) }
            canvas.restore()
            return
        }
        when (st.bottomLook) {
            LauncherState.BottomStyle.BOARD, LauncherState.BottomStyle.MATCH -> canvas.drawColor(Board.BG)
            LauncherState.BottomStyle.GALAXY, LauncherState.BottomStyle.SEA, LauncherState.BottomStyle.BOOK,
            LauncherState.BottomStyle.MAP, LauncherState.BottomStyle.PAPER, LauncherState.BottomStyle.SECRET,
            LauncherState.BottomStyle.METRO, LauncherState.BottomStyle.KAWAII, LauncherState.BottomStyle.POSTCARD,
            LauncherState.BottomStyle.TERMINAL, LauncherState.BottomStyle.VHS,
            LauncherState.BottomStyle.TERMINAL_WINDOWS, LauncherState.BottomStyle.VHS_BOXES ->
                canvas.drawColor(Palette.bg())   // (drawn by the skin above)
            LauncherState.BottomStyle.STRIPES -> { stripes.bounds = bounds; stripes.draw(canvas) }
            LauncherState.BottomStyle.PLAIN -> canvas.drawColor(Palette.bg())
            LauncherState.BottomStyle.COLOR -> colorWash(canvas, tint, tone)
            LauncherState.BottomStyle.ART -> {
                val wash = Art.backWash(item)
                if (wash == null) { colorWash(canvas, tint, tone); return }   // no art yet: the system's color
                val b = bounds
                val s = maxOf(b.width().toFloat() / wash.width, b.height().toFloat() / wash.height)
                val w = wash.width * s
                val h = wash.height * s
                dst.set(b.exactCenterX() - w / 2, b.exactCenterY() - h / 2, b.exactCenterX() + w / 2, b.exactCenterY() + h / 2)
                canvas.drawColor(Palette.bg())
                canvas.drawBitmap(wash, null, dst, washPaint)
                // dark: dimmed · light: frosted · OLED: almost black (a hint of the art)
                canvas.drawRect(b, when (tone) { Tone.LIGHT -> frost; Tone.DARK -> dim; Tone.OLED -> oledDim })
            }
        }
    }

    /** The selected game's system color as a soft gradient: pale in Light, deep in Dark, fading to black in OLED. */
    private fun colorWash(canvas: Canvas, tint: Int, tone: Tone) {
        val b = bounds
        val (a, z) = when (tone) {
            Tone.LIGHT -> lighter(tint, 0.72f) to lighter(tint, 0.9f)
            Tone.DARK -> darker(tint, 0.45f) to darker(tint, 0.14f)
            Tone.OLED -> darker(tint, 0.3f) to 0xFF000000.toInt()
        }
        grad.shader = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), a, z, Shader.TileMode.CLAMP)
        canvas.drawRect(b, grad)
        if (tone == Tone.DARK) canvas.drawColor(0x40000000)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/** "1 picture", "2 pictures". */
fun counted(n: Int, one: String) = "$n $one" + if (n == 1) "" else "s"

/** Same color, mixed toward white (f = 0 → same, 1 → white). */
fun lighter(color: Int, f: Float): Int {
    fun ch(s: Int) = ((((color shr s) and 0xFF) + (255 - ((color shr s) and 0xFF)) * f).toInt().coerceIn(0, 255)) shl s
    return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
}

/** Same color, darker (f = 0..1). */
fun darker(color: Int, f: Float): Int {
    val r = ((color shr 16 and 0xFF) * f).toInt()
    val g = ((color shr 8 and 0xFF) * f).toInt()
    val b = ((color and 0xFF) * f).toInt()
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
