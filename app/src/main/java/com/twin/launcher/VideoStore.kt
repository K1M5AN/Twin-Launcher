package com.twin.launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * "Video store": your games are tapes in an old video store. The top screen shows the game's tape box (its cover,
 * the name on the box, a NEW RELEASE or STAFF PICK sticker), its picture on an old TV with PLAY on the screen, and a
 * VCR whose display counts the time you played; ▶ PLAY (or A) starts it. On the bottom screen the games are tapes
 * side by side on one shelf, their spines out ([VhsShelf]); "Video store boxes" shows them as tape boxes on wooden
 * shelves instead (and Free style always does). The selected one is pulled out with a yellow edge. Everything
 * solid: no blur, nothing see-through.
 */
object Vhs {
    // Its own look: a dark purple store; Light = a pale lavender store, OLED = a black one
    val tone get() = LauncherState.toneFor(Tone.DARK)
    val WALL get() = tone.pick(0xFFEDE4F7.toInt(), 0xFF23163F.toInt(), 0xFF000000.toInt())
    val WALL2 get() = tone.pick(0xFFE4D8F1.toInt(), 0xFF2A1B4A.toInt(), 0xFF0B0812.toInt())
    /** Text on the wall. */
    val INK get() = tone.pick(0xFF2A1B4A.toInt(), 0xFFFFF1DC.toInt(), 0xFFFFF1DC.toInt())
    val DIM get() = tone.pick(0xFF5B4A7A.toInt(), 0xFFCDB9E6.toInt(), 0xFFCDB9E6.toInt())
    /** The TV, the VCR and the dock's buttons. */
    val BODY get() = tone.pick(0xFFCDCBD6.toInt(), 0xFF2B2B2E.toInt(), 0xFF161618.toInt())
    val BODY_EDGE get() = tone.pick(0xFFA9A7B4.toInt(), 0xFF45454B.toInt(), 0xFF2E2E33.toInt())
    val BODY_DARK get() = tone.pick(0xFFB2B0BD.toInt(), 0xFF1E1E21.toInt(), 0xFF0C0C0D.toInt())
    /** Text on the TV and the VCR. */
    val BODY_INK get() = tone.pick(0xFF2A1B4A.toInt(), 0xFFFFF1DC.toInt(), 0xFFFFF1DC.toInt())
    /** A solid shadow under what stands out (no blur). */
    val SHADOW get() = tone.pick(0xFFCDBFE0.toInt(), 0xFF150D27.toInt(), 0xFF1A1A1E.toInt())
    val SHELF get() = tone.pick(0xFFB98A5E.toInt(), 0xFF7A4E2D.toInt(), 0xFF4A301C.toInt())
    val SHELF_DARK get() = tone.pick(0xFF94683F.toInt(), 0xFF5A3920.toInt(), 0xFF32200F.toInt())
    /** Selection and the A key: yellow in the dark store, red in the light one (yellow wouldn't show on lavender). */
    val HI get() = tone.pick(0xFFC8283A.toInt(), 0xFFFFD23F.toInt(), 0xFFFFD23F.toInt())
    val ON_HI get() = tone.pick(0xFFFFFFFF.toInt(), 0xFF141418.toInt(), 0xFF141418.toInt())
    /** The selected one while the controller is on the dock or the filters. */
    val HI_DIM get() = tone.pick(0xFFD9A0A8.toInt(), 0xFF8C7426.toInt(), 0xFF8C7426.toInt())
    /** Unlit page dots and small lines. */
    val LINE get() = tone.pick(0xFFC9BCDB.toInt(), 0xFF4A3A6B.toInt(), 0xFF2A2238.toInt())
    /** The store's back wall behind the shelf of tapes (dark wood; light wood on Light), and the seams between its boards. */
    val STORE get() = tone.pick(0xFFE9DCCB.toInt(), 0xFF3B2414.toInt(), 0xFF000000.toInt())
    val STORE_SEAM get() = tone.pick(0xFFDCCBB5.toInt(), 0xFF331E10.toInt(), 0xFF000000.toInt())
    /** Small text on that wall. */
    val STORE_INK get() = tone.pick(0xFF5A3A22.toInt(), 0xFFE9D8C4.toInt(), 0xFFE9D8C4.toInt())
    /** The dock's divider and unlit dots there. */
    const val STORE_LINE = 0xFF55555C.toInt()
    const val CASE = 0xFF141418.toInt()
    const val YELLOW = 0xFFFFD23F.toInt()
    const val RED = 0xFFC8283A.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val SCREEN = 0xFF000000.toInt()
    const val BLUE = 0xFF1E3FBF.toInt()
    const val LED = 0xFFFF4A3D.toInt()
    const val LED_OFF = 0xFF2A0C0A.toInt()

    private val CONDENSED: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    /** Bebas Neue (assets/fonts/tall.ttf), tall capitals like on a tape box; else Android's condensed letters. */
    val face: Typeface get() = Skins.font("tall", CONDENSED)

    private val fill = Ui.paint()

    /** The store's wall: wide upright stripes. */
    fun wall(c: Canvas, w: Float, h: Float) {
        c.drawColor(WALL)
        fill.color = WALL2
        val sw = max(8f, h * 0.056f)
        var x = sw
        while (x < w) { c.drawRect(x, 0f, x + sw, h, fill); x += sw * 2 }
    }

    /** The back wall behind the shelf of tapes: wooden boards (OLED: plain black). */
    fun store(c: Canvas, w: Float, h: Float) {
        c.drawColor(STORE)
        if (tone == Tone.OLED) return
        fill.color = STORE_SEAM
        val t = max(2f, w * 0.002f)
        for (i in 1 until 6) {
            val x = w * i / 6f
            c.drawRect(x - t / 2, 0f, x + t / 2, h, fill)
        }
    }

    /** A tape's spine: its system's color, a little lighter or darker for each game (so one system's shelf isn't all one color). */
    fun spineColor(item: Item): Int = when (item) {
        is GameItem -> shade(item.system?.color ?: 0xFF5A3E8C.toInt(), ((item.key.hashCode() ushr 8) % 9 - 4) * 0.05f)
        is FolderItem -> item.sys.color
        is AppItem -> 0xFF3A3A40.toInt()
    }

    /** [c] toward white ([k] > 0) or black ([k] < 0) by |k|, solid. */
    private fun shade(c: Int, k: Float): Int {
        val to = if (k > 0f) 255f else 0f
        val f = abs(k)
        fun ch(s: Int) = ((((c shr s) and 0xFF) * (1f - f) + to * f).toInt().coerceIn(0, 255)) shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }

    /** White or black, whichever reads better on [bg]. */
    fun inkOn(bg: Int): Int {
        fun ch(s: Int): Double {
            val v = ((bg shr s) and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        val l = 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
        // contrast with white: 1.05 / (l + 0.05); with the case's black (≈ 0.007): (l + 0.05) / 0.057
        return if (1.05 / (l + 0.05) >= (l + 0.05) / 0.057) WHITE else CASE
    }

    // ---- 7-segment LED digits (the VCR's display)

    /** Segments a–g of 0–9, and of '-' (index 10). */
    private val SEG = intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F, 0x40)

    /** How wide [s] is in LED digits [dh] tall. */
    fun ledWidth(s: String, dh: Float): Float {
        var x = 0f
        for (ch in s) x += (if (ch == ':') dh * 0.28f else dh * 0.62f)
        return x
    }

    /**
     * [s] (digits, '-', ':' and spaces) in LED digits [dh] tall from ([x], [top]): the lit segments in [on], the dark
     * ones in [off] (0: not drawn). [edge] (0: none): a solid edge round the lit ones first (on a see-through clock).
     */
    fun led(c: Canvas, s: String, x: Float, top: Float, dh: Float, on: Int, off: Int, edge: Int = 0) {
        if (edge != 0) ledPass(c, s, x, top, dh, edge, 0, dh * 0.045f)
        ledPass(c, s, x, top, dh, on, off, 0f)
    }

    private fun ledPass(c: Canvas, s: String, x: Float, top: Float, dh: Float, on: Int, off: Int, e: Float) {
        val dw = dh * 0.5f
        val t = dh * 0.11f
        var xx = x
        fun seg(l: Float, tp: Float, r: Float, b: Float, lit: Boolean) {
            val col = if (lit) on else off
            if (col == 0) return
            fill.color = col
            c.drawRect(l - e, tp - e, r + e, b + e, fill)
        }
        for (ch in s) {
            if (ch == ':') {
                val d = t * 1.1f
                val cx = xx + dh * 0.14f
                seg(cx - d / 2, top + dh * 0.3f - d / 2, cx + d / 2, top + dh * 0.3f + d / 2, true)
                seg(cx - d / 2, top + dh * 0.7f - d / 2, cx + d / 2, top + dh * 0.7f + d / 2, true)
                xx += dh * 0.28f
                continue
            }
            val n = Character.digit(ch, 10)          // also the digits of other languages
            val bits = if (n >= 0) SEG[n] else if (ch == '-') SEG[10] else 0
            val l = xx; val r = xx + dw; val m = top + dh / 2; val y1 = top + dh
            seg(l + t, top, r - t, top + t, bits and 1 != 0)                    // a
            seg(r - t, top + t, r, m - t / 2, bits and 2 != 0)                  // b
            seg(r - t, m + t / 2, r, y1 - t, bits and 4 != 0)                   // c
            seg(l + t, y1 - t, r - t, y1, bits and 8 != 0)                      // d
            seg(l, m + t / 2, l + t, y1 - t, bits and 16 != 0)                  // e
            seg(l, top + t, l + t, m - t / 2, bits and 32 != 0)                 // f
            seg(l + t, m - t / 2, r - t, m + t / 2, bits and 64 != 0)           // g
            xx += dh * 0.62f
        }
    }

    /** "1 TAPE", "24 TAPES" (a folder's games). */
    fun tapes(n: Int) = if (n == 1) "1 TAPE" else "$n TAPES"

    /** The play counter: total time played as H:MM ("0:00" never played). */
    fun counter(ms: Long): String {
        val min = (ms / 60_000L).coerceIn(0L, 999L * 60 + 59)
        return "${min / 60}:${"%02d".format(min % 60)}"
    }
}

/** The clock strip and the button hints in the video store: tall capitals, the A key in yellow (red on Light). */
object VhsStrip : StripLook {
    override val face get() = Vhs.face
    override val scale get() = 1.1f
    override val ink get() = Vhs.INK
    override val dim get() = Vhs.DIM
    override val hi get() = Vhs.HI
    override val onHi get() = Vhs.ON_HI
    override val key get() = Vhs.BODY
    override val keyEdge get() = 0
    override val round get() = 0.2f
    override fun filter(name: String, lr: Boolean) = if (lr) "◂ L    $name    R ▸" else name
}

/**
 * The Video store's bottom screen. Its own look ([spines]): the tapes side by side on one shelf ([VhsShelf]) in front
 * of a wooden wall, a black dock with yellow buttons, the filters as signs (the one in use red, the others yellow).
 * "Video store boxes": tape boxes on wooden shelves in front of the striped wall, a wooden dock with the VCR's
 * buttons, black signs. Free style always shows the boxes ([tile]).
 */
object VhsSkin : Skin() {
    /** The Video store's own bottom screen (tapes side by side); false = Video store boxes. */
    private val spines get() = LauncherState.bottomLook == LauncherState.BottomStyle.VHS
    override val hi get() = Vhs.HI
    override val light get() = Vhs.tone == Tone.LIGHT
    override val text get() = Vhs.INK
    override val subText get() = if (spines) Vhs.STORE_INK else Vhs.DIM
    override val face: Typeface get() = Vhs.face
    override val corner: Float get() = if (spines) 0.06f else 0.15f
    /** (Tapes side by side: round dock buttons.) */
    override val spotCorner: Float? get() = if (spines) null else corner
    override val line: Int get() = if (spines) Vhs.STORE_LINE else Vhs.LINE
    /** (The selected tape is pulled out instead: it keeps its size, so the shelves stay straight.) */
    override val pops get() = false
    private val label = Paint(Paint.ANTI_ALIAS_FLAG)
    private val case = RectF()
    private val pic = RectF()

    override fun background(c: Canvas, w: Float, h: Float) = if (spines) Vhs.store(c, w, h) else Vhs.wall(c, w, h)
    override fun bgKey() = if (spines) 1 else 0

    /**
     * A tape box standing on a wooden shelf (the shelves of the tiles in a row meet into one), its system on a
     * label strip at the top. The selected one is pulled out a little, with a yellow edge and a solid shadow.
     */
    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())      // (Free style: 2×1 / 1×2 tiles keep the same borders)
        // The shelf under it (not under one you drag along with your finger: index -1)
        val sh = s * 0.075f
        if (index >= 0) {
            p.color = Vhs.SHELF
            c.drawRect(r.left - s * 0.13f, r.bottom, r.right + s * 0.13f, r.bottom + sh, p)
            p.color = Vhs.SHELF_DARK
            c.drawRect(r.left - s * 0.13f, r.bottom + sh * 0.62f, r.right + s * 0.13f, r.bottom + sh, p)
        }
        // The box (pulled out when selected)
        case.set(r)
        if (sel) {
            case.offset(0f, -s * 0.07f)
            p.color = Vhs.SHADOW
            c.drawRect(case.left + s * 0.035f, case.top + s * 0.035f, case.right + s * 0.035f, case.bottom + s * 0.035f, p)
        }
        p.color = Vhs.CASE
        c.drawRect(case, p)
        val band = s * 0.15f
        val b = s * 0.035f
        label.typeface = Vhs.face
        label.textSize = band * 0.72f
        label.color = Vhs.YELLOW
        Ui.textLeft(c, Ui.ellipsize(tag(item), label, case.width() - b * 4), case.left + b * 1.6f, case.top + band / 2 + b * 0.25f, label)
        pic.set(case.left + b, case.top + band, case.right - b, case.bottom - b)
        c.save()
        c.clipRect(pic)
        content(c, item, pic, mixed, 0xFF2B2B2E.toInt())
        c.restore()
        if (sel) {
            stroke.color = if (focused) Vhs.HI else Vhs.HI_DIM
            stroke.strokeWidth = s * 0.035f
            val o = stroke.strokeWidth / 2
            c.drawRect(case.left - o, case.top - o, case.right + o, case.bottom + o, stroke)
        }
        favStar(c, item, pic.right - s * 0.1f, pic.top + s * 0.1f, s * 0.055f, Vhs.CASE, Vhs.YELLOW)
    }

    /** What's on the box's label: the system (PS2), ANDROID / PC, a folder's system and its count, APP. */
    private fun tag(item: Item): String = when (item) {
        is GameItem -> if (item.game.isApp) item.game.appKind.uppercase() else item.system?.short?.uppercase() ?: "VHS"
        is FolderItem -> item.sys.short.uppercase() + " · " + item.count
        is AppItem -> "APP"
    }

    /**
     * Store signs. Tapes side by side: yellow signs with black letters, the one in use red with white letters.
     * Boxes: black with yellow letters, the one in use lit (yellow; red on Light).
     */
    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        val rad = r.height() * corner
        p.color = if (spines) when { active -> Vhs.RED; pressed -> 0xFFD9B22F.toInt(); else -> Vhs.YELLOW }
            else when { active -> Vhs.HI; pressed -> 0xFF34343A.toInt(); else -> Vhs.CASE }
        c.drawRoundRect(r, rad, rad, p)
    }

    override fun chipText(active: Boolean, index: Int) =
        if (spines) (if (active) Vhs.WHITE else Vhs.CASE) else if (active) Vhs.ON_HI else Vhs.YELLOW

    /** The dock: a black bar (tapes side by side), or a wooden shelf (boxes). */
    override fun shelf(c: Canvas, r: RectF) {
        if (spines) {
            val rad = r.height() * 0.12f
            p.color = Vhs.CASE
            c.drawRoundRect(r, rad, rad, p)
            return
        }
        val rad = r.height() * 0.12f
        p.color = Vhs.SHELF_DARK
        c.drawRoundRect(r.left, r.top + r.height() * 0.08f, r.right, r.bottom, rad, rad, p)
        p.color = Vhs.SHELF
        c.drawRoundRect(r.left, r.top, r.right, r.bottom - r.height() * 0.08f, rad, rad, p)
    }

    /** Dock spots: yellow buttons on the black bar (only a yellow circle when on), or the VCR's buttons (boxes). */
    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        if (spines) {
            if (!on && !pressed) return
            p.color = if (on) Vhs.YELLOW else 0xFF2E2E34.toInt()
            c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
            return
        }
        val rad = r.width() * corner
        p.color = when { on -> Vhs.HI; pressed -> Vhs.BODY_DARK; else -> Vhs.BODY }
        c.drawRoundRect(r, rad, rad, p)
        stroke.color = if (on) Vhs.HI else Vhs.BODY_EDGE
        stroke.strokeWidth = max(2f, r.width() * 0.04f)
        val o = stroke.strokeWidth / 2
        c.drawRoundRect(r.left + o, r.top + o, r.right - o, r.bottom - o, rad, rad, stroke)
    }

    override fun spotInk(on: Boolean) = if (spines) (if (on) Vhs.CASE else Vhs.YELLOW) else if (on) Vhs.ON_HI else Vhs.BODY_INK
}

/**
 * The Video store's bottom screen in Scroll / Pages: the tapes side by side on one shelf, their spines out (like on
 * a store's shelf). Each spine: a small picture on top, the name going down in tall capitals, the system in yellow on
 * a black band at the bottom; its color is the system's (a little lighter or darker for each game). The selected tape
 * is pulled up, with a yellow edge (dim while the controller is on the dock or the filters). At the bottom:
 * ▶ the selected one's name, and TAP A TAPE · A TO PLAY (or which tape of how many, when they don't all fit).
 */
object VhsShelf : CellLook {
    private val title = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p = Ui.paint()
    private val spine = RectF()
    private val inner = RectF()
    private val art = RectF()
    private val icon = RectF()
    private val path = Path()

    override fun cell(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, lifted: Boolean) {
        spine.set(r)
        // Pulled up when selected (further while you carry it)
        if (lifted) spine.offset(0f, -r.height() * 0.12f) else if (sel) spine.offset(0f, -r.height() * 0.1f)
        val w = spine.width()
        val b = max(2f, w * 0.06f)            // its edge
        p.color = if (sel || lifted) (if (focused || lifted) Vhs.HI else Vhs.HI_DIM) else Vhs.CASE
        c.drawRoundRect(spine, w * 0.06f, w * 0.06f, p)
        inner.set(spine.left + b, spine.top + b, spine.right - b, spine.bottom - b)
        if (inner.width() <= 0f || inner.height() <= 0f) return
        val color = Vhs.spineColor(item)
        p.color = color
        c.drawRect(inner, p)
        // The picture on top
        val ah = min(inner.width() * 1.09f, inner.height() * 0.25f)
        art.set(inner.left, inner.top, inner.right, inner.top + ah)
        c.save()
        c.clipRect(art)
        when (item) {
            is GameItem -> TileDraw.game(c, item.game, art, 0f, badge = false, title = false)
            is FolderItem -> TileDraw.folder(c, item, art, 0f, label = false)
            is AppItem -> {
                p.color = Vhs.CASE
                c.drawRect(art, p)
                item.app.icon?.let {
                    val ih = min(art.width(), art.height()) * 0.36f
                    icon.set(art.centerX() - ih, art.centerY() - ih, art.centerX() + ih, art.centerY() + ih)
                    p.color = Vhs.WHITE
                    c.drawBitmap(it, null, icon, p)
                }
            }
        }
        c.restore()
        // The band at the bottom: the system in yellow
        val bh = min(inner.width() * 0.68f, inner.height() * 0.12f)
        p.color = Vhs.CASE
        c.drawRect(inner.left, inner.bottom - bh, inner.right, inner.bottom, p)
        mono.typeface = Term.face
        mono.textSize = min(bh * 0.62f, inner.width() * 0.4f)
        mono.color = Vhs.YELLOW
        val sys = band(item)
        val bw = inner.width() * 0.92f
        val tw = mono.measureText(sys)
        if (tw > bw) mono.textSize *= bw / tw * 0.97f      // (SWITCH, ANDROID: smaller letters, not cut)
        Ui.textCentered(c, Ui.ellipsize(sys, mono, bw), inner.centerX(), inner.bottom - bh / 2, mono)
        // The name, going down the spine from under the picture
        val pad = inner.height() * 0.027f
        val top = art.bottom + pad
        val room = inner.bottom - bh - pad - top
        if (room > 0f) {
            title.typeface = Vhs.face
            title.textSize = min(inner.width() * 0.52f, inner.height() * 0.08f)
            title.letterSpacing = 0.04f
            title.color = Vhs.inkOn(color)
            c.save()
            c.rotate(90f, inner.centerX(), top)
            Ui.textLeft(c, Ui.ellipsize(item.title.uppercase(), title, room), inner.centerX(), top, title)
            c.restore()
        }
        // A favorite: a yellow star on the picture's corner (not on the Favorites filter itself)
        if (LauncherState.isFavorite(item) && LauncherState.tab?.id != Tab.FAVS) {
            val s = inner.width() * 0.11f
            val x = art.right - s * 1.7f
            val y = art.top + s * 1.7f
            p.color = Vhs.CASE
            c.drawCircle(x, y, s * 1.45f, p)
            p.color = Vhs.YELLOW
            Ui.star(path, x, y, s)
            c.drawPath(path, p)
        }
    }

    /** What's on the band: PS2, ANDROID (an app game), a folder's games (12 TAPES), APP. */
    private fun band(item: Item): String = when (item) {
        is GameItem -> (if (item.game.isApp) item.game.appKind else item.system?.short ?: "VHS").uppercase()
        is FolderItem -> Vhs.tapes(item.count)
        is AppItem -> "APP"
    }

    /** The shelf the tapes stand on. */
    override fun under(c: Canvas, head: RectF, base: RectF) {
        if (base.isEmpty) return
        p.color = Vhs.SHELF
        c.drawRect(base, p)
        p.color = Vhs.SHELF_DARK
        c.drawRect(base.left, base.bottom - base.height() * 0.27f, base.right, base.bottom, p)
    }

    override fun footer(c: Canvas, r: RectF, sel: Item?, index: Int, n: Int, page: Int, pages: Int) {
        mono.typeface = Term.face
        mono.textSize = r.height() * 0.8f
        mono.color = Vhs.STORE_INK
        val right = if (pages > 1) "TAPE ${index + 1} OF $n · A TO PLAY" else "TAP A TAPE · A TO PLAY"
        val rw = mono.measureText(right)
        Ui.textLeft(c, right, r.right - rw, r.centerY(), mono)
        if (sel == null) return
        // ▶ and the name of the selected tape
        val tri = r.height() * 0.42f
        val cy = r.centerY()
        p.color = Vhs.HI
        path.reset()
        path.moveTo(r.left, cy - tri / 2)
        path.lineTo(r.left + tri * 0.87f, cy)
        path.lineTo(r.left, cy + tri / 2)
        path.close()
        c.drawPath(path, p)
        val x = r.left + tri * 0.87f + mono.textSize * 0.4f
        val room = r.right - rw - mono.textSize - x
        mono.color = Vhs.HI
        if (room > 0f) Ui.textLeft(c, Ui.ellipsize(sel.title.uppercase(), mono, room), x, cy, mono)
    }
}

/**
 * Video store top screen:
 *   left: the game's tape box – TWIN VIDEO on top, its cover, the name (or its logo) and system · play time on the
 *         box, a NEW RELEASE (never played) or ★ STAFF PICK (a favorite) sticker, the system on a round sticker
 *   right: an old TV with the game's picture and PLAY ▶ / SP / CH 07 on the screen; under it the emulator and play
 *          time; a VCR: the tape's label (file name), the play counter (H:MM played) and ▶ PLAY (tap it, or A)
 */
class VhsTop(view: View) : TopPainter(view) {
    private val big = Paint(Paint.ANTI_ALIAS_FLAG)
    private val osd = Board.monoPaint()
    private val p = Ui.paint()
    private val line = Ui.paint(Paint.Style.STROKE)
    private val cover = RectF()
    private val r = RectF()
    private val tv = RectF()
    private val scr = RectF()
    private val vcr = RectF()
    private val logoBox = RectF()
    private val clip = Path()
    private val tri = Path()
    private val star = Path()

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        backdrop(c, w, h, 0) { Vhs.wall(it, w, h) }
        pressRect.setEmpty()
        big.typeface = Vhs.face
        val item = st.selectedItem()
        val launch = item != null && launching(item)

        // ---- the TV (right, top) and the VCR under it
        tv.set(w * 0.31f, h * 0.15f, w * 0.955f, h * 0.6f)
        p.color = Vhs.SHADOW
        c.drawRoundRect(tv.left + h * 0.012f, tv.top + h * 0.012f, tv.right + h * 0.012f, tv.bottom + h * 0.012f, h * 0.03f, h * 0.03f, p)
        p.color = Vhs.BODY
        c.drawRoundRect(tv, h * 0.03f, h * 0.03f, p)
        line.color = Vhs.BODY_EDGE
        line.strokeWidth = max(2f, h * 0.005f)
        c.drawRoundRect(tv, h * 0.03f, h * 0.03f, line)
        val bz = h * 0.028f
        val sh = tv.height() - bz * 2
        val sw = min(sh * 16f / 9f, tv.width() * 0.76f)
        scr.set(tv.left + bz, tv.top + bz, tv.left + bz + sw, tv.bottom - bz)
        drawTvSide(c, h)
        val rad = h * 0.03f
        c.save()
        clip.reset()
        clip.addRoundRect(scr, rad, rad, Path.Direction.CW)
        c.clipPath(clip)
        p.color = Vhs.SCREEN
        c.drawRect(scr, p)
        if (item == null) {
            // No tape: the blue screen with the words
            p.color = Vhs.BLUE
            c.drawRect(scr, p)
            osd.textSize = h * 0.05f
            osdText(c, Ui.ellipsize(empty.first.uppercase(), osd, scr.width() * 0.9f), scr.centerX(), scr.centerY() - h * 0.045f, true)
            osd.textSize = h * 0.03f
            var y = scr.centerY() + h * 0.035f
            for (l in Ui.wrap(empty.second, osd, scr.width() * 0.86f, 3)) { osdText(c, l, scr.centerX(), y, true); y += h * 0.042f }
        } else {
            val bmp = picture(item)
            if (bmp != null) framed(c, item, bmp, scr) else tileLook(c, item, scr, 0xFF2B2B2E.toInt())
            // The VCR's words on the screen
            osd.textSize = h * 0.05f
            val px = scr.left + h * 0.035f
            val py = scr.top + h * 0.055f
            osdText(c, "PLAY", px, py, false)
            val tx = px + osd.measureText("PLAY ") + h * 0.008f
            triangle(c, tx, py, h * 0.036f, Vhs.WHITE, true)
            osdText(c, "SP", scr.right - h * 0.035f - osd.measureText("SP"), py, false)
            osd.textSize = h * 0.04f
            osdText(c, "CH " + "%02d".format(st.selectedIndex() + 1), px, scr.bottom - h * 0.045f, false)
        }
        c.restore()

        // ---- under the TV: play time, last played, the player (emulator; a long name is cut, never the times)
        val info = when (item) {
            null -> ""
            is GameItem -> {
                val emu = emulator(item)
                val total = PlayTime.total(item.key)
                val last = PlayTime.last(item.key)
                listOfNotNull(
                    if (emu == null) "NO PLAYER YET – PRESS Y" else null,
                    if (total > 0L) "PLAYED " + PlayTime.totalText(total).uppercase() else "NEVER PLAYED",
                    if (last > 0L) "LAST " + PlayTime.lastText(last).uppercase() else null,
                    when { emu == null -> null; emu.isEmpty() -> item.game.appKind.uppercase() + " GAME"; else -> "PLAYER: " + emu.uppercase() },
                ).joinToString("  ·  ")
            }
            is FolderItem -> Vhs.tapes(item.count) + (emulator(item)?.takeIf { it.isNotEmpty() }?.let { "  ·  PLAYER: " + it.uppercase() } ?: "")
            is AppItem -> "APP  ·  " + item.title.uppercase()
        }
        if (info.isNotEmpty()) {
            big.textSize = h * 0.044f
            big.color = if (item is GameItem && emulator(item) == null) Vhs.HI else Vhs.INK
            Ui.textLeft(c, Ui.ellipsize(info, big, tv.width()), tv.left, h * 0.642f, big)
        }

        // ---- the VCR: the tape's label, the play counter, ▶ PLAY
        vcr.set(tv.left, h * 0.69f, tv.right, h * 0.86f)
        p.color = Vhs.SHADOW
        c.drawRoundRect(vcr.left + h * 0.01f, vcr.top + h * 0.01f, vcr.right + h * 0.01f, vcr.bottom + h * 0.01f, h * 0.014f, h * 0.014f, p)
        p.color = Vhs.BODY_DARK
        c.drawRoundRect(vcr, h * 0.014f, h * 0.014f, p)
        p.color = Vhs.BODY
        c.drawRoundRect(vcr.left, vcr.top, vcr.right, vcr.bottom - h * 0.016f, h * 0.014f, h * 0.014f, p)
        val vm = h * 0.028f
        // The slot, and the tape's label under it (its file name)
        val slotW = vcr.width() * 0.34f
        r.set(vcr.left + vm, vcr.top + vm, vcr.left + vm + slotW, vcr.top + vm + vcr.height() * 0.3f)
        p.color = Vhs.SCREEN
        c.drawRoundRect(r, h * 0.008f, h * 0.008f, p)
        line.color = Vhs.BODY_EDGE
        line.strokeWidth = max(1.5f, h * 0.003f)
        c.drawLine(r.left + h * 0.01f, r.centerY(), r.right - h * 0.01f, r.centerY(), line)
        osd.textSize = h * 0.026f
        osd.color = Vhs.BODY_INK
        val tapeLabel = item?.let { fileLine(it) } ?: item?.title ?: "NO TAPE"
        Ui.textLeft(c, Ui.ellipsize(tapeLabel, osd, slotW), r.left, r.bottom + h * 0.035f, osd)
        // The display: H:MM played (a folder: how many tapes; an app: - -:- -)
        val dispL = r.right + vm
        val dh = vcr.height() * 0.42f
        val shown = when (item) {
            is GameItem -> Vhs.counter(PlayTime.total(item.key))
            is FolderItem -> item.count.coerceAtMost(9999).toString()
            else -> "--:--"
        }
        val dispW = Vhs.ledWidth("888:88", dh) + dh * 0.5f
        r.set(dispL, vcr.top + vm, dispL + dispW, vcr.bottom - vm - h * 0.016f)
        p.color = Vhs.SCREEN
        c.drawRoundRect(r, h * 0.008f, h * 0.008f, p)
        Vhs.led(c, shown, r.right - dh * 0.25f - Vhs.ledWidth(shown, dh), r.centerY() - dh / 2, dh, Vhs.LED, Vhs.LED_OFF)
        // ▶ PLAY (A): the button you can tap
        val bl = r.right + vm
        val bw = min(vcr.right - vm - bl, h * 0.3f)
        if (item != null && bw > h * 0.1f) {
            pressRect.set(bl, vcr.top + vm, bl + bw, vcr.bottom - vm - h * 0.016f)
            c.save()
            val k = when { launch -> 1f + 0.05f * pulse(); pressed -> 0.94f; else -> 1f }
            c.scale(k, k, pressRect.centerX(), pressRect.centerY())
            p.color = Vhs.SHADOW
            c.drawRoundRect(pressRect.left + h * 0.006f, pressRect.top + h * 0.006f, pressRect.right + h * 0.006f, pressRect.bottom + h * 0.006f, h * 0.012f, h * 0.012f, p)
            p.color = Vhs.HI
            c.drawRoundRect(pressRect, h * 0.012f, h * 0.012f, p)
            big.textSize = pressRect.height() * 0.5f
            big.color = Vhs.ON_HI
            val word = when { launch -> "PLAYING"; item is FolderItem -> "OPEN"; else -> "PLAY" }
            val ts = pressRect.height() * 0.3f
            val ww = big.measureText(word)
            val tw = ts * 0.95f + h * 0.012f + ww
            val x = pressRect.centerX() - min(tw, pressRect.width() * 0.9f) / 2
            triangle(c, x, pressRect.centerY(), ts, Vhs.ON_HI, false)
            Ui.textLeft(c, Ui.ellipsize(word, big, pressRect.width() * 0.9f - ts - h * 0.012f), x + ts * 0.95f + h * 0.012f, pressRect.centerY(), big)
            c.restore()
        }
        // The deck's name, if there's room
        val nameL = (if (pressRect.isEmpty) bl else pressRect.right) + vm
        if (vcr.right - vm - nameL > h * 0.12f) {
            big.textSize = h * 0.034f
            big.color = Vhs.BODY_INK
            Ui.textLeft(c, Ui.ellipsize("TWIN VCR", big, vcr.right - vm - nameL), nameL, vcr.top + vcr.height() * 0.36f, big)
            osd.textSize = h * 0.022f
            Ui.textLeft(c, Ui.ellipsize("HQ  ·  SP", osd, vcr.right - vm - nameL), nameL, vcr.top + vcr.height() * 0.62f, osd)
        }

        // ---- the tape box (left), slid in a little as you move
        c.save()
        c.translate(-(1f - appear) * w * 0.02f, 0f)
        drawBox(c, w, h, item)
        c.restore()
        if (launch) view.postInvalidateOnAnimation()
    }

    /** The TV's right side: two knobs and the speaker's slots. */
    private fun drawTvSide(c: Canvas, h: Float) {
        val l = scr.right + h * 0.03f
        val rr = tv.right - h * 0.03f
        if (rr - l < h * 0.06f) return
        val cx = (l + rr) / 2
        val kr = min((rr - l) * 0.3f, h * 0.045f)
        for (k in 0 until 2) {
            val cy = tv.top + h * 0.075f + k * kr * 2.7f
            p.color = Vhs.BODY_DARK
            c.drawCircle(cx, cy, kr, p)
            line.color = Vhs.BODY_EDGE
            line.strokeWidth = max(2f, kr * 0.12f)
            c.drawCircle(cx, cy, kr, line)
            line.color = Vhs.BODY_INK
            c.drawLine(cx, cy, cx + kr * 0.55f, cy - kr * 0.55f, line)
        }
        p.color = Vhs.BODY_DARK
        var y = tv.top + h * 0.075f + kr * 5.4f
        val slot = max(2f, h * 0.008f)
        while (y + slot < tv.bottom - h * 0.07f) {
            c.drawRoundRect(l + (rr - l) * 0.1f, y, rr - (rr - l) * 0.1f, y + slot, slot / 2, slot / 2, p)
            y += slot * 2.6f
        }
        big.textSize = h * 0.03f
        big.color = Vhs.BODY_INK
        Ui.textCentered(c, Ui.ellipsize("TWIN", big, rr - l), cx, tv.bottom - h * 0.04f, big)
    }

    /** White letters with a solid black edge below right, as a VCR writes on the screen. */
    private fun osdText(c: Canvas, s: String, x: Float, y: Float, center: Boolean) {
        val d = max(2f, osd.textSize * 0.07f)
        osd.color = Vhs.SCREEN
        if (center) Ui.textCentered(c, s, x + d, y + d, osd) else Ui.textLeft(c, s, x + d, y + d, osd)
        osd.color = Vhs.WHITE
        if (center) Ui.textCentered(c, s, x, y, osd) else Ui.textLeft(c, s, x, y, osd)
    }

    /** ▶ [size] tall from [x], centered on [cy] (with the OSD's black edge if [edge]). */
    private fun triangle(c: Canvas, x: Float, cy: Float, size: Float, color: Int, edge: Boolean) {
        fun at(dx: Float) {
            tri.reset()
            tri.moveTo(x + dx, cy - size / 2 + dx)
            tri.lineTo(x + dx + size * 0.9f, cy + dx)
            tri.lineTo(x + dx, cy + size / 2 + dx)
            tri.close()
            c.drawPath(tri, p)
        }
        if (edge) { p.color = Vhs.SCREEN; at(max(2f, size * 0.1f)) }
        p.color = color
        at(0f)
    }

    /** The tape box: TWIN VIDEO, the cover, the name (or logo) and system · play time, stickers. */
    private fun drawBox(c: Canvas, w: Float, h: Float, item: Item?) {
        val ch = h * 0.71f
        val cw = min(ch * 0.58f, w * 0.25f)
        cover.set(w * 0.045f, h * 0.15f, w * 0.045f + cw, h * 0.15f + ch)
        p.color = Vhs.SHADOW
        c.drawRect(cover.left + h * 0.014f, cover.top + h * 0.014f, cover.right + h * 0.014f, cover.bottom + h * 0.014f, p)
        p.color = Vhs.CASE
        c.drawRect(cover, p)
        val band = ch * 0.09f
        big.textSize = band * 0.62f
        big.color = Vhs.YELLOW
        Ui.textCentered(c, Ui.ellipsize("TWIN  VIDEO", big, cw * 0.9f), cover.centerX(), cover.top + band / 2, big)
        val m = cw * 0.035f
        val art = RectF(cover.left + m, cover.top + band, cover.right - m, cover.top + ch * 0.68f)
        val panel = RectF(cover.left + m, art.bottom, cover.right - m, cover.bottom - m)
        if (item == null) {
            p.color = 0xFF2B2B2E.toInt()
            c.drawRect(art, p)
            big.textSize = h * 0.05f
            big.color = Vhs.YELLOW
            Ui.textCentered(c, "NO TAPE", art.centerX(), art.centerY(), big)
            return
        }
        // The cover: its box art, else its picture, else its tile
        val boxArt = (item as? GameItem)?.game?.let { Art.box(it) }
        val bmp = boxArt ?: picture(item)
        c.save()
        c.clipRect(art)
        if (bmp != null) crop(c, bmp, art) else tileLook(c, item, art, 0xFF2B2B2E.toInt())
        c.restore()
        // The name on the box (its logo when it has one), in the system's color
        val color = (item as? GameItem)?.system?.color ?: (item as? FolderItem)?.sys?.color ?: 0xFF5A3E8C.toInt()
        p.color = color
        c.drawRect(panel, p)
        val ink = Vhs.inkOn(color)
        val px = panel.left + cw * 0.06f
        val pw = panel.width() - cw * 0.12f
        val sub = when (item) {
            is GameItem -> {
                val total = PlayTime.total(item.key)
                (if (item.game.isApp) item.game.appKind.uppercase() else item.system?.short?.uppercase() ?: "") +
                    (if (total > 0L) "  ·  " + PlayTime.totalText(total).uppercase() else "")
            }
            is FolderItem -> Vhs.tapes(item.count)
            is AppItem -> "APP"
        }
        val logo = Logos.of(item)
        if (logo != null) {
            val (lw, lh) = Logos.fit(logo, pw, panel.height() * 0.52f)
            logoBox.set(panel.centerX() - lw / 2, panel.top + panel.height() * 0.38f - lh / 2, panel.centerX() + lw / 2, panel.top + panel.height() * 0.38f + lh / 2)
            Logos.draw(c, logo, logoBox, edges = Logos.edgeOn(logo, color, h * 0.0025f))
        } else {
            big.textSize = h * 0.068f
            big.color = ink
            fullName(c, item.title.uppercase(), big, px, panel.top + panel.height() * 0.38f, pw)
        }
        big.textSize = h * 0.03f
        big.color = ink
        Ui.textLeft(c, Ui.ellipsize(sub, big, pw), px, panel.top + panel.height() * 0.8f, big)

        // Stickers: the system (round, yellow) on the cover's lower left; NEW RELEASE / ★ STAFF PICK on its top right
        val tag = when (item) {
            is GameItem -> if (item.game.isApp) item.game.appKind.uppercase() else item.system?.short?.uppercase()
            is FolderItem -> item.sys.short.uppercase()
            is AppItem -> null
        }
        if (tag != null) {
            val sr = cw * 0.13f
            val sx = art.left + sr * 1.15f
            val sy = art.bottom - sr * 1.15f
            c.save()
            c.rotate(-10f, sx, sy)
            p.color = Vhs.CASE
            c.drawCircle(sx, sy, sr * 1.08f, p)
            p.color = Vhs.YELLOW
            c.drawCircle(sx, sy, sr, p)
            big.color = Vhs.CASE
            big.textSize = sr * 0.75f
            Ui.textCentered(c, Ui.ellipsize(tag, big, sr * 1.7f), sx, sy, big)
            c.restore()
        }
        val fav = st.isFavorite(item)
        val fresh = item is GameItem && PlayTime.total(item.key) <= 0L
        if (fav || fresh) {
            val word = if (fav) "STAFF PICK" else "NEW RELEASE"
            big.textSize = h * 0.028f
            val starW = if (fav) big.textSize * 1.05f else 0f
            val lw = min(big.measureText(word) + starW + h * 0.04f, art.width() * 0.8f)
            val lh = h * 0.044f
            val lx = art.right - lw - h * 0.008f
            val ly = art.top + h * 0.014f
            c.save()
            c.rotate(5f, lx + lw / 2, ly + lh / 2)
            p.color = Vhs.CASE
            c.drawRect(lx - h * 0.004f, ly - h * 0.004f, lx + lw + h * 0.004f, ly + lh + h * 0.004f, p)
            p.color = if (fav) Vhs.YELLOW else Vhs.RED
            c.drawRect(lx, ly, lx + lw, ly + lh, p)
            val tc = if (fav) Vhs.CASE else Vhs.WHITE
            var tx = lx + h * 0.02f
            if (fav) {
                p.color = tc
                Ui.star(star, tx + starW * 0.4f, ly + lh / 2, big.textSize * 0.42f)
                c.drawPath(star, p)
                tx += starW
            }
            big.color = tc
            Ui.textLeft(c, Ui.ellipsize(word, big, lx + lw - h * 0.012f - tx), tx, ly + lh / 2, big)
            c.restore()
        }
    }
}
