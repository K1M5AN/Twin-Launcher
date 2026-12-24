package com.twin.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.twin.launcher.LauncherState.BottomStyle
import com.twin.launcher.LauncherState.TopStyle

/**
 * Small pictures of every top-screen style, and of the bottom screen that goes with it, for
 * Settings → Look & sound → Top screen. They're drawn by the launcher's own screens (so they look
 * exactly like the real thing) with your selected game and your games, one style at a time, and kept
 * until something they show changes.
 */
class StylePreviews(ctx: Context) {
    // The screens, never shown: they only draw into the pictures
    private val top = PreviewView(ctx).apply { still = true }
    private val status = StatusStripView(ctx)
    private val hints = HintStripView(ctx).apply { normal = true }
    private val back = BackdropDrawable().apply { wallpaper = false }   // each look's own background
    private val dock = DockView(ctx)
    private val bar = BottomBarView(ctx)
    private val grid = TileGridView(ctx, dense = true)

    private val tops = HashMap<TopStyle, Bitmap>()
    private val bottoms = HashMap<TopStyle, Bitmap>()
    /** Styles drawn while one of their pictures was still loading: drawn again when pictures arrive. */
    private val waiting = HashSet<TopStyle>()
    /** Styles whose pictures show something old: they stay on the screen until the new ones are drawn (no blink). */
    private val old = HashSet<TopStyle>()
    private var key: String? = null

    // Bottom screen page: every bottom look, and the top screen in use (shown in each card's corner)
    private val looks = HashMap<BottomStyle, Bitmap>()
    private val waitingLooks = HashSet<BottomStyle>()
    private val oldLooks = HashSet<BottomStyle>()
    private var now: Bitmap? = null
    private var nowWaiting = false
    private var nowOld = false
    private var lookKey: String? = null

    /** The top screen's size (the real one when it's showing, else the Thor's). */
    val topW: Int get() = PreviewView.shown?.rootView?.width?.takeIf { it > 0 } ?: 1920
    val topH: Int get() = PreviewView.shown?.rootView?.height?.takeIf { it > 0 } ?: 1080

    fun top(t: TopStyle): Bitmap? = tops[t]
    fun bottom(t: TopStyle): Bitmap? = bottoms[t]
    /** False: its pictures have to be drawn (none yet, or old ones). */
    fun has(t: TopStyle) = tops.containsKey(t) && t !in old

    /**
     * What the clock strip's RetroAchievements trophy shows for the selected game ("" = none: signed out, turned off, no
     * achievements): the pictures show it too, so they're made again when it changes.
     */
    private fun trophy(): String {
        if (!Ra.signedIn || !Ra.showOnTop) return ""
        val g = (LauncherState.selectedItem() as? GameItem)?.game ?: return ""
        return Ra.status(g)?.progress?.takeIf { it.total > 0 }?.let { "${it.earned}/${it.total}" } ?: ""
    }

    /** Forget the pictures if what they show has changed (another game selected, other settings …). */
    fun check(tw: Int, bw: Int) {
        val st = LauncherState
        val k = listOf(st.selectedItem()?.key, tw, bw, st.theme, st.accent, st.cornerPct, st.bottomStyle,
            st.tab?.id, st.visible.size, st.onlyAllGames, st.gridSize, Art.epoch, Art.gameRev, topW, topH, st.gridStyle, FreeGrid.rev, st.squarePics, st.namesRev,
            trophy(), KeyboardPanel.isOn(dock.context)).joinToString("|")
        if (k != key) {
            key = k
            old += tops.keys; waiting.clear()
        }
    }

    /** The same for the bottom looks ([bw] = bottom picture width, [nw] = top screen picture width). */
    fun checkLooks(bw: Int, nw: Int) {
        val st = LauncherState
        val k = listOf(st.selectedItem()?.key, bw, nw, st.theme, st.accent, st.cornerPct, st.topStyle,
            st.tab?.id, st.visible.size, st.onlyAllGames, st.gridSize, Art.epoch, Art.gameRev, topW, topH, st.gridStyle, FreeGrid.rev, st.squarePics, st.namesRev,
            trophy(), KeyboardPanel.isOn(dock.context)).joinToString("|")
        if (k != lookKey) {
            lookKey = k
            oldLooks += looks.keys; waitingLooks.clear(); nowOld = true; nowWaiting = false
        }
    }

    fun look(b: BottomStyle): Bitmap? = looks[b]
    fun hasLook(b: BottomStyle) = looks.containsKey(b) && b !in oldLooks
    /** The top screen in use, small. */
    fun now(): Bitmap? = now
    val hasNow get() = now != null && !nowOld

    /** Let the pictures go (they're made again when needed). */
    fun clear() {
        tops.clear()
        bottoms.clear()
        waiting.clear()
        old.clear()
        looks.clear()
        waitingLooks.clear()
        oldLooks.clear()
        now = null
        nowWaiting = false
        nowOld = false
        key = null
        lookKey = null
    }

    /** Pictures arrived: the styles that were waiting for them are drawn again. Returns true if any. */
    fun artArrived(): Boolean {
        if (waiting.isEmpty() && waitingLooks.isEmpty() && !nowWaiting) return false
        old += waiting
        oldLooks += waitingLooks
        if (nowWaiting) nowOld = true
        waiting.clear()
        waitingLooks.clear()
        nowWaiting = false
        return true
    }

    /** Draw bottom look [b] ([bw] px wide; Match = the look of the top style in use) on a [sw]×[sh] screen. */
    fun renderLook(b: BottomStyle, bw: Int, sw: Int, sh: Int) {
        Art.missed = false
        val look = if (b == BottomStyle.MATCH) LauncherState.matchFor(LauncherState.topStyle) else b
        looks[b] = LauncherState.drawLook(look) { drawBottom(bw, sw, sh) }
        oldLooks.remove(b)
        if (Art.missed) waitingLooks.add(b)
    }

    /** Draw the top screen in use, [tw] px wide. */
    fun renderNow(tw: Int) {
        Art.missed = false
        val t = LauncherState.topStyle
        now = LauncherState.drawAs(t) { drawTop(t, tw) }
        nowOld = false
        if (Art.missed) nowWaiting = true
    }

    /** Draw the pictures of [t]: the top screen [tw] px wide, the bottom screen ([sw]×[sh]) [bw] px wide. */
    fun render(t: TopStyle, tw: Int, bw: Int, sw: Int, sh: Int) {
        Art.missed = false
        LauncherState.drawAs(t) {
            tops[t] = drawTop(t, tw)
            bottoms[t] = drawBottom(bw, sw, sh)
        }
        old.remove(t)
        if (Art.missed) waiting.add(t)
    }

    private fun drawTop(t: TopStyle, tw: Int): Bitmap {
        val w = topW
        val h = topH
        val th = maxOf(1, tw * h / w)
        val bmp = Bitmap.createBitmap(maxOf(1, tw), th, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(bmp.width / w.toFloat(), th / h.toFloat())
        val banner = t != TopStyle.CARD
        if (!banner) {
            // The card sits between the clock strip and the button hints, on the bottom look's background
            back.setBounds(0, 0, w, h)
            back.draw(c)
            top.layout(0, 0, w, (h * 0.77f).toInt())
            c.save()
            c.translate(0f, h * 0.12f)
            top.drawStyle(c, t)
            c.restore()
        } else {
            top.layout(0, 0, w, h)
            top.drawStyle(c, t)
        }
        // The clock strip on top and the button hints at the bottom, like on the real screen
        status.onArt = banner
        hints.onArt = banner
        val sh = (h * 0.12f).toInt()
        val hh = (h * 0.11f).toInt()
        if (status.width != w || status.height != sh) status.layout(0, 0, w, sh)
        if (hints.width != w || hints.height != hh) hints.layout(0, 0, w, hh)
        status.draw(c)
        c.save()
        c.translate(0f, (h - hh).toFloat())
        hints.draw(c)
        c.restore()
        return bmp
    }

    private fun drawBottom(bw: Int, sw: Int, sh: Int): Bitmap {
        val bh = maxOf(1, bw * sh / sw)
        val bmp = Bitmap.createBitmap(maxOf(1, bw), bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(bmp.width / sw.toFloat(), bh / sh.toFloat())
        back.setBounds(0, 0, sw, sh)
        back.draw(c)
        // Like the bottom screen: dock, filters, games (no filter row when "All games" is the only list)
        var y = 0
        val parts = listOf<Pair<View, Float>>(dock to 0.13f, bar to 0.095f, grid to 0.775f)
        for ((v, part) in parts) {
            val vh = (sh * part).toInt()
            if (v.width != sw || v.height != vh) v.layout(0, 0, sw, vh)
            val rows = LauncherState.gridRows
            if (v === grid) { grid.settle(); LauncherState.gridRows = grid.rowCount }     // (a look can draw by it: Metro's lines)
            c.save()
            c.translate(0f, y.toFloat())
            c.clipRect(0, 0, sw, vh)
            v.draw(c)
            c.restore()
            LauncherState.gridRows = rows
            y += vh
        }
        return bmp
    }
}
