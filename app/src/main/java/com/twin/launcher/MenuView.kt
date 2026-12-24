package com.twin.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/** A small pop-up list of actions (long-press menu). Works with touch and the controller. */
class MenuView(ctx: Context) : View(ctx) {

    private var title = ""
    private var items: List<Pair<String, () -> Unit>> = emptyList()
    /** Each row's own typeface (the Clock's fonts), or null: the menu's. */
    private var faces: List<android.graphics.Typeface?>? = null
    private var focus = 0
    private var pressedRow = -1
    /** Long lists scroll: how far (in pixels), how many rows fit, and how high one is. */
    private var pos = 0f
    private var fit = 1
    private var rowH = 1f
    /** Just opened: the row the ring starts on is in sight at once. */
    private var fresh = true
    private val glide = Glide(this)
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
    private val maxPos get() = (items.size - fit).coerceAtLeast(0) * rowH
    private var downY = 0f
    private var downPos = 0f
    private var dragged = false
    val isOpen get() = visibility == VISIBLE

    private val p = Ui.paint()
    private val shadow = Ui.paint()
    private val titlePaint = Ui.textPaint(bold = true)
    private val rowPaint = Ui.textPaint(bold = true)
    private val rowFace = rowPaint.typeface
    private val card = RectF()
    private val rows = ArrayList<RectF>()
    /** The item of the first one in [rows]. */
    private var firstRow = 0
    private val list = RectF()

    init { visibility = GONE }

    /** [at]: the item the ring starts on (e.g. the one in use). [faces]: each row written in its own typeface. */
    fun show(title: String, items: List<Pair<String, () -> Unit>>, at: Int = 0, faces: List<android.graphics.Typeface?>? = null) {
        this.title = title
        this.items = items
        this.faces = faces
        focus = at.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        pos = 0f
        fresh = true
        glide.stop()
        visibility = VISIBLE
        invalidate()
    }

    fun close() { visibility = GONE }

    private fun run(i: Int) {
        val a = items.getOrNull(i) ?: return
        close()
        Sounds.ok()
        a.second()
    }

    /** Controller while the menu is open. Every key is used, so nothing happens behind it. */
    fun handleKey(keyCode: Int, first: Boolean): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (focus > 0) { focus--; Sounds.move() }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (focus < items.size - 1) { focus++; Sounds.move() }
            // L1 / R1: a page up / down in a list longer than the screen
            KeyEvent.KEYCODE_BUTTON_L1 -> if (items.size > fit && focus > 0) { focus = (focus - (fit - 1).coerceAtLeast(1)).coerceAtLeast(0); Sounds.move() }
            KeyEvent.KEYCODE_BUTTON_R1 -> if (items.size > fit && focus < items.size - 1) { focus = (focus + (fit - 1).coerceAtLeast(1)).coerceAtMost(items.size - 1); Sounds.move() }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) run(focus)
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_Y -> if (first) close()
        }
        if (!fresh) inSight(focus).let { if (it != glide.settled(pos)) glide.slide(pos, it) }
        invalidate()
        return true
    }

    /** Where the list has to be so row [i] is whole on the screen (where it is, if it is already). */
    private fun inSight(i: Int): Float {
        val now = glide.settled(pos)
        return when {
            i * rowH < now -> i * rowH
            (i + 1 - fit) * rowH > now -> (i + 1 - fit) * rowH
            else -> now
        }.coerceIn(0f, maxPos)
    }

    /** Scrolled with a finger: the ring stays on a row you can see. */
    private fun keepRing() {
        val a = kotlin.math.ceil(pos / rowH - 0.01f).toInt()
        focus = focus.coerceIn(a, (kotlin.math.floor(pos / rowH + 0.01f).toInt() + fit - 1).coerceAtLeast(a)).coerceIn(0, items.size - 1)
    }

    override fun computeScroll() {
        val flick = glide.flicked
        glide.next(pos)?.let { pos = it.coerceIn(0f, maxPos); if (flick) keepRing() }
    }

    private fun rowAt(e: MotionEvent): Int {
        if (!list.contains(e.x, e.y)) return -1
        val r = rows.indexOfFirst { it.contains(e.x, e.y) }
        return if (r >= 0) firstRow + r else -1
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        glide.finger(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // (still going after a flick: this touch only stops it)
                val moving = glide.flicked
                glide.stop()
                downY = e.y; downPos = pos; dragged = moving
                pressedRow = if (moving) -1 else rowAt(e)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (items.size > fit) {
                // Drag up / down to scroll a long list
                if (!dragged && kotlin.math.abs(e.y - downY) > slop) { dragged = true; downY = e.y; pressedRow = -1 }
                if (dragged) { pos = (downPos + downY - e.y).coerceIn(0f, maxPos); keepRing() }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val v = glide.lift()
                val item = rowAt(e)
                val was = pressedRow
                pressedRow = -1
                when {
                    dragged -> glide.flick(pos, v, maxPos)
                    item >= 0 && item == was -> run(item)
                    !card.contains(e.x, e.y) -> close()
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressedRow = -1; invalidate() }
        }
        return true   // block touches behind the menu
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val u = min(w, h)
        c.drawColor(0x66000000)

        val rh = u * 0.1f
        val pad = u * 0.04f
        val cw = min(w * 0.82f, u * 0.9f)
        // A title too long for one line gets a second one (a question has to be read to its end)
        titlePaint.textSize = u * 0.034f
        val titleLines = Ui.wrap(title, titlePaint, cw - pad * 2, 2)
        val titleH = if (titleLines.size > 1) u * 0.145f else u * 0.1f
        // As many rows as fit; longer lists scroll (D-pad, or drag)
        fit = ((h * 0.92f - titleH - pad) / rh).toInt().coerceAtLeast(3).coerceAtMost(items.size.coerceAtLeast(1))
        if (rh != rowH) { pos = pos / rowH * rh; rowH = rh }
        if (fresh) { fresh = false; pos = inSight(focus) }
        pos = pos.coerceIn(0f, maxPos)
        val ch = titleH + rh * fit + pad
        card.set((w - cw) / 2, (h - ch) / 2, (w + cw) / 2, (h + ch) / 2)
        shadow.color = 0x40000000
        c.drawRoundRect(card.left, card.top + u * 0.015f, card.right, card.bottom + u * 0.015f, u * 0.05f, u * 0.05f, shadow)
        p.color = Palette.card()
        c.drawRoundRect(card, u * 0.05f, u * 0.05f, p)

        titlePaint.color = Palette.subText()
        val lineH = u * 0.045f
        for ((i, line) in titleLines.withIndex())
            Ui.textCentered(c, line, card.centerX(), card.top + titleH * 0.55f + (i - (titleLines.size - 1) / 2f) * lineH, titlePaint)

        rows.clear()
        list.set(card.left, card.top + titleH, card.right, card.top + titleH + rh * fit)
        firstRow = (pos / rh).toInt()
        var y = list.top + firstRow * rh - pos
        c.save()
        c.clipRect(list)
        for (i in firstRow until items.size) {
            if (y >= list.bottom - 0.5f) break
            val it = items[i]
            val r = RectF(card.left + pad * 0.5f, y, card.right - pad * 0.5f, y + rh)
            rows.add(r)
            if (i == focus || i == pressedRow) {
                p.color = (LauncherState.accent and 0x00FFFFFF) or (0x2A shl 24)
                c.drawRoundRect(r, rh * 0.3f, rh * 0.3f, p)
            }
            rowPaint.color = if (it.first.startsWith("Hide") || it.first.startsWith("Remove")) 0xFFE5484D.toInt() else Palette.text()
            rowPaint.textSize = u * 0.04f
            rowPaint.typeface = faces?.getOrNull(i) ?: rowFace
            Ui.textLeft(c, Ui.ellipsize(it.first, rowPaint, r.width() - pad * 1.6f), r.left + pad, r.centerY(), rowPaint)
            y += rh
        }
        c.restore()
        // More above / below
        if (items.size > fit) {
            titlePaint.color = Palette.subText()
            titlePaint.textSize = u * 0.03f
            val x = card.right - pad * 0.9f
            if (pos > 1f) Ui.textCentered(c, "▲", x, card.top + titleH * 0.55f, titlePaint)
            if (pos < maxPos - 1f) Ui.textCentered(c, "▼", x, card.bottom - pad * 0.45f, titlePaint)
        }
    }
}

/** Builds the options menus (Y button / hold a tile) and shows them on the screen that has the grid. */
object Menus {
    /** The menu of the screen showing the grid (bottom screen, or top in single-screen mode). */
    var host: MenuView? = null
    /** The options card (Y on a game, app or folder) on that screen. */
    var sheet: ItemSheetView? = null

    val isOpen get() = host?.isOpen == true || sheet?.isOpen == true

    /**
     * A screen's views are gone (its activity closed, or its layout was rebuilt): forget the menus, options card,
     * picture picker and Settings that belong to it, so the buttons never go to one you can't see (and the old
     * screen isn't kept in memory). The screen showing the grid sets its own again.
     */
    fun forget(ctx: android.content.Context) {
        if (host?.context === ctx) host = null
        if (sheet?.context === ctx) sheet = null
        if (Picker.host?.context === ctx) Picker.host = null
        if (OptionsView.host?.context === ctx) OptionsView.host = null
    }

    /** A list menu opened from the options card shows over it (it's later in the layout); it gets the buttons first. */
    fun handleKey(keyCode: Int, first: Boolean): Boolean = when {
        host?.isOpen == true -> host?.handleKey(keyCode, first) ?: false
        sheet?.isOpen == true -> sheet?.key(keyCode, first) ?: false
        else -> false
    }

    /** Game / app / folder options (Y button, or hold a tile): the options card (see [ItemSheetView]). */
    fun forItem(ctx: Context, item: Item) {
        host?.close()
        sheet?.show { ItemSheets.page(ctx, item) }
    }

    /** Takes a pinned shortcut (a Winlator game …) off Twin. The app can add it again. */
    fun removeShortcut(ctx: Context, app: AppEntry) {
        LauncherState.removeShortcut(app)
        Notes.show(ctx, "Removed “${app.label}”")
    }

    /** Y → Top screen background (folders and apps; games have it under "Box art, background & logo"). */
    fun background(ctx: Context, item: Item) {
        val list = ArrayList<Pair<String, () -> Unit>>()
        list += "From SteamGridDB…" to { Picker.openBackground(ctx, item.key, item.title, item.title) }
        list += "Choose a picture from my files…" to {
            (ctx as? ImagePicking)?.pickImage { uri -> Backgrounds.save(ctx, item.key, uri) }
                ?: Notes.show(ctx, "No file picker here")
        }
        if (Backgrounds.has(item.key)) list += "Remove background" to { Backgrounds.remove(item.key); Sounds.ok() }
        host?.show("${item.title}: top screen background", list)
    }

    /** Y on a folder → Change icon: a picture from your files, or back to the default look. */
    fun folderIcon(ctx: Context, sys: GameSystem) {
        val list = ArrayList<Pair<String, () -> Unit>>()
        val own = FolderIcons.has(sys.id)
        val style = FolderIcons.style(sys.id)
        fun mark(on: Boolean) = if (on) "✓  " else "     "
        list += (mark(!own && style == FolderIcons.Style.PLATFORM) + "Platform picture") to {
            FolderIcons.setStyle(sys.id, FolderIcons.Style.PLATFORM); Sounds.ok()
        }
        list += (mark(!own && style == FolderIcons.Style.COVERS) + "Game covers (first 4)") to {
            FolderIcons.setStyle(sys.id, FolderIcons.Style.COVERS); Sounds.ok()
        }
        list += "     From SteamGridDB…" to { Picker.openFolderIcon(ctx, sys) }
        list += "     From my files…" to {
            (ctx as? ImagePicking)?.pickImage { uri -> FolderIcons.save(ctx, sys.id, uri) }
                ?: Notes.show(ctx, "No file picker here")
        }
        host?.show("${sys.name} folder icon" + if (own) " (your picture now)" else "", list)
    }

    /** Choose the emulator for a system (✓ = the one in use). */
    fun emulators(ctx: Context, sys: GameSystem) {
        val st = LauncherState
        val cur = st.emuFor(sys)
        val list = ArrayList<Pair<String, () -> Unit>>()
        val found = st.installedEmus(sys)
        for (e in found) {
            list += ((if (e.id == cur?.id) "✓  " else "     ") + e.name + if (e.custom) "  (your pick)" else "") to { st.setEmu(sys, e); Sounds.ok() }
        }
        list += "     Other app…  (pick any installed app)" to { otherApp(ctx, sys) }
        list += "     Find emulators in Play Store" to { Launch.storeSearch(ctx, "${sys.name} emulator") }
        host?.show(if (found.isEmpty()) "No ${sys.short} emulator found – pick yours" else "${sys.name} emulator", list)
    }

    /** Every installed app; the ones that look like emulators first. [game]: for that game only, else for the whole system. */
    fun otherApp(ctx: Context, sys: GameSystem, game: Game? = null) {
        val st = LauncherState
        val hints = listOf("emu", "sx2", "retroarch", "ppsspp", "dolphin", "citra", "azahar", "yuzu", "eden", "citron",
            "sudachi", "drastic", "melon", "duckstation", "flycast", "redream", "mupen", "lemuroid", "skyline", "kenji",
            "nether", "aether", "vita3k", "winlator", "pizza", "snes", "gba", "nds", "psx", "ps2", "psp", "switch")
        fun looksLikeEmu(a: AppEntry) = hints.any { a.pkg.lowercase().contains(it) || a.label.lowercase().contains(it) }
        val apps = st.allApps.filter { it.shortcut == null }.sortedWith(compareBy<AppEntry> { !looksLikeEmu(it) }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        val list = ArrayList<Pair<String, () -> Unit>>()
        for (a in apps) list += a.label to {
            if (game != null) {
                st.setGameCustomEmu(game, a)
                Notes.show(ctx, "${a.label} will open ${game.title}")
            } else {
                st.setCustomEmu(sys, a)
                Notes.show(ctx, "${a.label} will open your ${sys.short} games")
            }
        }
        if (list.isEmpty()) { Notes.show(ctx, "Apps are still loading"); return }
        host?.show("Which app plays ${sys.short} games?", list)
    }

    fun forDock(ctx: Context, app: AppEntry) {
        val list = ArrayList<Pair<String, () -> Unit>>()
        val toBottom = Launch.opensOnBottom(ctx, app)
        list += (if (toBottom) "Open on bottom screen" else "Open") to { Launch.item(ctx, AppItem(app)) }
        if (Launch.secondaryDisplay(ctx) != null) {
            if (toBottom) list += "Open on top screen" to { Launch.appOnTop(ctx, app) }
            else list += "Open on bottom screen" to { Launch.appOnBottom(ctx, app) }
        }
        val index = LauncherState.dockApps().indexOfFirst { it.key == app.key }
        if (LauncherState.dockApps().size > 1 && index >= 0) {
            list += "Move" to { DockView.current?.startKeyMove(index) }
        }
        list += "Remove from dock" to { LauncherState.toggleDock(app) }
        list += "App info" to { Launch.appInfo(ctx, app) }
        host?.show(app.label, list)
    }
}
