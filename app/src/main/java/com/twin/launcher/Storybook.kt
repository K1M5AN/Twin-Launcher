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

/**
 * "Storybook": an open book on a wooden desk. The left page holds the game's picture as a plate,
 * the right page tells its story (play time, emulator, last played) with a big red first letter,
 * and a red ribbon marks the page. On the bottom screen the games are plates on a cream page,
 * the filters are colored index tabs, and the ribbon marks the selected game.
 */
object Book {
    // Its own look is light (cream pages); Dark = dark pages with cream text and gold lines, OLED = on black
    val tone get() = LauncherState.toneFor(Tone.LIGHT)
    val PAGE get() = tone.pick(0xFFF6EEDA.toInt(), 0xFF2C2620.toInt(), 0xFF0E0C0A.toInt())
    val PAGE_LIGHT get() = tone.pick(0xFFFAF4E4.toInt(), 0xFF383028.toInt(), 0xFF181512.toInt())
    val PAGE_EDGE get() = tone.pick(0xFFE2D8C0.toInt(), 0xFF3A322A.toInt(), 0xFF1A1714.toInt())
    val EDGE_LINE get() = tone.pick(0xFFB4A68C.toInt(), 0xFF504438.toInt(), 0xFF28231E.toInt())
    val BROWN get() = tone.pick(0xFF6E4628.toInt(), 0xFFC8A470.toInt(), 0xFFB09064.toInt())
    val INK get() = tone.pick(0xFF32261C.toInt(), 0xFFECE2CE.toInt(), 0xFFE4DAC6.toInt())
    val RED get() = tone.pick(0xFFAA2428.toInt(), 0xFFE25C56.toInt(), 0xFFD64C48.toInt())
    val WOOD get() = tone.pick(0xFF5C3A24.toInt(), 0xFF221812.toInt(), 0xFF000000.toInt())
    /** Small print: the file name, notes. */
    val FAINT get() = tone.pick(0xFF9A8670.toInt(), 0xFF968670.toInt(), 0xFF786C5C.toInt())
    /** Ruled lines on the bottom screen's page. */
    val LINE get() = tone.pick(0xFFD2C4A6.toInt(), 0xFF40382E.toInt(), 0xFF1E1B17.toInt())
    /** Cream lettering on the colored index tabs and the red spot (the same in every theme). */
    const val CREAM = 0xFFF6EEDA.toInt()
    val TABS get() = intArrayOf(RED, 0xFF466E50.toInt(), 0xFF3C5082.toInt(), 0xFF784670.toInt())

    private val p = Ui.paint()

    /** A red ribbon bookmark from [top] to [bottom], [w] wide, with a V cut at the end. */
    fun ribbon(c: Canvas, path: Path, x: Float, top: Float, w: Float, bottom: Float) {
        path.reset()
        path.moveTo(x, top)
        path.lineTo(x + w, top)
        path.lineTo(x + w, bottom)
        path.lineTo(x + w / 2, bottom - w * 0.55f)
        path.lineTo(x, bottom)
        path.close()
        p.color = 0x33000000
        c.save(); c.translate(w * 0.08f, w * 0.08f); c.drawPath(path, p); c.restore()
        p.color = RED
        c.drawPath(path, p)
    }
}

object BookSkin : Skin() {
    override val hi get() = Book.RED
    override val light get() = Book.tone == Tone.LIGHT
    override val text get() = Book.INK
    override val subText get() = Book.tone.pick(0xFF7A6250.toInt(), 0xFF968670.toInt(), 0xFF786C5C.toInt())
    private val tabPath = Path()

    override fun background(c: Canvas, w: Float, h: Float) {
        c.drawColor(Book.PAGE)
        // The edges of the pages under this one, along the left side
        stroke.color = Book.LINE
        stroke.strokeWidth = max(1.5f, w * 0.0018f)
        for (k in 1..5) { val x = w * 0.006f * k; c.drawLine(x, 0f, x, h, stroke) }
    }

    override fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int) {
        val s = min(r.width(), r.height())      // (Free style: 2×1 / 1×2 tiles keep the same borders)
        val rad = min(s * LauncherState.cornerFrac, s * 0.04f)
        p.color = 0x26000000
        c.drawRoundRect(r.left + s * 0.02f, r.top + s * 0.03f, r.right + s * 0.02f, r.bottom + s * 0.03f, rad, rad, p)
        p.color = Book.PAGE_LIGHT
        c.drawRoundRect(r, rad, rad, p)
        stroke.color = Book.BROWN
        stroke.strokeWidth = max(1.2f, s * 0.006f)
        c.drawRoundRect(r, rad, rad, stroke)
        val inset = s * 0.07f
        tmp.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
        val art = RectF(tmp)
        c.save()
        c.clipRect(art)
        content(c, item, art, mixed, 0xFFE8DCC2.toInt())
        c.restore()
        stroke.strokeWidth = max(1.5f, s * 0.01f)
        c.drawRect(art, stroke)
        if (sel) {
            stroke.color = if (focused) Book.RED else (Book.RED and 0x00FFFFFF) or (0x80 shl 24)
            stroke.strokeWidth = s * 0.03f
            val o = s * 0.04f
            tmp.set(r.left - o, r.top - o, r.right + o, r.bottom + o)
            c.drawRoundRect(tmp, rad + o, rad + o, stroke)
            Book.ribbon(c, path, r.right - s * 0.27f, r.top - s * 0.07f, s * 0.13f, r.top + s * 0.32f)
        }
        favStar(c, item, r.left + s * 0.15f, r.top + s * 0.15f, s * 0.06f, Book.PAGE_LIGHT, Book.RED)
    }

    override fun barDecor(c: Canvas, w: Float, h: Float) {
        p.color = Book.RED
        c.drawRect(w * 0.015f, h * 0.83f, w * 0.985f, h * 0.89f, p)
    }

    /** Index tabs: rounded on top, square at the bottom (sitting on the red line); the active one is taller. */
    override fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int) {
        val base = when (index) { -1 -> 0xFF6E4628.toInt(); -2 -> Book.RED; else -> Book.TABS[index.mod(Book.TABS.size)] }
        p.color = when { pressed -> darker(base, 0.8f); active -> base; else -> lighter(base, 0.28f) }
        val top = if (active) r.top - r.height() * 0.14f else r.top
        val rad = r.height() * 0.24f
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

    override fun chipText(active: Boolean, index: Int) = Book.CREAM

    override fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean) {
        p.color = when { on -> Book.RED; pressed -> Book.tone.pick(0xFFE8DCC2.toInt(), 0xFF463C32.toInt(), 0xFF24201B.toInt()); else -> Book.PAGE_LIGHT }
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, p)
        stroke.color = Book.BROWN
        stroke.strokeWidth = max(1.5f, r.width() * 0.035f)
        c.drawCircle(r.centerX(), r.centerY(), r.width() / 2, stroke)
    }

    override fun spotInk(on: Boolean) = if (on) Book.CREAM else Book.BROWN
}

/**
 * Storybook top screen: an open book.
 *   left page:  the game's picture as "Plate VII — PlayStation 2"
 *   right page: CHAPTER VII · the name · a short story of your play time · "Press A to turn the page →"
 * Chapter = the game's place in the grid. A red ribbon hangs from the top of the book.
 */
class BookTop(view: View) : TopPainter(view) {
    private val serif = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Skins.serif }
    private val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Skins.serifBold }
    private val italic = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Skins.serifItalic }
    private val p = Ui.paint()
    private val line = Ui.paint(Paint.Style.STROKE)
    private val path = Path()
    private val r = RectF()
    private val pic = RectF()

    override fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>) {
        // ---- desk
        backdrop(c, w, h, 0) { d ->
            d.drawColor(Book.WOOD)
            line.color = 0x33000000
            line.strokeWidth = max(2f, h * 0.003f)
            var gy = 0f
            while (gy < h) { d.drawLine(0f, gy, w, gy + h * 0.006f, line); gy += h * 0.017f }
        }

        // ---- the book: a stack of page edges, two pages, the shadow in the middle
        val x0 = w * 0.06f; val x1 = w * 0.94f
        val top = h * 0.135f; val bottom = h * 0.875f
        val mid = (x0 + x1) / 2
        for (k in 5 downTo 1) {
            r.set(x0 - k * w * 0.0022f, top + k * h * 0.003f, x1 + k * w * 0.0022f, bottom + k * h * 0.003f)
            p.color = Book.PAGE_EDGE
            c.drawRect(r, p)
            line.color = Book.EDGE_LINE
            line.strokeWidth = max(1f, h * 0.0012f)
            c.drawRect(r, line)
        }
        p.color = Book.PAGE
        c.drawRect(x0, top, x1, bottom, p)
        p.shader = LinearGradient(mid - w * 0.05f, 0f, mid + w * 0.05f, 0f,
            if (Book.tone == Tone.LIGHT) intArrayOf(0x00503C28, 0x4D503C28, 0x00503C28) else intArrayOf(0, 0x66000000, 0),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(mid - w * 0.05f, top, mid + w * 0.05f, bottom, p)
        p.shader = null

        pressRect.setEmpty()
        val item = st.selectedItem()                 // (a selected widget's game too)
        val sel = st.selectedIndex()                 // its chapter and page numbers
        if (item == null) {
            bold.color = Book.INK; bold.textSize = h * 0.06f
            Ui.textCentered(c, empty.first, (mid + x1) / 2, h * 0.42f, bold)
            serif.color = Book.BROWN; serif.textSize = h * 0.032f
            paragraph(c, empty.second, serif, mid + w * 0.05f, h * 0.52f, x1 - mid - w * 0.1f, 3, h * 0.048f)
            Book.ribbon(c, path, x1 - w * 0.06f, top - h * 0.01f, w * 0.025f, bottom + h * 0.035f)
            return
        }
        val a = appear
        val chapter = Skins.roman(sel + 1)

        // ---- left page: the picture as a plate
        val lx0 = x0 + w * 0.045f; val lx1 = mid - w * 0.045f
        val ly0 = top + h * 0.07f; val ly1 = bottom - h * 0.16f
        // A game's box art, like a book's illustration (never the wide background); folders / apps: their own picture
        val bmp = (item as? GameItem)?.game?.let { Art.box(it) } ?: item.takeIf { it !is GameItem }?.let { picture(it) }
        val aw = lx1 - lx0; val ah = ly1 - ly0
        val aspect = bmp?.let { it.width.toFloat() / it.height } ?: if (item is GameItem && !item.game.isApp) 0.75f else 1f
        val pw = min(aw, ah * aspect); val ph = pw / aspect
        pic.set((lx0 + lx1) / 2 - pw / 2, ly0 + (ah - ph) / 2, (lx0 + lx1) / 2 + pw / 2, ly0 + (ah - ph) / 2 + ph)
        c.save()
        c.clipRect(pic)
        if (bmp != null) framed(c, item, bmp, pic) else tileLook(c, item, pic, 0xFFE8DCC2.toInt())
        c.restore()
        line.color = Book.BROWN
        line.strokeWidth = max(2f, h * 0.003f)
        r.set(pic.left - h * 0.012f, pic.top - h * 0.012f, pic.right + h * 0.012f, pic.bottom + h * 0.012f)
        c.drawRect(r, line)
        line.strokeWidth = max(1f, h * 0.0012f)
        r.inset(-h * 0.01f, -h * 0.01f)
        c.drawRect(r, line)
        italic.color = alpha(Book.BROWN, a)
        italic.textSize = h * 0.03f
        Ui.textCentered(c, Ui.ellipsize("Plate $chapter — ${systemName(item)}", italic, aw), (lx0 + lx1) / 2, bottom - h * 0.1f, italic)
        serif.color = Book.BROWN
        serif.textSize = h * 0.026f
        Ui.textCentered(c, "${(sel + 1) * 2}", (x0 + mid) / 2, bottom - h * 0.04f, serif)
        Ui.textCentered(c, "${(sel + 1) * 2 + 1}", (mid + x1) / 2, bottom - h * 0.04f, serif)

        // ---- right page: chapter, name, the story, Press A
        val rx = mid + w * 0.05f
        val rmax = x1 - w * 0.09f
        val rw = rmax - rx
        serif.color = alpha(Book.BROWN, a)
        serif.textSize = h * 0.026f
        serif.letterSpacing = 0.35f
        Ui.textLeft(c, "CHAPTER $chapter", rx, top + h * 0.075f, serif)
        serif.letterSpacing = 0f
        bold.color = alpha(Book.INK, a)
        bold.textSize = h * 0.05f
        fullName(c, item.title, bold, rx, top + h * 0.15f, rw)       // always in full: smaller, or two lines
        var y = top + h * 0.15f + bold.textSize * 0.75f
        line.color = Book.BROWN
        line.strokeWidth = max(1.5f, h * 0.002f)
        c.drawLine(rx, y, rx + min(rw, w * 0.13f), y, line)
        y += h * 0.075f

        // The story, with a big red first letter beside the first two lines
        val story = story(item)
        val body = h * 0.031f
        val lineH = h * 0.048f
        serif.textSize = body
        serif.color = alpha(Book.INK, a)
        bold.textSize = lineH * 2.05f
        bold.color = alpha(Book.RED, a)
        val capW = bold.measureText(story.substring(0, 1)) + h * 0.012f
        c.drawText(story.substring(0, 1), rx, y + lineH * 1.35f - body * 0.6f, bold.apply { textAlign = Paint.Align.LEFT })
        val lines = wrapAround(story.substring(1), serif, rw, rw - capW, 2, 6)
        for ((i, l) in lines.withIndex()) {
            Ui.textLeft(c, l, if (i < 2) rx + capW else rx, y - body * 0.2f, serif)
            y += lineH
        }
        if (emulator(item) == null) {
            italic.color = alpha(Book.RED, a)
            italic.textSize = body
            Ui.textLeft(c, Ui.ellipsize("No emulator yet – press Y → Emulator", italic, rw), rx, y, italic)
        }
        fileLine(item)?.let {
            serif.textSize = h * 0.024f
            serif.color = alpha(Book.FAINT, a)
            Ui.textLeft(c, Ui.ellipsize(it, serif, rw), rx, bottom - h * 0.18f, serif)
        }

        // Press A to turn the page → (tap it too)
        val launch = launching(item)
        italic.textSize = h * 0.042f
        val label = if (launch) "Turning the page…" else "Press A to turn the page  →"
        val py = bottom - h * 0.11f
        val lw = italic.measureText("Press A to turn the page  →")
        pressRect.set(rx - h * 0.02f, py - h * 0.04f, rx + lw + h * 0.02f, py + h * 0.04f)
        c.save()
        if (pressed && !launch) c.scale(0.94f, 0.94f, pressRect.centerX(), pressRect.centerY())
        italic.color = if (launch) alpha(Book.RED, pulse()) else Book.RED
        Ui.textLeft(c, label, rx, py, italic)
        c.restore()
        if (st.isFavorite(item)) {
            p.color = Book.RED
            Ui.star(path, min(pressRect.right + h * 0.035f, rmax), py, h * 0.022f)
            c.drawPath(path, p)
        }

        Book.ribbon(c, path, x1 - w * 0.06f, top - h * 0.01f, w * 0.025f, bottom + h * 0.035f)
        if (launch) view.postInvalidateOnAnimation()
    }

    /** Word-wrap where the first [narrowLines] lines are [narrow] wide (beside the big letter), the rest [wide]. */
    private fun wrapAround(s: String, paint: Paint, wide: Float, narrow: Float, narrowLines: Int, maxLines: Int): List<String> {
        val words = s.split(' ').filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        var cur = ""
        var i = 0
        while (i < words.size && out.size < maxLines) {
            val limit = if (out.size < narrowLines) narrow else wide
            val t = if (cur.isEmpty()) words[i] else "$cur ${words[i]}"
            if (paint.measureText(t) <= limit || cur.isEmpty()) { cur = t; i++ } else { out.add(cur); cur = "" }
        }
        if (cur.isNotEmpty() && out.size < maxLines) out.add(cur)
        if (i < words.size && out.isNotEmpty()) out[out.size - 1] = Ui.ellipsize(out.last() + "…", paint, wide)
        return out
    }

    /** "Once upon a time, on the PlayStation 2, this tale was played for 2 h 15 min. …" */
    private fun story(item: Item): String = when (item) {
        is GameItem -> {
            val total = PlayTime.total(item.key)
            val last = PlayTime.last(item.key)
            val on = if (item.game.isApp) "on " + item.game.appKind else "on the " + (item.system?.name ?: "console")
            val emu = emulator(item)
            val runs = when {
                emu == null -> " No emulator can read it yet."
                emu.isEmpty() -> ""
                else -> " It runs on $emu"
            }
            if (total <= 0L) "Once upon a time, $on, there was a tale nobody had read yet.$runs${if (runs.startsWith(" It")) "." else ""} Press A to begin it."
            else "Once upon a time, $on, this tale was played for ${PlayTime.totalText(total)}.$runs" +
                (if (runs.startsWith(" It")) (if (last > 0L) ", and it was last told ${PlayTime.lastText(last)}." else ".")
                 else if (last > 0L) " It was last told ${PlayTime.lastText(last)}." else "")
        }
        is FolderItem -> "Once upon a time, the ${item.sys.name} kept ${item.count} tale${if (item.count == 1) "" else "s"} in one chapter. Press A to open it and pick one."
        is AppItem -> "Once upon a time, there was an app called ${item.app.label}. Press A to open it."
    }
}
