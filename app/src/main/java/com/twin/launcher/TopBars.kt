package com.twin.launcher

import android.content.Context
import android.graphics.Canvas
import android.app.Activity
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.max

/** Top strip on the top screen: clock, current system (with L / R), battery. */
class StatusStripView(ctx: Context) : View(ctx), LauncherState.Listener {
    private val st = LauncherState
    /** True when drawn over the banner picture: white text with a soft shadow. */
    var onArt = false
        set(v) { field = v; invalidate() }
    private val timePaint = Ui.textPaint(bold = true)
    private val namePaint = Ui.textPaint(bold = true)
    private val countPaint = Ui.textPaint(bold = false)
    private val smallPaint = Ui.textPaint(bold = true)
    private val pillPaint = Ui.paint()
    private val p = Ui.paint()
    private val rect = RectF()
    /** Show the "Move grid to bottom" button (another app is on the bottom screen). */
    var screenButton = false
        set(v) { field = v; invalidate() }
    /** Minimal look: just the filter's name in the middle (no pill, no L / R badges). */
    var minimal = false
        set(v) { field = v; invalidate() }
    private val btn = RectF()
    private val btnText = Ui.textPaint(bold = true)
    private val ring = Ui.paint(android.graphics.Paint.Style.STROKE)
    private var pressed = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        st.addListener(this)
        SysStatus.addListener(statusChanged)
        Ra.listeners.add(raChanged)
    }
    override fun onDetachedFromWindow() {
        st.removeListener(this)
        SysStatus.removeListener(statusChanged)
        Ra.listeners.remove(raChanged)
        removeCallbacks(frame)
        super.onDetachedFromWindow()
    }

    // Battery / Wi-Fi / Bluetooth / airplane changed: redraw (and animate while something moves)
    private val statusChanged: () -> Unit = { invalidate() }
    private val frame = Runnable { invalidate() }
    // RetroAchievements: a game was found, or your progress arrived
    private val raChanged: () -> Unit = { invalidate() }
    private val raPaint = Ui.textPaint(bold = true)

    /** The selected game's RetroAchievements: "12/45" and whether all are unlocked; null = nothing to show (signed out, none). */
    private fun raChip(): Pair<String, Boolean>? {
        if (!Ra.signedIn || !Ra.showOnTop) return null
        val g = (st.selectedItem() as? GameItem)?.game ?: return null
        Ra.want(g)
        val p = Ra.status(g)?.progress ?: return null
        if (p.total <= 0) return null
        return "${p.earned}/${p.total}" to (p.earned >= p.total)
    }

    /**
     * The trophy and "12/45" in [paint]'s letters ([paint] has its size and typeface set), the text in [ink] and the trophy
     * in [cup], in the first of two free stretches of the strip it fits in whole: [aFrom]…[aTo] (next to the clock), else
     * [bFrom]…[bTo]. At the start of the stretch, or at its end when [aAtEnd] / [bAtEnd]. Nowhere if neither has room: it
     * never covers anything.
     */
    private fun drawRa(c: Canvas, chip: Pair<String, Boolean>, cy: Float, h: Float,
                       paint: android.graphics.Paint, ink: Int, cup: Int, shadow: Boolean,
                       aFrom: Float, aTo: Float, aAtEnd: Boolean, bFrom: Float, bTo: Float, bAtEnd: Boolean) {
        val ts = h * 0.36f
        val tw = paint.measureText(chip.first)
        val cw = ts * 1.2f + tw
        val left = when {
            aTo - aFrom >= cw -> if (aAtEnd) aTo - cw else aFrom
            bTo - bFrom >= cw -> if (bAtEnd) bTo - cw else bFrom
            else -> return
        }
        if (shadow) {
            StatusIcons.shadow(h * 0.06f, h * 0.015f, 0x99000000.toInt())
            paint.setShadowLayer(h * 0.06f, 0f, h * 0.015f, 0x99000000.toInt())
        } else paint.clearShadowLayer()
        StatusIcons.trophy(c, left + ts / 2, cy, ts, cup, chip.second)
        StatusIcons.noShadow()
        paint.color = ink
        Ui.textLeft(c, chip.first, left + ts * 1.2f, cy, paint)
        paint.clearShadowLayer()
    }

    /** Only redrawn for a new selection when the trophy shows (signed in): otherwise nothing up here changes. */
    override fun onSelectionChanged() { if (Ra.signedIn && Ra.showOnTop) invalidate() }

    /** Keeps the charging light (a few seconds) and the pops moving, ~60 times a second, only while the strip is on screen. */
    private fun nextFrame() {
        removeCallbacks(frame)
        if (windowVisibility == VISIBLE && isShown && SysStatus.animating()) postDelayed(frame, 8)
    }

    override fun onWindowVisibilityChanged(v: Int) {
        super.onWindowVisibilityChanged(v)
        if (v == VISIBLE) { SysStatus.sweepAgain(); invalidate() } else removeCallbacks(frame)
    }
    override fun onItemsChanged() = invalidate()
    override fun onStyleChanged() = invalidate()

    private val mono = Board.monoPaint()

    /** Departure board: "DEPARTURES" in yellow, the filter in the middle, time + battery on the right. */
    private fun drawBoardStrip(c: Canvas, w: Float, h: Float) {
        val cy = h * 0.55f
        val side = h * 0.75f
        mono.textSize = h * 0.36f
        mono.color = Board.YELLOW
        Ui.textLeft(c, "DEPARTURES", side, cy, mono)
        val left = side + mono.measureText("DEPARTURES")
        mono.textSize = h * 0.3f
        mono.color = Board.TEXT
        // … 12:30   [✈ wifi bt] [battery] 87%
        val pctText = "${SysStatus.pct}%"
        val pctW = mono.measureText(pctText)
        Ui.textLeft(c, pctText, w - side - pctW, cy, mono)
        val bh = h * 0.28f
        val bx = w - side - pctW - h * 0.15f - bh * 2.3f
        StatusIcons.battery(c, bx, cy, bh, Board.TEXT, p)
        val iconsLeft = StatusIcons.icons(c, bx - h * 0.3f, cy, h * 0.3f, Board.TEXT)
        val time = Board.clean(Status.time(context))
        val tw = mono.measureText(time)
        Ui.textLeft(c, time, iconsLeft - h * 0.45f - tw, cy, mono)
        val rw = w - side - (iconsLeft - h * 0.45f - tw)
        val timeLeft = w - side - rw
        // RetroAchievements (signed in, a game that has them): the trophy and "12/45" left of the time
        val ra = raChip()
        var middleLeft = timeLeft                   // where what's in the middle starts and ends (nothing: the free space)
        var middleRight = left
        val t = st.tab
        if (t != null && !(t.id == Tab.ALL && st.onlyAllGames)) {     // (only one list: no filter name)
            mono.textSize = h * 0.24f
            mono.color = Board.DIM
            val count = if (t.items.isEmpty()) "" else "  ${t.items.size}"
            val label = if (t.isApps || t.isFolder) Board.clean(t.title) + count else "L ◂  " + Board.clean(t.title) + count + "  ▸ R"
            // Centered, but never over the words on either side
            val room = 2 * minOf(w / 2 - left, w - side - rw - w / 2) - h * 0.6f
            if (room > h) {
                val shown = Ui.ellipsize(label, mono, room)
                Ui.textCentered(c, shown, w / 2, cy, mono)
                middleLeft = w / 2 - mono.measureText(shown) / 2
                middleRight = w / 2 + mono.measureText(shown) / 2
            }
        }
        if (ra != null) {
            raPaint.typeface = Board.mono
            raPaint.textSize = h * 0.3f
            // Just left of the time; no room there: after "DEPARTURES"
            drawRa(c, ra, cy, h, raPaint, Board.TEXT, Board.YELLOW, false,
                middleRight + h * 0.4f, timeLeft - h * 0.5f, true, left + h * 0.5f, middleLeft - h * 0.4f, false)
        }
    }

    private val lookPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    /** Terminal / Video store: the time on the left, the filter in the middle, the battery on the right, in its letters. */
    private fun drawLookStrip(c: Canvas, w: Float, h: Float, look: StripLook) {
        val cy = h * 0.55f
        val side = h * 0.75f
        lookPaint.typeface = look.face
        lookPaint.textSize = h * 0.4f * look.scale
        lookPaint.color = look.ink
        val time = Status.time(context)
        Ui.textLeft(c, time, side, cy, lookPaint)
        val left = side + lookPaint.measureText(time)
        // … [✈ wifi bt] [battery] 87%
        lookPaint.textSize = h * 0.3f * look.scale
        val pctText = "${SysStatus.pct}%"
        val pctW = lookPaint.measureText(pctText)
        Ui.textLeft(c, pctText, w - side - pctW, cy, lookPaint)
        val bh = h * 0.28f
        val bx = w - side - pctW - h * 0.15f - bh * 2.3f
        StatusIcons.battery(c, bx, cy, bh, look.ink, p)
        val iconsLeft = StatusIcons.icons(c, bx - h * 0.3f, cy, h * 0.3f, look.ink)
        // RetroAchievements (signed in, a game that has them): the trophy and "12/45" after the time
        val ra = raChip()
        var middleLeft = iconsLeft                  // where what's in the middle starts and ends (nothing: the free space)
        var middleRight = left
        val t = st.tab
        if (t != null && !(t.id == Tab.ALL && st.onlyAllGames)) {     // (only one list: no filter name)
            lookPaint.textSize = h * 0.27f * look.scale
            lookPaint.color = look.dim
            val count = if (t.items.isEmpty()) "" else "  ${t.items.size}"
            val label = look.filter(t.title.uppercase() + count, !(t.isApps || t.isFolder))
            // Centered, but never over the time or the icons
            val room = 2 * minOf(w / 2 - left, iconsLeft - w / 2) - h * 0.6f
            if (room > h) {
                val shown = Ui.ellipsize(label, lookPaint, room)
                Ui.textCentered(c, shown, w / 2, cy, lookPaint)
                middleLeft = w / 2 - lookPaint.measureText(shown) / 2
                middleRight = w / 2 + lookPaint.measureText(shown) / 2
            }
        }
        if (ra != null) {
            raPaint.typeface = look.face
            raPaint.textSize = h * 0.3f * look.scale
            // Just after the time; no room there: left of the icons
            drawRa(c, ra, cy, h, raPaint, look.ink, look.ink, false,
                left + h * 0.45f, middleLeft - h * 0.4f, false, middleRight + h * 0.4f, iconsLeft - h * 0.45f, true)
        }
    }

    // As the top screen shows it (a style you're looking at in Settings, too)
    override fun onDraw(c: Canvas) {
        LauncherState.drawAs(LauncherState.shownTop) { drawStrip(c) }
        nextFrame()
    }

    private fun drawStrip(c: Canvas) {
        val h = height.toFloat()
        val w = width.toFloat()
        val cy = h * 0.55f
        val side = h * 0.75f
        if (onArt && Board.top) { drawBoardStrip(c, w, h); return }
        if (onArt) Skins.topLook()?.let { drawLookStrip(c, w, h, it); return }

        // Light top styles (parchment, paper sky) get dark ink instead of white
        val ink = if (onArt) Skins.topInk() else null
        // Minimal look (the games are up here): the style's own text color, so it reads on its background
        val fg = ink ?: if (onArt) 0xFFFFFFFF.toInt() else if (minimal) Skins.gridText() else Palette.pageText()
        val boardLetters = minimal && Board.bottom
        // (Terminal, Video store: their own letters there too)
        val skinFace = if (minimal && !boardLetters) Skins.bottom()?.face else null
        timePaint.typeface = if (boardLetters) Board.mono else skinFace ?: Skins.sansBold
        smallPaint.typeface = if (boardLetters) Board.mono else skinFace ?: Skins.sansBold
        if (onArt && ink == null) {
            timePaint.setShadowLayer(h * 0.06f, 0f, h * 0.015f, 0x99000000.toInt())
            smallPaint.setShadowLayer(h * 0.06f, 0f, h * 0.015f, 0x99000000.toInt())
        } else {
            timePaint.clearShadowLayer()
            smallPaint.clearShadowLayer()
        }
        timePaint.color = fg
        timePaint.textSize = h * 0.40f
        val time = Status.time(context)
        Ui.textLeft(c, time, side, cy, timePaint)
        val timeEnd = side + timePaint.measureText(time)

        smallPaint.textSize = h * 0.30f
        smallPaint.color = fg
        val pctText = "${SysStatus.pct}%"
        val pctW = smallPaint.measureText(pctText)
        val bh = h * 0.30f
        // [✈] [Wi-Fi] [Bluetooth]  [battery ⚡] 87%
        val batX = w - side - pctW - h * 0.15f - bh * 2.3f
        if (onArt && ink == null) {
            // Over the picture: the icons get the same soft shadow as the text
            p.setShadowLayer(h * 0.06f, 0f, h * 0.015f, 0x99000000.toInt())
            StatusIcons.shadow(h * 0.06f, h * 0.015f, 0x99000000.toInt())
        }
        StatusIcons.battery(c, batX, cy, bh, fg, p)
        Ui.textLeft(c, pctText, w - side - pctW, cy, smallPaint)
        smallPaint.clearShadowLayer()
        val bx = StatusIcons.icons(c, batX - h * 0.32f, cy, h * 0.3f, fg)
        p.clearShadowLayer()
        StatusIcons.noShadow()

        // RetroAchievements (signed in, a game that has them): the trophy and "12/45" just after the clock (or the button
        // there); no room there: left of the icons. Drawn last, only where it fits whole (never over the filter or a
        // button). [start]: where the clock (or the button after it) ends; [middleLeft] … [middleRight]: what's in the middle.
        val ra = raChip()
        fun raAt(start: Float, middleLeft: Float, middleRight: Float) {
            if (ra == null) return
            raPaint.typeface = smallPaint.typeface
            raPaint.textSize = h * 0.30f
            drawRa(c, ra, cy, h, raPaint, fg, fg, onArt && ink == null,
                start + h * 0.45f, middleLeft - h * 0.4f, false, max(start, middleRight) + h * 0.4f, bx - h * 0.45f, true)
        }
        /** (Once the button is drawn this time, or not) */
        fun afterButton() = if (screenButton && !btn.isEmpty) btn.right else timeEnd

        val t = st.tab ?: run { raAt(timeEnd, bx, timeEnd); return }
        if (t.id == Tab.ALL && st.onlyAllGames) {
            // Favorites is off / empty: "All games" is the only list, so no filter pill
            if (screenButton) drawScreenButton(c, timeEnd + h * 0.45f, bx - h * 0.4f, cy, h) else btn.setEmpty()
            raAt(afterButton(), bx, timeEnd)
            return
        }
        if (minimal) {
            // "All games  22" in plain text, centered (in the style's colors; board letters on the board)
            namePaint.typeface = if (boardLetters) Board.mono else skinFace ?: Skins.sansBold
            countPaint.typeface = if (boardLetters) Board.mono else skinFace ?: Skins.sans
            namePaint.textSize = h * 0.3f
            namePaint.color = if (boardLetters) Board.YELLOW else Skins.gridText()
            countPaint.textSize = h * 0.26f
            countPaint.color = Skins.gridSubText()
            val name = Ui.ellipsize(if (boardLetters) t.title.uppercase() else t.title, namePaint, w * 0.4f)
            val count = if (t.items.isEmpty()) "" else "  ${t.items.size}"
            val tw = namePaint.measureText(name) + countPaint.measureText(count)
            var left = w / 2 - tw / 2
            if (screenButton) {
                val right = drawScreenButton(c, timeEnd + h * 0.45f, bx - h * 0.4f - tw - h * 0.4f, cy, h)
                left = max(left, right + h * 0.4f)
            } else btn.setEmpty()
            Ui.textLeft(c, name, left, cy, namePaint)
            Ui.textLeft(c, count, left + namePaint.measureText(name), cy, countPaint)
            raAt(afterButton(), left, left + tw)
            return
        }
        // Pill: [L]  ● Game Boy Advance  128  [R]
        namePaint.typeface = Skins.sansBold
        countPaint.typeface = Skins.sans
        namePaint.textSize = h * 0.32f
        namePaint.color = Palette.text()
        countPaint.textSize = h * 0.28f
        countPaint.color = Palette.subText()
        val count = if (t.items.isEmpty()) "" else "  ${t.items.size}"
        val maxName = w * 0.4f
        val name = Ui.ellipsize(t.title, namePaint, maxName)
        val inner = h * 0.35f + namePaint.measureText(name) + countPaint.measureText(count)
        val glyph = h * 0.5f
        val pw = inner + glyph * 2 + h * 0.9f
        val ph = h * 0.66f
        var left = w / 2 - pw / 2
        if (screenButton) {
            // Button after the clock; the filter pill slides right to make room if it has to.
            val right = drawScreenButton(c, timeEnd + h * 0.45f, bx - h * 0.4f - pw - h * 0.4f, cy, h)
            left = max(left, right + h * 0.4f)
        } else btn.setEmpty()
        pillPaint.color = Palette.shadow()
        rect.set(left, cy - ph / 2 + h * 0.04f, left + pw, cy + ph / 2 + h * 0.04f)
        c.drawRoundRect(rect, ph / 2, ph / 2, pillPaint)
        pillPaint.color = Palette.card()
        rect.set(left, cy - ph / 2, left + pw, cy + ph / 2)
        c.drawRoundRect(rect, ph / 2, ph / 2, pillPaint)

        val canSwitch = !t.isApps
        drawShoulder(c, "L", left + h * 0.12f, cy, glyph, h, canSwitch)
        drawShoulder(c, "R", left + pw - h * 0.12f - glyph, cy, glyph, h, canSwitch)

        var x = left + h * 0.12f + glyph + h * 0.33f
        p.color = st.tabColor(t)
        c.drawCircle(x + h * 0.08f, cy, h * 0.09f, p)
        x += h * 0.35f
        Ui.textLeft(c, name, x, cy, namePaint)
        x += namePaint.measureText(name)
        Ui.textLeft(c, count, x, cy, countPaint)
        raAt(afterButton(), left, left + pw)
    }

    /**
     * [two little screens, bottom one lit]  Move grid to bottom
     * Tap it (or ▲ from the top row of games, then A) to bring the grid back to the bottom screen.
     */
    private fun drawScreenButton(c: Canvas, x0: Float, maxRight: Float, cy: Float, h: Float): Float {
        val bh = h * 0.62f
        val icon = bh * 0.62f
        btnText.textSize = h * 0.27f
        btnText.color = 0xFFFFFFFF.toInt()
        val full = "Move grid to bottom"
        val pad = bh * 0.42f
        val iconW = icon * 0.9f
        var label = full
        var bw = pad + iconW + pad * 0.6f + btnText.measureText(label) + pad
        if (x0 + bw > maxRight) {
            label = Ui.ellipsize(full, btnText, maxRight - x0 - pad * 2.6f - iconW)
            if (btnText.measureText(label) < btnText.measureText("Move…")) label = ""
            bw = if (label.isEmpty()) pad * 2 + iconW else pad + iconW + pad * 0.6f + btnText.measureText(label) + pad
        }
        btn.set(x0, cy - bh / 2, x0 + bw, cy + bh / 2)
        p.color = st.accent
        p.alpha = if (pressed) 200 else 255
        c.drawRoundRect(btn, bh / 2, bh / 2, p)
        p.alpha = 255

        // Icon: top screen (outline) over bottom screen (filled) with a small arrow between
        val ix = x0 + pad
        val top = cy - icon / 2
        val sw = icon * 0.09f
        ring.color = 0xFFFFFFFF.toInt()
        ring.strokeWidth = sw
        rect.set(ix, top, ix + iconW, top + icon * 0.42f)
        c.drawRoundRect(rect, sw, sw, ring)
        p.color = 0xFFFFFFFF.toInt()
        val bwid = iconW * 0.8f
        rect.set(ix + (iconW - bwid) / 2, top + icon * 0.58f, ix + (iconW + bwid) / 2, top + icon)
        c.drawRoundRect(rect, sw, sw, p)
        if (label.isNotEmpty()) Ui.textLeft(c, label, ix + iconW + pad * 0.6f, cy, btnText)

        if (st.zone == LauncherState.Zone.SCREEN) {
            // Controller focus ring, same shape as the button
            val s = h * 0.045f
            val o = s / 2 + h * 0.03f
            ring.color = Palette.text()
            ring.strokeWidth = s
            rect.set(btn.left - o, btn.top - o, btn.right + o, btn.bottom + o)
            c.drawRoundRect(rect, bh / 2 + o, bh / 2 + o, ring)
        }
        return btn.right
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!screenButton || btn.isEmpty) return false
        val inside = btn.contains(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (!inside) return false; pressed = true; invalidate() }
            MotionEvent.ACTION_MOVE -> if (pressed != inside) { pressed = inside; invalidate() }
            MotionEvent.ACTION_UP -> {
                if (pressed && inside) {
                    Sounds.ok()
                    (context as? Activity)?.let { st.reclaimBottom(it) }
                }
                pressed = false; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = false; invalidate() }
        }
        return true
    }

    private fun drawShoulder(c: Canvas, s: String, x: Float, cy: Float, size: Float, h: Float, on: Boolean) {
        p.color = if (on) Palette.bg() else Palette.card()
        rect.set(x, cy - size * 0.38f, x + size, cy + size * 0.38f)
        c.drawRoundRect(rect, size * 0.3f, size * 0.3f, p)
        smallPaint.textSize = h * 0.22f
        smallPaint.color = if (on) Palette.subText() else Palette.card()
        Ui.textCentered(c, s, rect.centerX(), cy, smallPaint)
    }
}

/** Name of the selected game/app, under the grid. */
class CaptionView(ctx: Context) : View(ctx), LauncherState.Listener {
    private val st = LauncherState
    private val titlePaint = Ui.textPaint(bold = true)
    private val subPaint = Ui.textPaint(bold = false)
    /** Minimal look: the name, and "PlayStation 2 · NetherSX2" smaller underneath. */
    var twoLines = false
        set(v) { field = v; invalidate() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); st.addListener(this) }
    override fun onDetachedFromWindow() { st.removeListener(this); super.onDetachedFromWindow() }
    override fun onSelectionChanged() = invalidate()
    override fun onItemsChanged() = invalidate()
    override fun onStyleChanged() = invalidate()

    override fun onDraw(c: Canvas) {
        val item = st.selectedItem() ?: return
        val h = height.toFloat()
        if (twoLines) {
            // In the style's colors (board letters on the Departure board); a long name gets smaller / two lines
            val board = Board.bottom
            val face = if (board) null else Skins.bottom()?.face          // (Terminal, Video store: their own letters)
            titlePaint.typeface = if (board) Board.mono else face ?: Skins.sansBold
            subPaint.typeface = if (board) Board.mono else face ?: Skins.sans
            titlePaint.color = if (board) Board.YELLOW else Skins.gridText()
            titlePaint.textSize = h * 0.3f
            subPaint.color = Skins.gridSubText()
            subPaint.textSize = h * 0.2f
            val sub = when (item) {
                is GameItem -> {
                    val sys = item.system
                    if (item.game.isApp) st.appGameText(item.game)
                    else listOfNotNull(sys?.name, sys?.let { st.emuFor(item.game, it)?.name ?: "no emulator" }).joinToString("  ·  ")
                }
                is AppItem -> "App"
                is FolderItem -> "Folder  ·  ${item.count} game${if (item.count == 1) "" else "s"}"
            }
            val title = if (board) item.title.uppercase() else item.title
            val maxW = width * 0.86f
            Fit.draw(c, title, titlePaint, width / 2f, h * 0.36f, maxW, center = true)
            Ui.textCentered(c, Ui.ellipsize(if (board) sub.uppercase() else sub, subPaint, maxW), width / 2f, h * 0.72f, subPaint)
            return
        }
        titlePaint.typeface = Skins.sansBold
        subPaint.typeface = Skins.sans
        titlePaint.color = Palette.pageText()
        titlePaint.textSize = h * 0.5f
        subPaint.color = Palette.pageSubText()
        subPaint.textSize = h * 0.36f
        val sub = when (item) {
            is GameItem -> if (st.tab?.mixed == true) "   ${item.system?.short ?: ""}" else ""
            is AppItem -> ""
            is FolderItem -> "   folder · ${item.count}"
        }
        val title = Ui.ellipsize(item.title, titlePaint, width * 0.8f)
        val tw = titlePaint.measureText(title)
        val sw = subPaint.measureText(sub)
        val x = (width - tw - sw) / 2f
        Ui.textLeft(c, title, x, h * 0.5f, titlePaint)
        Ui.textLeft(c, sub, x + tw, h * 0.5f, subPaint)
    }
}

/** Bottom strip on the top screen: which button does what. */
class HintStripView(ctx: Context) : View(ctx), LauncherState.Listener {
    private val st = LauncherState
    /** True on the dark Showcase screen: light text, see-through buttons. */
    var onArt = false
        set(v) { field = v; invalidate() }
    /** Always the normal game hints, even while Settings is open (for the style pictures in Settings). */
    var normal = false
    private val glyphPaint = Ui.paint()
    private val glyphEdge = Ui.paint(android.graphics.Paint.Style.STROKE)
    private val glyphText = Ui.textPaint(bold = true)
    private val labelPaint = Ui.textPaint(bold = false)
    private val rect = RectF()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); st.addListener(this) }
    override fun onDetachedFromWindow() { st.removeListener(this); super.onDetachedFromWindow() }
    override fun onStyleChanged() = invalidate()
    override fun onItemsChanged() = invalidate()
    override fun onSelectionChanged() = invalidate()

    private val sansBold = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    private val sans = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)

    // As the top screen shows it (a style you're looking at in Settings, too)
    override fun onDraw(c: Canvas) = LauncherState.drawAs(LauncherState.shownTop) { drawStrip(c) }

    private fun drawStrip(c: Canvas) {
        val h = height.toFloat()
        val cy = h * 0.45f
        val r = h * 0.24f
        // Departure board: typewriter-style capitals, buttons as flap cells, A in yellow
        val board = onArt && Board.top
        // Terminal / Video store: capitals in their own letters, solid keys
        val look = if (onArt && !board) Skins.topLook() else null
        val caps = board || look != null
        val ks = look?.scale ?: 1f
        glyphText.typeface = if (board) Board.mono else look?.face ?: sansBold
        labelPaint.typeface = if (board) Board.mono else look?.face ?: sans
        glyphText.textSize = h * 0.24f * ks
        labelPaint.textSize = h * (if (board) 0.25f else 0.28f) * ks
        val ink = if (onArt) Skins.hintInk() else null
        labelPaint.color = when {
            board -> Board.DIM
            look != null -> look.dim
            ink != null -> (ink and 0x00FFFFFF) or (0xD9 shl 24)
            onArt -> 0xCCFFFFFF.toInt()
            else -> Palette.pageSubText()
        }

        val apps = st.tab?.isApps == true
        // (Pictures in Settings: always the hints you see on the games)
        val zone = if (normal) LauncherState.Zone.GRID else st.zone
        val dockMove = zone == LauncherState.Zone.DOCK && DockView.current?.keyMoving == true
        val freeHints = if (!normal && !st.optionsOpen) FreeGrid.hints() else null
        val items = if (freeHints != null) freeHints.let { list -> if (caps) list.map { (g, l) -> g to l.uppercase() } else list }
        else if (!normal && Framing.active) listOf(
            "A" to "Save",
            "D-PAD" to "Move",
            "L R" to "Zoom",
            "X" to "Whole / fill",
            "SELECT" to "Reset",
            "B" to "Cancel",
        ).let { list -> if (caps) list.map { (g, l) -> g to l.uppercase() } else list }
        else if (st.optionsOpen && !normal) {
            when {
                st.choosingFor != null -> listOf("A" to "Select", "B" to "Cancel")
                st.previewTop != null -> listOf("A" to "Use ${st.previewTop?.short}", "B" to "Back", "Y" to "Done")
                OptionsView.host?.inSubPage == true -> listOf("A" to "Select", "B" to "Back", "Y" to "Done")
                else -> listOf("A" to "Select", "B" to "Close")
            }
        } else if (!normal && st.moving || dockMove) listOf(
            (if (dockMove) "◀ ▶" else "D-PAD") to "Move",
            "A" to "Drop here",
        ) else if (zone == LauncherState.Zone.DOCK) listOf(
            "A" to "Open",
            "Y" to "Options",
            "L2 R2" to "Next app",
            "◀ ▶" to "Choose",
            "▼" to "Back to games",
        ) else if (zone == LauncherState.Zone.SCREEN) listOf(
            "A" to "Move grid to bottom screen",
            "▼" to "Back to games",
        ) else if (zone == LauncherState.Zone.BAR) listOf(
            "A" to "Select",
            "◀ ▶" to "Choose",
            "▲" to "Dock",
            "B" to "Back to games",
        ) else listOf<Pair<String, String>?>(
            "A" to if (st.selectedItem() is GameItem) "Launch" else "Open",
            if (FreeGrid.editable()) "Y" to "Options · Edit" else "Y" to "Options",
            if (apps) "B" to "Back to games" else if (st.openFolder != null) "B" to "Close folder" else if (st.onlyAllGames) null else "L R" to "Filter",
            "X" to if (apps) "Games" else "Apps",
            "L2 R2" to if (st.screenButtonShown) "Move grid" else "Dock",
            // (folders and widgets can't be favorites)
            if (FreeGrid.widgetSelected() || st.selectedItem().let { it == null || it is FolderItem }) null else "SELECT" to "Favorite",
            "START" to "Settings",
        ).filterNotNull().let { list -> if (caps) list.map { (g, l) -> g to l.uppercase() } else list }
        var space = h * 0.7f
        var gr = r                    // glyph radius
        var lg = h * 0.15f            // gap between glyph and label
        var widths = items.map { (g, l) -> glyphW(g, gr) + lg + labelPaint.measureText(l) }
        val fullW = widths.sum() + space * (items.size - 1)
        if (fullW > width * 0.96f) {
            // Too many hints for the width: shrink them a little so they all fit.
            val k = width * 0.96f / fullW
            glyphText.textSize *= k
            labelPaint.textSize *= k
            space *= k; gr *= k; lg *= k
            widths = items.map { (g, l) -> glyphW(g, gr) + lg + labelPaint.measureText(l) }
        }
        var x = (width - widths.sum() - space * (items.size - 1)) / 2f
        for ((idx, it) in items.withIndex()) {
            val gw = glyphW(it.first, gr)
            glyphPaint.color = when {
                board -> Board.CELL
                look != null -> if (idx == 0) look.hi else look.key
                idx == 0 -> st.accent
                ink != null -> (ink and 0x00FFFFFF) or (0x24 shl 24)
                onArt -> 0x33FFFFFF
                else -> Palette.card()
            }
            rect.set(x, cy - gr, x + gw, cy + gr)
            val gRad = if (board) gr * 0.3f else if (look != null) gr * 2f * look.round else gr
            c.drawRoundRect(rect, gRad, gRad, glyphPaint)
            if (look != null && idx != 0 && look.keyEdge != 0) {
                glyphEdge.color = look.keyEdge
                glyphEdge.strokeWidth = max(1.5f, gr * 0.1f)
                val o = glyphEdge.strokeWidth / 2
                rect.inset(o, o)
                c.drawRoundRect(rect, gRad, gRad, glyphEdge)
            }
            glyphText.color = when {
                board -> if (idx == 0) Board.YELLOW else Board.TEXT
                look != null -> if (idx == 0) look.onHi else look.ink
                idx == 0 -> 0xFFFFFFFF.toInt()
                ink != null -> ink
                onArt -> 0xFFFFFFFF.toInt()
                else -> Palette.text()
            }
            Ui.textCentered(c, it.first, x + gw / 2, cy, glyphText)
            Ui.textLeft(c, it.second, x + gw + lg, cy, labelPaint)
            x += widths[idx] + space
        }
    }

    private fun glyphW(g: String, r: Float) = max(r * 2, glyphText.measureText(g) + r * 1.1f)
}
