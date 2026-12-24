package com.twin.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The game/app grid. Drawn by hand on one Canvas (no RecyclerView, no per-tile views),
 * which keeps it fast and light. Tiles flow top-to-bottom, then sideways (like the 3DS).
 *  - Scroll style: one long strip you slide freely.
 *  - Page style (Settings → Look & sound → Game grid): whole pages that snap, with dots underneath.
 *  - Free style (Scroll / Pages): you place the tiles and size them (1×1, 2×1, 1×2, 2×2), widgets too;
 *    see [FreeGrid] for the layout, this view draws it and handles touch (hold, drag, the ◢ corner, ✕).
 *  - Scroll / Pages with widgets: drawn the same way (from cells); the games keep the list's order and flow
 *    around the widgets (see [FreeGrid.flowLayout]).
 * [dense] = bottom touch screen (3 rows of games, 4 of apps); otherwise 2 / 3 big rows.
 */
class TileGridView(ctx: Context, private val dense: Boolean = false) : View(ctx), LauncherState.Listener {

    private val st = LauncherState
    private var rows = 2
    internal val rowCount get() = rows
    private var tile = 0f
    /**
     * One game's place in Scroll / Pages: [cw] wide, [ch] tall. Tiles: both [tile]. The Terminal's list: wide rows; the
     * Video store: tall, narrow tapes ([lay], drawn by [look]). Free style always uses [tile].
     */
    private var cw = 0f
    private var ch = 0f
    private var lay = GridLay.TILES
    private var look: CellLook? = null
    private val headR = RectF()
    private val baseR = RectF()
    private val footR = RectF()
    private var gap = 0f
    private var padX = 0f
    private var laidSize: LauncherState.GridSize? = null
    /** Room above the games when they're narrower than the screen is tall (centers them). */
    private var padY = 0f
    private var scroll = 0f
    private var scrollTarget = 0f
    private var pop = 1f
    private var popAnim: ValueAnimator? = null
    private var shownTab: String? = null

    // ---- page style ----
    private var paged = false
    private var cpp = 1                // columns per page
    private var pageMargin = 0f        // left/right space that centers a page
    private var flung = false
    private var lastFlip = 0L
    private val pages get() = if (free) (fl?.pageCount ?: 1) else max(1, (columns + cpp - 1) / cpp)
    private fun pageOfCol(col: Int) = col / cpp
    private fun currentPage() = if (width == 0) 0 else Math.round(scroll / width).coerceIn(0, pages - 1)

    private val cardPaint = Ui.paint()
    private val shadowPaint = Ui.paint()
    private val ringPaint = Ui.paint(Paint.Style.STROKE)
    private val iconPaint = Ui.paint()
    private val badgePaint = Ui.paint()
    private val emptyPaint = Ui.textPaint(bold = true)
    private val emptySmall = Ui.textPaint(bold = false)
    private val barPaint = Ui.paint()
    private val rect = RectF()
    private val dst = RectF()
    private val starPath = Path()
    /**
     * Redraw when a picture this grid was waiting for has loaded (not for the top screen's pictures). Only the
     * tiles that were waiting are drawn again (pictures changed or removed: all of them).
     */
    private val artListener: () -> Unit = {
        when {
            Art.epoch != artEpoch -> invalidate()
            Art.gameRev != artGameRev -> {
                // One game's pictures changed (saved, removed): only the tiles that show it are drawn again
                val one = Art.gameRev == artGameRev + 1
                artGameRev = Art.gameRev
                if (!one) invalidate()
                else { dropShowing(Art.changedPath); stripArt = true; quietInvalidate() }
            }
            stripMissed -> { stripArt = true; quietInvalidate() }
            directMissed -> quietInvalidate()
        }
    }
    private var artGameRev = -1
    /** The pictures the kept tiles still show count as used (see [Art.keepers]). */
    private val keeper: (ArrayList<String>) -> Unit = { out ->
        for (n in tileNodes.values) out.addAll(n.keys)
        for (n in freeNodes.values) out.addAll(n.keys)
        out.addAll(stripKeys)
        out.addAll(directKeys)
    }
    /** The pictures of the tiles drawn on their own (the selected one; all of them while you move one). */
    private val directKeys = ArrayList<String>()
    /** Memory is short and Twin is hidden: let go of the kept tiles (drawn again when it shows). */
    private val dropper: () -> Unit = {
        dropTileNodes(all = true); dropFreeNodes(all = true)
        strip.discardDisplayList(); stripKeys.clear(); directKeys.clear()
        stripDirty = true
        invalidate()
    }
    /** A game was started: if this screen isn't showing (covered by the game or Now playing), it lets go too. */
    private val dropIfHidden: () -> Boolean = { (windowVisibility == View.VISIBLE && isShown).also { on -> if (!on) dropper() } }
    /** A picture the kept tiles were waiting for came: they're put together again (see [stripTile]). */
    private var stripArt = false
    private var stripMissed = false
    private var directMissed = false
    private var artEpoch = -1

    // ---- Speed: the tiles (all but the selected one) are recorded once into a picture kept on the
    // graphics chip. Sliding the grid just moves that picture; it's only drawn again when something
    // really changes (selection, pictures, filter, style …). The selected tile is drawn on its own (it pops).
    private val strip = android.graphics.RenderNode("tiles").apply { setUseCompositingLayer(true, null) }
    private var stripDirty = true
    private var stripFrom = 0
    private var stripTo = -1
    private var stripSel = -1
    private var stripZone: LauncherState.Zone? = null
    /**
     * Each tile of the strip (Scroll / Pages) also kept as its own little picture (slot → it): a new selection, or a
     * picture that came, then only draws again the tiles that look different (the one that was selected, the ones
     * whose picture came, Metro's selected column); the strip is put together from the rest as they are. Let go
     * of when anything else changes (the strip is "dirty") and when they leave the strip.
     */
    private class TileNode(val node: android.graphics.RenderNode) {
        var key = ""
        var selCol = false
        var gridRows = 0
        var left = 0
        var top = 0
        var right = 0
        var bottom = 0
        var missed = false
        /** The pictures it shows (their keys, see [Art.noting]). */
        var keys: List<String> = emptyList()
    }
    private val tileNodes = HashMap<Int, TileNode>()
    /** Free style: the same, per cell (games and apps; widgets are drawn into the strip each time). */
    private val freeNodes = HashMap<String, TileNode>()
    /** The pictures drawn straight into the strip (Free style's widgets). */
    private val stripKeys = ArrayList<String>()
    private var quiet = false
    private val tick = Runnable { quietInvalidate() }

    override fun invalidate() {
        if (!quiet) stripDirty = true
        super.invalidate()
    }

    /** Redraw for sliding / the selected tile's pop only: the other tiles stay as they are. */
    private fun quietInvalidate() {
        quiet = true
        invalidate()
        quiet = false
    }

    /** The same, on the next frame. */
    private fun nextFrame() {
        removeCallbacks(tick)
        postOnAnimation(tick)
    }

    var onLaunch: ((Item) -> Unit)? = null
    /** Long-press released without dragging: show the menu for this item. */
    var onLongPress: ((Item) -> Unit)? = null
    var onEmptyTap: (() -> Unit)? = null

    // ---- Free style ----
    private var free = false
    private var fl: FreeLayout? = null
    private val cellR = RectF()
    private val tileRect = RectF()
    /** Touch on a free layout: 0 nothing, 1 finger down on a tile (Edit), 2 moving it, 3 resizing (◢), 4 on a widget's ✕. */
    private var touchMode = 0
    private var touchCell: String? = null
    /** Held (long-press) while not editing: moving the finger now starts Edit with this tile; letting go shows its menu. */
    private var pressCell: String? = null
    /** The held tile started Edit itself (the Clock): letting go shows no menu. */
    private var pressQuiet = false
    private var activePointer = -1
    /** The tile a finger holds (its key), and which finger (Scroll / Pages without widgets). */
    private var dragKey: String? = null
    private var dragPointer = 0
    /** The finger that moved a tile was lifted while another one stays down: ignore the rest of this touch. */
    private var swallow = false
    private var downX = 0f
    private var downY = 0f
    private var grabX = 0f
    private var grabY = 0f
    private var edgeSince = 0L
    /** Scroll / Pages: where the widget was when its ◢ corner was taken. */
    private var baseL = 0f
    private var baseT = 0f
    private var stripRev = -1
    private var stripSelId: String? = null
    private var stripL = 0f
    private var stripR = -1f
    private val dash = Ui.paint(Paint.Style.STROKE)
    private val noteBg = Ui.paint()
    private val noteText = Ui.textPaint(bold = true)
    private val wText = Ui.textPaint(bold = true)
    private val wSub = Ui.textPaint(bold = false)
    /** The Clock widget's styles (Edit → a Clock → Look). */
    private val clockFace = ClockFace()
    private val minuteTick = Runnable { invalidate() }
    private val noteGone = Runnable { invalidate() }

    // ---- drag to move (long-press a tile, then drag it) ----
    private var dragIndex = -1
    private var dropIndex = -1
    private var dragX = 0f
    private var dragY = 0f
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragMoved = false
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop

    /** Scroll: the strip goes on after a flick. */
    private val glide = Glide(this, horizontal = true) { nextFrame() }
    private var stopping = false

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            stopping = glide.running
            glide.stop()
            scrollTarget = scroll
            flung = false
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            scroll = clamp(scroll + dx)
            scrollTarget = scroll
            quietInvalidate()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (paged) {
                // A quick swipe flips one page that way.
                if (abs(vx) < abs(vy) || abs(vx) < 600f) return false
                flung = true
                val from = if (vx < 0) Math.floor((scroll / width).toDouble()).toInt() + 1
                           else Math.ceil((scroll / width).toDouble()).toInt() - 1
                goToPage(from)
                return true
            }
            scrollTarget = scroll
            glide.flick(scroll, -vx, maxScroll())
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (SystemClock.uptimeMillis() < tapsOff) return true       // (a second tap right after one that opened something)
            if (stopping) return true           // (it only stopped the strip, still going after a flick)
            if (free) return freeTap(e)
            if (st.visible.isEmpty()) { onEmptyTap?.invoke(); return true }
            val i = hit(e.x, e.y)
            if (st.moving) {
                // Move mode (from the menu): tap where the tile should go.
                val to = if (i >= 0) i else slotAt(e.x, e.y)
                st.moveItem(st.selected, to)
                st.stopMoving()
                Sounds.ok()
                return true
            }
            if (i < 0) return false
            if (i == st.selected) st.selectedItem()?.let { tapsOff = SystemClock.uptimeMillis() + 400L; onLaunch?.invoke(it) }
            else if (st.select(i)) Sounds.move()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (free) { freeLongPress(e); return }
            if (st.moving) return
            val i = hit(e.x, e.y)
            if (i < 0) return
            st.select(i)
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            if (!st.canMove()) {
                st.visible.getOrNull(i)?.let { onLongPress?.invoke(it) }
                return
            }
            // Lift the tile: it now follows your finger.
            dragIndex = i
            dropIndex = i
            dragKey = st.visible.getOrNull(i)?.key
            dragPointer = e.getPointerId(0)
            dragX = e.x; dragY = e.y
            dragStartX = e.x; dragStartY = e.y
            dragMoved = false
            Sounds.fav()
            invalidate()
        }
    }).apply { setOnDoubleTapListener(null) }      // (else Android keeps the second of two quick taps, or a swipe right after a tap, to itself)
    private var tapsOff = 0L

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        st.addListener(this)
        Art.listeners.add(artListener)
        Art.keepers.add(keeper)
        Art.dropKept.add(dropper)
        Art.dropIfHidden.add(dropIfHidden)
    }

    override fun onDetachedFromWindow() {
        st.removeListener(this)
        Art.listeners.remove(artListener)
        Art.keepers.remove(keeper)
        Art.dropKept.remove(dropper)
        Art.dropIfHidden.remove(dropIfHidden)
        popAnim?.cancel()
        removeCallbacks(minuteTick)
        removeCallbacks(noteGone)
        if (FreeGrid.showPage === pageHook) FreeGrid.showPage = null
        if (FreeGrid.slide === slideHook) FreeGrid.slide = null
        dropTileNodes(all = true)
        dropFreeNodes(all = true)
        super.onDetachedFromWindow()
    }

    private val pageHook: (Int) -> Unit = { p -> showFreePage(p) }
    private val slideHook: (Int) -> Unit = { d -> slideFree(d) }

    // ---- layout -------------------------------------------------------------

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutGrid()

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) layoutGrid()
        else {
            // Hidden while a finger held a tile (a game opened, screen off …): it goes back where it was
            if (touchMode == 2 || touchMode == 3) { FreeGrid.cancelCarry(); FreeGrid.flowCancel() }
            touchMode = 0
            touchCell = null
            pressCell = null
        }
    }

    /** Lay out again and jump straight to the selected game (for a still picture of the grid, see StylePreviews). */
    fun settle() = layoutGrid()

    private fun layoutGrid() {
        if (width == 0 || height == 0) return
        stripDirty = true
        dropTileNodes(all = true)            // (made again when drawn)
        dropFreeNodes(all = true)
        stripKeys.clear()
        val apps = st.tab?.isApps == true
        val size = st.gridSize
        padY = 0f
        rows = if (dense) (if (apps) 4 else size.rows) else (if (apps) 3 else 2)
        laidSize = size
        gap = height * if (rows >= 3) 0.055f else 0.075f
        tile = (height - gap * (rows + 1)) / rows
        padX = gap * 2f
        paged = st.pagedGrid
        // Page style: as many whole columns as fit, centered on each page.
        cpp = max(1, ((width - padX * 2 + gap) / (tile + gap)).toInt())
        if (dense && !apps && size != LauncherState.GridSize.NORMAL) {
            // Big 2 × 3 / Compact 3 × 5 / Many 4 × 6: exactly that many across, as big as fits
            if (rows >= 4) gap = height * 0.04f
            padX = gap
            tile = min((height - gap * (rows + 1)) / rows, (width - padX * 2 - gap * (size.cols - 1)) / size.cols)
            cpp = size.cols
            padY = max(0f, (height - rows * tile - (rows + 1) * gap) / 2f)
        } else if (dense && !apps && cpp < 4) {
            // A taller grid (the filter row is gone): bigger games, still 4 across, less room at the sides
            padX = gap
            cpp = max(1, ((width - padX * 2 + gap) / (tile + gap)).toInt())
            if (cpp < 4) { tile = (width - padX * 2 - gap * 3) / 4; cpp = 4 }
        }
        pageMargin = (width - (cpp * tile + (cpp - 1) * gap)) / 2f
        cw = tile
        ch = tile
        // The Terminal's list / the Video store's tapes (Free style keeps the tiles' layout above, whatever the look)
        val tileRows = rows
        val tileCpp = cpp
        lay = layNow()
        look = Skins.cellLook(lay)
        if (lay != GridLay.TILES) layCells(size)
        // Both screens can have a grid; the D-pad follows the one you can see.
        if (windowVisibility == View.VISIBLE) {
            st.gridRows = rows
            st.gridList = lay == GridLay.LIST
        }
        // Free style: this grid's layout (top / bottom screen, rows, columns per page)
        free = freeNow()
        fl = if (free) freeLayout() else null
        if (windowVisibility == View.VISIBLE) {
            FreeGrid.setGeo(FreeGrid.Geo(!dense, tileRows, tileCpp))
            if (free) {
                FreeGrid.showPage = pageHook
                FreeGrid.slide = slideHook
            }
        }
        if (!free) touchMode = 0
        ensureVisible(animate = false)
    }

    /** Tiles, the Terminal's list or the Video store's tapes: only on the bottom screen, and never in Free style. */
    private fun layNow(): GridLay = if (dense && !freeNow()) Skins.lay() else GridLay.TILES

    private companion object {
        // Where things are, as parts of the grid's height. The list: room on top, the column names, the line at the bottom.
        const val LIST_TOP = 0.012f
        const val LIST_HEAD = 0.068f
        const val LIST_FOOT = 0.075f
        // The tapes: their top (room above to pull one up), their bottom (the shelf's top), the shelf, the line at the bottom
        const val SHELF_TOP = 0.092f
        const val SHELF_AT = 0.809f
        const val SHELF_PLANK = 0.0526f
        const val SHELF_FOOT_TOP = 0.885f
        const val SHELF_FOOT_BOTTOM = 0.96f
    }

    /** The list's rows / the tapes on a page, for each grid size (Big, Normal, Compact, Many). */
    private fun cellsFor(size: LauncherState.GridSize) = when (size) {
        LauncherState.GridSize.BIG -> 7
        LauncherState.GridSize.NORMAL -> 10
        LauncherState.GridSize.COMPACT -> 12
        LauncherState.GridSize.MANY -> 14
    }

    /**
     * Terminal: one list of files a page (always in pages: a page is one column of rows), the column names above it,
     * a line at the bottom. Video store: the tapes side by side in one row, standing on a shelf, room above them to
     * pull one up, a line at the bottom.
     */
    private fun layCells(size: LauncherState.GridSize) {
        val n = cellsFor(size)
        if (lay == GridLay.LIST) {
            rows = n
            paged = true
            cpp = 1
            gap = max(2f, height * 0.0025f)
            padX = width * 0.024f
            padY = height * (LIST_TOP + LIST_HEAD)
            cw = width - padX * 2
            ch = max(1f, (height * (1f - LIST_FOOT) - padY - gap * (rows + 1)) / rows)
        } else {
            rows = 1
            cpp = n
            gap = width * 0.0113f
            padX = width * 0.046f
            padY = height * SHELF_TOP - gap
            cw = max(1f, (width - padX * 2 - gap * (n - 1)) / n)
            ch = max(1f, height * (SHELF_AT - SHELF_TOP))
        }
        tile = min(cw, ch)
        pageMargin = (width - (cpp * cw + (cpp - 1) * gap)) / 2f
    }

    /** Drawn from cells: Free style, or Scroll / Pages of a list with widgets. */
    private fun freeNow(): Boolean = FreeGrid.on && FreeGrid.editableTab(st.tab) || FreeGrid.hasFlow(st.tab, !dense)
    private fun freeLayout(): FreeLayout? = st.tab?.let { FreeGrid.layoutFor(it, !dense, rows, cpp) }

    private val columns get() = (st.visible.size + rows - 1) / rows
    private fun colX(col: Int) =
        if (paged) pageOfCol(col) * width + pageMargin + (col % cpp) * (cw + gap)
        else padX + col * (cw + gap)
    private fun rowY(row: Int) = padY + gap + row * (ch + gap)
    private fun contentWidth(): Float {
        if (paged) return pages * width.toFloat()
        // Free style Scroll: always two empty columns at the end, to drop tiles there (with widgets: one while you drag)
        val f = fl
        val n = if (!free) columns else (f?.usedCols ?: 0) + if (f?.flow == true) (if (FreeGrid.fcarry != null) 1 else 0) else 2
        return padX * 2 + n * (if (free) tile else cw) + max(0, n - 1) * gap
    }
    private fun maxScroll() = max(0f, contentWidth() - width)
    private fun clamp(v: Float) = v.coerceIn(0f, maxScroll())

    /** Column under an x position on screen (can be a fraction; -1 = in a page's side margin). */
    private fun colAt(x: Float): Float {
        val ax = x + scroll
        if (!paged) return (ax - padX) / (cw + gap)
        val page = Math.floor((ax / width).toDouble()).toInt().coerceAtLeast(0)
        val local = (ax - page * width - pageMargin) / (cw + gap)
        if (local < 0f || local >= cpp) return -1f
        return page * cpp + local
    }

    /** Page style: slide to a page and select its first game (so the D-pad and top screen follow). */
    private fun goToPage(p: Int) {
        val page = p.coerceIn(0, pages - 1)
        scrollTarget = page * width.toFloat()
        if (free) {
            val l = fl
            if (l != null && FreeGrid.carry == null && FreeGrid.fcarry == null) {
                val id = FreeGrid.selectedId(l)
                val cur = l.shown.firstOrNull { it.id == id }
                if (cur == null || cur.p != page) FreeGrid.firstOnPage(l, page)?.let { if (FreeGrid.selectCell(l, it)) Sounds.move() }
            }
            nextFrame()
            return
        }
        val first = page * cpp * rows
        // (Move mode: the tile you're moving stays the one selected; the next tap says where it goes)
        if (!st.moving && pageOfCol(st.selected / rows) != page && first < st.visible.size) {
            if (st.select(first)) Sounds.move()
        }
        nextFrame()
    }

    private fun ensureVisible(animate: Boolean) {
        if (tile <= 0f) return
        if (free) {
            val l = fl ?: return
            if (touchMode == 2) return                      // the finger decides where the grid is
            val id = FreeGrid.selectedId(l)
            val cl = l.shown.firstOrNull { it.id == id }
            if (cl != null) {
                if (paged) scrollTarget = cl.p.coerceIn(0, pages - 1) * width.toFloat()
                else {
                    rectOf(cl, cellR)
                    val margin = tile * 0.6f
                    var t = scrollTarget
                    if (cellR.left - margin < t) t = cellR.left - margin
                    if (cellR.right + margin > t + width) t = cellR.right + margin - width
                    scrollTarget = clamp(t)
                }
            } else scrollTarget = clamp(scrollTarget)
            if (!animate) scroll = scrollTarget
            nextFrame()
            return
        }
        if (paged) {
            scrollTarget = pageOfCol(st.selected / rows).coerceIn(0, pages - 1) * width.toFloat()
            if (!animate) scroll = scrollTarget
            nextFrame()
            return
        }
        val x = colX(st.selected / rows)
        val margin = min(cw, ch) * 0.6f
        var t = scrollTarget
        if (x - margin < t) t = x - margin
        if (x + cw + margin > t + width) t = x + cw + margin - width
        scrollTarget = clamp(t)
        if (!animate) scroll = scrollTarget
        nextFrame()
    }

    private fun hit(x: Float, y: Float): Int {
        val fc = colAt(x)
        if (fc < 0f || y - padY - gap < 0) return -1
        val col = fc.toInt()
        val row = ((y - padY - gap) / (ch + gap)).toInt()
        if (row >= rows) return -1
        val inX = (fc - col) * (cw + gap) <= cw
        val inY = (y - padY - gap) - row * (ch + gap) <= ch
        val i = col * rows + row
        return if (inX && inY && i < st.visible.size) i else -1
    }

    // ---- controller movement -------------------------------------------------

    // ---- state callbacks -----------------------------------------------------

    override fun onItemsChanged() {
        val id = st.tab?.id
        // Another list, or not the same tile there, while a finger holds one: it's let go, nothing moves
        if (dragIndex >= 0 && (id != shownTab || st.visible.getOrNull(dragIndex)?.key != dragKey || dropIndex >= st.visible.size)) dragIndex = -1
        if (id != shownTab) {
            // New tab: start at its selected tile without a long slide.
            shownTab = id
            scrollTarget = 0f
            scroll = 0f
        }
        layoutGrid()
        invalidate()
    }

    override fun onSelectionChanged() {
        ensureVisible(animate = true)
        popAnim?.cancel()
        popAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            interpolator = OvershootInterpolator(2.2f)
            addUpdateListener { pop = it.animatedValue as Float; quietInvalidate() }
            start()
        }
    }

    /** Moving between the games, filters and dock: only the selected tile's ring changes (the strip sees the zone). */
    override fun onZoneChanged() = quietInvalidate()

    override fun onStyleChanged() {
        // Settings: Pages ↔ Scroll ↔ Free style, grid size, the bottom look (tiles, the Terminal's list, the Video store's tapes)
        val l = layNow()
        if (paged != (st.pagedGrid || l == GridLay.LIST) || laidSize != st.gridSize || free != freeNow() || lay != l) layoutGrid()
        else if (free) fl = freeLayout()
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (free) return onTouchFree(event)
        if (dragIndex >= 0) {
            // (Only the finger that holds the tile moves it and lets it go)
            val lifted = event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.actionIndex) == dragPointer
            when (if (lifted) MotionEvent.ACTION_UP else event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val f = event.findPointerIndex(dragPointer)
                    if (f < 0) return true
                    dragX = event.getX(f); dragY = event.getY(f)
                    if (!dragMoved && (abs(dragX - dragStartX) > slop || abs(dragY - dragStartY) > slop)) dragMoved = true
                    val d = slotAt(dragX, dragY)
                    if (d != dropIndex) { dropIndex = d; Sounds.move() }
                    postInvalidateOnAnimation()
                }
                MotionEvent.ACTION_UP -> {
                    val from = dragIndex
                    val to = dropIndex
                    dragIndex = -1
                    if (dragMoved) {
                        if (to != from) { st.moveItem(from, to); Sounds.ok() }
                    } else {
                        st.visible.getOrNull(from)?.let { onLongPress?.invoke(it) }
                    }
                    invalidate()
                }
                MotionEvent.ACTION_CANCEL -> { dragIndex = -1; invalidate() }
            }
            return true
        }
        val used = gestures.onTouchEvent(event)
        if (paged && !flung && dragIndex < 0 &&
            (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)) {
            // Let go mid-way: settle on the nearest page.
            val p = currentPage()
            if (abs(scroll - p * width) > 1f) goToPage(p)
        }
        return used || super.onTouchEvent(event)
    }

    /** Grid slot under a finger position (clamped to the list). */
    private fun slotAt(x: Float, y: Float): Int {
        val n = st.visible.size
        if (n == 0) return 0
        val fc = if (paged) {
            val ax = x + scroll
            val page = Math.floor((ax / width).toDouble()).toInt().coerceAtLeast(0)
            page * cpp + ((ax - page * width - pageMargin + gap / 2) / (cw + gap)).coerceIn(0f, cpp - 1f)
        } else (x + scroll - padX + gap / 2) / (cw + gap)
        val col = fc.toInt().coerceIn(0, max(0, columns - 1))
        val row = ((y - padY - gap / 2) / (ch + gap)).toInt().coerceIn(0, rows - 1)
        return (col * rows + row).coerceIn(0, n - 1)
    }

    /** While dragging near the left/right edge, scroll the grid. */
    private fun edgeScroll() {
        if (dragIndex < 0 || !dragMoved) return
        val edge = width * 0.1f
        if (paged) {
            // Hold a tile at the edge: flip to the next / previous page (not too fast).
            val now = android.os.SystemClock.uptimeMillis()
            val p = Math.round(scrollTarget / width)
            if (now - lastFlip > 700) {
                val to = if (dragX < edge) p - 1 else if (dragX > width - edge) p + 1 else p
                if (to != p && to in 0 until pages) {
                    scrollTarget = to * width.toFloat()
                    lastFlip = now
                    Sounds.move()
                }
            }
            if (dragX < edge || dragX > width - edge || abs(scrollTarget - scroll) > 0.5f) {
                dropIndex = slotAt(dragX, dragY)
                postInvalidateOnAnimation()
            }
            return
        }
        val speed = (if (look == null) tile else width * 0.15f) * 0.08f
        val before = scroll
        if (dragX < edge) scroll = clamp(scroll - speed)
        else if (dragX > width - edge) scroll = clamp(scroll + speed)
        scrollTarget = scroll
        if (scroll != before) {
            dropIndex = slotAt(dragX, dragY)
            postInvalidateOnAnimation()
        }
    }

    // ---- drawing -------------------------------------------------------------

    /**
     * Everything the grid draws stays inside its own edges, as always, except the selected tile ([overGrid]):
     * its ring and marks (a big tile in the top row) may reach over the filter row above, never cut.
     */
    override fun onDraw(c: Canvas) {
        gridClip = c.save()
        c.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        try { drawGrid(c) } finally { c.restoreToCount(gridClip) }
    }
    private var gridClip = 0

    /** Draws [draw] without the grid's own edges (the selected tile), then back inside them. */
    private inline fun overGrid(c: Canvas, draw: () -> Unit) {
        c.restoreToCount(gridClip)
        try { draw() } finally {
            gridClip = c.save()
            c.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        }
    }

    private fun drawGrid(c: Canvas) {
        glide.next(scrollTarget)?.let { scroll = clamp(it); scrollTarget = it }
        val diff = scrollTarget - scroll
        if (abs(diff) > 0.5f) {
            scroll += diff * 0.22f
            nextFrame()
        } else {
            scroll = scrollTarget
        }

        if (free != freeNow() || lay != layNow()) layoutGrid()     // a list got its first widget / lost its last one
        if (free) { drawFree(c); return }

        val list = st.visible
        if (list.isEmpty()) {
            drawEmpty(c)
            return
        }

        edgeScroll()
        st.gridSelSlot = st.selected
        val mixed = st.tab?.mixed == true
        look?.let { drawUnder(c, it) }
        val step = cw + gap
        val firstCol: Int
        val lastCol: Int
        if (paged) {
            val p0 = Math.floor((scroll / width).toDouble()).toInt().coerceAtLeast(0)
            firstCol = p0 * cpp
            // (the next page too, for a short slide; while a game is up there only what you see)
            val seen = if (GameMode.on && scroll == p0 * width.toFloat()) 1 else 2
            lastCol = min(columns - 1, (p0 + seen) * cpp - 1)
        } else {
            firstCol = max(0, ((scroll - padX) / step).toInt())
            lastCol = min(columns - 1, ((scroll + width) / step).toInt() + 1)
        }
        val dragging = dragIndex >= 0
        val sel = st.selected
        artEpoch = Art.epoch
        artGameRev = Art.gameRev
        directKeys.clear()
        val noted = Art.noting
        Art.noting = directKeys         // (the kept tiles note their own, see [record])
        if (!dragging && c.isHardwareAccelerated) {
            drawStrip(c, list, firstCol, lastCol, sel, mixed)
            Art.missed = false
        } else {
            // Dragging a tile (everything moves around it): draw them all as they are now.
            stripDirty = true
            stripMissed = false
            Art.missed = false
            for (col in firstCol..lastCol) {
                for (row in 0 until rows) {
                    val slot = col * rows + row
                    if (slot >= list.size) break
                    val i = if (dragging) Ui.slotItem(slot, dragIndex, dropIndex) else slot
                    if (i < 0) { drawDropHole(c, colX(col) - scroll, rowY(row)); continue }
                    if (!dragging && i == sel) continue
                    drawTile(c, list[i], colX(col) - scroll, rowY(row), 1f, false, mixed, index = slot)
                }
            }
        }
        if (dragging) {
            // The lifted tile follows the finger, a bit bigger (a row / a tape: as it is, it shows it's lifted itself).
            list.getOrNull(dragIndex)?.let { drawTile(c, it, dragX - cw / 2, dragY - ch / 2, if (look == null) 1.12f else 1f, true, mixed, lifted = true) }
        } else if (sel in list.indices) {
            // Selected tile last, so its ring sits above its neighbours.
            val moving = st.moving
            val lift = moving && look == null
            overGrid(c) {
                drawTile(c, list[sel], colX(sel / rows) - scroll, rowY(sel % rows) - if (lift) tile * 0.06f else 0f,
                    if (lift) 1.1f else 1f + 0.07f * pop * popK(), true, mixed, lifted = moving, index = sel)
            }
        }
        directMissed = Art.missed
        Art.noting = noted
        val lk = look
        if (lk != null) drawFooter(c, lk, list)
        else if (paged) drawPageDots(c) else drawScrollBar(c)
    }

    /** What stays in place under the rows / tapes: the column names above the list, the shelf under the tapes. */
    private fun drawUnder(c: Canvas, lk: CellLook) {
        headR.setEmpty()
        baseR.setEmpty()
        if (lay == GridLay.LIST) headR.set(pageMargin, height * LIST_TOP, width - pageMargin, padY)
        else {
            val top = rowY(0) + ch
            baseR.set(0f, top, width.toFloat(), top + height * SHELF_PLANK)
        }
        lk.under(c, headR, baseR)
    }

    /** The line at the bottom of the list / under the shelf (the selected one, the page). */
    private fun drawFooter(c: Canvas, lk: CellLook, list: List<Item>) {
        if (lay == GridLay.LIST) footR.set(pageMargin, height * (1f - LIST_FOOT), width - pageMargin, height.toFloat())
        else footR.set(padX, height * SHELF_FOOT_TOP, width - padX, height * SHELF_FOOT_BOTTOM)
        val screens = if (paged) pages else Math.ceil((contentWidth() / width).toDouble()).toInt().coerceAtLeast(1)
        val page = (Math.round(scroll / width) + 1).coerceIn(1, screens)
        val sel = st.selected
        lk.footer(c, footR, list.getOrNull(sel), sel, list.size, page, screens)
    }

    /**
     * The tiles around what you see (a bit more on each side, so a short slide needs no redraw), all
     * but the selected one, kept as one picture; shown shifted by the scroll.
     */
    private fun drawStrip(c: Canvas, list: List<Item>, firstCol: Int, lastCol: Int, sel: Int, mixed: Boolean) {
        val zone = st.zone
        if (stripDirty || zone != stripZone) dropTileNodes(all = true)      // anything may look different now
        if (stripDirty || stripArt || sel != stripSel || zone != stripZone || firstCol < stripFrom || lastCol > stripTo || !strip.hasDisplayList()) {
            stripDirty = false
            stripArt = false
            stripSel = sel
            stripZone = zone
            // Up to about twice the screen's width in all (a picture that size is quick to keep)
            val step = cw + gap
            val shown = colX(lastCol) + cw - colX(firstCol)
            val more = if (GameMode.on) (if (paged) 0 else 1) else ((width * 2.2f - shown) / step / 2f).toInt().coerceIn(0, 6)
            stripFrom = max(0, firstCol - more)
            stripTo = min(columns - 1, lastCol + more)
            val m = min(cw, ch) * 0.5f
            val left = Math.floor((colX(stripFrom) - m).toDouble()).toFloat()   // room for lines / shadows
            val right = Math.ceil((colX(stripTo) + cw + m).toDouble()).toFloat()
            strip.setPosition(left.toInt(), 0, right.toInt(), height)
            var missed = false
            val rc = strip.beginRecording()
            try {
                rc.translate(-left, 0f)
                val selCol = if (sel >= 0) sel / rows else (firstCol + lastCol) / 2
                for (col in stripFrom..stripTo) {
                    // Pictures load nearest the selected tile first, then the ones off the screen's edges
                    Art.rank = if (col in firstCol..lastCol) 1 + min(20, abs(col - selCol))
                        else 30 + min(100, if (col < firstCol) firstCol - col else col - lastCol)
                    for (row in 0 until rows) {
                        val slot = col * rows + row
                        if (slot >= list.size) break
                        if (slot == sel) continue
                        if (stripTile(rc, list[slot], col, row, slot, mixed)) missed = true
                    }
                }
            } finally {
                Art.rank = 0
                strip.endRecording()
            }
            dropTileNodes(all = false)
            stripMissed = missed
        }
        c.save()
        c.translate(-Math.round(scroll).toFloat(), 0f)       // whole pixels: the kept picture stays sharp
        c.drawRenderNode(strip)
        c.restore()
    }

    /**
     * One tile that isn't selected, into the strip being made ([rc]), from its own kept picture; that's made again
     * only if the tile looks different now. Returns true if a picture it shows is still loading.
     */
    private fun stripTile(rc: Canvas, item: Item, col: Int, row: Int, slot: Int, mixed: Boolean): Boolean {
        val x = colX(col)
        val y = rowY(row)
        // Besides its item, a tile shows whether it's in the selected one's column (Metro's line; worked out as it does)
        val gr = max(1, st.gridRows)
        val selCol = slot / gr == st.gridSelSlot / gr
        val m = min(cw, ch) * 0.5f
        val l = Math.floor((x - m).toDouble()).toInt()        // room for rings, shadows and lines around it
        val t = Math.floor((y - m).toDouble()).toInt()
        val r = Math.ceil((x + cw + m).toDouble()).toInt()
        val b = Math.ceil((y + ch + m).toDouble()).toInt()
        var n = tileNodes[slot]
        if (n == null || n.missed || n.key != item.key || n.selCol != selCol || n.gridRows != st.gridRows ||
            n.left != l || n.top != t || n.right != r || n.bottom != b || !n.node.hasDisplayList()) {
            if (n == null) { n = TileNode(android.graphics.RenderNode("tile")); tileNodes[slot] = n }
            record(n, l, t, r, b) { nc -> drawTile(nc, item, x, y, 1f, false, mixed, index = slot) }
            n.key = item.key; n.selCol = selCol; n.gridRows = st.gridRows
        }
        rc.drawRenderNode(n.node)
        return n.missed
    }

    /** Records [n] again at [l] [t] [r] [b] with [draw] (grid positions), noting the pictures it shows. */
    private fun record(n: TileNode, l: Int, t: Int, r: Int, b: Int, draw: (Canvas) -> Unit) {
        n.node.setPosition(l, t, r, b)
        n.node.setClipToBounds(false)
        val keys = ArrayList<String>()
        val before = Art.noting
        Art.noting = keys
        Art.missed = false
        val nc = n.node.beginRecording()
        try {
            nc.translate(-l.toFloat(), -t.toFloat())
            draw(nc)
        } finally {
            n.node.endRecording()
            Art.noting = before
        }
        n.missed = Art.missed
        n.keys = keys
        n.left = l; n.top = t; n.right = r; n.bottom = b
    }

    /** One game's pictures changed: the kept tiles that show it are made again. */
    private fun dropShowing(path: String?) {
        if (path == null) return
        for (m in listOf(tileNodes, freeNodes)) {
            val it = m.values.iterator()
            while (it.hasNext()) {
                val n = it.next()
                if (n.keys.any { k -> Art.pathOf(k) == path }) { n.node.discardDisplayList(); it.remove() }
            }
        }
        // (widgets drawn into the strip are drawn again with it)
    }

    /** Free style: lets go of the kept cells, all of them or the ones the strip didn't use this time ([freeSeen]). */
    private fun dropFreeNodes(all: Boolean) {
        val it = freeNodes.entries.iterator()
        while (it.hasNext()) {
            val (id, n) = it.next()
            if (all || id !in freeSeen) { n.node.discardDisplayList(); it.remove() }
        }
    }
    /** The cells the Free style strip drew from kept pictures this time. */
    private val freeSeen = HashSet<String>()

    /** Lets go of the kept tiles: all of them, or the ones that left the strip (and the pictures they hold). */
    private fun dropTileNodes(all: Boolean) {
        val it = tileNodes.entries.iterator()
        while (it.hasNext()) {
            val (slot, n) = it.next()
            val col = slot / max(1, rows)
            if (all || col < stripFrom || col > stripTo) { n.node.discardDisplayList(); it.remove() }
        }
    }

    /** Page style: one dot per page under the grid; the current page is a longer, colored dot. */
    private fun drawPageDots(c: Canvas) {
        val n = pages
        if (n <= 1) return
        // (Smaller when there are so many pages that they wouldn't fit)
        val r = min((gap * 0.13f).coerceAtLeast(3f), (width - gap) / ((n - 1) * 3.4f + 4.5f))
        val space = r * 3.4f
        val activeW = r * 4.5f
        val y = height - gap * 0.45f
        val at = (scroll / width).coerceIn(0f, n - 1f)      // follows the slide smoothly
        // Total width: n dots, one of them stretched
        val total = (n - 1) * space + activeW
        var x = (width - total) / 2f
        for (i in 0 until n) {
            val k = (1f - abs(at - i)).coerceIn(0f, 1f)      // 1 = this page
            val w = r * 2 + (activeW - r * 2) * k
            barPaint.color = if (k > 0.5f) Skins.hi() else dotOff()
            if (k in 0.01f..0.99f) barPaint.color = blend(dotOff(), Skins.hi(), k)
            rect.set(x, y - r, x + w, y + r)
            c.drawRoundRect(rect, r, r, barPaint)
            x += w + (space - r * 2)
        }
    }

    /** How much the selected tile grows: 1, or 0 for a skin that shows the selection its own way (a tape pulled out). */
    private fun popK(): Float = if (look != null || Skins.bottom()?.pops == false) 0f else 1f

    /** Unlit page dot / scroll track: dark on light backgrounds, a soft white on dark skins (space, water); the skin's own solid one if it has one. */
    private fun dotOff(): Int = Skins.bottom()?.let { it.line ?: if (it.light) 0x33000000 else 0x40FFFFFF }
        ?: if (st.boardLook) Board.EDGE else if (st.darkUi) 0x40FFFFFF else Palette.shadow()

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t).toInt() shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }

    private fun drawEmpty(c: Canvas) {
        emptyPaint.color = Skins.gridText()
        emptyPaint.textSize = height * if (dense) 0.06f else 0.075f
        emptySmall.color = Skins.gridSubText()
        emptySmall.textSize = height * if (dense) 0.04f else 0.05f
        val (big, small) = when {
            Db.hold -> "Your games are safe" to "Is the phone full? Free some space, then restart it"
            st.tab?.isApps == true && st.allApps.isNotEmpty() -> "All apps are hidden" to "Settings → Home & system → Choose which apps show"
            st.tab?.isApps == true -> "Loading apps…" to ""
            st.tab?.id == Tab.FAVS && st.games.isNotEmpty() -> "No favorites yet" to "Press Y on a game to add it"
            !st.hasFileAccess -> "Allow file access" to "Tap here so Twin can find your games"
            st.scanning -> "Looking for games…" to ""
            else -> "No games yet" to "START → Games & folders → + Add a folder"
        }
        Ui.textCentered(c, big, width / 2f, height * 0.44f, emptyPaint)
        if (small.isNotEmpty()) Ui.textCentered(c, small, width / 2f, height * 0.58f, emptySmall)
    }

    private fun drawDropHole(c: Canvas, x: Float, y: Float) {
        val s = min(cw, ch)
        ringPaint.color = if (look != null) Skins.hi() else (Skins.hi() and 0x00FFFFFF) or (0x99 shl 24)
        ringPaint.strokeWidth = s * 0.025f
        rect.set(x + s * 0.04f, y + s * 0.04f, x + cw - s * 0.04f, y + ch - s * 0.04f)
        val hr = if (look != null) 0f else rect.width() * st.cornerFrac
        c.drawRoundRect(rect, hr, hr, ringPaint)
    }


    /**
     * Departure-board tile: the whole picture, nothing drawn over it (a game without box art shows its
     * card with the system and the name), slightly rounded corners, a thin grey edge, and a yellow frame
     * on the selected one. [b] is the tile (any shape), [unit] one grid cell's size (corners, edges).
     */
    private fun drawBoardTile(c: Canvas, item: Item, b: RectF, sel: Boolean, mixed: Boolean, unit: Float) {
        val r = min(unit * st.cornerFrac, unit * 0.06f)
        val half = min(b.width(), b.height()) / 2f
        when (item) {
            is FolderItem -> TileDraw.folder(c, item, b, r)
            is GameItem -> TileDraw.game(c, item.game, b, r, badge = mixed, title = true, shaped = true)
            is AppItem -> {
                cardPaint.color = Board.CELL
                c.drawRoundRect(b, r, r, cardPaint)
                item.app.icon?.let {
                    val ih = half * 0.64f
                    dst.set(b.centerX() - ih, b.centerY() - ih, b.centerX() + ih, b.centerY() + ih)
                    c.drawBitmap(it, null, dst, iconPaint)
                }
            }
        }
        ringPaint.color = if (sel) (if (st.zone == LauncherState.Zone.GRID) Board.YELLOW else (Board.YELLOW and 0x00FFFFFF) or (0x59 shl 24)) else Board.EDGE
        ringPaint.strokeWidth = if (sel) tile * 0.035f else max(1.5f, tile * 0.008f)
        val o = if (sel) tile * 0.045f else 0f
        rect.set(b.left - o, b.top - o, b.right + o, b.bottom + o)
        c.drawRoundRect(rect, r + o, r + o, ringPaint)
        if (st.isFavorite(item) && st.tab?.id != Tab.FAVS) {
            val sr = half * 0.13f
            val sx = b.right - sr * 1.9f
            val sy = b.top + sr * 1.9f
            badgePaint.color = Board.BG
            c.drawCircle(sx, sy, sr * 1.45f, badgePaint)
            badgePaint.color = Board.YELLOW
            Ui.star(starPath, sx, sy, sr)
            c.drawPath(starPath, badgePaint)
        }
    }

    private fun drawTile(c: Canvas, item: Item, x: Float, y: Float, scale: Float, sel: Boolean, mixed: Boolean, lifted: Boolean = false, index: Int = -1) {
        val cx = x + cw / 2f
        val cy = y + ch / 2f
        val hw = cw * scale / 2f
        val hh = ch * scale / 2f
        tileRect.set(cx - hw, cy - hh, cx + hw, cy + hh)
        drawItem(c, item, tileRect, sel, mixed, lifted, index, tile * scale)
    }

    /**
     * One tile in [b] (any shape: Free style tiles can be 2×1, 1×2, 2×2), in the look in use.
     * [unit] = one grid cell's size, for corners, shadows and rings (so a big tile isn't rounder than the others).
     */
    private fun drawItem(c: Canvas, item: Item, b: RectF, sel: Boolean, mixed: Boolean, lifted: Boolean, index: Int, unit: Float) {
        look?.let { it.cell(c, item, RectF(b), sel, st.zone == LauncherState.Zone.GRID, mixed, lifted); return }
        if (st.boardLook) { drawBoardTile(c, item, b, sel, mixed, unit); return }
        Skins.bottom()?.let { skin ->
            skin.tile(c, item, RectF(b), sel, st.zone == LauncherState.Zone.GRID, mixed, index)
            return
        }
        // Corner roundness from Settings, in % (0 = square, 100 = circle)
        val r = unit * st.cornerFrac
        val half = min(b.width(), b.height()) / 2f

        shadowPaint.color = if (lifted) 0x40000000 else Palette.shadow()
        val drop = tile * if (lifted) 0.1f else if (sel) 0.05f else 0.03f
        rect.set(b.left, b.top + drop, b.right, b.bottom + drop)
        c.drawRoundRect(rect, r, r, shadowPaint)

        when (item) {
            is FolderItem -> TileDraw.folder(c, item, b, r)
            is GameItem -> TileDraw.game(c, item.game, b, r, badge = mixed, shaped = true)
            is AppItem -> {
                cardPaint.color = Palette.card()
                c.drawRoundRect(b, r, r, cardPaint)
                item.app.icon?.let {
                    val ih = half * 0.64f
                    dst.set(b.centerX() - ih, b.centerY() - ih, b.centerX() + ih, b.centerY() + ih)
                    c.drawBitmap(it, null, dst, iconPaint)
                }
            }
        }

        if (sel) {
            ringPaint.color = if (st.zone == LauncherState.Zone.GRID) st.accent else (st.accent and 0x00FFFFFF) or (0x59 shl 24)
            ringPaint.strokeWidth = tile * 0.04f
            val o = tile * 0.05f
            rect.set(b.left - o, b.top - o, b.right + o, b.bottom + o)
            c.drawRoundRect(rect, r + o, r + o, ringPaint)
        }

        if (st.isFavorite(item) && st.tab?.id != Tab.FAVS) {
            val sr = half * 0.15f
            val sx = b.right - sr * 1.8f
            val sy = b.top + sr * 1.8f
            badgePaint.color = Palette.card()
            c.drawCircle(sx, sy, sr * 1.45f, badgePaint)
            badgePaint.color = st.accent
            Ui.star(starPath, sx, sy, sr)
            c.drawPath(starPath, badgePaint)
        }
    }

    private fun drawScrollBar(c: Canvas) {
        val max = maxScroll()
        if (max <= 0f) return
        val trackW = width * 0.2f
        val h = gap * 0.14f
        val y = height - gap * 0.4f
        val x0 = (width - trackW) / 2f
        barPaint.color = dotOff()
        rect.set(x0, y - h / 2, x0 + trackW, y + h / 2)
        c.drawRoundRect(rect, h, h, barPaint)
        val thumbW = max(h * 3, trackW * (width / contentWidth()))
        val tx = x0 + (trackW - thumbW) * (scroll / max)
        barPaint.color = Skins.hi()
        rect.set(tx, y - h / 2, tx + thumbW, y + h / 2)
        c.drawRoundRect(rect, h, h, barPaint)
    }

    // ============================================================================ Free style

    /** Where tile [cl] is on the strip (scroll not applied). */
    private fun rectOf(cl: Cell, out: RectF): RectF {
        val x = if (paged) cl.p * width + pageMargin + cl.c * (tile + gap) else padX + cl.c * (tile + gap)
        val y = padY + gap + cl.r * (tile + gap)
        out.set(x, y, x + cl.w * (tile + gap) - gap, y + cl.h * (tile + gap) - gap)
        return out
    }

    private fun scaleAround(r: RectF, s: Float) {
        val cx = r.centerX()
        val cy = r.centerY()
        val hw = r.width() / 2f * s
        val hh = r.height() / 2f * s
        r.set(cx - hw, cy - hh, cx + hw, cy + hh)
    }

    private var itemsRef: List<Item>? = null
    private val itemByKey = HashMap<String, Item>()
    private fun itemFor(id: String): Item? {
        val v = st.visible
        if (v !== itemsRef) {
            itemsRef = v
            itemByKey.clear()
            for (it in v) itemByKey[it.key] = it
        }
        return itemByKey[id]
    }

    private val widgetItems = HashMap<String, GameItem>()
    private fun gameItem(g: Game): GameItem = widgetItems[g.key]?.takeIf { it.game === g }
        ?: GameItem(g).also { if (widgetItems.size > 64) widgetItems.clear(); widgetItems[g.key] = it }

    /** A 1×1 tile's grid slot (column × rows + row, as in the other grid styles; the Metro map's lines), −1 for big tiles. */
    private fun slotOf(cl: Cell): Int = if (cl.w == 1 && cl.h == 1) ((if (paged) cl.p * cpp else 0) + cl.c) * rows + cl.r else -1

    /** The tile under a finger (screen coordinates). */
    private fun hitCell(l: FreeLayout, x: Float, y: Float): Cell? {
        val ax = x + scroll
        for (cl in l.shown) if (rectOf(cl, cellR).contains(ax, y)) return cl
        return null
    }

    /** The ◢ resize corner under a finger (Edit), the nearest one. */
    private fun handleAt(l: FreeLayout, x: Float, y: Float): Cell? {
        val ax = x + scroll
        val reach = tile * 0.22f
        var best: Cell? = null
        var bd = reach * reach
        for (cl in l.shown) {
            rectOf(cl, cellR)
            val dx = ax - (cellR.right - tile * 0.02f)
            val dy = y - (cellR.bottom - tile * 0.02f)
            val d = dx * dx + dy * dy
            if (d < bd) { bd = d; best = cl }
        }
        return best
    }

    /** A widget's ✕ (remove) under a finger (Edit). */
    private fun removeAt(l: FreeLayout, x: Float, y: Float): Cell? {
        val ax = x + scroll
        val reach = tile * 0.2f
        var best: Cell? = null
        var bd = reach * reach
        for (cl in l.shown) {
            if (cl.widget == null) continue
            rectOf(cl, cellR)
            val dx = ax - (cellR.right - tile * 0.02f)
            val dy = y - (cellR.top + tile * 0.02f)
            val d = dx * dx + dy * dy
            if (d < bd) { bd = d; best = cl }
        }
        return best
    }

    private fun freeTap(e: MotionEvent): Boolean {
        val l = fl ?: return false
        val cl = hitCell(l, e.x, e.y)
        if (FreeGrid.fcarry != null) {
            // Carrying with the D-pad: drop. Move (from the menu): first to the spot you tapped
            if (FreeGrid.flowMoving) {
                val s = tile + gap
                val r = floor((e.y - padY - gap / 2) / s).toInt()
                if (paged) {
                    val p = Math.round(scrollTarget / width).coerceIn(0, FreeGrid.flowMaxPage())
                    FreeGrid.flowDragTo(p, floor((e.x + scroll - p * width - pageMargin + gap / 2) / s).toInt(), r)
                } else FreeGrid.flowDragTo(0, floor((e.x + scroll - padX + gap / 2) / s).toInt(), r)
            }
            FreeGrid.flowDrop()
            Sounds.ok()
            return true
        }
        if (st.moving && l.flow) {
            // Move mode (from the menu), among widgets: tap where the tile should go
            val n = st.visible.size
            val to = when {
                cl == null -> n - 1
                cl.widget == null -> st.visible.indexOfFirst { it.key == cl.id }
                else -> FreeGrid.itemsBefore(l, cl).coerceAtMost(n - 1)
            }
            if (to >= 0) st.moveItem(st.selected, to)
            st.stopMoving()
            Sounds.ok()
            return true
        }
        if (cl == null) {
            if (l.shown.isEmpty()) onEmptyTap?.invoke()
            return true
        }
        if (FreeGrid.editingHere(l) || FreeGrid.flowEditingHere(l)) { if (FreeGrid.selectCell(l, cl)) Sounds.move(); return true }
        if (!FreeGrid.ringCan(l, cl)) {
            // The Clock outside Edit: the ring skips it, a tap just tells the time
            val time = android.text.format.DateFormat.format(
                if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", java.util.Date()).toString()
            FreeGrid.note("It's $time")
            return true
        }
        if (cl.id == FreeGrid.selectedId(l)) {
            tapsOff = SystemClock.uptimeMillis() + 400L
            if (cl.widget != null) FreeGrid.openWidget(context) else itemFor(cl.id)?.let { onLaunch?.invoke(it) }
        } else if (FreeGrid.selectCell(l, cl)) Sounds.move()
        return true
    }

    /** Hold a tile: it lifts. Move the finger to start Edit with it; let go to get its menu (as before). */
    private fun freeLongPress(e: MotionEvent) {
        val l = fl ?: return
        if (FreeGrid.editingHere(l) || touchMode != 0 || st.moving || FreeGrid.fcarry != null) return
        val cl = hitCell(l, e.x, e.y) ?: return
        if (FreeGrid.flowEditingHere(l)) {
            // Edit (Scroll / Pages): hold a game, then move the finger, to move it in the list (if the list can be ordered)
            if (cl.widget != null || !st.canMove()) return
            FreeGrid.selectCell(l, cl)
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            Sounds.fav()
            pressQuiet = true
            pressCell = cl.id
            downX = e.x
            downY = e.y
            rectOf(cl, cellR)
            grabX = e.x + scroll - cellR.left
            grabY = e.y - cellR.top
            invalidate()
            return
        }
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        if (!FreeGrid.ringCan(l, cl)) {
            // The Clock can't take the ring outside Edit: holding it starts Edit with it (keep holding to drag it)
            FreeGrid.startEditing()
            fl = freeLayout()
            val l2 = fl ?: return
            l2.shown.firstOrNull { it.id == cl.id }?.let { FreeGrid.selectCell(l2, it) }
            Sounds.fav()
            pressQuiet = true
            pressCell = cl.id
            downX = e.x
            downY = e.y
            rectOf(cl, cellR)
            grabX = e.x + scroll - cellR.left
            grabY = e.y - cellR.top
            invalidate()
            return
        }
        FreeGrid.selectCell(l, cl)
        if (l.flow && cl.widget == null && !st.canMove()) {
            // A list you can't order (as without widgets): its menu right away
            itemFor(cl.id)?.let { onLongPress?.invoke(it) }
            return
        }
        Sounds.fav()
        pressCell = cl.id
        downX = e.x
        downY = e.y
        rectOf(cl, cellR)
        grabX = e.x + scroll - cellR.left
        grabY = e.y - cellR.top
        invalidate()
    }

    private fun openMenuFor(l: FreeLayout, id: String) {
        val cl = l.shown.firstOrNull { it.id == id } ?: return
        if (cl.widget != null) FreeGrid.widgetMenu(context) else itemFor(id)?.let { onLongPress?.invoke(it) }
    }

    private fun onTouchFree(e: MotionEvent): Boolean {
        val l = fl ?: return super.onTouchEvent(e)
        val action = e.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            activePointer = e.getPointerId(0)
            touchMode = 0
            touchCell = null
            pressCell = null
            pressQuiet = false
            swallow = false
        }
        if (swallow) return true
        // Only the first finger counts (a second one never moves or drops anything)
        val pi = e.findPointerIndex(activePointer)
        val x = if (pi >= 0) e.getX(pi) else e.x
        val y = if (pi >= 0) e.getY(pi) else e.y

        // Held without editing (long press): moving starts Edit with that tile, letting go shows its menu
        pressCell?.let { id ->
            when (action) {
                MotionEvent.ACTION_MOVE -> if (abs(x - downX) > slop || abs(y - downY) > slop) {
                    pressCell = null
                    if (FreeGrid.canEdit()) {
                        FreeGrid.startEditing()
                        if (FreeGrid.pickUp(l, FreeGrid.DRAG, id)) {
                            touchMode = 2
                            touchCell = id
                            dragX = x; dragY = y
                            parent?.requestDisallowInterceptTouchEvent(true)
                            moveFree(l)
                        }
                    } else if (l.flow) {
                        // Scroll / Pages: a widget starts Edit; a game moves in the list (as without widgets)
                        if (l.shown.firstOrNull { it.id == id }?.widget != null) FreeGrid.startEditing()
                        if (FreeGrid.flowPickUp(l, FreeGrid.DRAG, id)) {
                            touchMode = 2
                            touchCell = id
                            dragX = x; dragY = y
                            parent?.requestDisallowInterceptTouchEvent(true)
                            moveFree(l)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> { pressCell = null; if (!pressQuiet) openMenuFor(l, id) }
                MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == activePointer) { pressCell = null; swallow = true; if (!pressQuiet) openMenuFor(l, id) }
                MotionEvent.ACTION_CANCEL -> pressCell = null
            }
            invalidate()
            return true
        }

        // Editing (Free style, or Scroll / Pages): a finger on a tile (move it), on its ◢ corner (resize it) or on a widget's ✕
        val fe = FreeGrid.flowEditingHere(l)
        if (action == MotionEvent.ACTION_DOWN && ((FreeGrid.editingHere(l) && FreeGrid.carry == null) || (fe && FreeGrid.fcarry == null))) {
            downX = x
            downY = y
            val xHit = removeAt(l, x, y)
            /** The strip still goes on after a flick: it stops under the finger. */
            fun hold() { if (glide.running) { glide.stop(); scrollTarget = scroll } }
            val hHit = if (xHit == null) handleAt(l, x, y) else null
            val tHit = if (xHit == null && hHit == null) hitCell(l, x, y) else null
            when {
                xHit != null -> { hold(); touchMode = 4; touchCell = xHit.id; return true }
                hHit != null -> {
                    hold()
                    FreeGrid.selectCell(l, hHit)
                    rectOf(hHit, cellR)
                    baseL = cellR.left
                    baseT = cellR.top
                    if (if (fe) FreeGrid.flowPickUp(l, FreeGrid.RESIZE, hHit.id) else FreeGrid.pickUp(l, FreeGrid.RESIZE, hHit.id)) {
                        touchMode = 3
                        touchCell = hHit.id
                        dragX = x; dragY = y
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    return true
                }
                // (Scroll / Pages: on a game the finger scrolls; hold it first to move it)
                tHit != null && (!fe || tHit.widget != null) -> {
                    hold()
                    touchMode = 1
                    touchCell = tHit.id
                    rectOf(tHit, cellR)
                    grabX = x + scroll - cellR.left
                    grabY = y - cellR.top
                    return true
                }
            }
        }
        if (touchMode != 0) {
            when (action) {
                MotionEvent.ACTION_MOVE -> {
                    dragX = x; dragY = y
                    when (touchMode) {
                        1 -> if (abs(x - downX) > slop || abs(y - downY) > slop) {
                            val id = touchCell
                            if (id != null && (if (l.flow) FreeGrid.flowPickUp(l, FreeGrid.DRAG, id) else FreeGrid.pickUp(l, FreeGrid.DRAG, id))) {
                                touchMode = 2
                                Sounds.fav()
                                parent?.requestDisallowInterceptTouchEvent(true)
                                l.shown.firstOrNull { it.id == id }?.let { FreeGrid.selectCell(l, it) }
                                moveFree(l)
                            } else touchMode = 0
                        }
                        2 -> moveFree(l)
                        3 -> resizeFree(l)
                    }
                }
                MotionEvent.ACTION_UP -> finishTouch(l, x, y, cancel = false)
                MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == activePointer) {
                    finishTouch(l, x, y, cancel = false)
                    swallow = true
                }
                MotionEvent.ACTION_CANCEL -> finishTouch(l, x, y, cancel = true)
            }
            return true
        }
        val used = gestures.onTouchEvent(e)
        if (paged && !flung && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            val p = currentPage()
            if (abs(scroll - p * width) > 1f) goToPage(p)
        }
        return used || super.onTouchEvent(e)
    }

    private fun finishTouch(l: FreeLayout, x: Float, y: Float, cancel: Boolean) {
        val id = touchCell
        val mode = touchMode
        touchMode = 0
        touchCell = null
        edgeSince = 0L
        when (mode) {
            1 -> if (!cancel) l.shown.firstOrNull { it.id == id }?.let { if (FreeGrid.selectCell(l, it)) Sounds.move() }
            2, 3 -> if (l.flow) { if (cancel) { FreeGrid.flowCancel(); Sounds.move() } else { FreeGrid.flowDrop(); Sounds.ok() } }
                    else if (cancel) { FreeGrid.cancelCarry(); Sounds.move() } else { FreeGrid.drop(); Sounds.ok() }
            4 -> if (!cancel && id != null && removeAt(l, x, y)?.id == id) { FreeGrid.removeWidget(l, id); Sounds.ok() }
        }
        fl = freeLayout()
        ensureVisible(animate = true)
        invalidate()
    }

    /** The finger moved the tile: it goes to the cell under it (others make room). */
    private fun moveFree(l: FreeLayout) {
        if (l.flow) {
            if (FreeGrid.fcarry == null) return
            val x = dragX + scroll - grabX
            val r = ((dragY - grabY - padY - gap) / (tile + gap)).roundToInt()
            if (paged) {
                val p = Math.round(scrollTarget / width).coerceIn(0, FreeGrid.flowMaxPage())
                FreeGrid.flowDragTo(p, ((x - p * width - pageMargin) / (tile + gap)).roundToInt(), r)
            } else FreeGrid.flowDragTo(0, ((x - padX) / (tile + gap)).roundToInt(), r)
            postInvalidateOnAnimation()
            return
        }
        val k = FreeGrid.carry ?: return
        val x = dragX + scroll - grabX            // the tile's left edge on the strip
        val y = dragY - grabY
        val r = ((y - padY - gap) / (tile + gap)).roundToInt()
        if (paged) {
            val p = Math.round(scrollTarget / width).coerceIn(0, max(k.pages, l.pageCount))
            FreeGrid.carryTo(l, p, ((x - p * width - pageMargin) / (tile + gap)).roundToInt(), r)
        } else {
            FreeGrid.carryTo(l, 0, ((x - padX) / (tile + gap)).roundToInt(), r)
        }
        postInvalidateOnAnimation()
    }

    /** The ◢ corner: 1 or 2 cells each way, from where the tile was. */
    private fun resizeFree(l: FreeLayout) {
        if (l.flow) {
            val sx = (dragX + scroll - baseL) / (tile + gap)
            val sy = (dragY - baseT) / (tile + gap)
            FreeGrid.flowSize(if (sx > 1.35f) 2 else 1, if (sy > 1.35f) 2 else 1)
            postInvalidateOnAnimation()
            return
        }
        val k = FreeGrid.carry ?: return
        rectOf(k.base, cellR)
        val sx = (dragX + scroll - cellR.left) / (tile + gap)
        val sy = (dragY - cellR.top) / (tile + gap)
        FreeGrid.carrySize(l, if (sx > 1.35f) 2 else 1, if (sy > 1.35f) 2 else 1, fromBase = true)
        postInvalidateOnAnimation()
    }

    /** Holding a tile at the edge: Scroll slides; Pages flips (after a moment), to a new page if needed. */
    private fun edgeFree(l: FreeLayout) {
        if (touchMode != 2 || (if (l.flow) FreeGrid.fcarry == null else FreeGrid.carry == null)) { edgeSince = 0L; return }
        if (paged) {
            val edge = width * 0.07f
            val side = if (dragX < edge) -1 else if (dragX > width - edge) 1 else 0
            if (side == 0) { edgeSince = 0L; return }
            val now = android.os.SystemClock.uptimeMillis()
            if (edgeSince == 0L) edgeSince = now
            else if (now - edgeSince > 550) {
                edgeSince = now
                if (l.flow) {
                    val np = Math.round(scrollTarget / width) + side
                    if (np in 0..FreeGrid.flowMaxPage()) {
                        scrollTarget = np * width.toFloat()
                        Sounds.move()
                        moveFree(l)
                    }
                    postInvalidateOnAnimation()
                    return
                }
                val k = FreeGrid.carry ?: return
                val np = Math.round(scrollTarget / width) + side
                val count = max(k.pages, l.pageCount)
                // Past the last page only if something stays behind there (no endless empty pages)
                val canNew = l.shown.any { it.p == count - 1 && it.id != k.mover.id }
                if (np >= 0 && (np < count || (np == count && canNew))) {
                    scrollTarget = np * width.toFloat()
                    Sounds.move()
                    moveFree(l)
                }
            }
            postInvalidateOnAnimation()
            return
        }
        val edge = width * 0.1f
        val before = scroll
        if (dragX < edge) scroll = clamp(scroll - tile * 0.08f)
        else if (dragX > width - edge) scroll = clamp(scroll + tile * 0.08f)
        scrollTarget = scroll
        if (scroll != before) moveFree(l)
        if (dragX < edge || dragX > width - edge) postInvalidateOnAnimation()
    }

    /** FreeGrid asks to show page [p] (Pages), or the start (Scroll). */
    private fun showFreePage(p: Int) {
        if (!free) return
        if (paged) goToPage(p)
        else if (p == 0) { scrollTarget = 0f; nextFrame() }
    }

    /** L / R while editing in Free style (Scroll): one screen left / right, selecting the first tile there. */
    private fun slideFree(d: Int) {
        if (!free || paged) return
        val l = fl ?: return
        scrollTarget = clamp(scrollTarget + d * (width - padX * 2))
        if (FreeGrid.carry == null) {
            val edge = scrollTarget + padX - 1f
            l.shown.filter { rectOf(it, cellR).left >= edge }.minWithOrNull(compareBy<Cell>({ it.c }, { it.r }))
                ?.let { FreeGrid.selectCell(l, it) }
        }
        nextFrame()
    }

    private fun drawFree(c: Canvas) {
        val l = freeLayout()
        fl = l
        if (l == null) { drawEmpty(c); return }
        if (windowVisibility == View.VISIBLE) {
            FreeGrid.viewPage = currentPage()
            FreeGrid.viewCol = max(0, ((scroll - padX) / (tile + gap)).toInt())
        }
        edgeFree(l)
        val editing = FreeGrid.editingHere(l) || FreeGrid.flowEditingHere(l)
        if (l.shown.isEmpty()) {
            drawEmpty(c)
            if (paged) drawPageDots(c)
            drawFreeNote(c)
            return
        }
        val mixed = st.tab?.mixed == true
        val k = if (FreeGrid.editingHere(l)) FreeGrid.carry else null
        val fk = if (l.flow) FreeGrid.fcarry else null
        val selId = FreeGrid.selectedId(l)
        val heldId = if (touchMode == 2 && k != null) k.mover.id else if (touchMode == 2 && fk != null) fk.id else null
        val selCell = l.shown.firstOrNull { it.id == selId }
        st.gridSelSlot = selCell?.let { ((if (paged) it.p * cpp else 0) + it.c) * rows + it.r } ?: 0
        artEpoch = Art.epoch
        artGameRev = Art.gameRev
        if (paged && !l.flow) drawEmptyPages(c, l, editing)
        directKeys.clear()
        val noted = Art.noting
        Art.noting = directKeys         // (the kept tiles note their own, see [record])
        if (!editing && c.isHardwareAccelerated) {
            drawFreeStrip(c, l, selId, mixed)
            Art.missed = false
        } else {
            // Editing: everything is drawn as it is now (tiles move and wiggle a little)
            stripDirty = true
            stripMissed = false
            Art.missed = false
            val viewL = scroll - tile * 2.5f
            val viewR = scroll + width + tile
            val t = android.os.SystemClock.uptimeMillis()
            for ((i, cl) in l.shown.withIndex()) {
                if (cl.id == selId || cl.id == heldId) continue
                rectOf(cl, cellR)
                if (cellR.right < viewL || cellR.left > viewR) continue
                cellR.offset(-scroll, 0f)
                c.save()
                if (editing) c.rotate(sin(t / 95.0 + i * 1.7).toFloat() * 0.6f, cellR.centerX(), cellR.centerY())
                drawCell(c, l, cl, cellR, sel = false, mixed = mixed)
                c.restore()
                if (editing) drawHandles(c, cl, cellR)
            }
        }
        // Where the tile under your finger will land
        if (heldId != null) l.shown.firstOrNull { it.id == heldId }?.let {
            rectOf(it, cellR)
            cellR.offset(-scroll, 0f)
            drawGhost(c, cellR)
        }
        // The selected tile on top (it pops); the one you carry with the D-pad, lifted
        if (selCell != null && selCell.id != heldId) {
            val lift = (k != null && k.mover.id == selCell.id) || (fk != null && fk.id == selCell.id) || (l.flow && st.moving)
            rectOf(selCell, cellR)
            cellR.offset(-scroll, 0f)
            val plain = RectF(cellR)
            scaleAround(cellR, if (lift) 1.08f else 1f + 0.07f * pop * popK())
            overGrid(c) { drawCell(c, l, selCell, cellR, sel = true, mixed = mixed, lifted = lift) }
            if (editing) drawHandles(c, selCell, plain)
        }
        // The tile under your finger follows it
        if (heldId != null) l.shown.firstOrNull { it.id == heldId }?.let { held ->
            val w = held.w * (tile + gap) - gap
            val h = held.h * (tile + gap) - gap
            cellR.set(dragX - grabX, dragY - grabY, dragX - grabX + w, dragY - grabY + h)
            scaleAround(cellR, 1.08f)
            drawCell(c, l, held, cellR, sel = true, mixed = mixed, lifted = true)
        }
        directMissed = Art.missed
        Art.noting = noted
        if (paged) drawPageDots(c) else drawScrollBar(c)
        drawFreeNote(c)
        scheduleClock(l)
        if (editing) postInvalidateOnAnimation()
    }

    /** The tiles you aren't on, kept as one picture on the graphics chip (like the other grid styles). */
    private fun drawFreeStrip(c: Canvas, l: FreeLayout, selId: String?, mixed: Boolean) {
        val zone = st.zone
        val viewL = scroll
        val viewR = scroll + width
        if (stripDirty || zone != stripZone || FreeGrid.rev != stripRev) dropFreeNodes(all = true)    // anything may look different
        if (stripDirty || stripArt || FreeGrid.rev != stripRev || selId != stripSelId || zone != stripZone ||
            viewL < stripL || viewR > stripR || !strip.hasDisplayList()) {
            stripDirty = false
            stripArt = false
            stripRev = FreeGrid.rev
            stripSelId = selId
            stripZone = zone
            val more = width * if (GameMode.on) 0.1f else 0.6f
            stripL = viewL - more
            stripR = viewR + more
            val left = Math.floor((stripL - tile * 0.5f).toDouble()).toFloat()
            val right = Math.ceil((stripR + tile * 0.5f).toDouble()).toFloat()
            strip.setPosition(left.toInt(), 0, right.toInt(), height)
            var missed = false
            stripKeys.clear()
            freeSeen.clear()
            val rc = strip.beginRecording()
            // Pictures load nearest the selected tile first, then the ones off the screen's edges
            val step = tile + gap
            val selCx = l.shown.firstOrNull { it.id == selId }?.let { rectOf(it, cellR).centerX() } ?: (viewL + width / 2f)
            try {
                rc.translate(-left, 0f)
                for (cl in l.shown) {
                    if (cl.id == selId) continue
                    rectOf(cl, cellR)
                    if (cellR.right < stripL - tile || cellR.left > stripR + tile) continue
                    Art.rank = if (cellR.right > viewL && cellR.left < viewR) 1 + min(20f, abs(cellR.centerX() - selCx) / step).toInt()
                        else 30 + min(100f, (if (cellR.right <= viewL) viewL - cellR.right else cellR.left - viewR) / step).toInt()
                    if (cl.widget == null) { if (freeTile(rc, l, cl, RectF(cellR), mixed)) missed = true; continue }
                    // A widget (clock, last played …): drawn into the strip each time, its pictures noted
                    Art.noting = stripKeys
                    Art.missed = false
                    try { drawCell(rc, l, cl, cellR, sel = false, mixed = mixed) } finally { Art.noting = directKeys }
                    if (Art.missed) missed = true
                }
            } finally {
                Art.rank = 0
                strip.endRecording()
            }
            dropFreeNodes(all = false)
            stripMissed = missed
        }
        c.save()
        c.translate(-Math.round(scroll).toFloat(), 0f)
        c.drawRenderNode(strip)
        c.restore()
    }

    /** Free style: a game or app cell that isn't selected, from its own kept picture (made again only if it changed). */
    private fun freeTile(rc: Canvas, l: FreeLayout, cl: Cell, r: RectF, mixed: Boolean): Boolean {
        val item = itemFor(cl.id) ?: return false
        freeSeen.add(cl.id)
        val slot = slotOf(cl)
        // Metro's line through the selected one's column (1 × 1 tiles only; worked out as it does)
        val gr = max(1, st.gridRows)
        val selCol = slot >= 0 && slot / gr == st.gridSelSlot / gr
        val lft = Math.floor((r.left - tile * 0.5f).toDouble()).toInt()
        val top = Math.floor((r.top - tile * 0.5f).toDouble()).toInt()
        val rgt = Math.ceil((r.right + tile * 0.5f).toDouble()).toInt()
        val btm = Math.ceil((r.bottom + tile * 0.5f).toDouble()).toInt()
        var n = freeNodes[cl.id]
        if (n == null || n.missed || n.key != item.key || n.selCol != selCol || n.gridRows != st.gridRows ||
            n.left != lft || n.top != top || n.right != rgt || n.bottom != btm || !n.node.hasDisplayList()) {
            if (n == null) { n = TileNode(android.graphics.RenderNode("cell")); freeNodes[cl.id] = n }
            record(n, lft, top, rgt, btm) { nc -> drawCell(nc, l, cl, r, sel = false, mixed = mixed) }
            n.key = item.key; n.selCol = selCol; n.gridRows = st.gridRows
        }
        rc.drawRenderNode(n.node)
        return n.missed
    }

    private fun drawCell(c: Canvas, l: FreeLayout, cl: Cell, r: RectF, sel: Boolean, mixed: Boolean, lifted: Boolean = false) {
        // One cell's size, scaled like the tile (pop / lift), for corners and rings
        val full = cl.w * (tile + gap) - gap
        val unit = if (full > 0f) tile * (r.width() / full) else tile
        if (cl.widget != null) drawWidget(c, l, cl, r, sel, unit)
        else itemFor(cl.id)?.let { drawItem(c, it, r, sel, mixed, lifted, slotOf(cl), unit) }
    }

    /** Edit: the ◢ resize corner on every tile, and ✕ on widgets. */
    private fun drawHandles(c: Canvas, cl: Cell, r: RectF) {
        val hr = tile * 0.1f
        val hx = r.right - tile * 0.02f
        val hy = r.bottom - tile * 0.02f
        badgePaint.color = Skins.hi()
        c.drawCircle(hx, hy, hr, badgePaint)
        ringPaint.color = 0xFFFFFFFF.toInt()
        ringPaint.strokeWidth = tile * 0.018f
        c.drawCircle(hx, hy, hr, ringPaint)
        c.drawLine(hx - hr * 0.45f, hy + hr * 0.35f, hx + hr * 0.35f, hy + hr * 0.35f, ringPaint)
        c.drawLine(hx + hr * 0.35f, hy + hr * 0.35f, hx + hr * 0.35f, hy - hr * 0.45f, ringPaint)
        if (cl.widget != null) {
            val xx = r.right - tile * 0.02f
            val xy = r.top + tile * 0.02f
            badgePaint.color = 0xFFE5484D.toInt()
            c.drawCircle(xx, xy, hr, badgePaint)
            c.drawCircle(xx, xy, hr, ringPaint)
            val a = hr * 0.38f
            c.drawLine(xx - a, xy - a, xx + a, xy + a, ringPaint)
            c.drawLine(xx - a, xy + a, xx + a, xy - a, ringPaint)
        }
    }

    private var dashFor = -1f
    private fun drawGhost(c: Canvas, r: RectF) {
        if (dashFor != tile) {
            dashFor = tile
            dash.pathEffect = android.graphics.DashPathEffect(floatArrayOf(tile * 0.08f, tile * 0.05f), 0f)
        }
        val hi = Skins.hi()
        val rad = tile * st.cornerFrac
        noteBg.color = (hi and 0x00FFFFFF) or (0x22 shl 24)
        c.drawRoundRect(r, rad, rad, noteBg)
        dash.color = hi
        dash.strokeWidth = tile * 0.025f
        c.drawRoundRect(r, rad, rad, dash)
    }

    /** Free style (Pages): a page with nothing on it shows a dashed outline. */
    private fun drawEmptyPages(c: Canvas, l: FreeLayout, editing: Boolean) {
        val count = l.pageCount
        val p0 = Math.floor((scroll / width).toDouble()).toInt().coerceAtLeast(0)
        for (p in p0..min(count - 1, p0 + 1)) {
            if (l.shown.any { it.p == p }) continue
            val x = p * width + pageMargin - scroll
            val y = padY + gap
            rect.set(x, y, x + cpp * (tile + gap) - gap, y + rows * (tile + gap) - gap)
            if (dashFor != tile) {
                dashFor = tile
                dash.pathEffect = android.graphics.DashPathEffect(floatArrayOf(tile * 0.08f, tile * 0.05f), 0f)
            }
            dash.color = (Skins.gridSubText() and 0x00FFFFFF) or (0x66 shl 24)
            dash.strokeWidth = tile * 0.02f
            val rad = tile * st.cornerFrac
            c.drawRoundRect(rect, rad, rad, dash)
            emptySmall.color = Skins.gridSubText()
            emptySmall.textSize = tile * 0.13f
            Ui.textCentered(c, if (editing) "Empty page · drag tiles here" else "Empty page", rect.centerX(), rect.centerY(), emptySmall)
        }
    }

    /** A short message for a moment (which picture a size uses, page added …). */
    private fun drawFreeNote(c: Canvas) {
        val n = FreeGrid.note ?: return
        val age = android.os.SystemClock.uptimeMillis() - FreeGrid.noteAt
        if (age > 1600) return
        removeCallbacks(noteGone)
        postDelayed(noteGone, 1650 - age)
        noteText.textSize = height * if (dense) 0.045f else 0.05f
        noteText.color = 0xFFFFFFFF.toInt()
        val text = Ui.ellipsize(n, noteText, width * 0.84f)
        val tw = noteText.measureText(text)
        val ph = noteText.textSize * 2f
        val cy = height - gap * 0.45f - ph * 0.9f
        rect.set(width / 2f - tw / 2f - ph * 0.6f, cy - ph / 2, width / 2f + tw / 2f + ph * 0.6f, cy + ph / 2)
        noteBg.color = 0xE0101014.toInt()
        c.drawRoundRect(rect, ph / 2, ph / 2, noteBg)
        Ui.textCentered(c, text, width / 2f, cy, noteText)
    }

    /** A clock widget is shown: draw again when the minute changes. */
    private fun scheduleClock(l: FreeLayout) {
        removeCallbacks(minuteTick)
        if (l.shown.none { it.widget == WidgetKind.CLOCK }) return
        val now = System.currentTimeMillis()
        postDelayed(minuteTick, 60_000L - now % 60_000L + 30L)
    }

    /**
     * A widget, in the look in use. Last played shows its game like any tile, with a label. Its transparency (Edit)
     * fades the background (Last played: the picture), never the text.
     */
    private fun drawWidget(c: Canvas, l: FreeLayout, cl: Cell, r: RectF, sel: Boolean, unit: Float) {
        val kind = cl.widget ?: return
        val see = FreeGrid.seeThrough(cl)
        if (kind == WidgetKind.LAST) {
            val g = FreeGrid.gameOf(cl, l)
            if (g != null) {
                if (see == 0) drawItem(c, gameItem(g), r, sel, false, false, -1, unit)
                else {
                    val o = tile * 0.25f
                    val save = c.saveLayerAlpha(r.left - o, r.top - o, r.right + o, r.bottom + o, (100 - see) * 255 / 100)
                    TileDraw.nameless = true
                    drawItem(c, gameItem(g), r, false, false, false, -1, unit)
                    TileDraw.nameless = false
                    c.restoreToCount(save)
                    TileDraw.widgetName(c, g, r, unit * st.cornerFrac)
                    if (sel) widgetRing(c, r, unit * st.cornerFrac)
                }
                // Nothing played yet: a game picked at random (then the one you play)
                tag(c, r, if (st.lastPlayedGame() == null) "Random game" else "Last played", unit)
                return
            }
        }
        // A Clock in one of its styles (Plain: below, as before; its font if one was picked)
        var clockFont: android.graphics.Typeface? = null
        if (kind == WidgetKind.CLOCK) {
            val (styleCode, fontCode) = ClockLooks.of(cl.id)
            clockFont = ClockFonts.face(fontCode)
            val style = ClockLooks.resolve(styleCode)
            if (style != null) {
                val crad = clockRadius(style, unit)
                clockFace.draw(c, r, style, clockMoment(), clockFont, st.accent, see, crad)
                if (sel) widgetRing(c, r, crad)
                return
            }
        }
        val keep = (100 - see) / 100f
        val board = st.boardLook
        val skin = Skins.bottom()
        val bg = when {
            board -> Board.CELL
            skin != null -> if (skin.light) 0xF2FFFFFF.toInt() else 0xD9161A26.toInt()
            else -> Palette.card()
        }
        val rad = if (board) min(unit * st.cornerFrac, unit * 0.06f) else unit * st.cornerFrac
        if (!board && keep > 0f) {
            shadowPaint.color = Palette.shadow()
            shadowPaint.alpha = (shadowPaint.alpha * keep).toInt()
            rect.set(r.left, r.top + tile * 0.03f, r.right, r.bottom + tile * 0.03f)
            c.drawRoundRect(rect, rad, rad, shadowPaint)
        }
        if (keep > 0f) {
            cardPaint.color = bg
            cardPaint.alpha = (cardPaint.alpha * keep).toInt()
            c.drawRoundRect(r, rad, rad, cardPaint)
        }
        if (board && keep > 0f) {
            ringPaint.color = Board.EDGE
            ringPaint.alpha = (ringPaint.alpha * keep).toInt()
            ringPaint.strokeWidth = max(1.5f, tile * 0.008f)
            c.drawRoundRect(r, rad, rad, ringPaint)
        }
        val face = if (board) Board.mono else null
        val ink = if (board) Board.YELLOW else if (skin != null) skin.text else Palette.text()
        val dim = if (board) Board.DIM else if (skin != null) skin.subText else Palette.subText()
        when (kind) {
            WidgetKind.CLOCK -> drawClock(c, r, ink, dim, clockFont ?: face)
            else -> {
                wSub.typeface = face ?: android.graphics.Typeface.DEFAULT
                wSub.color = dim
                wSub.textSize = min(r.width(), r.height()) * 0.11f
                Ui.textCentered(c, "No games yet", r.centerX(), r.centerY(), wSub)
            }
        }
        if (sel) widgetRing(c, r, rad)
    }

    /** The ring around a selected widget. */
    private fun widgetRing(c: Canvas, r: RectF, rad: Float) {
        val hi = Skins.hi()
        ringPaint.color = if (st.zone == LauncherState.Zone.GRID) hi else (hi and 0x00FFFFFF) or (0x59 shl 24)
        ringPaint.strokeWidth = tile * 0.04f
        val o = tile * 0.05f
        rect.set(r.left - o, r.top - o, r.right + o, r.bottom + o)
        c.drawRoundRect(rect, rad + o, rad + o, ringPaint)
    }

    /** A clock style's corners: the app's corner setting, a little squarer or rounder as the style is. */
    private fun clockRadius(style: ClockLooks.Style, unit: Float): Float = unit * st.cornerFrac * ClockLooks.cornerK(style)

    /** Now, for the clock styles (the device's language and 12 / 24 hour setting). */
    private fun clockMoment(): ClockFace.Moment = ClockFace.Moment.now(context)

    private fun drawClock(c: Canvas, r: RectF, ink: Int, dim: Int, face: android.graphics.Typeface?) {
        val now = java.util.Date()
        val time = android.text.format.DateFormat.format(
            if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", now).toString()
        val date = android.text.format.DateFormat.format("EEE d MMM", now).toString()
        val tall = r.height() > r.width() * 1.3f
        wText.typeface = face ?: android.graphics.Typeface.DEFAULT_BOLD
        wText.color = ink
        wText.textSize = 100f
        val fit = r.width() * 0.78f / max(1f, wText.measureText(time))
        wText.textSize = min(100f * fit, r.height() * if (tall) 0.24f else 0.46f)
        wSub.typeface = face ?: android.graphics.Typeface.DEFAULT
        wSub.color = dim
        wSub.textSize = max(wText.textSize * 0.3f, min(r.width(), r.height()) * 0.09f)
        val between = wSub.textSize * 0.5f
        val top = r.centerY() - (wText.textSize + between + wSub.textSize) / 2f
        Ui.textCentered(c, time, r.centerX(), top + wText.textSize / 2f, wText)
        Ui.textCentered(c, Ui.ellipsize(date, wSub, r.width() * 0.9f), r.centerX(), top + wText.textSize + between + wSub.textSize / 2f, wSub)
    }

    /** A small label in the corner of a widget ("Last played"). */
    private fun tag(c: Canvas, r: RectF, text: String, unit: Float) {
        val hi = Skins.hi()
        noteText.textSize = unit * 0.085f
        val tw = noteText.measureText(text)
        val ph = noteText.textSize * 1.8f
        val x = r.left + unit * 0.06f
        val y = r.top + unit * 0.06f
        rect.set(x, y, x + tw + ph * 0.9f, y + ph)
        noteBg.color = hi
        c.drawRoundRect(rect, ph / 2, ph / 2, noteBg)
        val lum = ((hi shr 16 and 0xFF) * 299 + (hi shr 8 and 0xFF) * 587 + (hi and 0xFF) * 114) / 1000
        noteText.color = if (lum > 150) 0xFF15151A.toInt() else 0xFFFFFFFF.toInt()
        Ui.textCentered(c, text, rect.centerX(), rect.centerY(), noteText)
    }
}
