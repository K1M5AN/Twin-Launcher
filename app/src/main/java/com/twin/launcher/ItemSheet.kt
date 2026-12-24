package com.twin.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The look shared by the options (Y) and Settings: solid cards (nothing see-through, no blur) in the
 * bottom look's style: Departure board = square-ish, typewriter letters, a yellow edge; Kawaii = rounder,
 * with a sticker border; Galaxy = a violet edge; Terminal = square-ish with a green edge; Video store = a yellow edge.
 */
object SheetStyle {
    private val st = LauncherState
    val board get() = st.boardLook
    val kawaii get() = st.bottomLook == LauncherState.BottomStyle.KAWAII
    val galaxy get() = st.bottomLook == LauncherState.BottomStyle.GALAXY
    val terminal get() = st.bottomLook.family == LauncherState.BottomStyle.TERMINAL
    val vhs get() = st.bottomLook.family == LauncherState.BottomStyle.VHS

    fun radius(r: Float) = when { board || terminal -> min(r, r * 0.3f + 4f); kawaii -> r * 1.3f; else -> r }
    fun label(s: String) = if (board) s.uppercase() else s
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val plain = Typeface.create("sans-serif", Typeface.NORMAL)
    fun face(weight: Int): Typeface = if (board) Board.mono else when (weight) { 2 -> bold; 1 -> medium; else -> plain }

    /** [a] mixed toward [b] by [f] (0 … 1), solid. */
    fun mix(a: Int, b: Int, f: Float): Int {
        fun ch(s: Int) = ((((a shr s) and 0xFF) * (1 - f) + ((b shr s) and 0xFF) * f).toInt().coerceIn(0, 255)) shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }
    /** Buttons and chips on a card. */
    fun soft() = mix(Palette.card(), Palette.text(), 0.07f)
    fun tint(color: Int, f: Float = 0.16f) = mix(Palette.card(), color, f)
    /** Icons in rows: the board's yellow there, else the text color. */
    fun ink() = if (board) Board.YELLOW else Palette.text()

    private val edge = Ui.paint(Paint.Style.STROKE)

    /** A solid card with the look's touch. */
    fun card(c: Canvas, r: RectF, rad: Float, p: Paint, fill: Int = Palette.card(), shadow: Boolean = true) {
        val rr = radius(rad)
        if (shadow) {
            p.color = Palette.shadow()
            val drop = min(rr * 0.25f, r.height() * 0.05f) + 2f
            c.drawRoundRect(r.left, r.top + drop, r.right, r.bottom + drop, rr, rr, p)
        }
        p.color = fill
        c.drawRoundRect(r, rr, rr, p)
        when {
            board -> { edge.color = (Board.YELLOW and 0x00FFFFFF) or (0x66 shl 24); edge.strokeWidth = 3f; inset(c, r, rr, 1.5f) }
            kawaii -> { edge.color = if (st.darkUi) 0xFF3B404C.toInt() else 0xFFFFFFFF.toInt(); edge.strokeWidth = max(4f, rr * 0.16f); inset(c, r, rr, edge.strokeWidth / 2) }
            galaxy -> { edge.color = 0x73AA96FF; edge.strokeWidth = 3f; inset(c, r, rr, 1.5f) }
            terminal -> { edge.color = Term.DIM; edge.strokeWidth = 3f; inset(c, r, rr, 1.5f) }
            vhs -> { edge.color = Vhs.HI; edge.strokeWidth = 3f; inset(c, r, rr, 1.5f) }
        }
    }
    private val tmp = RectF()
    private fun inset(c: Canvas, r: RectF, rr: Float, d: Float) {
        tmp.set(r.left + d, r.top + d, r.right - d, r.bottom - d)
        c.drawRoundRect(tmp, max(0f, rr - d), max(0f, rr - d), edge)
    }

    /** An on / off switch with its right edge at [right]. Returns its left edge. */
    fun switch(c: Canvas, right: Float, cy: Float, h: Float, on: Boolean, p: Paint): Float {
        val w = h * 1.72f
        val r = if (board) h * 0.16f else h / 2
        tmp.set(right - w, cy - h / 2, right, cy + h / 2)
        p.color = if (on) st.accent else mix(Palette.card(), Palette.text(), 0.24f)
        c.drawRoundRect(tmp, r, r, p)
        val k = h * 0.4f
        val kx = if (on) right - h / 2 else right - w + h / 2
        p.color = 0xFFFFFFFF.toInt()
        if (board) c.drawRoundRect(kx - k, cy - k, kx + k, cy + k, r * 0.6f, r * 0.6f, p) else c.drawCircle(kx, cy, k, p)
        return right - w
    }

    private fun keyW(k: String, size: Float, t: Paint): Float { t.typeface = face(2); t.textSize = size * 0.86f; return max(size * 1.7f, t.measureText(k) + size) }
    private fun labelW(l: String, size: Float, t: Paint): Float { t.typeface = face(1); t.textSize = size; return t.measureText(label(l)) }

    /** How wide [hints] draws them. */
    fun hintsWidth(list: List<Pair<String, String>>, size: Float, t: Paint): Float {
        var w = 0f
        for ((k, l) in list) w += keyW(k, size, t) + size * 0.35f + labelW(l, size, t)
        return w + size * 1.3f * (list.size - 1).coerceAtLeast(0)
    }

    /** Key hints like [A] Select [B] Back, ending at [right]. [page]: on the look's background, not on a card. Returns where they start. */
    fun hints(c: Canvas, list: List<Pair<String, String>>, right: Float, cy: Float, size: Float, t: Paint, p: Paint, page: Boolean = false): Float {
        val start = right - hintsWidth(list, size, t)
        var x = start
        for ((k, l) in list) {
            val kw = keyW(k, size, t)
            p.color = if (page) Palette.pageText() else Palette.text()
            val r = if (board) size * 0.25f else size * 0.85f
            c.drawRoundRect(x, cy - size * 0.85f, x + kw, cy + size * 0.85f, r, r, p)
            if (k == "✥") {
                // The D-pad, drawn (the font may not have the sign)
                p.color = Palette.card()
                val a = size * 0.5f
                val th = size * 0.17f
                val kx = x + kw / 2
                c.drawRoundRect(kx - a, cy - th, kx + a, cy + th, th * 0.5f, th * 0.5f, p)
                c.drawRoundRect(kx - th, cy - a, kx + th, cy + a, th * 0.5f, th * 0.5f, p)
            } else {
                t.typeface = face(2); t.textSize = size * 0.86f; t.color = if (page) Palette.pageKey() else Palette.card()
                Ui.textCentered(c, k, x + kw / 2, cy, t)
            }
            x += kw + size * 0.35f
            val lw = labelW(l, size, t)
            t.color = if (page) Palette.pageSubText() else Palette.subText()
            Ui.textLeft(c, label(l), x, cy, t)
            x += lw + size * 1.3f
        }
        return start
    }
}

/** One big button at the top of the options (Launch, Favorite …). [stay] = the options stay open (they show the change). */
class SheetQuick(val icon: String, val label: String, val primary: Boolean = false, val on: Boolean = false,
                 val stay: Boolean = false, val action: () -> Unit)

/** A line in the options: an action, a page (›), an on / off switch, or two or three choices side by side. */
class SheetRow(
    val icon: String, val label: String, val value: String? = null,
    val nav: Boolean = false,
    val red: Boolean = false,
    /** On / off switch: its state (the action flips it). */
    val on: Boolean? = null,
    /** Choices side by side (Background | Box art): the one in use, and what picking one does. */
    val seg: List<String>? = null, val segAt: Int = 0, val onSeg: ((Int) -> Unit)? = null,
    /** A line under the label (an achievement's description). */
    val desc: String? = null,
    /** A picture in the icon's place (an achievement's badge), asked for only while the row is on screen; null: the icon. */
    val pic: (() -> android.graphics.Bitmap?)? = null,
    /** The value's color (null: the usual grey). */
    val valueColor: Int? = null,
    /** True: the options stay open after it (default for switches and choices). */
    stay: Boolean? = null,
    val action: (() -> Unit)? = null,
) { val stay: Boolean = stay ?: (on != null || seg != null) }

/**
 * [key]: its rows' own names for the D-pad ("key:0", "key:1" …) – for a group that can turn up while the options are
 * open (RetroAchievements), so the rows after it keep theirs and the ring stays where it was.
 */
class SheetSection(val title: String?, val rows: List<SheetRow>, val key: String? = null)

class SheetPage(
    val title: String, val kind: String,
    /** Little labels under the title: text, a pill color (null = plain text), accent text. */
    val chips: List<Triple<String, Int?, Boolean>> = emptyList(),
    val art: ((Canvas, RectF) -> Unit)? = null,
    val quick: List<SheetQuick> = emptyList(),
    val sections: List<SheetSection> = emptyList(),
)

/**
 * The options of a game, app or folder (Y, or hold a tile): its picture and name on top, big buttons for
 * what you do most, then the rest in groups. Switches and choices change right there.
 * Sits on the look's own background (solid, no blur). D-pad / A / B, or touch.
 */
class ItemSheetView(ctx: Context) : TouchCanvasView(ctx) {
    private var build: (() -> SheetPage?)? = null
    private var sub: (() -> SheetPage?)? = null
    private var subFrom: String? = null
    private var subScroll = 0f
    val isOpen get() = visibility == VISIBLE
    private val back = BackdropDrawable().apply { wallpaper = false }
    private val card = RectF()
    private val r2 = RectF()
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = android.graphics.Path()
    private val picPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var downOut = false
    override val notFirst = emptySet<String>()

    init { visibility = GONE }

    fun show(page: () -> SheetPage?) {
        build = page
        sub = null
        scrollY = 0f
        ringOn("q:0")
        visibility = VISIBLE
        invalidate()
    }

    /** Called each time it closes (Now playing's achievements list: back to Now playing). The options card has none. */
    var onClosed: (() -> Unit)? = null

    fun close() {
        visibility = GONE
        build = null
        sub = null
        onClosed?.invoke()
    }

    /** A page inside (the emulator list): B comes back. */
    fun openSub(page: () -> SheetPage?) { subFrom = focusId; subScroll = glide.settled(scrollY); glide.stop(); sub = page; scrollY = 0f; ringOn(null); invalidate() }
    private fun closeSub() { glide.stop(); sub = null; scrollY = subScroll; ringOn(subFrom); invalidate() }
    /** Back from the page inside (an emulator was picked). */
    fun backFromSub() { if (sub != null) closeSub() }
    /** Another page inside instead of this one (B still comes back to where the first one was opened). */
    fun switchSub(page: () -> SheetPage?) { if (sub == null) { openSub(page); return }; sub = page; scrollY = 0f; ringOn(null); invalidate() }

    private val artListener: () -> Unit = { if (isOpen) invalidate() }
    /** Achievements came in (or a badge): shown if the options are open. */
    private val raListener: () -> Unit = { if (isOpen) invalidate() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Art.listeners.add(artListener); Ra.listeners.add(raListener) }
    override fun onDetachedFromWindow() { Art.listeners.remove(artListener); Ra.listeners.remove(raListener); super.onDetachedFromWindow() }
    val inSub get() = sub != null

    /** Every button while it's open. B / Back: back from a page inside, else close; Y closes. */
    fun key(keyCode: Int, first: Boolean): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { if (first) { if (sub != null) closeSub() else close(); Sounds.move() }; return true }
            KeyEvent.KEYCODE_BUTTON_Y -> { if (first) { close(); Sounds.move() }; return true }
        }
        handleKey(keyCode, first)
        invalidate()
        return true
    }

    private fun run(stay: Boolean, action: () -> Unit) {
        if (!stay) close()
        Sounds.ok()
        action()
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; downOut = !card.contains(e.x, e.y) }
            MotionEvent.ACTION_UP -> if (downOut && !card.contains(e.x, e.y) && abs(e.x - downX) < slop * 2 && abs(e.y - downY) < slop * 2) {
                close(); return true      // a tap outside the card closes it
            }
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(c: Canvas) {
        btns.clear()
        val page = (sub ?: build)?.invoke()
        if (page == null) { close(); return }
        val w = width.toFloat()
        val h = height.toFloat()
        val s = h / 1080f
        back.setBounds(0, 0, width, height)
        back.draw(c)

        // Sizes (a 1080-tall screen; scaled to this one)
        val pad = 40 * s
        val artS = 150 * s
        val headH = 34 * s + artS + 24 * s
        val quickH = if (page.quick.isEmpty()) 0f else 150 * s + 24 * s
        val footH = 84 * s
        val rowH = 100 * s
        var content = 0f
        for (sec in page.sections) content += (if (sec.title != null) 51 * s else 26 * s) + sec.rows.size * rowH
        content += 16 * s
        val cw = min(w - 60 * s, 1140 * s)
        val listH = min(content, h - 50 * s - headH - quickH - footH)
        val ch = headH + quickH + listH + footH
        card.set((w - cw) / 2, (h - ch) / 2, (w + cw) / 2, (h + ch) / 2)
        val rad = 48 * s
        SheetStyle.card(c, card, rad, p)

        // Header: picture, kind, name, little labels (a light tint of the accent behind it, on the solid card)
        val rr = SheetStyle.radius(rad)
        r2.set(card.left, card.top, card.right, card.top + headH)
        c.save()
        c.clipRect(r2)
        tint.shader = LinearGradient(card.left, card.top, card.left + cw * 0.7f, card.top + headH,
            SheetStyle.tint(st.accent, 0.17f), Palette.card(), Shader.TileMode.CLAMP)
        c.drawRoundRect(card.left + 2f, card.top + 2f, card.right - 2f, card.top + headH + rr, rr, rr, tint)
        tint.shader = null
        c.restore()
        val ax = card.left + pad
        val ay = card.top + 34 * s
        r2.set(ax, ay, ax + artS, ay + artS)
        page.art?.let { draw ->
            c.save()
            c.clipRect(r2)
            draw(c, RectF(r2))
            c.restore()
        }
        val tx = r2.right + 32 * s
        val tw = card.right - pad - tx
        text.typeface = SheetStyle.face(2)
        text.color = st.accent
        text.textSize = 25 * s
        Ui.textLeft(c, Ui.ellipsize(page.kind.uppercase(), text, tw), tx, ay + 22 * s, text)
        text.color = Palette.text()
        text.textSize = 54 * s
        Ui.textLeft(c, Ui.ellipsize(SheetStyle.label(page.title), text, tw), tx, ay + 74 * s, text)
        var cx = tx
        val cy = ay + 128 * s
        for ((label, color, accent) in page.chips) {
            small.typeface = SheetStyle.face(if (color != null) 2 else 1)
            small.textSize = if (color != null) 25 * s else 28 * s
            val l = SheetStyle.label(label)
            val lw = small.measureText(l)
            if (color != null) {
                val pw = lw + 36 * s
                if (cx + pw > card.right - pad) break
                p.color = color
                val pr = if (SheetStyle.board) 8 * s else 22 * s
                c.drawRoundRect(cx, cy - 22 * s, cx + pw, cy + 22 * s, pr, pr, p)
                small.color = 0xFFFFFFFF.toInt()
                Ui.textCentered(c, l, cx + pw / 2, cy, small)
                cx += pw + 16 * s
            } else {
                val shown = Ui.ellipsize(l, small, card.right - pad - cx)
                small.color = if (accent) st.accent else Palette.subText()
                Ui.textLeft(c, shown, cx, cy, small)
                cx += small.measureText(shown) + 22 * s
                if (cx > card.right - pad) break
            }
        }

        // Big buttons
        var y = card.top + headH
        if (page.quick.isNotEmpty()) {
            val n = page.quick.size
            val gap = 18 * s
            val bw = (cw - pad * 2 - gap * (n - 1)) / n
            val qr = SheetStyle.radius(32 * s)
            for ((i, q) in page.quick.withIndex()) {
                val x = card.left + pad + i * (bw + gap)
                rect.set(x, y + 4 * s, x + bw, y + 4 * s + 150 * s)
                val id = "q:$i"
                p.color = when {
                    q.primary -> st.accent
                    q.on -> SheetStyle.tint(st.accent)
                    else -> SheetStyle.soft()
                }
                if (id == pressed) p.color = SheetStyle.mix(p.color, Palette.text(), 0.12f)
                c.drawRoundRect(rect, qr, qr, p)
                button(id, rect, radius = qr) { run(q.stay, q.action) }
                val ink = when { q.primary -> Palette.onAccent(); q.on -> st.accent; else -> Palette.text() }
                Icons.draw(c, q.icon, rect.centerX(), rect.top + 58 * s, 54 * s, ink)
                text.typeface = SheetStyle.face(2)
                text.color = ink
                text.textSize = 29 * s
                Ui.textCentered(c, Ui.ellipsize(SheetStyle.label(q.label), text, bw - 16 * s), rect.centerX(), rect.top + 116 * s, text)
            }
            y += quickH
        }

        // The rest, in groups (scrolls when long)
        scrollArea.set(card.left, y, card.right, y + listH)
        scrollMax = max(0f, content - listH)
        scrollY = scrollY.coerceIn(0f, scrollMax)
        c.save()
        c.clipRect(scrollArea)
        var ry = y - scrollY
        val left = card.left + 26 * s
        val right = card.right - 26 * s
        var n = 0
        for (sec in page.sections) {
            if (sec.title != null) {
                small.typeface = SheetStyle.face(2)
                small.textSize = 23 * s
                small.color = Palette.subText()
                small.letterSpacing = 0.14f
                Ui.textLeft(c, sec.title, left + 18 * s, ry + 30 * s, small)
                small.letterSpacing = 0f
                ry += 51 * s
            } else {
                p.color = SheetStyle.mix(Palette.card(), Palette.text(), 0.11f)
                c.drawRect(left + 18 * s, ry + 12 * s, right - 18 * s, ry + 14 * s, p)
                ry += 26 * s
            }
            for ((j, row) in sec.rows.withIndex()) {
                drawRow(c, row, sec.key?.let { "$it:$j" } ?: "r:${n++}", left, ry, right, rowH, s)
                ry += rowH
            }
        }
        c.restore()

        // Key hints
        val fy = card.bottom - footH / 2
        p.color = SheetStyle.mix(Palette.card(), Palette.text(), 0.11f)
        c.drawRect(card.left + rr * 0.5f, card.bottom - footH, card.right - rr * 0.5f, card.bottom - footH + 2 * s, p)
        val hints = if (sub != null) listOf("A" to "Choose", "B" to "Back") else listOf("✥" to "Choose", "A" to "Select", "B" to "Close")
        SheetStyle.hints(c, hints, card.centerX() + SheetStyle.hintsWidth(hints, 26 * s, small) / 2, fy, 26 * s, small, p)
        drawFocus(c)
    }

    private fun drawRow(c: Canvas, row: SheetRow, id: String, left: Float, top: Float, right: Float, rh: Float, s: Float) {
        rect.set(left, top, right, top + rh)
        val rad = SheetStyle.radius(28 * s)
        val red = 0xFFE5484D.toInt()
        val off = rect.bottom < scrollArea.top || rect.top > scrollArea.bottom
        if (!off && id == pressed) { p.color = SheetStyle.soft(); c.drawRoundRect(rect, rad, rad, p) }
        // the choices side by side are buttons of their own; any other row is one button
        if (row.seg == null) row.action?.let { a -> button(id, rect, scrollArea, rad) { run(row.stay, a) } }
        val cy = rect.centerY()
        val icS = 66 * s
        r2.set(rect.left + 20 * s, cy - icS / 2, rect.left + 20 * s + icS, cy + icS / 2)
        if (!off) {
            p.color = if (row.red) SheetStyle.tint(red, 0.14f) else SheetStyle.soft()
            val ir = SheetStyle.radius(20 * s)
            val bmp = row.pic?.invoke()
            if (bmp != null) {
                // A picture in the icon's place, in the icon's shape
                c.save()
                clip.reset()
                if (SheetStyle.kawaii) clip.addCircle(r2.centerX(), r2.centerY(), icS / 2, android.graphics.Path.Direction.CW)
                else clip.addRoundRect(r2, ir, ir, android.graphics.Path.Direction.CW)
                c.clipPath(clip)
                c.drawBitmap(bmp, null, r2, picPaint)
                c.restore()
            } else {
                if (SheetStyle.kawaii) c.drawCircle(r2.centerX(), r2.centerY(), icS / 2, p) else c.drawRoundRect(r2, ir, ir, p)
                Icons.draw(c, row.icon, r2.centerX(), r2.centerY(), 38 * s, if (row.red) red else SheetStyle.ink())
            }
        }
        val lx = r2.right + 24 * s
        var r = rect.right - 20 * s
        when {
            row.on != null -> { if (!off) r = SheetStyle.switch(c, r, cy, 58 * s, row.on, p) - 20 * s }
            row.seg != null -> r = segments(c, row, id, r, cy, s, off) - 20 * s
            else -> {
                if (row.nav) { if (!off) Icons.draw(c, "chev", r - 18 * s, cy, 36 * s, Palette.subText()); r -= 44 * s }
                row.value?.let { v ->
                    small.typeface = SheetStyle.face(1)
                    small.textSize = 30 * s
                    val shown = Ui.ellipsize(v, small, (rect.width()) * 0.4f)
                    val vw = small.measureText(shown)
                    if (!off) { small.color = row.valueColor ?: Palette.subText(); Ui.textLeft(c, shown, r - vw, cy, small) }
                    r -= vw + 20 * s
                }
            }
        }
        if (off) return
        text.typeface = SheetStyle.face(1)
        text.textSize = 35 * s
        text.color = if (row.red) red else Palette.text()
        val lw = max(10f, r - lx)
        if (row.desc.isNullOrEmpty()) {
            Ui.textLeft(c, Ui.ellipsize(SheetStyle.label(row.label), text, lw), lx, cy, text)
        } else {
            // Two lines: the label, and the line under it
            text.textSize = 33 * s
            Ui.textLeft(c, Ui.ellipsize(SheetStyle.label(row.label), text, lw), lx, cy - 17 * s, text)
            small.typeface = SheetStyle.face(0)
            small.textSize = 25 * s
            small.color = Palette.subText()
            Ui.textLeft(c, Ui.ellipsize(row.desc, small, lw), lx, cy + 21 * s, small)
        }
    }

    /** Two or three choices side by side, ending at [right]; each one is a button. Returns their left edge. */
    private fun segments(c: Canvas, row: SheetRow, id: String, right: Float, cy: Float, s: Float, off: Boolean): Float {
        val labels = row.seg ?: return right
        small.typeface = SheetStyle.face(2)
        small.textSize = 27 * s
        val padX = 22 * s
        val ws = labels.map { small.measureText(SheetStyle.label(it)) + padX * 2 }
        val inner = 5 * s
        val total = ws.sum() + inner * 2 + 4 * s * (labels.size - 1)
        val h = 64 * s
        val gr = if (SheetStyle.board) 10 * s else h / 2
        r2.set(right - total, cy - h / 2, right, cy + h / 2)
        if (!off) { p.color = SheetStyle.soft(); c.drawRoundRect(r2, gr, gr, p) }
        var x = r2.left + inner
        for ((j, label) in labels.withIndex()) {
            val b = RectF(x, r2.top + inner, x + ws[j], r2.bottom - inner)
            val on = j == row.segAt
            val sid = "$id:s$j"
            if (!off) {
                if (on || sid == pressed) {
                    p.color = if (on && SheetStyle.board) st.accent else if (on) Palette.card() else SheetStyle.mix(Palette.card(), Palette.text(), 0.12f)
                    c.drawRoundRect(b, gr - inner, gr - inner, p)
                }
                small.color = when { on && SheetStyle.board -> 0xFF111111.toInt(); on -> Palette.text(); else -> Palette.subText() }
                Ui.textCentered(c, SheetStyle.label(label), b.centerX(), b.centerY(), small)
            }
            button(sid, b, scrollArea, gr - inner) { if (j != row.segAt) run(true) { row.onSeg?.invoke(j) } }
            x += ws[j] + 4 * s
        }
        return r2.left
    }
}

/** What goes in the options of a game, app or folder. */
object ItemSheets {
    private val st = LauncherState

    /** The bottom screen is there: asked at most once a second (the card is built again every time it's drawn). */
    private var screensAt = 0L
    private var screensTwo = false
    private fun twoScreens(ctx: Context): Boolean {
        val t = android.os.SystemClock.uptimeMillis()
        if (screensAt == 0L || t - screensAt >= 1000L) { screensTwo = Launch.secondaryDisplay(ctx) != null; screensAt = t }
        return screensTwo
    }

    private fun head(ctx: Context, item: Item): Triple<String, List<Triple<String, Int?, Boolean>>, (Canvas, RectF) -> Unit> = when (item) {
        is GameItem -> {
            val g = item.game
            val sys = item.system
            val chips = ArrayList<Triple<String, Int?, Boolean>>()
            if (g.isApp) chips += Triple(g.appKind, 0xFF5C6370.toInt(), false)
            else sys?.let { chips += Triple(it.short, it.color, false) }
            val total = PlayTime.total(item.key)
            val last = PlayTime.last(item.key)
            chips += Triple(if (total > 0) "Played " + PlayTime.inText(total) + (if (last > 0) " · " + PlayTime.lastText(last) else "") else "Not played yet", null, false)
            if (st.isFavorite(item)) chips += Triple("★ Favorite", null, true)
            Triple(if (g.isApp) (if (g.appKind == "PC") "Windows game" else "Android game") else sys?.name ?: "Game", chips,
                { c: Canvas, r: RectF -> TileDraw.game(c, g, r, r.width() * 0.2f, badge = false, title = false) })
        }
        is FolderItem -> Triple("Folder · ${item.count} game" + (if (item.count == 1) "" else "s"),
            listOf(Triple(item.sys.short, item.sys.color, false)),
            { c: Canvas, r: RectF -> TileDraw.folder(c, item, r, r.width() * 0.2f, label = false) })
        is AppItem -> {
            val chips = ArrayList<Triple<String, Int?, Boolean>>()
            chips += Triple("App", 0xFF5C6370.toInt(), false)
            if (st.isDocked(item.app)) chips += Triple("In the dock", null, false)
            if (st.isFavorite(item)) chips += Triple("★ Favorite", null, true)
            Triple("Android app", chips, { c: Canvas, r: RectF ->
                val pp = Ui.paint()
                pp.color = SheetStyle.soft()
                c.drawRoundRect(r, r.width() * 0.22f, r.width() * 0.22f, pp)
                item.app.icon?.let { bmp ->
                    val ins = r.width() * 0.16f
                    c.drawBitmap(bmp, null, RectF(r.left + ins, r.top + ins, r.right - ins, r.bottom - ins), pp)
                }
            })
        }
    }

    /** The options of [item] (Y, or hold a tile). */
    fun page(ctx: Context, item: Item): SheetPage {
        val (kind, chips, art) = head(ctx, item)
        val quick = ArrayList<SheetQuick>()
        val secs = ArrayList<SheetSection>()
        val toBottom = item is AppItem && Launch.opensOnBottom(ctx, item.app, twoScreens(ctx))
        quick += SheetQuick("play", if (item is GameItem) "Launch" else "Open", primary = true) { st.play(ctx, item) }
        if (item !is FolderItem) {
            val fav = st.isFavorite(item)
            quick += SheetQuick(if (fav) "starF" else "star", "Favorite", on = fav, stay = true) { st.toggleFavorite(item) }
        }
        // Move / Edit layout: the same rules as before (Free style: both; Scroll / Pages: Move in My order, Edit layout)
        // (Only the selected tile can be moved: not this one once it left the list, like a game taken out of Favorites here)
        val here = st.selectedItem()?.key == item.key
        val move: (() -> Unit)? = if (here && (FreeGrid.canEdit() || st.canMove())) ({ st.startMoving() }) else null
        val edit: (() -> Unit)? = if (FreeGrid.canEdit() || FreeGrid.flowAllowed()) ({ FreeGrid.startEditing() }) else null
        when (item) {
            is GameItem -> {
                val g = item.game
                move?.let { quick += SheetQuick("move", "Move", action = it) }
                edit?.let { quick += SheetQuick("grid", "Edit layout", action = it) }
                // Your achievements: only signed in to RetroAchievements, and only for a game that has them
                RaSheets.section(ctx, item)?.let { secs += it }
                secs += SheetSection("PICTURES", listOf(
                    SheetRow("image", "Box art, background & logo", nav = true) { Picker.open(ctx, g) },
                    SheetRow("frame", "Move the top picture", nav = true) {
                        val none = !g.isApp && ArtKind.entries.none { it != ArtKind.LOGO && Art.has(g, it) } && !Art.hasLocal(g)
                        if (none) Notes.show(ctx, "No picture to move yet: choose its box art first")
                        else if (ctx is MainActivity && PreviewView.shown == null)
                            Notes.show(ctx, "The top screen shows your games now. Do this when they're on the bottom screen", long = true)
                        else Framing.start(g)
                    },
                ) + listOfNotNull(
                    // Only when it changes something (a framed top style, and both pictures)
                    if (!Framing.boxChoiceUseful(g)) null
                    else SheetRow("swap", "Top picture", seg = listOf("Background", "Box art"), segAt = if (Framing.usesBox(g)) 1 else 0,
                        onSeg = { Framing.setUsesBox(g, it == 1) }),
                ))
                val rows = ArrayList<SheetRow>()
                // Your own name (Twin only: the file stays as it is), and the way back to the file's / app's name
                rows += SheetRow("text", "Change name", nav = true) { rename(ctx, g) }
                if (st.isRenamed(g)) {
                    rows += SheetRow("refresh", if (g.isApp) "Use the app's name" else "Use the file's name", value = g.fileTitle) {
                        st.setGameName(g, "")
                    }
                }
                val sys = item.system
                if (!g.isApp && sys != null) {
                    // This game only (the others of its system keep theirs: change those in Settings → Emulators)
                    val own = st.ownEmu(g, sys)
                    rows += SheetRow("pad", "Emulator", value = own?.let { it.name + " · this game" } ?: st.emuFor(sys)?.name ?: "none installed",
                        nav = true, stay = true) {
                        Menus.sheet?.openSub { gameEmuPage(ctx, item, g, sys) }
                    }
                }
                sys?.let { s ->
                    val grouped = st.isGrouped(s.id)
                    rows += SheetRow("folder", "All ${s.short} games in a folder", on = grouped) { st.setGrouped(s.id, !grouped, (item as? GameItem)?.game) }
                }
                // Its own Now playing screen (two screens: it's changed down here), or the default
                if (NowPlayingEditView.current != null) {
                    rows += SheetRow("play", "Now playing screen", value = if (NowPlaying.hasOwn(g)) "Its own" else "Default", nav = true) {
                        NowPlaying.openEditor(ctx, g)
                    }
                }
                if (g.isApp) {
                    val app = st.appFor(g)
                    app?.let { a -> rows += SheetRow("info", "App info", nav = true) { Launch.appInfo(ctx, a) } }
                    rows += SheetRow("x", "Remove from game list", red = true) { st.removeGameApp(g.appKey) }
                    if (app?.shortcut != null) rows += SheetRow("trash", "Remove shortcut", red = true) { Menus.removeShortcut(ctx, app) }
                }
                secs += SheetSection("GAME", rows)
                if (!g.isApp) secs += SheetSection(null, listOf(SheetRow("hide", "Hide this game", red = true) { st.hide(item) }))
            }
            is FolderItem -> {
                val sys = item.sys
                move?.let { quick += SheetQuick("move", "Move", action = it) }
                edit?.let { quick += SheetQuick("grid", "Edit layout", action = it) }
                val rows = ArrayList<SheetRow>()
                rows += SheetRow("image", "Change icon", nav = true) { Menus.folderIcon(ctx, sys) }
                rows += SheetRow("wall", "Top screen background", nav = true) { Menus.background(ctx, item) }
                if (sys.emus.isNotEmpty() && item.needsEmu) rows += SheetRow("pad", "Emulator", value = st.emuFor(sys)?.name ?: "none installed", nav = true, stay = true) {
                    Menus.sheet?.openSub { emuPage(ctx, item, sys) }
                }
                // Off: the games come out of the folder (and this folder is gone, so the options close)
                rows += SheetRow("folder", "All ${sys.short} games in a folder", on = true, stay = false) { st.setGrouped(sys.id, false) }
                secs += SheetSection("FOLDER", rows)
            }
            is AppItem -> {
                val app = item.app
                val docked = st.isDocked(app)
                quick += SheetQuick("pin", if (docked) "In the dock" else "Pin to dock", on = docked, stay = true) {
                    if (!st.toggleDock(app)) Notes.show(ctx, "The dock is full")
                }
                if (twoScreens(ctx)) {
                    // The other screen than where "Open" goes
                    quick += if (toBottom) SheetQuick("top", "Top screen") { Launch.appOnTop(ctx, app) }
                             else SheetQuick("bottom", "Bottom screen") { Launch.appOnBottom(ctx, app) }
                }
                val inGames = st.isGameApp(app)
                secs += SheetSection("APP", listOf(
                    SheetRow("pad", "In the game list", on = inGames) {
                        if (inGames) st.removeGameApp(app.key)
                        else {
                            st.addGameApp(app)
                            Notes.show(ctx, "Added to your games – press Y on it there for box art", long = true)
                        }
                    },
                    SheetRow("wall", "Top screen background", nav = true) { Menus.background(ctx, item) },
                    SheetRow("info", "App info", nav = true) { Launch.appInfo(ctx, app) },
                ))
                val lay = ArrayList<SheetRow>()
                move?.let { lay += SheetRow("move", "Move", action = it) }
                edit?.let { lay += SheetRow("grid", "Edit layout", action = it) }
                if (lay.isNotEmpty()) secs += SheetSection("LAYOUT", lay)
                val last = ArrayList<SheetRow>()
                if (app.shortcut != null) last += SheetRow("trash", "Remove shortcut", red = true) { Menus.removeShortcut(ctx, app) }
                if (st.tab?.isApps == true && st.isAppShown(app)) last += SheetRow("hide", "Hide from •••", red = true) {
                    st.setAppShown(app, false)
                    Notes.show(ctx, "Hidden. Show it again: Settings → Home & system → Choose which apps show", long = true)
                }
                if (last.isNotEmpty()) secs += SheetSection(null, last)
            }
        }
        return SheetPage(item.title, kind, chips, art, quick, secs)
    }

    /** A text box with the game's name: Save shows your name everywhere in Twin; empty = the file's (app's) name again. */
    private fun rename(ctx: Context, g: Game) {
        val from = if (g.isApp) "the app" else "the file"
        Picker.textDialog(ctx, "Game name", g.title, "Save",
            message = "Only Twin shows this name ($from isn't changed).\n" +
                "Name from $from: ${g.fileTitle}\nLeave it empty to use that name again.") { st.setGameName(g, it) }
    }

    /** Inside the options: the emulators for [sys] (✓ = in use). */
    private fun emuPage(ctx: Context, item: Item, sys: GameSystem): SheetPage {
        val (kind, chips, art) = head(ctx, item)
        val cur = st.emuFor(sys)
        val found = st.installedEmus(sys)
        val rows = ArrayList<SheetRow>()
        for (e in found) {
            val use = e.id == cur?.id
            rows += SheetRow(if (use) "check" else "pad", e.name + if (e.custom) "  (your pick)" else "", value = if (use) "In use" else null, stay = true) {
                st.setEmu(sys, e)
                Menus.sheet?.let { it.post { it.backFromSub() } }
            }
        }
        rows += SheetRow("apps", "Other app…", value = "any installed app", nav = true) { Menus.otherApp(ctx, sys) }
        rows += SheetRow("android", "Find emulators in Play Store", nav = true) { Launch.storeSearch(ctx, "${sys.name} emulator") }
        val title = if (found.isEmpty()) "NO ${sys.short.uppercase()} EMULATOR FOUND – PICK YOURS" else "${sys.name.uppercase()} EMULATOR"
        return SheetPage(item.title, kind, chips, art, emptyList(), listOf(SheetSection(title, rows)))
    }

    /** Inside one game's options: the emulator for this game only (✓ = in use). Its system's other games keep theirs. */
    private fun gameEmuPage(ctx: Context, item: Item, g: Game, sys: GameSystem): SheetPage {
        val (kind, chips, art) = head(ctx, item)
        val own = st.ownEmu(g, sys)
        val found = st.installedEmus(sys).let { list -> if (own != null && list.none { it.id == own.id }) listOf(own) + list else list }
        val rows = ArrayList<SheetRow>()
        fun back() = Menus.sheet?.let { it.post { it.backFromSub() } }
        // Like the other games of its system
        val same = st.emuFor(sys)?.name?.let { ": $it" } ?: ""
        rows += SheetRow(if (own == null) "check" else "pad", "Same as other ${sys.short} games$same", value = if (own == null) "In use" else null,
            stay = true) { st.setGameEmu(g, null); back() }
        for (e in found) {
            val use = own != null && e.id == own.id
            rows += SheetRow(if (use) "check" else "pad", e.name + if (e.custom) "  (your pick)" else "", value = if (use) "In use" else null, stay = true) {
                st.setGameEmu(g, e)
                back()
            }
        }
        rows += SheetRow("apps", "Other app…", value = "any installed app", nav = true) { Menus.otherApp(ctx, sys, g) }
        rows += SheetRow("android", "Find emulators in Play Store", nav = true) { Launch.storeSearch(ctx, "${sys.name} emulator") }
        // Every game of its system (what this row did before, now said so): the system's own page
        if (found.isNotEmpty()) rows += SheetRow("folder", "Change it for all ${sys.short} games", value = st.emuFor(sys)?.name, nav = true, stay = true) {
            Menus.sheet?.switchSub { emuPage(ctx, item, sys) }
        }
        val title = if (found.isEmpty()) "NO ${sys.short.uppercase()} EMULATOR FOUND – PICK YOURS" else "EMULATOR FOR THIS GAME"
        return SheetPage(item.title, kind, chips, art, emptyList(), listOf(SheetSection(title, rows)))
    }
}
