package com.twin.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.max
import kotlin.math.min

/**
 * Top screen in dual-screen mode: a big view of what's selected on the bottom grid.
 *
 *  SHOWCASE (default, like a console game page): always dark and cinematic. A blurred, darkened copy of the
 *    game's art fills the screen; the sharp background picture runs full width across the top at its own shape
 *    (nothing cut) and fades into it; box art on the left; logo, system, emulator and Play in white on the right.
 *  GLASS: the art fills the screen, the info sits on a frosted-glass card.
 *  BOARD, GALAXY, SEA, BOOK: themed styles, each drawn by its own TopPainter
 *    (Board.kt, Galaxy.kt, Underwater.kt, Storybook.kt, TreasureMap.kt, PaperCut.kt).
 *  CARD: everything inside one rounded card (the older look), with a darker picture so text stays readable.
 */
class PreviewView(ctx: Context) : View(ctx), LauncherState.Listener {

    private val st = LauncherState
    private val p = Ui.paint()
    private val shadow = Ui.paint()
    private val iconPaint = Ui.paint()
    private val title = Ui.textPaint(bold = true)
    private val body = Ui.textPaint(bold = false)
    private val bold = Ui.textPaint(bold = true)
    private val rect = RectF()
    private val art = RectF()
    private val panel = RectF()
    private val scrim = Paint()
    private val path = Path()
    private var appear = 1f
    private var anim: ValueAnimator? = null
    /** Redraw when a picture this screen was waiting for has loaded (not for every tile below). */
    private val artListener: () -> Unit = {
        // One game's pictures changed: drawn again only if this screen shows that game
        val shownChanged = Art.gameRev != artGameRev && frameKeys.any { Art.pathOf(it) == Art.changedPath }
        artGameRev = Art.gameRev
        if (artMissed || Art.epoch != artEpoch || shownChanged) invalidate()
    }
    private var artGameRev = -1
    /** The pictures the kept screen shows (see [Art.noting]): they count as used while it's kept. */
    private var frameKeys: List<String> = emptyList()
    private val keeper: (ArrayList<String>) -> Unit = { out -> out.addAll(frameKeys) }
    /** Memory is short and Twin is hidden: let go of the kept screen (drawn again when it shows). */
    private val dropper: () -> Unit = { frame.discardDisplayList(); frameKeys = emptyList(); frameDirty = true; invalidate() }
    /** A game was started: if this screen isn't showing (the game covers it), it lets go too. */
    private val dropIfHidden: () -> Boolean = { (windowVisibility == View.VISIBLE && isShown).also { on -> if (!on) dropper() } }
    private var artMissed = false
    private var artEpoch = -1
    private val glowPaint = Ui.paint()
    private var glowRadius = -1f
    private val ripple = Ui.paint(Paint.Style.STROKE).apply { strokeCap = Paint.Cap.ROUND }
    private val clock = Ui.paint(Paint.Style.STROKE).apply { strokeCap = Paint.Cap.ROUND }

    companion object {
        /** The Play button is on screen right now (so starting a game can show its animation). */
        var shown: PreviewView? = null; private set

        /** Glass card: as bright as the glass may be behind the white text (0 … 1). */
        private const val GLASS_MAX = 0.55f

        // Play animation timeline, as a fraction of LauncherState.LAUNCH_DELAY
        private const val PRESS_END = 0.22f
        private const val POP_END = 0.55f
        private const val SETTLE_END = 0.85f
        private const val SPIN_START = 0.45f
    }

    private val pictureMoved: () -> Unit = { invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Framing.listeners += pictureMoved
        st.addListener(this)
        Art.listeners.add(artListener)
        Art.keepers.add(keeper)
        Art.dropKept.add(dropper)
        Art.dropIfHidden.add(dropIfHidden)
        if (windowVisibility == VISIBLE) shown = this
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) shown = this else if (shown === this) shown = null
    }

    override fun onDetachedFromWindow() {
        Framing.listeners -= pictureMoved
        if (shown === this) shown = null
        st.removeListener(this)
        Art.listeners.remove(artListener)
        Art.keepers.remove(keeper)
        Art.dropKept.remove(dropper)
        Art.dropIfHidden.remove(dropIfHidden)
        removeCallbacks(prefetchRun)
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onItemsChanged() = invalidate()
    /** (The top screen doesn't show where the controller is on the bottom one.) */
    override fun onZoneChanged() {}
    override fun onStyleChanged() {
        // Styles not shown any more give their kept backgrounds back
        for ((s, p) in painters) if (s != st.shownTop) p.release()
        invalidate()
    }
    /** When the selection last changed (holding the D-pad: steps come every ~50 ms). */
    private var lastSelection = 0L

    override fun onSelectionChanged() {
        painters.values.forEach { it.selectionChanged() }
        anim?.cancel()
        removeCallbacks(prefetchRun)
        val d = kotlin.math.abs(st.selected - lastSel)
        if (lastSel >= 0 && d in 1..16) lastStep = d
        lastSel = st.selected
        // Holding the D-pad (or the stick) flies through the games: no slide-in then, the screen is drawn once per
        // step instead of every frame (the slide comes back once you go one at a time).
        val now = android.os.SystemClock.uptimeMillis()
        val fast = now - lastSelection < 220
        lastSelection = now
        if (fast) { appear = 1f; invalidate(); return }
        // Quick slide-in when the selection changes.
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 160
            interpolator = DecelerateInterpolator()
            addUpdateListener { appear = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    // ---- The whole screen is recorded once and shown again as it is; only a real change draws it
    // again. While bubbles rise or a cursor blinks, just that part is drawn again (see MovingParts).
    // (Kept on the graphics chip too, so only that part of it is painted again.)
    private val frame = android.graphics.RenderNode("top").apply { setUseCompositingLayer(true, null) }
    private var frameDirty = true
    private var quiet = false
    private val parts = MovingParts()
    private val partsTick = Runnable { quiet = true; invalidate(); quiet = false }

    override fun invalidate() {
        if (!quiet) frameDirty = true
        super.invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        frameDirty = true
    }

    override fun onDraw(c: Canvas) {
        removeCallbacks(partsTick)
        artEpoch = Art.epoch
        artGameRev = Art.gameRev
        if (!c.isHardwareAccelerated) {
            parts.begin()
            Art.missed = false
            frameKeys = noted { drawAll(c) }
            artMissed = Art.missed
            when { parts.wake == 0L -> postInvalidateOnAnimation(); parts.wake > 0L -> postInvalidateDelayed(parts.wake) }
            return
        }
        if (frameDirty || frame.width != width || frame.height != height || !frame.hasDisplayList()) {
            frameDirty = false
            parts.begin()
            Art.missed = false
            frame.setPosition(0, 0, width, height)
            val rc = frame.beginRecording(width, height)
            try { frameKeys = noted { drawAll(rc) } } finally { frame.endRecording() }
            artMissed = Art.missed
            // Everything here is shown: the games next to this one get their pictures ready, while you rest
            removeCallbacks(prefetchRun)
            if (!artMissed && frameAsks.isNotEmpty()) postDelayed(prefetchRun, 250)
        } else {
            parts.move()
        }
        c.drawRenderNode(frame)
        when { parts.wake == 0L -> postOnAnimation(partsTick); parts.wake > 0L -> postDelayed(partsTick, parts.wake) }
    }

    /** Runs [draw] noting the pictures it asks for (see [Art.noting]) and which loaders it used ([frameAsks]). */
    private inline fun noted(draw: () -> Unit): List<String> {
        val keys = ArrayList<String>()
        val asks = HashSet<Art.Ask>()
        Art.noting = keys
        Art.asking = asks
        try { draw() } finally { Art.noting = null; Art.asking = null }
        frameAsks = asks
        return keys
    }
    /** The loaders this screen used for the selected game (the same are used for the games next to it). */
    private var frameAsks: Set<Art.Ask> = emptySet()
    /** How far the last move went in the list (1: up / down; a column: left / right). */
    private var lastStep = 1
    private var lastSel = -1
    /** The games one move away (both ways) get their pictures for this screen, after the tiles you can see. */
    private val prefetchRun = Runnable {
        if (windowVisibility != VISIBLE) return@Runnable
        val list = st.visible
        val i = st.selected
        if (i !in list.indices) return@Runnable
        val games = listOf(i + lastStep, i - lastStep).mapNotNull { (list.getOrNull(it) as? GameItem)?.game }
        if (games.isNotEmpty()) Art.prefetch(games, frameAsks)
    }

    private fun drawAll(c: Canvas) {
        playRect.setEmpty()
        val style = forced ?: st.shownTop
        // Everything as if this style were in use (a preview: its own colors, light / dark …)
        st.drawAs(style) {
            when (style) {
                LauncherState.TopStyle.SHOWCASE -> drawShowcase(c)
                LauncherState.TopStyle.GLASS -> drawGlass(c)
                LauncherState.TopStyle.CARD -> drawCard(c)
                else -> drawPainter(c, painter(style))
            }
        }
    }

    // ---- small pictures of each style for Settings → Top screen style (StylePreviews)
    private var forced: LauncherState.TopStyle? = null
    /** Used only for those pictures: no animations, everything drawn as it looks when it has settled. */
    var still = false

    /** Draw the whole screen in style [t] into [c] (this view laid out at the screen's size first). */
    fun drawStyle(c: Canvas, t: LauncherState.TopStyle) {
        forced = t
        parts.begin()
        try { drawAll(c) } finally { forced = null }
    }

    // ================================================================ BOARD · GALAXY · UNDERWATER · STORYBOOK

    /** The themed styles each have their own painter (Board.kt, Galaxy.kt, Underwater.kt, Storybook.kt, TreasureMap.kt, PaperCut.kt). */
    private val painters = HashMap<LauncherState.TopStyle, TopPainter>()

    private fun painter(s: LauncherState.TopStyle): TopPainter = painters.getOrPut(s) {
        val p = when (s) {
            LauncherState.TopStyle.GALAXY -> GalaxyTop(this)
            LauncherState.TopStyle.SEA -> SeaTop(this)
            LauncherState.TopStyle.BOOK -> BookTop(this)
            LauncherState.TopStyle.MAP -> MapTop(this)
            LauncherState.TopStyle.PAPER -> PaperTop(this)
            LauncherState.TopStyle.SECRET -> SecretTop(this)
            LauncherState.TopStyle.METRO -> MetroTop(this)
            LauncherState.TopStyle.KAWAII -> KawaiiTop(this)
            LauncherState.TopStyle.POSTCARD -> PostcardTop(this)
            LauncherState.TopStyle.TERMINAL -> TerminalTop(this)
            LauncherState.TopStyle.VHS -> VhsTop(this)
            else -> BoardTop(this)
        }
        p.parts = parts
        p.still = still
        p
    }

    /** Draw a themed style; its Launch spot (e.g. "PRESS A TO BOARD") is the tap target. */
    private fun drawPainter(c: Canvas, pt: TopPainter) {
        val w = width.toFloat()
        val h = height.toFloat()
        pt.draw(c, w, h, playPressed, appear, emptyText())
        playRect.set(pt.pressRect)
        drawMovingBanner(c, w, h)
    }

    // ---- touch: the Launch / Open button can be tapped (same as pressing A)
    private val playRect = RectF()
    private val hitRect = RectF()
    private var playPressed = false

    private fun onButton(x: Float, y: Float): Boolean {
        if (playRect.isEmpty) return false
        val pad = playRect.height() * 0.25f          // a little extra room around it for fingers
        hitRect.set(playRect.left - pad, playRect.top - pad, playRect.right + pad, playRect.bottom + pad)
        return hitRect.contains(x, y)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val hit = onButton(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!hit || st.launching != null || Framing.active) return false     // (not while you move its picture)
                playPressed = true
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (playPressed != hit) { playPressed = hit; invalidate() }
            MotionEvent.ACTION_UP -> {
                val go = playPressed && hit
                playPressed = false
                invalidate()
                if (go) {
                    performClick()
                    st.selectedItem()?.let { st.play(context, it) }
                }
            }
            MotionEvent.ACTION_CANCEL -> { playPressed = false; invalidate() }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    // ================================================================ SHOWCASE

    private val fade = Paint()
    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val washPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val textShadow = 0x99000000.toInt()

    // Showcase and Glass card: their own look is dark. Showcase Light = frosted white over the art with dark
    // text; OLED = black with the picture on top. Glass card Light = a white frosted card; OLED = darkened art.
    private val showTone get() = st.toneFor(Tone.DARK)
    private val showInk get() = showTone.pick(0xFF242832.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt())
    private val showSub get() = showTone.pick(0xFF5A6070.toInt(), 0xB3FFFFFF.toInt(), 0xB3FFFFFF.toInt())
    private val showBody get() = showTone.pick(0xFF3C4250.toInt(), 0xFFE4E8EF.toInt(), 0xFFE4E8EF.toInt())
    private val showMissing get() = showTone.pick(0xFFC83C32.toInt(), 0xFFFF9E99.toInt(), 0xFFFF9E99.toInt())
    private val veil = 0xF4F5F8           // the light veil's color

    private fun drawShowcase(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val item = st.selectedItem()
        val game = (item as? GameItem)?.game
        val sys = (item as? GameItem)?.system ?: (item as? FolderItem)?.sys
        val tint = sys?.color ?: st.accent
        // Background: the game's own, or the one you chose for a folder / app (Y → Top screen background)
        val hero = game?.let { Art.saved(it, ArtKind.HERO) } ?: item?.takeIf { it !is GameItem }?.let { Backgrounds.get(it.key) }
        val logo = Logos.of(item)          // (logos off: null, the name shows)
        val cover = game?.let { Art.box(it) }
        val alpha = (255 * appear).toInt().coerceIn(0, 255)
        val slide = (1f - appear) * h * 0.025f
        panel.set(0f, 0f, w, h)

        // ---- 1. Backdrop: blurred + darkened game art, or a dark system-colored gradient
        val washSrc = hero ?: cover
        val tone = showTone
        when {
            tone == Tone.OLED -> c.drawColor(0xFF000000.toInt())
            washSrc != null -> {
                drawFill(c, Art.wash(washSrc), panel, washPaint)
                c.drawColor(if (tone == Tone.LIGHT) 0xC8000000.toInt() or veil else 0x99000000.toInt())
            }
            else -> {
                val (a, b) = if (tone == Tone.LIGHT) lighter(tint, 0.72f) to lighter(tint, 0.9f) else darker(tint, 0.45f) to darker(tint, 0.14f)
                fade.shader = LinearGradient(0f, 0f, w, h, a, b, Shader.TileMode.CLAMP)
                c.drawRect(panel, fade)
                fade.shader = null
            }
        }

        // ---- 2. The sharp background picture, full width at its own shape, fading into the backdrop
        // Whole pixels only: a half-pixel edge left one row un-faded (a thin line under the title).
        val bandH = kotlin.math.floor(min(w / 3.1f, h * 0.6f))
        if (hero != null) {
            val band = RectF(0f, 0f, w, bandH)
            val layer = c.saveLayer(0f, 0f, w, bandH + 4f, null)
            c.save()
            c.clipRect(band)
            Framing.draw(c, hero, band, game, iconPaint)
            c.restore()
            // Fade out fully a little BEFORE the edge, and mask a little past it.
            mask.shader = LinearGradient(0f, bandH * 0.42f, 0f, bandH - 2f, 0xFF000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, bandH + 4f, mask)
            c.restoreToCount(layer)
        }
        // Shade at the top (clock, battery) and toward the bottom (text, buttons): a light veil in Light,
        // all the way to black in OLED
        val shadeC = if (tone == Tone.LIGHT) veil else 0
        fade.shader = LinearGradient(0f, 0f, 0f, h * 0.22f, shadeC or (if (tone == Tone.LIGHT) 0xB3 shl 24 else 0x99 shl 24), shadeC, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h * 0.22f, fade)
        val bottomA = when (tone) { Tone.LIGHT -> 0xE6; Tone.DARK -> 0xB3; Tone.OLED -> 0xFF }
        fade.shader = LinearGradient(0f, h * 0.45f, 0f, h, shadeC, shadeC or (bottomA shl 24), Shader.TileMode.CLAMP)
        c.drawRect(0f, h * 0.45f, w, h, fade)
        fade.shader = null

        if (item == null) {
            drawEmptyDark(c, w, h)
            return
        }

        // ---- 3. Box art (or icon card) on the left
        val hintsTop = h * 0.89f
        val aspect = cover?.let { (it.width.toFloat() / it.height).coerceIn(0.6f, 1.5f) } ?: if (item is FolderItem) 1f else 0.75f
        var boxH = h * 0.58f
        if (boxH * aspect > w * 0.3f) boxH = w * 0.3f / aspect
        val boxW = boxH * aspect
        val bx = w * 0.055f
        val byBottom = hintsTop - h * 0.03f
        art.set(bx, byBottom - boxH + slide, bx + boxW, byBottom + slide)
        val r = (boxW * 0.045f * st.cornerScale).coerceAtMost(min(boxW, boxH) / 2)
        shadow.color = 0x80000000.toInt()
        c.drawRoundRect(art.left, art.top + boxH * 0.03f, art.right, art.bottom + boxH * 0.03f, r, r, shadow)
        when {
            cover != null -> {
                c.save()
                path.reset()
                path.addRoundRect(art, r, r, Path.Direction.CW)
                c.clipPath(path)
                drawFill(c, cover, art, iconPaint)
                c.restore()
            }
            game != null -> TileDraw.game(c, game, art, r, badge = false, title = true)
            item is FolderItem -> TileDraw.folder(c, item, art, r, label = false)
            item is AppItem -> {
                p.color = Palette.card()
                c.drawRoundRect(art, r, r, p)
                item.app.icon?.let {
                    val i = art.width() * 0.18f
                    val sz = art.width() - i * 2
                    val top = art.centerY() - sz / 2
                    c.drawBitmap(it, null, RectF(art.left + i, top, art.right - i, top + sz), iconPaint)
                }
            }
        }
        ring.color = if (tone == Tone.LIGHT) 0x22000000 else 0x33FFFFFF
        ring.strokeWidth = 2f
        c.drawRoundRect(art, r, r, ring)

        // ---- 4. Right column, bottom-up: Play button · file · system + emulator · logo (or title)
        val tx = art.right + w * 0.045f
        val maxW = w - tx - w * 0.055f
        val playH = h * 0.1f
        drawInfo(c, item, sys, tint, logo, tx, maxW, byBottom - playH, playH, alpha, slide, w, h, minTop = 0f)
        p.alpha = 255
        drawMovingBanner(c, w, h)
    }


    /**
     * The text column next to (or, on the top-screen home, above) the art, built bottom-up:
     * Launch button · file name · system chip + emulator · logo (or title).
     * [minTop] keeps the logo / title below the clock when there's little room (0 = no limit).
     */
    private fun drawInfo(
        c: Canvas, item: Item, sys: GameSystem?, tint: Int, logo: android.graphics.Bitmap?,
        tx: Float, maxW: Float, playTop: Float, playH: Float, alpha: Int, slide: Float, w: Float, h: Float, minTop: Float,
    ) {
        drawPlay(c, item, tx, playTop, playH, alpha, tx + maxW, showInk, showSub)

        body.textSize = h * 0.028f
        body.color = showSub
        body.alpha = (alpha * 0.7f).toInt()
        var y = playTop - h * 0.05f
        // File name line (Settings → Look & sound → File name can hide it; folders always show their count)
        val fileLine = when (item) {
            is GameItem -> if (!st.showFileName) null
                else if (item.game.isApp) item.game.appKey.substringBefore('/') else item.game.path.substringAfterLast('/')
            is AppItem -> if (st.showFileName) item.app.pkg else null
            is FolderItem -> "Folder · ${item.count} game${if (item.count == 1) "" else "s"}"
        }
        if (fileLine != null) {
            Ui.textLeft(c, Ui.ellipsize(fileLine, body, maxW), tx, y, body)
            y -= h * 0.065f
        } else {
            y -= h * 0.015f         // no file line: the system chip sits just above the button
        }

        bold.textSize = h * 0.032f
        val chipText = sys?.name ?: "Android app"
        val ch = h * 0.058f
        val cw = min(maxW * 0.6f, bold.measureText(chipText) + ch * 1.2f)
        rect.set(tx, y - ch / 2, tx + cw, y + ch / 2)
        p.color = tint
        p.alpha = alpha
        c.drawRoundRect(rect, ch / 2, ch / 2, p)
        bold.color = Palette.onAccent()
        bold.alpha = alpha
        Ui.textLeft(c, Ui.ellipsize(chipText, bold, cw - ch * 0.8f), tx + ch * 0.4f, y, bold)
        if (item is GameItem || item is FolderItem) {
            val emu = sys?.let { s -> (item as? GameItem)?.let { st.emuFor(it.game, s) } ?: st.emuFor(s) }
            val isApp = (item as? GameItem)?.game?.isApp == true || (item as? FolderItem)?.needsEmu == false || sys?.id == Game.ANDROID
            body.textSize = h * 0.032f
            body.color = if (emu == null && !isApp) showMissing else showBody
            body.alpha = alpha
            val ex = rect.right + h * 0.025f
            val line = if (isApp) ((item as? GameItem)?.game?.let { st.appGameText(it) } ?: (item as? FolderItem)?.let { st.appGamesText(it) } ?: "Android games")
                       else emu?.let { "Plays with ${it.name}" } ?: "No emulator found – press Y → Emulator"
            Ui.textLeft(c, Ui.ellipsize(line, body, tx + maxW - ex), ex, y, body)
        }
        val textTop = y - ch / 2 - h * 0.04f      // the logo / title sits above this line

        if (logo != null) {
            val maxLogoW = min(maxW, w * 0.45f)
            val maxLogoH = if (minTop > 0f) min(h * 0.24f, textTop - minTop) else h * 0.24f
            val sc = min(maxLogoW / logo.width, maxLogoH / logo.height)
            val lw = logo.width * sc
            val lh = logo.height * sc
            // On the light veil a white logo gets a thin dark edge so it still reads, on the dark art a black one a light
            // edge (not setShadowLayer: Android draws no shadow for pictures)
            Logos.draw(c, logo, RectF(tx, textTop - lh + slide, tx + lw, textTop + slide), alpha,
                edges = Logos.edgeOn(logo, if (showTone == Tone.LIGHT) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(), (h * 0.003f).coerceAtLeast(1.5f)))
        } else {
            title.color = showInk
            title.alpha = alpha
            title.textSize = h * 0.07f
            if (showTone != Tone.LIGHT) title.setShadowLayer(h * 0.01f, 0f, h * 0.003f, textShadow)
            // Two lines if there's room above (the compact top-screen home has less)
            val twoFit = minTop <= 0f || textTop - title.textSize * 2.3f >= minTop
            val lines = Ui.wrap(item.title, title, maxW, if (twoFit) 2 else 1)
            var ly = textTop - title.textSize * 0.5f - (lines.size - 1) * title.textSize * 1.12f + slide
            for (l in lines) {
                Ui.textLeft(c, l, tx, ly, title)
                ly += title.textSize * 1.12f
            }
            title.clearShadowLayer()
        }
        p.alpha = 255
    }

    // ================================================================ GLASS CARD

    /** How bright (0 … 1) [src], drawn over the whole [panel], is at its brightest behind [r]. */
    private fun brightest(src: android.graphics.Bitmap, r: RectF): Float {
        val s = max(panel.width() / src.width, panel.height() / src.height)
        var most = 0f
        for (iy in 0..4) for (ix in 0..12) {
            val x = r.left + r.width() * ix / 12f
            val y = r.top + r.height() * iy / 4f
            val bx = ((x - panel.centerX()) / s + src.width / 2f).toInt().coerceIn(0, src.width - 1)
            val by = ((y - panel.centerY()) / s + src.height / 2f).toInt().coerceIn(0, src.height - 1)
            most = max(most, Logos.light(src.getPixel(bx, by)))
        }
        return most
    }

    private val glassClip = Path()
    private val glassFill = Paint()
    private val glassEdge = Ui.paint(Paint.Style.STROKE)
    private val glassRect = RectF()
    private val logoBox = RectF()

    /**
     * Glass card: the game's own picture fills the whole screen, and its info sits on a
     * frosted-glass card at the bottom left (cover · name · system · Launch · play time).
     */
    private fun drawGlass(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val item = st.selectedItem()
        val game = (item as? GameItem)?.game
        val sys = (item as? GameItem)?.system ?: (item as? FolderItem)?.sys
        val tint = sys?.color ?: st.accent
        val hero = game?.let { Art.saved(it, ArtKind.HERO) } ?: item?.takeIf { it !is GameItem }?.let { Backgrounds.get(it.key) }
        val cover = game?.let { Art.box(it) }
        val alpha = (255 * appear).toInt().coerceIn(0, 255)
        val slide = (1f - appear) * h * 0.03f
        panel.set(0f, 0f, w, h)

        // ---- 1. The picture, edge to edge (background art; else the cover, blurred; else the system's color)
        val pic = hero ?: cover?.let { Art.wash(it) }
        val tone = showTone
        if (pic != null) {
            if (hero != null) Framing.draw(c, hero, panel, game, washPaint) else drawFill(c, pic, panel, washPaint)
            c.drawColor(tone.pick(0x1AFFFFFF, 0x26000000, 0xCC000000.toInt()))     // OLED: mostly black
        } else if (tone == Tone.OLED) {
            c.drawColor(0xFF000000.toInt())
        } else {
            fade.shader = LinearGradient(0f, 0f, w, h, darker(tint, 0.5f), darker(tint, 0.16f), Shader.TileMode.CLAMP)
            c.drawRect(panel, fade)
            fade.shader = null
        }
        // Soft shade under the clock and the button hints
        fade.shader = LinearGradient(0f, 0f, 0f, h * 0.2f, 0x8C000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h * 0.2f, fade)
        fade.shader = LinearGradient(0f, h * 0.7f, 0f, h, 0x00000000, 0x99000000.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, h * 0.7f, w, h, fade)
        fade.shader = null

        if (item == null) { drawEmptyDark(c, w, h); return }

        // ---- 2. The frosted card: the same picture, blurred, seen through it
        // (with the game's logo, on the picture above the card, the card has no name line and is a little lower)
        val logo = Logos.of(item)
        val cardH = h * if (logo != null) 0.30f else 0.36f
        val cardW = min(w * 0.58f, w - w * 0.12f)
        val x0 = w * 0.06f
        val y1 = h * 0.865f + slide
        glassRect.set(x0, y1 - cardH, x0 + cardW, y1)
        val rad = (h * 0.034f * st.cornerScale).coerceAtMost(cardH / 2)
        c.save()
        glassClip.reset()
        glassClip.addRoundRect(glassRect, rad, rad, Path.Direction.CW)
        c.clipPath(glassClip)
        val blurSrc = hero?.let { Art.wash(it) } ?: cover?.let { Art.wash(it) }
        if (blurSrc != null) drawFill(c, blurSrc, panel, washPaint) else c.drawColor(darker(tint, 0.3f))
        glassFill.color = tone.pick(0xCCFFFFFF.toInt(), 0x29FFFFFF, 0xD9000000.toInt())    // white frost · glass · black glass
        c.drawRect(glassRect, glassFill)
        // (bright art behind the glass: darker there, just enough for the white text; dark art stays as it is)
        if (tone == Tone.DARK && blurSrc != null) {
            val l = brightest(blurSrc, glassRect) * 0.84f + 0.16f
            if (l > GLASS_MAX) c.drawColor(((1f - GLASS_MAX / l) * 255).toInt() shl 24)
        }
        c.restore()
        glassEdge.color = tone.pick(0xC8FFFFFF.toInt(), 0x5AFFFFFF, 0x40FFFFFF)
        glassEdge.strokeWidth = (h * 0.0025f).coerceAtLeast(2f)
        c.drawRoundRect(glassRect, rad, rad, glassEdge)

        // ---- 3. Inside: cover on the left, text and Launch on the right
        val pad = cardH * 0.1f
        val coverH = cardH - pad * 2
        val coverW = cover?.let { coverH * (it.width.toFloat() / it.height).coerceIn(0.6f, 1.2f) } ?: coverH * if (item is FolderItem) 1f else 0.72f
        art.set(x0 + pad, glassRect.top + pad, x0 + pad + coverW, glassRect.top + pad + coverH)
        val cr = (coverW * 0.06f * st.cornerScale).coerceAtMost(min(coverW, coverH) / 2)
        when {
            cover != null -> {
                c.save()
                path.reset()
                path.addRoundRect(art, cr, cr, Path.Direction.CW)
                c.clipPath(path)
                drawFill(c, cover, art)
                c.restore()
            }
            game != null -> TileDraw.game(c, game, art, cr, badge = false, title = true)
            item is FolderItem -> TileDraw.folder(c, item, art, cr, label = false)
            item is AppItem -> {
                p.color = Palette.card()
                c.drawRoundRect(art, cr, cr, p)
                item.app.icon?.let {
                    val i = art.width() * 0.16f
                    val sz = art.width() - i * 2
                    c.drawBitmap(it, null, RectF(art.left + i, art.centerY() - sz / 2, art.right - i, art.centerY() + sz / 2), iconPaint)
                }
            }
        }

        val tx = art.right + pad * 1.1f
        val maxW = glassRect.right - pad - tx
        if (logo != null) {
            // The game's logo instead of its name: on the picture, above the card (a thin dark edge: it shows on light art)
            val (lw, lh) = Logos.fit(logo, w * 0.32f, h * 0.22f)
            val bottom = glassRect.top - h * 0.03f
            logoBox.set(x0, bottom - lh, x0 + lw, bottom)
            Logos.draw(c, logo, logoBox, alpha,
                edges = listOf((if (Logos.dark(logo)) 0xFFF2F3F6.toInt() else 0xFF101014.toInt()) to (h * 0.0025f).coerceAtLeast(1.5f)))
        } else {
            title.color = showInk
            title.alpha = alpha
            title.textSize = cardH * 0.17f
            if (tone != Tone.LIGHT) title.setShadowLayer(h * 0.006f, 0f, h * 0.002f, textShadow)
            // Long names slide sideways (pause, slide, loop) instead of being cut off
            Fit.draw(c, item.title, title, tx, glassRect.top + cardH * 0.24f, maxW)      // always in full, standing still
            title.clearShadowLayer()
        }

        body.textSize = h * 0.36f * 0.085f      // (the same size on the lower card)
        body.color = tone.pick(0xFF464C5A.toInt(), 0xFFEDEFF4.toInt(), 0xFFEDEFF4.toInt())
        body.alpha = alpha
        val sub = when (item) {
            is GameItem -> if (item.game.isApp) st.appGameText(item.game)
                else listOfNotNull(sys?.name, sys?.let { st.emuFor(item.game, it)?.name ?: "No emulator – press Y → Emulator" }).joinToString("  ·  ")
            is FolderItem -> "${item.sys.name}  ·  folder of ${item.count}"
            is AppItem -> if (st.showFileName) item.app.pkg else "App"
        }
        Ui.textLeft(c, Ui.ellipsize(sub, body, maxW), tx, glassRect.top + cardH * if (logo != null) 0.22f else 0.43f, body)

        val playH = h * 0.36f * 0.27f          // (the same button with a logo, on the lower card)
        drawPlay(c, item, tx, glassRect.bottom - pad - playH, playH, alpha, glassRect.right - pad, showInk,
            tone.pick(0xFF5A6070.toInt(), 0xCCFFFFFF.toInt(), 0xCCFFFFFF.toInt()))
        p.alpha = 255
        drawMovingBanner(c, w, h)
    }


    private val ring = Ui.paint(Paint.Style.STROKE)


    /** The A-Play pill (+ star if favorite). */
    /**
     * The Play pill: [A] Play, plus a star for favorites.
     * When you start a game it animates (see LauncherState.play):
     *   press  – squeezes in a little,
     *   pop    – bounces back a bit bigger with a glow and two rings rippling out,
     *   start  – the "A" turns into a spinner until the game is on screen.
     */
    private fun drawPlay(
        c: Canvas, item: Item, x: Float, y: Float, bh: Float, alpha: Int,
        maxRight: Float, mainColor: Int, subColor: Int,
    ) {
        bold.textSize = bh * 0.38f
        val label = if (item is GameItem) "Launch" else "Open"
        val bw = bh * 1.2f + bold.measureText(label) + bh * 0.6f
        val cx = x + bw / 2
        val cy = y + bh / 2
        val r = bh / 2

        val launching = st.isLaunching(item)
        val ms = if (launching) (android.os.SystemClock.uptimeMillis() - st.launchStart).toFloat() else 0f
        val t = ms / LauncherState.LAUNCH_DELAY          // 0 → 1 during the delay, keeps growing after

        // ---- scale: press in → pop out → settle (then a gentle "breathing" while it starts)
        playRect.set(x, y, x + bw, y + bh)              // where a tap starts it
        val scale = when {
            !launching && playPressed -> 0.94f            // finger on it: pushed in a little
            !launching -> 1f
            t < PRESS_END -> 1f - 0.1f * easeOut(t / PRESS_END)
            t < POP_END -> 0.9f + 0.2f * easeOut((t - PRESS_END) / (POP_END - PRESS_END))
            t < SETTLE_END -> 1.1f - 0.1f * easeInOut((t - POP_END) / (SETTLE_END - POP_END))
            else -> 1f + 0.015f * kotlin.math.sin((ms - SETTLE_END * LauncherState.LAUNCH_DELAY) / 160f)
        }
        // Glow: flashes in on the pop, then stays soft while the game opens.
        val glow = when {
            !launching || t < PRESS_END -> 0f
            t < POP_END -> easeOut((t - PRESS_END) / (POP_END - PRESS_END))
            else -> 0.45f + 0.55f * max(0f, 1f - (t - POP_END) / 0.5f)
        }

        if (launching) {
            // Soft glow behind the pill
            if (glow > 0f) {
                val g = bh * 0.32f
                glowPaint.color = st.accent
                glowPaint.alpha = (alpha * 0.85f * glow).toInt()
                if (glowRadius != g) { glowRadius = g; glowPaint.maskFilter = BlurMaskFilter(g, BlurMaskFilter.Blur.NORMAL) }
                val s = scale + 0.04f
                rect.set(cx - bw / 2 * s, cy - r * s, cx + bw / 2 * s, cy + r * s)
                c.drawRoundRect(rect, r * s, r * s, glowPaint)
            }
            // Two rings rippling outward
            for (i in 0 until 2) {
                val e = (t - (PRESS_END + i * 0.16f)) / 0.62f
                if (e <= 0f || e >= 1f) continue
                val k = easeOut(e)
                val grow = bh * 0.6f * k
                ripple.color = st.accent
                ripple.alpha = (alpha * 0.9f * (1f - e)).toInt()
                ripple.strokeWidth = max(1.5f, bh * 0.07f * (1f - e))
                rect.set(x - grow, y - grow, x + bw + grow, y + bh + grow)
                c.drawRoundRect(rect, r + grow, r + grow, ripple)
            }
        }

        // ---- the pill itself
        c.save()
        c.scale(scale, scale, cx, cy)
        rect.set(x, y, x + bw, y + bh)
        p.color = st.accent
        p.alpha = alpha
        c.drawRoundRect(rect, r, r, p)
        if (launching && glow > 0f) {
            // A quick bright flash on the pop
            p.color = 0xFFFFFFFF.toInt()
            p.alpha = (alpha * 0.22f * glow * max(0f, 1f - (t - PRESS_END) / 0.6f)).toInt()
            c.drawRoundRect(rect, r, r, p)
        }

        // "A" circle → spinner
        val ax = x + bh * 0.55f
        p.color = Palette.onAccent()
        p.alpha = alpha
        c.drawCircle(ax, cy, bh * 0.3f, p)
        val spin = if (launching) clamp01((t - SPIN_START) / 0.15f) else 0f
        if (spin < 1f) {
            bold.color = st.accent
            bold.alpha = (alpha * (1f - spin)).toInt()
            bold.textSize = bh * 0.32f
            Ui.textCentered(c, "A", ax, cy, bold)
        }
        if (spin > 0f) {
            val sr = bh * 0.17f
            ripple.color = st.accent
            ripple.alpha = (alpha * spin).toInt()
            ripple.strokeWidth = bh * 0.065f
            rect.set(ax - sr, cy - sr, ax + sr, cy + sr)
            val sweep = 70f + 200f * (0.5f + 0.5f * kotlin.math.sin(ms / 210f))
            c.drawArc(rect, (ms * 0.42f) % 360f, sweep, false, ripple)
        }

        bold.color = Palette.onAccent()
        bold.alpha = alpha
        bold.textSize = bh * 0.38f
        Ui.textLeft(c, label, x + bh * 1.05f, cy, bold)
        c.restore()

        val fav = st.isFavorite(item)
        if (fav) {
            p.color = st.accent
            p.alpha = alpha
            Ui.star(path, x + bw + bh * 0.75f, cy, bh * 0.32f)
            c.drawPath(path, p)
        }
        p.alpha = 255

        // Play time next to the button (like NeoStation): clock · "2 h 15 min" / "Last played yesterday"
        if (item is GameItem) drawPlayTime(c, item, x + bw + bh * if (fav) 1.3f else 0.45f, cy, bh, alpha, maxRight, mainColor, subColor)

        if (launching) postInvalidateOnAnimation()
    }

    private fun drawPlayTime(c: Canvas, item: GameItem, x0: Float, cy: Float, bh: Float, alpha: Int,
                             maxRight: Float, mainColor: Int, subColor: Int) {
        val total = PlayTime.total(item.key)
        val last = PlayTime.last(item.key)
        val line1 = if (total > 0) PlayTime.totalText(total) else "Not played yet"
        val line2 = if (last > 0) "Last played " + PlayTime.lastText(last) else ""

        // Little clock
        val cr = bh * 0.2f
        val ccx = x0 + cr
        clock.color = subColor
        clock.alpha = (alpha * Color.alpha(subColor) / 255f).toInt()
        clock.strokeWidth = bh * 0.045f
        c.drawCircle(ccx, cy, cr, clock)
        c.drawLine(ccx, cy, ccx, cy - cr * 0.6f, clock)
        c.drawLine(ccx, cy, ccx + cr * 0.45f, cy + cr * 0.15f, clock)

        val tx = ccx + cr + bh * 0.2f
        val room = maxRight - tx
        if (room < bh) return
        bold.textSize = bh * 0.3f
        bold.color = mainColor
        bold.alpha = (alpha * Color.alpha(mainColor) / 255f).toInt()
        body.textSize = bh * 0.25f
        body.color = subColor
        body.alpha = (alpha * Color.alpha(subColor) / 255f).toInt()
        if (line2.isEmpty()) {
            Ui.textLeft(c, Ui.ellipsize(line1, bold, room), tx, cy, bold)
        } else {
            Ui.textLeft(c, Ui.ellipsize(line1, bold, room), tx, cy - bh * 0.17f, bold)
            Ui.textLeft(c, Ui.ellipsize(line2, body, room), tx, cy + bh * 0.2f, body)
        }
        bold.alpha = 255
        body.alpha = 255
    }

    private fun easeOut(v: Float): Float { val k = 1f - clamp01(v); return 1f - k * k * k }
    private fun easeInOut(v: Float): Float { val k = clamp01(v); return k * k * (3f - 2f * k) }
    private fun clamp01(v: Float) = min(1f, max(0f, v))

    private fun drawMovingBanner(c: Canvas, w: Float, h: Float) {
        if (!st.moving && !FreeGrid.flowMoving) return
        bold.textSize = h * 0.035f
        val msg = "Moving – use the D-pad or tap a spot, then press A"
        val bw2 = bold.measureText(msg) + h * 0.08f
        val bh2 = h * 0.07f
        rect.set(w / 2 - bw2 / 2, h * 0.14f, w / 2 + bw2 / 2, h * 0.14f + bh2)
        p.color = st.accent
        c.drawRoundRect(rect, bh2 / 2, bh2 / 2, p)
        bold.color = Palette.onAccent()
        bold.alpha = 255
        Ui.textCentered(c, msg, rect.centerX(), rect.centerY(), bold)
    }

    private fun drawEmptyDark(c: Canvas, w: Float, h: Float) {
        val (big, small) = emptyText()
        // (Glass card keeps white: its picture stays behind the text)
        val glass = (forced ?: st.shownTop) == LauncherState.TopStyle.GLASS
        title.color = if (glass) 0xFFFFFFFF.toInt() else showInk
        title.alpha = 255
        title.textSize = h * 0.075f
        Ui.textCentered(c, big, w / 2, h * 0.44f, title)
        body.color = if (glass) 0xCCFFFFFF.toInt() else showSub
        body.alpha = 255
        body.textSize = h * 0.04f
        Ui.textCentered(c, small, w / 2, h * 0.56f, body)
    }

    // ================================================================ CARD

    private fun drawCard(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val item = st.selectedItem()
        if (item == null) {
            drawEmpty(c, w, h)
            return
        }

        val sys = (item as? GameItem)?.system ?: (item as? FolderItem)?.sys
        val tint = sys?.color ?: st.accent

        val game = (item as? GameItem)?.game
        val hero = game?.let { Art.saved(it, ArtKind.HERO) } ?: item.takeIf { it !is GameItem }?.let { Backgrounds.get(it.key) }
        val logo = Logos.of(item)          // (logos off: null, the name shows)
        val onHero = hero != null

        // Panel: the game's background picture (dimmed for readable text), or a soft tint
        val m = h * 0.04f
        val radius = h * 0.06f
        panel.set(m * 2, m, w - m * 2, h - m)
        if (hero != null) {
            c.save()
            path.reset()
            path.addRoundRect(panel, radius, radius, Path.Direction.CW)
            c.clipPath(path)
            Framing.draw(c, hero, panel, game, iconPaint)
            scrim.shader = LinearGradient(panel.left, 0f, panel.right, 0f,
                intArrayOf(0x66000000, 0xA6000000.toInt(), 0xBF000000.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(panel, scrim)
            c.restore()
        } else {
            p.color = (tint and 0x00FFFFFF) or (0x1F shl 24)
            c.drawRoundRect(panel, radius, radius, p)
        }
        val textColor = if (onHero) 0xFFFFFFFF.toInt() else Palette.pageText()
        val subColor = if (onHero) 0xFFD5DAE3.toInt() else Palette.pageSubText()

        // Box art (keeps its own shape), or the colored card
        val slide = (1f - appear) * h * 0.04f
        val cover = game?.let { Art.box(it) }
        val aspect = cover?.let { (it.width.toFloat() / it.height).coerceIn(0.6f, 1.6f) } ?: 1f
        val size = h * 0.78f * if (aspect > 1.2f) 0.8f else 1f
        val ax = w * 0.08f
        val ay = (h - size) / 2 + slide
        art.set(ax, ay, ax + size * aspect, ay + size)
        val r = (size * 0.05f * st.cornerScale).coerceAtMost(min(size * aspect, size) / 2)
        shadow.color = if (onHero) 0x66000000 else Palette.shadow()
        c.drawRoundRect(art.left, art.top + size * 0.03f, art.right, art.bottom + size * 0.03f, r, r, shadow)
        when {
            cover != null -> {
                c.save()
                path.reset()
                path.addRoundRect(art, r, r, Path.Direction.CW)
                c.clipPath(path)
                drawFill(c, cover, art)
                c.restore()
            }
            game != null -> TileDraw.game(c, game, art, r, badge = false, title = true)
            item is FolderItem -> TileDraw.folder(c, item, art, r, label = false)
            item is AppItem -> {
                p.color = Palette.card()
                c.drawRoundRect(art, r, r, p)
                item.app.icon?.let {
                    val i = art.width() * 0.2f
                    c.drawBitmap(it, null, RectF(art.left + i, art.top + i, art.right - i, art.bottom - i), iconPaint)
                }
            }
        }

        // Text column
        val tx = art.right + w * 0.05f
        val maxW = w - tx - w * 0.08f
        var y = h * 0.2f + slide
        val alpha = (255 * appear).toInt().coerceIn(0, 255)

        // System chip
        bold.textSize = h * 0.045f
        val chipText = sys?.name ?: "Android app"
        val ch = h * 0.085f
        val cw = min(maxW, bold.measureText(chipText) + ch * 1.4f)
        rect.set(tx, y - ch / 2, tx + cw, y + ch / 2)
        p.color = tint
        p.alpha = alpha
        c.drawRoundRect(rect, ch / 2, ch / 2, p)
        bold.color = Palette.onAccent()
        bold.alpha = alpha
        Ui.textLeft(c, Ui.ellipsize(chipText, bold, cw - ch * 0.9f), tx + ch * 0.45f, y, bold)
        y += ch * 0.9f

        if (logo != null) {
            // The game's logo instead of the title text
            // (Next to a wide picture the Launch button is higher: less room above it)
            val maxH = h * if (aspect > 1.2f) 0.2f else 0.3f
            val sc = min(maxW / logo.width, maxH / logo.height)
            val lw = logo.width * sc
            val lh = logo.height * sc
            // (no background picture: a white logo gets a thin dark line on the light card, a black one a light line on the dark card)
            Logos.draw(c, logo, RectF(tx, y, tx + lw, y + lh), alpha,
                edges = Logos.edgeOn(logo, if (Logos.light(textColor) > 0.5f) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(), (h * 0.004f).coerceAtLeast(1.5f)))
            y += lh + h * 0.06f
        } else {
            // Title (up to 3 lines, 2 next to a wide picture)
            y += ch * 0.4f
            title.color = textColor
            title.alpha = alpha
            title.textSize = h * 0.095f
            val lines = Ui.wrap(item.title, title, maxW, if (aspect > 1.2f) 2 else 3)
            y += title.textSize * 0.2f
            for (l in lines) {
                Ui.textLeft(c, l, tx, y + title.textSize * 0.5f, title)
                y += title.textSize * 1.15f
            }
            y += h * 0.02f
        }

        // Info lines
        body.textSize = h * 0.045f
        when (item) {
            is GameItem -> {
                val emu = sys?.let { st.emuFor(item.game, it) }
                body.color = if (emu == null && !item.game.isApp) (if (onHero) 0xFFFF9E99.toInt() else 0xFFE5484D.toInt()) else subColor
                body.alpha = alpha
                Ui.textLeft(c, Ui.ellipsize(if (item.game.isApp) st.appGameText(item.game) else emu?.let { "Plays with ${it.name}" } ?: "No emulator found – press Y → Emulator", body, maxW), tx, y, body)
                y += body.textSize * 1.6f
                if (st.showFileName) {
                    body.color = subColor
                    body.alpha = alpha
                    val file = if (item.game.isApp) item.game.appKey.substringBefore('/') else item.game.path.substringAfterLast('/')
                    Ui.textLeft(c, Ui.ellipsize(file, body, maxW), tx, y, body)
                }
            }
            is AppItem -> if (st.showFileName) {
                body.color = subColor
                body.alpha = alpha
                Ui.textLeft(c, Ui.ellipsize(item.app.pkg, body, maxW), tx, y, body)
            }
            is FolderItem -> {
                body.color = subColor
                body.alpha = alpha
                Ui.textLeft(c, "Folder · ${item.count} game${if (item.count == 1) "" else "s"}", tx, y, body)
            }
        }

        // Play hint + favorite (animates when the game starts)
        val bh = h * 0.12f
        drawPlay(c, item, tx, art.bottom - bh, bh, alpha, tx + maxW, textColor, subColor)

        if (st.moving || FreeGrid.flowMoving) {
            // Banner: you are moving this tile.
            bold.textSize = h * 0.045f
            val msg = "Moving – use the D-pad or tap a spot, then press A"
            val bw2 = bold.measureText(msg) + h * 0.1f
            val bh2 = h * 0.09f
            rect.set(w / 2 - bw2 / 2, m * 1.4f, w / 2 + bw2 / 2, m * 1.4f + bh2)
            p.color = st.accent
            c.drawRoundRect(rect, bh2 / 2, bh2 / 2, p)
            bold.color = Palette.onAccent()
            Ui.textCentered(c, msg, rect.centerX(), rect.centerY(), bold)
        }
    }

    /** Draw [bmp] filling [r] (cropped to keep its shape). */
    private fun drawFill(c: Canvas, bmp: Bitmap, r: RectF, paint: Paint = iconPaint) {
        val s = max(r.width() / bmp.width, r.height() / bmp.height)
        val bw = bmp.width * s
        val bh = bmp.height * s
        c.drawBitmap(bmp, null, RectF(r.centerX() - bw / 2, r.centerY() - bh / 2, r.centerX() + bw / 2, r.centerY() + bh / 2), paint)
    }

    private fun emptyText(): Pair<String, String> = when {
        FreeGrid.widgetSelected() -> when (val w = FreeGrid.widgetCell()?.widget) {
            WidgetKind.CLOCK -> "Clock" to "A widget: in Edit you can move it, resize it, make it see-through or remove it."
            else -> (w?.label ?: "Widget") to "No games yet."
        }
        Db.hold -> "Your games are safe" to "Twin can't read its list of them. Is the phone full? Free some space, then restart it."
        st.tab?.isApps == true && st.allApps.isNotEmpty() -> "All apps are hidden" to "Settings → Home & system → Choose which apps show."
        st.tab?.isApps == true -> "Loading apps…" to ""
        st.tab?.id == Tab.FAVS && st.games.isNotEmpty() -> "No favorites yet" to "Press SELECT on a game to add it here."
        !st.hasFileAccess -> "Welcome!" to "Press START (or tap the bottom screen) to allow file access."
        st.scanning -> "Looking for your games…" to ""
        else -> "No games yet" to "Press START → Games & folders → + Add a folder. Any folder works."
    }

    private fun drawEmpty(c: Canvas, w: Float, h: Float) {
        title.color = Palette.pageText()
        title.alpha = 255
        title.textSize = h * 0.08f
        body.color = Palette.pageSubText()
        body.alpha = 255
        body.textSize = h * 0.045f
        val (big, small) = emptyText()
        Ui.textCentered(c, big, w / 2, h * 0.42f, title)
        Ui.textCentered(c, small, w / 2, h * 0.56f, body)
    }
}
