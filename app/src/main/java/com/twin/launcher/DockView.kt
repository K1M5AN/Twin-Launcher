package com.twin.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.max

/**
 * The dock: a row of pinned apps at the top of the bottom screen (like the 3DS).
 *  - Tap an icon to open the app.
 *  - Long-press + drag to reorder. Long-press + let go for "Move / Remove from dock / App info".
 *  - Controller: L2 / R2 in and out, ◀ ▶ choose, Y → Move to carry an app with ◀ ▶.
 *  - "+" shows your apps so you can pin more. ••• = all apps, keyboard = Twin keyboard (for a game with no text
 *    box; tap again to hide it, see KeyboardPanel; not there with Twin keyboard off), gear = Options.
 */
class DockView(ctx: Context) : View(ctx), LauncherState.Listener {

    private val st = LauncherState
    private val p = Ui.paint()
    private val shadow = Ui.paint()
    private val iconPaint = Ui.paint()
    private val text = Ui.textPaint(bold = true)
    private val rect = RectF()
    private val slots = ArrayList<RectF>()          // dock icon positions
    private var plusRect: RectF? = null
    private val appsRect = RectF()
    private val kbRect = RectF()
    private val optRect = RectF()

    private val main = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val longPress = ViewConfiguration.getLongPressTimeout().toLong()
    private var downX = 0f
    private var downY = 0f
    private var pressed: String? = null
    private var liftIndex = -1
    private var dropIndex = -1
    private var liftX = 0f
    private var liftMoved = false

    var onMenu: ((AppEntry) -> Unit)? = null

    /** Controller order, left to right (filled while drawing). */
    private val order = ArrayList<String>()
    private val ring = Ui.paint(android.graphics.Paint.Style.STROKE)

    companion object {
        /** The dock on screen (for the controller). */
        var current: DockView? = null
    }

    val focusCount get() = order.size

    /** A on the focused icon. */
    fun pressFocused() { order.getOrNull(st.zoneIndex)?.let { tap(it) } }

    /** Y on the focused icon: options for a pinned app. */
    fun optionsFocused() {
        val id = order.getOrNull(st.zoneIndex) ?: return
        if (id.startsWith("dock:")) st.dockApps().getOrNull(id.removePrefix("dock:").toInt())?.let { onMenu?.invoke(it) }
    }

    /** Index of the ••• button (used when you come up from the grid in "All apps"). */
    fun indexOf(id: String) = order.indexOf(id)

    // ---- controller "Move": carry a pinned app left / right ----
    private var keyMove = false
    val keyMoving get() = keyMove

    /** Pick up the pinned app at [index]; ◀ ▶ then move it, A drops it. */
    fun startKeyMove(index: Int) {
        if (index !in st.dockApps().indices) return
        keyMove = true
        liftIndex = index
        dropIndex = index
        liftMoved = true
        st.setZone(LauncherState.Zone.DOCK, index)
        Sounds.fav()
        invalidate()
    }

    fun keyMoveBy(d: Int): Boolean {
        if (!keyMove) return false
        val n = slots.size.coerceAtLeast(1)
        val to = (dropIndex + d).coerceIn(0, n - 1)
        if (to == dropIndex) return false
        dropIndex = to
        st.setZoneIndex(to)
        invalidate()
        return true
    }

    fun keyDrop() {
        if (!keyMove) return
        keyMove = false
        val from = liftIndex
        liftIndex = -1
        if (from >= 0 && dropIndex != from) st.moveDock(from, dropIndex)
        if (st.zone == LauncherState.Zone.DOCK) st.setZoneIndex(dropIndex.coerceAtLeast(0))
        invalidate()
    }

    private val liftRun = Runnable {
        val id = pressed ?: return@Runnable
        if (!id.startsWith("dock:")) return@Runnable
        liftIndex = id.removePrefix("dock:").toInt()
        dropIndex = liftIndex
        liftX = downX
        liftMoved = false
        pressed = null
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Sounds.fav()
        invalidate()
    }

    /** An icon wasn't made yet when drawn: draw again when it's there. */
    private var iconMissed = false
    private val artListener: () -> Unit = { if (iconMissed) invalidate() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); st.addListener(this); Art.listeners.add(artListener); current = this }
    override fun onDetachedFromWindow() {
        st.removeListener(this)
        Art.listeners.remove(artListener)
        main.removeCallbacks(liftRun)
        keyMove = false; liftIndex = -1
        if (current === this) current = null
        super.onDetachedFromWindow()
    }
    override fun onItemsChanged() = invalidate()
    override fun onStyleChanged() {
        // Left the dock some other way (touched the games…) while carrying an app: put it down there.
        if (keyMove && st.zone != LauncherState.Zone.DOCK) keyDrop()
        invalidate()
    }

    // ---- touch -----------------------------------------------------------------

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (keyMove) {
                    // "Move" from the menu, then a tap: drop it where you tapped
                    dropIndex = slotAt(e.x)
                    keyDrop(); Sounds.ok()
                    return true
                }
                downX = e.x; downY = e.y
                pressed = hitId(e.x, e.y)
                if (pressed?.startsWith("dock:") == true) main.postDelayed(liftRun, longPress)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (liftIndex >= 0) {
                    liftX = e.x
                    if (abs(e.x - downX) > slop) liftMoved = true
                    val d = slotAt(e.x)
                    if (d != dropIndex) { dropIndex = d; Sounds.move() }
                    invalidate()
                } else if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) {
                    main.removeCallbacks(liftRun)
                    if (pressed != null) { pressed = null; invalidate() }
                }
            }
            MotionEvent.ACTION_UP -> {
                main.removeCallbacks(liftRun)
                if (liftIndex >= 0) {
                    val from = liftIndex
                    liftIndex = -1
                    if (liftMoved) {
                        if (dropIndex != from) { st.moveDock(from, dropIndex); Sounds.ok() }
                    } else {
                        st.dockApps().getOrNull(from)?.let { onMenu?.invoke(it) }
                    }
                } else {
                    val id = hitId(e.x, e.y)
                    if (id != null && id == pressed) tap(id)
                }
                pressed = null
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacks(liftRun)
                liftIndex = -1; pressed = null; invalidate()
            }
        }
        return true
    }

    private fun tap(id: String) {
        when {
            id.startsWith("dock:") -> st.dockApps().getOrNull(id.removePrefix("dock:").toInt())?.let {
                Sounds.ok()
                Launch.item(context, AppItem(it))
            }
            id == "plus" -> {
                st.openApps()
                Sounds.ok()
                Notes.show(context, "Hold an app, then choose \"Pin to dock\"", long = true)
            }
            id == "apps" -> { if (st.tab?.isApps == true) st.closeApps() else st.openApps(); Sounds.ok() }
            id == "keyboard" -> { Sounds.ok(); KeyboardPanel.dockButton(context) }
            id == "options" -> { st.setOptions(true); Sounds.ok() }
        }
    }

    private fun hitId(x: Float, y: Float): String? {
        slots.forEachIndexed { i, r -> if (r.contains(x, y)) return "dock:$i" }
        if (plusRect?.contains(x, y) == true) return "plus"
        if (appsRect.contains(x, y)) return "apps"
        if (kbRect.contains(x, y)) return "keyboard"
        if (optRect.contains(x, y)) return "options"
        return null
    }

    private fun slotAt(x: Float): Int {
        if (slots.isEmpty()) return 0
        var best = 0
        var bestD = Float.MAX_VALUE
        slots.forEachIndexed { i, r -> val d = abs(r.centerX() - x); if (d < bestD) { bestD = d; best = i } }
        return best
    }

    // ---- drawing -----------------------------------------------------------------

    override fun onDraw(c: Canvas) {
        Art.missed = false
        drawDock(c)
        iconMissed = Art.missed
    }

    private fun drawDock(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val m = h * 0.22f
        val apps = st.dockApps()
        // Icon circle size and the space between them: a little smaller when all your pinned apps wouldn't fit otherwise
        // (next to the three buttons at the right; two with Twin keyboard off)
        val kbHere = KeyboardPanel.isOn(context)
        val full = h * 0.84f
        val room = (w - 2 * m) / (apps.size + if (kbHere) 3 else 2)
        val small = (room / full).coerceIn(0.7f, 1f)
        val d = h * 0.68f * small
        val gap = h * 0.16f * small
        val cy = h * 0.5f

        val board = st.boardLook
        val skin = Skins.bottom()
        // Shelf (departure board: a dark panel with square flap cells; Galaxy / Underwater / Storybook: their own)
        rect.set(m * 0.6f, h * 0.1f, w - m * 0.6f, h * 0.9f)
        if (skin != null) skin.shelf(c, rect) else {
            p.color = if (board) Board.SHELF else (Palette.card() and 0x00FFFFFF) or (0x99 shl 24)
            val shelfR = if (board) rect.height() * 0.14f else rect.height() / 2
            c.drawRoundRect(rect, shelfR, shelfR, p)
        }

        // Right: •••, Twin keyboard and Options (gear)
        optRect.set(w - m - d, cy - d / 2, w - m, cy + d / 2)
        if (kbHere) kbRect.set(optRect.left - gap - d, cy - d / 2, optRect.left - gap, cy + d / 2) else kbRect.setEmpty()
        val appsRight = (if (kbHere) kbRect.left else optRect.left) - gap
        appsRect.set(appsRight - d, cy - d / 2, appsRight, cy + d / 2)
        val appsOn = st.tab?.isApps == true
        circle(c, appsRect, "apps", if (appsOn) Skins.hi() else Palette.card())
        text.color = skin?.spotInk(appsOn) ?: if (appsOn) (if (board) Board.BG else Palette.onAccent()) else Palette.pageText()
        text.textSize = d * 0.34f
        Ui.textCentered(c, "•••", appsRect.centerX(), appsRect.centerY(), text)
        if (kbHere) {
            val kbOn = KeyboardPanel.visible
            circle(c, kbRect, "keyboard", if (kbOn) Skins.hi() else Palette.card())
            Icons.draw(c, "keyboard", kbRect.centerX(), kbRect.centerY(), d * 0.56f,
                skin?.spotInk(kbOn) ?: if (kbOn) (if (board) Board.BG else Palette.onAccent()) else Palette.pageText())
        }
        circle(c, optRect, "options", Palette.card())
        drawGear(c, optRect.centerX(), optRect.centerY(), d * 0.26f, skin?.spotInk(false) ?: Palette.pageText())

        // Divider
        val divX = appsRect.left - gap
        p.color = skin?.line ?: Palette.shadow()
        c.drawRect(divX - 1.5f, cy - d * 0.35f, divX + 1.5f, cy + d * 0.35f, p)

        // Pinned apps
        slots.clear()
        var x = m
        val fit = max(0, ((divX - m) / (d + gap) + 0.01f).toInt())
        val shown = apps.take(fit)
        for (i in shown.indices) {
            slots.add(RectF(x, cy - d / 2, x + d, cy + d / 2))
            x += d + gap
        }
        for (slot in shown.indices) {
            val i = if (liftIndex >= 0) Ui.slotItem(slot, liftIndex, dropIndex) else slot
            val r = slots[slot]
            if (i < 0) {
                p.color = (Skins.hi() and 0x00FFFFFF) or (0x55 shl 24)
                shape(c, r, p)
                continue
            }
            drawIcon(c, shown.getOrNull(i) ?: continue, r, "dock:$slot", 1f)      // (one less now: an app was removed)
        }
        // "+" while there is room
        plusRect = null
        if (shown.size < LauncherState.MAX_DOCK && x + d <= divX - gap * 0.5f) {
            val r = RectF(x, cy - d / 2, x + d, cy + d / 2)
            plusRect = r
            if (skin != null) skin.spot(c, r, pressed == "plus", false) else {
                p.color = if (pressed == "plus") Palette.cardPressed() else ((if (board && !st.darkUi) Board.CELL else Palette.card()) and 0x00FFFFFF) or (0x66 shl 24)
                shape(c, r, p)
            }
            text.color = skin?.spotInk(false) ?: Palette.pageSubText()
            text.textSize = d * 0.5f
            Ui.textCentered(c, "+", r.centerX(), r.centerY(), text)
        }
        // Lifted icon follows the finger (or sits over the drop spot when moved with the controller)
        if (keyMove) slots.getOrNull(dropIndex)?.let { liftX = it.centerX() }
        if (liftIndex >= 0) shown.getOrNull(liftIndex)?.let {
            val r = RectF(liftX - d / 2, cy - d / 2 - h * 0.05f, liftX + d / 2, cy + d / 2 - h * 0.05f)
            drawIcon(c, it, r, null, 1.15f)
        }

        // Controller: order left → right, and a ring on the focused one
        order.clear()
        val rects = ArrayList<RectF>()
        slots.forEachIndexed { i, r -> order.add("dock:$i"); rects.add(r) }
        plusRect?.let { order.add("plus"); rects.add(it) }
        order.add("apps"); rects.add(RectF(appsRect))
        if (kbHere) { order.add("keyboard"); rects.add(RectF(kbRect)) }
        order.add("options"); rects.add(RectF(optRect))
        if (st.zone == LauncherState.Zone.DOCK) {
            rects.getOrNull(st.zoneIndex.coerceIn(0, rects.size - 1))?.let { r ->
                ring.color = Skins.hi()
                ring.strokeWidth = d * 0.07f
                // (spots with corners – board cells, the Terminal's boxes, the VCR's buttons: a ring with the same corners)
                val k = if (board) 0.14f else skin?.spotCorner
                if (k != null) {
                    val o = d * 0.09f
                    val rr = RectF(r.left - o, r.top - o, r.right + o, r.bottom + o)
                    c.drawRoundRect(rr, d * k + o, d * k + o, ring)
                } else c.drawCircle(r.centerX(), r.centerY(), d / 2 + d * 0.09f, ring)
            }
        }
    }

    /** A dock spot: a circle, or a square flap cell on the departure board. */
    private fun shape(c: Canvas, r: RectF, paint: android.graphics.Paint, dy: Float = 0f) {
        if (st.boardLook) {
            val rad = r.width() * 0.14f
            c.drawRoundRect(r.left, r.top + dy, r.right, r.bottom + dy, rad, rad, paint)
        } else c.drawCircle(r.centerX(), r.centerY() + dy, r.width() / 2, paint)
    }

    private fun circle(c: Canvas, r: RectF, id: String?, fill: Int) {
        Skins.bottom()?.let { it.spot(c, r, id != null && id == pressed, fill != Palette.card()); return }
        if (!st.boardLook) {
            shadow.color = Palette.shadow()
            shape(c, r, shadow, r.height() * 0.05f)
        }
        p.color = if (id != null && id == pressed) Palette.cardPressed() else if (st.boardLook && fill == Palette.card()) Board.CELL else fill
        shape(c, r, p)
    }

    private fun drawIcon(c: Canvas, app: AppEntry, r: RectF, id: String?, scale: Float) {
        val rr = RectF(r)
        if (scale != 1f) rr.inset(-r.width() * (scale - 1) / 2, -r.height() * (scale - 1) / 2)
        circle(c, rr, id, Palette.card())
        app.icon?.let {
            val i = rr.width() * if (st.boardLook) 0.04f else 0.14f     // board: the icon fills its square
            c.drawBitmap(it, null, RectF(rr.left + i, rr.top + i, rr.right - i, rr.bottom - i), iconPaint)
        }
    }

    /** Simple gear: a ring with 8 teeth. */
    private val gearPath = android.graphics.Path().apply { fillType = android.graphics.Path.FillType.EVEN_ODD }

    /** Gear: 8 teeth around a ring with a real hole (so it works on see-through spots too). */
    private fun drawGear(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        p.color = color
        for (k in 0 until 8) {
            c.save()
            c.rotate(k * 45f, cx, cy)
            c.drawRoundRect(cx - r * 0.2f, cy - r * 1.15f, cx + r * 0.2f, cy - r * 0.6f, r * 0.08f, r * 0.08f, p)
            c.restore()
        }
        gearPath.reset()
        gearPath.addCircle(cx, cy, r * 0.8f, android.graphics.Path.Direction.CW)
        gearPath.addCircle(cx, cy, r * 0.35f, android.graphics.Path.Direction.CW)
        c.drawPath(gearPath, p)
    }
}
