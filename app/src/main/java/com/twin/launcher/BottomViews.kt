package com.twin.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Simple tap targets drawn on a Canvas, shared by the bottom-screen views. */
abstract class TouchCanvasView(ctx: Context) : View(ctx), LauncherState.Listener {
    companion object {
        /**
         * Where L1 / R1 goes from the button [from]: of the buttons [all] (the [usable] ones), the one about [page]
         * further that way ([dir] 1 down, -1 up) and nearest in line with it. Its index, or -1 (none that way).
         */
        internal fun pageTarget(from: RectF, all: List<RectF>, usable: List<Boolean>, dir: Int, page: Float): Int {
            val ty = from.centerY() + dir * page
            var best = -1
            var bestScore = Float.MAX_VALUE
            for ((i, r) in all.withIndex()) {
                if (!usable[i] || r.isEmpty || (r.centerY() - from.centerY()) * dir <= 1f) continue
                val score = abs(r.centerY() - ty) * 4f + abs(r.centerX() - from.centerX())
                if (score < bestScore) { best = i; bestScore = score }
            }
            return best
        }

        /**
         * How far the controller ring reaches outside its button, at most (see [drawFocus]). A list's first row starts
         * this far below the top of its [scrollArea], and the ring's button is scrolled this far in: the ring is never cut.
         */
        const val RING_ROOM = 14f
    }

    /**
     * [rect] = touchable (visible) part, [full] = whole button, [radius] = its corner roundness,
     * [clip] = the scrolling area it lives in. The controller ring copies the button's own shape.
     */
    protected class Btn(val id: String, val rect: RectF, val full: RectF, val radius: Float, val clip: RectF?, val action: () -> Unit)

    /** Corner radius of the last card drawn (a button is always registered right after its card). */
    private var lastRadius = 0f

    protected val st = LauncherState
    protected val btns = ArrayList<Btn>()
    protected var pressed: String? = null
    protected val p = Ui.paint()
    protected val shadow = Ui.paint()
    protected val text = Ui.textPaint(bold = true)
    protected val small = Ui.textPaint(bold = false)
    protected val rect = RectF()

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var downScroll = 0f
    private var dragging = false
    /** Vertical scrolling (for long lists). */
    protected val scrollArea = RectF()
    protected var scrollY = 0f
    protected var scrollMax = 0f
    protected val glide = Glide(this)

    override fun computeScroll() { glide.next(scrollY)?.let { scrollY = it.coerceIn(0f, scrollMax) } }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); st.addListener(this) }
    override fun onDetachedFromWindow() { st.removeListener(this); super.onDetachedFromWindow() }
    override fun onItemsChanged() = invalidate()
    override fun onSelectionChanged() = invalidate()
    override fun onStyleChanged() = invalidate()

    // ---- controller focus (D-pad moves between buttons, A presses) ----
    protected var focusId: String? = null
    private var showFocus = false
    /** Show the controller ring now, on [id] (null = the first button). */
    protected fun ringOn(id: String?) { showFocus = true; focusId = id }

    /** Buttons the ring should not start on (e.g. Done / Back in a header). */
    protected open val notFirst: Set<String> = emptySet()
    /**
     * A small button in the corner of a bigger one (a picture's ✕, which removes it at once): the D-pad never lands
     * on it on its way from somewhere else, see [nextInDirection].
     */
    protected open fun inCorner(id: String) = false
    /** The controller ring moved to [id] (or appeared there). */
    protected open fun focusMoved(id: String?) {}
    private fun firstBtn() = btns.firstOrNull { it.id !in notFirst } ?: btns.firstOrNull()
    private val ring = Ui.paint(android.graphics.Paint.Style.STROKE)
    /** Where the ring was drawn last. */
    protected val ringAt = RectF()

    /** The row the ring was on is gone (✕ on a folder …): the row you can see nearest to where it was. */
    private fun nearRing(): Btn? = btns
        .filter { it.clip != null && it.id !in notFirst && it.rect.height() >= it.full.height() * 0.5f }
        .minByOrNull { abs(it.full.centerY() - ringAt.centerY()) + abs(it.full.centerX() - ringAt.centerX()) * 0.25f }

    /** The button you tapped last (null once you scrolled on). */
    protected var tapped: String? = null
    /** The button the list keeps still at (the ring's, or the one you tapped), and how far down the list it was. */
    protected var hold: Pair<String, Float>? = null

    /** Rows came or went above it (a new folder is in the list …): the list moves along, so it stays where you saw it. */
    private fun holdStill() {
        val b = (if (showFocus) focusId else tapped)?.let { id -> btns.firstOrNull { it.id == id && it.clip != null } }
        val was = hold
        hold = b?.let { it.id to it.full.top + scrollY }
        if (b == null || was?.first != b.id) return
        val by = b.full.top + scrollY - was.second
        if (abs(by) < 1f || dragging) return
        val to = (glide.settled(scrollY) + by).coerceIn(0f, scrollMax)
        glide.stop()
        if (to != scrollY) { scrollY = to; postInvalidateOnAnimation() }
    }

    /** Draw the focus ring; call at the end of onDraw. */
    protected fun drawFocus(c: Canvas) {
        holdStill()
        if (!showFocus) return
        val b = btns.firstOrNull { it.id == focusId } ?: (if (focusId != null) nearRing() else null) ?: firstBtn() ?: return
        focusId = b.id
        ringAt.set(b.full)
        // Same shape as the button, just outside its edge (never covering it)
        val sw = (min(b.full.height(), b.full.width()) * 0.06f).coerceIn(3f, 8f)
        val o = sw / 2 + 3f
        val r = RectF(b.full.left - o, b.full.top - o, b.full.right + o, b.full.bottom + o)
        val radius = (b.radius + o).coerceAtMost(min(r.width(), r.height()) / 2)
        c.save()
        b.clip?.let { c.clipRect(it) }
        // A thin dark line between the button and the ring, so the ring also shows around a button
        // in the same color (the blue Done)
        val gapR = RectF(b.full.left - 1.5f, b.full.top - 1.5f, b.full.right + 1.5f, b.full.bottom + 1.5f)
        ring.color = 0x99000000.toInt()
        ring.strokeWidth = 3f
        c.drawRoundRect(gapR, b.radius + 1.5f, b.radius + 1.5f, ring)
        ring.color = st.accent
        ring.strokeWidth = sw
        c.drawRoundRect(r, radius, radius, ring)
        c.restore()
    }

    /** Controller: move focus to the nearest button in that direction, or press it. */
    fun handleKey(keyCode: Int, first: Boolean): Boolean {
        val dir = when (keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -1 to 0
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 1 to 0
            android.view.KeyEvent.KEYCODE_DPAD_UP -> 0 to -1
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> 0 to 1
            else -> null
        }
        if (dir != null) {
            val cur = btns.firstOrNull { it.id == focusId }
            if (!showFocus || cur == null) {
                showRing(cur)
            } else {
                nextInDirection(cur, dir.first, dir.second)?.let { focusId = it.id; Sounds.move(); keepVisible(it); focusMoved(it.id) }
            }
            invalidate()
            return true
        }
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_BUTTON_A, android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> {
                val cur = btns.firstOrNull { it.id == focusId }
                // No ring on the screen (you touched it since): A shows it first, it never presses something you can't see
                if (!showFocus || cur == null) { if (first) showRing(cur); invalidate(); return true }
                val repeatable = cur.id.endsWith(":minus") || cur.id.endsWith(":plus")
                if (first || repeatable) cur.action()
                invalidate()
                return true
            }
            android.view.KeyEvent.KEYCODE_BUTTON_L1, android.view.KeyEvent.KEYCODE_BUTTON_R1 ->
                return pageJump(if (keyCode == android.view.KeyEvent.KEYCODE_BUTTON_R1) 1 else -1)
        }
        return false
    }

    /**
     * The ring comes back: on [cur], where it was, if that's still on the screen. If you scrolled away from it with a
     * finger: on the first row you can see now. (None yet: the first button.)
     */
    private fun showRing(cur: Btn?) {
        showFocus = true
        val seen = cur != null && (cur.clip == null || cur.rect.height() >= cur.full.height() * 0.5f)
        val b = if (seen) cur
            else (if (cur != null) btns.firstOrNull { it.clip != null && it.id !in notFirst && it.rect.height() >= it.full.height() * 0.9f } else null)
                ?: firstBtn() ?: return
        focusId = b.id
        keepVisible(b)
        focusMoved(b.id)
    }

    /**
     * L1 / R1 in a long list: the ring jumps about a screenful up or down, to the button there nearest the one it's
     * on (the list scrolls with it). Not in a list that fits on the screen (nothing to jump over).
     */
    private fun pageJump(dir: Int): Boolean {
        if (scrollMax <= 0f) return false
        val cur = btns.firstOrNull { it.id == focusId }
        if (!showFocus || cur == null) {         // like the D-pad: the first press shows the ring
            showRing(cur)
            invalidate()
            return true
        }
        // Only what scrolls (a list's rows), never a header's buttons
        val i = pageTarget(cur.full, btns.map { it.full }, btns.map { it !== cur && it.clip != null && it.id !in notFirst },
            dir, scrollArea.height() * 0.85f)
        val b = btns.getOrNull(i) ?: return true    // already at the end
        focusId = b.id
        Sounds.move()
        keepVisible(b)
        focusMoved(b.id)
        invalidate()
        return true
    }

    /**
     * The button the D-pad goes to from [cur]. Like Android's own focus search: a button straight
     * in line (sharing some width when going up/down, some height when going left/right) wins over
     * one off to the side, and the nearest edge counts, not the middle. So Down from "Done" goes to
     * the first row under it, not to a small button far down that happens to sit at the same x.
     * Left / Right only move to something beside the button (a row's − + or ✕), else nothing happens.
     * A button in another one's corner ([inCorner]) is only reached from that one, with Left / Right.
     * Up / Down goes through all of a scrolling list first, also past a row that's only text, and then out of it (to the
     * header). From outside it, only to the rows you can see, not to one scrolled away behind the header.
     */
    private fun nextInDirection(cur: Btn, dx: Int, dy: Int): Btn? {
        val a = cur.full
        val vertical = dy != 0
        var best: Btn? = null
        var bestScore = Float.MAX_VALUE
        var bestInLine = false
        var bestInList = false
        for (b in btns) {
            if (b === cur || b.full.isEmpty) continue
            if (cur.clip == null && b.clip != null && b.rect.isEmpty) continue
            if (inCorner(b.id) && (vertical || !a.contains(b.full))) continue
            val r = b.full
            val along = (r.centerX() - a.centerX()) * dx + (r.centerY() - a.centerY()) * dy
            if (along <= 1f) continue
            // gap between the facing edges (0 if they overlap)
            val gap = max(0f, when {
                dy > 0 -> r.top - a.bottom
                dy < 0 -> a.top - r.bottom
                dx > 0 -> r.left - a.right
                else -> a.left - r.right
            })
            val inLine = if (vertical) min(r.right, a.right) - max(r.left, a.left) > 0f
                         else min(r.bottom, a.bottom) - max(r.top, a.top) > 0f
            if (!vertical && !inLine) continue    // Left / Right only to something beside it, never up or down
            val side = if (vertical) abs(r.centerX() - a.centerX()) else abs(r.centerY() - a.centerY())
            val score = gap * 8f + along + side * (if (inLine) 0.5f else 2.5f)
            val inList = vertical && cur.clip != null && b.clip != null
            val better = when {
                inList != bestInList -> inList
                inLine != bestInLine -> inLine
                else -> score < bestScore
            }
            if (better) { best = b; bestScore = score; bestInLine = inLine; bestInList = inList }
        }
        return best
    }

    /**
     * Scrolls so [b] and the ring round it are in sight. (A button that doesn't scroll, like Close: nothing to do.) On the
     * list's first or last button it goes all the way, so what's only written above or below it shows too.
     */
    private fun keepVisible(b: Btn) {
        if (scrollMax <= 0f || b.clip == null) return
        if (glide.flicked) glide.stop()
        // Seen from where the list will be when it stops
        val at = glide.settled(scrollY)
        val top = b.full.top + scrollY - at
        val bottom = b.full.bottom + scrollY - at
        val more = max(b.full.height() * 0.3f, RING_ROOM)
        val list = btns.filter { it.clip != null }
        val to = when {
            bottom + at + RING_ROOM <= scrollArea.bottom && list.none { it.full.bottom <= b.full.top + 1f } -> 0f
            top + at - scrollMax - RING_ROOM >= scrollArea.top && list.none { it.full.top >= b.full.bottom - 1f } -> scrollMax
            top - RING_ROOM < scrollArea.top -> {
                val up = at - (scrollArea.top - top) - more
                // (nearly at the top: all the way, so the first label isn't left half cut)
                if (up < b.full.height() * 0.6f) 0f else up.coerceAtMost(scrollMax)
            }
            bottom + RING_ROOM > scrollArea.bottom -> (at + (bottom - scrollArea.bottom) + more).coerceIn(0f, scrollMax)
            else -> return
        }
        if (to != at) glide.slide(scrollY, to)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        showFocus = false
        glide.finger(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // (a list still going after a flick: this touch only stops it)
                val moving = glide.flicked
                glide.stop()
                downX = e.x; downY = e.y; dragging = false; downScroll = scrollY
                pressed = if (moving) null else hit(e.x, e.y)?.id
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - downY
                if (!dragging && (abs(e.x - downX) > slop * 2 || abs(dy) > slop * 2)) pressed = null
                if (dragging) {
                    scrollY = (downScroll - dy).coerceIn(0f, scrollMax)
                } else if (abs(dy) > slop && scrollMax > 0 && scrollArea.contains(downX, downY)) {
                    dragging = true          // from here on it follows the finger (no jump by the way so far)
                    tapped = null
                    pressed = null
                    downY = e.y
                }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val v = glide.lift()
                if (dragging) glide.flick(scrollY, v, scrollMax)
                val b = if (!dragging) hit(e.x, e.y) else null
                val was = pressed
                pressed = null
                dragging = false
                invalidate()
                if (b != null && b.id == was) {
                    tapped = b.id
                    // (at once: the tap can open another page before the list is drawn again)
                    hold = if (b.clip != null) b.id to b.full.top + scrollY else null
                    b.action()
                }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; dragging = false; invalidate() }
        }
        return true
    }

    private fun hit(x: Float, y: Float): Btn? = btns.lastOrNull { it.rect.contains(x, y) }

    protected fun button(id: String, r: RectF, clip: RectF? = null, radius: Float = lastRadius, action: () -> Unit) {
        val t = RectF(r)
        if (clip != null && !t.intersect(clip)) t.setEmpty()
        btns.add(Btn(id, t, RectF(r), radius, clip?.let { RectF(it) }, action))
    }

    protected fun card(c: Canvas, r: RectF, radius: Float, id: String?, fill: Int = Palette.card()) {
        lastRadius = radius
        shadow.color = Palette.shadow()
        val drop = min(radius * 0.18f, r.height() * 0.06f)
        c.drawRoundRect(r.left, r.top + drop, r.right, r.bottom + drop, radius, radius, shadow)
        p.color = if (id != null && id == pressed) {
            if (fill == Palette.card()) Palette.cardPressed() else (fill and 0x00FFFFFF) or (0xCC shl 24)
        } else fill
        c.drawRoundRect(r, radius, radius, p)
    }

    protected fun pill(c: Canvas, r: RectF, id: String, label: String, fill: Int, textColor: Int, size: Float, clip: RectF? = null, action: () -> Unit) {
        card(c, r, r.height() / 2, id, fill)
        button(id, r, clip, action = action)
        text.color = textColor
        text.textSize = size
        Ui.textCentered(c, Ui.ellipsize(label, text, r.width() - r.height() * 0.4f), r.centerX(), r.centerY(), text)
    }

    protected fun toast(s: String) = Notes.show(context, s)
}

/** Strip above the bottom grid: All / Favorites filters and the sort button. */
class BottomBarView(ctx: Context) : TouchCanvasView(ctx) {

    companion object {
        /** The filter row on screen (for the controller). */
        var current: BottomBarView? = null
    }

    private val ring = Ui.paint(Paint.Style.STROKE)
    /** The transparency chip's half-filled circle. */
    private val seePaint = Ui.paint()
    private val seeRect = RectF()
    private fun ordered() = btns.sortedBy { it.rect.left }
    val focusCount get() = ordered().size
    fun pressFocused() { ordered().getOrNull(st.zoneIndex)?.action?.invoke() }
    /** Position of the current filter (so moving up from the grid lands on it). */
    fun indexOfCurrentTab() = ordered().indexOfFirst { it.id == "tab:" + st.tab?.id }.coerceAtLeast(0)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); current = this; sync() }
    override fun onDetachedFromWindow() { if (current === this) current = null; super.onDetachedFromWindow() }

    /**
     * With "All games" as the only list (Favorites off or empty) the row would only hold
     * Sort: it goes away and the games grow into the space (Sort: Settings, or Y on a game).
     * It comes back while you move a tile (Done) or have a system folder open (‹ folder).
     */
    private fun sync() {
        val v = View.VISIBLE      // the row always shows: All (+ Favorites when it shows) and Sort
        if (visibility != v) { visibility = v; onShown?.invoke(v == View.VISIBLE) }
    }

    /** The row came or went: the screen gives its space to the games (the dock keeps its size). */
    var onShown: ((Boolean) -> Unit)? = null
        set(v) { field = v; v?.invoke(visibility == View.VISIBLE) }
    override fun onItemsChanged() { sync(); invalidate() }
    override fun onSelectionChanged() { sync(); invalidate() }
    override fun onStyleChanged() { sync(); invalidate() }

    /** The usual letters (a skin can bring its own: Terminal, Video store). */
    private val textFace = text.typeface
    private val smallFace = small.typeface

    override fun onDraw(c: Canvas) {
        btns.clear()
        val w = width.toFloat()
        val h = height.toFloat()
        val m = h * 0.35f
        val bh = h * 0.66f
        val top = (h - bh) / 2
        val gap = h * 0.14f
        val size = bh * 0.38f
        val face = Skins.bottom()?.face
        text.typeface = face ?: textFace
        small.typeface = face ?: smallFace
        text.textSize = size

        val padCarry = FreeGrid.fcarry?.mode == FreeGrid.PAD
        if (st.moving || padCarry) {
            // Move mode: tell how it works + Done. (A widget in Scroll / Pages: the D-pad, then A.)
            val dw = text.measureText("Done") + bh * 1.2f
            rect.set(w - m - dw, top, w - m, top + bh)
            pill(c, rect, "done", "Done", st.accent, Palette.onAccent(), size) { if (padCarry) FreeGrid.flowDrop() else st.stopMoving(); Sounds.ok() }
            small.color = if (Wallpapers.picture(Wallpapers.Screen.BOTTOM) != null) Palette.text() else Palette.pageText()
            small.textSize = size
            val how = if (padCarry && !FreeGrid.flowMoving) "Moving: use the D-pad, then A" else "Moving: tap a new spot, or use the D-pad"
            Ui.textLeft(c, Ui.ellipsize(how, small, rect.left - m * 2), m, h / 2, small)
            return
        }

        if (FreeGrid.editBar()) {
            // Edit (Free style, or Scroll / Pages): add widgets (and pages in Free style), size, transparency, more, Done
            val l = FreeGrid.current()
            val dw = text.measureText("Done") + bh * 1.2f
            rect.set(w - m - dw, top, w - m, top + bh)
            pill(c, rect, "done", "Done", st.accent, Palette.onAccent(), size) { FreeGrid.stopEditing(); Sounds.ok() }
            val right = rect.left - gap * 2
            var x = m
            fun tool(id: String, label: String, action: () -> Unit) {
                val tw = text.measureText(label) + bh * 0.9f
                if (x + tw > right) return
                rect.set(x, top, x + tw, top + bh)
                pill(c, rect, id, label, Palette.card(), Palette.text(), size, action = action)
                x += tw + gap
            }
            tool("addw", "+ Widget") { Sounds.ok(); FreeGrid.addWidgetTool(context) }
            if (l != null && l.paged && !l.flow) {
                tool("addp", "+ Page") { Sounds.ok(); FreeGrid.addPage(l, FreeGrid.viewPage) }
                tool("delp", "− Page") { Sounds.ok(); FreeGrid.removePage(l, FreeGrid.viewPage) }
            }
            if (l != null) tool("size", "Size") { Sounds.ok(); FreeGrid.sizeTool() }
            // A widget is selected: its transparency (a half-filled circle and the %)
            FreeGrid.seeThroughSelected()?.let { v ->
                val label = "$v %"
                val iconW = bh * 0.42f
                val tw = text.measureText(label) + bh * 0.9f + iconW + gap
                if (x + tw <= right) {
                    rect.set(x, top, x + tw, top + bh)
                    pill(c, rect, "seethru", "", Palette.card(), Palette.text(), size) { Sounds.ok(); FreeGrid.seeThroughDialog(context) }
                    val cx = rect.left + bh * 0.45f + iconW / 2f
                    val cy = rect.centerY()
                    val rr = iconW / 2f
                    seePaint.color = Palette.text()
                    seePaint.style = Paint.Style.STROKE
                    seePaint.strokeWidth = max(2f, rr * 0.22f)
                    c.drawCircle(cx, cy, rr, seePaint)
                    seePaint.style = Paint.Style.FILL
                    seeRect.set(cx - rr, cy - rr, cx + rr, cy + rr)
                    c.drawArc(seeRect, 90f, 180f, true, seePaint)
                    text.color = Palette.text()
                    Ui.textLeft(c, label, cx + rr + gap * 0.8f, cy, text)
                    x += tw + gap
                }
            }
            // A Clock is selected: its Look (style, font) — only if ••• still fits after it
            if (FreeGrid.clockSelected()) {
                val lw = text.measureText("Look") + bh * 0.9f
                val mw = text.measureText("•••") + bh * 0.9f
                if (x + lw + gap + mw <= right) tool("clook", "Look") { Sounds.ok(); FreeGrid.clockMenu(context) }
            }
            tool("more", "•••") { Sounds.ok(); FreeGrid.moreTool(context) }
            return
        }

        if (st.boardLook) { drawBoardBar(c, w, h); return }
        // Galaxy / Underwater / Storybook draw their own chips (outlined pills, bubbles, index tabs)
        val skin = Skins.bottom()
        skin?.barDecor(c, w, h)

        // Right: sort (only on "All games"; Free style: Arrange, once)
        var right = w - m
        if (st.tab?.id == Tab.ALL) {
            val label = if (FreeGrid.on) "Arrange" else "Sort: " + st.sortName
            small.textSize = size * 0.9f
            val sw = small.measureText(label) + bh * 0.8f
            rect.set(right - sw, top, right, top + bh)
            if (skin != null) skin.chip(c, rect, false, pressed == "sort", -1) else card(c, rect, bh / 2, "sort", Palette.bg())
            button("sort", rect, radius = bh / 2) { if (FreeGrid.on) FreeGrid.arrangeMenu(context) else st.cycleSort(); Sounds.ok() }
            small.color = skin?.chipText(false, -1) ?: Palette.subText()
            Ui.textCentered(c, label, rect.centerX(), rect.centerY(), small)
            right = rect.left - gap
        } else if (st.tab?.isFolder == true) {
            // Inside a system folder: "‹ PlayStation 2" closes it (same as B)
            val t = st.tab!!
            val label = "‹  " + t.title
            small.textSize = size * 0.9f
            val sw = min(small.measureText(label) + bh * 0.9f, w * 0.5f)
            rect.set(right - sw, top, right, top + bh)
            if (skin != null) skin.chip(c, rect, true, pressed == "closefolder", -2) else card(c, rect, bh / 2, "closefolder", t.color)
            button("closefolder", rect, radius = bh / 2) { st.closeFolder(); Sounds.move() }
            small.color = skin?.chipText(true, -2) ?: 0xFFFFFFFF.toInt()
            Ui.textCentered(c, Ui.ellipsize(label, small, sw - bh * 0.6f), rect.centerX(), rect.centerY(), small)
            right = rect.left - gap
        }

        // Edit: Free style (move tiles, sizes, widgets), Scroll / Pages (widgets, tile sizes)
        if (FreeGrid.editable()) {
            val label = "Edit"
            small.textSize = size * 0.9f
            val sw = small.measureText(label) + bh * 0.9f
            rect.set(right - sw, top, right, top + bh)
            if (skin != null) skin.chip(c, rect, false, pressed == "edit", -1) else card(c, rect, bh / 2, "edit", Palette.bg())
            button("edit", rect, radius = bh / 2) { FreeGrid.startEditing(); Sounds.ok() }
            small.color = skin?.chipText(false, -1) ?: Palette.subText()
            Ui.textCentered(c, label, rect.centerX(), rect.centerY(), small)
            right = rect.left - gap
        }
        if (st.tab?.isApps == true && !FreeGrid.on) {
            small.color = skin?.subText ?: Palette.subText()
            small.textSize = size * 0.9f
            val hint = "Hold an app to pin it to the dock"
            Ui.textLeft(c, Ui.ellipsize(hint, small, w * 0.5f), right - min(small.measureText(hint), w * 0.5f), h / 2, small)
        }

        // Left: filters (none when "All games" is the only one)
        var x = m
        for ((i, t) in st.tabs.withIndex()) {
            if (t.isApps) continue
            val active = i == st.tabIndex
            val count = if (t.items.isNotEmpty()) "  ${t.items.size}" else ""
            val label = t.short + count
            val cw = text.measureText(label) + bh * if (t.id == Tab.FAVS) 1.2f else 0.8f
            if (x + cw > right) break
            rect.set(x, top, x + cw, top + bh)
            val id = "tab:" + t.id
            if (skin != null) skin.chip(c, rect, active, pressed == id, i) else card(c, rect, bh / 2, id, if (active) st.accent else Palette.card())
            button(id, rect, radius = bh / 2) { st.setTab(i); Sounds.move() }
            text.color = skin?.chipText(active, i) ?: if (active) Palette.onAccent() else Palette.text()
            if (t.id == Tab.FAVS) {
                p.color = if (skin != null) skin.chipText(active, i) else if (active) Palette.onAccent() else st.accent
                val path = android.graphics.Path()
                Ui.star(path, rect.left + bh * 0.42f, rect.centerY(), bh * 0.17f)
                c.drawPath(path, p)
                Ui.textLeft(c, label, rect.left + bh * 0.72f, rect.centerY(), text)
            } else {
                Ui.textCentered(c, label, rect.centerX(), rect.centerY(), text)
            }
            x += cw + gap
        }

        // Controller ring on the focused filter / sort
        if (st.zone == LauncherState.Zone.BAR) {
            ordered().getOrNull(st.zoneIndex)?.let { btn ->
                ring.color = Skins.hi()
                ring.strokeWidth = bh * 0.08f
                val o = bh * 0.1f
                val r = RectF(btn.rect.left - o, btn.rect.top - o, btn.rect.right + o, btn.rect.bottom + o)
                // (filter boxes with corners: a ring with the same corners)
                val rr = skin?.corner?.let { bh * it + o } ?: (r.height() / 2)
                c.drawRoundRect(r, rr, rr, ring)
            }
        }
    }

    private val mono = Board.monoPaint()
    private val cellText = Board.monoPaint()

    /**
     * Departure board: the filters are words of flap letters (yellow = the one you're on),
     * Sort / ‹ folder is a flap button on the right. The letters shrink so every filter fits.
     */
    private fun drawBoardBar(c: Canvas, w: Float, h: Float) {
        val m = h * 0.35f
        val bh = h * 0.66f
        val top = (h - bh) / 2
        val between = h * 0.28f
        val rad = bh * 0.14f
        var right = w - m
        mono.textSize = bh * 0.4f

        fun sideButton(id: String, label: String, color: Int, action: () -> Unit) {
            val sw = min(mono.measureText(label) + bh * 0.8f, w * 0.42f)
            rect.set(right - sw, top, right, top + bh)
            p.color = if (pressed == id) Board.CELL_PRESSED else Board.CELL
            c.drawRoundRect(rect, rad, rad, p)
            button(id, rect, radius = rad, action = action)
            mono.color = color
            Ui.textCentered(c, Ui.ellipsize(label, mono, sw - bh * 0.5f), rect.centerX(), rect.centerY(), mono)
            right = rect.left - between
        }
        val t = st.tab
        when {
            t?.id == Tab.ALL -> if (FreeGrid.on) sideButton("sort", "ARRANGE", Board.DIM) { FreeGrid.arrangeMenu(context); Sounds.ok() }
                                else sideButton("sort", "SORT: " + Board.clean(st.sortName), Board.DIM) { st.cycleSort(); Sounds.ok() }
            t?.isFolder == true -> sideButton("closefolder", "‹ " + Board.clean(t.short), Board.YELLOW) { st.closeFolder(); Sounds.move() }
            t?.isApps == true && !FreeGrid.on -> {
                mono.textSize = bh * 0.32f
                mono.color = Board.DIM
                val hint = Ui.ellipsize("HOLD AN APP TO PIN IT", mono, w * 0.45f)
                Ui.textLeft(c, hint, w - m - mono.measureText(hint), h / 2, mono)
                right = w - m - mono.measureText(hint) - between
            }
        }

        if (FreeGrid.editable()) sideButton("edit", "EDIT", Board.YELLOW) { FreeGrid.startEditing(); Sounds.ok() }

        val tabs = st.tabs.withIndex().filter { !it.value.isApps }
        val labels = tabs.map { (_, tb) -> Board.clean(tb.short) + if (tb.items.isNotEmpty()) " ${tb.items.size}" else "" }
        val chars = labels.sumOf { it.length }
        var cw = bh * 0.6f
        var gap = cw * 0.12f
        val avail = right - m - between * (labels.size - 1).coerceAtLeast(0)
        val need = chars * (cw + gap)
        if (chars > 0 && need > avail) { val k = (avail / need).coerceAtLeast(0.3f); cw *= k; gap *= k }
        val cellH = min(bh, cw * 1.75f)
        val cellTop = (h - cellH) / 2
        cellText.textSize = min(cellH * 0.58f, cw * 1.15f)
        var x = m
        for ((k, iv) in tabs.withIndex()) {
            val (i, tb) = iv
            val label = labels[k]
            val ww = Board.wordWidth(label.length, cw, gap)
            if (x + ww > right + 1f) break
            val active = i == st.tabIndex && st.openFolder == null
            val id = "tab:" + tb.id
            val bg = when {
                pressed == id -> Board.CELL_PRESSED
                active -> Board.CELL
                else -> Board.CELL_DIM
            }
            Board.word(c, label, x, cellTop, cw, cellH, gap, if (active) Board.YELLOW else Board.DIM, bg, cellText, fold = false)
            rect.set(x, cellTop, x + ww, cellTop + cellH)
            button(id, rect, radius = cw * 0.12f) { st.setTab(i); Sounds.move() }
            x += ww + between
        }

        if (st.zone == LauncherState.Zone.BAR) {
            ordered().getOrNull(st.zoneIndex)?.let { btn ->
                ring.color = Board.YELLOW
                ring.strokeWidth = bh * 0.07f
                val o = bh * 0.1f
                val r = RectF(btn.rect.left - o, btn.rect.top - o, btn.rect.right + o, btn.rect.bottom + o)
                c.drawRoundRect(r, rad + o, rad + o, ring)
            }
        }
    }
}

/**
 * Settings (covers the bottom screen while open), organized in groups:
 *   main page: 7 group tiles (the last one the whole width)  →  tap one to open it  →  ‹ Back returns to the groups.
 * Also the "What's in this folder?" picker after you add a folder.
 */
class OptionsView(ctx: Context) : TouchCanvasView(ctx) {

    enum class Group(val title: String, val color: Int, val icon: String) {
        GAMES("Games & folders", 0xFF27B4E6.toInt(), "folder"),
        EMULATORS("Emulators", 0xFF7E57C2.toInt(), "pad"),
        ART("Box art", 0xFFFF7849.toInt(), "image"),
        LOOK("Look & sound", 0xFF4CC46A.toInt(), "theme"),
        HOME("Home & system", 0xFF546E7A.toInt(), "home"),
        ACHIEVEMENTS("Achievements", 0xFF12A59A.toInt(), "trophy"),
        ABOUT("About", 0xFFF0B429.toInt(), "info"),
    }

    var onAddFolder: (() -> Unit)? = null
    /** Open group, or null for the main page. */
    var group: Group? = null
        private set
    private var lastPage: String? = null
    /**
     * Where the ring (and scrolling) was on each page. B brings you back to the same spot, e.g. back on
     * "Look & sound" after changing the theme. Forgotten when Settings closes, so it starts fresh next time.
     */
    private val pageFocus = HashMap<String, String?>()
    private val pageScroll = HashMap<String, Float>()
    private val pageHold = HashMap<String, Pair<String, Float>?>()
    private val pageRing = HashMap<String, RectF>()
    override val notFirst = setOf("done", "back", "cancel")
    /** Look & sound → Top screen / Bottom screen: the list of styles ("top" / "bottom"), or null. */
    private var styleList: String? = null

    override fun onStyleChanged() {
        background?.invalidateSelf()
        if (!st.optionsOpen) {
            group = null
            making = false
            choosingApps = false
            choosingHidden = false
            readingLetter = false
            styleList = null
            previews?.clear()
            pageFocus.clear()
            pageScroll.clear()
            pageHold.clear()
            pageRing.clear()
            lastPage = null
            focusId = null
            tapped = null
            hold = null
            scrollY = 0f
        }
        invalidate()
    }

    /** Tap "Tile corners": a slider from 0 % (square) to 100 % (circle), with a live sample tile. */
    /** Settings → Game grid: the four kinds in a list (the one in use is ticked and has the ring). */
    private fun gridStyleMenu() {
        Sounds.ok()
        val list = GridStyle.entries.map { s -> (if (s == st.gridStyle) "✓  " else "     ") + s.label to { st.setGridStyle(s) } }
        Menus.host?.show("Game grid", list, at = GridStyle.entries.indexOf(st.gridStyle))
    }

    /** Settings → Box art → Pictures of games that are gone: count them, ask, delete. */
    private fun cleanGone() {
        val ctx = context
        if (!st.libraryComplete) {
            Notes.show(ctx, if (st.scanning) "Your games are being looked for: try again in a moment"
                else "A games folder can't be read right now (SD card?): try again once it's there", long = true)
            return
        }
        Sounds.ok()
        Art.findGone(st.allGamePaths()) { files, bytes ->
            if (files.isEmpty()) {
                Notes.show(ctx, "None: every picture belongs to one of your games")
                return@findGone
            }
            val mb = if (bytes >= 1024 * 1024) "%.1f MB".format(bytes / 1048576.0) else "${(bytes + 1023) / 1024} KB"
            Dialogs.show(Dialogs.builder(ctx)
                .setMessage(if (files.size == 1) "1 picture ($mb) belongs to a game that isn't in your games any more. Delete it?"
                    else "${files.size} pictures ($mb) belong to games that aren't in your games any more. Delete them?")
                .setPositiveButton("Delete") { _, _ ->
                    Art.removeFiles(files) { n ->
                        Notes.show(ctx, counted(n, "picture") + " deleted ($mb)")
                        invalidate()
                    }
                }
                .setNegativeButton("Cancel", null)
                .create())
        }
    }

    private fun cornersDialog() {
        Sounds.ok()
        val b = Dialogs.builder(context)
        val ctx = b.context             // (with the window's own colors)
        val dp = ctx.resources.displayMetrics.density
        val label = android.widget.TextView(ctx).apply {
            textSize = 22f
            gravity = android.view.Gravity.CENTER
            setTextColor(Palette.text())
        }
        val sample = object : View(ctx) {
            private val sp = Ui.paint()
            private val sr = RectF()
            private val clip = android.graphics.Path()
            override fun onDraw(c: Canvas) {
                val s = min(width, height) * 0.86f
                sr.set(width / 2f - s / 2, height / 2f - s / 2, width / 2f + s / 2, height / 2f + s / 2)
                val rad = s * st.cornerFrac
                c.save()
                clip.reset()
                clip.addRoundRect(sr, rad, rad, android.graphics.Path.Direction.CW)
                c.clipPath(clip)
                sp.color = Palette.card(); c.drawRect(sr, sp)
                sp.color = st.accent; c.drawRect(sr.left, sr.top, sr.right, sr.top + s * 0.3f, sp)
                c.restore()
            }
        }
        fun show(v: Int) {
            label.text = when (v) { 0 -> "0 %  (square)"; 100 -> "100 %  (circle)"; else -> "$v %" }
            sample.invalidate()
        }
        val bar = android.widget.SeekBar(ctx).apply {
            max = 100
            progress = st.cornerPct
            keyProgressIncrement = 2         // D-pad ◀ ▶: 2 % at a time
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) { st.setCornerPct(p); show(p) }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
            })
        }
        show(st.cornerPct)
        val box = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = (20 * dp).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(sample, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, (110 * dp).toInt()))
            addView(label)
            addView(bar)
        }
        Dialogs.show(b
            .setTitle("Tile corners")
            .setView(box)
            .setPositiveButton("Done", null)
            .setNeutralButton("Reset (${LauncherState.DEFAULT_CORNERS} %)") { _, _ -> st.setCornerPct(LauncherState.DEFAULT_CORNERS) }
            .create())
        bar.requestFocus()
    }

    /** Inside a group or the folder question (not the main Settings page). */
    val inSubPage get() = group != null || st.choosingFor != null

    /** B / Back / Y: folder picker → "Create ROM folders" → group → main page. Returns false on the main page. */
    fun back(): Boolean {
        return when {
            st.choosingFor != null -> { st.chooseSystemFor(null); true }
            making -> { making = false; st.refreshUi(); true }
            choosingApps -> { choosingApps = false; st.refreshUi(); true }
            choosingHidden -> { choosingHidden = false; st.refreshUi(); true }
            readingLetter -> { readingLetter = false; st.refreshUi(); true }
            styleList != null -> {
                styleList = null
                previews?.clear()
                st.previewTopStyle(null)
                st.refreshUi()
                true
            }
            group != null -> { group = null; st.refreshUi(); true }
            else -> false
        }
    }

    // ================================================================ About → "A thank-you letter"

    private var readingLetter = false

    private fun openLetter() {
        readingLetter = true
        Sounds.ok()
        st.refreshUi()
    }

    /** The letter on a card, as big as fits, and Close (B / Back closes it too). */
    private fun drawLetter(c: Canvas, w: Float, h: Float) {
        val s = h / 1080f
        val padX = max(44 * s, w / 2 - 600 * s)
        scrollMax = 0f
        val card = RectF(padX, 150 * s, w - padX, h - 36 * s)
        SheetStyle.card(c, card, SheetStyle.radius(28 * s), p)
        val inX = 48 * s
        val inY = 40 * s
        val tw = max(10f, card.width() - inX * 2)
        val closeH = 80 * s
        // The biggest text that fits: the title, the paragraphs, the name, Close
        var size = 32 * s
        var title: List<String> = emptyList()
        var paras: List<List<String>> = emptyList()
        while (true) {
            text.typeface = SheetStyle.face(2)
            text.textSize = size * 1.4f
            title = Ui.wrap(LETTER_TITLE, text, tw, 3)
            small.typeface = SheetStyle.face(0)
            small.textSize = size
            paras = LETTER.map { Ui.wrap(it, small, tw, 40) }
            val need = title.size * size * 1.4f * 1.3f + size * 0.9f +
                paras.sumOf { it.size } * size * 1.5f + (paras.size - 1) * size * 0.8f +
                size * 2.2f + closeH + inY * 0.6f
            if (need <= card.height() - inY * 2 || size <= 16 * s) break
            size -= s
        }
        var y = card.top + inY
        text.typeface = SheetStyle.face(2)
        text.textSize = size * 1.4f
        text.color = Palette.text()
        for (l in title) {
            val lh = size * 1.4f * 1.3f
            Ui.textLeft(c, l, card.left + inX, y + lh / 2, text)
            y += lh
        }
        y += size * 0.9f
        small.typeface = SheetStyle.face(0)
        small.textSize = size
        small.color = Palette.text()
        for ((i, para) in paras.withIndex()) {
            if (i > 0) y += size * 0.8f
            for (l in para) {
                Ui.textLeft(c, l, card.left + inX, y + size * 0.75f, small)
                y += size * 1.5f
            }
        }
        // The name, on the right
        text.typeface = SheetStyle.face(1)
        text.textSize = size * 1.15f
        text.color = Palette.subText()
        val sign = LETTER_SIGN
        Ui.textLeft(c, sign, card.right - inX - text.measureText(sign), y + size * 1.1f, text)
        // Close
        text.typeface = SheetStyle.face(1)
        text.textSize = 32 * s
        val bw = text.measureText("Close") + 110 * s
        val btn = RectF(card.centerX() - bw / 2, card.bottom - inY * 0.6f - closeH, card.centerX() + bw / 2, card.bottom - inY * 0.6f)
        val br = SheetStyle.radius(closeH / 2)
        SheetStyle.card(c, btn, br, p, if (pressed == "letter:close") Palette.cardPressed() else SheetStyle.tint(st.accent, 0.18f), shadow = false)
        button("letter:close", btn, radius = br) { back(); Sounds.ok() }
        text.color = Palette.text()
        Ui.textCentered(c, "Close", btn.centerX(), btn.centerY(), text)
    }

    // ================================================================ "Hidden games": pick which come back

    private var choosingHidden = false
    /** The games that were hidden when you opened the page: they stay in the list (Hidden ↔ Shown) until you leave. */
    private var hiddenList: List<Game> = emptyList()

    private fun openHidden() {
        hiddenList = st.hiddenGames()
        choosingHidden = true
        Sounds.ok()
        st.refreshUi()
    }

    private fun hiddenRows(row: (RowSpec) -> Unit, section: (String) -> Unit) {
        val still = hiddenList.count { st.isHidden(it) }
        section(if (still == 0) "ALL SHOWN AGAIN" else "$still OF ${hiddenList.size} STILL HIDDEN")
        if (still > 0) row(RowSpec("hg:all", "Show all of them", "${still} game" + (if (still == 1) "" else "s"), st.accent) {
            hiddenList.forEach { st.setHidden(it, false) }; Sounds.ok(); invalidate()
        })
        section("TAP A GAME TO SHOW / HIDE IT")
        for (g in hiddenList) {
            val hid = st.isHidden(g)
            val sys = Systems.byId[g.system]
            row(RowSpec("hg:${g.key}", g.title, (sys?.short?.let { "$it  ·  " } ?: "") + if (hid) "Hidden" else "Shown ✓",
                if (hid) Palette.subText() else st.accent, iconOf = { Art.tile(g) }, faded = hid) {
                st.setHidden(g, !hid); Sounds.ok(); invalidate()
            })
        }
    }

    // ================================================================ "Apps in •••": which apps show there

    private var choosingApps = false

    private fun openApps() {
        choosingApps = true
        Sounds.ok()
        st.refreshUi()
    }

    private fun appRows(row: (RowSpec) -> Unit, section: (String) -> Unit) {
        val apps = st.allApps
        val hiddenN = st.hiddenAppCount
        section("${apps.size - hiddenN} OF ${apps.size} APPS SHOWN")
        row(RowSpec("ap:all", "Show all apps", if (hiddenN == 0) "All shown ✓" else "Show $hiddenN hidden", st.accent) {
            st.setAllAppsShown(true); Sounds.ok(); invalidate()
        })
        row(RowSpec("ap:none", "Hide all apps", "then pick the ones you want", st.accent) {
            st.setAllAppsShown(false); Sounds.ok(); invalidate()
        })
        if (apps.isEmpty()) { section("APPS ARE STILL LOADING"); return }
        section("TAP AN APP TO SHOW / HIDE IT")
        for (a in apps) {
            val shown = st.isAppShown(a)
            row(RowSpec("ap:${a.key}", a.label, if (shown) "Shown ✓" else "Hidden", if (shown) st.accent else Palette.subText(),
                iconOf = { a.listIcon }, faded = !shown) {
                st.setAppShown(a, !shown); Sounds.ok(); invalidate()
            })
        }
    }

    // ================================================================ "Create ROM folders"
    // One folder per system (gba, nds, psp, switch …) inside a folder you choose. Every game you put
    // in one of them belongs to that system, so it opens with that system's emulator.

    private var making = false
    private var makeParent = ""
    private val makeSel = LinkedHashSet<String>()
    private var makeExisting = emptySet<String>()

    private fun makeSystems() = Systems.all.filter { it.emus.isNotEmpty() }
        .sortedBy { if (st.installedEmus(it).isNotEmpty()) 0 else 1 }   // your emulators first

    /** The folder name we create for a system (one the scanner recognizes as that system). */
    private fun folderName(s: GameSystem) =
        (listOf(s.id) + s.folders).firstOrNull { !it.contains(' ') && Systems.forFolder(it) === s } ?: s.id

    private fun refreshExisting() {
        makeExisting = (java.io.File(makeParent).listFiles() ?: emptyArray())
            .filter { it.isDirectory }
            .mapNotNull { Systems.forFolder(it.name)?.id }
            .toSet()
        makeSel.removeAll(makeExisting)
    }

    private fun openMake() {
        // Suggest your own "mixed" game folder, else ROMs / Games found on the storage, else Internal/ROMs.
        makeParent = st.folders.entries.firstOrNull { it.value == Tab.AUTO }?.key
            ?: st.autoRoots.firstOrNull()
            ?: "/storage/emulated/0/ROMs"
        makeSel.clear()
        // Start with the systems you have an emulator for
        makeSystems().filter { st.installedEmus(it).isNotEmpty() }.forEach { makeSel.add(it.id) }
        refreshExisting()
        making = true
        Sounds.ok()
        st.refreshUi()
    }

    private fun createFolders() {
        val parent = java.io.File(makeParent)
        var made = 0
        for (id in makeSel.toList()) {
            val s = Systems.byId[id] ?: continue
            val d = java.io.File(parent, folderName(s))
            if (d.isDirectory || d.mkdirs()) made++
        }
        if (made == 0) {
            toast(if (makeSel.isEmpty()) "Pick at least one system" else "Couldn't create folders here. Try another place.")
            return
        }
        // Make sure the launcher looks inside them, each folder as its own system.
        val p = parent.path
        val cover = st.folders.entries.firstOrNull { p == it.key || p.startsWith(it.key + "/") }
        val inAuto = st.autoRoots.any { p == it || p.startsWith("$it/") }
        when {
            cover?.value == Tab.AUTO || (cover == null && inAuto) -> st.rescan(true)      // names are recognized there
            cover != null -> for (id in makeSel) {                                       // inside a one-system folder
                Systems.byId[id]?.let { st.setFolder(java.io.File(parent, folderName(it)).path, id) }
            }
            else -> st.setFolder(p, Tab.AUTO)                                            // a new place: add it (mixed)
        }
        toast("Created $made folder" + (if (made > 1) "s" else "") + " in " + Library.pretty(p) + ". Put each game in its system's folder.")
        Sounds.ok()
        making = false
        st.refreshUi()
    }

    private fun makeRows(row: (RowSpec) -> Unit, section: (String) -> Unit) {
        section("CREATE IN")
        row(RowSpec("mk:parent", Library.pretty(makeParent), "Change ›", st.accent) {
            (context as? ImagePicking)?.pickArtFolder { path ->
                makeParent = path
                refreshExisting()
                invalidate()
            }
        })
        val n = makeSel.size
        row(RowSpec("mk:go", if (n > 0) "Create $n folder" + (if (n > 1) "s" else "") else "Pick systems below",
            if (n > 0) "Create ✓" else "", st.accent) { createFolders() })
        section("SYSTEMS  (tap to pick · your emulators first)")
        for (s in makeSystems()) {
            val name = folderName(s)
            val has = st.installedEmus(s).isNotEmpty()
            val (value, color) = when {
                s.id in makeExisting -> "$name · already there" to Palette.subText()
                s.id in makeSel -> "✓  $name" to st.accent
                else -> name to Palette.subText()
            }
            row(RowSpec("mk:${s.id}", s.name + if (has) "" else "  (no emulator)", value, color, dot = s.color) {
                if (s.id in makeExisting) toast("There's already a ${s.short} folder here")
                else if (!makeSel.remove(s.id)) makeSel.add(s.id)
                Sounds.move()
                invalidate()
            })
        }
    }

    // ================================================================ Top screen style: matched pairs
    // Every style as a picture of its top screen (with your selected game), the bottom screen that goes
    // with it in the corner. Moving onto one shows it on the top screen for real; A (or a tap) uses it.

    private var previews: StylePreviews? = null
    /** Settings isn't on a screen (closed, or something covers it): the pictures of the looks go (made again when they show). */
    fun dropHidden() { if (windowVisibility != VISIBLE || !isShown) { previews?.clear(); previews = null } }
    private var revealFocus = false
    private val picPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val clipPath = android.graphics.Path()
    private val picRect = RectF()
    private val miniRect = RectF()
    private val artWatch: () -> Unit = {
        if (st.optionsOpen) background?.invalidateSelf()     // the look's background can show the selected game's art
        if (styleList != null && previews?.artArrived() == true) invalidate()
        else if (listMissed) invalidate()                     // a list drew an app icon or a game's picture that wasn't there yet
    }
    /** The list on the screen drew without an icon or picture that was still being made. */
    private var listMissed = false

    /**
     * RetroAchievements: signed in, your points or your picture came in (the Achievements page and its tile), or the
     * selected game's progress (the style pictures show the top screen's trophy: they're checked again).
     */
    private val raWatch: () -> Unit = {
        if (st.optionsOpen && (group == null || group == Group.ACHIEVEMENTS || styleList != null)) invalidate()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Art.listeners.add(artWatch); Ra.listeners.add(raWatch) }
    override fun onDetachedFromWindow() { Art.listeners.remove(artWatch); Ra.listeners.remove(raWatch); super.onDetachedFromWindow() }

    /** The ring moved onto a style card: show that style on the top screen (elsewhere: the one in use). */
    override fun focusMoved(id: String?) {
        if (styleList != "top" || group != Group.LOOK) return
        st.previewTopStyle(LauncherState.TopStyle.entries.firstOrNull { "ts:" + it.name == id })
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) st.previewTopStyle(null)    // touching: no preview, a tap uses it
        return super.onTouchEvent(e)
    }

    private fun picture(c: Canvas, bmp: android.graphics.Bitmap?, r: RectF, rad: Float, placeholder: Int) {
        c.save()
        clipPath.reset()
        clipPath.addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW)
        c.clipPath(clipPath)
        if (bmp != null) c.drawBitmap(bmp, null, r, picPaint)
        else { p.color = placeholder; c.drawRect(r, p) }
        c.restore()
    }

    /** "✓ In use" on a picture's top-left corner. */
    private fun inUseBadge(c: Canvas, pic: RectF, u: Float, inset: Float) {
        text.textSize = u * 0.026f
        val bw = text.measureText("✓ In use") + u * 0.035f
        val bh = u * 0.045f
        val br = RectF(pic.left + inset, pic.top + inset, pic.left + inset + bw, pic.top + inset + bh)
        p.color = 0xFFFFFFFF.toInt()
        c.drawRoundRect(br, bh / 2, bh / 2, p)
        text.color = 0xFF14789E.toInt()
        Ui.textCentered(c, "✓ In use", br.centerX(), br.centerY(), text)
    }

    /** A small screen picture with a white frame and a little shadow (the other screen, in a card's corner). */
    private fun framed(c: Canvas, bmp: android.graphics.Bitmap?, r: RectF, u: Float, rad: Float) {
        val fr = u * 0.006f
        shadow.color = 0x66000000
        c.drawRoundRect(r.left - fr, r.top - fr + u * 0.008f, r.right + fr, r.bottom + fr + u * 0.008f, rad, rad, shadow)
        p.color = 0xFFF0F2F6.toInt()
        c.drawRoundRect(r.left - fr, r.top - fr, r.right + fr, r.bottom + fr, rad, rad, p)
        picture(c, bmp, r, rad * 0.75f, 0xFF2A2C33.toInt())
    }

    /** The color dot of a bottom look: the color of the top style it goes with. */
    private fun lookColor(b: LauncherState.BottomStyle): Int = when (b) {
        LauncherState.BottomStyle.MATCH -> st.topStyle.swatch
        else -> LauncherState.TopStyle.entries.firstOrNull {
            it != LauncherState.TopStyle.CARD && it != LauncherState.TopStyle.GLASS && st.matchFor(it) == b.family
        }?.swatch ?: 0xFF8A8F9C.toInt()
    }

    /**
     * Settings → Bottom screen: every bottom look as a card, three per row: a picture of the bottom
     * screen in that look (your games), the top screen in use in its corner. A (or a tap) uses it.
     */
    private fun drawLookCards(c: Canvas, w: Float, h: Float, u: Float, m: Float) {
        scrollArea.set(0f, h * 0.15f, w, h)
        val pv = previews ?: StylePreviews(context).also { previews = it }
        val looks = LauncherState.BottomStyle.entries
        val cols = 3
        val gap = u * 0.03f
        val cw = (w - 2 * m - gap * (cols - 1)) / cols
        val pad = u * 0.012f
        val sw = rootView.width.takeIf { it > 0 } ?: width     // the bottom screen
        val sh = rootView.height.takeIf { it > 0 } ?: height
        val pw = cw - 2 * pad                                  // its picture
        val ph = pw * sh / sw
        val nw = pw * 0.44f                                    // the top screen in use, in the corner
        val nh = nw * pv.topH / pv.topW
        val textH = u * 0.115f
        val ch = pad + ph + textH
        val rows = (looks.size + cols - 1) / cols
        val contentH = gap * 0.6f + rows * (ch + gap)
        scrollMax = max(0f, contentH - scrollArea.height())
        if (revealFocus) {
            revealFocus = false
            val i = looks.indexOf(st.bottomStyle)
            scrollY = (gap * 0.6f + (i / cols) * (ch + gap) - (scrollArea.height() - ch) / 2).coerceIn(0f, scrollMax)
        }
        scrollY = scrollY.coerceIn(0f, scrollMax)
        pv.checkLooks(pw.toInt(), nw.toInt())

        val rad = u * 0.026f
        val prad = rad * 0.7f
        var next: LauncherState.BottomStyle? = null
        val focused = looks.firstOrNull { "bs:" + it.name == focusId }
        c.save()
        c.clipRect(scrollArea)
        for ((i, b) in looks.withIndex()) {
            val x = m + (i % cols) * (cw + gap)
            val y = scrollArea.top + gap * 0.6f + (i / cols) * (ch + gap) - scrollY
            val id = "bs:" + b.name
            rect.set(x, y, x + cw, y + ch)
            if (rect.bottom <= scrollArea.top || rect.top >= scrollArea.bottom) {
                button(id, rect, scrollArea, rad) { st.setBottomStyle(b); Sounds.ok() }
                continue
            }
            val on = b == st.bottomStyle
            card(c, rect, rad, id)
            button(id, rect, scrollArea, rad) { st.setBottomStyle(b); Sounds.ok() }
            // The bottom screen in this look
            picRect.set(x + pad, y + pad, x + pad + pw, y + pad + ph)
            val bmp = pv.look(b)
            if (!pv.hasLook(b) && (next == null || b == focused)) next = b
            picture(c, bmp, picRect, prad, (lookColor(b) and 0x00FFFFFF) or (0x55 shl 24))
            // The top screen in use, in the top-right corner (it sits above the bottom one on the Thor)
            miniRect.set(picRect.right - pad - nw, picRect.top + pad, picRect.right - pad, picRect.top + pad + nh)
            framed(c, pv.now(), miniRect, u, prad * 0.6f)
            if (on) inUseBadge(c, picRect, u, pad)
            // Name and what it looks like
            val tx = x + pad + u * 0.028f
            p.color = lookColor(b)
            c.drawCircle(x + pad + u * 0.01f, picRect.bottom + textH * 0.33f, u * 0.01f, p)
            text.color = Palette.text()
            text.textSize = u * 0.03f
            Ui.textLeft(c, Ui.ellipsize(b.label, text, x + cw - pad - tx), tx, picRect.bottom + textH * 0.33f, text)
            small.color = if (on) st.accent else Palette.subText()
            small.textSize = u * 0.022f
            val desc = if (b == LauncherState.BottomStyle.MATCH) "Now: " + st.matchFor(st.topStyle).label else b.desc
            Ui.textLeft(c, Ui.ellipsize(desc, small, cw - 2 * pad), x + pad + u * 0.002f, picRect.bottom + textH * 0.72f, small)
        }
        c.restore()
        // Make the next missing picture: the top screen first (it's in every card), then the one you're on,
        // then what's on screen, then the rest
        when {
            !pv.hasNow -> pv.renderNow(nw.toInt())
            else -> (next ?: looks.firstOrNull { !pv.hasLook(it) })?.let { pv.renderLook(it, pw.toInt(), sw, sh) } ?: return
        }
        postInvalidateOnAnimation()
    }

    private fun drawStyleCards(c: Canvas, w: Float, h: Float, u: Float, m: Float) {
        scrollArea.set(0f, h * 0.15f, w, h)
        val pv = previews ?: StylePreviews(context).also { previews = it }
        val styles = LauncherState.TopStyle.entries
        val cols = 2
        val gap = u * 0.035f
        val cw = (w - 2 * m - gap) / cols
        val pad = u * 0.014f
        val pw = cw - 2 * pad                                  // top-screen picture
        val ph = pw * pv.topH / pv.topW
        val sw = rootView.width.takeIf { it > 0 } ?: width     // the bottom screen
        val sh = rootView.height.takeIf { it > 0 } ?: height
        val mw = pw * 0.31f                                    // its bottom screen, in the corner
        val mh = mw * sh / sw
        val textH = u * 0.13f
        val ch = pad + ph + textH
        val rows = (styles.size + cols - 1) / cols
        val contentH = gap * 0.6f + rows * (ch + gap)
        scrollMax = max(0f, contentH - scrollArea.height())
        if (revealFocus) {
            // Just opened: the style in use in the middle of the screen
            revealFocus = false
            val i = styles.indexOf(st.topStyle)
            scrollY = (gap * 0.6f + (i / cols) * (ch + gap) - (scrollArea.height() - ch) / 2).coerceIn(0f, scrollMax)
        }
        scrollY = scrollY.coerceIn(0f, scrollMax)
        pv.check(pw.toInt(), mw.toInt())

        val rad = u * 0.03f
        val prad = rad * 0.7f
        var next: LauncherState.TopStyle? = null               // the next picture to make (one per frame)
        val focused = styles.firstOrNull { "ts:" + it.name == focusId }
        c.save()
        c.clipRect(scrollArea)
        for ((i, t) in styles.withIndex()) {
            val x = m + (i % cols) * (cw + gap)
            val y = scrollArea.top + gap * 0.6f + (i / cols) * (ch + gap) - scrollY
            val id = "ts:" + t.name
            rect.set(x, y, x + cw, y + ch)
            val visible = rect.bottom > scrollArea.top && rect.top < scrollArea.bottom
            if (!visible) {
                button(id, rect, scrollArea, rad) { st.setTopStyle(t); Sounds.ok() }
                continue
            }
            val on = t == st.topStyle
            card(c, rect, rad, id)
            button(id, rect, scrollArea, rad) { st.setTopStyle(t); Sounds.ok() }
            // The top screen
            picRect.set(x + pad, y + pad, x + pad + pw, y + pad + ph)
            val top = pv.top(t)
            if (!pv.has(t) && (next == null || t == focused)) next = t
            picture(c, top, picRect, prad, (t.swatch and 0x00FFFFFF) or (0x66 shl 24))
            // Its bottom screen, like the Thor's second screen (white frame, a little shadow)
            miniRect.set(picRect.right - pad - mw, picRect.bottom - mh * 0.62f, picRect.right - pad, picRect.bottom - mh * 0.62f + mh)
            framed(c, pv.bottom(t), miniRect, u, prad * 0.6f)
            if (on) inUseBadge(c, picRect, u, pad)
            // Name and what it looks like
            val tx = x + pad + u * 0.03f
            val maxW = miniRect.left - u * 0.02f - tx
            p.color = t.swatch
            c.drawCircle(x + pad + u * 0.01f, picRect.bottom + textH * 0.33f, u * 0.01f, p)
            text.color = Palette.text()
            text.textSize = u * 0.034f
            Ui.textLeft(c, Ui.ellipsize(t.short, text, maxW), tx, picRect.bottom + textH * 0.33f, text)
            small.color = if (on) st.accent else Palette.subText()
            small.textSize = u * 0.024f
            Ui.textLeft(c, Ui.ellipsize(if (on) "In use · " + t.desc else t.desc, small, cw - 2 * pad - u * 0.01f), x + pad + u * 0.002f, picRect.bottom + textH * 0.72f, small)
        }
        c.restore()
        // Make the next missing picture: the one you're on first, then what's on screen, then the rest
        if (next == null) next = styles.firstOrNull { !pv.has(it) }
        next?.let {
            pv.render(it, pw.toInt(), mw.toInt(), sw, sh)
            postInvalidateOnAnimation()
        }
    }

    private fun open(g: Group) {
        group = g
        Sounds.ok()
        st.refreshUi()   // also updates the button hints on the top screen
    }

    /** The dock's keyboard button before Twin keyboard is set up: Home & system, where its 3 steps are. */
    fun openKeyboardSetup() {
        group = Group.HOME
        st.refreshUi()
    }

    override fun onDraw(c: Canvas) {
        btns.clear()
        listMissed = false               // (a list sets it again if it's on the screen)
        val w = width.toFloat()
        val h = height.toFloat()
        val u = min(w, h)
        val m = u * 0.05f
        val chooser = st.choosingFor
        val g = group
        val styles = styleList?.takeIf { g == Group.LOOK }
        val page = chooser ?: (if (making && g != null) "make" else null) ?: (if (choosingApps && g != null) "apps" else null)
            ?: (if (choosingHidden && g != null) "hidden" else null)
            ?: (if (readingLetter && g != null) "letter" else null)
            ?: styles?.let { "style:$it" } ?: g?.name ?: "main"
        if (page != lastPage) {
            // Leaving a page: remember its spot. Coming to a page: go back to where you were on it.
            val from = lastPage
            from?.let { pageFocus[it] = focusId; pageScroll[it] = glide.settled(scrollY); pageHold[it] = hold; pageRing[it] = RectF(ringAt) }
            lastPage = page
            focusId = when {
                page == "main" && from != null && Group.entries.any { it.name == from } -> "group:$from"
                else -> pageFocus[page]?.takeIf { it !in notFirst }   // never start on Done / Back
            }
            scrollY = pageScroll[page] ?: 0f
            pageRing[page]?.let { ringAt.set(it) }
            hold = pageHold[page]
            tapped = hold?.first
        }

        // Header: round ‹ (back a page; on the Settings page it closes them), the group's icon, the title, key hints
        val s = h / 1080f
        val padX = max(44 * s, w / 2 - 600 * s)
        val headerY = 75 * s
        val bs = 92 * s
        rect.set(padX, headerY - bs / 2, padX + bs, headerY + bs / 2)
        SheetStyle.card(c, rect, bs / 2, p, if (pressed == "back") Palette.cardPressed() else Palette.card())
        button("back", rect, radius = SheetStyle.radius(bs / 2)) {
            if (chooser != null) st.chooseSystemFor(null) else if (!back()) st.setOptions(false)
            Sounds.ok()
        }
        Icons.draw(c, "back", rect.centerX(), rect.centerY(), 46 * s, Palette.text())
        var tx = rect.right + 26 * s
        if (g != null) {
            rect.set(tx, headerY - 42 * s, tx + 84 * s, headerY + 42 * s)
            groupIcon(c, g, rect, 26 * s, 48 * s)
            tx = rect.right + 26 * s
        }
        val hints = if (page == "main") listOf("A" to "Open", "B" to "Close") else listOf("A" to "Select", "B" to "Back")
        val hw = SheetStyle.hintsWidth(hints, 26 * s, small)
        val right = w - padX
        val showHints = right - hw - tx > 420 * s
        if (showHints) SheetStyle.hints(c, hints, right, headerY, 26 * s, small, p, page = true)
        val title = when {
            chooser != null -> "What's in this folder?"
            making && g != null -> "Create ROM folders"
            choosingApps && g != null -> "Apps in •••"
            choosingHidden && g != null -> "Hidden games"
            readingLetter && g != null -> "Thank you"
            styles == "top" -> "Top screen style"
            styles == "bottom" -> "Bottom screen style"
            g != null -> g.title
            else -> "Settings"
        }
        text.typeface = SheetStyle.face(2)
        text.color = Palette.pageText()
        text.textSize = 58 * s
        val titleRight = if (showHints) right - hw - 26 * s else right
        Ui.textLeft(c, Ui.ellipsize(SheetStyle.label(title), text, max(10f, titleRight - tx)), tx, headerY, text)
        // The style pictures below draw with the plain letters
        text.typeface = plainBold
        small.typeface = plain

        when {
            chooser != null -> drawList(c, w, h, u, m) { row, section -> chooserRows(chooser, row, section) }
            g == null -> drawGroups(c, w, h, u, m)
            making -> drawList(c, w, h, u, m) { row, section -> makeRows(row, section) }
            choosingApps -> drawList(c, w, h, u, m) { row, section -> appRows(row, section) }
            choosingHidden -> drawList(c, w, h, u, m) { row, section -> hiddenRows(row, section) }
            readingLetter -> drawLetter(c, w, h)
            styles == "top" -> drawStyleCards(c, w, h, u, m)
            styles != null -> drawLookCards(c, w, h, u, m)
            else -> drawList(c, w, h, u, m) { row, section -> groupRows(g, row, section) }
        }
        drawFocus(c)
    }

    // ================================================================ main page: group tiles

    private fun summary(g: Group): String = when (g) {
        Group.GAMES -> counted(st.games.size, "game") + " · " + counted(st.folders.size, "folder") +
            if (!st.hasFileAccess) " · needs access" else ""
        Group.EMULATORS -> {
            val sys = systemsInUse()
            val missing = Systems.all.count { it.id in sys && st.emuFor(it) == null }
            if (sys.isEmpty()) "No ROM games yet"
            else counted(sys.size, "system") + if (missing > 0) " · $missing need one" else " · all set"
        }
        Group.ART -> when {
            Sgdb.Auto.running -> "Scraping ${Sgdb.Auto.done}/${Sgdb.Auto.total}"
            !Sgdb.hasKey -> "Add your API key"
            else -> "SteamGridDB · auto " + if (Sgdb.autoScrape) "on" else "off"
        }
        Group.LOOK -> st.topStyle.short + " · " + st.theme.label.substringBefore(" (").lowercase() + " · " +
            (if (st.bottomStyle == LauncherState.BottomStyle.MATCH) "bottom matches" else st.bottomStyle.label.lowercase()) + " · " + st.accentName +
            " · " + st.gridStyle.short + " · sounds " + if (st.soundOn) "on" else "off"
        Group.HOME -> "Two screens · keyboard " + (if (KeyboardPanel.isOn(context)) "on" else "off") + " · home app, Android settings"
        // (Words joined by no-break spaces stay together when the two lines wrap: "sign in", "1234 points" …)
        Group.ACHIEVEMENTS -> when {
            Ra.signedIn && Ra.keyRejected -> "Web API key not accepted · sign\u00A0in\u00A0again"
            Ra.signedIn -> "Signed\u00A0in as " + Ra.user + (Ra.profile?.let { " · ${it.points}\u00A0points" } ?: "")
            Ra.needsKeyAgain -> "Sign\u00A0in\u00A0again to RetroAchievements"
            else -> "Sign\u00A0in to RetroAchievements"
        }
        Group.ABOUT -> "Twin Launcher " + appVersion() + if (Updates.state == Updates.State.NEWER) " · ${Updates.latest} is out" else ""
    }

    private fun drawGroups(c: Canvas, w: Float, h: Float, u: Float, m: Float) {
        scrollArea.set(0f, 0f, 0f, 0f)
        scrollMax = 0f
        val s = h / 1080f
        val padX = max(44 * s, w / 2 - 600 * s)
        val top = 156 * s
        val gap = 26 * s
        val cols = 2
        val n = Group.entries.size
        val rowsN = (n + cols - 1) / cols
        val cw = (w - 2 * padX - gap) / cols
        val footH = 80 * s
        val ch = min(232 * s, (h - top - footH - gap * (rowsN - 1)) / rowsN)
        val rad = 42 * s
        for ((i, g) in Group.entries.withIndex()) {
            val x = padX + (i % cols) * (cw + gap)
            val y = top + (i / cols) * (ch + gap)
            // The last one on a row of its own takes the whole width
            val wide = i == n - 1 && n % cols == 1
            rect.set(x, y, if (wide) w - padX else x + cw, y + ch)
            val id = "group:${g.name}"
            SheetStyle.card(c, rect, rad, p, if (id == pressed) Palette.cardPressed() else Palette.card())
            button(id, rect, radius = SheetStyle.radius(rad)) { open(g) }
            // Icon (a colored squircle), title, two lines about what's set, ›
            val isz = min(124 * s, ch - 40 * s)
            val ir = RectF(x + 28 * s, y + (ch - isz) / 2, x + 28 * s + isz, y + (ch + isz) / 2)
            groupIcon(c, g, ir, isz * 0.3f, isz * 0.55f)
            Icons.draw(c, "chev", rect.right - 40 * s, rect.centerY(), 36 * s, Palette.subText())
            val lx = ir.right + 26 * s
            val maxW = max(10f, rect.right - 84 * s - lx)
            text.typeface = SheetStyle.face(2)
            text.color = Palette.text()
            text.textSize = 39 * s
            small.typeface = SheetStyle.face(0)
            small.textSize = 26 * s
            small.color = if (g == Group.ART && !Sgdb.hasKey || g == Group.GAMES && !st.hasFileAccess ||
                g == Group.ACHIEVEMENTS && (Ra.signedIn && Ra.keyRejected || Ra.needsKeyAgain)) red else Palette.subText()
            val lines = Ui.wrap(summary(g), small, maxW, 2)
            val lh = 26 * s * 1.3f
            val blockH = 43 * s + 10 * s + lines.size * lh
            var ty = rect.centerY() - blockH / 2 + 21.5f * s
            Ui.textLeft(c, Ui.ellipsize(SheetStyle.label(g.title), text, maxW), lx, ty, text)
            ty += 21.5f * s + 10 * s + lh / 2
            for (line in lines) { Ui.textLeft(c, line, lx, ty, small); ty += lh }
        }
        small.typeface = SheetStyle.face(0)
        small.textSize = 26 * s
        small.color = Palette.pageSubText()
        val fy = top + rowsN * ch + (rowsN - 1) * gap + 47 * s
        Ui.textCentered(c, "Twin Launcher " + appVersion() + " · START closes Settings", w / 2, fy, small)
        text.typeface = plainBold
        small.typeface = plain
    }

    private val plainBold = Typeface.create("sans-serif", Typeface.BOLD)
    private val plain = Typeface.create("sans-serif", Typeface.NORMAL)
    private val grad = Paint(Paint.ANTI_ALIAS_FLAG)

    /** A group's icon: white on a squircle of its color (lighter at the top left, deeper at the bottom right). */
    private fun groupIcon(c: Canvas, g: Group, r: RectF, rad: Float, size: Float) {
        val rr = SheetStyle.radius(rad)
        p.color = Palette.shadow()
        val drop = r.height() * 0.05f
        c.drawRoundRect(r.left, r.top + drop, r.right, r.bottom + drop, rr, rr, p)
        grad.shader = android.graphics.LinearGradient(r.left, r.top, r.right, r.bottom,
            intArrayOf(SheetStyle.mix(g.color, 0xFFFFFFFF.toInt(), 0.28f), g.color, SheetStyle.mix(g.color, 0xFF000000.toInt(), 0.22f)),
            floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP)
        c.drawRoundRect(r, rr, rr, grad)
        grad.shader = null
        Icons.draw(c, g.icon, r.centerX(), r.centerY(), size, 0xFFFFFFFF.toInt())
    }

    /** (Asked once: it can't change while Twin runs.) */
    private val version: String by lazy {
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
    }
    private fun appVersion(): String = version

    /** About → Check for updates, as it is now (GitHub is asked only when you tap it: see [Updates]). */
    private fun updateRow(): RowSpec {
        val (value, desc) = when (Updates.state) {
            Updates.State.IDLE -> "Check  ›" to "Asks GitHub only when you tap here"
            Updates.State.CHECKING -> "Checking…" to "Asking GitHub"
            Updates.State.NEWEST -> "Up to date" to "Newest on GitHub: ${Updates.latest} · tap to check again"
            Updates.State.NEWER -> "${Updates.latest} is out  ›" to "Tap to open it on GitHub (download the APK there)"
            Updates.State.NONE -> "No release yet" to "Nothing published on GitHub yet · tap to check again"
            Updates.State.ERROR -> "Couldn't check" to "${Updates.error ?: "No connection to GitHub"} · tap to try again"
        }
        return RowSpec("upd", "Check for updates", value, ic = "refresh", desc = desc,
            valueColor = if (Updates.state == Updates.State.NEWER) st.accent else null) {
            Updates.tap(context, appVersion()) { invalidate(); OptionsView.host?.invalidate() }
        }
    }

    /** The systems your games are for that need an emulator (not Android apps, not Windows games): worked out again only when the game list changes. */
    private var systemsOf: List<Game>? = null
    private var systems: Set<String> = emptySet()
    private fun systemsInUse(): Set<String> {
        val games = st.games
        if (games !== systemsOf) { systems = games.filter { !it.isApp }.mapTo(HashSet()) { it.system }.filterTo(HashSet()) { Systems.byId[it]?.emus?.isNotEmpty() == true }; systemsOf = games }
        return systems
    }

    // ================================================================ list pages

    /**
     * A row: an icon (or a colored dot, or an app's picture), the label (and a line under it), and on the
     * right what it does: a value (› = it opens something), a switch, choices side by side, colors, − +.
     */
    private class RowSpec(
        val id: String, val label: String, val value: String = "", val valueColor: Int? = null,
        val dot: Int? = null, val remove: (() -> Unit)? = null,
        /** A number you change with − and + (hold A on them to keep changing). */
        val minus: (() -> Unit)? = null, val plus: (() -> Unit)? = null,
        /** Draw a little tile with this corner roundness (0 % square … 100 % circle) next to the value. */
        val cornerPreview: Int? = null,
        /** With − and +: where the bar is (0 … 100) and a sample of how dark (Now playing's dimming). */
        val bar: Int? = null, val darkPreview: Int? = null,
        /** An app's icon (or a game's picture) in front of the label: asked for only while the row is on the screen. */
        val iconOf: (() -> android.graphics.Bitmap?)? = null,
        /** Draw the icon faded (an app that's hidden). */
        val faded: Boolean = false,
        /** The picture in the icon's shape (your RetroAchievements picture), not as it is. */
        val round: Boolean = false,
        /** The icon in front (Icons), a line under the label, red (deletes something). */
        val ic: String? = null, val desc: String? = null, val red: Boolean = false,
        /** An on / off switch: its state (the action flips it). */
        val sw: Boolean? = null,
        /** Choices side by side: the one in use, and what picking one does. */
        val seg: List<String>? = null, val segAt: Int = 0, val onSeg: ((Int) -> Unit)? = null,
        /** Colors to pick from: the one in use, and what picking one does. */
        val swatches: List<Int>? = null, val swatchAt: Int = 0, val onSwatch: ((Int) -> Unit)? = null,
        val action: (() -> Unit)? = null,     // last, so row(RowSpec(…) { … }) sets it
    )

    private fun drawList(c: Canvas, w: Float, h: Float, u: Float, m: Float, fill: ((RowSpec) -> Unit, (String) -> Unit) -> Unit) {
        val s = h / 1080f
        val padX = max(44 * s, w / 2 - 600 * s)
        scrollArea.set(0f, 150 * s, w, h)
        val rh = 118 * s
        // Labels (String) and rows, in order: the rows between two labels share one card
        val items = ArrayList<Any>()
        fill({ items += it }, { items += it })
        val gc = group?.color ?: st.accent
        val left = padX
        val right = w - padX
        // (a page that starts with a row, not with a label: room for the ring above it)
        var y = scrollArea.top + (if (items.firstOrNull() is String) 6 * s else max(6 * s, RING_ROOM)) - scrollY

        c.save()
        c.clipRect(scrollArea)
        Art.missed = false
        var i = 0
        while (i < items.size) {
            val item = items[i]
            if (item is String) {
                val gapTop = if (i == 0) 8 * s else 30 * s
                small.typeface = SheetStyle.face(2)
                small.textSize = 23 * s
                small.color = Palette.pageSubText()
                small.letterSpacing = 0.14f
                Ui.textLeft(c, Ui.ellipsize(item, small, right - left - 52 * s), left + 26 * s, y + gapTop + 11.5f * s, small)
                small.letterSpacing = 0f
                y += gapTop + 23 * s + 14 * s
                i++
                continue
            }
            var j = i
            while (j < items.size && items[j] is RowSpec) j++
            rect.set(left, y, right, y + (j - i) * rh)
            if (rect.bottom >= scrollArea.top && rect.top <= scrollArea.bottom) SheetStyle.card(c, rect, 38 * s, p)
            for (k in i until j) {
                drawRow(c, items[k] as RowSpec, left, y, right, rh, s, gc, k > i)
                y += rh
            }
            i = j
        }
        listMissed = Art.missed
        c.restore()
        text.typeface = plainBold
        small.typeface = plain

        val contentH = y + 44 * s + scrollY - scrollArea.top
        scrollMax = max(0f, contentH - scrollArea.height())
        // (the list got shorter, a row at its end is gone: drawn once more, where it ends now)
        if (scrollY > scrollMax) { scrollY = scrollMax; hold = null; tapped = null; postInvalidateOnAnimation() }
    }

    private fun drawRow(c: Canvas, r: RowSpec, left: Float, top: Float, right: Float, rh: Float, s: Float, gc: Int, divider: Boolean) {
        rect.set(left, top, right, top + rh)
        val off = rect.bottom < scrollArea.top || rect.top > scrollArea.bottom
        val rad = SheetStyle.radius(34 * s)
        val cy = rect.centerY()
        if (!off) {
            if (divider) {
                p.color = SheetStyle.mix(Palette.card(), Palette.text(), 0.11f)
                c.drawRect(left + 118 * s, top - 1 * s, right - 28 * s, top + 1 * s, p)
            }
            if (r.action != null && pressed == r.id) { p.color = SheetStyle.soft(); c.drawRoundRect(rect, rad, rad, p) }
        }
        // Choices and colors are buttons of their own; any other row is one button (− + and ✕ sit on top of it)
        if (r.seg == null && r.swatches == null) r.action?.let { button(r.id, rect, scrollArea, rad, it) }

        // Left: icon, dot or picture
        var lx = left + 28 * s
        val icS = 66 * s
        when {
            r.dot != null -> {
                if (!off) {
                    p.color = SheetStyle.mix(Palette.card(), r.dot, 0.22f)
                    c.drawCircle(lx + icS / 2, cy, 23 * s, p)
                    p.color = r.dot
                    c.drawCircle(lx + icS / 2, cy, 15 * s, p)
                }
                lx += icS + 24 * s
            }
            r.iconOf != null -> {
                val bmp = if (off) null else r.iconOf.invoke()
                if (bmp != null) {
                    val ir = RectF(lx, cy - icS / 2, lx + icS, cy + icS / 2)
                    iconPaint.alpha = if (r.faded) 90 else 255
                    if (r.round) {
                        c.save()
                        clipPath.reset()
                        if (SheetStyle.kawaii) clipPath.addCircle(ir.centerX(), cy, icS / 2, android.graphics.Path.Direction.CW)
                        else { val rr = SheetStyle.radius(20 * s); clipPath.addRoundRect(ir, rr, rr, android.graphics.Path.Direction.CW) }
                        c.clipPath(clipPath)
                        c.drawBitmap(bmp, null, ir, iconPaint)
                        c.restore()
                    } else c.drawBitmap(bmp, null, ir, iconPaint)
                }
                lx += icS + 24 * s
            }
            r.ic != null -> {
                if (!off) {
                    val ink = when { r.red -> red; SheetStyle.board -> Board.YELLOW; else -> gc }
                    p.color = SheetStyle.tint(ink, if (SheetStyle.board) 0.14f else 0.16f)
                    val ir = RectF(lx, cy - icS / 2, lx + icS, cy + icS / 2)
                    if (SheetStyle.kawaii) c.drawCircle(ir.centerX(), cy, icS / 2, p)
                    else { val rr = SheetStyle.radius(20 * s); c.drawRoundRect(ir, rr, rr, p) }
                    Icons.draw(c, r.ic, ir.centerX(), cy, 40 * s, ink)
                }
                lx += icS + 24 * s
            }
        }

        // Right: ✕, then the control
        var rx = right - 28 * s
        if (r.remove != null) {
            val bw = 64 * s
            val xr = RectF(rx - bw, cy - bw / 2, rx, cy + bw / 2)
            if (!off) {
                p.color = if (pressed == "${r.id}:x") SheetStyle.mix(Palette.card(), red, 0.3f) else SheetStyle.tint(red, 0.14f)
                c.drawCircle(xr.centerX(), cy, bw / 2, p)
                Icons.draw(c, "x", xr.centerX(), cy, 30 * s, red)
            }
            button("${r.id}:x", xr, scrollArea, bw / 2, r.remove)
            rx = xr.left - 20 * s
        }
        when {
            r.sw != null -> rx = (if (off) rx - 58 * s * 1.72f else SheetStyle.switch(c, rx, cy, 58 * s, r.sw, p)) - 24 * s
            r.seg != null -> rx = segments(c, r, rx, cy, s, off) - 24 * s
            r.swatches != null -> rx = swatches(c, r, rx, cy, s, off) - 24 * s
            r.minus != null && r.plus != null -> rx = slider(c, r, rx, cy, s, off) - 24 * s
            else -> {
                var v = r.value
                val nav = v.endsWith("›")
                if (nav) {
                    v = v.removeSuffix("›").trimEnd()
                    if (!off) Icons.draw(c, "chev", rx - 18 * s, cy, 36 * s, Palette.subText())
                    rx -= 44 * s
                }
                if (v.isNotEmpty()) {
                    small.typeface = SheetStyle.face(1)
                    small.textSize = 30 * s
                    val shown = Ui.ellipsize(v, small, (right - left) * 0.45f)
                    val vw = small.measureText(shown)
                    if (!off) { small.color = r.valueColor ?: Palette.subText(); Ui.textLeft(c, shown, rx - vw, cy, small) }
                    rx -= vw + 20 * s
                }
            }
        }
        if (off) return

        // The label (and the line under it)
        val maxW = max(10f, rx - lx)
        text.typeface = SheetStyle.face(1)
        text.textSize = 35 * s
        text.color = if (r.red) red else Palette.text()
        val label = Ui.ellipsize(SheetStyle.label(r.label), text, maxW)
        if (r.desc.isNullOrEmpty()) Ui.textLeft(c, label, lx, cy, text)
        else {
            Ui.textLeft(c, label, lx, cy - 18 * s, text)
            small.typeface = SheetStyle.face(0)
            small.textSize = 25 * s
            small.color = Palette.subText()
            Ui.textLeft(c, Ui.ellipsize(r.desc, small, maxW), lx, cy + 22 * s, small)
        }
    }

    /** Choices side by side, ending at [right]; each one is a button. Returns their left edge. */
    private fun segments(c: Canvas, r: RowSpec, right: Float, cy: Float, s: Float, off: Boolean): Float {
        val labels = r.seg ?: return right
        small.typeface = SheetStyle.face(2)
        small.textSize = 27 * s
        val padX = 22 * s
        val inner = 5 * s
        val ws = labels.map { small.measureText(SheetStyle.label(it)) + padX * 2 }
        val total = ws.sum() + inner * 2 + 4 * s * (labels.size - 1)
        val hh = 64 * s
        val gr = if (SheetStyle.board) 10 * s else hh / 2
        val box = RectF(right - total, cy - hh / 2, right, cy + hh / 2)
        if (!off) { p.color = SheetStyle.soft(); c.drawRoundRect(box, gr, gr, p) }
        var x = box.left + inner
        for ((j, label) in labels.withIndex()) {
            val b = RectF(x, box.top + inner, x + ws[j], box.bottom - inner)
            val on = j == r.segAt
            val sid = "${r.id}:s$j"
            if (!off) {
                if (on || sid == pressed) {
                    p.color = if (on && SheetStyle.board) st.accent else if (on) Palette.card() else SheetStyle.mix(Palette.card(), Palette.text(), 0.12f)
                    c.drawRoundRect(b, gr - inner, gr - inner, p)
                }
                small.color = when { on && SheetStyle.board -> 0xFF111111.toInt(); on -> Palette.text(); else -> Palette.subText() }
                Ui.textCentered(c, SheetStyle.label(label), b.centerX(), b.centerY(), small)
            }
            button(sid, b, scrollArea, gr - inner) { if (j != r.segAt) { r.onSeg?.invoke(j); Sounds.ok(); invalidate() } }
            x += ws[j] + 4 * s
        }
        return box.left
    }

    /** Color dots, ending at [right]; the one in use has a ring. Returns their left edge. */
    private fun swatches(c: Canvas, r: RowSpec, right: Float, cy: Float, s: Float, off: Boolean): Float {
        val list = r.swatches ?: return right
        val d = 46 * s
        val gap = 14 * s + 10 * s
        val left = right - list.size * d - (list.size - 1) * gap
        for ((j, col) in list.withIndex()) {
            val cx = left + j * (d + gap) + d / 2
            if (!off) {
                if (j == r.swatchAt) {
                    p.color = col; c.drawCircle(cx, cy, d / 2 + 10 * s, p)
                    p.color = Palette.card(); c.drawCircle(cx, cy, d / 2 + 5 * s, p)
                }
                p.color = col
                c.drawCircle(cx, cy, d / 2, p)
            }
            val b = RectF(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2)
            button("${r.id}:c$j", b, scrollArea, d / 2) { if (j != r.swatchAt) { r.onSwatch?.invoke(j); Sounds.ok(); invalidate() } }
        }
        return left - 10 * s
    }

    /** A roundness sample, − , a bar, + and the value: − and + change it (hold A to keep going). */
    private fun slider(c: Canvas, r: RowSpec, right: Float, cy: Float, s: Float, off: Boolean): Float {
        val minus = r.minus ?: return right
        val plus = r.plus ?: return right
        small.typeface = SheetStyle.face(2)
        small.textSize = 30 * s
        val vw = max(86 * s, small.measureText(r.value))
        if (!off) { small.color = Palette.text(); Ui.textLeft(c, r.value, right - small.measureText(r.value), cy, small) }
        var x = right - vw - 14 * s
        val bd = 60 * s
        fun round(id: String, label: String, action: () -> Unit) {
            val b = RectF(x - bd, cy - bd / 2, x, cy + bd / 2)
            if (!off) {
                p.color = if (pressed == id) SheetStyle.mix(Palette.card(), Palette.text(), 0.16f) else SheetStyle.soft()
                val rr = if (SheetStyle.board) 10 * s else bd / 2
                c.drawRoundRect(b, rr, rr, p)
                text.typeface = SheetStyle.face(2)
                text.textSize = 40 * s
                text.color = Palette.text()
                Ui.textCentered(c, label, b.centerX(), cy, text)
            }
            button(id, b, scrollArea, if (SheetStyle.board) 10 * s else bd / 2, action)
            x = b.left - 12 * s
        }
        round("${r.id}:plus", "+", plus)
        // The bar (0 … 100 %)
        val tw = 180 * s
        val pct = (r.bar ?: r.cornerPreview ?: 0).coerceIn(0, 100) / 100f
        if (!off) {
            val th = 14 * s
            p.color = SheetStyle.mix(Palette.card(), Palette.text(), 0.18f)
            c.drawRoundRect(x - tw, cy - th / 2, x, cy + th / 2, th / 2, th / 2, p)
            p.color = st.accent
            c.drawRoundRect(x - tw, cy - th / 2, x - tw + tw * pct, cy + th / 2, th / 2, th / 2, p)
            val kx = x - tw + tw * pct
            p.color = st.accent
            c.drawCircle(kx.coerceIn(x - tw + 17 * s, x - 17 * s), cy, 24 * s, p)
            p.color = 0xFFFFFFFF.toInt()
            c.drawCircle(kx.coerceIn(x - tw + 17 * s, x - 17 * s), cy, 17 * s, p)
        }
        x -= tw + 12 * s
        round("${r.id}:minus", "−", minus)
        // The sample tile
        val ts = 50 * s
        if (!off) {
            p.color = r.darkPreview?.let { SheetStyle.mix(st.accent, 0xFF000000.toInt(), it / 100f) } ?: st.accent
            val rr = if (r.darkPreview != null) SheetStyle.radius(12 * s) else ts * (r.cornerPreview ?: 0) / 200f
            c.drawRoundRect(x - ts - 2 * s, cy - ts / 2, x - 2 * s, cy + ts / 2, rr, rr, p)
        }
        return x - ts - 2 * s
    }

    private val red = 0xFFE5484D.toInt()
    private val iconPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

    private fun chooserRows(path: String, row: (RowSpec) -> Unit, section: (String) -> Unit) {
        section(Library.pretty(path))
        row(RowSpec("pick:auto", "Mixed – detect each game", "recommended", st.accent) { st.setFolder(path, Tab.AUTO); Sounds.ok() })
        section("OR ONLY ONE SYSTEM")
        for (s in Systems.all.filter { it.exts.isNotEmpty() }) {   // not Android / PC: those are apps
            row(RowSpec("pick:${s.id}", s.name, s.short, dot = s.color) { st.setFolder(path, s.id); Sounds.ok() })
        }
    }

    private fun groupRows(g: Group, row: (RowSpec) -> Unit, section: (String) -> Unit) {
        when (g) {
            Group.GAMES -> {
                section("LIBRARY")
                if (st.hasFileAccess) row(RowSpec("access", "File access", "Allowed ✓", st.accent, ic = "folder"))
                else row(RowSpec("access", "File access", "Tap to allow  ›", red, ic = "folder") { Launch.requestFileAccess(context) })
                if (PlayTime.usageAllowed) row(RowSpec("usage", "Real play time", "On ✓", st.accent, ic = "clock"))
                else row(RowSpec("usage", "Real play time", "Off · tap to allow  ›", ic = "clock") { Launch.requestUsageAccess(context) })
                row(RowSpec("rescan", "Rescan games", if (st.scanning) "Scanning…" else "${st.games.size} found", ic = "refresh") { st.rescan(true); Sounds.ok() })
                row(RowSpec("sort", "Sort games", ic = "sort", seg = listOf("A–Z", "System", "My order"), segAt = st.sortMode,
                    onSeg = { st.setSort(it) }))
                if (st.hiddenCount > 0) {
                    // Pick which ones come back (or all at once inside)
                    row(RowSpec("unhide", "Hidden games", "${st.hiddenCount} hidden  ›", st.accent, ic = "hide") { openHidden() })
                }
                // L / R filter. It also only shows once it has a game or app in it;
                // off, "All games" is the only list and no filter name shows.
                section("FILTERS  (L / R)")
                row(RowSpec("showfav", "Favorites", ic = "star", desc = "Shows once it has a game in it", sw = st.showFavs) { st.toggleShowFavs(); Sounds.ok() })
                section("ANDROID GAMES")
                val detected = st.detectedGameApps().size
                row(RowSpec("andgames", "Play Store games", if (detected > 0) "Add $detected found" else "All added", if (detected > 0) st.accent else Palette.subText(), ic = "android") {
                    val n = st.addDetectedGameApps()
                    toast(if (n > 0) "Added $n Android game" + (if (n > 1) "s" else "") else "No new Android games found")
                    Sounds.ok()
                })
                row(RowSpec("andhow", "Add any app as a game", ic = "apps", desc = "••• → Y → Add to game list"))
                section("WINDOWS GAMES  (Winlator & co.)")
                if (!st.canUseShortcuts) {
                    row(RowSpec("pchome", "Make Twin your home screen first", "  ›", ic = "home", red = true, desc = "Then Winlator can add games") {
                        Launch.homeSettings(context)
                    })
                } else {
                    val pcN = st.allApps.count { it.isPc }
                    row(RowSpec("pcn", "Windows games added", if (pcN == 0) "none yet" else "$pcN", if (pcN > 0) st.accent else Palette.subText(), ic = "pad"))
                }
                row(RowSpec("pchow", "Add one", ic = "info", desc = "Winlator → hold a game → Add to home screen"))
                val systems = st.systemsWithGames()
                if (systems.isNotEmpty()) {
                    section("SYSTEM FOLDERS  (all of a system's games in one tile)")
                    for (sys in systems) {
                        val on = st.isGrouped(sys.id)
                        row(RowSpec("grp:${sys.id}", "${sys.name}  (${st.gameCount(sys.id)})", dot = sys.color,
                            desc = if (on) "In a folder" else "With all games", sw = on) {
                            st.setGrouped(sys.id, !on); Sounds.ok()
                        })
                    }
                }
                section("GAME FOLDERS  (tap to change what's inside)")
                for ((path, sysId) in st.folders) {
                    val sys = Systems.byId[sysId]
                    row(RowSpec("f:$path", Library.pretty(path), (sys?.short ?: "Mixed") + "  ›", dot = sys?.color ?: 0xFF90A4AE.toInt(),
                        remove = { st.removeFolder(path); Sounds.ok() }) { st.chooseSystemFor(path) })
                }
                row(RowSpec("add", "Add a folder", ic = "plus", desc = "Any folder, any name") { onAddFolder?.invoke() })
                row(RowSpec("mkdirs", "Create ROM folders", "  ›", ic = "folder", desc = "One per system") { openMake() })
            }

            Group.EMULATORS -> {
                // (not Android games and Windows shortcuts: those start by themselves)
                val sysIds = st.games.filter { !it.isApp }.map { it.system }.toSet()
                val systems = Systems.all.filter { it.id in sysIds && it.emus.isNotEmpty() }
                if (systems.isEmpty()) {
                    section("NO ROM GAMES YET")
                    row(RowSpec("noemu", "Add your games first", "Games & folders  ›", st.accent, ic = "folder",
                        desc = if (st.games.isEmpty()) null else "Windows and Android games open in their own app") { open(Group.GAMES) })
                } else {
                    section("TAP A SYSTEM TO CHOOSE ITS EMULATOR")
                    for (s in systems) {
                        val emu = st.emuFor(s)
                        val v = (emu?.name ?: "None found – tap to pick") + "  ›"
                        row(RowSpec("emu:${s.id}", s.name, v, if (emu == null) red else st.accent, dot = s.color) {
                            Menus.emulators(context, s)
                        })
                    }
                }
                // Folders shared with Android's picker: emulators like Flycast, DraStic and NetherSX2
                // open games through these (Twin asks the first time one needs it).
                section("FOLDER ACCESS  (emulators open your games from here)")
                val shared = RomAccess.shared(context)
                for ((path, uri) in shared) {
                    row(RowSpec("ra:$path", Library.pretty(path), "Shared ✓", st.accent, ic = "folder",
                        remove = { RomAccess.forget(context, uri); Sounds.ok(); invalidate() }))
                }
                row(RowSpec("raadd", "Share a games folder", ic = "plus", desc = if (shared.isEmpty()) "Pick your ROMs folder" else "Add another") {
                    Sounds.ok()
                    val top = MainActivity.current
                    if (top == null || !top.askRomAccess(null) { invalidate() }) toast("Folder picker not available")
                })
            }

            Group.ART -> {
                section("STEAMGRIDDB")
                row(RowSpec("sgkey", "API key", (if (Sgdb.hasKey) "Set ✓" else "Not set – tap to add") + "  ›", if (Sgdb.hasKey) st.accent else red, ic = "key") {
                    Picker.askKey(context)
                })
                row(RowSpec("sgget", "Get a free API key", "steamgriddb.com  ›", st.accent, ic = "info") {
                    // Sign in there, press "Generate API Key", copy it, come back and tap "API key" (it pastes itself)
                    Sounds.ok()
                    Launch.openUrl(context, Sgdb.API_KEY_PAGE)
                    toast("Sign in, copy your key, then come back and tap API key")
                })
                val auto = Sgdb.Auto
                row(RowSpec("sgrun", if (auto.running) "Scraping pictures" else "Scrape missing pictures", auto.status.ifEmpty { "Start" }, st.accent, ic = "refresh") {
                    when {
                        auto.running -> auto.stop()
                        !Sgdb.hasKey -> Picker.askKey(context)
                        else -> auto.start(st.games)
                    }
                    Sounds.ok()
                })
                row(RowSpec("sgauto", "Auto-scrape new games", ic = "image", sw = Sgdb.autoScrape) {
                    Sgdb.autoScrape = !Sgdb.autoScrape; Sounds.ok(); invalidate()
                })
                if (Sgdb.missedCount > 0 && !auto.running) {
                    row(RowSpec("sgmiss", "Not found last time: ${Sgdb.missedCount}", "Try again", st.accent, ic = "refresh") {
                        auto.start(st.games, retryMissed = true); Sounds.ok()
                    })
                }
                section("WHERE PICTURES ARE SAVED")
                row(RowSpec("artdir", "Save pictures in", (if (Art.isDefaultFolder) "Inside the app" else Library.pretty(Art.folderPath)) + "  ›", ic = "folder") {
                    artFolderMenu()
                })
                // On: smaller files that look the same (SteamGridDB and your own pictures). Off: kept exactly as downloaded.
                row(RowSpec("compress", "Compress pictures", ic = "compress", sw = Art.compress,
                    desc = if (Art.compress) "Smaller, same look" else "Kept as downloaded") {
                    Art.compress = !Art.compress
                    Sounds.ok()
                    toast(if (Art.compress) "New pictures are saved smaller, at the size they're shown – they look the same"
                        else "New pictures are kept exactly as downloaded (original format and size)")
                    invalidate()
                })

                section("WHAT TO SCRAPE")
                for (k in ArtKind.entries) {
                    val where = when (k) {
                        ArtKind.SQUARE -> "bottom grid"
                        ArtKind.BOX -> "top screen"
                        ArtKind.HERO -> "top screen, behind"
                        ArtKind.LOGO -> "top screen, as title"
                    }
                    row(RowSpec("sgk:${k.name}", k.label, ic = "image", desc = where.replaceFirstChar { it.uppercase() }, sw = Sgdb.autoKind(k)) {
                        Sgdb.toggleAutoKind(k); Sounds.ok(); invalidate()
                    })
                }
                section("CLEAN UP")
                // Games you deleted (or moved / renamed) leave their pictures behind: find them and free the space
                row(RowSpec("artgone", "Pictures of games that are gone", "Check  ›", ic = "trash",
                    desc = "Games you deleted leave their pictures behind") { cleanGone() })
                row(RowSpec("sgdel", "Delete all scraped pictures", ic = "trash", red = true) {
                    Dialogs.show(Dialogs.builder(context)
                        .setMessage("Delete all pictures downloaded from SteamGridDB (tiles, box art, backgrounds, logos)? Your own images next to your ROMs stay.")
                        .setPositiveButton("Delete") { _, _ -> Art.removeAllSaved(); Sgdb.clearMissed(); st.refreshUi() }
                        .setNegativeButton("Cancel", null)
                        .create())
                })
            }

            Group.LOOK -> {
                section("LOOK")
                row(RowSpec("topstyle", "Top screen", st.topStyle.short + "  ›", ic = "top") {
                    styleList = "top"
                    pageFocus["style:top"] = "ts:" + st.topStyle.name     // the ring starts on the style in use …
                    revealFocus = true                                     // … scrolled into view
                    Sounds.ok(); st.refreshUi()
                })
                row(RowSpec("bottomstyle", "Bottom screen",
                    (if (st.bottomStyle == LauncherState.BottomStyle.MATCH) "Match top · " + st.bottomLook.label else st.bottomStyle.label) + "  ›", ic = "bottom") {
                    styleList = "bottom"
                    pageFocus["style:bottom"] = "bs:" + st.bottomStyle.name   // the ring starts on the look in use …
                    revealFocus = true                                        // … scrolled into view
                    Sounds.ok(); st.refreshUi()
                })
                // Style's own → Light → Dark → OLED (every style has all of them)
                row(RowSpec("theme", "Theme", ic = "theme", seg = listOf("Own", "Light", "Dark", "OLED"), segAt = st.theme.ordinal,
                    onSeg = { st.setTheme(LauncherState.Theme.entries[it]) }))
                row(RowSpec("color", "Color", ic = "drop", desc = st.accentName, swatches = Palette.accents.toList(),
                    swatchAt = st.accentIndex, onSwatch = { st.setAccentIndex(it) }))
                // − + (hold A on them to keep going); tap the row for a slider
                row(RowSpec("corners", "Tile corners", "${st.cornerPct} %", cornerPreview = st.cornerPct, ic = "corner",
                    minus = { st.setCornerPct(st.cornerPct - 2); Sounds.move() },
                    plus = { st.setCornerPct(st.cornerPct + 2); Sounds.move() }) { cornersDialog() })
                row(RowSpec("gridsize", "Game grid size", ic = "size", desc = st.gridSize.label.substringAfter("· "),
                    seg = LauncherState.GridSize.values().map { it.label.substringBefore(" ·") }, segAt = st.gridSize.ordinal,
                    onSeg = { st.setGridSize(LauncherState.GridSize.values()[it]) }))
                // Scroll → Pages → Free style (Scroll) → Free style (Pages)
                row(RowSpec("grid", "Game grid", st.gridStyle.label + "  ›", ic = "scroll") { gridStyleMenu() })
                if (st.gridStyle.free) {
                    row(RowSpec("gridhow", "Arrange the tiles", ic = "move", desc = "Hold a tile and drag it · Y → Edit layout"))
                }
                // On: 1×2 and 2×1 tiles keep the square picture. Off: 1×2 = tall grid (box art), 2×1 = background.
                row(RowSpec("squarepics", "Square pictures only", ic = "square", sw = st.squarePics,
                    desc = if (st.squarePics) "1×2 and 2×1 tiles keep the square picture" else "1×2 tall grid · 2×1 background") {
                    st.toggleSquarePics(); Sounds.ok()
                })
                row(RowSpec("filename", "File name on the top screen", ic = "text", sw = st.showFileName) {
                    st.toggleFileName(); Sounds.ok()
                })
                // On: the game's logo instead of its name (in the styles that show one). Off: always the name.
                row(RowSpec("logo", "Game logo on the top screen", ic = "image", sw = st.showLogo,
                    desc = if (st.showLogo) "Instead of the name, when the game has one" else "Always the name") {
                    st.toggleLogo(); Sounds.ok()
                })
                // Two styles have two ways to show it: the choice is here only while that style is in use
                if (st.showLogo && st.topStyle == LauncherState.TopStyle.MAP) {
                    row(RowSpec("maplogo", "Logo on the treasure map", ic = "image", seg = listOf("Inked", "Scroll"), segAt = st.mapLogo,
                        desc = if (st.mapLogo == 0) "Aged, inked on the parchment" else "In full color on a paper scroll",
                        onSeg = { st.setMapLogo(it) }))
                }
                if (st.showLogo && st.topStyle == LauncherState.TopStyle.METRO) {
                    row(RowSpec("metrologo", "Logo on the metro map", ic = "image", seg = listOf("Sign", "Flat"), segAt = st.metroLogo,
                        desc = if (st.metroLogo == 0) "On a black station sign with the line badge" else "Beside the line badge, a thin outline",
                        onSeg = { st.setMetroLogo(it) }))
                }
                // The game's picture in the top screen's frame: the whole picture, or fill it (edges cut)
                row(RowSpec("picwhole", "Pictures in frames", ic = "frame", seg = listOf("Whole", "Fill"), segAt = if (Framing.whole) 0 else 1,
                    onSeg = { Framing.whole = it == 0; st.refreshUi() }))
                row(RowSpec("pichow", "Move one game's picture", ic = "move", desc = "Y on the game → Move the top picture"))
                // One picture for the bottom screen, from SteamGridDB or your files: on / off, move, delete
                section("WALLPAPER")
                val ws = Wallpapers.Screen.BOTTOM
                row(RowSpec("wall:" + ws.id, "${ws.label} wallpaper", Wallpapers.summary(ws) + "  ›", ic = "wall") { wallpaperMenu(ws) })
                section("SOUND")
                row(RowSpec("sound", "Sounds", ic = "sound", sw = st.soundOn) { st.toggleSound(); Sounds.ok() })
            }

            Group.HOME -> {
                section("TWO SCREENS")
                row(RowSpec("freescreen", "Top screen already in use", ic = "top",
                    desc = if (st.appsUseFreeScreen) "New apps and pages open on the bottom" else "New apps and pages replace the top one",
                    seg = listOf("Bottom", "Replace"), segAt = if (st.appsUseFreeScreen) 0 else 1,
                    onSeg = { if ((it == 0) != st.appsUseFreeScreen) st.toggleFreeScreen() }))
                // Twin keyboard: on / off, its 3 steps, then where it opens (KeyboardPanel). Each step shows ✓ once done.
                section("KEYBOARD  (Twin keyboard)")
                val kb = TwinKeyboard.status(context)
                val kbOn = KeyboardPanel.isOn(context)
                row(RowSpec("kbon", "Twin keyboard", ic = "keyboard", sw = kbOn, desc = when {
                    kbOn && kb.ready -> "On: for text boxes, and its button in the dock"
                    kbOn -> "On: do the steps below once"
                    kb.main && TwinKeyboard.other(context) == null -> "Off, but text boxes still open it: you have no other keyboard"
                    else -> "Off: no button in the dock, text boxes get your other keyboard"
                }) { switchKeyboard(!kbOn) })
                if (kbOn) row(RowSpec("kb1", "1. Turn on Twin keyboard", if (kb.on) "On ✓" else "Open  ›", if (kb.on) st.accent else null,
                    ic = "keyboard", desc = "In Android's keyboard list (it shows its usual warning)") {
                    TwinKeyboard.forgetStatus(); Launch.keyboardSettings(context)
                })
                if (kbOn) row(RowSpec("kb2", "2. Let it open on the bottom screen", if (kb.overlay) "Allowed ✓" else "Allow  ›", if (kb.overlay) st.accent else null,
                    ic = "bottom", desc = "Lets it show over an app down there") {
                    TwinKeyboard.forgetStatus(); Launch.overlaySettings(context)
                })
                if (kbOn) row(RowSpec("kb3", "3. Make it your main keyboard", if (kb.main) "Main ✓" else "Choose  ›", if (kb.main) st.accent else null,
                    ic = "keyboard", desc = "Android asks which keyboard to use") {
                    TwinKeyboard.forgetStatus()
                    if (!TwinKeyboard.enabled(context)) toast("Do step 1 first")
                    else {
                        // (Android's list may open on the other screen: the one you touched last)
                        if (!TwinKeyboard.isMain(context)) toast("Choose Twin keyboard in Android's list")
                        TwinKeyboard.choose(context)
                    }
                })
                val kbBottom = KeyboardPanel.onBottom(context)
                if (kbOn) row(RowSpec("kbwhere", "Where it opens", ic = "keyboard", seg = listOf("Bottom screen", "With the app"), segAt = if (kbBottom) 0 else 1,
                    desc = if (kbBottom) "Lower half of the bottom screen" else "On the app's screen, like other keyboards",
                    onSeg = { KeyboardPanel.setOnBottom(context, it == 0); st.refreshUi() }))
                // The bottom screen while a game you started plays up there (two screens only)
                if (context is BottomActivity) {
                    section("WHILE YOU PLAY")
                    row(RowSpec("np", "Now playing screen", ic = "play", sw = NowPlaying.enabled,
                        desc = "Bottom screen while a game plays: black, or what you put on it") { NowPlaying.setEnabled(!NowPlaying.enabled); Sounds.ok() })
                    row(RowSpec("npdim", "Dim after", ic = "clock", seg = listOf("5 s", "10 s", "30 s", "1 min"),
                        segAt = NowPlaying.DIM_AFTER.indexOf(NowPlaying.dimAfter).coerceAtLeast(0),
                        onSeg = { NowPlaying.setDimAfter(NowPlaying.DIM_AFTER[it]) }))
                    // − + in steps of 10 % (hold A to keep going); 100 % = black
                    row(RowSpec("npdimpct", "How dim", "${NowPlaying.dimPct} %", ic = "theme", desc = "100 % = black",
                        bar = NowPlaying.dimPct, darkPreview = NowPlaying.dimPct,
                        minus = { NowPlaying.setDimPct(NowPlaying.dimPct - 10); Sounds.move() },
                        plus = { NowPlaying.setDimPct(NowPlaying.dimPct + 10); Sounds.move() }))
                    row(RowSpec("npburn", "Burn-in guard", ic = "move", sw = NowPlaying.burnIn,
                        desc = "While dim, the picture moves a little now and then") { NowPlaying.setBurnIn(!NowPlaying.burnIn); Sounds.ok() })
                    // The default; a game can have its own (Y on it → Now playing screen)
                    row(RowSpec("npedit", "Change the Now playing screen", "Default  ›", ic = "grid",
                        desc = "Every game, unless it has its own (Y on a game)") {
                        NowPlaying.openEditor(context, null)
                    })
                    // Black instead (and nothing of Twin in front) while a Windows game plays: see Rest.kt
                    row(RowSpec("rest", "Twin steps aside for", ic = "play", seg = listOf("Windows", "All games", "Off"), segAt = Rest.mode.ordinal,
                        desc = "Black bottom screen · tap twice: your games",
                        onSeg = { Rest.setMode(Rest.Mode.entries[it]); Sounds.ok() }))
                    val watch = FrontWatch.allowed(context)
                    row(RowSpec("restwatch", "Keep Windows games safe next to other apps", if (watch) "On ✓" else "Allow  ›", if (watch) st.accent else null,
                        ic = "bottom", desc = if (watch) "A browser or guide on the bottom screen doesn't close them"
                        else "Allow “Display over other apps”, so a browser down there doesn't close them") {
                        TwinKeyboard.forgetStatus(); Launch.overlaySettings(context)
                    })
                }
                section("APPS SCREEN  (•••, the X button)")
                val hiddenN = st.hiddenAppCount
                row(RowSpec("apps", "Choose which apps show",
                    if (hiddenN == 0) "All ${st.allApps.size} shown  ›" else "${st.allApps.size - hiddenN} shown · $hiddenN hidden  ›", ic = "apps") {
                    openApps()
                })
                section("HOME SCREEN")
                val home = st.canUseShortcuts
                row(RowSpec("home", if (home) "Twin is your home screen" else "Make Twin your home screen", if (home) "On ✓" else "Default home app  ›",
                    if (home) st.accent else null, ic = "home") { Launch.homeSettings(context) })
                section("ANDROID")
                row(RowSpec("android", "Android settings", "›", ic = "android") { Launch.settings(context) })
                row(RowSpec("appinfo", "Twin app info & permissions", "›", ic = "info") { Launch.ownAppInfo(context) })
            }

            // RetroAchievements: signed out, this is the only place Twin shows anything of it
            Group.ACHIEVEMENTS -> {
                Ra.refreshProfile()
                section("RETROACHIEVEMENTS")
                if (!Ra.signedIn) {
                    row(RowSpec("achsign", if (Ra.needsKeyAgain) "Sign in again" else "Sign in", "  ›", ic = "key",
                        desc = if (Ra.needsKeyAgain) "Your Web API key wasn't kept (a restore, or this phone couldn't store it)"
                        else "Your username and Web API key – not your password") {
                        RaSheets.signInDialog(context) { invalidate() }
                    })
                    row(RowSpec("achget", "Get your Web API key", "retroachievements.org  ›", st.accent, ic = "info",
                        desc = "There: Settings → Authentication") {
                        Sounds.ok()
                        Launch.openUrl(context, Ra.KEY_PAGE)
                        Notes.show(context, "Sign in there, copy your Web API key, then come back and tap Sign in (it fills itself in)", long = true)
                    })
                    section("ONCE YOU'RE SIGNED IN")
                    row(RowSpec("achwhat", "Your achievements on each game", ic = "trophy", desc = "Y on a game · only games that have achievements"))
                    row(RowSpec("achtopinfo", "Your progress on the top screen", ic = "top", desc = "Next to the clock, for the selected game"))
                } else {
                    val prof = Ra.profile
                    val pic = Ra.avatar()
                    val bad = Ra.keyRejected
                    row(RowSpec("achme", Ra.user, if (bad) "Sign in again  ›" else "Signed in ✓", if (bad) red else st.accent,
                        iconOf = pic?.let { b -> { b } }, round = true, ic = "trophy",
                        desc = if (bad) "RetroAchievements didn't accept your Web API key"
                        else prof?.let { "${it.points} points" + if (it.softPoints > 0) " · ${it.softPoints} softcore" else "" } ?: "RetroAchievements",
                        action = if (bad) ({ RaSheets.signInDialog(context) { invalidate() } }) else null))
                    row(RowSpec("achout", "Sign out", ic = "x", red = true, desc = "Your achievements stay on retroachievements.org") {
                        Dialogs.show(Dialogs.builder(context)
                            .setMessage("Sign out of RetroAchievements? To sign in again you'll need your Web API key.")
                            .setPositiveButton("Sign out") { _, _ -> Ra.signOut(); Sounds.ok(); invalidate() }
                            .setNegativeButton("Cancel", null)
                            .create())
                    })
                    section("SHOW")
                    row(RowSpec("achtop", "Progress on the top screen", ic = "top", desc = "Trophy and achievements next to the clock",
                        sw = Ra.showOnTop) {
                        Ra.showOnTop = !Ra.showOnTop; Sounds.ok(); invalidate()
                    })
                    row(RowSpec("achwhere", "All achievements of a game", ic = "trophy", desc = "Y on the game → Achievements"))
                    // The Now playing screen's Achievements widget (two screens only, like Now playing itself)
                    if (context is BottomActivity) {
                        row(RowSpec("achnp", "On the Now playing screen", "Change  ›", ic = "play",
                            desc = "+ Add → Achievements · tap it while you play: all of them") {
                            NowPlaying.openEditor(context, null)
                        })
                    }
                    section("GAMES")
                    row(RowSpec("achref", "Check again", "Refresh", st.accent, ic = "refresh", desc = "Game lists, your progress and points") {
                        Ra.refresh(); Sounds.ok(); toast("Asking RetroAchievements again")
                    })
                    if (Ra.choiceCount > 0) {
                        row(RowSpec("achpick", "Games you picked yourself: ${Ra.choiceCount}", "Reset", st.accent, ic = "swap",
                            desc = "Twin finds them again (also the ones set to none)") {
                            Ra.forgetChoices(); Sounds.ok(); toast("Twin finds those games again")
                        })
                    }
                    row(RowSpec("achhow", "Unlocking achievements", ic = "info",
                        desc = "Happens in your emulator: sign in to RetroAchievements there too"))
                }
            }

            Group.ABOUT -> {
                section("TWIN LAUNCHER")
                row(RowSpec("ver", "Version", appVersion(), ic = "info"))
                row(updateRow())
                row(RowSpec("games", "Games found", "${st.games.size}", ic = "pad"))
                row(RowSpec("apps", "Apps", "${st.allApps.size}", ic = "apps"))
                section("THANK YOU")
                row(RowSpec("thanks", "A thank-you letter", "read  ›", ic = "heart") { openLetter() })
                section("CREDITS")
                row(RowSpec("cr1", "Box art, backgrounds & logos", "SteamGridDB community", ic = "image"))
                row(RowSpec("cr3", "Emulator list", "NeoStation (GPL-3.0)  ›", ic = "pad",
                    desc = "© 2025-2026 Miguel Soto · launch details only") { Launch.openUrl(context, NEOSTATION_URL) })
                row(RowSpec("cr4", "Achievements", "RetroAchievements.org", ic = "trophy",
                    desc = "Games found by the same hash as rcheevos (MIT)"))
                row(RowSpec("cr2", "Made for the AYN Thor", "dual screen", ic = "heart"))
                // The licence's notices (GPL v3, section 5 d): copyright, no warranty, where to read it, the source
                section("LICENSE")
                row(RowSpec("lic", "License", "GNU GPL v3 or later  ›", ic = "text",
                    desc = "© 2026 K1M5AN · free software, comes with no warranty") { Launch.openUrl(context, GPL_URL) })
                row(RowSpec("src", "Source code", "github.com/K1M5AN/Twin-Launcher  ›", ic = "folder") { Launch.openUrl(context, SOURCE_URL) })
            }
        }
    }

    /** Settings → Keyboard: Twin keyboard on / off. */
    private fun switchKeyboard(on: Boolean) {
        KeyboardPanel.setOn(context, on)
        Sounds.ok()
        if (on) {
            // Turning it off gave text boxes your other keyboard: only you can give them back, in Android's own list
            val kb = TwinKeyboard.status(context, fresh = true)
            if (kb.on && !kb.main) {
                toast("Choose Twin keyboard in Android's list")
                TwinKeyboard.choose(context)
            }
        }
        invalidate()
    }

    /** Settings → Wallpaper: choose one (it replaces the old one), on / off, move, shade, delete. */
    private fun wallpaperMenu(s: Wallpapers.Screen) {
        val ctx = context
        val list = ArrayList<Pair<String, () -> Unit>>()
        // The search starts with the selected game's name (type any other)
        val search = (st.selectedItem() as? GameItem)?.game?.title ?: ""
        list += "From SteamGridDB…" to { Picker.openWallpaper(ctx, s, search) }
        list += "From my pictures…" to {
            (ctx as? ImagePicking)?.pickImage { uri -> Wallpapers.save(ctx, s, uri) } ?: toast("No file picker here")
        }
        if (Wallpapers.has(s)) {
            val on = Wallpapers.isOn(s)
            list += (if (on) "Turn it off" else "Turn it on") to { Wallpapers.setOn(s, !on) }
            // It's moved right on the bottom screen (so only when these settings are there)
            if (on && ctx is BottomActivity) list += "Move the wallpaper" to { Framing.startWall(s) }
            list += "Shade behind the games: ${Wallpapers.shade(s).label}" to { Wallpapers.nextShade(s) }
            list += "Delete the wallpaper" to { Wallpapers.delete(s) }
        }
        Menus.host?.show("${s.label} wallpaper", list)
    }

    /** "Save pictures in": choose a folder (SD card too) or go back to inside the app. */
    private fun artFolderMenu() {
        val list = ArrayList<Pair<String, () -> Unit>>()
        list += "Choose a folder…" to {
            (context as? ImagePicking)?.pickArtFolder { path ->
                if (!st.hasFileAccess) { Launch.requestFileAccess(context); return@pickArtFolder }
                confirmMove(java.io.File(path), Library.pretty(path))
            }
        }
        if (!Art.isDefaultFolder) list += "Inside the app (default)" to { confirmMove(null, "inside the app") }
        Menus.host?.show("Save pictures in", list)
    }

    private fun confirmMove(to: java.io.File?, name: String) {
        val n = Art.savedCount
        val go = {
            toast(if (n > 0) "Moving " + counted(n, "picture") + "…" else if (to == null) "Saving pictures inside the app" else "Saving pictures in $name")
            Art.changeFolder(to) { moved, ok ->
                toast(if (ok) (if (moved > 0) "Moved " + counted(moved, "picture") + (if (to == null) " into the app" else " to $name")
                          else if (to == null) "Pictures will be saved inside the app" else "Pictures will be saved in $name")
                      else "Can't save there. Is it full? Allow file access, or pick another folder.")
                invalidate()
            }
        }
        if (n == 0) { go(); return }
        Dialogs.show(Dialogs.builder(context)
            .setTitle(if (to == null) "Save pictures inside the app?" else "Save pictures in $name?")
            .setMessage("Twin will move your ${counted(n, "saved picture")} there. Only Twin's own picture files are moved.")
            .setPositiveButton("Move") { _, _ -> go() }
            .setNegativeButton("Cancel", null)
            .create())
    }

    companion object {
        /** The Settings view that is on screen (for the controller). */
        var host: OptionsView? = null

        /** Settings → About → A thank-you letter. */
        const val LETTER_TITLE = "Thank you for using Twin Launcher!"
        val LETTER = listOf(
            "I made it so the Thor's two screens feel like one console. It's free and open source.",
            "A little honesty: I'm a new web developer, and I had never made an Android app before. So I built " +
                "Twin Launcher with the help of AI. Sorry if you run into bugs or rough edges. Please tell me on " +
                "GitHub and I'll do my best to fix them.",
            "Big thanks to the NeoStation team for their emulator list, the SteamGridDB community for the box art, " +
                "and every emulator developer who keeps old games alive.",
            "If you like it, give it a star on GitHub or tell a friend. Have fun playing!",
        )
        const val LETTER_SIGN = "K1M5AN"

        /** Settings → About: where the licence, the source code and the emulator list's project are. */
        const val GPL_URL = "https://www.gnu.org/licenses/gpl-3.0.html"
        const val SOURCE_URL = "https://github.com/K1M5AN/Twin-Launcher"
        const val NEOSTATION_URL = "https://github.com/misobadev/neostation-frontend"
    }
}
