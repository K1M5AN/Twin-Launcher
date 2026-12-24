package com.twin.launcher

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The "Departure board" look (Settings → Look & sound → Top screen), like an airport flip board:
 * black, split-flap letter cells, yellow for what's selected, green / red for the status.
 * Shared by the top screen ([BoardTop]) and the bottom screen (tiles, filters, dock).
 */
object Board {
    // Its own look is dark; Light = white flap cells on a pale panel, OLED = a black panel
    private val t get() = LauncherState.toneFor(Tone.DARK)
    val BG get() = t.pick(0xFFE2E2DE.toInt(), 0xFF101012.toInt(), 0xFF000000.toInt())
    val CELL get() = t.pick(0xFFFCFCFA.toInt(), 0xFF28282C.toInt(), 0xFF18181A.toInt())
    val CELL_DIM get() = t.pick(0xFFF2F2EE.toInt(), 0xFF1E1E21.toInt(), 0xFF0E0E10.toInt())
    val CELL_PRESSED get() = t.pick(0xFFE4E4E0.toInt(), 0xFF3A3A40.toInt(), 0xFF2C2C30.toInt())
    val SPLIT get() = t.pick(0xFFCECECA.toInt(), 0xFF09090B.toInt(), 0xFF000000.toInt())
    val RULE get() = t.pick(0xFFB0B0AC.toInt(), 0xFF3C3C41.toInt(), 0xFF242428.toInt())
    val EDGE get() = t.pick(0xFFC8C8C4.toInt(), 0xFF34343A.toInt(), 0xFF1E1E22.toInt())
    val YELLOW get() = t.pick(0xFFC48000.toInt(), 0xFFFFCE28.toInt(), 0xFFFFCE28.toInt())
    val GREEN get() = t.pick(0xFF148C40.toInt(), 0xFF5AE678.toInt(), 0xFF5AE678.toInt())
    val RED get() = t.pick(0xFFCE2E24.toInt(), 0xFFFF5A50.toInt(), 0xFFFF5A50.toInt())
    val TEXT get() = t.pick(0xFF222226.toInt(), 0xFFE4E4E6.toInt(), 0xFFE4E4E6.toInt())
    val DIM get() = t.pick(0xFF74747A.toInt(), 0xFF9A9AA0.toInt(), 0xFF9A9AA0.toInt())
    /** The file name line, the dock's shelf. */
    val FILE get() = t.pick(0xFF8C8C92.toInt(), 0xFF6E6E75.toInt(), 0xFF64646A.toInt())
    val SHELF get() = t.pick(0xFFD6D6D2.toInt(), 0xFF18181B.toInt(), 0xFF080809.toInt())

    val mono: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    fun monoPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = mono }

    /** The bottom screen uses the board look (picked there, or matching the top screen). */
    val bottom: Boolean get() = LauncherState.boardLook
    /** The top screen is the departure board. */
    val top: Boolean get() = LauncherState.shownTop == LauncherState.TopStyle.BOARD

    private val fill = Ui.paint()
    private val r = RectF()

    /** One flap cell: a dark rounded square, the letter, and (if [fold]) the split line across the middle. */
    fun cell(c: Canvas, x: Float, top: Float, cw: Float, chH: Float, ch: Char, textColor: Int, bg: Int, text: Paint, fold: Boolean = true) {
        fill.color = bg
        r.set(x, top, x + cw, top + chH)
        val rad = cw * 0.12f
        c.drawRoundRect(r, rad, rad, fill)
        if (ch != ' ') {
            text.color = textColor
            Ui.textCentered(c, ch.toString(), x + cw / 2, top + chH / 2, text)
        }
        if (fold) split(c, x, top + chH / 2, x + cw, chH)
    }

    /** The dark line across a flap (where it folds). */
    fun split(c: Canvas, left: Float, cy: Float, right: Float, size: Float) {
        fill.color = SPLIT
        val t = max(1.5f, size * 0.04f)
        c.drawRect(left, cy - t / 2, right, cy + t / 2, fill)
    }

    /** A word as a row of flap cells, starting at [x]. Returns its right edge. */
    fun word(c: Canvas, s: String, x: Float, top: Float, cw: Float, chH: Float, gap: Float, textColor: Int, bg: Int, text: Paint, fold: Boolean = true): Float {
        var xx = x
        for (ch in s) { cell(c, xx, top, cw, chH, ch, textColor, bg, text, fold); xx += cw + gap }
        return xx - gap
    }

    fun wordWidth(n: Int, cw: Float, gap: Float) = if (n <= 0) 0f else n * cw + (n - 1) * gap

    /** Board text: capitals, and only what fits in a cell (one letter each: no emoji, they are two halves). */
    fun clean(s: String) = s.uppercase().replace('…', '.').replace('\n', ' ').filterNot { it.isSurrogate() }.trim()

    /**
     * A long name cut into pieces that fit [n] cells, at spaces where it can
     * (the board flips through them, like the "via" stops on a real one).
     */
    fun pages(s: String, n: Int): List<String> {
        if (n <= 0) return listOf("")
        if (s.length <= n) return listOf(s)
        val out = ArrayList<String>()
        var cur = ""
        for (word in s.split(' ').filter { it.isNotEmpty() }) {
            var w = word
            while (w.length > n) {                       // a word longer than the field: hard cut
                if (cur.isNotEmpty()) { out.add(cur); cur = "" }
                out.add(w.substring(0, n)); w = w.substring(n)
            }
            cur = when {
                cur.isEmpty() -> w
                cur.length + 1 + w.length <= n -> "$cur $w"
                else -> { out.add(cur); w }
            }
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }
}

/**
 * The top screen as a departure board:
 *
 *   TIME   GAME              SYSTEM  STATUS
 *   NOW    SHADOW QUEST II   PS2     PRESS A      ← the selected game (yellow)
 *   NEXT   NEON RACER        GBA     ON TIME      ← the next games in the grid
 *   ──────────────────────────────────────────
 *   [picture]  GATE  NETHERSX2
 *              FLOWN 2 H 15 MIN · 7 TRIPS · LAST YESTERDAY
 *              ▶ PRESS A TO BOARD                ← tap it (or press A)
 *
 * When the selection changes, the letters flip from the old text to the new, column by column.
 * Long names are never cut: they flip through in pieces (every row, together). Status: NEW (never played), ON TIME (played in the last
 * 30 days), DELAYED (not for a while), NO EMU (no emulator found), BOARDING (starting now).
 * The clock + "DEPARTURES" strip and the button hints are drawn by the bars above and below.
 */
class BoardTop(view: View) : TopPainter(view) {
    private val text = Board.monoPaint()
    private val p = Ui.paint()
    private val path = Path()
    private val clip = Path()
    private val rect = RectF()

    // ---- flip animation: every cell goes from the text it showed to the new text
    private var target: List<String> = emptyList()
    private var from: List<String> = emptyList()
    private var flipStart = 0L
    private var selKey: String? = null
    private var pageStart = 0L

    private companion object {
        const val COL_MS = 8L        // each column starts a little after the one to its left
        const val ROW_MS = 35L       // and each row after the one above
        const val STEP_MS = 45L      // one flip of a flap
        const val STEPS = 3          // flaps that go by before the right letter
        const val PAGE_MS = 2800L    // a long name shows each piece this long
        const val ROWS = 4
        const val TIME_W = 6
        const val SYS_W = 7          // "SWITCH" + a space
        const val STATUS_W = 8
        const val FLAPS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    }

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        c.drawColor(Board.BG)
        val now = SystemClock.uptimeMillis()
        val list = st.visible
        val item = st.selectedItem()                 // (a selected widget's game too)
        val sel = st.selectedIndex()                 // the games after it in the list
        if (item?.key != selKey) { selKey = item?.key; pageStart = now }

        // ---- sizes: cells as tall as fits 4 rows, as many columns as fit the width
        val mx = w * 0.05f
        val chH = h * 0.066f
        val cw = chH * 0.56f
        val gap = chH * 0.09f
        val rowGap = h * 0.022f
        val n = max(TIME_W + SYS_W + STATUS_W + 6, ((w - mx * 2 + gap) / (cw + gap)).toInt())
        val nameW = n - TIME_W - SYS_W - STATUS_W
        val x0 = (w - Board.wordWidth(n, cw, gap)) / 2f
        val gridTop = h * 0.205f
        text.textSize = chH * 0.6f

        // ---- what each row should say
        val launching = item != null && st.isLaunching(item)
        val rows = ArrayList<String>(ROWS)
        val colors = ArrayList<Int>(ROWS)
        var paging = false
        for (r in 0 until ROWS) {
            val it = if (r == 0) item else list.getOrNull(sel + r)?.takeIf { o -> o.key != item?.key }
            if (it == null) { rows.add(" ".repeat(n)); colors.add(Board.TEXT); continue }
            val time = listOf("NOW", "NEXT", "NEXT", "LATER")[r]
            // Names never get cut: a long one flips through its pieces (all rows together),
            // always leaving one empty cell before the SYSTEM column.
            val pieces = Board.pages(Board.clean(it.title), nameW - 1)
            val name = if (pieces.size > 1) {
                paging = true
                pieces[((now - pageStart) / PAGE_MS).toInt() % pieces.size]
            } else pieces[0]
            val sys = when (it) {
                is GameItem -> if (it.game.isApp) it.game.appKind.uppercase() else Board.clean(it.system?.short ?: "?")
                is FolderItem -> Board.clean(it.sys.short)
                is AppItem -> "APP"
            }.take(SYS_W - 1)
            val (status, color) = status(it, r == 0, launching)
            rows.add(time.padEnd(TIME_W) + name.padEnd(nameW) + sys.padEnd(SYS_W) + status.take(STATUS_W).padEnd(STATUS_W))
            colors.add(color)
        }
        if (paging) view.postInvalidateDelayed(PAGE_MS - (now - pageStart) % PAGE_MS)
        if (rows != target) {
            // Start flipping from whatever the board aimed at before (the first time: blank cells).
            from = if (target.isEmpty()) rows.map { " ".repeat(it.length) } else target
            target = rows
            flipStart = if (still) 0L else now          // a still picture: the letters have already flipped
        }

        // ---- column names and the rule under the clock strip
        p.color = Board.RULE
        c.drawRect(mx, h * 0.128f, w - mx, h * 0.128f + max(2f, h * 0.002f), p)
        text.textSize = chH * 0.36f
        text.color = Board.DIM
        val step = cw + gap
        Ui.textLeft(c, "TIME", x0, h * 0.168f, text)
        Ui.textLeft(c, "GAME", x0 + TIME_W * step, h * 0.168f, text)
        Ui.textLeft(c, "SYSTEM", x0 + (TIME_W + nameW) * step, h * 0.168f, text)
        Ui.textLeft(c, "STATUS", x0 + (TIME_W + nameW + SYS_W) * step, h * 0.168f, text)
        text.textSize = chH * 0.6f

        // ---- the rows of flaps
        var animating = false
        val t = now - flipStart
        for (r in 0 until ROWS) {
            val top = gridTop + r * (chH + rowGap)
            val goal = target.getOrElse(r) { "" }
            val old = from.getOrElse(r) { "" }
            val selRow = r == 0 && item != null
            for (i in 0 until n) {
                val want = goal.getOrElse(i) { ' ' }
                val was = old.getOrElse(i) { ' ' }
                var ch = want
                if (want != was) {
                    val delay = i * COL_MS + r * ROW_MS
                    val steps = if (t < delay) -1 else ((t - delay) / STEP_MS).toInt()
                    if (steps < STEPS) {
                        animating = true
                        ch = if (steps < 0) was else FLAPS[abs((r * 131 + i * 31 + steps * 17 + flipStart.toInt()) % FLAPS.length)]
                    }
                }
                val inStatus = i >= TIME_W + nameW + SYS_W
                var color = when {
                    inStatus -> colors[r]
                    selRow -> Board.YELLOW
                    i < TIME_W -> Board.DIM
                    else -> Board.TEXT
                }
                if (inStatus && selRow && launching) {
                    // BOARDING blinks while the game starts
                    val a = 0.45f + 0.55f * abs(sin((now - st.launchStart) / 170.0)).toFloat()
                    color = (color and 0x00FFFFFF) or ((a * 255).toInt() shl 24)
                }
                Board.cell(c, x0 + i * step, top, cw, chH, ch, color, if (selRow) Board.CELL else Board.CELL_DIM, text)
            }
        }
        val rule2 = gridTop + ROWS * (chH + rowGap) + h * 0.004f
        p.color = Board.RULE
        c.drawRect(mx, rule2, w - mx, rule2 + max(2f, h * 0.002f), p)

        // ---- below the board: picture + gate, flight time, PRESS A
        pressRect.setEmpty()
        val fTop = rule2 + h * 0.035f
        val fBottom = h * 0.875f
        val th = fBottom - fTop
        if (item == null) {
            text.textSize = h * 0.05f
            text.color = Board.YELLOW
            Ui.textLeft(c, Board.clean(empty.first), mx, fTop + th * 0.3f, text)
            text.textSize = h * 0.032f
            text.color = Board.DIM
            Ui.textLeft(c, Ui.ellipsize(Board.clean(empty.second), text, w - mx * 2), mx, fTop + th * 0.62f, text)
            if (animating) view.postInvalidateOnAnimation()
            return
        }
        val tx = drawPicture(c, item, mx, fTop, th, w)
        val maxW = w - mx - tx
        val big = h * 0.046f
        val small = h * 0.032f
        val showFile = st.showFileName && (item is GameItem || item is AppItem)
        val ys = if (showFile) floatArrayOf(0.13f, 0.38f, 0.6f, 0.87f) else floatArrayOf(0.16f, 0.45f, 0f, 0.84f)

        // Gate = the emulator (or what kind of thing it is)
        val (gateText, gateColor) = gate(item)
        text.textSize = big
        text.color = Board.DIM
        Ui.textLeft(c, "GATE", tx, fTop + th * ys[0], text)
        val gx = tx + text.measureText("GATE  ")
        text.color = gateColor
        Ui.textLeft(c, Ui.ellipsize(gateText, text, tx + maxW - gx), gx, fTop + th * ys[0], text)

        // Flight time = play time
        text.textSize = small
        text.color = Board.DIM
        Ui.textLeft(c, Ui.ellipsize(flight(item), text, maxW), tx, fTop + th * ys[1], text)
        if (showFile) {
            val file = when (item) {
                is GameItem -> if (item.game.isApp) item.game.appKey.substringBefore('/') else item.game.path.substringAfterLast('/')
                is AppItem -> item.app.pkg
                is FolderItem -> ""
            }
            text.color = Board.FILE
            Ui.textLeft(c, Ui.ellipsize(file, text, maxW), tx, fTop + th * ys[2], text)
        }

        // ▶ PRESS A TO BOARD (tap it too); BOARDING… while it starts
        val py = fTop + th * ys[3]
        text.textSize = big
        val label = when {
            launching -> "BOARDING" + ".".repeat((((now - st.launchStart) / 250) % 4).toInt())
            item is GameItem -> "PRESS A TO BOARD"
            else -> "PRESS A TO OPEN"
        }
        val tri = big * 0.55f
        val lw = tri + big * 0.45f + text.measureText("PRESS A TO BOARD")
        pressRect.set(tx - big * 0.3f, py - big * 0.75f, tx + lw + big * 0.3f, py + big * 0.75f)
        c.save()
        if (pressed && !launching) c.scale(0.94f, 0.94f, pressRect.centerX(), pressRect.centerY())
        var a = 255
        if (launching) a = ((0.45f + 0.55f * abs(sin((now - st.launchStart) / 170.0)).toFloat()) * 255).toInt()
        p.color = Board.YELLOW
        p.alpha = a
        path.reset()
        path.moveTo(tx, py - tri / 2)
        path.lineTo(tx + tri * 0.85f, py)
        path.lineTo(tx, py + tri / 2)
        path.close()
        c.drawPath(path, p)
        text.color = Board.YELLOW
        text.alpha = a
        Ui.textLeft(c, label, tx + tri + big * 0.45f, py, text)
        text.alpha = 255
        p.alpha = 255
        c.restore()
        if (st.isFavorite(item)) {
            p.color = Board.YELLOW
            Ui.star(path, pressRect.right + big * 0.6f, py, big * 0.42f)
            c.drawPath(path, p)
        }

        if (animating || launching) view.postInvalidateOnAnimation()
    }

    /** NOW row: PRESS A / NO EMU / BOARDING. Other rows: NEW / ON TIME / DELAYED, or the folder's size. */
    private fun status(it: Item, now: Boolean, launching: Boolean): Pair<String, Int> {
        if (now) return when {
            launching -> "BOARDING" to Board.YELLOW
            it is GameItem && !it.game.isApp && it.system?.let { s -> st.emuFor(it.game, s) } == null -> "NO EMU" to Board.RED
            else -> "PRESS A" to Board.GREEN
        }
        return when (it) {
            is FolderItem -> counted(it.count, "GAME").uppercase().let { s -> if (s.length > STATUS_W) "${it.count}" else s } to Board.TEXT
            is AppItem -> "OPEN" to Board.TEXT
            is GameItem -> {
                val last = PlayTime.last(it.key)
                when {
                    last <= 0L -> "NEW" to Board.GREEN
                    System.currentTimeMillis() - last < 30L * 86_400_000L -> "ON TIME" to Board.GREEN
                    else -> "DELAYED" to Board.RED
                }
            }
        }
    }

    private fun gate(item: Item): Pair<String, Int> = when (item) {
        is GameItem -> when {
            item.game.isApp -> item.game.appKind.uppercase() to Board.TEXT
            else -> item.system?.let { st.emuFor(item.game, it) }?.let { Board.clean(it.name) to Board.TEXT }
                ?: ("NO EMULATOR – PRESS Y" to Board.RED)
        }
        is FolderItem -> Board.clean(item.sys.name) + " FOLDER" to Board.TEXT
        is AppItem -> "APP" to Board.TEXT
    }

    private fun flight(item: Item): String = when (item) {
        is GameItem -> {
            val total = PlayTime.total(item.key)
            val last = PlayTime.last(item.key)
            val n = PlayTime.count(item.key)
            if (total <= 0L) "FIRST FLIGHT – NOT PLAYED YET"
            else listOfNotNull(
                "FLOWN " + Board.clean(PlayTime.totalText(total)),
                if (n > 0) "$n TRIP${if (n == 1) "" else "S"}" else null,
                if (last > 0L) "LAST " + Board.clean(PlayTime.lastText(last)) else null,
            ).joinToString("  ·  ")
        }
        is FolderItem -> "${item.count} GAME${if (item.count == 1) "" else "S"} ON BOARD"
        is AppItem -> Board.clean(item.app.label)
    }

    /** The picture under the board: background art (wide), else the cover, else a tile. Returns where text starts. */
    private fun drawPicture(c: Canvas, item: Item, x: Float, top: Float, th: Float, w: Float): Float {
        val game = (item as? GameItem)?.game
        val hero = game?.let { Art.saved(it, ArtKind.HERO) } ?: item.takeIf { it !is GameItem }?.let { Backgrounds.get(it.key) }
        val cover = game?.let { Art.box(it) }
        val pw = when {
            hero != null -> min(th * 16f / 9f, w * 0.36f)
            cover != null -> th * (cover.width.toFloat() / cover.height).coerceIn(0.6f, 1.5f)
            else -> th
        }
        rect.set(x, top, x + pw, top + th)
        val rad = (th * 0.04f * st.cornerScale).coerceAtMost(th / 2)
        c.save()
        clip.reset()
        clip.addRoundRect(rect, rad, rad, Path.Direction.CW)
        c.clipPath(clip)
        val bmp = if (game != null && Framing.usesBox(game)) cover ?: hero else hero ?: cover
        when {
            bmp != null -> framed(c, item, bmp, rect)
            game != null -> TileDraw.game(c, game, rect, 0f, badge = false, title = true)
            item is FolderItem -> TileDraw.folder(c, item, rect, 0f, label = false)
            item is AppItem -> {
                p.color = Board.CELL
                c.drawRect(rect, p)
                item.app.icon?.let {
                    val i = rect.width() * 0.2f
                    c.drawBitmap(it, null, RectF(rect.left + i, rect.top + i, rect.right - i, rect.bottom - i), img)
                }
            }
        }
        c.restore()
        return rect.right + w * 0.03f
    }
}
