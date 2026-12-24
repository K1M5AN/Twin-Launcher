package com.twin.launcher

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Settings → Look & sound → Game grid. Older versions had an on/off "pagedGrid" (on = PAGES, off = SCROLL). */
enum class GridStyle(val label: String, val short: String, val free: Boolean, val paged: Boolean, val code: String) {
    SCROLL("Scroll (one long strip)", "scroll", false, false, "scroll"),
    PAGES("Pages (swipe, dots)", "pages", false, true, "pages"),
    FREE_SCROLL("Free style (Scroll)", "free scroll", true, false, "fs"),
    FREE_PAGES("Free style (Pages)", "free pages", true, true, "fp"),
}

/**
 * Built-in widgets, and the size they start at. (Recently played and Random game were removed in 0.9.578: saved
 * ones aren't read any more.)
 */
enum class WidgetKind(val code: String, val label: String, val w: Int, val h: Int) {
    CLOCK("clock", "Clock", 2, 1),
    LAST("last", "Last played", 2, 2);

    companion object {
        fun of(code: String): WidgetKind? = entries.firstOrNull { it.code == code }
    }
}

/**
 * One tile of a Free style layout: page [p], column [c], row [r] of its top-left cell, [w] × [h] cells (1 or 2 each).
 * [id] is the item's key (game, app, folder), or "w:…" for a widget ([extra] = its background transparency, 0–100 %).
 */
class Cell(val id: String, var p: Int, var c: Int, var r: Int, var w: Int, var h: Int,
           val widget: WidgetKind? = null, var extra: String = "") {
    fun copy() = Cell(id, p, c, r, w, h, widget, extra)
    fun overlaps(o: Cell) = p == o.p && c < o.c + o.w && o.c < c + w && r < o.r + o.h && o.r < r + h
}

/**
 * A Free style layout: one per grid style + screen + list (All games, a system folder, Favorites, Apps …).
 * [flow]: the Scroll / Pages grid of a list that has widgets (made from the list and its widgets, see [FreeGrid.flowLayout]).
 */
class FreeLayout(val key: String, val rows: Int, val cols: Int, val paged: Boolean, val flow: Boolean = false) {
    /** Every tile it knows, also games not in the list right now (hidden, SD card out …): they keep their spot. */
    var cells = ArrayList<Cell>()
    /** Pages you have (empty ones you added count too). */
    var pages = 1
    /** The tiles shown: games / apps / folders in the list, and widgets. Never overlapping, always inside the grid. */
    var shown: List<Cell> = emptyList()
    internal var itemsRef: List<Item>? = null
    internal var flowRev = -1
    /** Packed again for another grid size than it was saved with: only shown like this, not saved until you change something. */
    internal var repacked = false
    /** Pages shown: the saved count, and every page a tile is on. */
    val pageCount: Int get() { var m = pages; for (c in shown) if (c.p + 1 > m) m = c.p + 1; return max(1, m) }
    /** Columns in use (Free style Scroll): the strip ends a little after them. */
    val usedCols: Int get() { var m = 0; for (c in shown) if (c.c + c.w > m) m = c.c + c.w; return m }
}

/**
 * Free style: you place the tiles anywhere and make them 1×1, 2×1, 1×2 or 2×2, and add widgets (Clock,
 * Last played). Scroll: a fixed number of rows, as many columns as needed (always some room
 * at the end). Pages: whole pages a tile can't cross; holding a tile at the edge flips the page.
 *
 * The layouts are saved in the database. The first time a list is shown in Free style its tiles keep the order they
 * have now; games added later go in the first free spot; games that leave the list free their spot.
 */
object FreeGrid {
    private val st = LauncherState
    private val READING = compareBy<Cell>({ it.p }, { it.c }, { it.r })

    val on: Boolean get() = st.gridStyle.free
    fun editableTab(t: Tab?): Boolean = t != null

    // ---------------------------------------------------------------- the grid you can see

    /** Top or bottom screen, its rows, and columns per page (set by the grid on screen). */
    class Geo(val top: Boolean, val rows: Int, val cols: Int) {
        override fun equals(other: Any?) = other is Geo && other.top == top && other.rows == rows && other.cols == cols
        override fun hashCode() = (if (top) 1 else 0) + rows * 3 + cols * 101
    }
    var geo: Geo? = null; private set
    fun setGeo(g: Geo) { geo = g }

    /** The grid on screen: show page n (Pages; page 0 = the start in Scroll). */
    var showPage: ((Int) -> Unit)? = null
    /** The grid on screen: slide one screen left (−1) or right (+1) (Scroll). */
    var slide: ((Int) -> Unit)? = null
    /** The page the grid on screen shows, and its first column (where new widgets go). */
    var viewPage = 0
    var viewCol = 0

    fun keyFor(t: Tab, top: Boolean) = st.gridStyle.code + "|" + (if (top) "top" else "bottom") + "|" + t.id

    /** The layout of the list and grid on screen now (Free style, or Scroll / Pages with widgets), or null. */
    fun current(): FreeLayout? {
        val g = geo ?: return null
        val t = st.tab ?: return null
        if (!editableTab(t)) return null
        if (on) return layout(t, g.top, g.rows, g.cols)
        return if (hasFlow(t, g.top)) flowLayout(t, g.top, g.rows, g.cols) else null
    }

    /** What a grid of [t] draws from cells: its Free style layout, its widgets in Scroll / Pages, or null (the plain grid). */
    fun layoutFor(t: Tab, top: Boolean, rows: Int, cols: Int): FreeLayout? =
        if (on) (if (editableTab(t)) layout(t, top, rows, cols) else null)
        else if (hasFlow(t, top)) flowLayout(t, top, rows, cols) else null

    fun active(): Boolean = current() != null

    // ---------------------------------------------------------------- layouts

    private val cache = HashMap<String, FreeLayout>()
    /** The last thing saved per layout (newer than the database while the write is still running). */
    private val saved = HashMap<String, Db.StoredGrid>()
    /** Layouts just reset: start again from the list (the database may not have deleted the old one yet). */
    private val fresh = HashSet<String>()
    /** Goes up on every change (the grids redraw, the style pictures in Settings are made again). */
    var rev = 0; private set

    /**
     * The free layout of [t] on the top / bottom screen, for [rows] rows and [cols] columns per page.
     * Kept in memory per grid size (the small pictures in Settings may be a little different from the real grid).
     */
    fun layout(t: Tab, top: Boolean, rows: Int, cols: Int): FreeLayout {
        val k = keyFor(t, top)
        val paged = st.gridStyle.paged
        val c = max(1, cols)
        val mk = k + "#" + max(1, rows) + "x" + (if (paged) c else 0)
        var l = cache[mk]
        if (l == null) {
            l = load(k, rows, c, paged, t.items)
            cache[mk] = l
        }
        reconcile(l, t.items)
        return l
    }

    /** Only the grid on screen saves (a layout of another size in memory never overwrites it). */
    private fun mine(l: FreeLayout): Boolean {
        val g = geo ?: return true
        if (l.key.substringAfter('|').substringBefore('|') != (if (g.top) "top" else "bottom")) return true
        return l.rows == g.rows && (!l.paged || l.cols == g.cols)
    }

    private fun maxW(l: FreeLayout) = if (l.paged) min(2, l.cols) else 2
    private fun maxH(l: FreeLayout) = min(2, l.rows)

    private fun flowCell(id: String, i: Int, l: FreeLayout): Cell {
        if (!l.paged) return Cell(id, 0, i / l.rows, i % l.rows, 1, 1)
        val per = l.rows * l.cols
        val k = i % per
        return Cell(id, i / per, k / l.rows, k % l.rows, 1, 1)
    }

    private fun load(k: String, rows: Int, cols: Int, paged: Boolean, items: List<Item>): FreeLayout {
        val l = FreeLayout(k, max(1, rows), cols, paged)
        val stored = if (k in fresh) null else saved[k] ?: try { Db.loadGrid(k) } catch (_: Throwable) { null }
        if (stored == null) {
            fresh.remove(k)
            // First time: the tiles in the order they have now (nothing moves, nothing is lost)
            items.forEachIndexed { i, it -> l.cells.add(flowCell(it.key, i, l)) }
            l.pages = if (paged) max(1, (items.size + l.rows * l.cols - 1) / (l.rows * l.cols)) else 1
            save(l)
            return l
        }
        val cells = stored.cells.mapNotNull { g ->
            val kind = if (g.widget.isEmpty()) null else WidgetKind.of(g.widget) ?: return@mapNotNull null
            Cell(g.id, max(0, g.page), max(0, g.col), max(0, g.row), g.w.coerceIn(1, 2), g.h.coerceIn(1, 2), kind, g.extra)
        }
        l.pages = max(1, stored.pages)
        if (stored.rows == l.rows && (!paged || stored.cols == cols)) {
            l.cells.addAll(cells)
        } else {
            // Made for another grid (Game grid size, the other screen, a resized screen): same order and sizes,
            // packed into this one. Not saved: the saved layout comes back when the grid is that size again.
            l.repacked = true
            l.pages = 1
            val occ = Occupancy()
            for (c in cells.sortedWith(READING)) {
                c.w = min(c.w, maxW(l)); c.h = min(c.h, maxH(l))
                val s = firstFree(l, occ, c.w, c.h)
                c.p = s.p; c.c = s.c; c.r = s.r
                occ.add(c)
                l.cells.add(c)
            }
        }
        return l
    }

    private fun inside(l: FreeLayout, c: Cell) = c.p >= 0 && c.c >= 0 && c.r >= 0 && c.r + c.h <= l.rows &&
        (if (l.paged) c.c + c.w <= l.cols else c.p == 0)

    /** Match the layout to the list: new items go in the first free spot; a tile that doesn't fit is moved. */
    private fun reconcile(l: FreeLayout, items: List<Item>) {
        if (l.itemsRef === items) return
        if (carry != null && editKey == l.key) return      // never while you're moving a tile
        l.itemsRef = items
        val present = HashSet<String>(items.size * 2)
        for (it in items) present.add(it.key)
        val occ = Occupancy()
        val shown = ArrayList<Cell>(items.size + 8)
        val later = ArrayList<Cell>()
        val known = HashSet<String>(l.cells.size * 2)
        var changed = false
        for (c in l.cells.sortedWith(READING)) {
            known.add(c.id)
            if (c.widget == null && c.id !in present) continue      // not in the list now: takes no room
            if (c.w > maxW(l) || c.h > maxH(l)) { c.w = min(c.w, maxW(l)); c.h = min(c.h, maxH(l)); changed = true }
            if (inside(l, c) && occ.free(c)) { occ.add(c); shown.add(c) } else later.add(c)
        }
        for (c in later) {
            val s = firstFree(l, occ, c.w, c.h)
            c.p = s.p; c.c = s.c; c.r = s.r
            occ.add(c); shown.add(c); changed = true
        }
        for (it in items) if (it.key !in known) {
            val s = firstFree(l, occ, 1, 1)
            val c = Cell(it.key, s.p, s.c, s.r, 1, 1)
            l.cells.add(c); occ.add(c); shown.add(c); known.add(it.key); changed = true
        }
        l.shown = shown
        // (A new game doesn't save a layout made for another grid size over the one you arranged; your own changes here do)
        if (changed) { if (!l.repacked) save(l); rev++ }
    }

    private fun save(l: FreeLayout) {
        if (!mine(l)) return
        l.repacked = false
        val g = Db.StoredGrid(l.rows, l.cols, l.pages,
            l.cells.map { Db.GridRow(it.id, it.p, it.c, it.r, it.w, it.h, it.widget?.code ?: "", it.extra) })
        saved[l.key] = g
        Db.saveGrid(l.key, g)
        // Copies of this layout for other grid sizes (Settings pictures) are made again from the new one
        val own = l.key + "#"
        val it = cache.entries.iterator()
        while (it.hasNext()) { val e = it.next(); if (e.key.startsWith(own) && e.value !== l) it.remove() }
    }

    /** Games / apps that left the list for good (after a scan this session; apps once they're loaded) lose their spot. */
    private fun pruneGhosts(l: FreeLayout) {
        val shownIds = HashSet<String>(l.shown.size * 2)
        for (c in l.shown) shownIds.add(c.id)
        val gamesReady = st.lastScan > 0L
        val appsReady = st.allApps.isNotEmpty()
        l.cells.removeAll { c -> c.widget == null && c.id !in shownIds && (if (c.id.startsWith("app:")) appsReady else gamesReady) }
    }

    private fun changed() {
        rev++
        st.layoutChanged()
    }

    // ---------------------------------------------------------------- free spots

    private class Spot(val p: Int, val c: Int, val r: Int)

    /** Which cells are taken. */
    private class Occupancy {
        private val set = HashSet<Long>()
        private fun code(p: Int, c: Int, r: Int) = (p.toLong() shl 42) or (c.toLong() shl 21) or r.toLong()
        fun free(p: Int, c: Int, r: Int, w: Int, h: Int): Boolean {
            for (x in c until c + w) for (y in r until r + h) if (code(p, x, y) in set) return false
            return true
        }
        fun free(cl: Cell) = free(cl.p, cl.c, cl.r, cl.w, cl.h)
        fun add(cl: Cell) { for (x in cl.c until cl.c + cl.w) for (y in cl.r until cl.r + cl.h) set.add(code(cl.p, x, y)) }
    }

    /** The first free spot from page [fromP] / column [fromC], column by column, top to bottom (adds a page if needed). */
    private fun firstFree(l: FreeLayout, occ: Occupancy, w0: Int, h0: Int, fromP: Int = 0, fromC: Int = 0): Spot {
        val w = min(w0, maxW(l))
        val h = min(h0, maxH(l))
        if (l.paged) {
            var p = max(0, fromP)
            while (true) {
                for (c in 0..l.cols - w) for (r in 0..l.rows - h) {
                    if (occ.free(p, c, r, w, h)) { if (p >= l.pages) l.pages = p + 1; return Spot(p, c, r) }
                }
                p++       // a page past every tile is empty, so this always ends
            }
        }
        var c = max(0, fromC)
        while (true) {
            for (r in 0..l.rows - h) if (occ.free(0, c, r, w, h)) return Spot(0, c, r)
            c++
        }
    }

    /** Put [m] in place; tiles under it go to the nearest free spot (from where they were before you started). */
    private fun arrange(l: FreeLayout, base: List<Cell>, m: Cell, pages: Int): Pair<ArrayList<Cell>, Int> {
        val placed = ArrayList<Cell>(base.size + 1)
        placed.add(m)
        val out = ArrayList<Cell>()
        for (e in base) if (e.overlaps(m)) out.add(e) else placed.add(e)
        out.sortWith(READING)
        var pc = max(pages, m.p + 1)
        val occ = Occupancy()
        var maxC = 0
        for (c in placed) { occ.add(c); if (c.c + c.w > maxC) maxC = c.c + c.w }
        for (e in out) {
            val s = nearest(l, e, occ, pc, maxC)
            if (s.p >= pc) pc = s.p + 1
            e.p = s.p; e.c = s.c; e.r = s.r
            occ.add(e); placed.add(e)
            if (e.c + e.w > maxC) maxC = e.c + e.w
        }
        return placed to pc
    }

    private fun nearest(l: FreeLayout, e: Cell, occ: Occupancy, pages: Int, maxC: Int): Spot {
        var best: Spot? = null
        var bc = Float.MAX_VALUE
        if (l.paged) {
            for (p in 0..pages) {
                val pc = abs(p - e.p) * 1000f + (if (p < e.p) 1f else 0f) + (if (p == pages) 500f else 0f)
                if (pc >= bc) continue
                for (c in 0..l.cols - e.w) for (r in 0..l.rows - e.h) {
                    val k = pc + abs(c - e.c) + abs(r - e.r) * 1.1f
                    if (k < bc && occ.free(p, c, r, e.w, e.h)) { bc = k; best = Spot(p, c, r) }
                }
            }
        } else {
            for (c in 0..maxC) for (r in 0..l.rows - e.h) {
                val k = abs(c - e.c) + abs(r - e.r) * 1.1f
                if (k < bc && occ.free(0, c, r, e.w, e.h)) { bc = k; best = Spot(0, c, r) }
            }
        }
        return best ?: Spot(if (l.paged) pages else 0, if (l.paged) 0 else maxC, 0)   // (a free spot always exists)
    }

    // ---------------------------------------------------------------- selection (games / apps use LauncherState's)

    private var selWidget: String? = null
    private var selKey: String? = null
    private var selStyle: GridStyle? = null
    private var selTab: String? = null
    private var selTop = false

    /** A widget is selected in the list and grid on screen. */
    fun widgetSelected(): Boolean {
        if (selWidget == null) return false
        val t = st.tab ?: return false
        val g = geo ?: return false
        if (selTab != t.id || selTop != g.top) return false
        // Scroll and Pages share their widgets; each Free style has its own
        return if (on) selStyle == st.gridStyle else selStyle?.free == false && hasFlow(t, g.top)
    }

    /** From a widget back to a game: true if a widget was selected. */
    fun clearWidgetSelection(): Boolean {
        if (selWidget == null) return false
        selWidget = null
        return true
    }

    /** The id of the selected tile in [l] (a widget's, or the selected item's key). */
    fun selectedId(l: FreeLayout): String? =
        if (selWidget != null && selKey == l.key && widgetSelected()) selWidget else st.visible.getOrNull(st.selected)?.key

    private var memoRev = -1
    private var memoCell: Cell? = null
    fun widgetCell(): Cell? {
        if (!widgetSelected()) return null
        if (memoRev == rev && memoCell?.id == selWidget) return memoCell
        val c = (selLayout() ?: current())?.shown?.firstOrNull { it.id == selWidget }
        memoRev = rev; memoCell = c
        return c
    }

    /** The layout the selected widget is in (the size on screen). */
    private fun selLayout(): FreeLayout? {
        val g = geo
        val k = selKey ?: return null
        if (g != null) cache[k + "#" + g.rows + "x" + (if (st.gridStyle.paged) g.cols else 0)]?.let { return it }
        return cache.entries.firstOrNull { it.key.startsWith("$k#") }?.value
    }

    private var lastItem: GameItem? = null
    /** What the selected widget stands for on the top screen and for A: its game (Clock: none). */
    fun widgetItem(): Item? {
        val cell = widgetCell() ?: return null
        val g = gameOf(cell, selLayout()) ?: return null
        lastItem?.let { if (it.game === g) return it }
        return GameItem(g).also { lastItem = it }
    }

    /** Last played: the game you played last (nothing played yet: a game picked at random). Clock: none. */
    @Suppress("UNUSED_PARAMETER")
    fun gameOf(cell: Cell, l: FreeLayout?): Game? = when (cell.widget) {
        WidgetKind.LAST -> st.lastPlayedGame() ?: st.randomGame()
        else -> null
    }

    /** A widget's background transparency: 0 (solid) … 100 (only its text). Kept in the cell's [Cell.extra]. */
    fun seeThrough(cell: Cell): Int = if (cell.widget == null) 0 else cell.extra.toIntOrNull()?.coerceIn(0, 100) ?: 0

    /** Select the tile [cell] of [l] (the list's own selection for items). */
    fun selectCell(l: FreeLayout, cell: Cell): Boolean {
        if (!ringCan(l, cell)) return false
        if (cell.widget != null) return selectWidget(l.key, cell.id)
        val i = st.visible.indexOfFirst { it.key == cell.id }
        if (i < 0) return false
        return st.select(i)
    }

    private fun selectWidget(key: String, id: String): Boolean {
        if (widgetSelected() && selWidget == id && selKey == key) return false
        val g = geo ?: return false
        val t = st.tab ?: return false
        selWidget = id; selKey = key; selStyle = st.gridStyle; selTab = t.id; selTop = g.top
        memoRev = -1
        if (st.zone != LauncherState.Zone.GRID) st.setZone(LauncherState.Zone.GRID) else st.selectionTouched()
        return true
    }

    /** The ring goes on any tile in Edit; outside Edit it skips the Clock (Last played is like a game: A launches it). */
    fun ringCan(l: FreeLayout, cell: Cell): Boolean = cell.widget != WidgetKind.CLOCK || editingHere(l) || flowEditingHere(l)

    /** Edit ended (or the ring is on a Clock some other way): move it to the next tile. */
    private fun ringOffClock() {
        if (!widgetSelected()) return
        val l = current() ?: return
        val cell = l.shown.firstOrNull { it.id == selWidget } ?: return
        if (ringCan(l, cell)) return
        val ordered = l.shown.sortedWith(READING)
        val i = ordered.indexOf(cell)
        val next = ordered.drop(i + 1).firstOrNull { ringCan(l, it) } ?: ordered.take(i).lastOrNull { ringCan(l, it) }
        selWidget = null
        memoRev = -1
        if (next == null || !selectCell(l, next)) st.selectionTouched()
    }

    // ---------------------------------------------------------------- D-pad: by where the tiles really are

    fun nav(dx: Int, dy: Int): Boolean {
        val l = current() ?: return false
        val cells = l.shown
        if (cells.isEmpty()) return false
        val id = selectedId(l)
        val cur = cells.firstOrNull { it.id == id } ?: return cells.filter { ringCan(l, it) }.minWithOrNull(READING)?.let { selectCell(l, it) } ?: false
        val best = neighbour(l, cur, dx, dy) ?: return false
        return selectCell(l, best)
    }

    /** The tile next to [cur] that way: the nearest one in that direction, preferring the same row / column. */
    private fun neighbour(l: FreeLayout, cur: Cell, dx: Int, dy: Int): Cell? {
        fun gx(c: Cell) = (if (l.paged) c.p * (l.cols + 1) else 0) + c.c      // pages side by side
        val ax = gx(cur).toFloat()
        val ay = cur.r.toFloat()
        var best: Cell? = null
        var bs = Float.MAX_VALUE
        for (e in l.shown) {
            if (e === cur || e.id == cur.id || !ringCan(l, e)) continue
            val bx = gx(e).toFloat()
            val by = e.r.toFloat()
            val main: Float
            val cross: Float
            if (dx != 0) {
                if (if (dx > 0) bx < ax + cur.w else bx + e.w > ax) continue
                main = if (dx > 0) bx - (ax + cur.w) else ax - (bx + e.w)
                cross = max(0f, max(ay - (by + e.h), by - (ay + cur.h)))
            } else {
                if (l.paged && e.p != cur.p) continue
                if (if (dy > 0) by < ay + cur.h else by + e.h > ay) continue
                main = if (dy > 0) by - (ay + cur.h) else ay - (by + e.h)
                cross = max(0f, max(ax - (bx + e.w), bx - (ax + cur.w)))
                if (cross > 1f) continue
            }
            val centre = if (dx != 0) abs((by + e.h / 2f) - (ay + cur.h / 2f)) else abs((bx + e.w / 2f) - (ax + cur.w / 2f))
            val score = main + cross * 3f + centre * 0.15f
            if (score < bs) { bs = score; best = e }
        }
        return best
    }

    /** First tile on page [p] (reading order), or null if the page is empty. */
    fun firstOnPage(l: FreeLayout, p: Int): Cell? = l.shown.filter { it.p == p && ringCan(l, it) }.minWithOrNull(READING)

    // ---------------------------------------------------------------- edit mode

    var editing = false; private set
    private var editKey: String? = null
    /** The layout being edited (the one on screen). */
    private var editLayout: FreeLayout? = null
    fun editingHere(l: FreeLayout) = editing && editKey == l.key

    /** Scroll / Pages in Edit: the list being edited (its flow key), or null. */
    var fedit: String? = null; private set
    fun flowEditingHere(l: FreeLayout) = l.flow && fedit != null && fedit == l.key

    /** Edit is on for the grid on screen (either kind): the bar shows the edit tools. */
    fun editBar(): Boolean {
        val l = current() ?: return false
        return editingHere(l) || flowEditingHere(l)
    }

    /** The grid on screen can be edited: Free style, or Scroll / Pages. */
    fun editable(): Boolean = (on && canEdit()) || flowAllowed()

    const val PAD = 0
    const val DRAG = 1
    const val RESIZE = 2

    /** The tile you're moving or resizing, and the layout as it was before (B / cancel goes back to it). */
    class Carry(val mode: Int, val snap: List<Cell>, val savedPages: Int, shownPages: Int, val base: Cell) {
        val mover: Cell = base.copy()
        var pages = shownPages
        var force = false
    }
    var carry: Carry? = null; private set

    /** Can the grid on screen be edited (Free style)? */
    fun canEdit(): Boolean = on && current() != null

    fun startEditing(carry: Boolean = false) {
        if (!on) { startFlowEditing(); return }
        val l = current() ?: return
        if (!editing || editKey != l.key) { editing = true; editKey = l.key }
        editLayout = l
        if (carry && this.carry == null) pickUp(l, PAD)
        changed()
    }

    fun stopEditing() {
        if (fcarry != null) flowDrop()
        if (fedit != null) {
            fedit = null
            flowRev++
            changed()
            ringOffClock()
        }
        if (!editing) return
        if (carry != null) drop()
        editing = false
        editKey = null
        editLayout = null
        changed()
        ringOffClock()
    }

    /** Scroll / Pages: Edit (widgets, tile sizes). The grid is drawn from cells while it's on. */
    private fun startFlowEditing() {
        val t = st.tab ?: return
        val g = geo ?: return
        if (!flowAllowed(t)) return
        if (st.moving) st.stopMoving()
        val k = flowKey(t, g.top)
        if (fedit == k) return
        fedit = k
        flowRev++
        changed()
    }

    /** Lift tile [id] (the selected one if null). */
    fun pickUp(l: FreeLayout, mode: Int, id: String? = null): Boolean {
        if (!editingHere(l)) return false
        val sid = id ?: selectedId(l) ?: return false
        val cell = l.shown.firstOrNull { it.id == sid } ?: return false
        editLayout = l
        carry = Carry(mode, l.shown.map { it.copy() }, l.pages, l.pageCount, cell.copy())
        changed()
        return true
    }

    private fun preview(l: FreeLayout) {
        val k = carry ?: return
        val base = ArrayList<Cell>(k.snap.size)
        for (c in k.snap) if (c.id != k.mover.id) base.add(c.copy())
        val (cells, pages) = arrange(l, base, k.mover.copy(), k.pages)
        l.shown = cells
        l.pages = max(k.savedPages, max(pages, k.pages))
    }

    /** Move what you carry to page [p], column [c], row [r] (kept inside the grid). */
    fun carryTo(l: FreeLayout, p: Int, c: Int, r: Int) {
        val k = carry ?: return
        val m = k.mover
        val np = if (l.paged) max(0, p) else 0
        val nc = if (l.paged) c.coerceIn(0, max(0, l.cols - m.w)) else max(0, c)
        val nr = r.coerceIn(0, max(0, l.rows - m.h))
        if (np == m.p && nc == m.c && nr == m.r && !k.force) return
        k.force = false
        if (np + 1 > k.pages) k.pages = np + 1
        m.p = np; m.c = nc; m.r = nr
        preview(l)
        changed()
    }

    /** Resize what you carry ([fromBase]: from where it was picked up, for the ◢ corner), moved in if it sticks out. */
    fun carrySize(l: FreeLayout, w0: Int, h0: Int, fromBase: Boolean) {
        val k = carry ?: return
        val m = k.mover
        val w = w0.coerceIn(1, maxW(l))
        val h = h0.coerceIn(1, maxH(l))
        val p = if (fromBase) k.base.p else m.p
        var c = if (fromBase) k.base.c else m.c
        var r = if (fromBase) k.base.r else m.r
        if (l.paged && c + w > l.cols) c = l.cols - w
        if (r + h > l.rows) r = l.rows - h
        if (w == m.w && h == m.h && p == m.p && c == m.c && r == m.r) return
        m.w = w; m.h = h; m.p = p; m.c = max(0, c); m.r = max(0, r)
        preview(l)
        changed()
    }

    /** Let go: the new layout is saved. */
    fun drop() {
        val k = carry ?: return
        carry = null
        val l = editLayout ?: return
        val resized = k.mover.w != k.base.w || k.mover.h != k.base.h
        commit(l, k.savedPages)
        if (resized) l.shown.firstOrNull { it.id == k.mover.id }?.let { note(sizeNote(l, it)) }
    }

    /** B / the finger was taken away: everything goes back to where it was. */
    fun cancelCarry() {
        val k = carry ?: return
        carry = null
        val l = editLayout ?: return
        l.pages = k.savedPages
        l.itemsRef = null          // shown again from the saved tiles
        changed()
        st.selectionTouched()      // (the grid goes back to where that tile is)
    }

    private fun commit(l: FreeLayout, keepPages: Int) {
        val shownIds = HashSet<String>(l.shown.size * 2)
        for (c in l.shown) shownIds.add(c.id)
        val all = ArrayList<Cell>(l.shown)
        for (c in l.cells) if (c.id !in shownIds) all.add(c)        // games not in the list now keep their spot
        l.cells = all
        pruneGhosts(l)
        var maxP = 0
        for (c in l.shown) if (c.p > maxP) maxP = c.p
        l.pages = max(1, max(keepPages, maxP + 1))                 // pages a drag added but left empty go away
        save(l)
        changed()
    }

    private fun carryStep(l: FreeLayout, dx: Int, dy: Int) {
        val k = carry ?: return
        val m = k.mover
        var p = m.p
        var c = m.c
        val r = (m.r + dy).coerceIn(0, max(0, l.rows - m.h))
        if (dx != 0) {
            c += dx
            if (l.paged) {
                if (c < 0) {
                    if (p > 0) { p--; c = l.cols - m.w } else c = 0
                } else if (c + m.w > l.cols) {
                    // Past the last page only if something stays behind (no endless empty pages)
                    if (p + 1 < l.pageCount || l.shown.any { it.p == p && it.id != m.id }) { p++; c = 0 } else c = l.cols - m.w
                }
            } else c = max(0, c)
        }
        carryTo(l, p, c, r)
        selectCellById(l, m.id)
        st.selectionTouched()        // the grid follows the tile you carry
    }

    private fun carryPage(l: FreeLayout, dir: Int) {
        val k = carry ?: return
        val m = k.mover
        val p = m.p + dir
        if (p < 0) return
        if (p >= l.pageCount && !l.shown.any { it.p == m.p && it.id != m.id }) return
        k.force = true
        carryTo(l, p, m.c, m.r)
        showPage?.invoke(p)
    }

    private fun selectCellById(l: FreeLayout, id: String) {
        l.shown.firstOrNull { it.id == id }?.let { selectCell(l, it) }
    }

    /** X / Size: 1×1 → 2×1 → 1×2 → 2×2 → 1×1 (what fits this grid). */
    fun cycleSize(l: FreeLayout) {
        if (!editingHere(l)) return
        val k0 = carry
        if (k0 != null && k0.mode != PAD) return
        val fresh = k0 == null
        if (fresh && !pickUp(l, PAD)) return
        val m = carry!!.mover
        val order = arrayOf(intArrayOf(1, 1), intArrayOf(2, 1), intArrayOf(1, 2), intArrayOf(2, 2))
        val i = order.indexOfFirst { it[0] == m.w && it[1] == m.h }.coerceAtLeast(0)
        var w = m.w
        var h = m.h
        for (n in 1..4) {
            val s = order[(i + n) % 4]
            if (s[0] <= maxW(l) && s[1] <= maxH(l)) { w = s[0]; h = s[1]; break }
        }
        carrySize(l, w, h, fromBase = false)
        note(sizeNote(l, m))
        if (fresh) {
            carry?.let { k -> carry = null; commit(l, k.savedPages) }
        }
    }

    // ---------------------------------------------------------------- what a size shows

    /** A short message the grid shows for a moment (which picture a size uses …). */
    var note: String? = null; private set
    var noteAt = 0L; private set
    fun note(s: String) { note = s; noteAt = SystemClock.uptimeMillis(); changed() }

    /** "1×2 · Tall grid (box art)", "2×1 · no background yet: square picture" … */
    private fun sizeNote(l: FreeLayout, cell: Cell): String {
        val s = "${cell.w}×${cell.h}"
        val game = if (cell.widget != null) gameOf(cell, l) else st.visible.firstOrNull { it.key == cell.id }.let { (it as? GameItem)?.game }
        if (game == null || (cell.widget != null && cell.widget != WidgetKind.LAST)) return s
        if (st.squarePics && cell.w != cell.h) return "$s · Square picture (Square pictures only is on)"
        return when {
            cell.w == 1 && cell.h == 2 ->
                if (Art.has(game, ArtKind.BOX) || Art.hasLocal(game)) "$s · Tall grid (box art)" else "$s · no tall grid yet: square picture"
            cell.w == 2 && cell.h == 1 ->
                if (Art.has(game, ArtKind.HERO)) "$s · Background picture" else "$s · no background yet: square picture"
            else -> "$s · Square picture"
        }
    }

    // ---------------------------------------------------------------- widgets, pages, arranging

    private var seq = 0
    private fun newWidgetId() = "w:" + java.lang.Long.toString(System.currentTimeMillis(), 36) + "-" + (seq++)

    fun addWidget(l: FreeLayout, kind: WidgetKind, fromP: Int, fromC: Int) {
        if (carry != null) drop()
        val occ = Occupancy()
        for (c in l.shown) occ.add(c)
        val w = min(kind.w, maxW(l))
        val h = min(kind.h, maxH(l))
        val s = firstFree(l, occ, w, h, if (l.paged) fromP else 0, if (l.paged) 0 else fromC)
        val cell = Cell(newWidgetId(), s.p, s.c, s.r, w, h, kind)
        l.cells.add(cell)
        l.shown = l.shown + cell
        save(l)
        if (!editingHere(l)) { editing = true; editKey = l.key }
        selectCell(l, cell)
        changed()
    }

    fun removeWidget(l: FreeLayout, id: String) {
        if (l.flow) { removeFlowWidget(l, id); return }
        if (carry != null) drop()
        val ordered = l.shown.sortedWith(READING)
        val i = ordered.indexOfFirst { it.id == id }
        if (i < 0) return
        val next = ordered.getOrNull(i + 1) ?: ordered.getOrNull(i - 1)
        if (l.cells.any { it.id == id && it.widget == WidgetKind.CLOCK }) ClockLooks.forget(id)
        l.cells.removeAll { it.id == id }
        l.shown = l.shown.filter { it.id != id }
        save(l)
        if (selWidget == id) {
            selWidget = null
            if (next != null && next.id != id) selectCell(l, next)
            st.selectionTouched()
        }
        changed()
    }

    /** A new empty page after page [after], shown right away. */
    fun addPage(l: FreeLayout, after: Int) {
        if (!l.paged) return
        if (carry != null) drop()
        val at = after.coerceIn(-1, l.pageCount - 1)
        val count = l.pageCount
        for (c in l.cells) if (c.p > at) c.p++
        l.pages = count + 1
        l.itemsRef = null
        save(l)
        changed()
        showPage?.invoke(at + 1)
        note("Empty page added")
    }

    /** Remove page [p] if nothing is on it (there's always one page). */
    fun removePage(l: FreeLayout, p: Int) {
        if (!l.paged) return
        if (carry != null) drop()
        if (l.shown.any { it.p == p }) { note("Move the tiles off this page first"); return }
        val count = l.pageCount
        if (count <= 1) { note("There is always one page"); return }
        for (c in l.cells) if (c.p > p) c.p--
        l.pages = count - 1
        l.itemsRef = null
        save(l)
        changed()
        showPage?.invoke(min(p, count - 2))
        note("Page removed")
    }

    /** Lay the tiles out once A–Z (folders first) or by system; sizes and widgets stay, your placement is the order. */
    fun arrange(l: FreeLayout, bySystem: Boolean) {
        if (carry != null) drop()
        val items = st.tab?.items ?: return
        fun sys(i: Item) = Systems.order[(i as? GameItem)?.game?.system ?: (i as? FolderItem)?.sys?.id ?: ""] ?: 999
        val sorted = if (bySystem) items.sortedWith(compareBy<Item>({ sys(it) }, { it.title.lowercase() }))
                     else items.sortedWith(compareBy<Item>({ if (it is FolderItem) 0 else 1 }, { it.title.lowercase() }))
        val byId = HashMap<String, Cell>()
        for (c in l.shown) byId[c.id] = c
        val order = ArrayList<Cell>()
        order.addAll(l.shown.filter { it.widget != null }.sortedWith(READING))
        for (it in sorted) byId[it.key]?.let { order.add(it) }
        val occ = Occupancy()
        l.pages = 1
        for (c in order) {
            val s = firstFree(l, occ, c.w, c.h)
            c.p = s.p; c.c = s.c; c.r = s.r
            occ.add(c)
        }
        l.shown = order
        commit(l, 1)
        note(if (bySystem) "Arranged by system, sizes kept" else "Arranged A–Z, sizes kept")
        showPage?.invoke(0)
    }

    /** Back to the list's order (all 1×1, no widgets). */
    fun reset(l: FreeLayout) {
        carry = null
        for (cl in l.cells) if (cl.widget == WidgetKind.CLOCK) ClockLooks.forget(cl.id)
        val own = l.key + "#"
        cache.keys.removeAll { it.startsWith(own) }
        saved.remove(l.key)
        fresh.add(l.key)
        Db.deleteGrid(l.key)
        if (selKey == l.key) selWidget = null
        changed()
        st.selectionTouched()
        note("Layout reset")
    }

    // ---------------------------------------------------------------- controller in edit mode

    /** Every button while editing. Returns true (all of them are used). */
    fun handleKey(ctx: Context, keyCode: Int, first: Boolean): Boolean {
        val l = current()
        if (l != null && flowEditingHere(l)) return flowEditKey(ctx, l, keyCode, first)
        if (l == null || !editingHere(l)) { stopEditing(); return false }
        val k = carry
        if (k != null && k.mode != PAD) {
            // Moving / resizing with a finger: only B (cancel) does something
            if (first && (keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_BACK)) { cancelCarry(); Sounds.move() }
            return true
        }
        val dir = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1 to 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1 to 0
            KeyEvent.KEYCODE_DPAD_UP -> 0 to -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 0 to 1
            else -> null
        }
        if (dir != null) {
            if (k != null) { carryStep(l, dir.first, dir.second); Sounds.move() }
            else if (nav(dir.first, dir.second)) Sounds.move()
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                if (k != null) { drop(); Sounds.ok() } else if (pickUp(l, PAD)) Sounds.fav()
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (first) {
                if (k != null) { cancelCarry(); Sounds.move() } else { stopEditing(); Sounds.ok() }
            }
            KeyEvent.KEYCODE_BUTTON_X -> if (first) { cycleSize(l); Sounds.ok() }
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_START -> if (first) { stopEditing(); Sounds.ok() }
            KeyEvent.KEYCODE_BUTTON_SELECT -> if (first) {
                // On a widget: its transparency; otherwise the edit menu
                Sounds.ok()
                if (k != null) drop()
                val w = widgetCell()
                if (w == null) editMenu(ctx) else if (w.widget == WidgetKind.CLOCK) clockMenu(ctx) else seeThroughDialog(ctx)
            }
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> if (first) {
                val d = if (keyCode == KeyEvent.KEYCODE_BUTTON_L1) -1 else 1
                if (k != null) { if (l.paged) carryPage(l, d) }
                else if (l.paged) showPage?.invoke((viewPage + d).coerceIn(0, l.pageCount - 1)) else slide?.invoke(d)
                Sounds.move()
            }
        }
        return true
    }

    /** Button hints on the top screen while editing (null when not editing). */
    fun hints(): List<Pair<String, String>>? {
        fcarry?.let { f ->
            return if (f.mode != PAD) listOf("B" to "Cancel")
            else listOfNotNull("D-PAD" to "Move", "A" to "Drop", if (f.widget != null) "X" to "Size" else null, "B" to "Cancel")
        }
        val w = widgetCell() != null
        val sel = if (widgetCell()?.widget == WidgetKind.CLOCK) "Clock look" else if (w) "Transparency" else null
        if (fedit != null) return listOf("A" to "Pick up", "X" to "Size", "SELECT" to (sel ?: "Menu"), "Y" to "Done")
        if (!editing) return null
        val k = carry
        return if (k != null && k.mode == PAD) listOf("D-PAD" to "Move", "A" to "Drop", "X" to "Size", "B" to "Cancel")
        else if (k != null) listOf("B" to "Cancel")
        else listOf("A" to "Pick up", "X" to "Size", "SELECT" to (sel ?: "Add widget …"), "L R" to "Page", "Y" to "Done")
    }

    // ---------------------------------------------------------------- menus

    /** SELECT while editing (and the bar's buttons): widgets, pages, arranging, done. */
    fun editMenu(ctx: Context) {
        val l = current() ?: return
        val list = ArrayList<Pair<String, () -> Unit>>()
        list += "Add a widget …" to { widgetPicker(ctx) }
        list += "Change size  (X)" to { cycleSize(l) }
        widgetCell()?.let { w ->
            if (w.widget == WidgetKind.CLOCK) {
                list += "Clock style …" to { clockStyles(w.id) }
                list += "Clock font …" to { clockFonts(w.id) }
            }
            list += "Transparency …" to { seeThroughDialog(ctx) }
            list += "Remove this widget" to { removeWidget(l, w.id) }
        }
        if (l.paged) {
            list += "Add an empty page" to { addPage(l, viewPage) }
            list += "Remove this page (when empty)" to { removePage(l, viewPage) }
        }
        list += "Arrange A–Z" to { arrange(l, false) }
        if (st.tab?.isApps != true) list += "Arrange by system" to { arrange(l, true) }
        list += "Reset layout …" to { confirmReset(l) }
        list += "Done" to { stopEditing() }
        Menus.host?.show("Edit layout", list)
    }

    fun widgetPicker(ctx: Context) {
        val l = current() ?: return
        val list = WidgetKind.entries.map { kind ->
            "${kind.label}  (${kind.w}×${kind.h})" to { addWidget(l, kind, viewPage, viewCol); note("${kind.label} added: drag it anywhere") }
        }
        Menus.host?.show("Add a widget", list)
    }

    fun arrangeMenu(ctx: Context) {
        val l = current() ?: return
        val list = ArrayList<Pair<String, () -> Unit>>()
        list += "Arrange A–Z" to { arrange(l, false) }
        if (st.tab?.isApps != true) list += "Arrange by system" to { arrange(l, true) }
        list += "Edit layout" to { startEditing() }
        Menus.host?.show("Arrange once (sizes kept)", list)
    }

    private fun confirmReset(l: FreeLayout) {
        Menus.host?.show("Reset this layout? Tiles go back to the list's order, widgets are removed.", listOf(
            "Cancel" to {},
            "Reset layout" to { reset(l) },
        ))
    }

    /** Y on a widget (or hold it and let go). */
    fun widgetMenu(ctx: Context) {
        val l = current() ?: return
        val cell = widgetCell() ?: return
        val kind = cell.widget ?: return
        val list = ArrayList<Pair<String, () -> Unit>>()
        gameOf(cell, l)?.let { g -> list += "Launch ${g.title}" to { openWidget(ctx) } }
        if (kind == WidgetKind.CLOCK) {
            list += "Clock style …" to { clockStyles(cell.id) }
            list += "Clock font …" to { clockFonts(cell.id) }
        }
        if (l.flow) {
            // Scroll / Pages: size, place and transparency are in Edit
            list += "Edit layout" to { startEditing() }
            list += "Remove widget" to { current()?.let { removeWidget(it, cell.id) } }
            Menus.host?.show(kind.label, list)
            return
        }
        list += "Change size" to { if (!editingHere(l)) { editing = true; editKey = l.key }; cycleSize(l) }
        list += "Edit layout" to { startEditing() }
        list += "Remove widget" to { removeWidget(l, cell.id) }
        Menus.host?.show(kind.label, list)
    }

    /** A on a widget: launch its game. Clock: nothing. */
    fun openWidget(ctx: Context): Boolean {
        val l = current() ?: return false
        val cell = widgetCell() ?: return false
        val g = gameOf(cell, l) ?: run { note(if (cell.widget == WidgetKind.CLOCK) "It's the clock" else "No games yet"); return true }
        st.play(ctx, GameItem(g))
        return true
    }

    // ---------------------------------------------------------------- a Clock's look (style, font, transparency)

    /** SELECT on a Clock in Edit, the bar's Look chip: its style, font and transparency. */
    fun clockMenu(ctx: Context) {
        val cell = widgetCell() ?: return
        if (cell.widget != WidgetKind.CLOCK) { seeThroughDialog(ctx); return }
        val id = cell.id
        val (style, font) = ClockLooks.of(id)
        Menus.host?.show("Clock", listOf(
            "Style: ${ClockLooks.name(style)} …" to { clockStyles(id) },
            "Font: ${ClockFonts.name(font)} …" to { clockFonts(id) },
            "Transparency: ${seeThrough(cell)} % …" to { seeThroughDialog(ctx) },
        ))
    }

    /** Pick widget [id]'s style: Plain (as before), Match the top screen, 1–20. */
    fun clockStyles(id: String) {
        val now = ClockLooks.of(id).first
        val codes = listOf(ClockLooks.PLAIN, ClockLooks.MATCH) + ClockLooks.Style.entries.map { it.code }
        val list = codes.map { code ->
            val name = ClockLooks.name(code) + if (code == ClockLooks.MATCH) "  (now ${ClockLooks.forTop(st.topStyle).label})" else ""
            (if (code == now) "$name  ✓" else name) to {
                ClockLooks.set(id, style = code)
                changed()
                note("Clock: ${ClockLooks.name(code)}")
            }
        }
        Menus.host?.show("Clock style", list, codes.indexOf(now).coerceAtLeast(0))
    }

    /** Pick widget [id]'s font (A = the style's own); each row is written in its font. */
    fun clockFonts(id: String) {
        val now = ClockLooks.of(id).second
        val fonts = ClockFonts.all
        val list = fonts.map { f ->
            val name = "${f.letter} · ${f.label}"
            (if (f.code == now) "$name  ✓" else name) to {
                ClockLooks.set(id, font = f.code)
                changed()
                note("Clock font: $name")
            }
        }
        Menus.host?.show("Clock font", list, fonts.indexOfFirst { it.code == now }.coerceAtLeast(0), fonts.map { ClockFonts.face(it.code) })
    }

    /** A Clock is selected (the bar shows its Look chip). */
    fun clockSelected(): Boolean = widgetCell()?.widget == WidgetKind.CLOCK

    // ---------------------------------------------------------------- transparency (Edit, a widget)

    /** Set the selected screen's widget [id] to [v] % see-through; [keep] = save it (when the slider is let go). */
    fun setSeeThrough(id: String, v: Int, keep: Boolean) {
        val l = current() ?: return
        val value = v.coerceIn(0, 100).toString()
        if (l.flow) {
            val w = flowSet(l.key).firstOrNull { it.id == id } ?: return
            if (w.extra != value) { w.extra = value; flowRev++; changed() }
            if (keep) saveFlow(l.key)
        } else {
            val c = l.cells.firstOrNull { it.id == id } ?: return
            if (c.extra != value) {
                c.extra = value
                l.shown.firstOrNull { it.id == id }?.extra = value
                carry?.mover?.takeIf { it.id == id }?.extra = value
                changed()
            }
            if (keep) save(l)
        }
    }

    /** SELECT / the ◐ chip in Edit: a slider for the selected widget's background (D-pad ◀ ▶: 10 % at a time). */
    fun seeThroughDialog(ctx0: Context) {
        val cell = widgetCell() ?: return
        val kind = cell.widget ?: return
        val id = cell.id
        val b = Dialogs.builder(Menus.host?.context ?: ctx0)       // the screen that shows the grid
        val ctx = b.context             // (with the window's own colors)
        val label = android.widget.TextView(ctx).apply {
            textSize = 22f
            gravity = android.view.Gravity.CENTER
            setTextColor(Palette.text())
        }
        fun show(v: Int) { label.text = when (v) { 0 -> "0 %  (solid)"; 100 -> "100 %  (only its text)"; else -> "$v %" } }
        val bar = android.widget.SeekBar(ctx).apply {
            max = 100
            progress = seeThrough(cell)
            keyProgressIncrement = 10
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) { setSeeThrough(id, p, keep = false); show(p) }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
            })
        }
        show(bar.progress)
        val dp = ctx.resources.displayMetrics.density
        val box = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val pad = (20 * dp).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(label)
            addView(bar)
        }
        val d = b
            .setTitle("${kind.label}: background transparency")
            .setView(box)
            .setPositiveButton("Done", null)
            .setNeutralButton("Solid (0 %)") { _, _ -> bar.progress = 0 }
            .create()
        d.setOnDismissListener { setSeeThrough(id, bar.progress, keep = true) }
        d.window?.setDimAmount(0f)                    // the widget changes behind it as you slide
        Dialogs.show(d)
        bar.requestFocus()
    }

    // ---------------------------------------------------------------- widgets in the Scroll / Pages grid ("flow")

    /**
     * A widget in the Scroll / Pages grid. It sits in the list: [pos] = how many tiles of the list come before it
     * (it keeps that place when the sort changes); the games flow around it. One set per screen + list (All games,
     * a system folder, Favorites, Apps), shared by Scroll and Pages. Saved in the database (table flow_widget).
     */
    class FlowWidget(val id: String, val kind: WidgetKind, var w: Int, var h: Int, var pos: Int, var extra: String = "")

    private val flowSets = HashMap<String, ArrayList<FlowWidget>>()
    /** Goes up when a set of widgets changes: the flow layouts are made again. */
    private var flowRev = 0

    fun flowKey(t: Tab, top: Boolean) = "flow|" + (if (top) "top" else "bottom") + "|" + t.id

    /** The widgets of a list, in order (read from the database the first time). */
    private fun flowSet(k: String): ArrayList<FlowWidget> {
        flowSets[k]?.let { return it }
        val out = ArrayList<FlowWidget>()
        try {
            for (r in Db.loadFlow(k)) {
                val kind = WidgetKind.of(r.kind) ?: continue
                out.add(FlowWidget(r.id, kind, r.w.coerceIn(1, 2), r.h.coerceIn(1, 2), max(0, r.pos), r.extra))
            }
        } catch (_: Throwable) {
            return out                  // not kept: read again next time (never lose saved widgets over a hiccup)
        }
        flowSets[k] = out
        return out
    }

    private fun saveFlow(k: String) {
        val set = flowSets[k] ?: return
        Db.saveFlow(k, set.map { Db.FlowRow(it.id, it.kind.code, it.w, it.h, it.pos, it.extra) })
    }

    /** Sizes of games / apps / folders in a Scroll / Pages list (only the ones that aren't 1×1), by item key. */
    private val flowSizes = HashMap<String, HashMap<String, Pair<Int, Int>>>()

    private fun sizesOf(k: String): HashMap<String, Pair<Int, Int>> {
        flowSizes[k]?.let { return it }
        val out = HashMap<String, Pair<Int, Int>>()
        try {
            for ((key, s) in Db.loadFlowSizes(k)) {
                val w = s.first.coerceIn(1, 2)
                val h = s.second.coerceIn(1, 2)
                if (w * h > 1) out[key] = w to h
            }
        } catch (_: Throwable) {
            return out                  // not kept: read again next time
        }
        flowSizes[k] = out
        return out
    }

    /** A game's size in the list [k] (1×1 is not stored). */
    private fun setItemSize(k: String, key: String, w: Int, h: Int) {
        val m = sizesOf(k)
        val before = m[key] ?: (1 to 1)
        if (before.first == w && before.second == h) return
        if (w == 1 && h == 1) m.remove(key) else m[key] = w to h
        Db.saveFlowSizes(k, HashMap(m))
    }

    /** Widgets and tile sizes can go in the Scroll / Pages grid of [t] (not in Free style). */
    fun flowAllowed(t: Tab? = st.tab): Boolean = !on && editableTab(t)

    /** The Scroll / Pages grid of [t] on the top / bottom screen is drawn from cells: it has widgets or sizes, or is in Edit. */
    fun hasFlow(t: Tab?, top: Boolean): Boolean {
        if (t == null || !flowAllowed(t)) return false
        val k = flowKey(t, top)
        return fedit == k || flowSet(k).isNotEmpty() || sizesOf(k).isNotEmpty()
    }

    /** The list [k] and its widgets, in order, with their sizes (not placed yet); [skip] = leave that one out. */
    private fun seqOf(k: String, items: List<Item>, skip: String?): ArrayList<Cell> {
        val sizes = sizesOf(k)
        val tiles = ArrayList<Cell>(items.size)
        for (it in items) {
            val z = sizes[it.key]
            tiles.add(Cell(it.key, 0, 0, 0, z?.first ?: 1, z?.second ?: 1))
        }
        return withWidgets(flowSet(k).filter { it.id != skip }, tiles)
    }

    /** The games / apps [tiles] in their order, with the widgets [set] put in at their places ([FlowWidget.pos]). */
    private fun withWidgets(set: List<FlowWidget>, tiles: List<Cell>): ArrayList<Cell> {
        val n = tiles.size
        val ws = set.withIndex()
            .sortedWith(compareBy<IndexedValue<FlowWidget>>({ min(it.value.pos, n) }, { it.index })).map { it.value }
        val out = ArrayList<Cell>(n + ws.size)
        var j = 0
        for (i in 0..n) {
            while (j < ws.size && min(ws[j].pos, n) <= i) {
                val w = ws[j++]
                out.add(Cell(w.id, 0, 0, 0, w.w, w.h, w.kind, w.extra))
            }
            if (i < n) out.add(tiles[i])
        }
        return out
    }

    /**
     * Column by column, top to bottom: each tile in the first free spot (a tile never crosses a page).
     * [stopAt]: stop once that tile is placed (the ones after it aren't placed).
     */
    private fun pack(l: FreeLayout, seq: List<Cell>, stopAt: String? = null): List<Cell> {
        val occ = Occupancy()
        var p0 = 0
        var c0 = 0
        fun full(p: Int, c: Int): Boolean {
            for (y in 0 until l.rows) if (occ.free(p, c, y, 1, 1)) return false
            return true
        }
        for (cl in seq) {
            cl.w = min(cl.w, maxW(l))
            cl.h = min(cl.h, maxH(l))
            var p = p0
            var c = c0
            var r = -1
            while (r < 0) {
                if (l.paged && c + cl.w > l.cols) { p++; c = 0; continue }
                for (y in 0..l.rows - cl.h) if (occ.free(p, c, y, cl.w, cl.h)) { r = y; break }
                if (r < 0) c++
            }
            cl.p = p; cl.c = c; cl.r = r
            if (cl.id == stopAt) break
            occ.add(cl)
            // The first column with a free cell (where the next tile starts looking)
            while (full(p0, c0)) {
                c0++
                if (l.paged && c0 >= l.cols) { p0++; c0 = 0 }
            }
        }
        return seq
    }

    /** The Scroll / Pages grid of [t] with its widgets: the list in its order, the widgets in their places. */
    fun flowLayout(t: Tab, top: Boolean, rows: Int, cols: Int): FreeLayout {
        val k = flowKey(t, top)
        val paged = st.gridStyle.paged
        val c = max(1, cols)
        val mk = k + "#" + max(1, rows) + "x" + (if (paged) c else 0)
        var l = cache[mk]
        if (l == null) { l = FreeLayout(k, max(1, rows), c, paged, flow = true); cache[mk] = l }
        if (fcarry?.layout === l) return l                  // you're moving something on it: as it looks now
        if (l.itemsRef !== t.items || l.flowRev != flowRev) {
            l.itemsRef = t.items
            l.flowRev = flowRev
            l.shown = pack(l, seqOf(k, t.items, null))
        }
        return l
    }

    /** Write the widgets' places from a new order [seq] of the list and its widgets. */
    private fun applySeq(k: String, seq: List<Cell>) {
        val set = flowSet(k)
        val byId = HashMap<String, FlowWidget>(set.size * 2)
        for (w in set) byId[w.id] = w
        val out = ArrayList<FlowWidget>(set.size)
        var n = 0
        for (cl in seq) {
            if (cl.widget == null) n++ else byId.remove(cl.id)?.let { it.pos = n; out.add(it) }
        }
        for (w in set) if (w.id in byId) out.add(w)
        set.clear()
        set.addAll(out)
    }

    private fun flowChanged(k: String) {
        saveFlow(k)
        flowRev++
        changed()
    }

    /** "+ Widget" / Y → Add a widget here: the menu of widgets. */
    fun flowWidgetPicker(ctx: Context) {
        if (!flowAllowed()) return
        val list = WidgetKind.entries.map { kind -> "${kind.label}  (${kind.w}×${kind.h})" to { addFlowWidget(kind) } }
        Menus.host?.show("Add a widget after this tile", list)
    }

    /** A new widget right after the selected tile, selected. */
    fun addFlowWidget(kind: WidgetKind) {
        val t = st.tab ?: return
        val g = geo ?: return
        if (!flowAllowed(t)) return
        if (fcarry != null) flowDrop()
        val k = flowKey(t, g.top)
        val set = flowSet(k)
        val selId = if (widgetSelected()) selWidget else st.visible.getOrNull(st.selected)?.key
        val seq = seqOf(k, t.items, null)
        val at = seq.indexOfFirst { it.id == selId } + 1
        if (fedit != k) startFlowEditing()           // a new widget is placed in Edit
        val w = FlowWidget(newWidgetId(), kind, kind.w, kind.h, 0, "")
        set.add(w)
        seq.add(at, Cell(w.id, 0, 0, 0, w.w, w.h, kind, w.extra))
        applySeq(k, seq)
        flowChanged(k)
        selectWidget(k, w.id)
        note("${kind.label} added · hold it to move it")
    }

    private fun removeFlowWidget(l: FreeLayout, id: String) {
        if (fcarry != null) flowCancel()
        val ordered = l.shown.sortedWith(READING)
        val i = ordered.indexOfFirst { it.id == id }
        val next = if (i < 0) null else ordered.drop(i + 1).firstOrNull { ringCan(l, it) } ?: ordered.take(i).lastOrNull { ringCan(l, it) }
        if (flowSet(l.key).any { it.id == id && it.kind == WidgetKind.CLOCK }) ClockLooks.forget(id)
        if (!flowSet(l.key).removeAll { it.id == id }) return
        saveFlow(l.key)
        flowRev++
        if (selWidget == id) {
            selWidget = null
            if (next != null && next.widget != null) selectWidget(l.key, next.id)
            else if (next != null) st.visible.indexOfFirst { it.key == next.id }.let { if (it >= 0) st.select(it) }
            st.selectionTouched()
        }
        changed()
        note("Widget removed")
    }

    /** X / Size in Edit (Scroll / Pages): the selected tile, game or widget: 1×1 → 2×1 → 1×2 → 2×2 → 1×1 (what fits). */
    fun flowCycleSize() {
        val k = fcarry
        if (k != null) {
            if (k.mode != PAD) return
            val (nw, nh) = nextSize(k.layout, k.w, k.h)
            flowSize(nw, nh)
            note(sizeNote(k.layout, Cell(k.id, 0, 0, 0, nw, nh, k.widget?.kind, k.widget?.extra ?: "")))
            return
        }
        val l = current() ?: return
        if (!flowEditingHere(l)) return
        val cell = widgetCell()
        if (cell != null) {
            val w = flowSet(l.key).firstOrNull { it.id == cell.id } ?: return
            val (nw, nh) = nextSize(l, min(w.w, maxW(l)), min(w.h, maxH(l)))
            if (nw == w.w && nh == w.h) return
            w.w = nw; w.h = nh
            flowChanged(l.key)
            st.selectionTouched()               // the grid shows where it went
            note(sizeNote(l, Cell(w.id, 0, 0, 0, nw, nh, w.kind, w.extra)))
            return
        }
        val key = st.visible.getOrNull(st.selected)?.key ?: return
        val z = sizesOf(l.key)[key]
        val (nw, nh) = nextSize(l, min(z?.first ?: 1, maxW(l)), min(z?.second ?: 1, maxH(l)))
        setItemSize(l.key, key, nw, nh)
        flowRev++
        changed()
        st.selectionTouched()
        note(sizeNote(l, Cell(key, 0, 0, 0, nw, nh)))
    }

    private fun nextSize(l: FreeLayout, w: Int, h: Int): Pair<Int, Int> {
        val order = arrayOf(1 to 1, 2 to 1, 1 to 2, 2 to 2)
        val i = order.indexOfFirst { it.first == w && it.second == h }.coerceAtLeast(0)
        for (n in 1..4) {
            val s = order[(i + n) % 4]
            if (s.first <= maxW(l) && s.second <= maxH(l)) return s
        }
        return w to h
    }

    fun flowMoveToStart(l: FreeLayout, id: String) {
        val t = st.tab ?: return
        if (fcarry != null) flowDrop()
        val w = flowSet(l.key).firstOrNull { it.id == id } ?: return
        val seq = seqOf(l.key, t.items, id)
        seq.add(0, Cell(w.id, 0, 0, 0, w.w, w.h, w.kind, w.extra))
        applySeq(l.key, seq)
        flowChanged(l.key)
        st.selectionTouched()
        note("Moved to the start")
    }

    // ---- moving / resizing in Scroll / Pages: widgets and games (finger or D-pad)

    /**
     * What you move in Scroll / Pages. [slot]: a widget's place in the list without it; a game's number among the
     * games (the widgets keep their places while a game moves past them, so they don't jump).
     */
    class FlowCarry(val mode: Int, val key: String, val layout: FreeLayout, val id: String, val widget: FlowWidget?,
                    val base: List<Cell>, val placed: List<Cell>, val startSlot: Int, val w0: Int, val h0: Int) {
        var slot = startSlot
        var w = w0
        var h = h0
        /** The finger's last cell (page, column, row), so moving within one cell does nothing. */
        var lastSpot: Triple<Int, Int, Int>? = null
    }
    var fcarry: FlowCarry? = null; private set

    /** Lift tile [id] of the Scroll / Pages grid [l] ([DRAG] / [RESIZE] with a finger, [PAD] with the D-pad). */
    fun flowPickUp(l: FreeLayout, mode: Int, id: String): Boolean {
        if (!l.flow || fcarry != null || carry != null) return false
        val t = st.tab ?: return false
        val w = flowSet(l.key).firstOrNull { it.id == id }
        if (w == null) {
            // A game: any can be resized; it moves only in a list you can order (as without widgets)
            if (t.items.none { it.key == id }) return false
            if (mode != RESIZE && !st.canMove()) return false
        }
        val full = seqOf(l.key, t.items, null)
        val at = full.indexOfFirst { it.id == id }
        if (at < 0) return false
        val base = full.filter { it.id != id }
        val placed = pack(l, base.map { it.copy() })
        val now = full[at]
        val start = if (w != null) at else full.subList(0, at).count { it.widget == null }
        fcarry = FlowCarry(mode, l.key, l, id, w, base, placed, start, w?.w ?: now.w, w?.h ?: now.h)
        flowPreview()
        changed()
        return true
    }

    /** A game carried from its options card (Y → Move), outside Edit. */
    val flowMoving get() = fcarry?.mode == PAD && fedit == null

    /**
     * Y → Move while the list has widgets or bigger tiles: the selected game is carried like in Edit, so the D-pad
     * moves it exactly one cell and past a widget. False: a plain list (each tile's place is its number in the list).
     */
    fun flowStartMove(): Boolean {
        val l = current() ?: return false
        if (!l.flow || !flowPickUp(l, PAD, selectedId(l) ?: return false)) return false
        st.selectionTouched()
        return true
    }

    private fun flowPreview() {
        val k = fcarry ?: return
        k.layout.shown = pack(k.layout, flowSeq(k, k.slot))
    }

    /** The list and its widgets with what you carry put in at slot [s] (see [FlowCarry]), not placed yet. */
    private fun flowSeq(k: FlowCarry, s: Int): ArrayList<Cell> {
        val m = k.widget?.let { Cell(k.id, 0, 0, 0, k.w, k.h, it.kind, it.extra) } ?: Cell(k.id, 0, 0, 0, k.w, k.h)
        if (k.widget != null) {
            val seq = ArrayList<Cell>(k.base.size + 1)
            for (c in k.base) seq.add(c.copy())
            seq.add(s.coerceIn(0, k.base.size), m)
            return seq
        }
        val games = ArrayList<Cell>(k.base.size + 1)
        for (c in k.base) if (c.widget == null) games.add(c.copy())
        games.add(s.coerceIn(0, games.size), m)
        return withWidgets(flowSet(k.key), games)
    }

    /** The last slot of what you carry (the end of the list). */
    private fun flowLastSlot(k: FlowCarry) = if (k.widget != null) k.base.size else k.base.count { it.widget == null }

    /** Where what you carry lands with slot [s]. */
    private fun flowLanding(k: FlowCarry, s: Int): Cell? =
        pack(k.layout, flowSeq(k, s), stopAt = k.id).firstOrNull { it.id == k.id }

    /**
     * The slot that puts what you carry at [at] (its top-left cell): looked for near [guess], [span] slots each way;
     * if no slot puts it exactly there, the one that puts it nearest.
     */
    private fun flowSlotFor(k: FlowCarry, at: Cell, guess: Int, span: Int): Int {
        val l = k.layout
        fun gx(e: Cell) = (if (l.paged) e.p * l.cols else 0) + e.c
        val last = flowLastSlot(k)
        val g0 = guess.coerceIn(0, last)
        var best = k.slot
        var bestD = Int.MAX_VALUE
        for (d in 0..span) {
            for (s in if (d == 0) intArrayOf(g0) else intArrayOf(g0 - d, g0 + d)) {
                if (s < 0 || s > last) continue
                val e = flowLanding(k, s) ?: continue
                val dist = abs(gx(e) - gx(at)) * 2 + abs(e.r - at.r)
                if (dist == 0) return s
                if (dist < bestD || (dist == bestD && abs(s - k.slot) < abs(best - k.slot))) { bestD = dist; best = s }
            }
        }
        return best
    }

    /** The finger is over page [p], column [c], row [r]: the tile goes there in the list (the others flow around). */
    fun flowDragTo(p: Int, c: Int, r: Int) {
        val k = fcarry ?: return
        val l = k.layout
        val at = Cell("", max(0, p), if (l.paged) c.coerceIn(0, l.cols - 1) else max(0, c), r.coerceIn(0, l.rows - 1), 1, 1)
        // Before the first tile (in list order) that sits at or after that cell. (Counting the tiles before the cell
        // is wrong when a later game filled a gap left earlier by a big tile.)
        val spot = Triple(at.p, at.c, at.r)
        if (spot == k.lastSpot) return                   // same cell as a moment ago
        k.lastSpot = spot
        var t = k.placed.indexOfFirst { READING.compare(it, at) >= 0 }
        if (t < 0) t = k.placed.size
        val guess = if (k.widget != null) t else k.base.subList(0, t).count { it.widget == null }
        // A widget: there in the list (as before). A game: exactly on that cell, if a slot near that one puts it there
        // (the widgets stay put while it moves, so it can differ by a few from the list without it)
        val s = if (k.widget != null) guess else flowSlotFor(k, at, guess, k.layout.rows * 2 + 4)
        if (s == k.slot) return
        k.slot = s
        flowPreview()
        changed()
    }

    /** The last page a dragged tile can go to (one more when the last page is full). */
    fun flowMaxPage(): Int {
        val k = fcarry ?: return 0
        val l = k.layout
        var last = 0
        for (e in k.placed) if (e.p > last) last = e.p
        var used = 0
        for (e in k.placed) if (e.p == last) used += e.w * e.h
        return if (used >= l.rows * l.cols) last + 1 else last
    }

    /** The ◢ corner: 1 or 2 cells each way. */
    fun flowSize(w0: Int, h0: Int) {
        val k = fcarry ?: return
        val w = w0.coerceIn(1, maxW(k.layout))
        val h = h0.coerceIn(1, maxH(k.layout))
        if (w == k.w && h == k.h) return
        k.w = w; k.h = h
        flowPreview()
        changed()
    }

    /**
     * D-pad while carrying: one cell that way ([dx] columns, [dy] rows; L1 / R1: a page), jumping over a widget in
     * the way. It goes exactly there (the others flow around it, widgets stay put); nearest if it can't.
     */
    private fun flowMove(dx: Int, dy: Int, page: Boolean = false): Boolean {
        val k = fcarry ?: return false
        val l = k.layout
        val cur = l.shown.firstOrNull { it.id == k.id } ?: return false
        val cols = l.cols
        // Columns counted across pages (pages side by side); the last one it may go to
        var g = (if (l.paged) cur.p * cols else 0) + cur.c
        val lastG = if (l.paged) (flowMaxPage() + 1) * cols - 1
            else (k.placed.maxOfOrNull { it.c + it.w - 1 } ?: -1) + 1
        var r = cur.r
        var at: Cell
        while (true) {
            g += dx
            r += dy
            if (page) g = g.coerceIn(0, lastG)
            if (r < 0 || r + cur.h > l.rows || g < 0 || g > lastG) return false
            at = if (l.paged) Cell("", g / cols, g % cols, r, cur.w, cur.h) else Cell("", 0, g, r, cur.w, cur.h)
            if (l.paged && at.c + cur.w > cols) { if (page || dx == 0) return false; continue }
            val onWidget = l.shown.any { it.id != k.id && it.widget != null && it.overlaps(at) }
            if (!onWidget || page) break
        }
        val s = flowSlotFor(k, at, k.slot, if (page) l.rows * cols * 2 + 8 else l.rows * 4 + 8)
        if (s == k.slot) return false
        k.slot = s
        flowPreview()
        changed()
        st.selectionTouched()                    // the grid follows it
        return true
    }

    /** Let go: the widgets keep their new places; a game you moved changes the list's order (like without widgets). */
    fun flowDrop() {
        val k = fcarry ?: return
        fcarry = null
        val resized = k.w != k.w0 || k.h != k.h0
        if (k.slot == k.startSlot && !resized) { flowRev++; changed(); return }
        val seq = flowSeq(k, k.slot)
        k.widget?.let { it.w = k.w; it.h = k.h }
        if (k.widget == null && resized) setItemSize(k.key, k.id, k.w, k.h)
        applySeq(k.key, seq)
        flowChanged(k.key)
        if (k.widget == null) {
            val t = st.tab
            val from = t?.items?.indexOfFirst { it.key == k.id } ?: -1
            var to = 0
            for (cl in seq) { if (cl.id == k.id) break; if (cl.widget == null) to++ }
            if (from >= 0 && to != from) st.moveItem(from, to)
        }
        if (resized) note(sizeNote(k.layout, Cell(k.id, 0, 0, 0, k.w, k.h, k.widget?.kind, k.widget?.extra ?: "")))
    }

    /** B / the finger was taken away: everything stays where it was. */
    fun flowCancel() {
        if (fcarry == null) return
        fcarry = null
        flowRev++
        changed()
        st.selectionTouched()
    }

    /** Every button while carrying in Scroll / Pages. Returns true (all of them are used). */
    fun flowButton(keyCode: Int, first: Boolean): Boolean {
        val k = fcarry ?: return false
        if (k.mode != PAD) {
            // Moving / resizing with a finger: only B (cancel) does something
            if (first && (keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_BACK)) { flowCancel(); Sounds.move() }
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (flowMove(-1, 0)) Sounds.move()
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (flowMove(1, 0)) Sounds.move()
            KeyEvent.KEYCODE_DPAD_UP -> if (flowMove(0, -1)) Sounds.move()
            KeyEvent.KEYCODE_DPAD_DOWN -> if (flowMove(0, 1)) Sounds.move()
            KeyEvent.KEYCODE_BUTTON_L1 -> if (first && flowMove(-k.layout.cols, 0, page = true)) Sounds.move()
            KeyEvent.KEYCODE_BUTTON_R1 -> if (first && flowMove(k.layout.cols, 0, page = true)) Sounds.move()
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_START -> if (first) { flowDrop(); Sounds.ok() }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> if (first) { flowCancel(); Sounds.move() }
            KeyEvent.KEYCODE_BUTTON_X -> if (first) { flowCycleSize(); Sounds.ok() }
        }
        return true
    }

    // ---- Edit in Scroll / Pages: the controller, the menu, the bar's tools

    /** Every button in Edit (Scroll / Pages). Returns true (all of them are used). */
    private fun flowEditKey(ctx: Context, l: FreeLayout, keyCode: Int, first: Boolean): Boolean {
        if (fcarry != null) return flowButton(keyCode, first)
        val dir = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1 to 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1 to 0
            KeyEvent.KEYCODE_DPAD_UP -> 0 to -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 0 to 1
            else -> null
        }
        if (dir != null) { if (nav(dir.first, dir.second)) Sounds.move(); return true }
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                val id = selectedId(l)
                if (id != null && flowPickUp(l, PAD, id)) { Sounds.fav(); st.selectionTouched() }
                else note("This list keeps its order · X changes the size")
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_START -> if (first) { stopEditing(); Sounds.ok() }
            KeyEvent.KEYCODE_BUTTON_X -> if (first) { flowCycleSize(); Sounds.ok() }
            KeyEvent.KEYCODE_BUTTON_SELECT -> if (first) {
                Sounds.ok()
                val w = widgetCell()
                if (w == null) flowEditMenu(ctx) else if (w.widget == WidgetKind.CLOCK) clockMenu(ctx) else seeThroughDialog(ctx)
            }
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> if (first) {
                val d = if (keyCode == KeyEvent.KEYCODE_BUTTON_L1) -1 else 1
                if (l.paged) showPage?.invoke((viewPage + d).coerceIn(0, l.pageCount - 1)) else slide?.invoke(d)
                Sounds.move()
            }
        }
        return true
    }

    /** SELECT on a game in Edit / the bar's ••• (Scroll / Pages). */
    fun flowEditMenu(ctx: Context) {
        val l = current() ?: return
        if (!flowEditingHere(l)) return
        val list = ArrayList<Pair<String, () -> Unit>>()
        list += "Add a widget …" to { flowWidgetPicker(ctx) }
        list += "Change size  (X)" to { flowCycleSize() }
        widgetCell()?.let { w ->
            if (w.widget == WidgetKind.CLOCK) {
                list += "Clock style …" to { clockStyles(w.id) }
                list += "Clock font …" to { clockFonts(w.id) }
            }
            list += "Transparency …" to { seeThroughDialog(ctx) }
            list += "Move to start" to { current()?.let { flowMoveToStart(it, w.id) } }
            list += "Remove this widget" to { current()?.let { removeWidget(it, w.id) } }
        }
        list += "Reset widgets and sizes …" to {
            Menus.host?.show("Remove this list's widgets and make every tile 1×1 again?", listOf(
                "Cancel" to {},
                "Reset" to { flowReset(l.key) },
            ))
        }
        list += "Done" to { stopEditing() }
        Menus.host?.show("Edit layout", list)
    }

    private fun flowReset(k: String) {
        if (fcarry != null) flowCancel()
        for (w in flowSet(k)) if (w.kind == WidgetKind.CLOCK) ClockLooks.forget(w.id)
        flowSet(k).clear()
        sizesOf(k).clear()
        saveFlow(k)
        Db.saveFlowSizes(k, emptyMap())
        if (selKey == k) selWidget = null
        flowRev++
        changed()
        st.selectionTouched()
        note("Widgets removed, every tile 1×1")
    }

    /** The bar in Edit, either kind: + Widget, Size, the transparency chip (a widget), ••• */
    fun addWidgetTool(ctx: Context) { if (on) widgetPicker(ctx) else flowWidgetPicker(ctx) }
    fun sizeTool() { if (on) current()?.let { cycleSize(it) } else flowCycleSize() }
    fun moreTool(ctx: Context) { if (on) editMenu(ctx) else flowEditMenu(ctx) }
    /** The selected widget's transparency (for the bar's chip), or null when a game is selected. */
    fun seeThroughSelected(): Int? = widgetCell()?.let { seeThrough(it) }

    /** How many games / apps of [l] come before [cell] (Move mode: tapping a widget puts the tile there). */
    fun itemsBefore(l: FreeLayout, cell: Cell): Int = l.shown.count { it.widget == null && READING.compare(it, cell) < 0 }
}
