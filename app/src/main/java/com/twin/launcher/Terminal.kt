package com.twin.launcher

import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * "Terminal": green letters on a black screen, like an old PC. The top screen types the command that starts the
 * game (C:\PS2> RUN STARFALL.ISO), shows its picture in green in a double-lined box, lists it like a file (name,
 * system, emulator, play time …), and "C:\PS2> PRESS A TO RUN_" (the cursor blinks) starts it. On the bottom
 * screen the games are a list of files, a page at a time ([TermList]); "Terminal windows" shows each one as a
 * little green window with its short file name on top instead (and Free style always does). The selected one and
 * the filter in use are in reverse (dark on green). Everything solid: no blur, nothing see-through.
 */
object Term {
    // Its own look: a black screen; Light = dark green on pale green paper, OLED = pure black
    val tone get() = LauncherState.toneFor(Tone.DARK)
    val BG get() = tone.pick(0xFFE3EEDD.toInt(), 0xFF020A04.toInt(), 0xFF000000.toInt())
    val GREEN get() = tone.pick(0xFF0A5F27.toInt(), 0xFF39FF6A.toInt(), 0xFF39FF6A.toInt())
    val DIM get() = tone.pick(0xFF3E7049.toInt(), 0xFF1FA544.toInt(), 0xFF1FA544.toInt())
    /** Title bars and lines of what isn't selected. */
    val FAINT get() = tone.pick(0xFFCFE3CA.toInt(), 0xFF0C3A18.toInt(), 0xFF0A2E14.toInt())
    /** The screen's fine lines (a little brighter than the screen; a little darker on paper). */
    val SCAN get() = tone.pick(0xFFDAE8D4.toInt(), 0xFF04120A.toInt(), 0xFF030C06.toInt())
    val PRESSED get() = tone.pick(0xFFC4DBBE.toInt(), 0xFF0A2A12.toInt(), 0xFF071E0D.toInt())
    /** Something to do first (no emulator yet). */
    val AMBER get() = tone.pick(0xFF8A5A00.toInt(), 0xFFFFB000.toInt(), 0xFFFFB000.toInt())
    /** The list's column names (on a [FAINT] band). */
    val HEAD get() = tone.pick(0xFF0A5F27.toInt(), 0xFF8DFFAA.toInt(), 0xFF8DFFAA.toInt())

    private val MONO: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
    /** VT323 (assets/fonts/terminal.ttf), else Android's own mono letters. */
    val face: Typeface get() = Skins.font("terminal", MONO)

    /** A paint that turns a layer green: the dark parts in [lo], the bright ones in [hi]. */
    private fun phosphor(lo: Int, hi: Int): Paint {
        val m = FloatArray(20)
        for ((row, shift) in intArrayOf(16, 8, 0).withIndex()) {
            val a = ((lo shr shift) and 0xFF).toFloat()
            val k = (((hi shr shift) and 0xFF) - a) / 255f
            m[row * 5] = k * 0.299f
            m[row * 5 + 1] = k * 0.587f
            m[row * 5 + 2] = k * 0.114f
            m[row * 5 + 4] = a
        }
        m[18] = 1f
        return Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(m)) }
    }
    private val phosphors = arrayOf(
        phosphor(0xFF0A4A20.toInt(), 0xFFE3EEDD.toInt()),
        phosphor(0xFF020A04.toInt(), 0xFF8CFFA8.toInt()),
        phosphor(0xFF000000.toInt(), 0xFF8CFFA8.toInt()),
    )
    /** Pictures in green, like on a green screen (for a layer: c.saveLayer(r, Term.phosphor)). */
    val phosphor: Paint get() = phosphors[tone.ordinal]

    private val fill = Ui.paint()

    /** The screen's fine lines across [w] × [h]. */
    fun scanlines(c: Canvas, w: Float, h: Float, step: Float) {
        fill.color = SCAN
        val t = max(1f, step * 0.3f)
        var y = 0f
        while (y < h) { c.drawRect(0f, y, w, y + t, fill); y += step }
    }

    /** A short DOS name: STARFALL.ISO (the first 8 letters and digits of the name, a dot, the file type). */
    fun dosName(item: Item): String {
        val ext = ext(item)
        val name = if (item is FolderItem) item.sys.short else item.title
        val base = name.uppercase().filter { it.isLetterOrDigit() }.take(8).ifEmpty { if (item is FolderItem) "DIR" else "GAME" }
        return if (ext.isEmpty()) base else "$base.$ext"
    }

    /** Where the prompt is: C:\PS2>, C:\ANDROID>, C:\APPS>, C:\GAMES> (a folder of games, nothing selected). */
    fun dir(item: Item?): String {
        val d = when (item) {
            is GameItem -> if (item.game.isApp) item.game.appKind else item.system?.short ?: ""
            is AppItem -> "APPS"
            else -> ""
        }.uppercase().filter { it.isLetterOrDigit() }.ifEmpty { "GAMES" }
        return "C:\\$d>"
    }

    /** What opens [item]: RUN STARFALL.ISO, or CD PS2 for a folder. */
    fun command(item: Item): String = (if (item is FolderItem) "CD " else "RUN ") + dosName(item)

    /** The file type: the game file's own (3 letters: ISO, CHD; ROM if none), EXE / APK for an app game, APK for an app; "" for a folder. */
    private fun ext(item: Item): String = when (item) {
        is GameItem -> when {
            item.game.isApp -> if (item.game.system == Game.PC) "EXE" else "APK"
            else -> item.game.path.substringAfterLast('/').substringAfterLast('.', "")
                .uppercase().filter { it.isLetterOrDigit() }.take(3).ifEmpty { "ROM" }
        }
        is FolderItem -> ""
        is AppItem -> "APK"
    }

    /** The list's file name: the whole name in capitals, spaces as _ (STAR_ROAD.ISO); a folder: PLAYSTATION_2. */
    fun fileName(item: Item): String {
        val base = item.title.trim().uppercase().replace(SPACES, "_").ifEmpty { if (item is FolderItem) "DIR" else "GAME" }
        val ext = ext(item)
        return if (ext.isEmpty()) base else "$base.$ext"
    }
    private val SPACES = Regex("\\s+")

    /** Play time in the list: 12 H 40 M, 25 M, <1 M. */
    fun shortTime(ms: Long): String {
        val min = ms / 60_000L
        if (min < 1) return "<1 M"
        if (min < 60) return "$min M"
        val m = min % 60
        return "${min / 60} H ${if (m < 10) "0" else ""}$m M"
    }
}

/**
 * Terminal's bottom screen in Scroll / Pages: the games as a list of files, a page at a time, like DIR.
 *   NAME (STAR_ROAD.ISO) · TYPE (PS2, ANDROID, <DIR>, APP) · PLAYED (12 H 40 M, a folder: its files) · FAV (*),
 *   with the column names on a dark green band on top. The selected file is in reverse (black on green; only a green
 *   edge while the controller is on the dock or the filters, amber while you carry it). At the bottom:
 *   TAP A FILE · A RUN · Y OPTIONS, and the page (PAGE 1/3) or how many files.
 */
object TermList : CellLook {
    // The columns, as parts of a row's width: NAME, TYPE, PLAYED (the rest), FAV (at the end); and the room at each side
    private const val PAD = 0.017f
    private const val NAME = 0.44f
    private const val TYPE = 0.186f
    private const val FAV = 0.051f

    private val mono = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p = Ui.paint()
    private val edge = Ui.paint(Paint.Style.STROKE)

    override fun cell(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, lifted: Boolean) {
        val bg = when {
            lifted -> Term.AMBER
            sel && focused -> Term.GREEN
            else -> 0
        }
        if (bg != 0) {
            p.color = bg
            c.drawRect(r, p)
        } else if (sel) {
            // The controller is on the dock or the filters: the selected file keeps a green edge
            edge.color = Term.DIM
            edge.strokeWidth = max(2f, r.height() * 0.04f)
            val o = edge.strokeWidth / 2
            c.drawRect(r.left + o, r.top + o, r.right - o, r.bottom - o, edge)
        }
        val fav = if (LauncherState.isFavorite(item)) "*" else ""
        // (tall rows – Big – get bigger letters, but no bigger than the columns hold: ANDROID still fits under TYPE)
        var size = min(r.height() * 0.72f, r.width() * 0.05f)
        mono.typeface = Term.face
        mono.textSize = size
        val need = mono.measureText("ANDROID") + size * 0.5f
        if (need > r.width() * TYPE) size *= r.width() * TYPE / need * 0.97f
        columns(c, r, size, if (bg != 0) Term.BG else Term.GREEN, Term.fileName(item), type(item), played(item), fav)
    }

    override fun under(c: Canvas, head: RectF, base: RectF) {
        if (head.isEmpty) return
        p.color = Term.FAINT
        c.drawRect(head, p)
        columns(c, head, head.height() * 0.71f, Term.HEAD, "NAME", "TYPE", "PLAYED", "FAV")
    }

    override fun footer(c: Canvas, r: RectF, sel: Item?, index: Int, n: Int, page: Int, pages: Int) {
        mono.typeface = Term.face
        mono.textSize = r.height() * 0.64f
        mono.color = Term.DIM
        val right = if (pages > 1) "PAGE $page/$pages" else "$n FILE(S)"
        val rw = mono.measureText(right)
        Ui.textLeft(c, right, r.right - rw, r.centerY(), mono)
        val room = r.width() - rw - mono.textSize
        if (room > 0f) Ui.textLeft(c, Ui.ellipsize("TAP A FILE · A RUN · Y OPTIONS", mono, room), r.left, r.centerY(), mono)
    }

    /** One line of the list (or the column names) in [r], in letters [size] tall. */
    private fun columns(c: Canvas, r: RectF, size: Float, ink: Int, name: String, type: String, played: String, fav: String) {
        mono.typeface = Term.face
        mono.textSize = size
        mono.color = ink
        val w = r.width()
        val cy = r.centerY()
        val space = size * 0.5f
        var x = r.left + w * PAD
        Ui.textLeft(c, Ui.ellipsize(name, mono, w * NAME - space), x, cy, mono)
        x += w * NAME
        Ui.textLeft(c, Ui.ellipsize(type, mono, w * TYPE - space), x, cy, mono)
        x += w * TYPE
        val favX = r.right - w * PAD - w * FAV
        if (favX - x - space > 0f) Ui.textLeft(c, Ui.ellipsize(played, mono, favX - x - space), x, cy, mono)
        if (fav.isNotEmpty()) Ui.textLeft(c, fav, favX, cy, mono)
    }

    /** PS2, ANDROID (an app game), <DIR> (a folder), APP. */
    private fun type(item: Item): String = when (item) {
        is GameItem -> (if (item.game.isApp) item.game.appKind else item.system?.short ?: "GAME").uppercase()
        is FolderItem -> "<DIR>"
        is AppItem -> "APP"
    }

    /** 12 H 40 M, - (never played); a folder: 24 FILE(S); an app: -. */
    private fun played(item: Item): String = when (item) {
        is GameItem -> PlayTime.total(item.key).let { if (it > 0L) Term.shortTime(it) else "-" }
        is FolderItem -> "${item.count} FILE(S)"
        is AppItem -> "-"
    }
}

/** The clock strip and the button hints over the Terminal: green letters, the A key in reverse, square keys. */
object TermStrip : StripLook {
    override val face get() = Term.face
    override val scale get() = 1.2f
    override val ink get() = Term.GREEN
    override val dim get() = Term.DIM
    override val hi get() = Term.GREEN
    override val onHi get() = Term.BG
    override val key get() = Term.BG
    override val keyEdge get() = Term.DIM
    override val round get() = 0f
    override fun filter(name: String, lr: Boolean) = if (lr) "[L] $name [R]" else name
}

object TerminalSkin : Skin() {
    override val hi get() = Term.GREEN
    override val light get() = Term.tone == Tone.LIGHT
    override val text get() = Term.GREEN
    override val subText get() = Term.DIM
    override val face: Typeface get() = Term.face
    override val corner: Float get() = 0f
    override val line: Int get() = Term.FAINT
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pic = RectF()

    override fun background(c: Canvas, w: Float, h: Float) {
        c.drawColor(Term.BG)
        Term.scanlines(c, w, h, max(3f, h * 0.008f))
    }

    /** A little window: its short file name in the title bar (reversed when selected), its picture in green. */
    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())      // (Free style: 2×1 / 1×2 tiles keep the same borders)
        val bar = s * 0.17f
        val edge = max(1.5f, s * 0.012f)
        p.color = Term.BG
        c.drawRect(r, p)
        p.color = if (sel) Term.GREEN else Term.FAINT
        c.drawRect(r.left, r.top, r.right, r.top + bar, p)
        mono.typeface = Term.face
        mono.textSize = bar * 0.74f
        mono.color = if (sel) Term.BG else Term.GREEN
        val pad = bar * 0.3f
        Ui.textLeft(c, Ui.ellipsize(Term.dosName(item), mono, r.width() - pad * 2), r.left + pad, r.top + bar / 2, mono)
        val b = edge * 2.5f
        pic.set(r.left + b, r.top + bar + b, r.right - b, r.bottom - b)
        c.save()
        c.clipRect(pic)
        val layer = c.saveLayer(pic, Term.phosphor)
        content(c, item, pic, mixed, Term.FAINT)
        c.restoreToCount(layer)
        c.restore()
        stroke.color = if (sel) Term.GREEN else Term.DIM
        stroke.strokeWidth = if (sel) edge * 2f else edge
        val o = stroke.strokeWidth / 2
        c.drawRect(r.left + o, r.top + o, r.right - o, r.bottom - o, stroke)
        if (sel) {
            // The controller's ring (dim green while the controller is on the dock or the filters)
            stroke.color = if (focused) Term.GREEN else Term.DIM
            stroke.strokeWidth = s * 0.022f
            val g = s * 0.055f
            c.drawRect(r.left - g, r.top - g, r.right + g, r.bottom + g, stroke)
        }
        favStar(c, item, pic.left + s * 0.1f, pic.top + s * 0.1f, s * 0.055f, Term.BG, Term.GREEN)
    }

    /** A line under the filters. */
    override fun barDecor(c: Canvas, w: Float, h: Float) {
        p.color = Term.FAINT
        c.drawRect(0f, h - max(2f, h * 0.03f), w, h, p)
    }

    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        p.color = when { active -> Term.GREEN; pressed -> Term.PRESSED; else -> Term.BG }
        c.drawRect(r, p)
        if (!active) {
            stroke.color = Term.DIM
            stroke.strokeWidth = max(2f, r.height() * 0.05f)
            val o = stroke.strokeWidth / 2
            c.drawRect(r.left + o, r.top + o, r.right - o, r.bottom - o, stroke)
        }
    }

    override fun chipText(active: Boolean, index: Int) = if (active) Term.BG else Term.GREEN

    override fun shelf(c: Canvas, r: RectF) {
        stroke.color = Term.FAINT
        stroke.strokeWidth = max(2f, r.height() * 0.03f)
        val o = stroke.strokeWidth / 2
        c.drawRect(r.left + o, r.top + o, r.right - o, r.bottom - o, stroke)
    }

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        p.color = when { on -> Term.GREEN; pressed -> Term.PRESSED; else -> Term.BG }
        c.drawRect(r, p)
        stroke.color = if (on) Term.GREEN else Term.DIM
        stroke.strokeWidth = max(2f, r.width() * 0.04f)
        val o = stroke.strokeWidth / 2
        c.drawRect(r.left + o, r.top + o, r.right - o, r.bottom - o, stroke)
    }

    override fun spotInk(on: Boolean) = if (on) Term.BG else Term.GREEN
}

/**
 * Terminal top screen:
 *   top: C:\PS2> RUN STARFALL.ISO (typed in as you move)
 *   left: the picture in green, in a double-lined box with the short file name cut into its top line
 *   right: [ GAME INFO ] – NAME, SYSTEM, EMULATOR, PLAYED, RUNS, LAST, FAVORITE, FILE
 *   bottom: C:\PS2> PRESS A TO RUN_ (the cursor blinks for a while after you move; tap it too; LOADING… while it starts)
 */
class TerminalTop(view: View) : TopPainter(view) {
    private val type = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p = Ui.paint()
    private val line = Ui.paint(Paint.Style.STROKE)
    private val box = RectF()
    private val inner = RectF()
    private val pic = RectF()
    private var active = 0L

    override fun onSelectionChanged() { active = now() }

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        backdrop(c, w, h, 0) { d ->
            d.drawColor(Term.BG)
            Term.scanlines(d, w, h, max(3f, h * 0.006f))
        }
        pressRect.setEmpty()
        type.typeface = Term.face
        val item = st.selectedItem()
        val x0 = w * 0.032f

        // ---- the command, typed in: C:\PS2> RUN STARFALL.ISO
        val head = Term.dir(item) + " "
        val cmd = if (item != null) Term.command(item) else "DIR"
        val shown = if (still) cmd.length else (cmd.length * appear).toInt().coerceIn(0, cmd.length)
        type.textSize = h * 0.058f
        type.color = Term.GREEN
        Ui.textLeft(c, Ui.ellipsize(head + cmd.substring(0, shown) + if (shown < cmd.length) "_" else "", type, w - x0 * 2), x0, h * 0.178f, type)

        // ---- the picture's box: two lines
        box.set(x0, h * 0.235f, w * 0.615f, h * 0.8f)
        val lw = max(2f, h * 0.0035f)
        val g = h * 0.011f
        inner.set(box.left + g, box.top + g, box.right - g, box.bottom - g)
        pic.set(inner.left + g * 0.8f, inner.top + g * 0.8f, inner.right - g * 0.8f, inner.bottom - g * 0.8f)
        line.color = Term.GREEN
        line.strokeWidth = lw
        c.drawRect(box, line)
        c.drawRect(inner, line)

        if (item == null) {
            type.textSize = h * 0.05f
            Ui.textCentered(c, Ui.ellipsize(empty.first.uppercase(), type, pic.width() * 0.9f), pic.centerX(), pic.centerY() - h * 0.05f, type)
            type.textSize = h * 0.034f
            type.color = Term.DIM
            var y = pic.centerY() + h * 0.03f
            for (l in Ui.wrap(empty.second, type, pic.width() * 0.86f, 3)) { Ui.textCentered(c, l, pic.centerX(), y, type); y += h * 0.045f }
            type.textSize = h * 0.05f
            type.color = Term.GREEN
            Ui.textLeft(c, head + "_", x0, h * 0.85f, type)
            return
        }
        val launch = launching(item)

        // The picture, in green
        val bmp = picture(item)
        c.save()
        c.clipRect(pic)
        val layer = c.saveLayer(pic, Term.phosphor)
        if (bmp != null) framed(c, item, bmp, pic) else tileLook(c, item, pic, Term.FAINT)
        c.restoreToCount(layer)
        c.restore()
        // Its short name cut into the top line, like a window's title
        type.textSize = h * 0.032f
        val tab = " " + Term.dosName(item) + " "
        val tw = min(type.measureText(tab), box.width() - h * 0.08f)
        val tx = box.left + h * 0.04f
        val ty = (box.top + inner.top) / 2
        p.color = Term.BG
        c.drawRect(tx, ty - type.textSize * 0.62f, tx + tw, ty + type.textSize * 0.62f, p)
        type.color = Term.GREEN
        Ui.textLeft(c, Ui.ellipsize(tab, type, tw), tx, ty, type)

        // ---- [ GAME INFO ]: as much as fits beside the box
        val ix = w * 0.648f
        val iw = w * 0.968f - ix
        type.textSize = h * 0.036f
        type.color = Term.DIM
        Ui.textLeft(c, when (item) { is FolderItem -> "[ FOLDER ]"; is AppItem -> "[ APP ]"; else -> "[ GAME INFO ]" }, ix, box.top + h * 0.018f, type)
        val rows = rows(item)
        type.textSize = h * 0.042f
        val labelW = type.measureText("EMULATOR ") + h * 0.012f
        val top = box.top + h * 0.09f
        val step = min(h * 0.062f, (box.bottom - h * 0.02f - top) / max(1, rows.size - 1))
        var y = top
        for (row in rows) {
            type.color = Term.DIM
            Ui.textLeft(c, row.label, ix, y, type)
            type.color = row.color
            if (row.label == "NAME") fullName(c, row.value, type, ix + labelW, y, iw - labelW)
            else Ui.textLeft(c, Ui.ellipsize(row.value, type, iw - labelW), ix + labelW, y, type)
            y += step
        }

        // ---- C:\PS2> PRESS A TO RUN_ (its own little picture: only this line is drawn again while the cursor blinks)
        val py = h * 0.85f
        type.textSize = h * 0.05f
        type.color = Term.GREEN
        val prompt = head + if (item is FolderItem) "PRESS A TO OPEN" else "PRESS A TO RUN"
        val pw = type.measureText(prompt + "_")
        pressRect.set(x0 - h * 0.012f, py - h * 0.035f, x0 + pw + h * 0.012f, py + h * 0.035f)
        c.save()
        if (pressed && !launch) c.scale(0.95f, 0.95f, pressRect.centerX(), pressRect.centerY())
        when {
            launch -> Ui.textLeft(c, head + "LOADING" + ".".repeat((((now() - st.launchStart) / 250) % 4).toInt()), x0, py, type)
            still -> Ui.textLeft(c, prompt + "_", x0, py, type)
            else -> {
                if (active == 0L) active = now()
                cursorPaint.set(type)
                parts.live(c, pressRect.left, pressRect.top, pressRect.right + h * 0.02f, pressRect.bottom) { d ->
                    val t = now()
                    val blinking = t - active < 10_000L
                    val on = !blinking || (t / 530) % 2 == 0L
                    Ui.textLeft(d, prompt + if (on) "_" else "", x0, py, cursorPaint)
                    if (blinking) 530L - t % 530L else -1L
                }
            }
        }
        c.restore()
        if (launch) view.postInvalidateOnAnimation()
    }

    private class Row(val label: String, val value: String, val color: Int)

    /** NAME, SYSTEM, EMULATOR, PLAYED, RUNS, LAST, FAVORITE, FILE (a folder: TYPE, FILES; an app: TYPE). */
    private fun rows(item: Item): List<Row> {
        val g = Term.GREEN
        val out = ArrayList<Row>()
        out.add(Row("NAME", item.title.uppercase(), g))
        when (item) {
            is GameItem -> {
                val emu = emulator(item)
                val total = PlayTime.total(item.key)
                val last = PlayTime.last(item.key)
                out.add(Row("SYSTEM", systemName(item).uppercase(), g))
                out.add(when {
                    emu == null -> Row("EMULATOR", "NONE - PRESS Y", Term.AMBER)
                    emu.isEmpty() -> Row("EMULATOR", item.game.appKind.uppercase(), g)
                    else -> Row("EMULATOR", emu.uppercase(), g)
                })
                out.add(Row("PLAYED", if (total > 0L) PlayTime.totalText(total).uppercase() else "NEVER", g))
                out.add(Row("RUNS", "%02d".format(PlayTime.count(item.key)), g))
                out.add(Row("LAST", if (last > 0L) PlayTime.lastText(last).uppercase() else "NEVER", g))
                out.add(Row("FAVORITE", if (st.isFavorite(item)) "YES" else "NO", g))
            }
            is FolderItem -> {
                val emu = emulator(item)
                out.add(Row("TYPE", "<DIR>", g))
                out.add(Row("FILES", item.count.toString(), g))
                // (a folder with only app games needs no emulator: the same word as on one of its games)
                val app = if (item.needsEmu) null else item.games.firstOrNull()?.game?.appKind
                out.add(when {
                    app != null -> Row("EMULATOR", app.uppercase(), g)
                    emu.isNullOrEmpty() -> Row("EMULATOR", "NONE", Term.AMBER)
                    else -> Row("EMULATOR", emu.uppercase(), g)
                })
            }
            is AppItem -> {
                out.add(Row("TYPE", "APP", g))
                out.add(Row("FAVORITE", if (st.isFavorite(item)) "YES" else "NO", g))
            }
        }
        fileLine(item)?.let { out.add(Row("FILE", it, Term.DIM)) }
        return out
    }
}
