package com.twin.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The Clock widget's looks (Edit → a Clock → Look): Plain (as before), Match the top screen, or one of 22 styles.
 * Each Clock keeps its own choice (style and font, see [ClockFonts]), saved by its widget id.
 */
object ClockLooks {
    enum class Style(val code: String, val num: Int, val label: String) {
        SHOWCASE("showcase", 1, "Showcase"),
        CARD("card", 2, "Card"),
        GLASS("glass", 3, "Glass card"),
        BOARD("board", 4, "Departure board"),
        GALAXY("galaxy", 5, "Galaxy"),
        SEA("sea", 6, "Underwater"),
        BOOK("book", 7, "Storybook"),
        MAP("map", 8, "Treasure map"),
        PAPER("paper", 9, "Paper cut-out"),
        SECRET("secret", 10, "Secret file"),
        METRO("metro", 11, "Metro map"),
        KAWAII("kawaii", 12, "Kawaii pastel"),
        POSTCARD("postcard", 13, "Postcard"),
        TERMINAL("terminal", 14, "Terminal"),
        VHS("vhs", 15, "Video store"),
        FLIP("flip", 16, "Flip clock"),
        ANALOG("analog", 17, "Analog"),
        LCD("lcd", 18, "LCD"),
        WORDS("words", 19, "Word clock"),
        LED("led", 20, "LED dots"),
        TEAR("tear", 21, "Tear-off calendar"),
        ARC("arc", 22, "Day & night arc"),
    }

    /** As before 0.9.600 (the card of the bottom look, its text colors). */
    const val PLAIN = "plain"
    /** The style of the top screen in use (1–15). */
    const val MATCH = "match"

    /** The style a Clock with style choice [code] draws in now; null = Plain. */
    fun resolve(code: String): Style? = when (code) {
        MATCH -> forTop(LauncherState.drawingAs ?: LauncherState.topStyle)
        else -> Style.entries.firstOrNull { it.code == code }
    }

    fun forTop(t: LauncherState.TopStyle): Style = when (t) {
        LauncherState.TopStyle.SHOWCASE -> Style.SHOWCASE
        LauncherState.TopStyle.CARD -> Style.CARD
        LauncherState.TopStyle.GLASS -> Style.GLASS
        LauncherState.TopStyle.BOARD -> Style.BOARD
        LauncherState.TopStyle.GALAXY -> Style.GALAXY
        LauncherState.TopStyle.SEA -> Style.SEA
        LauncherState.TopStyle.BOOK -> Style.BOOK
        LauncherState.TopStyle.MAP -> Style.MAP
        LauncherState.TopStyle.PAPER -> Style.PAPER
        LauncherState.TopStyle.SECRET -> Style.SECRET
        LauncherState.TopStyle.METRO -> Style.METRO
        LauncherState.TopStyle.KAWAII -> Style.KAWAII
        LauncherState.TopStyle.POSTCARD -> Style.POSTCARD
        LauncherState.TopStyle.TERMINAL -> Style.TERMINAL
        LauncherState.TopStyle.VHS -> Style.VHS
    }

    /** The name of style choice [code] ("Plain (as before)", "Match the top screen", "5 · Galaxy"). */
    fun name(code: String): String = when (code) {
        MATCH -> "Match the top screen"
        else -> Style.entries.firstOrNull { it.code == code }?.let { "${it.num} · ${it.label}" } ?: "Plain (as before)"
    }

    // ---- saved per widget: "style|font" (LauncherState, "clock:<widget id>"); nothing saved = Plain, the style's own font

    private val cache = HashMap<String, Pair<String, String>>()

    /** The style and font codes in a saved "style|font" ([v], anything after them is ignored; unknown = Plain, the style's own font). */
    fun parse(v: String): Pair<String, String> {
        val parts = v.split('|')
        val s = parts[0].trim()
        val f = parts.getOrElse(1) { "" }.trim()
        val style = if (s == MATCH || Style.entries.any { it.code == s }) s else PLAIN
        val font = if (ClockFonts.all.any { it.code == f }) f else ClockFonts.OWN
        return style to font
    }

    /** A style and font as saved ("style|font"; Plain with the style's own font = ""). */
    fun join(style: String, font: String): String =
        if (style == PLAIN && font == ClockFonts.OWN) "" else "$style|$font"

    /** A style's corners as a share of the app's corner setting: a little squarer or rounder as the style is. */
    fun cornerK(style: Style): Float = when (style) {
        Style.BOARD, Style.SECRET, Style.VHS -> 0.45f
        Style.POSTCARD, Style.TERMINAL -> 0.3f
        Style.BOOK, Style.MAP -> 0.65f
        Style.KAWAII -> 1.25f
        else -> 1f
    }

    /** Widget [id]'s style and font codes. */
    fun of(id: String): Pair<String, String> = cache.getOrPut(id) { parse(LauncherState.clockLook(id)) }

    /** Give widget [id] style [style] and / or font [font] (null = keep). */
    fun set(id: String, style: String? = null, font: String? = null) {
        val (s0, f0) = of(id)
        val s = style ?: s0
        val f = font ?: f0
        cache[id] = s to f
        LauncherState.setClockLook(id, join(s, f))
    }

    /** Widget [id] is gone. */
    fun forget(id: String) {
        cache.remove(id)
        LauncherState.setClockLook(id, "")
    }
}

/**
 * Fonts for the Clock widget. A = each style's own lettering; B–K are built into Android; L–AI come with the app
 * (assets/fonts, their licences in assets/fonts/licenses).
 */
object ClockFonts {
    class Font(val code: String, val letter: String, val label: String,
               val family: String? = null, val bold: Boolean = false, val asset: String? = null, val weight: Int = 0)

    const val OWN = "own"

    val all = listOf(
        Font(OWN, "A", "The style's own"),
        Font("bold", "B", "Bold", "sans-serif-black"),
        Font("regular", "C", "Regular", "sans-serif"),
        Font("thin", "D", "Thin", "sans-serif-thin"),
        Font("condensed", "E", "Condensed", "sans-serif-condensed", bold = true),
        Font("serif", "F", "Serif", "serif", bold = true),
        Font("mono", "G", "Mono", "monospace", bold = true),
        Font("typewriter", "H", "Typewriter", "serif-monospace"),
        Font("casual", "I", "Casual", "casual"),
        Font("script", "J", "Script", "cursive", bold = true),
        Font("smallcaps", "K", "Small caps", "sans-serif-smallcaps"),
        Font("pixel", "L", "Pixel", asset = "pixel"),
        Font("digital", "M", "Digital", asset = "digital", weight = 700),
        Font("tall", "N", "Tall", asset = "tall"),
        Font("rounded", "O", "Rounded", asset = "rounded"),
        Font("comic", "P", "Comic book", asset = "comic"),
        Font("cartoon", "Q", "Cartoon", asset = "cartoon"),
        Font("bouncy", "R", "Bouncy cartoon", asset = "bouncy"),
        Font("chunky", "S", "Chunky", asset = "chunky"),
        Font("bubble", "T", "Bubble letters", asset = "bubble"),
        Font("drip", "U", "Spooky drip", asset = "drip"),
        Font("neon", "V", "Neon tubes", asset = "neon"),
        Font("scifi", "W", "Sci-fi", asset = "scifi"),
        Font("shade", "X", "3D shade", asset = "shade"),
        Font("outline", "Y", "3D outline", asset = "outline"),
        Font("marker", "Z", "Marker", asset = "marker"),
        Font("kid", "AA", "Kid's handwriting", asset = "kid"),
        Font("pirate", "AB", "Pirate", asset = "pirate"),
        Font("gothic", "AC", "Gothic", asset = "gothic"),
        Font("fantasy", "AD", "Fantasy", asset = "fantasy"),
        Font("glitch", "AE", "Glitch", asset = "glitch"),
        Font("wetpaint", "AF", "Wet paint", asset = "wetpaint"),
        Font("western", "AG", "Western", asset = "western"),
        Font("stencil", "AH", "Stencil", asset = "stencil"),
        Font("retro", "AI", "Retro script", asset = "retro"),
    )

    fun byCode(code: String): Font = all.firstOrNull { it.code == code } ?: all[0]

    /** "P · Comic book" */
    fun name(code: String): String = byCode(code).let { "${it.letter} · ${it.label}" }

    /** Made when first used, kept. */
    private val faces = HashMap<String, Typeface?>()

    /** Loads a font file that comes with the app (tests put their own here). */
    var loader: (Font) -> Typeface? = { f ->
        val am = LauncherState.appContext.assets
        val b = Typeface.Builder(am, "fonts/${f.asset}.ttf")
        if (f.weight > 0) b.setFontVariationSettings("'wght' ${f.weight}")
        b.build()
    }

    /** The typeface of font [code]; null = the style's own (A), or a font that couldn't be read (then the style's own). */
    fun face(code: String): Typeface? {
        if (code == OWN) return null
        if (faces.containsKey(code)) return faces[code]
        val f = byCode(code)
        val t: Typeface? = try {
            when {
                f.asset != null -> loader(f)
                f.family != null -> Typeface.create(f.family, if (f.bold) Typeface.BOLD else Typeface.NORMAL)
                else -> null
            }
        } catch (e: Exception) { null }
        faces[code] = t
        return t
    }
}

/**
 * Draws a Clock widget in one of the [ClockLooks.Style]s (one per grid view: it keeps its paints). The widget's
 * transparency fades the style's background (card, paper, cells, space, water, decorations); the time, the date and
 * stickers stay. From 60 % a thin outline goes round the time and date (no blur, no shadow).
 */
class ClockFace {

    /** The time and date to show (the device's language and 12 / 24 hour setting). */
    class Moment(
        val hour: Int, val minute: Int,
        /** "1:03" / "13:03" */
        val time: String,
        /** "Fri 4 Dec" */
        val date: String,
        /** "Friday", "Fri", 4, "December", "Dec" */
        val day: String, val dayShort: String, val dayNum: Int, val month: String, val monthShort: String,
        /** The device's language is English (ordinals, the word clock). */
        val english: Boolean,
    ) {
        /** "1" and "03" (hour and minutes, for clocks that show them apart). */
        val hh: String = time.substringBefore(':')
        val mm: String = if (time.contains(':')) time.substringAfter(':') else ""
        /** Two-digit hour ("01"), for flip cells. */
        val hh2: String get() = if (hh.length == 1) "0$hh" else hh

        companion object {
            /** Now (the device's language and 12 / 24 hour setting). */
            fun now(ctx: Context): Moment {
                val now = java.util.Date()
                val cal = java.util.Calendar.getInstance()
                cal.time = now
                fun f(p: String) = android.text.format.DateFormat.format(p, now).toString()
                val h24 = android.text.format.DateFormat.is24HourFormat(ctx)
                return Moment(
                    cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE),
                    f(if (h24) "HH:mm" else "h:mm"), f("EEE d MMM"), f("EEEE"), f("EEE"),
                    cal.get(java.util.Calendar.DAY_OF_MONTH), f("MMMM"), f("MMM"),
                    java.util.Locale.getDefault().language == "en")
            }
        }
    }

    companion object {
        private val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
        private val REG: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        private val BLACK: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        private val MONO: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        private val MONO_REG: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        private val SERIF_B: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        private val SERIF_I: Typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        private const val WIDE = 0
        private const val SQUARE = 1
        private const val TALL = 2
        private const val DARK_EDGE = 0xCC000000.toInt()

        /** 7-segment digits (a b c d e f g). */
        private val SEG = intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F)

        /** 5 × 7 dot digits, rows top to bottom (bit 4 = left). */
        private val DOTS = arrayOf(
            intArrayOf(14, 17, 19, 21, 25, 17, 14), intArrayOf(4, 12, 4, 4, 4, 4, 14),
            intArrayOf(14, 17, 1, 2, 4, 8, 31), intArrayOf(14, 17, 1, 6, 1, 17, 14),
            intArrayOf(2, 6, 10, 18, 31, 2, 2), intArrayOf(31, 16, 30, 1, 1, 17, 14),
            intArrayOf(6, 8, 16, 30, 17, 17, 14), intArrayOf(31, 1, 2, 4, 8, 8, 8),
            intArrayOf(14, 17, 17, 14, 17, 17, 14), intArrayOf(14, 17, 17, 15, 1, 2, 12),
        )

        private val HOURS = arrayOf("TWELVE", "ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN", "EIGHT", "NINE", "TEN", "ELEVEN")
        private const val FILL = "KZXVBYWGPMLRDUCHN"

        fun lum(c: Int) = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corners = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    private val path = Path()
    private val path2 = Path()
    private val rf = RectF()
    private val rf2 = RectF()
    private val tb = Rect()

    // What is being drawn (set by draw)
    private lateinit var c: Canvas
    private lateinit var r: RectF
    private lateinit var m: Moment
    private var font: Typeface? = null
    private var accent = 0
    private var halo = false
    private var shape = WIDE
    private var L = 0f
    private var T = 0f
    private var W = 1f
    private var H = 1f
    /** The short side: the size of decorations. */
    private var U = 1f
    // Wide: the mockup's 400 × 190 px → the widget
    private var kx = 1f
    private var ky = 1f
    private var k = 1f

    /**
     * Draw [style] in [r] (corner radius [rad]) at [see] % transparency. [font]: a font from [ClockFonts]
     * for the time and date (null = the style's own); [accent]: the app's accent color.
     */
    fun draw(c: Canvas, r: RectF, style: ClockLooks.Style, m: Moment, font: Typeface?, accent: Int, see: Int, rad: Float) {
        this.c = c
        this.r = r
        this.m = m
        this.font = font
        this.accent = accent
        L = r.left; T = r.top; W = max(1f, r.width()); H = max(1f, r.height())
        U = min(W, H)
        shape = if (W >= H * 1.45f) WIDE else if (H >= W * 1.45f) TALL else SQUARE
        kx = W / 400f; ky = H / 190f; k = min(kx, ky)
        val see0 = see.coerceIn(0, 100)
        val keep = 100 - see0
        halo = see0 >= 60
        val rr = rad.coerceIn(0f, U / 2f)
        if (keep > 0) {
            val save = c.saveLayerAlpha(r.left, r.top, r.right, r.bottom, keep * 255 / 100)
            paint(style, true, rr)
            // Round the corners (smooth edges, whatever the decorations drew)
            path.reset()
            path.fillType = Path.FillType.EVEN_ODD
            path.addRect(r, Path.Direction.CW)
            path.addRoundRect(r, rr, rr, Path.Direction.CW)
            c.drawPath(path, corners)
            path.fillType = Path.FillType.WINDING
            c.restoreToCount(save)
        }
        val save = c.save()
        paint(style, false, rr)
        c.restoreToCount(save)
        fill.shader = null
        line.pathEffect = null
    }

    private fun paint(style: ClockLooks.Style, bg: Boolean, rad: Float) {
        fill.shader = null
        fill.style = Paint.Style.FILL
        line.pathEffect = null
        line.strokeCap = Paint.Cap.BUTT
        line.strokeJoin = Paint.Join.MITER
        when (style) {
            ClockLooks.Style.SHOWCASE -> showcase(bg)
            ClockLooks.Style.CARD -> card(bg)
            ClockLooks.Style.GLASS -> glass(bg, rad)
            ClockLooks.Style.BOARD -> board(bg)
            ClockLooks.Style.GALAXY -> galaxy(bg)
            ClockLooks.Style.SEA -> sea(bg, rad)
            ClockLooks.Style.BOOK -> book(bg)
            ClockLooks.Style.MAP -> map(bg)
            ClockLooks.Style.PAPER -> paper(bg)
            ClockLooks.Style.SECRET -> secret(bg, rad)
            ClockLooks.Style.METRO -> metro(bg)
            ClockLooks.Style.KAWAII -> kawaii(bg)
            ClockLooks.Style.POSTCARD -> postcard(bg)
            ClockLooks.Style.TERMINAL -> terminal(bg)
            ClockLooks.Style.VHS -> vhs(bg, rad)
            ClockLooks.Style.FLIP -> flip(bg)
            ClockLooks.Style.ANALOG -> analog(bg)
            ClockLooks.Style.LCD -> lcd(bg, rad)
            ClockLooks.Style.WORDS -> words(bg)
            ClockLooks.Style.LED -> led(bg)
            ClockLooks.Style.TEAR -> tear(bg)
            ClockLooks.Style.ARC -> arc(bg)
        }
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /** Mockup x / y (wide, 400 × 190) → the widget. */
    private fun X(px: Float) = L + px * kx
    private fun Y(py: Float) = T + py * ky
    private fun S(v: Float) = v * k

    /** The chosen font, or the style's own [own]. */
    private fun f(own: Typeface): Typeface = font ?: own

    /** The outline for ink [ink] when it's needed (60 % and more): dark on light ink, [light] on dark ink. */
    private fun edge(ink: Int, light: Int = 0xFFF4F4F4.toInt()): Int = if (!halo) 0 else if (lum(ink) > 140) DARK_EDGE else light

    /**
     * How wide [s] is at size 100: from the start or the ink's left edge (whichever is further left) to the end or
     * the ink's right edge (glitch, drip and script fonts draw outside their letters' boxes).
     */
    private fun wide100(s: String, face: Typeface, spacing: Float): Float {
        tp.typeface = face
        tp.letterSpacing = spacing
        tp.textSize = 100f
        val adv = tp.measureText(s)
        if (spacing != 0f || s.isEmpty()) return adv
        tp.getTextBounds(s, 0, s.length, tb)
        return max(adv, tb.right.toFloat()) - min(0f, tb.left.toFloat())
    }

    /** Text size for [s]: its [ref] characters at most [cap] px tall, and [s] at most [maxW] wide. */
    private fun fit(s: String, face: Typeface, maxW: Float, cap: Float, ref: String = "0", spacing: Float = 0f): Float {
        tp.typeface = face
        tp.letterSpacing = 0f
        tp.textSize = 100f
        tp.getTextBounds(ref, 0, ref.length, tb)
        val ch = if (tb.height() > 0) tb.height().toFloat() else 70f
        val tw = max(1f, wide100(s, face, spacing))
        return max(1f, 100f * min(max(0f, cap) / ch, max(0f, maxW) / tw))
    }

    /** How tall [ref] is in [face] at [size]. */
    private fun capOf(face: Typeface, size: Float, ref: String = "0"): Float {
        tp.typeface = face
        tp.letterSpacing = 0f
        tp.textSize = 100f
        tp.getTextBounds(ref, 0, ref.length, tb)
        return (if (tb.height() > 0) tb.height().toFloat() else 70f) * size / 100f
    }

    /** How wide [s] is in [face] at [size] (see [wide100]). */
    private fun widthOf(s: String, face: Typeface, size: Float, spacing: Float = 0f): Float = wide100(s, face, spacing) * size / 100f

    /** The ink of [s] at [size]: (top, bottom) from the baseline (top is negative). */
    private fun inkV(s: String, face: Typeface, size: Float): FloatArray {
        tp.typeface = face
        tp.letterSpacing = 0f
        tp.textSize = 100f
        tp.getTextBounds(s, 0, s.length, tb)
        if (tb.height() <= 0) return floatArrayOf(-0.7f * size, 0f)
        return floatArrayOf(tb.top * size / 100f, tb.bottom * size / 100f)
    }

    /** Where the baseline goes for [ref]'s characters to be centred on [cy]. */
    private fun baseFor(face: Typeface, size: Float, cy: Float, ref: String): Float {
        tp.typeface = face
        tp.letterSpacing = 0f
        tp.textSize = 100f
        tp.getTextBounds(ref, 0, ref.length, tb)
        val mid = if (tb.height() > 0) (tb.top + tb.bottom) / 2f else -35f
        return cy - mid * size / 100f
    }

    /**
     * [s] at [size] with its [ref] characters centred on [cy]; [outline] (with [ow] × the size): a line round it
     * first (0 = none).
     */
    private fun say(s: String, face: Typeface, size: Float, x: Float, cy: Float, ink: Int,
                    align: Paint.Align = Paint.Align.CENTER, outline: Int = 0, ref: String = "0",
                    spacing: Float = 0f, ow: Float = 0.06f) {
        sayAt(s, face, size, x, baseFor(face, size, cy, ref), ink, align, outline, spacing, ow)
    }

    /** [s] on baseline [base]; its ink kept where [align] says (centred on [x], starting at [x] or ending at [x]). */
    private fun sayAt(s: String, face: Typeface, size: Float, x: Float, base: Float, ink: Int,
                      align: Paint.Align, outline: Int, spacing: Float, ow: Float) {
        tp.typeface = face
        tp.textSize = size
        tp.letterSpacing = spacing
        tp.textAlign = align
        var dx = 0f
        if (spacing == 0f && s.isNotEmpty()) {
            tp.textAlign = Paint.Align.LEFT
            val adv = tp.measureText(s)
            tp.getTextBounds(s, 0, s.length, tb)
            dx = when (align) {
                Paint.Align.LEFT -> -min(0f, tb.left.toFloat())
                Paint.Align.RIGHT -> -max(0f, tb.right - adv)
                else -> adv / 2f - (tb.left + tb.right) / 2f
            }
            tp.textAlign = align
        }
        if (outline != 0) {
            tp.style = Paint.Style.STROKE
            tp.strokeJoin = Paint.Join.ROUND
            tp.strokeWidth = max(2.5f, size * ow)
            tp.color = outline
            c.drawText(s, x + dx, base, tp)
            tp.style = Paint.Style.FILL
        }
        tp.color = ink
        c.drawText(s, x + dx, base, tp)
        tp.letterSpacing = 0f
    }

    /**
     * The time in [box]: one line, or the hour over the minutes when [twoLines]. Sized by its digits; fonts whose
     * ink reaches further (drips, tails) are made smaller and kept in the box. Returns the height it used.
     */
    private fun timeIn(box: RectF, face: Typeface, ink: Int, light: Int, twoLines: Boolean,
                       align: Paint.Align = Paint.Align.CENTER, outline: Int = 0, ow: Float = 0.06f, capMax: Float = Float.MAX_VALUE): Float {
        val x = when (align) { Paint.Align.LEFT -> box.left; Paint.Align.RIGHT -> box.right; else -> box.centerX() }
        val o = if (outline != 0) outline else edge(ink, light)
        val slack = box.height() * 0.04f
        if (twoLines && m.mm.isNotEmpty()) {
            val gap = box.height() * 0.08f
            var size = min(fit(m.hh, face, box.width(), min(capMax, (box.height() - gap) / 2f)),
                fit(m.mm, face, box.width(), min(capMax, (box.height() - gap) / 2f)))
            var a = inkV(m.hh, face, size)
            var b = inkV(m.mm, face, size)
            val need = (a[1] - a[0]) + gap + (b[1] - b[0])
            if (need > box.height() + slack * 2) {
                size *= (box.height() + slack * 2 - gap) / max(1f, need - gap)
                a = inkV(m.hh, face, size)
                b = inkV(m.mm, face, size)
            }
            val h1 = a[1] - a[0]
            val total = h1 + gap + (b[1] - b[0])
            val top = box.centerY() - total / 2f
            sayAt(m.hh, face, size, x, top - a[0], ink, align, o, 0f, ow)
            sayAt(m.mm, face, size, x, top + h1 + gap - b[0], ink, align, o, 0f, ow)
            return total
        }
        var size = fit(m.time, face, box.width(), min(capMax, box.height()))
        var v = inkV(m.time, face, size)
        if (v[1] - v[0] > box.height() + slack * 2) {
            size *= (box.height() + slack * 2) / (v[1] - v[0])
            v = inkV(m.time, face, size)
        }
        var base = baseFor(face, size, box.centerY(), "0")
        if (base + v[0] < box.top - slack) base = box.top - slack - v[0]
        if (base + v[1] > box.bottom + slack) base = box.bottom + slack - v[1]
        sayAt(m.time, face, size, x, base, ink, align, o, 0f, ow)
        return capOf(face, size)
    }

    /** One line of text fitted in [maxW] × [cap] (its capitals), centred on [cy]. Returns the cap height used. */
    private fun lineAt(s: String, face: Typeface, x: Float, cy: Float, maxW: Float, cap: Float, ink: Int,
                       align: Paint.Align = Paint.Align.CENTER, light: Int = 0xFFF4F4F4.toInt(), spacing: Float = 0f,
                       outline: Int = -1): Float {
        val size = fit(s, face, maxW, cap, "H", spacing)
        val o = if (outline == -1) edge(ink, light) else outline
        say(s, face, size, x, cy, ink, align, o, "H", spacing)
        return capOf(face, size, "H")
    }

    /** A rounded pill of [bgc] round [s]; returns nothing. Height ≈ [h], text fitted in [maxW]. */
    private fun pill(s: String, face: Typeface, cx: Float, cy: Float, h: Float, maxW: Float, bgc: Int, ink: Int,
                     border: Int = 0, borderW: Float = 0f, radFrac: Float = 0.5f, padFrac: Float = 0.55f, heart: Boolean = false) {
        val heartW = if (heart) h * 0.62f else 0f
        val pad = h * padFrac
        val size = fit(s, face, maxW - pad * 2 - heartW, h * 0.42f, "H")
        val tw = widthOf(s, face, size) + heartW
        rf.set(cx - tw / 2 - pad, cy - h / 2, cx + tw / 2 + pad, cy + h / 2)
        fill.color = bgc
        c.drawRoundRect(rf, h * radFrac, h * radFrac, fill)
        if (border != 0) {
            line.color = border
            line.strokeWidth = borderW
            c.drawRoundRect(rf, h * radFrac, h * radFrac, line)
        }
        val tx = cx - heartW / 2
        say(s, face, size, tx, cy, ink, Paint.Align.CENTER, 0, "H")
        if (heart) {
            val hs = capOf(face, size, "H") * 1.05f
            heartPath(tx + widthOf(s, face, size) / 2 + heartW * 0.6f, cy, hs)
            line.color = ink
            line.strokeWidth = max(1.5f, hs * 0.16f)
            line.strokeJoin = Paint.Join.ROUND
            c.drawPath(path2, line)
        }
    }

    /** A heart [s] tall centred on ([cx], [cy]) into path2. */
    private fun heartPath(cx: Float, cy: Float, s: Float) {
        val x0 = cx - s * 0.55f
        val y0 = cy - s * 0.5f
        val q = s / 36f
        path2.reset()
        path2.moveTo(x0 + 20 * q * 1.1f, y0 + 35 * q)
        path2.cubicTo(x0 + 7 * q * 1.1f, y0 + 26 * q, x0 + 1 * q * 1.1f, y0 + 18 * q, x0 + 1 * q * 1.1f, y0 + 11 * q)
        path2.cubicTo(x0 + 1 * q * 1.1f, y0 + 5 * q, x0 + 6 * q * 1.1f, y0 + 1 * q, x0 + 11 * q * 1.1f, y0 + 1 * q)
        path2.cubicTo(x0 + 15 * q * 1.1f, y0 + 1 * q, x0 + 18 * q * 1.1f, y0 + 3 * q, x0 + 20 * q * 1.1f, y0 + 7 * q)
        path2.cubicTo(x0 + 22 * q * 1.1f, y0 + 3 * q, x0 + 25 * q * 1.1f, y0 + 1 * q, x0 + 29 * q * 1.1f, y0 + 1 * q)
        path2.cubicTo(x0 + 34 * q * 1.1f, y0 + 1 * q, x0 + 39 * q * 1.1f, y0 + 5 * q, x0 + 39 * q * 1.1f, y0 + 11 * q)
        path2.cubicTo(x0 + 39 * q * 1.1f, y0 + 18 * q, x0 + 33 * q * 1.1f, y0 + 26 * q, x0 + 20 * q * 1.1f, y0 + 35 * q)
        path2.close()
    }

    private fun gradientV(top: Int, bottom: Int, x0: Float = L, y0: Float = T, y1: Float = T + H) {
        fill.color = 0xFF000000.toInt()   // opaque: the paint's alpha also fades a gradient
        fill.shader = LinearGradient(x0, y0, x0, y1, top, bottom, Shader.TileMode.CLAMP)
        c.drawRect(r, fill)
        fill.shader = null
    }

    private fun dot(x: Float, y: Float, rad: Float, col: Int) {
        fill.color = col
        c.drawCircle(x, y, rad, fill)
    }

    /** Uppercase in the device's language. */
    private fun up(s: String) = s.uppercase(java.util.Locale.getDefault())

    // ------------------------------------------------------------------------------------------------ 1 Showcase

    private fun showcase(bg: Boolean) {
        if (bg) {
            fill.color = 0xFF000000.toInt()   // opaque: the paint's alpha also fades a gradient
            fill.shader = LinearGradient(L, T, L + W, T + H, 0xFF2A3046.toInt(), 0xFF12141C.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(r, fill)
            fill.shader = null
            return
        }
        val face = f(BOLD)
        val white = 0xFFFFFFFF.toInt()
        when (shape) {
            WIDE -> {
                val tc = timeHeight(face, W * 0.84f, H * 0.29f)
                val ph = H * 0.158f
                val gap = H * 0.1f
                val top = T + (H - tc - gap - ph) / 2
                rf2.set(L, top, L + W, top + tc)
                timeIn(rf2, face, white, 0, false)
                pill(m.date, face, L + W / 2, top + tc + gap + ph / 2, ph, W * 0.8f, accent, white)
            }
            SQUARE -> {
                val tc = timeHeight(face, W * 0.84f, H * 0.24f)
                val ph = H * 0.15f
                val gap = H * 0.09f
                val top = T + (H - tc - gap - ph) / 2
                rf2.set(L, top, L + W, top + tc)
                timeIn(rf2, face, white, 0, false)
                pill(m.date, face, L + W / 2, top + tc + gap + ph / 2, ph, W * 0.86f, accent, white)
            }
            else -> {
                rf2.set(L + W * 0.1f, T + H * 0.12f, L + W * 0.9f, T + H * 0.68f)
                timeIn(rf2, face, white, 0, true)
                pill(m.date, face, L + W / 2, T + H * 0.83f, W * 0.2f, W * 0.9f, accent, white)
            }
        }
    }

    /** How tall the one-line time is when fitted in [maxW] × [cap]. */
    private fun timeHeight(face: Typeface, maxW: Float, cap: Float): Float = capOf(face, fit(m.time, face, maxW, cap))

    // ------------------------------------------------------------------------------------------------ 2 Card

    private fun card(bg: Boolean) {
        val strip = max(2f, U * 0.037f)
        if (bg) {
            fill.color = 0xFFF5F6F9.toInt()
            c.drawRect(r, fill)
            fill.color = accent
            c.drawRect(L, T + H - strip, L + W, T + H, fill)
            return
        }
        val ink = 0xFF15151A.toInt()
        val sub = 0xFF5E6372.toInt()
        val paper = 0xFFF5F6F9.toInt()
        val tface = f(BLACK)
        val dayFace = f(BOLD)
        val dateFace = f(REG)
        val dateLine = "${m.dayNum} ${m.month}"
        when (shape) {
            WIDE -> {
                // Time left, day and date right of it, the pair centred
                val pad = W * 0.075f
                val size = fit(m.time, tface, W * 0.5f, H * 0.29f)
                val tw = widthOf(m.time, tface, size)
                val gap = W * 0.055f
                val restW = W - pad * 2 - tw - gap
                val dsize = fit(m.day, dayFace, restW, H * 0.085f, "H")
                val dsize2 = fit(dateLine, dateFace, restW, H * 0.07f, "H")
                val rw = max(widthOf(m.day, dayFace, dsize), widthOf(dateLine, dateFace, dsize2))
                val x0 = L + (W - (tw + gap + rw)) / 2
                val cy = T + (H - strip) / 2
                say(m.time, tface, size, x0, cy, ink, Paint.Align.LEFT, edge(ink, paper))
                val c1 = capOf(dayFace, dsize, "H")
                val c2 = capOf(dateFace, dsize2, "H")
                val g = H * 0.06f
                val y0 = cy - (c1 + g + c2) / 2
                say(m.day, dayFace, dsize, x0 + tw + gap, y0 + c1 / 2, ink, Paint.Align.LEFT, edge(ink, paper), "H")
                say(dateLine, dateFace, dsize2, x0 + tw + gap, y0 + c1 + g + c2 / 2, sub, Paint.Align.LEFT, edge(sub, paper), "H")
            }
            SQUARE -> {
                val tc = timeHeight(tface, W * 0.84f, H * 0.27f)
                val c1 = H * 0.075f
                val c2 = H * 0.06f
                val g1 = H * 0.1f
                val g2 = H * 0.05f
                val top = T + (H - strip - tc - g1 - c1 - g2 - c2) / 2
                rf2.set(L, top, L + W, top + tc)
                timeIn(rf2, tface, ink, paper, false)
                val a = lineAt(m.day, dayFace, L + W / 2, top + tc + g1 + c1 / 2, W * 0.84f, c1, ink, light = paper)
                lineAt(dateLine, dateFace, L + W / 2, top + tc + g1 + a + g2 + c2 / 2, W * 0.84f, c2, sub, light = paper)
            }
            else -> {
                rf2.set(L + W * 0.1f, T + H * 0.1f, L + W * 0.9f, T + H * 0.64f)
                timeIn(rf2, tface, ink, paper, true)
                lineAt(m.day, dayFace, L + W / 2, T + H * 0.75f, W * 0.84f, W * 0.08f, ink, light = paper)
                lineAt(dateLine, dateFace, L + W / 2, T + H * 0.84f, W * 0.84f, W * 0.065f, sub, light = paper)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ 3 Glass card

    private fun glass(bg: Boolean, rad: Float) {
        val inset = U * 0.084f
        rf.set(L + inset, T + inset, L + W - inset, T + H - inset)
        if (bg) {
            fill.color = 0xFF000000.toInt()   // opaque: the paint's alpha also fades a gradient
            fill.shader = LinearGradient(L, T + H * 0.2f, L + W, T + H * 0.8f,
                intArrayOf(0xFF2E1A5E.toInt(), 0xFF8A3A7A.toInt(), 0xFFE8845A.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(r, fill)
            fill.shader = null
            val pr = max(0f, rad - inset * 0.6f)
            fill.color = 0x29FFFFFF
            c.drawRoundRect(rf, pr, pr, fill)
            line.color = 0x6BFFFFFF
            line.strokeWidth = max(1f, U * 0.006f)
            c.drawRoundRect(rf, pr, pr, line)
            return
        }
        val face = f(BOLD)
        val white = 0xFFFFFFFF.toInt()
        val sub = 0xFFEDEFF4.toInt()
        val box = RectF(rf)
        when (shape) {
            WIDE, SQUARE -> {
                val tc = timeHeight(face, box.width() * 0.86f, box.height() * if (shape == WIDE) 0.42f else 0.3f)
                val dc = box.height() * if (shape == WIDE) 0.085f else 0.07f
                val gap = box.height() * 0.11f
                val top = box.centerY() - (tc + gap + dc) / 2
                rf2.set(box.left, top, box.right, top + tc)
                timeIn(rf2, face, white, 0, false)
                lineAt(m.date, f(REG), box.centerX(), top + tc + gap + dc / 2, box.width() * 0.86f, dc, sub)
            }
            else -> {
                rf2.set(box.left + W * 0.04f, box.top + box.height() * 0.08f, box.right - W * 0.04f, box.top + box.height() * 0.7f)
                timeIn(rf2, face, white, 0, true)
                lineAt(m.date, f(REG), box.centerX(), box.top + box.height() * 0.85f, box.width() * 0.84f, W * 0.06f, sub)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ 4 Departure board

    private fun board(bg: Boolean) {
        val yellow = 0xFFFFC83C.toInt()
        val digits = m.hh2 + m.mm
        // The flap cells and where everything goes
        val pad = U * 0.11f
        val labelCap = U * 0.05f
        val dateCap = U * 0.062f
        val rows = if (shape == TALL) 2 else 1
        val areaTop = T + pad + labelCap + U * 0.08f
        val areaBottom = T + H - pad - dateCap - U * 0.08f
        val areaW = W - pad * 2
        val areaH = max(1f, areaBottom - areaTop)
        // cell 58 × 84, gap 6, colon 26 (wide); per row: 4 cells (+ colon) or 2 cells
        val perRow = if (rows == 1) 4 else 2
        val unitW = if (rows == 1) (58f * 4 + 6f * 4 + 26f) else (58f * 2 + 6f)
        val unitH = if (rows == 1) 84f else 84f * 2 + 10f
        val q = min(areaW / unitW, areaH / unitH)
        val cw = 58f * q
        val ch = 84f * q
        val g = 6f * q
        val colon = if (rows == 1) 26f * q else 0f
        val blockW = unitW * q
        val blockH = unitH * q
        val x0 = if (shape == WIDE) L + pad else L + (W - blockW) / 2
        val y0 = areaTop + (areaH - blockH) / 2
        if (bg) {
            fill.color = 0xFF0E0E10.toInt()
            c.drawRect(r, fill)
            line.color = 0xFF2C2C32.toInt()
            line.strokeWidth = max(1.5f, U * 0.011f)
            val hw = line.strokeWidth / 2
            rf.set(L + hw, T + hw, L + W - hw, T + H - hw)
            c.drawRect(rf, line)
        }
        val face = f(MONO)
        var x = x0
        var y = y0
        var size = fit("0", face, cw * 0.86f, ch * 0.52f)
        for (d in digits) size = min(size, fit(d.toString(), face, cw * 0.86f, ch * 0.52f))
        for (i in 0 until 4) {
            if (rows == 2 && i == 2) { x = x0; y += ch + 10f * q }
            rf.set(x, y, x + cw, y + ch)
            if (bg) {
                fill.color = 0xFF1E1E22.toInt()
                c.drawRoundRect(rf, cw * 0.086f, cw * 0.086f, fill)
                fill.color = 0xFF000000.toInt()
                c.drawRect(x, y + ch * 0.49f, x + cw, y + ch * 0.51f, fill)
            } else {
                say(digits.getOrElse(i) { ' ' }.toString(), face, size, rf.centerX(), rf.centerY(), yellow, outline = edge(yellow))
            }
            x += cw + g
            if (rows == 1 && i == 1) {
                if (!bg) say(":", face, size * 0.83f, x + colon / 2 - g / 2, rf.centerY(), yellow, outline = edge(yellow))
                x += colon
            }
        }
        if (bg) return
        val lx = if (shape == WIDE) L + pad else L + W / 2
        val al = if (shape == WIDE) Paint.Align.LEFT else Paint.Align.CENTER
        lineAt("DEPARTS", MONO_REG, lx, T + pad + labelCap / 2, areaW, labelCap, 0xFFB0B0B6.toInt(), al, spacing = 0.23f)
        val dateText = "${up(m.dayShort)} ${if (m.dayNum < 10) "0" else ""}${m.dayNum} ${up(m.monthShort)}"
        lineAt(dateText, face, lx, T + H - pad - dateCap / 2, areaW, dateCap, 0xFFE8E8EA.toInt(), al, spacing = 0.25f)
    }

    // ------------------------------------------------------------------------------------------------ 5 Galaxy

    private fun galaxy(bg: Boolean) {
        val lilac = 0xFFC8B4FF.toInt()
        // The planet
        val pr: Float
        val px: Float
        val py: Float
        when (shape) {
            WIDE -> { px = X(318f); py = Y(95f); pr = S(42f) }
            SQUARE -> { px = L + W * 0.74f; py = T + H * 0.28f; pr = U * 0.15f }
            else -> { px = L + W * 0.5f; py = T + H * 0.17f; pr = W * 0.2f }
        }
        if (bg) {
            fill.color = 0xFF000000.toInt()   // opaque: the paint's alpha also fades a gradient
            fill.shader = RadialGradient(L + W * 0.75f, T + H * 0.4f, max(W, H) * 0.85f,
                intArrayOf(0xFF3A2A7A.toInt(), 0xFF0E0920.toInt(), 0xFF06040F.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(r, fill)
            fill.shader = null
            // Stars: the mockup's (wide); near the edges otherwise (never under the time)
            val stars = if (shape == WIDE) floatArrayOf(20f, 22f, 1.2f, 90f, 160f, 1f, 150f, 18f, 1.4f, 210f, 170f, 1f, 250f, 30f, 1f, 380f, 160f, 1.3f, 40f, 120f, 1f, 230f, 100f, 0.9f)
                else floatArrayOf(24f, 15f, 1.2f, 136f, 10f, 1f, 208f, 19f, 1.3f, 16f, 95f, 1f, 384f, 118f, 1.2f, 384f, 184f, 1f)
            var i = 0
            while (i < stars.size) {
                dot(L + stars[i] / 400f * W, T + stars[i + 1] / 190f * H, max(0.8f, stars[i + 2] * U / 190f), 0xFFFFFFFF.toInt())
                i += 3
            }
            return
        }
        // Planet, its shadow and ring: a sticker (stays)
        dot(px, py, pr, 0xFF7A5AD0.toInt())
        path.reset()
        path.moveTo(px, py - pr)
        rf.set(px - pr, py - pr, px + pr, py + pr)
        path.arcTo(rf, -90f, 180f, false)
        rf.set(px - pr * 30f / 42f, py - pr, px + pr * 30f / 42f, py + pr)
        path.arcTo(rf, 90f, -180f, false)
        path.close()
        fill.color = 0xFF4A2E96.toInt()
        c.drawPath(path, fill)
        c.save()
        c.rotate(-16f, px, py)
        rf.set(px - pr * 70f / 42f, py - pr * 16f / 42f, px + pr * 70f / 42f, py + pr * 16f / 42f)
        line.color = lilac
        line.strokeWidth = max(1.5f, pr * 4f / 42f)
        c.drawOval(rf, line)
        c.restore()
        val white = 0xFFFFFFFF.toInt()
        val face = f(BOLD)
        val label = "ORBIT · ${up(m.date)}"
        when (shape) {
            WIDE -> {
                val tc = timeHeight(face, X(250f) - X(30f), S(52f))
                rf2.set(X(30f), Y(38f), X(260f), Y(38f) + tc)
                timeIn(rf2, face, white, 0, false, Paint.Align.LEFT)
                lineAt(label, f(MONO_REG), X(30f), Y(38f) + tc + S(22f), px - pr * 1.65f - X(30f), S(11f), lilac, Paint.Align.LEFT, spacing = 0.07f)
            }
            SQUARE -> {
                val tc = timeHeight(face, W * 0.8f, H * 0.22f)
                rf2.set(L + W * 0.1f, T + H * 0.6f - tc / 2, L + W * 0.9f, T + H * 0.6f + tc / 2)
                timeIn(rf2, face, white, 0, false, Paint.Align.LEFT)
                lineAt(label, f(MONO_REG), L + W * 0.1f, T + H * 0.6f + tc / 2 + H * 0.1f, W * 0.8f, H * 0.05f, lilac, Paint.Align.LEFT, spacing = 0.07f)
            }
            else -> {
                rf2.set(L + W * 0.12f, T + H * 0.34f, L + W * 0.88f, T + H * 0.8f)
                timeIn(rf2, face, white, 0, true)
                lineAt("ORBIT", f(MONO_REG), L + W / 2, T + H * 0.86f, W * 0.8f, W * 0.05f, lilac, spacing = 0.07f)
                lineAt(up(m.date), f(MONO_REG), L + W / 2, T + H * 0.92f, W * 0.84f, W * 0.05f, lilac, spacing = 0.07f)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ 6 Underwater

    private fun sea(bg: Boolean, rad: Float) {
        val rim = max(3f, U * 0.042f)
        if (bg) {
            fill.color = 0xFFBA9248.toInt()
            c.drawRect(r, fill)
            rf.set(L + rim, T + rim, L + W - rim, T + H - rim)
            val ir = max(0f, rad - rim)
            fill.color = 0xFF000000.toInt()   // opaque: the paint's alpha also fades a gradient
            fill.shader = LinearGradient(L, T + rim, L, T + H - rim, 0xFF11507A.toInt(), 0xFF062238.toInt(), Shader.TileMode.CLAMP)
            c.drawRoundRect(rf, ir, ir, fill)
            fill.shader = null
            line.color = 0xFF785A28.toInt()
            line.strokeWidth = max(1.5f, U * 0.016f)
            val hw = line.strokeWidth / 2
            rf.set(L + rim + hw, T + rim + hw, L + W - rim - hw, T + H - rim - hw)
            c.drawRoundRect(rf, max(0f, ir - hw), max(0f, ir - hw), line)
            // Rivets
            val rv = U * 0.021f
            val ri = rim + U * 0.063f
            dot(L + ri, T + ri, rv, 0xFFD8B46A.toInt()); dot(L + W - ri, T + ri, rv, 0xFFD8B46A.toInt())
            dot(L + ri, T + H - ri, rv, 0xFFD8B46A.toInt()); dot(L + W - ri, T + H - ri, rv, 0xFFD8B46A.toInt())
            // Bubbles
            line.color = 0x73DCF0FF
            line.strokeWidth = max(1f, U * 0.008f)
            val b = U / 190f
            if (shape == WIDE) {
                val bx = L + W - rim - 54f * b
                c.drawCircle(bx, T + H - rim - 54f * b, 6f * b, line)
                c.drawCircle(bx + 12f * b, T + H - rim - 82f * b, 4f * b, line)
                c.drawCircle(bx + 4f * b, T + H - rim - 108f * b, 3f * b, line)
                c.drawCircle(L + rim + 44f * b, T + H - rim - 64f * b, 5f * b, line)
                c.drawCircle(L + rim + 36f * b, T + H - rim - 90f * b, 3f * b, line)
            } else if (shape == SQUARE) {
                val bx = L + W - rim - 30f * b
                val by = T + H - rim - 30f * b
                c.drawCircle(bx, by, 5f * b, line)
                c.drawCircle(bx + 6f * b, by - 20f * b, 3.5f * b, line)
                c.drawCircle(bx + 1f * b, by - 36f * b, 2.5f * b, line)
            } else {
                val bx = L + W - rim - 40f * b
                val by = T + H - rim - 26f * b
                c.drawCircle(bx, by, 5f * b, line)
                c.drawCircle(bx + 7f * b, by - 18f * b, 3.5f * b, line)
            }
            return
        }
        val face = f(BOLD)
        val ink = 0xFFE6F6FF.toInt()
        val plate = 0xFFBA9248.toInt()
        val plateInk = 0xFF3A2A10.toInt()
        val dateText = up(m.date)
        when (shape) {
            WIDE, SQUARE -> {
                val tc = timeHeight(face, W * if (shape == WIDE) 0.6f else 0.72f, H * if (shape == WIDE) 0.27f else 0.22f)
                val ph = H * if (shape == WIDE) 0.14f else 0.12f
                val gap = H * 0.08f
                val top = T + (H - tc - gap - ph) / 2
                rf2.set(L, top, L + W, top + tc)
                timeIn(rf2, face, ink, 0, false)
                pill(dateText, f(BOLD), L + W / 2, top + tc + gap + ph / 2, ph, W * 0.72f, plate, plateInk,
                    0xFF785A28.toInt(), max(1f, U * 0.006f), 0.15f, 0.5f)
            }
            else -> {
                rf2.set(L + W * 0.16f, T + H * 0.12f, L + W * 0.84f, T + H * 0.7f)
                timeIn(rf2, face, ink, 0, true)
                pill(dateText, f(BOLD), L + W / 2, T + H * 0.79f, W * 0.17f, W * 0.8f, plate, plateInk,
                    0xFF785A28.toInt(), max(1f, U * 0.006f), 0.15f, 0.4f)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ 7 Storybook

    private fun book(bg: Boolean) {
        val paperC = 0xFFFBF6EA.toInt()
        // The ribbon: right, from the top
        val rw = U * 0.126f
        val rx = L + W - U * 0.158f - rw
        val rh = when (shape) { TALL -> H * 0.22f; SQUARE -> H * 0.36f; else -> H * 0.79f }
        if (bg) {
            fill.color = paperC
            c.drawRect(r, fill)
            line.color = 0xFFE4D9C2.toInt()
            line.strokeWidth = max(1f, U * 0.008f)
            rf.set(L + line.strokeWidth / 2, T + line.strokeWidth / 2, L + W - line.strokeWidth / 2, T + H - line.strokeWidth / 2)
            c.drawRect(rf, line)
            path.reset()
            path.moveTo(rx, T); path.lineTo(rx + rw, T); path.lineTo(rx + rw, T + rh)
            path.lineTo(rx + rw / 2, T + rh * 0.86f); path.lineTo(rx, T + rh); path.close()
            fill.color = 0xFFD72638.toInt()
            c.drawPath(path, fill)
            return
        }
        val ink = 0xFF3A2A20.toInt()
        val sub = 0xFF8C6A50.toInt()
        val chapter = "CHAPTER · ${up(m.day)}"
        val story = if (m.english) "the ${m.dayNum}${ordinal(m.dayNum)} of ${m.month}" else "${m.dayNum} ${m.month}"
        val tface = f(SERIF_B)
        when (shape) {
            WIDE -> {
                val x = L + W * 0.085f
                val maxW = rx - x - W * 0.03f
                val c0 = H * 0.045f
                val tc = timeHeight(tface, maxW, H * 0.3f)
                val c2 = H * 0.06f
                val g = H * 0.085f
                val top = T + (H - c0 - g - tc - g - c2) / 2
                lineAt(chapter, f(SERIF_B), x, top + c0 / 2, maxW, c0, sub, Paint.Align.LEFT, paperC, 0.3f)
                rf2.set(x, top + c0 + g, x + maxW, top + c0 + g + tc)
                timeIn(rf2, tface, ink, paperC, false, Paint.Align.LEFT)
                lineAt(story, f(SERIF_I), x, top + c0 + g + tc + g + c2 / 2, maxW, c2, sub, Paint.Align.LEFT, paperC)
            }
            SQUARE -> {
                val x = L + W * 0.1f
                val maxW = rx - x - W * 0.03f
                val c0 = H * 0.042f
                val tc = timeHeight(tface, W * 0.8f, H * 0.24f)
                val c2 = H * 0.055f
                val g = H * 0.08f
                val top = max(T + H * 0.3f, T + H * 0.6f - (c0 + g + tc + g + c2) / 2)
                lineAt(chapter, f(SERIF_B), x, top + c0 / 2, maxW, c0, sub, Paint.Align.LEFT, paperC, 0.25f)
                rf2.set(x, top + c0 + g, x + W * 0.8f, top + c0 + g + tc)
                timeIn(rf2, tface, ink, paperC, false, Paint.Align.LEFT)
                lineAt(story, f(SERIF_I), x, top + c0 + g + tc + g + c2 / 2, W * 0.8f, c2, sub, Paint.Align.LEFT, paperC)
            }
            else -> {
                val x = L + W * 0.12f
                lineAt("CHAPTER", f(SERIF_B), x, T + H * 0.2f, rx - x - W * 0.04f, W * 0.05f, sub, Paint.Align.LEFT, paperC, 0.25f)
                lineAt(up(m.day), f(SERIF_B), x, T + H * 0.25f, rx - x - W * 0.04f, W * 0.05f, sub, Paint.Align.LEFT, paperC, 0.15f)
                rf2.set(x, T + H * 0.31f, L + W * 0.88f, T + H * 0.76f)
                timeIn(rf2, tface, ink, paperC, true, Paint.Align.LEFT)
                lineAt(story, f(SERIF_I), L + W / 2, T + H * 0.86f, W * 0.84f, W * 0.06f, sub, light = paperC)
            }
        }
    }

    private fun ordinal(n: Int): String = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

    // ------------------------------------------------------------------------------------------------ 8 Treasure map

    private fun map(bg: Boolean) {
        val brown = 0xFF5C3416.toInt()
        val red = 0xFFAA1E1E.toInt()
        val parchment = 0xFFF3E6C4.toInt()
        // The compass, and the dotted path to the X
        val cr: Float
        val ccx: Float
        val ccy: Float
        when (shape) {
            WIDE -> { ccx = X(62f); ccy = Y(95f); cr = S(38f) }
            SQUARE -> { ccx = L + W * 0.2f; ccy = T + H * 0.2f; cr = U * 0.12f }
            else -> { ccx = L + W * 0.5f; ccy = T + H * 0.14f; cr = W * 0.2f }
        }
        if (bg) {
            c.save()
            val sy = (H * 0.8f) / (W * 0.75f)
            c.scale(1f, sy, L + W / 2, T + H / 2)
            fill.color = 0xFF000000.toInt()   // opaque: the paint's alpha also fades a gradient
            fill.shader = RadialGradient(L + W / 2, T + H / 2, W * 0.75f,
                intArrayOf(0xFFEFDDB0.toInt(), 0xFFE9D5A5.toInt(), 0xFFC9A36A.toInt()), floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(L, T + H / 2 - (H / 2) / sy, L + W, T + H / 2 + (H / 2) / sy, fill)
            fill.shader = null
            c.restore()
            // Compass
            line.color = brown
            line.strokeWidth = max(1f, cr * 1.5f / 38f)
            c.drawCircle(ccx, ccy, cr, line)
            val q = cr / 38f
            path.reset()
            val pts = floatArrayOf(0f, -36f, 6f, -6f, 36f, 0f, 6f, 6f, 0f, 36f, -6f, 6f, -36f, 0f, -6f, -6f)
            path.moveTo(ccx + pts[0] * q, ccy + pts[1] * q)
            var i = 2
            while (i < pts.size) { path.lineTo(ccx + pts[i] * q, ccy + pts[i + 1] * q); i += 2 }
            path.close()
            fill.color = 0xFFE9D5A5.toInt()
            c.drawPath(path, fill)
            line.strokeWidth = max(1f, 1.3f * q)
            c.drawPath(path, line)
            // Dark halves of the points, the north one red
            val halves = arrayOf(floatArrayOf(0f, -36f, 6f, -6f), floatArrayOf(36f, 0f, 6f, 6f), floatArrayOf(0f, 36f, -6f, 6f), floatArrayOf(-36f, 0f, -6f, -6f))
            for (h in halves) {
                path.reset()
                path.moveTo(ccx + h[0] * q, ccy + h[1] * q); path.lineTo(ccx + h[2] * q, ccy + h[3] * q); path.lineTo(ccx, ccy); path.close()
                fill.color = brown
                c.drawPath(path, fill)
            }
            path.reset()
            path.moveTo(ccx, ccy - 36f * q); path.lineTo(ccx - 6f * q, ccy - 6f * q); path.lineTo(ccx, ccy); path.close()
            fill.color = red
            c.drawPath(path, fill)
            // The path to the X
            val b = U / 190f
            val ex = L + W - 34f * b
            val ey = T + H - 37f * b
            path.reset()
            path.moveTo(ex - 98f * b, ey + 13f * b)
            path.cubicTo(ex - 68f * b, ey + 3f * b, ex - 38f * b, ey + 28f * b, ex - 8f * b, ey + 3f * b)
            line.color = red
            line.strokeWidth = max(1.5f, 3f * b)
            line.strokeCap = Paint.Cap.ROUND
            line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(9f * b, 7f * b), 0f)
            c.drawPath(path, line)
            line.pathEffect = null
            line.strokeWidth = max(2f, 4f * b)
            c.drawLine(ex - 7f * b, ey - 7f * b, ex + 7f * b, ey + 7f * b, line)
            c.drawLine(ex + 7f * b, ey - 7f * b, ex - 7f * b, ey + 7f * b, line)
            line.strokeCap = Paint.Cap.BUTT
            return
        }
        val tface = f(SERIF_B)
        val sub = 0xFF825A32.toInt()
        val story = "~ ${m.day}, ${m.dayNum} ${m.month} ~"
        when (shape) {
            WIDE -> {
                val x = X(126f)
                val maxW = L + W - S(20f) - x
                val tc = timeHeight(tface, maxW, H * 0.28f)
                val c2 = H * 0.06f
                val g = H * 0.09f
                val top = T + H * 0.43f - (tc + g + c2) / 2
                rf2.set(x, top, x + maxW, top + tc)
                timeIn(rf2, tface, brown, parchment, false, Paint.Align.LEFT)
                lineAt(story, f(SERIF_I), x, top + tc + g + c2 / 2, maxW, c2, sub, Paint.Align.LEFT, parchment)
            }
            SQUARE -> {
                val tc = timeHeight(tface, W * 0.8f, H * 0.22f)
                rf2.set(L + W * 0.1f, T + H * 0.47f - tc / 2, L + W * 0.9f, T + H * 0.47f + tc / 2)
                timeIn(rf2, tface, brown, parchment, false)
                lineAt(story, f(SERIF_I), L + W / 2, T + H * 0.47f + tc / 2 + H * 0.09f, W * 0.86f, H * 0.045f, sub, light = parchment)
            }
            else -> {
                rf2.set(L + W * 0.12f, T + H * 0.3f, L + W * 0.88f, T + H * 0.72f)
                timeIn(rf2, tface, brown, parchment, true)
                lineAt("~ ${m.day} ~", f(SERIF_I), L + W / 2, T + H * 0.78f, W * 0.84f, W * 0.06f, sub, light = parchment)
                lineAt("${m.dayNum} ${m.month}", f(SERIF_I), L + W / 2, T + H * 0.83f, W * 0.84f, W * 0.06f, sub, light = parchment)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ 9 Paper cut-out

    private fun paper(bg: Boolean) {
        val ink = 0xFF3C2846.toInt()
        val sub = 0xFF786478.toInt()
        val card = 0xFFFCF8F0.toInt()
        // The card
        when (shape) {
            WIDE -> rf2.set(X(118f), Y(30f), X(318f), Y(134f))
            SQUARE -> rf2.set(L + W * 0.16f, T + H * 0.2f, L + W * 0.84f, T + H * 0.64f)
            else -> rf2.set(L + W * 0.14f, T + H * 0.2f, L + W * 0.86f, T + H * 0.7f)
        }
        if (bg) {
            gradientV(0xFFFFCFA6.toInt(), 0xFFF2918A.toInt())
            val b = U / 190f
            dot(if (shape == WIDE) X(62f) else L + W * 0.2f, T + if (shape == TALL) H * 0.09f else 52f * b * (if (shape == WIDE) 1f else 0.7f), 26f * b * (if (shape == WIDE) 1f else 0.75f), 0xFFFFF4D6.toInt())
            // Hills (each with a hard paper shadow)
            val hb = T + H - 80f * b   // where the hills start (mockup y 110)
            hill(floatArrayOf(0f, 140f, 60f, 116f, 120f, 150f, 200f, 130f, 280f, 110f, 340f, 146f, 400f, 126f), hb, b, 0xFFD66E78.toInt())
            hill(floatArrayOf(0f, 168f, 90f, 150f, 180f, 176f, 260f, 160f, 320f, 150f, 360f, 166f, 400f, 158f), hb, b, 0xFF783C6E.toInt())
            // The card and its shadow
            val so = U * 0.021f
            rf.set(rf2.left + so, rf2.top + so * 1.75f, rf2.right + so, rf2.bottom + so * 1.75f)
            val cr = U * 0.063f
            fill.color = 0x403C1E46
            c.drawRoundRect(rf, cr, cr, fill)
            fill.color = card
            c.drawRoundRect(rf2, cr, cr, fill)
            return
        }
        val face = f(BOLD)
        val box = RectF(rf2)
        if (shape == TALL) {
            rf.set(box.left + box.width() * 0.1f, box.top + box.height() * 0.08f, box.right - box.width() * 0.1f, box.top + box.height() * 0.74f)
            timeIn(rf, face, ink, card, true)
            lineAt(m.date, f(REG), box.centerX(), box.top + box.height() * 0.87f, box.width() * 0.84f, box.width() * 0.08f, sub, light = card)
            return
        }
        val tc = timeHeight(face, box.width() * 0.84f, box.height() * 0.42f)
        val dc = box.height() * 0.1f
        val gap = box.height() * 0.13f
        val top = box.centerY() - (tc + gap + dc) / 2
        rf.set(box.left, top, box.right, top + tc)
        timeIn(rf, face, ink, card, false)
        lineAt(m.date, f(REG), box.centerX(), top + tc + gap + dc / 2, box.width() * 0.86f, dc, sub, light = card)
    }

    /** A paper hill: mockup points (x, y) from x 0 to 400, y 110–190 → the widget's bottom, starting at [top]. */
    private fun hill(p: FloatArray, top: Float, b: Float, col: Int) {
        val yk = (T + H - top) / 80f
        fun hx(x: Float) = L + x / 400f * W
        fun hy(y: Float) = top + (y - 110f) * yk
        for (pass in 0..1) {
            val dx = if (pass == 0) 3f * b else 0f
            val dy = if (pass == 0) 4f * b else 0f
            path.reset()
            path.moveTo(hx(p[0]) + dx, hy(p[1]) + dy)
            var i = 2
            while (i + 5 < p.size) {
                path.cubicTo(hx(p[i]) + dx, hy(p[i + 1]) + dy, hx(p[i + 2]) + dx, hy(p[i + 3]) + dy, hx(p[i + 4]) + dx, hy(p[i + 5]) + dy)
                i += 6
            }
            path.lineTo(L + W + dx, T + H + dy)
            path.lineTo(L + dx, T + H + dy)
            path.close()
            fill.color = if (pass == 0) 0x33281432 else col
            c.drawPath(path, fill)
        }
    }

    // ------------------------------------------------------------------------------------------------ 10 Secret file

    private fun secret(bg: Boolean, rad: Float) {
        val ink = 0xFF2B2B2B.toInt()
        val sheet = 0xFFFBFAF6.toInt()
        val red = 0xFFC0392B.toInt()
        // The sheet
        when (shape) {
            WIDE -> rf2.set(X(16f), Y(32f), X(306f), Y(172f))
            SQUARE -> rf2.set(L + W * 0.08f, T + H * 0.17f, L + W * 0.92f, T + H * 0.9f)
            else -> rf2.set(L + W * 0.08f, T + H * 0.1f, L + W * 0.92f, T + H * 0.93f)
        }
        val tw = f(MONO_REG)
        if (bg) {
            fill.color = 0xFFE5C68E.toInt()
            c.drawRect(r, fill)
            val so = U * 0.012f
            fill.color = 0x1F000000
            c.drawRect(rf2.left + so, rf2.top + so * 1.5f, rf2.right + so, rf2.bottom + so * 1.5f, fill)
            fill.color = sheet
            c.drawRect(rf2, fill)
            return
        }
        val sx = rf2.left + rf2.width() * 0.07f
        val inner = rf2.width() * 0.86f
        // Case number on the folder
        if (shape != TALL) lineAt("CASE ${m.hh2}${m.mm}", MONO_REG, rf2.left, T + (rf2.top - T) / 2, W * 0.5f, U * 0.045f, 0xFF5A4A30.toInt(), Paint.Align.LEFT)
        val dateText = "${up(m.dayShort)} ${if (m.dayNum < 10) "0" else ""}${m.dayNum} ${up(m.monthShort)}"
        val timeText = "${m.hh2}:${m.mm}"
        // The CLASSIFIED stamp (drawn last): where it goes, so the time and date stay clear of it (wide)
        val stampText = "CLASSIFIED"
        val sc = U * if (shape == WIDE) 0.055f else 0.05f
        val ssize = fit(stampText, MONO, W * 0.4f, sc, "H", 0.15f)
        val stw = widthOf(stampText, MONO, ssize, 0.15f)
        val sh = capOf(MONO, ssize, "H") * 2.2f
        val scx: Float
        val scy: Float
        when (shape) {
            TALL -> { scx = L + W * 0.55f; scy = rf2.top + rf2.height() * 0.88f }
            WIDE -> { scx = L + W - stw / 2 - U * 0.09f; scy = T + H * 0.66f }
            else -> { scx = L + W - stw / 2 - U * 0.1f; scy = T + H * 0.1f }
        }
        when (shape) {
            WIDE, SQUARE -> {
                // Wide: the stamp's left end (turned 14°) is the limit for the time and the date
                val textW = if (shape == WIDE) min(inner, scx - stw / 2 - sh * 0.9f - sx) else inner
                val lc = rf2.height() * 0.075f
                val size = fit(timeText, tw, textW, rf2.height() * 0.3f)
                val tc = capOf(tw, size)
                val g = rf2.height() * 0.12f
                val top = rf2.centerY() - (lc + g + tc + g + lc) / 2
                lineAt("TIME ......", tw, sx, top + lc / 2, inner, lc, ink, Paint.Align.LEFT, sheet)
                say(timeText, tw, size, sx, top + lc + g + tc / 2, ink, Paint.Align.LEFT, edge(ink, sheet))
                lineAt("DATE ...... $dateText", tw, sx, top + lc + g + tc + g + lc / 2, textW, lc, ink, Paint.Align.LEFT, sheet)
            }
            else -> {
                lineAt("CASE ${m.hh2}${m.mm}", tw, sx, rf2.top + rf2.height() * 0.08f, inner, W * 0.05f, 0xFF5A4A30.toInt(), Paint.Align.LEFT, sheet)
                lineAt("TIME ......", tw, sx, rf2.top + rf2.height() * 0.17f, inner, W * 0.05f, ink, Paint.Align.LEFT, sheet)
                rf.set(sx, rf2.top + rf2.height() * 0.22f, sx + inner, rf2.top + rf2.height() * 0.6f)
                timeIn(rf, tw, ink, sheet, true, Paint.Align.LEFT)
                lineAt("DATE ......", tw, sx, rf2.top + rf2.height() * 0.67f, inner, W * 0.05f, ink, Paint.Align.LEFT, sheet)
                lineAt(dateText, tw, sx, rf2.top + rf2.height() * 0.74f, inner, W * 0.055f, ink, Paint.Align.LEFT, sheet)
            }
        }
        // CLASSIFIED stamp: a sticker (stays)
        c.save()
        c.rotate(-14f, scx, scy)
        rf.set(scx - stw / 2 - sh * 0.35f, scy - sh / 2, scx + stw / 2 + sh * 0.35f, scy + sh / 2)
        if (halo) { fill.color = sheet; c.drawRect(rf, fill) }
        line.color = red
        line.strokeWidth = max(1.5f, sh * 0.1f)
        c.drawRect(rf, line)
        say(stampText, MONO, ssize, scx, scy, red, Paint.Align.CENTER, 0, "H", 0.15f)
        c.restore()
    }

    // ------------------------------------------------------------------------------------------------ 11 Metro map

    private fun metro(bg: Boolean) {
        val dark = 0xFF1C1C1E.toInt()
        val blue = 0xFF1E78DC.toInt()
        // The sign with the time
        when (shape) {
            WIDE -> rf2.set(X(150f), Y(42f), X(362f), Y(128f))
            SQUARE -> rf2.set(L + W * 0.3f, T + H * 0.28f, L + W * 0.92f, T + H * 0.62f)
            else -> rf2.set(L + W * 0.1f, T + H * 0.3f, L + W * 0.9f, T + H * 0.7f)
        }
        // The lines: mockup coordinates stretched over the widget
        val mx: (Float) -> Float = { x -> L + x / 400f * W }
        val my: (Float) -> Float = { y -> T + y / 190f * H }
        val stx = if (shape == WIDE) X(96f) else if (shape == TALL) L + W * 0.22f else L + W * 0.16f
        val sty = if (shape == WIDE) Y(96f) else if (shape == TALL) T + H * 0.17f else T + H * 0.5f
        if (bg) {
            fill.color = 0xFFF6F6F4.toInt()
            c.drawRect(r, fill)
            // Tall: the lines run into the sign from above (none below it, where the date is)
            val save = c.save()
            if (shape == TALL) c.clipRect(L, T, L + W, rf2.bottom - U * 0.05f)
            line.strokeWidth = max(3f, U * 0.042f)
            line.strokeCap = Paint.Cap.ROUND
            line.strokeJoin = Paint.Join.ROUND
            path.reset()
            path.moveTo(mx(-10f), my(40f)); path.lineTo(mx(70f), my(40f)); path.lineTo(mx(150f), my(120f)); path.lineTo(mx(410f), my(120f))
            line.color = 0xFFE2283C.toInt()
            c.drawPath(path, line)
            line.color = blue
            c.drawLine(stx, T - 10f, stx, T + H + 10f, line)
            path.reset()
            path.moveTo(mx(-10f), my(160f)); path.lineTo(mx(40f), my(160f)); path.lineTo(stx, sty); path.lineTo(mx(160f), my(30f)); path.lineTo(mx(410f), my(30f))
            line.color = 0xFF28A05A.toInt()
            c.drawPath(path, line)
            line.strokeCap = Paint.Cap.BUTT
            line.strokeJoin = Paint.Join.MITER
            dot(stx, sty, U * 0.063f, 0xFFFFFFFF.toInt())
            line.color = dark
            line.strokeWidth = max(1.5f, U * 0.021f)
            c.drawCircle(stx, sty, U * 0.063f, line)
            c.restoreToCount(save)
            // The sign
            val sr = U * 0.053f
            fill.color = dark
            c.drawRoundRect(rf2, sr, sr, fill)
            c.save()
            c.clipRect(rf2.left, rf2.bottom - U * 0.032f, rf2.right, rf2.bottom)
            fill.color = blue
            c.drawRoundRect(rf2, sr, sr, fill)
            c.restore()
            return
        }
        val face = f(BOLD)
        val white = 0xFFFFFFFF.toInt()
        rf.set(rf2.left + rf2.width() * 0.08f, rf2.top + rf2.height() * 0.12f, rf2.right - rf2.width() * 0.08f, rf2.bottom - rf2.height() * 0.2f)
        timeIn(rf, face, white, 0, shape == TALL, capMax = if (shape == TALL) Float.MAX_VALUE else rf2.height() * 0.5f)
        val sub = 0xFF46464A.toInt()
        when (shape) {
            WIDE -> lineAt("${m.date}  ·  next stop", f(BOLD), rf2.left, Y(150f), L + W - rf2.left - S(12f), S(11.5f), sub, Paint.Align.LEFT, 0xFFF6F6F4.toInt())
            SQUARE -> {
                lineAt(m.date, f(BOLD), rf2.left, rf2.bottom + H * 0.1f, L + W - rf2.left - W * 0.06f, H * 0.055f, sub, Paint.Align.LEFT, 0xFFF6F6F4.toInt())
                lineAt("next stop", f(BOLD), rf2.left, rf2.bottom + H * 0.2f, L + W - rf2.left - W * 0.06f, H * 0.045f, sub, Paint.Align.LEFT, 0xFFF6F6F4.toInt())
            }
            else -> {
                lineAt(m.date, f(BOLD), L + W / 2, rf2.bottom + H * 0.06f, W * 0.84f, W * 0.065f, sub, light = 0xFFF6F6F4.toInt())
                lineAt("next stop", f(BOLD), L + W / 2, rf2.bottom + H * 0.11f, W * 0.84f, W * 0.05f, sub, light = 0xFFF6F6F4.toInt())
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ 12 Kawaii pastel

    private fun kawaii(bg: Boolean) {
        if (bg) {
            fill.color = 0xFFFFE2EC.toInt()
            c.drawRect(r, fill)
            val step = U * 30f / 190f
            val dr = step * 0.17f
            var y = T + step / 2
            while (y < T + H + step) {
                var x = L + step / 2
                while (x < L + W + step) { dot(x, y, dr, 0xFFFFF3F8.toInt()); x += step }
                y += step
            }
            return
        }
        // Stickers (stay): a heart top right, a star bottom left
        if (shape == WIDE) {
            val b = U / 190f
            sticker(true, L + W - 70f * b, T + 22f * b, b, 12f)
            sticker(false, L + 26f * b, T + H - 62f * b, b, 0f)
        } else {
            val b = U / 190f * 0.75f
            sticker(true, L + W - 50f * b, T + 4f * b, b, 12f)
            sticker(false, L + 7f * b, T + H - 41f * b, b, 0f)
        }
        val face = f(BLACK)
        val lilac = 0xFFAA8CE6.toInt()
        val mint = 0xFF9FE0C9.toInt()
        val white = 0xFFFFFFFF.toInt()
        when (shape) {
            WIDE, SQUARE -> {
                val tc = timeHeight(face, W * if (shape == WIDE) 0.6f else 0.7f, H * if (shape == WIDE) 0.31f else 0.24f)
                val ph = H * if (shape == WIDE) 0.16f else 0.13f
                val gap = H * 0.09f
                val top = T + (H - tc - gap - ph) / 2 + if (shape == SQUARE) H * 0.04f else 0f
                c.save()
                c.rotate(-3f, L + W / 2, top + tc / 2)
                // A hard shadow under the lettering, then the white edge
                rf2.set(L, top + tc * 0.14f, L + W, top + tc * 1.14f)
                timeIn(rf2, face, 0xFFD7B9E1.toInt(), 0, false, outline = 0xFFD7B9E1.toInt(), ow = 0.1f)
                rf2.set(L, top, L + W, top + tc)
                timeIn(rf2, face, lilac, 0, false, outline = white, ow = 0.1f)
                c.restore()
                pill(m.date, f(BOLD), L + W / 2, top + tc + gap + ph / 2, ph, W * 0.8f, mint, 0xFF2F5A4E.toInt(), white, max(1.5f, U * 0.016f), 0.5f, 0.5f, heart = true)
            }
            else -> {
                c.save()
                c.rotate(-3f, L + W / 2, T + H * 0.42f)
                rf2.set(L + W * 0.12f, T + H * 0.15f + W * 0.05f, L + W * 0.88f, T + H * 0.7f + W * 0.05f)
                timeIn(rf2, face, 0xFFD7B9E1.toInt(), 0, true, outline = 0xFFD7B9E1.toInt(), ow = 0.1f)
                rf2.set(L + W * 0.12f, T + H * 0.15f, L + W * 0.88f, T + H * 0.7f)
                timeIn(rf2, face, lilac, 0, true, outline = white, ow = 0.1f)
                c.restore()
                pill(m.date, f(BOLD), L + W / 2, T + H * 0.82f, W * 0.18f, W * 0.9f, mint, 0xFF2F5A4E.toInt(), white, max(1.5f, U * 0.016f), 0.5f, 0.4f, heart = true)
            }
        }
    }

    /** A heart (or a star) sticker at mockup size × [b], turned [deg]. */
    private fun sticker(heart: Boolean, x: Float, y: Float, b: Float, deg: Float) {
        c.save()
        c.translate(x, y)
        if (deg != 0f) c.rotate(deg)
        path.reset()
        if (heart) {
            val p = floatArrayOf(20f, 36f, 7f, 27f, 1f, 19f, 1f, 11f, 1f, 5f, 6f, 1f, 11f, 1f, 15f, 1f, 18f, 3f, 20f, 7f,
                22f, 3f, 25f, 1f, 29f, 1f, 34f, 1f, 39f, 5f, 39f, 11f, 39f, 19f, 33f, 27f, 20f, 36f)
            path.moveTo(p[0] * b, p[1] * b)
            var i = 2
            while (i + 5 < p.size) { path.cubicTo(p[i] * b, p[i + 1] * b, p[i + 2] * b, p[i + 3] * b, p[i + 4] * b, p[i + 5] * b); i += 6 }
            path.close()
        } else {
            val p = floatArrayOf(18f, 2f, 22f, 13f, 34f, 13f, 24f, 21f, 28f, 33f, 18f, 25f, 8f, 33f, 12f, 21f, 2f, 13f, 14f, 13f)
            path.moveTo(p[0] * b, p[1] * b)
            var i = 2
            while (i < p.size) { path.lineTo(p[i] * b, p[i + 1] * b); i += 2 }
            path.close()
        }
        fill.color = if (heart) 0xFFFFAA8C.toInt() else 0xFFFFD45A.toInt()
        c.drawPath(path, fill)
        line.color = 0xFFFFFFFF.toInt()
        line.strokeWidth = max(1.5f, 3.5f * b)
        line.strokeJoin = Paint.Join.ROUND
        c.drawPath(path, line)
        line.strokeJoin = Paint.Join.MITER
        c.restore()
    }

    // ------------------------------------------------------------------------------------------------ 13 Postcard

    private fun postcard(bg: Boolean) {
        val navy = 0xFF283264.toInt()
        val paperC = 0xFFFAF6EC.toInt()
        val divX = if (shape == WIDE) X(236f) else -1f
        if (bg) {
            fill.color = paperC
            c.drawRect(r, fill)
            if (shape == WIDE) {
                fill.color = 0xFFB4AA96.toInt()
                c.drawRect(divX - S(1f), Y(20f), divX + S(1f), Y(170f), fill)
                fill.color = 0xFFD2C8B4.toInt()
                c.drawRect(X(254f), Y(150f), X(384f), Y(150f) + max(1f, S(1f)), fill)
            } else {
                fill.color = 0xFFD2C8B4.toInt()
                val y = T + H * if (shape == TALL) 0.95f else 0.93f
                c.drawRect(L + W * 0.08f, y, L + W * 0.6f, y + max(1f, U * 0.006f), fill)
            }
            return
        }
        // The stamp (a sticker)
        val b = U / 190f
        val sw = 58f * b
        val shh = 70f * b
        rf2.set(L + W - 16f * b - sw, T + 16f * b, L + W - 16f * b, T + 16f * b + shh)
        fill.color = paperC
        c.drawRect(rf2, fill)
        line.color = 0xFFC8BCA4.toInt()
        line.strokeWidth = max(1.5f, 3f * b)
        line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(line.strokeWidth, line.strokeWidth), 0f)
        rf.set(rf2.left + line.strokeWidth / 2, rf2.top + line.strokeWidth / 2, rf2.right - line.strokeWidth / 2, rf2.bottom - line.strokeWidth / 2)
        c.drawRect(rf, line)
        line.pathEffect = null
        val ins = 8f * b
        fill.color = 0xFF000000.toInt()   // opaque: the paint's alpha also fades a gradient
        fill.shader = LinearGradient(rf2.left + ins, rf2.top + ins, rf2.right - ins * 1.6f, rf2.bottom - ins, 0xFFF59A57.toInt(), 0xFF5A2A72.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(rf2.left + ins, rf2.top + ins, rf2.right - ins, rf2.bottom - ins, fill)
        fill.shader = null
        // The postmark with the date (stays)
        val pmR = if (shape == SQUARE) U * 0.14f else 36f * b
        val pmx: Float
        val pmy: Float
        when (shape) {
            WIDE -> { pmx = X(298f); pmy = Y(98f) }
            SQUARE -> { pmx = L + W - pmR - W * 0.07f; pmy = T + H - pmR - H * 0.06f }
            else -> { pmx = L + W * 0.62f; pmy = T + H - pmR - 30f * b }
        }
        c.save()
        c.rotate(-12f, pmx, pmy)
        val pmInk = 0xFF58586F.toInt()
        if (halo) dot(pmx, pmy, pmR, paperC)
        line.color = 0xFF66657A.toInt()
        line.strokeWidth = max(1.2f, 2f * b)
        c.drawCircle(pmx, pmy, pmR - line.strokeWidth / 2, line)
        lineAt(up(m.dayShort), BOLD, pmx, pmy - pmR * 0.3f, pmR * 1.3f, pmR * 0.22f, pmInk, outline = 0)
        lineAt("${m.dayNum} ${up(m.monthShort)}", f(BOLD), pmx, pmy + pmR * 0.2f, pmR * 1.5f, pmR * 0.32f, pmInk, outline = 0)
        c.restore()
        // Greetings at … and the time in yellow with a dark edge
        val face = f(SERIF_B)
        val yellow = 0xFFFFD25A.toInt()
        val edgeC = 0xFF28203C.toInt()
        when (shape) {
            WIDE -> {
                val maxW = divX - X(24f) - S(14f)
                val g0 = H * 0.06f
                val c0 = H * 0.065f
                val tc = timeHeight(face, maxW, H * 0.29f)
                val top = T + H * 0.47f - (c0 + g0 + tc) / 2
                lineAt("Greetings at", f(SERIF_I), X(24f), top + c0 / 2, maxW, c0, navy, Paint.Align.LEFT, paperC)
                rf.set(X(24f), top + c0 + g0, X(24f) + maxW, top + c0 + g0 + tc)
                timeIn(rf, face, yellow, 0, false, Paint.Align.LEFT, outline = edgeC, ow = 0.055f)
            }
            SQUARE -> {
                val x = L + W * 0.09f
                lineAt("Greetings at", f(SERIF_I), x, T + H * 0.15f, rf2.left - x - W * 0.04f, H * 0.055f, navy, Paint.Align.LEFT, paperC)
                // Under the stamp, left of the postmark
                rf.set(x, T + H * 0.47f, L + W * 0.66f, T + H * 0.69f)
                timeIn(rf, face, yellow, 0, false, Paint.Align.LEFT, outline = edgeC, ow = 0.055f)
            }
            else -> {
                val x = L + W * 0.1f
                lineAt("Greetings", f(SERIF_I), x, rf2.bottom + H * 0.05f, W * 0.8f, W * 0.065f, navy, Paint.Align.LEFT, paperC)
                lineAt("at", f(SERIF_I), x, rf2.bottom + H * 0.1f, W * 0.8f, W * 0.065f, navy, Paint.Align.LEFT, paperC)
                rf.set(x, rf2.bottom + H * 0.14f, L + W * 0.9f, T + H * 0.68f)
                timeIn(rf, face, yellow, 0, true, Paint.Align.LEFT, outline = edgeC, ow = 0.055f)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ 14 Terminal

    private fun terminal(bg: Boolean) {
        val black = 0xFF020A04.toInt()
        val green = 0xFF39FF6A.toInt()
        val dim = 0xFF1FA544.toInt()
        val pad = U * 0.1f
        if (bg) {
            fill.color = black
            c.drawRect(r, fill)
            // The screen's fine lines, and a thin frame
            fill.color = 0xFF04120A.toInt()
            val step = max(3f, U * 0.03f)
            val t = max(1f, step * 0.3f)
            var y = T
            while (y < T + H) { c.drawRect(L, y, L + W, min(T + H, y + t), fill); y += step }
            line.color = 0xFF0C3A18.toInt()
            line.strokeWidth = max(1.5f, U * 0.012f)
            val inset = pad * 0.45f + line.strokeWidth / 2
            rf.set(L + inset, T + inset, L + W - inset, T + H - inset)
            c.drawRect(rf, line)
            return
        }
        // C:\> TIME, the time (the hour over the minutes when tall), the date with the cursor
        val face = f(Term.face)
        val cap = U * 0.065f
        val x = L + pad
        val maxW = W - pad * 2
        lineAt("C:\\> TIME", Term.face, x, T + pad + cap / 2, maxW, cap, dim, Paint.Align.LEFT, black)
        val dateText = "${up(m.dayShort)} ${m.dayNum} ${up(m.monthShort)}_"
        lineAt(dateText, face, x, T + H - pad - cap / 2, maxW, cap, green, Paint.Align.LEFT, black)
        rf.set(x, T + pad + cap + U * 0.07f, x + maxW, T + H - pad - cap - U * 0.07f)
        timeIn(rf, face, green, black, shape == TALL, Paint.Align.LEFT)
    }

    // ------------------------------------------------------------------------------------------------ 15 Video store

    /** A VCR: its name on the lid, the time in red LED digits on its black display (or in the font you chose), the date and ▶ PLAY. */
    private fun vhs(bg: Boolean, rad: Float) {
        val cream = 0xFFFFF1DC.toInt()
        val yellow = 0xFFFFD23F.toInt()
        val pad = U * 0.09f
        val cap = U * 0.07f
        val gapY = U * 0.06f
        // The display, between the name and the date
        rf2.set(L + pad, T + pad + cap + gapY, L + W - pad, T + H - pad - cap - gapY)
        val useLed = font == null
        val rows = if (shape == TALL && m.mm.isNotEmpty()) listOf(m.hh, m.mm) else listOf(m.time)
        // LED digits: as big as fit, centered (the unlit ones show on the display, behind)
        val rowGap = rf2.height() * 0.08f
        val dh = rows.minOf { s -> min((rf2.height() * 0.66f - rowGap * (rows.size - 1)) / rows.size, rf2.width() * 0.84f / max(0.1f, Vhs.ledWidth(s, 1f))) }
        val blockH = dh * rows.size + rowGap * (rows.size - 1)
        if (bg) {
            fill.color = 0xFF2B2B2E.toInt()
            c.drawRect(r, fill)
            fill.color = 0xFF45454B.toInt()
            c.drawRect(L, T, L + W, T + max(2f, U * 0.03f), fill)          // the lid's edge
            val ir = max(0f, rad * 0.4f)
            fill.color = 0xFF000000.toInt()
            c.drawRoundRect(rf2, ir, ir, fill)
            if (useLed) rows.forEachIndexed { i, s ->
                val ghost = s.map { ch -> if (ch == ':') ':' else '8' }.joinToString("")
                Vhs.led(c, ghost, rf2.centerX() - Vhs.ledWidth(ghost, dh) / 2, rf2.centerY() - blockH / 2 + i * (dh + rowGap), dh, Vhs.LED_OFF, Vhs.LED_OFF)
            }
            return
        }
        lineAt("TWIN VCR", Vhs.face, L + pad, T + pad + cap / 2, W - pad * 2, cap, cream, Paint.Align.LEFT, 0xFF2B2B2E.toInt())
        if (useLed) {
            // (on the unlit 8s drawn behind: the same places)
            rows.forEachIndexed { i, s ->
                Vhs.led(c, s, rf2.centerX() - Vhs.ledWidth(s, dh) / 2, rf2.centerY() - blockH / 2 + i * (dh + rowGap), dh, Vhs.LED, 0,
                    edge = if (halo) 0xFF000000.toInt() else 0)
            }
        } else {
            rf.set(rf2.left + rf2.width() * 0.08f, rf2.top + rf2.height() * 0.12f, rf2.right - rf2.width() * 0.08f, rf2.bottom - rf2.height() * 0.12f)
            timeIn(rf, f(Vhs.face), Vhs.LED, 0xFF000000.toInt(), shape == TALL)
        }
        val dateText = "${up(m.dayShort)} ${m.dayNum} ${up(m.monthShort)}"
        val dy = T + H - pad - cap / 2
        if (shape == WIDE) {
            lineAt(dateText, f(Vhs.face), L + pad, dy, W * 0.55f, cap, cream, Paint.Align.LEFT, 0xFF2B2B2E.toInt())
            // ▶ PLAY on the right
            val ps = fit("PLAY", Vhs.face, W * 0.3f, cap, "H")
            val pw = widthOf("PLAY", Vhs.face, ps)
            val tx = L + W - pad - pw
            say("PLAY", Vhs.face, ps, tx, dy, yellow, Paint.Align.LEFT, edge(yellow), "H")
            val ts = cap * 1.05f
            path.reset()
            path.moveTo(tx - ts * 1.25f, dy - ts / 2)
            path.lineTo(tx - ts * 0.35f, dy)
            path.lineTo(tx - ts * 1.25f, dy + ts / 2)
            path.close()
            fill.color = yellow
            c.drawPath(path, fill)
        } else {
            lineAt(dateText, f(Vhs.face), L + W / 2, dy, W - pad * 2, cap, cream, Paint.Align.CENTER, 0xFF2B2B2E.toInt())
        }
    }

    // ------------------------------------------------------------------------------------------------ 16 Flip clock

    private fun flip(bg: Boolean) {
        val face = f(BOLD)
        // Two flap cards: the hour and the minutes
        val dateCap = U * 0.052f
        val gapC = U * 0.063f
        val twoRows = shape == TALL
        val area = RectF(L + W * 0.08f, T + U * 0.1f, L + W * 0.92f, T + H - U * 0.1f - dateCap - U * 0.08f)
        val bh: Float
        val size: Float
        val wH: Float
        val wM: Float
        if (!twoRows) {
            val h0 = min(area.height(), U * 0.66f)
            var s0 = fit("00", face, 1000f, h0 * 0.55f)
            var w1 = max(widthOf(m.hh, face, s0) + h0 * 0.52f, h0 * 0.94f)
            var w2 = widthOf(m.mm, face, s0) + h0 * 0.52f
            val q = min(1f, area.width() / (w1 + gapC + w2))
            bh = h0 * q; s0 *= q; w1 *= q; w2 *= q
            size = s0; wH = w1; wM = w2
        } else {
            val h0 = min((area.height() - gapC) / 2, area.width() * 0.9f)
            size = min(fit("00", face, area.width() * 0.8f, h0 * 0.55f),
                min(fit(m.hh, face, area.width() * 0.8f, h0 * 0.55f), fit(m.mm, face, area.width() * 0.8f, h0 * 0.55f)))
            bh = h0
            wH = area.width(); wM = area.width()
        }
        val blockH = if (twoRows) bh * 2 + gapC else bh
        val y0 = area.top + (area.height() - blockH) / 2
        val cells = if (twoRows) listOf(
            RectF(L + (W - wH) / 2, y0, L + (W + wH) / 2, y0 + bh),
            RectF(L + (W - wM) / 2, y0 + bh + gapC, L + (W + wM) / 2, y0 + bh * 2 + gapC))
        else {
            val x0 = L + (W - (wH + gapC + wM)) / 2
            listOf(RectF(x0, y0, x0 + wH, y0 + bh), RectF(x0 + wH + gapC, y0, x0 + wH + gapC + wM, y0 + bh))
        }
        if (bg) {
            fill.color = 0xFF161616.toInt()
            c.drawRect(r, fill)
            for (cell in cells) {
                fill.color = 0xFF2B2B2B.toInt()
                c.drawRoundRect(cell, bh * 0.08f, bh * 0.08f, fill)
                fill.color = 0xFF0C0C0C.toInt()
                c.drawRect(cell.left, cell.top + bh * 0.495f, cell.right, cell.top + bh * 0.51f, fill)
            }
            return
        }
        val ink = 0xFFF2F2F2.toInt()
        say(m.hh, face, size, cells[0].centerX(), cells[0].centerY(), ink, outline = edge(ink))
        say(m.mm, face, size, cells[1].centerX(), cells[1].centerY(), ink, outline = edge(ink))
        lineAt(up(m.date), f(BOLD), L + W / 2, T + H - U * 0.1f - dateCap / 2, W * 0.84f, dateCap, 0xFF9A9A9A.toInt(), spacing = 0.2f)
    }

    // ------------------------------------------------------------------------------------------------ 17 Analog

    private fun analog(bg: Boolean) {
        val dark = 0xFF1E1E22.toInt()
        val red = 0xFFD8392B.toInt()
        val fr: Float
        val fx: Float
        val fy: Float
        when (shape) {
            WIDE -> { fr = H * 0.38f; fx = L + W * 0.07f + fr; fy = T + H / 2 }
            SQUARE -> { fr = H * 0.33f; fx = L + W / 2; fy = T + H * 0.42f }
            else -> { fr = W * 0.4f; fx = L + W / 2; fy = T + W * 0.12f + fr }
        }
        if (bg) {
            fill.color = 0xFFF2EEE8.toInt()
            c.drawRect(r, fill)
            dot(fx, fy, fr, 0xFFFFFFFF.toInt())
            return
        }
        val q = fr / 72f
        if (halo) { line.color = 0xF2FFFFFF.toInt(); line.strokeWidth = max(2f, 7f * q); c.drawCircle(fx, fy, fr - 1.5f * q, line) }
        line.color = dark
        line.strokeWidth = max(1.5f, 3f * q)
        c.drawCircle(fx, fy, fr - 1.5f * q, line)
        line.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 12) {
            val a = i * PI / 6
            val big = i % 3 == 0
            val r0 = if (big) 55f * q else 59f * q
            val r1 = 66f * q
            line.strokeWidth = max(1f, (if (big) 4f else 2f) * q)
            c.drawLine(fx + (sin(a) * r0).toFloat(), fy - (cos(a) * r0).toFloat(), fx + (sin(a) * r1).toFloat(), fy - (cos(a) * r1).toFloat(), line)
        }
        val ha = ((m.hour % 12) + m.minute / 60.0) * PI / 6
        val ma = m.minute * PI / 30
        for (pass in 0..(if (halo) 1 else 0)) {
            val out = halo && pass == 0
            line.color = if (out) 0xF2FFFFFF.toInt() else dark
            val extra = if (out) 3f * q else 0f
            line.strokeWidth = max(2f, 6f * q) + extra
            c.drawLine(fx, fy, fx + (sin(ha) * 41f * q).toFloat(), fy - (cos(ha) * 41f * q).toFloat(), line)
            line.strokeWidth = max(1.5f, 4f * q) + extra
            c.drawLine(fx, fy, fx + (sin(ma) * 58f * q).toFloat(), fy - (cos(ma) * 58f * q).toFloat(), line)
        }
        line.strokeCap = Paint.Cap.BUTT
        dot(fx, fy, 5f * q, red)
        // The date
        val bold = f(BOLD)
        val big = f(BLACK)
        val sub = 0xFF5E5A54.toInt()
        val paperC = 0xFFF2EEE8.toInt()
        when (shape) {
            WIDE -> {
                val x = fx + fr + W * 0.065f
                val maxW = L + W - x - W * 0.04f
                val c0 = H * 0.058f
                val s1 = fit("${m.dayNum}", big, maxW, H * 0.24f)
                val c1 = capOf(big, s1)
                val c2 = H * 0.068f
                val g = H * 0.07f
                val top = T + (H - c0 - g - c1 - g - c2) / 2
                lineAt(up(m.day), bold, x, top + c0 / 2, maxW, c0, red, Paint.Align.LEFT, paperC, 0.2f)
                say("${m.dayNum}", big, s1, x, top + c0 + g + c1 / 2, dark, Paint.Align.LEFT, edge(dark, paperC))
                lineAt(m.month, f(REG), x, top + c0 + g + c1 + g + c2 / 2, maxW, c2, sub, Paint.Align.LEFT, paperC)
            }
            SQUARE -> {
                val y = fy + fr + (T + H - fy - fr) / 2
                val s = "${up(m.dayShort)} ${m.dayNum} ${up(m.monthShort)}"
                lineAt(s, bold, L + W / 2, y, W * 0.84f, H * 0.06f, dark, light = paperC, spacing = 0.1f)
            }
            else -> {
                val top = fy + fr
                val left = T + H - top
                lineAt(up(m.day), bold, L + W / 2, top + left * 0.2f, W * 0.84f, W * 0.06f, red, light = paperC, spacing = 0.2f)
                val s1 = fit("${m.dayNum}", big, W * 0.8f, left * 0.32f)
                say("${m.dayNum}", big, s1, L + W / 2, top + left * 0.5f, dark, outline = edge(dark, paperC))
                lineAt(m.month, f(REG), L + W / 2, top + left * 0.8f, W * 0.84f, W * 0.07f, sub, light = paperC)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ 18 LCD

    private fun lcd(bg: Boolean, rad: Float) {
        val inset = U * 0.074f
        rf2.set(L + inset, T + inset, L + W - inset, T + H - inset)
        val lit = 0xFF263018.toInt()
        val ghost = 0xFFA4B18D.toInt()
        val glass = 0xFFB7C49E.toInt()
        // The digits: "h:mm" in 4 places (wide / square), or hour over minutes (tall). Also from a phone language with its own digits.
        val digs = IntArray(4) { -1 }
        val hh = m.hh.filter { it.isDigit() }
        val mm = m.mm.filter { it.isDigit() }
        if (hh.length >= 2) { digs[0] = Character.digit(hh[hh.length - 2], 10); digs[1] = Character.digit(hh[hh.length - 1], 10) } else if (hh.length == 1) digs[1] = Character.digit(hh[0], 10)
        if (mm.length >= 2) { digs[2] = Character.digit(mm[0], 10); digs[3] = Character.digit(mm[1], 10) }
        val twoRows = shape == TALL
        val dateCap = rf2.height() * if (twoRows) 0.035f else 0.085f
        val area = RectF(rf2.left + rf2.width() * 0.08f, rf2.top + rf2.height() * 0.1f, rf2.right - rf2.width() * 0.08f,
            rf2.bottom - rf2.height() * 0.1f - dateCap * 2.6f)
        val unitW = if (twoRows) 124f else 234f     // tall: 2 digits (104) + room for the slant
        val unitH = if (twoRows) 80f * 2 + 24f else 80f
        val q = min(area.width() / unitW, area.height() / unitH)
        val x0 = area.centerX() - unitW * q / 2
        val y0 = area.centerY() - unitH * q / 2
        if (bg) {
            fill.color = 0xFF2B2F25.toInt()
            c.drawRect(r, fill)
            val ir = max(0f, rad * 0.45f)
            fill.color = glass
            c.drawRoundRect(rf2, ir, ir, fill)
            c.save()
            c.clipRect(rf2.left, rf2.top, rf2.right, rf2.top + max(1.5f, U * 0.016f))
            fill.color = 0xFF96A182.toInt()
            c.drawRoundRect(rf2, ir, ir, fill)
            c.restore()
        }
        c.save()
        c.skew(-0.105f, 0f)
        // skew moves x by -0.105 y: put it back around the digits' middle
        c.translate(0.105f * (y0 + unitH * q / 2), 0f)
        for (i in 0 until 4) {
            val dx: Float
            val dy: Float
            if (twoRows) { dx = x0 + (10f + if (i % 2 == 0) 0f else 52f) * q; dy = y0 + (if (i < 2) 0f else 104f) * q }
            else { dx = x0 + floatArrayOf(6f, 58f, 130f, 182f)[i] * q; dy = y0 }
            val bits = if (digs[i] in 0..9) SEG[digs[i]] else 0
            for (s in 0 until 7) {
                val on = bits and (1 shl s) != 0
                if (on == bg) continue          // the background has the unlit ones, the front the lit ones
                segment(s, dx, dy, q, if (on) lit else ghost)
            }
        }
        if (!twoRows && !bg) {
            fill.color = lit
            c.drawRect(x0 + 114f * q, y0 + 22f * q, x0 + 122f * q, y0 + 30f * q, fill)
            c.drawRect(x0 + 114f * q, y0 + 48f * q, x0 + 122f * q, y0 + 56f * q, fill)
        }
        c.restore()
        if (bg) return
        val dateText = "${up(m.dayShort)} ${if (m.dayNum < 10) "0" else ""}${m.dayNum} ${up(m.monthShort)}"
        lineAt(dateText, f(MONO_REG), rf2.centerX(), rf2.bottom - rf2.height() * 0.1f - dateCap * 1.1f, rf2.width() * 0.84f, dateCap, lit, light = glass, spacing = 0.15f)
    }

    /** Segment [s] (a–g) of a digit at ([x], [y]), 40 × 80 × [q]. */
    private fun segment(s: Int, x: Float, y: Float, q: Float, col: Int) {
        val p = when (s) {
            0 -> floatArrayOf(5f, 2f, 35f, 2f, 31f, 10f, 9f, 10f)
            1 -> floatArrayOf(40f, 7f, 40f, 39f, 32f, 35f, 32f, 11f)
            2 -> floatArrayOf(40f, 41f, 40f, 73f, 32f, 69f, 32f, 45f)
            3 -> floatArrayOf(9f, 70f, 31f, 70f, 35f, 78f, 5f, 78f)
            4 -> floatArrayOf(0f, 41f, 8f, 45f, 8f, 69f, 0f, 73f)
            5 -> floatArrayOf(0f, 7f, 8f, 11f, 8f, 35f, 0f, 39f)
            else -> floatArrayOf(5f, 40f, 9f, 36f, 31f, 36f, 35f, 40f, 31f, 44f, 9f, 44f)
        }
        path.reset()
        path.moveTo(x + p[0] * q, y + p[1] * q)
        var i = 2
        while (i < p.size) { path.lineTo(x + p[i] * q, y + p[i + 1] * q); i += 2 }
        path.close()
        if (!halo || col != 0xFF263018.toInt()) {
            fill.color = col
            c.drawPath(path, fill)
            return
        }
        line.color = 0xF2E4ECD4.toInt()
        line.strokeWidth = max(2f, 3f * q)
        line.strokeJoin = Paint.Join.ROUND
        c.drawPath(path, line)
        line.strokeJoin = Paint.Join.MITER
        fill.color = col
        c.drawPath(path, fill)
    }

    // ------------------------------------------------------------------------------------------------ 19 Word clock

    private fun words(bg: Boolean) {
        if (bg) {
            fill.color = 0xFF121212.toInt()
            c.drawRect(r, fill)
        }
        // Which words are lit (5-minute steps, English)
        val five = m.minute / 5
        val hour12 = (m.hour + (if (five >= 7) 1 else 0)) % 12
        val lit = HashSet<String>()
        lit += "IT"; lit += "IS"
        when (five) {
            0 -> lit += "OCLOCK"
            1, 11 -> lit += "FIVE_M"
            2, 10 -> lit += "TEN_M"
            3, 9 -> lit += "QUARTER"
            4, 8 -> lit += "TWENTY"
            5, 7 -> { lit += "TWENTY"; lit += "FIVE_M" }
            6 -> lit += "HALF"
        }
        if (five in 1..6) lit += "PAST" else if (five >= 7) lit += "TO"
        lit += "HOUR"
        val grid: Array<String>
        val marks: Array<Array<Pair<String, IntRange>>>
        val hw = HOURS[hour12]
        when (shape) {
            WIDE -> {
                grid = arrayOf("ITKISHALFXTEN", "QUARTERTWENTY", "FIVEZPASTKTOB", hourRow(hw, 13, "OCLOCK"))
                marks = arrayOf(
                    arrayOf("IT" to 0..1, "IS" to 3..4, "HALF" to 5..8, "TEN_M" to 10..12),
                    arrayOf("QUARTER" to 0..6, "TWENTY" to 7..12),
                    arrayOf("FIVE_M" to 0..3, "PAST" to 5..8, "TO" to 10..11),
                    arrayOf("HOUR" to (0 until hw.length), "OCLOCK" to 7..12))
            }
            SQUARE -> {
                grid = arrayOf("ITLISXHALF", "QUARTERTEN", "TWENTYFIVE", "PASTKTOWYZ", hourRow(hw, 10, ""), "ZXVBOCLOCK")
                marks = arrayOf(
                    arrayOf("IT" to 0..1, "IS" to 3..4, "HALF" to 6..9),
                    arrayOf("QUARTER" to 0..6, "TEN_M" to 7..9),
                    arrayOf("TWENTY" to 0..5, "FIVE_M" to 6..9),
                    arrayOf("PAST" to 0..3, "TO" to 5..6),
                    arrayOf("HOUR" to (0 until hw.length)),
                    arrayOf("OCLOCK" to 4..9))
            }
            else -> {
                grid = arrayOf("ITXISKZ", "HALFTEN", "QUARTER", "TWENTYX", "FIVEKTO", "PASTZWY", hourRow(hw, 7, ""), "OCLOCKX")
                marks = arrayOf(
                    arrayOf("IT" to 0..1, "IS" to 3..4),
                    arrayOf("HALF" to 0..3, "TEN_M" to 4..6),
                    arrayOf("QUARTER" to 0..6),
                    arrayOf("TWENTY" to 0..5),
                    arrayOf("FIVE_M" to 0..3, "TO" to 5..6),
                    arrayOf("PAST" to 0..3),
                    arrayOf("HOUR" to (0 until hw.length)),
                    arrayOf("OCLOCK" to 0..5))
            }
        }
        val cols = grid[0].length
        val rows = grid.size
        val dateCap = U * 0.042f
        val padX = W * 0.07f
        val padY = H * 0.1f
        val bottom = T + H - padY - dateCap * 1.6f
        val cw = (W - padX * 2) / cols
        val rh = (bottom - (T + padY)) / rows
        val face = f(MONO)
        val size = fit("W", face, cw * 0.82f, min(rh * 0.62f, cw * 0.95f), "H")
        val on = 0xFFFFFFFF.toInt()
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val ch = grid[row].getOrElse(col) { ' ' }
                val isLit = marks[row].any { (key, range) -> col in range && key in lit }
                if (isLit == bg) continue
                val x = L + padX + cw * (col + 0.5f)
                val y = T + padY + rh * (row + 0.5f)
                say(ch.toString(), face, size, x, y, if (isLit) on else 0xFF383838.toInt(), outline = if (isLit) edge(on) else 0, ref = "H")
            }
        }
        if (!bg) lineAt(up(m.date), f(BOLD), L + W - padX * 0.5f, T + H - padY * 0.6f - dateCap / 2, W * 0.6f, dateCap, 0xFF888888.toInt(), Paint.Align.RIGHT, spacing = 0.18f)
    }

    /** The hour word at the start of a row [n] letters long, the rest filled (and [end] at the end). */
    private fun hourRow(hour: String, n: Int, end: String): String {
        val sb = StringBuilder(hour)
        var i = 0
        while (sb.length < n - end.length) { sb.append(FILL[(i * 7 + hour.length) % FILL.length]); i++ }
        sb.append(end)
        return sb.toString().take(n)
    }

    // ------------------------------------------------------------------------------------------------ 20 LED dots

    private fun led(bg: Boolean) {
        if (bg) {
            fill.color = 0xFF0A0A0A.toInt()
            c.drawRect(r, fill)
        }
        val red = 0xFFFF3B30.toInt()
        val off = 0xFF3A0F0C.toInt()
        // Columns: digit (5) gap (1) … colon (1) between gaps
        val rowsOfDigits = if (shape == TALL) listOf(m.hh, m.mm) else listOf(m.time)
        fun colsOf(s: String): Int {
            var n = 0
            for ((i, ch) in s.withIndex()) { if (i > 0) n += 1; n += if (ch == ':') 1 else 5 }
            return n
        }
        val maxCols = rowsOfDigits.maxOf { colsOf(it) }
        val dateCap = U * 0.055f
        val area = RectF(L + W * 0.08f, T + H * 0.1f, L + W * 0.92f, T + H - H * 0.1f - dateCap * 2.4f)
        val lines = rowsOfDigits.size
        val totalRows = 7 * lines + (lines - 1) * 2
        val pitch = min(area.width() / maxCols, area.height() / totalRows)
        val rad = pitch * 0.37f
        var y0 = area.centerY() - totalRows * pitch / 2
        for (s in rowsOfDigits) {
            var x = area.centerX() - colsOf(s) * pitch / 2
            for ((i, ch) in s.withIndex()) {
                if (i > 0) x += pitch
                if (ch == ':') {
                    for (row in 0 until 7) ledDot(x + pitch / 2, y0 + pitch * (row + 0.5f), rad, row == 2 || row == 4, bg, red, off)
                    x += pitch
                    continue
                }
                val d = DOTS.getOrNull(Character.digit(ch, 10))
                for (row in 0 until 7) for (col in 0 until 5) {
                    val on = d != null && (d[row] shr (4 - col)) and 1 == 1
                    ledDot(x + pitch * (col + 0.5f), y0 + pitch * (row + 0.5f), rad, on, bg, red, off)
                }
                x += pitch * 5
            }
            y0 += pitch * 9
        }
        if (!bg) lineAt(up(m.date), f(MONO), L + W / 2, T + H - H * 0.1f - dateCap * 0.8f, W * 0.84f, dateCap, 0xFFFF6A5C.toInt(), spacing = 0.25f)
    }

    private fun ledDot(x: Float, y: Float, rad: Float, on: Boolean, bg: Boolean, red: Int, off: Int) {
        if (on == bg) return
        if (on && halo) dot(x, y, rad * 1.35f, DARK_EDGE)
        dot(x, y, rad, if (on) red else off)
    }

    // ------------------------------------------------------------------------------------------------ 21 Tear-off calendar

    private fun tear(bg: Boolean) {
        val dark = 0xFF222226.toInt()
        val red = 0xFFD8392B.toInt()
        // The page
        when (shape) {
            WIDE -> { val ph = H * 0.79f; val pw = ph * 0.88f; rf2.set(L + W * 0.07f, T + (H - ph) / 2, L + W * 0.07f + pw, T + (H + ph) / 2) }
            SQUARE -> { val ph = H * 0.5f; val pw = ph * 0.88f; rf2.set(L + (W - pw) / 2, T + H * 0.09f, L + (W + pw) / 2, T + H * 0.09f + ph) }
            else -> { val pw = W * 0.7f; val ph = pw / 0.88f; rf2.set(L + (W - pw) / 2, T + H * 0.07f, L + (W + pw) / 2, T + H * 0.07f + ph) }
        }
        val pr = rf2.width() * 0.076f
        val head = rf2.height() * 0.253f
        if (bg) {
            fill.color = 0xFFECE8E1.toInt()
            c.drawRect(r, fill)
            rf.set(rf2.left, rf2.top + rf2.height() * 0.027f, rf2.right, rf2.bottom + rf2.height() * 0.027f)
            fill.color = 0xFFD4D0CB.toInt()
            c.drawRoundRect(rf, pr, pr, fill)
            fill.color = 0xFFFFFFFF.toInt()
            c.drawRoundRect(rf2, pr, pr, fill)
            return
        }
        // The red top of the page (stays with the date)
        c.save()
        c.clipRect(rf2.left, rf2.top, rf2.right, rf2.top + head)
        fill.color = red
        c.drawRoundRect(rf2, pr, pr, fill)
        c.restore()
        val white = 0xFFFFFFFF.toInt()
        lineAt(up(m.monthShort), f(BOLD), rf2.centerX(), rf2.top + head / 2, rf2.width() * 0.8f, head * 0.33f, white, outline = 0, spacing = 0.2f)
        val big = f(BLACK)
        val s1 = fit("${m.dayNum}", big, rf2.width() * 0.8f, rf2.height() * 0.34f)
        say("${m.dayNum}", big, s1, rf2.centerX(), rf2.top + head + rf2.height() * 0.3f, dark, outline = edge(dark, 0xFFFFFFFF.toInt()))
        lineAt(up(m.day), f(BOLD), rf2.centerX(), rf2.bottom - rf2.height() * 0.12f, rf2.width() * 0.84f, rf2.height() * 0.06f, 0xFF6A6A70.toInt(), light = white, spacing = 0.2f)
        val face = f(BLACK)
        when (shape) {
            WIDE -> {
                val x = rf2.right + W * 0.075f
                rf.set(x, T + H * 0.2f, L + W - W * 0.05f, T + H * 0.8f)
                timeIn(rf, face, dark, 0xFFECE8E1.toInt(), false, capMax = H * 0.3f)
            }
            SQUARE -> {
                rf.set(L + W * 0.1f, rf2.bottom + H * 0.06f, L + W * 0.9f, T + H - H * 0.07f)
                timeIn(rf, face, dark, 0xFFECE8E1.toInt(), false)
            }
            else -> {
                rf.set(L + W * 0.12f, rf2.bottom + H * 0.05f, L + W * 0.88f, T + H - H * 0.05f)
                timeIn(rf, face, dark, 0xFFECE8E1.toInt(), true)
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ 22 Day & night arc

    private fun arc(bg: Boolean) {
        val mins = m.hour * 60 + m.minute
        val day = mins in 360 until 1080
        val t = if (day) (mins - 360) / 720f else (((mins - 1080) + 1440) % 1440) / 720f
        // The arc: an half ellipse over the horizon
        val hy: Float
        val ax0: Float
        val ax1: Float
        val ary: Float
        when (shape) {
            WIDE -> { hy = Y(150f); ax0 = X(40f); ax1 = X(360f); ary = S(110f) }
            SQUARE -> { hy = T + H * 0.6f; ax0 = L + W * 0.1f; ax1 = L + W * 0.9f; ary = H * 0.45f }
            else -> { hy = T + H * 0.4f; ax0 = L + W * 0.1f; ax1 = L + W * 0.9f; ary = H * 0.28f }
        }
        val acx = (ax0 + ax1) / 2
        val arx = (ax1 - ax0) / 2
        if (bg) {
            if (day) gradientV(0xFF2E7BD6.toInt(), 0xFF8CC4F2.toInt()) else gradientV(0xFF0B1030.toInt(), 0xFF232A5C.toInt())
            if (!day) {
                val stars = floatArrayOf(30f, 30f, 1.2f, 120f, 20f, 1f, 300f, 24f, 1.3f, 370f, 60f, 1f, 60f, 90f, 1f, 340f, 110f, 1.1f)
                var i = 0
                while (i < stars.size) { dot(L + stars[i] / 400f * W, T + stars[i + 1] / 190f * H, max(0.8f, stars[i + 2] * U / 190f), 0xFFFFFFFF.toInt()); i += 3 }
            }
            rf.set(ax0, hy - ary, ax1, hy + ary)
            line.color = 0x59FFFFFF
            line.strokeWidth = max(1f, U * 0.011f)
            line.pathEffect = android.graphics.DashPathEffect(floatArrayOf(U * 0.032f, U * 0.037f), 0f)
            c.drawArc(rf, 180f, 180f, false, line)
            line.pathEffect = null
            line.color = 0x40FFFFFF
            line.strokeWidth = max(1f, U * 0.008f)
            c.drawLine(L + W * 0.05f, hy, L + W * 0.95f, hy, line)
            return
        }
        // Sun or moon on the arc (stays)
        val a = PI * (1 - t)
        val sx = acx + (cos(a) * arx).toFloat()
        val sy = hy - (sin(a) * ary).toFloat()
        val sr = U * 0.068f
        if (day) {
            dot(sx, sy, sr, 0xFFFFD24A.toInt())
        } else {
            path.reset()
            path.addCircle(sx, sy, sr, Path.Direction.CW)
            path2.reset()
            path2.addCircle(sx + sr * 0.46f, sy - sr * 0.3f, sr * 0.85f, Path.Direction.CW)
            path.op(path2, Path.Op.DIFFERENCE)
            fill.color = 0xFFF4E9C8.toInt()
            c.drawPath(path, fill)
        }
        val face = f(BOLD)
        val white = 0xFFFFFFFF.toInt()
        val sub = if (day) 0xFFEAF4FF.toInt() else 0xFFC9CCE6.toInt()
        val label = "${m.date} · ${if (day) "day" else "night"}"
        when (shape) {
            WIDE -> {
                val tc = timeHeight(face, W * 0.5f, H * 0.2f)
                rf.set(L, Y(100f) - tc / 2, L + W, Y(100f) + tc / 2)
                timeIn(rf, face, white, 0, false)
                lineAt(label, f(REG), L + W / 2, Y(168f), W * 0.8f, S(10f), sub)
            }
            SQUARE -> {
                // At most 0.48 W × 0.15 H inside the arc: the sun / moon's path never reaches it
                val tc = timeHeight(face, W * 0.48f, H * 0.15f)
                rf.set(L, hy - H * 0.05f - tc, L + W, hy - H * 0.05f)
                timeIn(rf, face, white, 0, false)
                lineAt(m.date, f(REG), L + W / 2, hy + H * 0.13f, W * 0.84f, H * 0.055f, sub)
                lineAt(if (day) "day" else "night", f(REG), L + W / 2, hy + H * 0.25f, W * 0.84f, H * 0.045f, sub)
            }
            else -> {
                rf.set(L + W * 0.15f, hy + H * 0.05f, L + W * 0.85f, T + H * 0.8f)
                timeIn(rf, face, white, 0, true)
                lineAt(m.date, f(REG), L + W / 2, T + H * 0.87f, W * 0.84f, W * 0.06f, sub)
                lineAt(if (day) "day" else "night", f(REG), L + W / 2, T + H * 0.93f, W * 0.84f, W * 0.05f, sub)
            }
        }
    }
}
