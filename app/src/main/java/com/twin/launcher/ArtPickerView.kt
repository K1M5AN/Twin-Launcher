package com.twin.launcher

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.LruCache
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import kotlin.math.max
import kotlin.math.min

/**
 * "Box art & logo" screen (manual scraping, like Cocoon). Three pages:
 *   SEARCH  – find the game on SteamGridDB (name filled in, you can change it)
 *   BOXES   – 4 boxes: Square tile · Box art · Logo · Background. Tap a box to choose where its picture comes
 *             from: SteamGridDB or your own files. ✕ clears a box.
 *             "Auto-fill" puts the best SteamGridDB picture in every empty box.
 *   CHOOSE  – all pictures of one kind; tap the one you like.
 *
 * One-picture mode (from the Y menu, "From SteamGridDB…"):
 *   - a top-screen background for a folder or an app, or
 *   - a folder icon (square pictures).
 *   SEARCH (any game name) → CHOOSE a picture → saved, and the screen closes.
 */
class ArtPickerView(ctx: Context) : TouchCanvasView(ctx) {

    private enum class Page { SEARCH, BOXES, CHOOSE }

    private var game: Game? = null
    /** One-picture mode: what gets the picture, and how it's saved. */
    class Single(
        val title: String,                 // e.g. "Background for PlayStation 2"
        val kind: ArtKind,                 // HERO = background, SQUARE = folder icon
        val save: (ByteArray) -> Boolean,
        val has: () -> Boolean,
        val remove: () -> Unit,
        val removeLabel: String,
    )
    private var single: Single? = null
    private val bgKey get() = single
    private var bgTitle = ""
    private var page = Page.SEARCH
    private var query = ""
    private var hits: List<Sgdb.Hit>? = null
    private var gameId = -1
    private var gameName = ""
    private var kind = ArtKind.SQUARE
    private var choices: List<Sgdb.Grid>? = null
    private var busy: String? = null     // "Searching…", "Saving…"
    private var error: String? = null
    private var request = 0              // ignore late answers from older requests
    private var lastPage = ""

    private val main = Handler(Looper.getMainLooper())
    /** Downloads: one set of 3 workers for every picker (they stop by themselves when there's nothing to do). */
    private val net get() = Picker.net
    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val loadingThumbs = HashSet<String>()
    private val img = Ui.paint()
    private val big = Ui.textPaint(bold = true)
    private val clip = Path()
    private val artListener: () -> Unit = { invalidate() }

    val isOpen get() = visibility == VISIBLE

    /** The ring starts on a box, a picture or the search, not on the header's buttons. */
    override val notFirst = setOf("close", "back", "change")

    init { visibility = GONE }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Art.listeners.add(artListener) }
    override fun onDetachedFromWindow() { Art.listeners.remove(artListener); super.onDetachedFromWindow() }

    /** One-picture mode: find a background or a folder icon on SteamGridDB. */
    fun openSingle(s: Single, search: String) {
        game = null
        single = s
        bgTitle = s.title
        query = search
        gameId = -1
        hits = null; choices = null; error = null; busy = null
        focusId = null
        kind = s.kind
        page = Page.SEARCH
        visibility = VISIBLE
        search()
    }

    fun open(g: Game) {
        single = null
        game = g
        query = g.title
        hits = null; choices = null; error = null; busy = null
        focusId = null
        visibility = VISIBLE
        val id = Sgdb.matchedId(g)
        if (id != null) {
            // Already matched before: straight to the 4 boxes.
            gameId = id
            gameName = Sgdb.matchedName(g).ifEmpty { g.title }
            page = Page.BOXES
            invalidate()
        } else if (Sgdb.hasKey) {
            gameId = -1
            page = Page.SEARCH
            search()
        } else {
            // No API key: you can still use your own pictures.
            gameId = -1
            gameName = ""
            page = Page.BOXES
            invalidate()
        }
    }

    /** Go to SteamGridDB search (asks for the API key first if needed). */
    private fun findOnSgdb() {
        if (Sgdb.hasKey) search() else Picker.askKey(context) { search() }
    }

    /** Tap on a box: choose where the picture comes from. */
    private fun boxMenu(k: ArtKind) {
        val g = game ?: return
        val list = ArrayList<Pair<String, () -> Unit>>()
        list += "From SteamGridDB" to { if (gameId > 0) openKind(k) else findOnSgdb() }
        list += "From my files" to { pickFile(k) }
        if (Art.has(g, k)) list += "Remove ${k.label.lowercase()}" to { Art.remove(g, k); Sounds.ok() }
        val menu = Menus.host
        if (menu != null) menu.show(k.label, list) else openKind(k)
    }

    /** Your own picture: Android's file picker (Downloads, SD card, Gallery …). */
    private fun pickFile(k: ArtKind) {
        val g = game ?: return
        val host = context as? ImagePicking ?: return
        host.pickImage { uri -> saveFrom(g, k) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } }
    }

    private fun saveFrom(g: Game, k: ArtKind, read: () -> ByteArray?) {
        val id = ++request
        page = Page.BOXES
        busy = "Saving…"; error = null
        error = null
        invalidate()
        net.execute {
            val ok = runCatching { read()?.let { Art.save(g, k, it) } ?: false }.getOrDefault(false)
            main.post {
                if (id != request) return@post
                busy = null
                if (ok) Sounds.fav() else error = "That file isn't a picture Twin can use"
                invalidate()
            }
        }
    }

    fun close() {
        visibility = GONE
        game = null
        single = null
        request++
        thumbs.evictAll()        // the thumbnails (up to 24 MB) aren't kept once it's closed
    }

    /** B / Back: CHOOSE → BOXES, SEARCH → BOXES (if matched) → close. */
    fun back() {
        error = null; busy = null; focusId = null
        if (bgKey != null) {
            // Background mode: CHOOSE → the search results → close
            if (page == Page.CHOOSE) { request++; page = Page.SEARCH } else close()
            invalidate()
            return
        }
        when (page) {
            // The 4 boxes work even without a match. From a box's pictures: the ring is back on that box.
            Page.CHOOSE, Page.SEARCH -> { request++; if (page == Page.CHOOSE) focusId = "box:${kind.name}"; page = Page.BOXES }
            Page.BOXES -> close()
        }
        invalidate()
    }

    // ---------------------------------------------------------------- network

    private fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        val id = ++request
        page = Page.SEARCH
        busy = "Searching…"; error = null; hits = null
        invalidate()
        net.execute {
            val result = runCatching { Sgdb.search(q) }
            main.post {
                if (id != request) return@post
                busy = null
                result.onSuccess { hits = it }.onFailure { error = it.message ?: "Search failed" }
                invalidate()
            }
        }
    }

    private fun pickGame(h: Sgdb.Hit) {
        single?.let { s ->
            // One-picture mode: straight to that game's pictures of this kind
            gameId = h.id
            gameName = h.name
            openKind(s.kind)
            return
        }
        val g = game ?: return
        Sgdb.rememberMatch(g, h)
        gameId = h.id
        gameName = h.name
        page = Page.BOXES
        focusId = null
        invalidate()
    }

    private fun openKind(k: ArtKind) {
        kind = k
        page = Page.CHOOSE
        focusId = null
        val id = ++request
        busy = "Loading ${k.label.lowercase()}…"; error = null; choices = null
        invalidate()
        val gid = gameId
        net.execute {
            val result = runCatching { Sgdb.assets(gid, k) }
            main.post {
                if (id != request) return@post
                busy = null
                if (focusId in notFirst) focusId = null      // (it waited in the header while there was nothing else)
                result.onSuccess { choices = it }.onFailure { error = it.message ?: "Couldn't load pictures" }
                invalidate()
            }
        }
    }

    /** The picture you picked is still being downloaded and saved (also after B, when [busy] is gone). */
    private var saving = false

    private fun choose(gr: Sgdb.Grid) {
        if (saving) {           // two at once could end in the wrong order
            if (busy == null) Notes.show(context, "Still saving the last picture")
            return
        }
        saving = true
        single?.let { s ->
            val id = ++request
            busy = "Saving…"; error = null
            invalidate()
            net.execute {
                val saved = runCatching { s.save(Sgdb.download(gr.url)) }
                val ok = saved.getOrDefault(false)
                main.post {
                    saving = false
                    if (id != request) return@post
                    busy = null
                    if (ok) { Sounds.fav(); close() } else { error = whyNot(saved); invalidate() }
                }
            }
            return
        }
        val g = game ?: run { saving = false; return }
        val k = kind
        val id = ++request
        busy = "Saving…"; error = null
        invalidate()
        net.execute {
            val saved = runCatching { Art.save(g, k, Sgdb.download(gr.url)) }
            val ok = saved.getOrDefault(false)
            main.post {
                saving = false
                if (id != request) return@post
                busy = null
                if (ok) {
                    Sounds.fav()
                    page = Page.BOXES
                    focusId = "box:${k.name}"         // (the ring is back on the box you filled)
                } else {
                    error = whyNot(saved)
                }
                invalidate()
            }
        }
    }

    /** A picture from SteamGridDB that wasn't saved: no connection, or nothing to see in it / not a picture. */
    private fun whyNot(saved: Result<Boolean>) =
        if (saved.isFailure) "Couldn't download this picture" else "This picture is empty or damaged, try another one"

    private fun autoFill() {
        val g = game ?: return
        val id = ++request
        busy = "Filling empty boxes…"; error = null
        invalidate()
        val gid = gameId
        net.execute {
            val result = runCatching { Sgdb.Auto.fillGame(g, gid) }
            main.post {
                if (id != request) return@post
                busy = null
                result.onSuccess { n ->
                    Notes.show(context, if (n == 0) "Nothing new found" else "Added $n picture" + (if (n > 1) "s" else ""))
                }.onFailure { error = it.message ?: "Couldn't fill the boxes" }
                invalidate()
            }
        }
    }

    private fun thumb(url: String, maxPx: Int): Bitmap? {
        thumbs.get(url)?.let { return it }
        if (!loadingThumbs.add(url)) return null
        net.execute {
            val bmp = runCatching {
                val bytes = Sgdb.download(url)
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var sample = 1
                while (max(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
            main.post {
                loadingThumbs.remove(url)
                if (bmp != null && isOpen) { thumbs.put(url, bmp); invalidate() }    // closed meanwhile: not kept
            }
        }
        return null
    }

    private fun editQuery() {
        Picker.textDialog(context, "Search SteamGridDB", query, "Search") { text ->
            query = text
            search()
        }
    }

    // ---------------------------------------------------------------- drawing helpers

    /** Draw [bmp] inside [r]: fit (whole picture) or fill (crop). */
    private fun drawPic(c: Canvas, bmp: Bitmap, r: RectF, fill: Boolean, radius: Float) {
        val s = if (fill) max(r.width() / bmp.width, r.height() / bmp.height) else min(r.width() / bmp.width, r.height() / bmp.height)
        val bw = bmp.width * s
        val bh = bmp.height * s
        val dst = RectF(r.centerX() - bw / 2, r.centerY() - bh / 2, r.centerX() + bw / 2, r.centerY() + bh / 2)
        c.save()
        clip.reset()
        clip.addRoundRect(r, radius, radius, Path.Direction.CW)
        c.clipPath(clip)
        c.drawBitmap(bmp, null, dst, img)
        c.restore()
    }

    /** The ✕ in a picture's corner. */
    override fun inCorner(id: String) = id.startsWith("clear:")

    /** Logos are often white: show them on a dark card (a black one on a light card). */
    private fun bgFor(k: ArtKind, bmp: Bitmap?) = when {
        k != ArtKind.LOGO -> Palette.card()
        bmp != null && Logos.dark(bmp) -> 0xFFE4E7ED.toInt()
        else -> 0xFF2B303A.toInt()
    }

    // ---------------------------------------------------------------- drawing

    override fun onDraw(c: Canvas) {
        btns.clear()
        val g = game
        val bg = bgKey
        if (g == null && bg == null) return
        val name = g?.title ?: bgTitle
        val w = width.toFloat()
        val h = height.toFloat()
        val u = min(w, h)
        val m = u * 0.05f
        val key = "$page:$kind:$gameId"
        if (key != lastPage) { lastPage = key; scrollY = 0f }

        // Header: title + Close (+ Back / Change game)
        val headerY = h * 0.075f
        val dh = h * 0.075f
        rect.set(w - m - u * 0.19f, headerY - dh / 2, w - m, headerY + dh / 2)
        pill(c, rect, "close", "Close", Palette.card(), Palette.text(), dh * 0.4f) { close() }
        var titleRight = rect.left - m * 0.4f
        when (page) {
            Page.CHOOSE -> {
                rect.set(titleRight - u * 0.17f, headerY - dh / 2, titleRight, headerY + dh / 2)
                pill(c, rect, "back", "‹ Back", Palette.card(), Palette.text(), dh * 0.4f) { back() }
                titleRight = rect.left - m * 0.4f
            }
            Page.BOXES -> {
                rect.set(titleRight - u * 0.3f, headerY - dh / 2, titleRight, headerY + dh / 2)
                pill(c, rect, "change", if (gameId > 0) "Change game" else "Find on SGDB", Palette.card(), Palette.text(), dh * 0.38f) { findOnSgdb() }
                titleRight = rect.left - m * 0.4f
            }
            // (To the 4 boxes: your own pictures are there, also when SteamGridDB doesn't know the game or can't be reached.)
            Page.SEARCH -> if (g != null) {
                rect.set(titleRight - u * 0.17f, headerY - dh / 2, titleRight, headerY + dh / 2)
                pill(c, rect, "back", "‹ Back", Palette.card(), Palette.text(), dh * 0.4f) { back() }
                titleRight = rect.left - m * 0.4f
            }
        }
        text.color = Palette.text()
        text.textSize = u * 0.05f
        val title = when {
            bg != null && page == Page.SEARCH -> name
            bg != null -> "Choose ${if (bg.kind == ArtKind.HERO) "a background" else "an icon"} ($gameName)"
            page == Page.SEARCH -> "Find: $name"
            page == Page.BOXES -> name
            else -> "Choose ${kind.label.lowercase()}"
        }
        Ui.textLeft(c, Ui.ellipsize(title, text, titleRight - m), m, headerY, text)

        when (page) {
            Page.SEARCH -> drawSearch(c, g, w, h, u, m)
            Page.BOXES -> if (g != null) drawBoxes(c, g, w, h, u, m)
            Page.CHOOSE -> drawChoices(c, w, h, u, m)
        }

        // Busy / error message
        val msg = busy ?: error
        if (msg != null) {
            big.textSize = u * 0.04f
            val bw = big.measureText(msg) + u * 0.1f
            val bh = u * 0.1f
            rect.set(w / 2 - bw / 2, h * 0.6f - bh / 2, w / 2 + bw / 2, h * 0.6f + bh / 2)
            card(c, rect, bh / 2, null, Palette.card())
            big.color = if (busy != null) Palette.text() else 0xFFE5484D.toInt()
            Ui.textCentered(c, msg, w / 2, h * 0.6f, big)
        }
        drawFocus(c)
    }

    // ---- SEARCH

    private fun drawSearch(c: Canvas, g: Game?, w: Float, h: Float, u: Float, m: Float) {
        val fy = h * 0.15f
        val fh = h * 0.085f
        val bw = u * 0.22f
        rect.set(m, fy, w - m - bw - m * 0.4f, fy + fh)
        card(c, rect, fh / 2, "field", Palette.card())
        button("field", rect) { editQuery() }
        small.color = Palette.text()
        small.textSize = fh * 0.38f
        Ui.textLeft(c, Ui.ellipsize(query.ifEmpty { "Type a name…" }, small, rect.width() - fh), rect.left + fh * 0.45f, rect.centerY(), small)
        rect.set(w - m - bw, fy, w - m, fy + fh)
        pill(c, rect, "go", "Search", st.accent, Palette.onAccent(), fh * 0.38f) { editQuery() }

        // The list starts where it did; what it's cut to starts a little higher, so the controller ring round the first
        // row (drawn just outside it) shows whole
        val ring = ringRoom(u)
        scrollArea.set(0f, fy + fh + u * 0.03f - ring, w, h)
        val rh = u * 0.095f
        val gap = u * 0.014f
        var y = scrollArea.top + ring - scrollY
        c.save()
        c.clipRect(scrollArea)

        val bg = single
        if (bg != null) {
            // One-picture mode: tip, and "remove" if there is one
            small.color = Palette.subText()
            small.textSize = u * 0.03f
            val what = if (bg.kind == ArtKind.HERO) "background" else "square picture"
            Ui.textLeft(c, Ui.ellipsize("Tip: search any game you like and use its $what", small, w - 2 * m), m, y + rh * 0.4f, small)
            y += rh * 0.8f
            if (bg.has()) {
                rect.set(m, y, w - m, y + rh)
                card(c, rect, rh * 0.3f, "removeBg")
                button("removeBg", rect, scrollArea) { bg.remove(); Sounds.ok(); invalidate() }
                text.color = 0xFFE5484D.toInt()
                text.textSize = u * 0.034f
                Ui.textLeft(c, bg.removeLabel, rect.left + rh * 0.3f, rect.centerY(), text)
                y += rh + gap
            }
        } else if (g != null && ArtKind.entries.any { Art.has(g, it) }) {
            rect.set(m, y, w - m, y + rh)
            card(c, rect, rh * 0.3f, "removeAll")
            button("removeAll", rect, scrollArea) { Art.removeAll(g); Sgdb.forgetMatch(g); gameId = -1; Sounds.ok(); invalidate() }
            text.color = 0xFFE5484D.toInt()
            text.textSize = u * 0.034f
            Ui.textLeft(c, "Remove all pictures of this game", rect.left + rh * 0.3f, rect.centerY(), text)
            y += rh + gap
        }

        val list = hits
        if (list != null) {
            if (list.isEmpty() && busy == null) {
                small.color = Palette.subText()
                small.textSize = u * 0.034f
                Ui.textLeft(c, "No games found. Try a shorter or different name.", m, y + rh / 2, small)
            }
            for ((i, it) in list.withIndex()) {
                rect.set(m, y, w - m, y + rh)
                val id = "hit:$i"
                card(c, rect, rh * 0.3f, id)
                button(id, rect, scrollArea) { pickGame(it) }
                small.textSize = u * 0.028f
                val meta = listOfNotNull(it.year.ifEmpty { null }, if (it.verified) "verified ✓" else null).joinToString("  ·  ")
                small.color = Palette.subText()
                val mw = small.measureText(meta)
                text.color = Palette.text()
                text.textSize = u * 0.036f
                Ui.textLeft(c, Ui.ellipsize(it.name, text, rect.width() - mw - rh), rect.left + rh * 0.3f, rect.centerY(), text)
                small.textAlign = Paint.Align.RIGHT
                c.drawText(meta, rect.right - rh * 0.3f, rect.centerY() - (small.descent() + small.ascent()) / 2, small)
                small.textAlign = Paint.Align.LEFT
                y += rh + gap
            }
        }
        c.restore()
        scrollMax = max(0f, y + scrollY - scrollArea.top - scrollArea.height() + gap)
    }

    // ---- BOXES (the 4 pictures)

    private fun drawBoxes(c: Canvas, g: Game, w: Float, h: Float, u: Float, m: Float) {
        small.color = Palette.subText()
        small.textSize = u * 0.03f
        val sub = if (gameId > 0) "SteamGridDB: $gameName  ·  tap a box for more choices" else "Tap a box: SteamGridDB or your own files"
        Ui.textLeft(c, Ui.ellipsize(sub, small, w - 2 * m), m, h * 0.145f, small)
        scrollArea.set(0f, 0f, 0f, 0f)
        scrollMax = 0f

        val gap = u * 0.028f
        val top = h * 0.18f
        val s = h * 0.31f                    // square size = row height
        // Row 1: [Square tile] [Box art] [Logo]
        val sq = RectF(m, top, m + s, top + s)
        val bx = RectF(sq.right + gap, top, sq.right + gap + s * 0.667f, top + s)
        val lg = RectF(bx.right + gap, top, w - m, top + s)
        // Row 2: [Background] full width
        val bgTop = top + s + gap
        val bgH = min((w - 2 * m) / 3.1f, h * 0.88f - bgTop - gap * 3.2f)
        val bg = RectF(m, bgTop, w - m, bgTop + bgH)

        drawBox(c, g, ArtKind.SQUARE, sq, u)
        drawBox(c, g, ArtKind.BOX, bx, u)
        drawBox(c, g, ArtKind.LOGO, lg, u)
        drawBox(c, g, ArtKind.HERO, bg, u)

        // Bottom buttons
        val bh = h * 0.085f
        val by = h - m * 0.6f - bh
        val bw = (w - 2 * m - gap) / 2
        rect.set(m, by, m + bw, by + bh)
        if (gameId > 0) {
            pill(c, rect, "fill", "Auto-fill empty boxes", st.accent, Palette.onAccent(), bh * 0.36f) { autoFill() }
        } else {
            pill(c, rect, "find", "Find on SteamGridDB", st.accent, Palette.onAccent(), bh * 0.36f) { findOnSgdb() }
        }
        rect.set(m + bw + gap, by, w - m, by + bh)
        pill(c, rect, "clearAll", "Clear all 4", Palette.card(), 0xFFE5484D.toInt(), bh * 0.36f) { Art.removeAll(g); Sounds.ok() }
    }

    private fun drawBox(c: Canvas, g: Game, k: ArtKind, r: RectF, u: Float) {
        val id = "box:${k.name}"
        val radius = min(r.width(), r.height()) * 0.08f
        val bmp = Art.saved(g, k)
        card(c, r, radius, id, bgFor(k, bmp))
        button(id, r) { boxMenu(k) }
        if (bmp != null) {
            val inset = RectF(r)
            if (k == ArtKind.LOGO) inset.inset(r.width() * 0.08f, r.height() * 0.12f)
            drawPic(c, bmp, inset, fill = k == ArtKind.HERO || k == ArtKind.SQUARE, radius = radius)
        } else {
            small.color = if (k == ArtKind.LOGO) 0xFFB8BFCC.toInt() else Palette.subText()
            small.textSize = u * 0.03f
            Ui.textCentered(c, "Tap to choose", r.centerX(), r.centerY() + u * 0.02f, small)
        }
        // Label chip in the corner
        text.textSize = u * 0.026f
        val lw = text.measureText(k.label) + u * 0.035f
        val lh = u * 0.045f
        val chip = RectF(r.left + u * 0.012f, r.top + u * 0.012f, r.left + u * 0.012f + lw, r.top + u * 0.012f + lh)
        p.color = 0xB3000000.toInt()
        c.drawRoundRect(chip, lh / 2, lh / 2, p)
        text.color = 0xFFFFFFFF.toInt()
        Ui.textCentered(c, k.label, chip.centerX(), chip.centerY(), text)
        // ✕ to clear (bottom-right, so it never covers the label)
        if (Art.has(g, k)) {
            val xr = RectF(r.right - u * 0.015f - lh, r.bottom - u * 0.015f - lh, r.right - u * 0.015f, r.bottom - u * 0.015f)
            pill(c, xr, "clear:${k.name}", "✕", 0xB3000000.toInt(), 0xFFFFFFFF.toInt(), lh * 0.5f) {
                if (focusId == "clear:${k.name}") focusId = id         // (this ✕ goes: the ring stays on its box)
                Art.remove(g, k); Sounds.ok()
            }
        }
    }

    /**
     * Room above a scrolling list for the controller ring round its first row: the ring is drawn just outside a row
     * (at most about 8 px) and cut to the list's area, so the area starts this much above the first row.
     */
    private fun ringRoom(u: Float) = max(12f, u * 0.014f)

    // ---- CHOOSE (all pictures of one kind)

    private fun drawChoices(c: Canvas, w: Float, h: Float, u: Float, m: Float) {
        // The pictures start where they did; what they're cut to starts a little higher (the ring round the first row shows whole)
        val top = h * 0.14f
        val ring = ringRoom(u)
        scrollArea.set(0f, top - ring, w, h)
        val list = choices ?: return
        if (list.isEmpty() && busy == null && error == null) {
            small.color = Palette.subText()
            small.textSize = u * 0.034f
            Ui.textCentered(c, "SteamGridDB has no ${kind.label.lowercase()} for this game yet.", w / 2, top + u * 0.1f, small)
            return
        }
        val cols = when (kind) { ArtKind.SQUARE -> 4; ArtKind.BOX -> 4; ArtKind.LOGO -> 3; ArtKind.HERO -> 2 }
        val ratio = when (kind) { ArtKind.SQUARE -> 1f; ArtKind.BOX -> 1.5f; ArtKind.LOGO -> 0.45f; ArtKind.HERO -> 0.323f }
        val gap = u * 0.025f
        val cw = (w - 2 * m - gap * (cols - 1)) / cols
        val cellH = cw * ratio
        c.save()
        c.clipRect(scrollArea)
        val y0 = top - scrollY
        for ((i, gr) in list.withIndex()) {
            val x0 = m + (i % cols) * (cw + gap)
            val y = y0 + (i / cols) * (cellH + gap)
            rect.set(x0, y, x0 + cw, y + cellH)
            val id = "pick:$i"
            val radius = cw * 0.05f
            val seen = rect.bottom >= scrollArea.top && rect.top <= scrollArea.bottom
            val bmp = if (seen) thumb(gr.thumb, cw.toInt()) else null
            card(c, rect, radius, id, bgFor(kind, bmp))
            button(id, rect, scrollArea) { choose(gr) }
            if (seen) {
                if (bmp != null) {
                    val r = RectF(rect)
                    if (kind == ArtKind.LOGO) r.inset(cw * 0.06f, cellH * 0.1f)
                    drawPic(c, bmp, r, fill = false, radius = radius)
                } else {
                    small.color = Palette.subText()
                    small.textSize = u * 0.028f
                    Ui.textCentered(c, "…", rect.centerX(), rect.centerY(), small)
                }
            }
        }
        val end = y0 + ((list.size + cols - 1) / cols) * (cellH + gap)
        // Credit: art on SteamGridDB is made by its community.
        small.color = Palette.subText()
        small.textSize = u * 0.026f
        Ui.textCentered(c, "Pictures by the SteamGridDB community", w / 2, end + u * 0.03f, small)
        c.restore()
        scrollMax = max(0f, end + u * 0.07f + scrollY - scrollArea.top - scrollArea.height())
    }
}

/** Opens the art picker on the screen with the grid, and asks for the API key when needed. */
object Picker {
    var host: ArtPickerView? = null
    /** The pickers' downloads: up to 3 at once; idle workers end after 30 s. */
    internal val net = java.util.concurrent.ThreadPoolExecutor(3, 3, 30, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
    val isOpen get() = host?.isOpen == true

    fun open(@Suppress("UNUSED_PARAMETER") ctx: Context, g: Game) {
        host?.open(g)
    }

    private fun openSingle(ctx: Context, s: ArtPickerView.Single, search: String) {
        if (Sgdb.hasKey) host?.openSingle(s, search)
        else askKey(ctx) { host?.openSingle(s, search) }
    }

    /** A top-screen background from SteamGridDB for a folder or an app (asks for the API key first if needed). */
    fun openBackground(ctx: Context, key: String, title: String, search: String) = openSingle(ctx, ArtPickerView.Single(
        title = "Background for $title", kind = ArtKind.HERO,
        save = { Backgrounds.saveBytes(key, it) }, has = { Backgrounds.has(key) },
        remove = { Backgrounds.remove(key) }, removeLabel = "Remove the background",
    ), search)

    /** A wallpaper for one screen: any game's background from SteamGridDB (asks for the API key first if needed). */
    fun openWallpaper(ctx: Context, s: Wallpapers.Screen, search: String) = openSingle(ctx, ArtPickerView.Single(
        title = "${s.label} wallpaper", kind = ArtKind.HERO,
        save = { Wallpapers.saveBytes(s, it) }, has = { Wallpapers.has(s) },
        remove = { Wallpapers.delete(s) }, removeLabel = "Delete the wallpaper",
    ), search)

    /** A folder icon from SteamGridDB (square pictures). */
    fun openFolderIcon(ctx: Context, sys: GameSystem) = openSingle(ctx, ArtPickerView.Single(
        title = "Icon for the ${sys.short} folder", kind = ArtKind.SQUARE,
        save = { FolderIcons.saveBytes(sys.id, it) }, has = { FolderIcons.has(sys.id) },
        remove = { FolderIcons.remove(sys.id) }, removeLabel = "Remove this icon (back to the platform picture)",
    ), sys.name)

    fun handleKey(keyCode: Int, first: Boolean): Boolean {
        val h = host ?: return false
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> { if (first) h.back(); return true }
        }
        h.handleKey(keyCode, first)
        return true
    }

    /** "Paste your SteamGridDB API key" dialog. Checks the key right away. */
    fun askKey(ctx: Context, then: (() -> Unit)? = null) {
        // Just copied a key on steamgriddb.com? Fill it in.
        val copied = try {
            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
        } catch (_: Exception) { null }
        val start = if (copied != null && copied.matches(Regex("[0-9a-fA-F]{32}")) && copied != Sgdb.apiKey) copied else Sgdb.apiKey
        textDialog(
            ctx, "SteamGridDB API key", start, "Save",
            message = "It's free: sign in at steamgriddb.com, open Profile → Preferences → API, copy your key and paste it here.",
            password = true,
        ) { key ->
            Sgdb.saveApiKey(key) { saved ->
                if (!saved && key.isNotEmpty()) {
                    Notes.show(ctx, "This phone can't store the key safely, so Twin keeps it only until it restarts", long = true)
                }
            }
            clearClipboardIf(ctx, key)
            LauncherState.refreshUi()
            if (key.isEmpty()) return@textDialog
            val main = Handler(Looper.getMainLooper())
            Thread {
                val ok = runCatching { Sgdb.search("Tetris"); true }
                main.post {
                    ok.onSuccess {
                        Notes.show(ctx, "API key works ✓")
                        then?.invoke()
                    }.onFailure {
                        Notes.show(ctx, it.message ?: "Couldn't check the key", long = true)
                    }
                }
            }.start()
        }
    }

    /** The key you just saved shouldn't stay on the clipboard where any app could read it. */
    private fun clearClipboardIf(ctx: Context, key: String) {
        if (key.isEmpty()) return
        try {
            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java) ?: return
            val now = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
            if (now == key) cm.clearPrimaryClip()
        } catch (_: Exception) { }
    }

    /**
     * A small text box with the keyboard. [password]: hidden while typing (a Show button reveals it) and kept out of
     * screenshots. [maxLen]: no longer than this.
     */
    fun textDialog(
        ctx0: Context, title: String, value: String, ok: String,
        message: String? = null, password: Boolean = false, maxLen: Int = 0, onOk: (String) -> Unit,
    ) {
        val b = Dialogs.builder(Dialogs.screenFor(ctx0))
        val ctx = b.context             // (with the window's own colors: light text on a dark window)
        val edit = EditText(ctx).apply {
            setText(value)
            setSelectAllOnFocus(true)
            isSingleLine = true
            // (No full-screen keyboard: some fill the Thor's screen with only the text, and the title and buttons are gone)
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else InputType.TYPE_CLASS_TEXT
            if (maxLen > 0) filters = arrayOf(android.text.InputFilter.LengthFilter(maxLen))
        }
        // The text box first and what it's about under it, as far as there's room: a keyboard on this screen leaves little
        val pad = (ctx.resources.displayMetrics.density * 20).toInt()
        val box = android.widget.ScrollView(ctx).apply {
            isFocusable = false         // (the D-pad goes from the text box straight to the buttons)
            addView(android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, 0)
                addView(edit)
                if (message != null) addView(android.widget.TextView(ctx).apply {
                    text = message
                    textSize = 14f
                    setPadding(pad / 5, pad / 3, pad / 5, 0)
                })
            })
        }
        val dialog = b
            .setTitle(title)
            .setView(box)
            .setPositiveButton(ok) { _, _ -> onOk(edit.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .apply { if (password) setNeutralButton("Show", null) }
            .create()
        edit.setOnEditorActionListener { _, _, _ ->
            onOk(edit.text.toString().trim())
            dialog.dismiss()
            true
        }
        @Suppress("DEPRECATION")
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)        // (it stays whole above the keyboard)
        // No screenshots / screen recording of it (only on a secure screen: elsewhere Android makes the box untouchable)
        if (password && Ui.secureScreen(ctx)) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        Dialogs.show(dialog)
        if (password) {
            var shown = false
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { b ->
                shown = !shown
                edit.transformationMethod = if (shown) null else android.text.method.PasswordTransformationMethod.getInstance()
                edit.setSelection(edit.text.length)
                (b as android.widget.Button).text = if (shown) "Hide" else "Show"
            }
        }
        edit.requestFocus()
        Dialogs.typeIn(edit)
    }
}

/** Activities that can show Android's pickers (the art screen and Settings live on them). */
interface ImagePicking {
    fun pickImage(onPicked: (android.net.Uri) -> Unit)
    /** Android's folder picker; gives back a real path like /storage/1234-ABCD/Twin Art. */
    fun pickArtFolder(onPicked: (String) -> Unit)
}
