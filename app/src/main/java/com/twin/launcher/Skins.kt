package com.twin.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A themed look for the bottom screen that goes with a top-screen style (Galaxy, Underwater, Storybook).
 * It draws the background, the game tiles, the filter chips and the dock spots, and gives the highlight
 * color (selection, controller ring). The Departure board has its own code in Board.kt.
 */
abstract class Skin {
    /** Selection / focus / "on" color. */
    abstract val hi: Int
    /** Light background (dark text on it). */
    open val light: Boolean = false
    open val text: Int get() = if (light) 0xFF3B2A1C.toInt() else 0xFFF1F3F7.toInt()
    open val subText: Int get() = if (light) 0xFF7A6250.toInt() else 0xCCFFFFFF.toInt()

    abstract fun background(c: Canvas, w: Float, h: Float)
    /** The background changes with the selected game ([bgKey] tells what it depends on). */
    open val bgFollowsSelection: Boolean = false
    /** What the background looks like right now (it's kept and only drawn again when this changes). */
    open fun bgKey(): Int = 0

    /**
     * One tile in [r] (already scaled). [focused] = the controller is on the grid (not the dock / filters).
     * [index] = its place in the list (row = index % gridRows, column = index / gridRows), -1 while dragged.
     */
    abstract fun tile(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, index: Int)

    /** Behind the filter row (e.g. a line under index tabs). */
    open fun barDecor(c: Canvas, w: Float, h: Float) {}

    /** A filter chip / the Sort button ([index] = filter position, -1 = Sort, -2 = ‹ folder). */
    abstract fun chip(c: Canvas, r: RectF, active: Boolean, pressed: Boolean, index: Int)
    abstract fun chipText(active: Boolean, index: Int): Int

    /** The dock's shelf. */
    open fun shelf(c: Canvas, r: RectF) {}
    /** A round dock spot behind an app icon (or •••, ⚙, +). [on] = ••• while the app list is open. */
    abstract fun spot(c: Canvas, r: RectF, pressed: Boolean, on: Boolean)
    /** Color of ••• and ⚙ on a spot. */
    open fun spotInk(on: Boolean): Int = if (on) 0xFF101018.toInt() else text

    /** Lettering for the filters (and the minimal look's names); null = the usual. */
    open val face: Typeface? get() = null
    /**
     * Corners of the dock spots and filter boxes as a part of their height (0 = square), when they aren't round:
     * the controller's ring follows them. null = round spots and pills.
     */
    open val corner: Float? get() = null
    /** The same for the dock's spots alone (null = round); as the filter boxes unless a skin says otherwise. */
    open val spotCorner: Float? get() = corner
    /** A solid color for the small lines (dock divider, unlit page dots, scroll track); null = the usual see-through ones. */
    open val line: Int? get() = null
    /** The selected tile grows a little; false: it keeps its size (the skin shows the selection its own way). */
    open val pops: Boolean get() = true

    // ---- shared helpers
    protected val p = Ui.paint()
    protected val stroke = Ui.paint(Paint.Style.STROKE)
    protected val path = Path()
    protected val clip = Path()
    protected val tmp = RectF()

    /** The tile's picture (cover, folder, app icon card) filling [r]; the caller clips the shape. */
    protected fun content(c: Canvas, item: Item, r: RectF, mixed: Boolean, appCard: Int) {
        when (item) {
            is FolderItem -> TileDraw.folder(c, item, r, 0f, label = true)
            is GameItem -> TileDraw.game(c, item.game, r, 0f, badge = mixed, shaped = true)     // grid tiles
            is AppItem -> {
                p.color = appCard
                c.drawRect(r, p)
                item.app.icon?.let {
                    val ih = min(r.width(), r.height()) * 0.32f
                    tmp.set(r.centerX() - ih, r.centerY() - ih, r.centerX() + ih, r.centerY() + ih)
                    c.drawBitmap(it, null, tmp, p.apply { color = 0xFFFFFFFF.toInt() })
                }
            }
        }
    }

    /** Favorite star in the corner (not on the Favorites filter itself). */
    protected fun favStar(c: Canvas, item: Item, x: Float, y: Float, size: Float, bg: Int, fg: Int) {
        if (!LauncherState.isFavorite(item) || LauncherState.tab?.id == Tab.FAVS) return
        p.color = bg
        c.drawCircle(x, y, size * 1.45f, p)
        p.color = fg
        Ui.star(path, x, y, size)
        c.drawPath(path, p)
    }
}

/** How the bottom screen shows the games in Scroll / Pages (see [Skins.lay]). */
enum class GridLay { TILES, LIST, SPINES }

/**
 * Games drawn as something else than tiles: the Terminal's list of files (wide rows), the Video store's tapes side
 * by side (tall and narrow). The grid works out where each one goes; this draws them, and the parts that stay in
 * place while they slide (the column names, the shelf, the line at the bottom).
 */
interface CellLook {
    /**
     * One game, folder or app in [r] (a row, a tape). [focused] = the controller is on the games (not on the dock or
     * the filters); [lifted] = carried (Move).
     */
    fun cell(c: Canvas, item: Item, r: RectF, sel: Boolean, focused: Boolean, mixed: Boolean, lifted: Boolean)
    /** Under the games: [head] = above the first row (the column names), [base] = under them (the shelf); empty = none. */
    fun under(c: Canvas, head: RectF, base: RectF)
    /** The line at the bottom, in [r]: [sel] = the selected item, number [index] (from 0) of [n]; screen [page] of [pages] (from 1). */
    fun footer(c: Canvas, r: RectF, sel: Item?, index: Int, n: Int, page: Int, pages: Int)
}

object Skins {
    /** The bottom screen's skin right now, or null (a plain style, or the Departure board). */
    fun bottom(): Skin? = when (LauncherState.bottomLook) {
        LauncherState.BottomStyle.GALAXY -> GalaxySkin
        LauncherState.BottomStyle.SEA -> SeaSkin
        LauncherState.BottomStyle.BOOK -> BookSkin
        LauncherState.BottomStyle.MAP -> MapSkin
        LauncherState.BottomStyle.PAPER -> PaperSkin
        LauncherState.BottomStyle.SECRET -> SecretSkin
        LauncherState.BottomStyle.METRO -> MetroSkin
        LauncherState.BottomStyle.KAWAII -> KawaiiSkin
        LauncherState.BottomStyle.POSTCARD -> PostcardSkin
        LauncherState.BottomStyle.TERMINAL, LauncherState.BottomStyle.TERMINAL_WINDOWS -> TerminalSkin
        LauncherState.BottomStyle.VHS, LauncherState.BottomStyle.VHS_BOXES -> VhsSkin
        else -> null
    }

    /**
     * How the bottom screen lays out the games in Scroll / Pages: tiles, or one list of files (Terminal), or tapes
     * side by side on one shelf (Video store). Free style always uses tiles (Terminal windows, Video store boxes).
     */
    fun lay(): GridLay = when (LauncherState.bottomLook) {
        LauncherState.BottomStyle.TERMINAL -> GridLay.LIST
        LauncherState.BottomStyle.VHS -> GridLay.SPINES
        else -> GridLay.TILES
    }

    /** What draws the rows / tapes of [lay] (null: tiles, drawn by the skin). */
    fun cellLook(lay: GridLay): CellLook? = when (lay) {
        GridLay.LIST -> TermList
        GridLay.SPINES -> VhsShelf
        GridLay.TILES -> null
    }

    /**
     * Ink for the clock strip and button hints on the top screen when the style there is light
     * (parchment, paper sky), or null for the usual white on a dark style.
     */
    fun topInk(): Int? = when (LauncherState.shownTop) {
        LauncherState.TopStyle.MAP -> MapArt.INK
        LauncherState.TopStyle.PAPER -> Paper.PLUM
        LauncherState.TopStyle.METRO -> Metro.INK
        LauncherState.TopStyle.KAWAII -> Cute.INK
        LauncherState.TopStyle.POSTCARD -> Air.STATUS
        LauncherState.TopStyle.GALAXY -> if (Space.tone == Tone.LIGHT) Space.INK else null
        LauncherState.TopStyle.SEA -> if (Ocean.tone == Tone.LIGHT) Ocean.INK else null
        LauncherState.TopStyle.SECRET -> Dossier.deskInk
        LauncherState.TopStyle.SHOWCASE -> if (LauncherState.toneFor(Tone.DARK) == Tone.LIGHT) 0xFF242832.toInt() else null
        LauncherState.TopStyle.TERMINAL -> Term.GREEN
        LauncherState.TopStyle.VHS -> Vhs.INK
        else -> null
    }

    /** The clock strip and the button hints in the top style's own letters and colors (Terminal, Video store), or null. */
    fun topLook(): StripLook? = when (LauncherState.shownTop) {
        LauncherState.TopStyle.TERMINAL -> TermStrip
        LauncherState.TopStyle.VHS -> VhsStrip
        else -> null
    }

    /** The same for the button hints along the bottom (on Paper cut-out they sit on the dark front hill, so white). */
    fun hintInk(): Int? = when (LauncherState.shownTop) {
        LauncherState.TopStyle.PAPER -> null                     // on the front hill: white
        else -> topInk()
    }

    /** The look has its own background and tiles (Departure board, or one of the skins). */
    fun themed(): Boolean = bottom() != null || Board.bottom

    /** Text around a grid drawn in the current look (the top screen's grid while an app is on the bottom screen). */
    fun gridText(): Int = bottom()?.text ?: if (Board.bottom) Board.TEXT else Palette.text()
    fun gridSubText(): Int = bottom()?.subText ?: if (Board.bottom) Board.DIM else Palette.subText()

    /** Highlight color on the bottom screen (selection ring, controller ring, active filter). */
    fun hi(): Int = bottom()?.hi ?: if (Board.bottom) Board.YELLOW else LauncherState.accent

    /** A font that comes with the app (assets/fonts/[name].ttf, loaded once), else [fallback]. */
    fun font(name: String, fallback: Typeface): Typeface = fonts.getOrPut(name) {
        try { ClockFonts.loader(ClockFonts.Font(name, "", name, asset = name)) } catch (_: Throwable) { null } ?: fallback
    }
    private val fonts = HashMap<String, Typeface>()

    val serif: Typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    val serifBold: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    val serifItalic: Typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    val sansBold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    val sans: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

    /** Same positions every time (seeded), as fractions 0..1: x0, y0, x1, y1 … */
    fun scatter(n: Int, seed: Long): FloatArray {
        val r = java.util.Random(seed)
        return FloatArray(n * 2) { r.nextFloat() }
    }

    fun roman(n: Int): String {
        if (n <= 0 || n >= 4000) return n.toString()
        val v = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val s = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        val b = StringBuilder()
        var k = n
        for (i in v.indices) while (k >= v[i]) { b.append(s[i]); k -= v[i] }
        return b.toString()
    }
}

/**
 * How the clock strip (time, filter, battery) and the button hints look over a top style that has its own
 * lettering (Terminal, Video store, see [Skins.topLook]). Everything solid: no shadows, nothing see-through.
 */
interface StripLook {
    val face: Typeface
    /** Text size against the usual (a font with small letters gets bigger). */
    val scale: Float
    /** The time, the battery, the letters on the keys. */
    val ink: Int
    /** The filter's name and the hints' words. */
    val dim: Int
    /** The A key. */
    val hi: Int
    val onHi: Int
    /** The other keys: their fill, and their edge (0 = none). */
    val key: Int
    val keyEdge: Int
    /** The keys' corners, as a part of their height (0 = square … 0.5 = round). */
    val round: Float
    /** "ALL GAMES  128" with the shoulder buttons around it when L / R switch the filter ([lr]). */
    fun filter(name: String, lr: Boolean): String
}

/**
 * Draws a whole top screen in one style (Departure board, Galaxy, Underwater, Storybook).
 * The clock strip above and the button hints below are separate views on top of it.
 * [pressRect] is the "Launch" spot you can tap (PreviewView turns a tap there into A).
 */
abstract class TopPainter(protected val view: View) {
    protected val st = LauncherState
    val pressRect = RectF()
    protected val img = Ui.paint()
    protected val src = Rect()

    abstract fun draw(c: Canvas, w: Float, h: Float, pressed: Boolean, appear: Float, empty: Pair<String, String>)
    open fun onSelectionChanged() {}

    /** Called by PreviewView when you move. */
    fun selectionChanged() = onSelectionChanged()

    /** Drawn as a small still picture (Settings → Top screen style): no animations, everything settled. */
    var still = false

    /** Parts that move by themselves (bubbles, a cursor), each its own little picture (PreviewView moves them). */
    var parts = MovingParts()

    // ---- the background (stars, parchment, hills …) is drawn once and kept on the graphics chip
    private val back = Cached("style")

    /** Draw the style's background with [paint] the first time, then reuse it until [key] (or the size) changes. */
    protected fun backdrop(c: Canvas, w: Float, h: Float, key: Int, paint: (Canvas) -> Unit) =
        back.draw(c, w.toInt(), h.toInt(), key to LauncherState.theme, paint)      // (light / dark / OLED: another picture)

    /** Another style is shown now: give the memory back. */
    open fun release() = back.release()

    /**
     * A name starting at [x], vertically centered on [y], at most [maxW] wide, always in full and standing
     * still: smaller if it's long, on two smaller lines in the same space if it's very long (see [Fit]).
     * [draw] paints one line at (x, y) with the given paint (for outlined lettering); by default plain text.
     */
    protected fun fullName(c: Canvas, text: String, paint: Paint, x: Float, y: Float, maxW: Float,
                           draw: ((Canvas, String, Float, Float, Paint) -> Unit)? = null) =
        Fit.draw(c, text, paint, x, y, maxW, center = false, draw = draw)

    /** The item's big picture: the game's background art, else its cover; for folders / apps the background you set. */
    protected fun picture(item: Item): Bitmap? {
        val game = (item as? GameItem)?.game
        return game?.let {
            if (Framing.usesBox(it)) Art.box(it) ?: Art.saved(it, ArtKind.HERO)     // you chose the box art for the top
            else Art.saved(it, ArtKind.HERO) ?: Art.box(it)
        } ?: Backgrounds.get(item.key)
    }

    /** A game's picture in its frame, the way you moved / zoomed it (Y → Move the top picture). */
    protected fun framed(c: Canvas, item: Item, bmp: Bitmap, r: RectF) =
        Framing.draw(c, bmp, r, (item as? GameItem)?.game, img)

    /**
     * For round frames (planet, porthole): a game's square picture (else its box art), so the whole
     * picture shows instead of a small middle part of the wide background. Folders and apps: null
     * (their tile look is drawn, like on the bottom screen).
     */
    protected fun squarePicture(item: Item): Bitmap? = (item as? GameItem)?.game?.let { Art.square(it) }

    /** Draw [bmp] filling [r], cut to keep its shape. */
    protected fun crop(c: Canvas, bmp: Bitmap, r: RectF) {
        val want = r.width() / r.height()
        if (bmp.width.toFloat() / bmp.height > want) {
            val cw = (bmp.height * want).toInt()
            src.set((bmp.width - cw) / 2, 0, (bmp.width + cw) / 2, bmp.height)
        } else {
            val ch = (bmp.width / want).toInt()
            src.set(0, (bmp.height - ch) / 2, bmp.width, (bmp.height + ch) / 2)
        }
        c.drawBitmap(bmp, src, r, img)
    }

    /** No picture: the tile look (cover card / folder / app icon) filling [r]. */
    protected fun tileLook(c: Canvas, item: Item, r: RectF, appCard: Int) {
        when (item) {
            is GameItem -> TileDraw.game(c, item.game, r, 0f, badge = false, title = true)
            is FolderItem -> TileDraw.folder(c, item, r, 0f, label = false)
            is AppItem -> {
                img.color = appCard
                c.drawRect(r, img)
                img.color = 0xFFFFFFFF.toInt()
                item.app.icon?.let {
                    val i = min(r.width(), r.height()) * 0.25f
                    val s = min(r.width(), r.height()) - i * 2
                    c.drawBitmap(it, null, RectF(r.centerX() - s / 2, r.centerY() - s / 2, r.centerX() + s / 2, r.centerY() + s / 2), img)
                }
            }
        }
    }

    protected fun launching(item: Item) = st.isLaunching(item)
    /** 0.45 … 1, pulsing while a game starts. */
    protected fun pulse(): Float = 0.45f + 0.55f * abs(sin((SystemClock.uptimeMillis() - st.launchStart) / 170.0)).toFloat()

    // ---- words shared by the styles
    protected fun systemName(item: Item): String = when (item) {
        is GameItem -> if (item.game.isApp) item.game.appKind + " game" else item.system?.name ?: "Game"
        is FolderItem -> item.sys.name
        is AppItem -> "App"
    }

    /** The emulator's name, "" if it needs none, null if one is missing. */
    protected fun emulator(item: Item): String? = when (item) {
        is GameItem -> if (item.game.isApp) "" else item.system?.let { st.emuFor(item.game, it)?.name }
        is FolderItem -> st.emuFor(item.sys)?.name ?: ""
        is AppItem -> ""
    }

    protected fun fileLine(item: Item): String? = if (!st.showFileName) null else when (item) {
        is GameItem -> if (item.game.isApp) item.game.appKey.substringBefore('/') else item.game.path.substringAfterLast('/')
        is AppItem -> item.app.pkg
        is FolderItem -> null
    }

    /** Text with its alpha scaled by [a] (0..1). */
    protected fun alpha(color: Int, a: Float): Int =
        (color and 0x00FFFFFF) or (((color ushr 24) * a).toInt().coerceIn(0, 255) shl 24)

    /** Draw [lines] wrapped to [maxW]; returns the y under the last line. */
    protected fun paragraph(c: Canvas, s: String, paint: Paint, x: Float, y: Float, maxW: Float, maxLines: Int, lineH: Float): Float {
        var yy = y
        for (l in Ui.wrap(s, paint, maxW, maxLines)) { Ui.textLeft(c, l, x, yy, paint); yy += lineH }
        return yy
    }

    protected fun now() = SystemClock.uptimeMillis()
    protected fun clamp01(v: Float) = max(0f, min(1f, v))
}
