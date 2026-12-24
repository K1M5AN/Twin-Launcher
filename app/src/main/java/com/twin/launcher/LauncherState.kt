package com.twin.launcher

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * One installed Android app. The icon is pre-rendered once so drawing stays cheap.
 * [tv]: the app only has a TV-style start screen (LEANBACK_LAUNCHER), so it's opened that way.
 */
class AppEntry(val label: String, val pkg: String, val cls: String,
               /** A shortcut's icon (made with the list: there are few). Apps: null, see [icon]. */
               private val fixedIcon: Bitmap?, val isGame: Boolean = false,
               val tv: Boolean = false,
               /** A shortcut an app pinned to Twin (a Winlator game …): its id. cls is then "shortcut:<id>". */
               val shortcut: String? = null,
               /** Where the app is installed (it changes when the app is updated: then its icon is made again). */
               val src: String = "") {
    val key: String = "$pkg/$cls"
    /** Its icon: made when first shown and kept for the ones shown lately (null for a moment while it's made). */
    val icon: Bitmap? get() = fixedIcon ?: if (shortcut != null) null else AppIcons.get(this)
    /** The same, small, for Settings' app list (kept apart from the grid's, see [AppIcons.forList]). */
    val listIcon: Bitmap? get() = fixedIcon ?: if (shortcut != null) null else AppIcons.forList(this)
    /** The category its start screen answers to. */
    val category: String get() = if (tv) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER
    /** A Windows game: a shortcut from Winlator or another Windows-games app. */
    val isPc: Boolean get() = shortcut != null && isPcPackage(pkg)

    companion object {
        const val SHORTCUT = "shortcut:"
        /** Apps that run Windows games (Winlator and its forks, GameHub …, see [PcApps]). */
        fun isPcPackage(pkg: String) = PcApps.runs(LauncherState.appContext, pkg)
    }
}

/** Something you can put on a tile: a game or an app. */
sealed class Item {
    abstract val key: String
    abstract val title: String
}

class AppItem(val app: AppEntry) : Item() {
    override val key = "app:" + app.key
    override val title = app.label
}

class GameItem(val game: Game) : Item() {
    override val key = game.key
    override val title = game.title
    val system: GameSystem? get() = Systems.byId[game.system]
}

/** One tile holding all the games of a system (e.g. every PS2 game), when you choose "Put in a folder". */
class FolderItem(val sys: GameSystem, val games: List<GameItem>) : Item() {
    override val key = "folder:" + sys.id
    override val title = sys.name
    val count get() = games.size
    /** Has game files an emulator plays (app games and Windows shortcuts open by themselves). */
    val needsEmu get() = games.any { !it.game.isApp }
}

/** A filter for the grid: All games, Favorites, or "•••" (all apps). */
class Tab(val id: String, val title: String, val short: String, val color: Int, val items: List<Item>) {
    val isApps get() = id == APPS
    /** Inside a system folder (e.g. the PS2 folder). */
    val isFolder get() = id.startsWith(FOLDER)
    val mixed get() = !isApps && !isFolder

    companion object {
        const val ALL = "all"
        const val FAVS = "fav"
        const val APPS = "apps"
        const val AUTO = "auto"
        const val FOLDER = "sys:"
    }
}

/**
 * Shared state for both screens. The top and bottom screens run in the same process,
 * so they listen to this object and stay in sync.
 */
object LauncherState {

    interface Listener {
        fun onItemsChanged() {}
        fun onSelectionChanged() {}
        fun onStyleChanged() {}
        /** The controller moved between the games, filters and dock, or along them (as a style change unless it says). */
        fun onZoneChanged() = onStyleChanged()
    }

    private const val MAX_RECENT = 24
    private const val SEP = "\n"
    const val SORT_NAME = 0
    const val SORT_SYSTEM = 1
    const val SORT_CUSTOM = 2
    const val MAX_DOCK = 8
    /** The longest name you can give a game. */
    const val MAX_NAME = 120
    const val DEFAULT_CORNERS = 32

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val listeners = LinkedHashSet<Listener>()
    private lateinit var appCtx: Context
    val appContext: Context get() = appCtx
    private lateinit var prefs: SharedPreferences

    var allApps: List<AppEntry> = emptyList(); private set
    /** Everything in the game list: your ROMs + Android apps you added as games. */
    var games: List<Game> = emptyList(); private set
    private var gameByKey: Map<String, Game> = emptyMap()
    /** A game by its key (for the Free style widgets), or null. */
    fun gameFor(key: String): Game? = gameByKey[key]

    /** The games you played last, newest first, at most [n] (the Last played widget). */
    fun recentGameItems(n: Int): List<GameItem> {
        val out = ArrayList<GameItem>(n)
        if (n <= 0) return out
        for (k in recent) {
            val g = gameByKey[k] ?: continue
            if (g.key in hidden) continue
            out.add(GameItem(g))
            if (out.size >= n) break
        }
        return out
    }

    /** The game you played last (null: nothing played yet, or it's gone / hidden). */
    fun lastPlayedGame(): Game? = recentGameItems(1).firstOrNull()?.game

    private var pickKey: String? = null
    /**
     * Nothing played yet: one of your games, picked at random. The same one until you play something
     * (or it leaves the list / is hidden); another one the next time Twin starts.
     */
    fun randomGame(): Game? {
        pickKey?.let { k -> gameByKey[k]?.takeIf { it.key !in hidden }?.let { return it } }
        val g = games.filter { it.key !in hidden }.randomOrNull()
        pickKey = g?.key
        return g
    }

    private var romGames: List<Game> = emptyList()
    /** [listSig] of [romGames] (worked out on the scan thread, so comparing lists costs the screen nothing). */
    private var romSig = listSig(emptyList())

    /** The same games (in any order) give the same number (64-bit FNV-1a over every game's path, system and title). */
    private fun listSig(list: List<Game>): Long {
        var h = -3750763034362895579L
        for (line in list.map { it.path + "\t" + it.system + "\t" + it.title }.sorted()) {
            for (ch in line) { h = (h xor ch.code.toLong()) * 1099511628211L }
            h = (h xor 10L) * 1099511628211L       // end of one game
        }
        return h
    }
    /** App keys ("package/Activity") of Android apps you added to the game list. */
    private val gameApps = LinkedHashSet<String>()
    var tabs: List<Tab> = emptyList(); private set
    var tabIndex = 0; private set
    private val selectedByTab = HashMap<String, Int>()
    private val favorites = LinkedHashSet<String>()
    /** What you played, newest first (for the Last played widget; not shown as a list). */
    private val recent = ArrayList<String>()

    /** The Favorites filter (L / R). It also only shows once it has something in it. */
    var showFavs = true; private set

    fun toggleShowFavs() { showFavs = !showFavs; prefs.edit().putBoolean("showFavs", showFavs).apply(); rebuildTabs() }

    /** Filters you can switch between with L / R (All games, and Favorites when it shows). */
    val gameTabCount: Int get() = tabs.count { !it.isApps }
    /** Only "All games": no filter name or L / R needed anywhere. */
    val onlyAllGames: Boolean get() = gameTabCount <= 1

    /** Folders you added: path → system id, or "auto" for mixed / detect by file type. */
    val folders = LinkedHashMap<String, String>()
    var autoRoots: List<String> = emptyList(); private set
    private var installed: Set<String> = emptySet()
    var hasFileAccess = false; private set
    var scanning = false; private set
    var lastScan = 0L; private set
    private var scanRetries = 0
    /** True while the home screen is showing (set by MainActivity). */
    @Volatile var homeVisible = false
    private var romsDirty = false

    /** Files were added / removed in a game folder: look again now, or when you're back at the home screen. */
    /**
     * True when the last scan finished cleanly, the folder watcher is running and it has reported nothing
     * since: a quiet (automatic) rescan is then pointless and skipped. Changes made while a scan runs are
     * caught by [changeSeq]. Rescan games / adding or removing a folder (manual) always scan.
     */
    private var scanFresh = false
    /** The last scan could read every games folder (none missing, like an SD card that isn't ready). */
    private var lastScanOk = false
    /** Safe to tell which pictures belong to no game: every folder was read, and no scan is running. */
    val libraryComplete get() = hasFileAccess && lastScanOk && !scanning
    /** Every game's path, hidden ones and Android / Windows games too (even if their app is gone for now). */
    fun allGamePaths(): List<String> = games.map { it.path } + gameApps.map { Game.APP_PREFIX + it }
    private var changeSeq = 0
    /** A folder was added, changed or removed (or you pressed Rescan) while a scan was running: once more after it. */
    private var scanAgain = false
    private var autoChecked = false
    private var savedSig: Int? = null             // the game list last written to the database (scan thread only)
    private val RESCAN_MAX_AGE = 10 * 60_000L     // safety net: Android doesn't report every change
    private fun romsChanged() {
        changeSeq++
        scanFresh = false
        if (homeVisible && !scanning) rescan() else romsDirty = true
    }
    fun scanIfDirty(): Boolean { if (!romsDirty) return false; romsDirty = false; rescan(); return true }
    /** Quiet check (Settings opens): only if the last scan is a little old, or the folders reported a change. */
    fun quickScan() {
        if (romsDirty || System.currentTimeMillis() - lastScan > 15_000) { romsDirty = false; rescan() }
    }
    var optionsOpen = false; private set
    /** Folder waiting for "what's in this folder?" on the Options screen. */
    var choosingFor: String? = null; private set
    /** How "All games" is ordered: by name, by system, or your own order (after you move games). */
    var sortMode = SORT_NAME; private set
    private val customOrder = ArrayList<String>()
    private val appOrder = ArrayList<String>()
    /** Apps pinned to the dock (bottom screen, top row), in order. */
    private val dock = ArrayList<String>()
    private var dockReady = false
    private val hidden = LinkedHashSet<String>()
    /** Your own names for games (Y → Change name): game path → name. The files stay as they are. */
    private val names = LinkedHashMap<String, String>()
    /** Goes up when you rename a game (pictures that show names, like Settings' style previews, are made again). */
    var namesRev = 0; private set
    /** Apps you took out of ••• Apps (they still open from the dock and Favorites). */
    private val hiddenApps = LinkedHashSet<String>()
    /** Systems whose games sit together in one folder tile on "All games" (e.g. "ps2"). */
    private val grouped = LinkedHashSet<String>()
    /** The system folder that's open right now, or null. */
    var openFolder: String? = null; private set
    private var folderTabs: Map<String, Tab> = emptyMap()
    /** Where the controller is on the bottom screen: the game grid, the filter row, or the dock. */
    /** Where the controller is: the grid, the filter row, the dock, or the "Move grid to bottom" button (top screen). */
    enum class Zone { GRID, BAR, DOCK, SCREEN }
    var zone = Zone.GRID; private set
    var zoneIndex = 0; private set

    fun setZone(z: Zone, index: Int = 0) {
        zone = z
        zoneIndex = index
        notifyZone()
        notifySelection()
    }

    fun setZoneIndex(i: Int) {
        zoneIndex = i
        notifyZone()
    }
    /** (Not a full redraw of both screens: the views that don't show the zone skip it.) */
    private fun notifyZone() = listeners.toList().forEach { it.onZoneChanged() }

    /** Controller "Move" mode: the D-pad moves the selected tile instead of the cursor. */
    var moving = false
        private set(v) { field = v; if (!v) saveMovedOrder() }      // put down: the new order is saved
    /** Rows of the visible grid, so the D-pad moves correctly from either screen. */
    var gridRows = 3
    /** The visible grid is one long list (the Terminal's files): up / down go on to the next page and back. */
    var gridList = false
    /** Grid slot (column × rows + row) of the selected tile in the grid being drawn: the Metro map's yellow line. */
    var gridSelSlot = 0
    private var appsLoading = false
    private var appsDirty = false
    private var cacheLoaded = false
    private var lastGameTab: String? = null

    /** Settings → Look & sound → Theme: each style's own colors, or all of them Light / Dark / OLED (pure black). */
    enum class Theme(val label: String) { OWN("Style's own"), LIGHT("Light"), DARK("Dark"), OLED("OLED (black)") }
    var theme = Theme.OWN; private set

    /** How a style with its own tone [own] is drawn now (its own, or the theme you picked). */
    fun toneFor(own: Tone): Tone = when (theme) {
        Theme.OWN -> own
        Theme.LIGHT -> Tone.LIGHT
        Theme.DARK -> Tone.DARK
        Theme.OLED -> Tone.OLED
    }
    /**
     * Top screen look:
     *  SHOWCASE – dark, the game's art across the top, box art left, info right
     *  GLASS    – the game's art fills the whole screen, info on a frosted-glass card
     *  BOARD    – an airport departure board: flip letters, the selected game is "NOW · PRESS A"
     *  GALAXY   – deep space, the game is a ringed planet, the next games are moons
     *  SEA      – underwater, the game seen through a brass porthole
     *  BOOK     – an open book: picture on the left page, the game's story on the right
     *  MAP      – a treasure map: the picture drawn on old parchment, a red route to an X, a wax seal
     *  PAPER    – paper cut-out: layered paper hills, the picture and the info on paper cards
     *  SECRET   – a classified case file: a typed dossier, a paper-clipped photo, a CLASSIFIED stamp
     *  METRO    – a subway map: the game is the interchange, the games around it are the stations
     *  KAWAII   – pink polka dots, the picture as a sticker, pastel pills, "Let's play ♡"
     *  POSTCARD – an airmail postcard: "Greetings from …", a stamp, a postmark and a note
     *  TERMINAL – green letters on a black screen: C:\PS2> RUN STARFALL.ISO, the picture in green, PRESS A TO RUN_
     *  VHS      – a video store: the game's tape box, its picture on an old TV, a VCR with ▶ PLAY
     *  CARD     – everything inside one card (light or dark)
     */
    enum class TopStyle(val label: String, val short: String, val desc: String, val swatch: Int) {
        SHOWCASE("Showcase (dark, full screen)", "Showcase", "Dark, art across the top, box art left", 0xFF3A3F4B.toInt()),
        GLASS("Glass card (art + frosted card)", "Glass card", "Art fills the screen, frosted card", 0xFF8FB8D8.toInt()),
        BOARD("Departure board (flip letters)", "Departure board", "Airport flip letters, NOW · PRESS A", 0xFFFFCE28.toInt()),
        GALAXY("Galaxy (planets in space)", "Galaxy", "Your game is a ringed planet", 0xFF8B6DFF.toInt()),
        SEA("Underwater (porthole)", "Underwater", "Seen through a brass porthole", 0xFF1E78B4.toInt()),
        BOOK("Storybook (open book)", "Storybook", "An open book, a chapter per game", 0xFFAA2428.toInt()),
        MAP("Treasure map (old parchment)", "Treasure map", "A pirate map, X marks your game", 0xFFC4A060.toInt()),
        PAPER("Paper cut-out (layers of paper)", "Paper cut-out", "Paper hills, your game on a card", 0xFFF06E64.toInt()),
        SECRET("Secret file (case file)", "Secret file", "A classified dossier on a desk", 0xFFE2C488.toInt()),
        METRO("Metro map (train lines)", "Metro map", "Your game is the big station", 0xFFE2283C.toInt()),
        KAWAII("Kawaii pastel (stickers)", "Kawaii pastel", "Pink, stickers, hearts and stars", 0xFFFFB4C8.toInt()),
        POSTCARD("Postcard (airmail)", "Postcard", "Greetings from your game", 0xFF1E46A0.toInt()),
        TERMINAL("Terminal (green screen)", "Terminal", "Green letters on black, like an old PC", 0xFF39FF6A.toInt()),
        VHS("Video store (VHS tapes)", "Video store", "Your game on tape, played on an old TV", 0xFFFF8C1A.toInt()),
        CARD("Card", "Card", "Everything in one card, light or dark", 0xFFB0B8C4.toInt()),
    }
    var topStyle = TopStyle.SHOWCASE; private set
    /**
     * Settings → Top screen style: the style you're on with the controller, shown on the top screen
     * before you choose it (null = none, the top screen shows the one in use).
     */
    var previewTop: TopStyle? = null; private set
    /** Set only while a picture of another style is drawn (the style cards): everything draws as if it were in use. */
    var drawingAs: TopStyle? = null
    /** The style the top screen shows right now: a preview, or the one in use. */
    val shownTop: TopStyle get() = drawingAs ?: previewTop ?: topStyle

    /** Draw [block] as if [t] were the top style in use (its colors, its matching bottom look). */
    inline fun <R> drawAs(t: TopStyle?, block: () -> R): R {
        val old = drawingAs
        drawingAs = t
        try { return block() } finally { drawingAs = old }
    }

    /** Settings → Top screen style: show [t] on the top screen for a look (null or the one in use: stop). */
    fun previewTopStyle(t: TopStyle?) {
        val v = t?.takeIf { it != topStyle }
        if (v == previewTop) return
        previewTop = v
        notifyStyle()
    }
    /** A full-screen, always-dark top screen (Showcase or Glass card). */
    val topShowcase: Boolean get() = (drawingAs ?: topStyle) != TopStyle.CARD
    /**
     * Settings screens, menus, the dock and the plain bottom looks: the theme you picked; with "Style's own"
     * dark (the full-screen styles bring their own colors), light with Card.
     */
    val uiTone: Tone get() = toneFor(if (topShowcase) Tone.DARK else Tone.LIGHT)
    val darkUi: Boolean get() = uiTone != Tone.LIGHT
    /** The theme is OLED: pure black backgrounds. */
    val oled: Boolean get() = uiTone == Tone.OLED
    var accentIndex = 0; private set
    var soundOn = true; private set
    /**
     * Background behind the bottom screen's grid (and around the Card on the top screen).
     * Colors always follow the shared theme (dark / light) and the selected game, so both screens match.
     */
    enum class BottomStyle(val label: String, val desc: String) {
        MATCH("Match top screen", "Goes with each top style"),
        ART("Blurred game art", "Your game's art, blurred"),
        PLAIN("Plain", "One calm color"),
        STRIPES("Stripes", "Soft diagonal stripes"),
        COLOR("System color", "Your game's system color"),
        BOARD("Departure board", "Flap tiles, yellow frame"),
        GALAXY("Galaxy", "Planets in space"),
        SEA("Underwater", "Water and a porthole"),
        BOOK("Storybook", "Plates on a cream page"),
        MAP("Treasure map", "Parchment, sepia games"),
        PAPER("Paper cut-out", "Paper cards, paper sky"),
        SECRET("Secret file", "Photos on a manila folder"),
        METRO("Metro map", "Lines through each row"),
        KAWAII("Kawaii pastel", "Stickers on polka dots"),
        POSTCARD("Postcard", "Stamps, airmail border"),
        TERMINAL("Terminal", "Your games as a list of files"),
        TERMINAL_WINDOWS("Terminal windows", "Green windows on black"),
        VHS("Video store", "Tapes side by side on a shelf"),
        VHS_BOXES("Video store boxes", "Tape boxes on wooden shelves"),
        ;
        /** The style this look is a version of (Terminal windows → Terminal, Video store boxes → Video store), or itself. */
        val family: BottomStyle get() = when (this) {
            TERMINAL_WINDOWS -> TERMINAL
            VHS_BOXES -> VHS
            else -> this
        }
    }
    /** What you picked in Settings (MATCH = follow the top screen's style). */
    var bottomStyle = BottomStyle.MATCH; private set

    /** The bottom look each top style comes with. */
    fun matchFor(t: TopStyle) = when (t) {
        TopStyle.BOARD -> BottomStyle.BOARD
        TopStyle.GALAXY -> BottomStyle.GALAXY
        TopStyle.SEA -> BottomStyle.SEA
        TopStyle.BOOK -> BottomStyle.BOOK
        TopStyle.MAP -> BottomStyle.MAP
        TopStyle.PAPER -> BottomStyle.PAPER
        TopStyle.SECRET -> BottomStyle.SECRET
        TopStyle.METRO -> BottomStyle.METRO
        TopStyle.KAWAII -> BottomStyle.KAWAII
        TopStyle.POSTCARD -> BottomStyle.POSTCARD
        TopStyle.TERMINAL -> BottomStyle.TERMINAL
        TopStyle.VHS -> BottomStyle.VHS
        TopStyle.CARD -> BottomStyle.STRIPES
        TopStyle.SHOWCASE, TopStyle.GLASS -> BottomStyle.ART
    }
    /** The bottom look actually shown (never MATCH). */
    val bottomLook: BottomStyle get() = drawingLook
        ?: if (bottomStyle == BottomStyle.MATCH) matchFor(drawingAs ?: topStyle) else bottomStyle
    /** Set only while a picture of a bottom look is drawn (the bottom style cards in Settings). */
    var drawingLook: BottomStyle? = null

    /** Draw [block] as if [b] were the bottom look in use. */
    inline fun <R> drawLook(b: BottomStyle?, block: () -> R): R {
        val old = drawingLook
        drawingLook = b
        try { return block() } finally { drawingLook = old }
    }
    /** The bottom screen uses the departure-board look (flap tiles, yellow highlights). */
    val boardLook: Boolean get() = bottomLook == BottomStyle.BOARD

    /**
     * How round tile corners are, in percent (Settings → Look & sound → Tile corners):
     * 0 % = square, 32 % = the usual look, 100 % = a circle. Box art on the top screen follows it too.
     */
    var cornerPct = DEFAULT_CORNERS; private set
    /** Corner radius as a part of the tile's size: 0 (square) … 0.5 (circle). */
    val cornerFrac: Float get() = cornerPct / 200f
    /** For the top screen's box art: 1 at the usual 32 %, 0 when square. */
    val cornerScale: Float get() = cornerPct / DEFAULT_CORNERS.toFloat()

    fun setCornerPct(pct: Int) {
        val v = pct.coerceIn(0, 100)
        if (v == cornerPct) return
        cornerPct = v
        prefs.edit().putInt("cornerPct", v).apply()
        notifyStyle()
    }

    /** Top screen shows the game's file name (and an app's package name) above the Launch button. */
    var showFileName = true; private set
    /** Top screen shows the game's logo instead of its name, in the styles that do (off: always the name). */
    var showLogo = true; private set
    /** How the Treasure map shows the logo: 0 inked on the map (aged, an ink line round it), 1 on a paper scroll. */
    var mapLogo = 0; private set
    /** How the Metro map shows the logo: 0 on a black station sign with the line badge, 1 flat beside the badge. */
    var metroLogo = 0; private set
    /** Settings → Look & sound → Square pictures only: 1×2 / 2×1 tiles keep the square picture (no tall grid / background). */
    var squarePics = false; private set
    /**
     * Settings → Look & sound → Game grid: Scroll, Pages, Free style (Scroll) or Free style (Pages).
     * Free style: you place and size the tiles yourself (see [FreeGrid]).
     */
    var gridStyle = GridStyle.PAGES; private set
    /** The grid flips page by page (with dots) instead of one long sliding strip. */
    val pagedGrid: Boolean get() = gridStyle.paged

    val accent: Int get() = Palette.accents[accentIndex % Palette.accents.size]
    val accentName: String get() = Palette.accentNames[accentIndex % Palette.accentNames.size]

    val tab: Tab? get() = openFolder?.let { folderTabs[it] } ?: tabs.getOrNull(tabIndex)
    val visible: List<Item> get() = tab?.items ?: emptyList()
    val selected: Int get() = (selectedByTab[tab?.id] ?: 0).coerceIn(0, max(0, visible.size - 1))
    /** The selected tile's item. A Free style widget gives its game (Last played, Random …), or null (Clock). */
    fun selectedItem(): Item? = if (FreeGrid.widgetSelected()) FreeGrid.widgetItem() else visible.getOrNull(selected)
    /**
     * Where [selectedItem] is in [visible], for the games drawn around it (the next ones, the chapter number …):
     * a selected widget's game where that game is in the list; not in it, the grid's place.
     */
    fun selectedIndex(): Int {
        if (!FreeGrid.widgetSelected()) return selected
        val key = FreeGrid.widgetItem()?.key ?: return selected
        val i = visible.indexOfFirst { it.key == key }
        return if (i >= 0) i else selected
    }
    fun tabColor(t: Tab) = if (t.id == Tab.FAVS) accent else t.color

    // ---------------------------------------------------------------- setup

    /**
     * [restored]: Android started Twin again after stopping it (low memory, a crash, an update of Twin) and gave its screen
     * back its saved state. A game or app that was on a screen then is still there: Twin starts knowing it (see
     * [saveScreens]), so it doesn't put its grid over your app, and new apps still open on the free screen.
     * The top screen never gets its saved state back (Android keeps none for a home screen), so a save from this same
     * start of the Thor counts too. After a restart of the Thor Twin starts as before.
     */
    fun init(ctx: Context, restored: Boolean = false) {
        if (::appCtx.isInitialized) return
        appCtx = ctx.applicationContext
        // Some emulators only accept file:// links. Android blocks those by default; allow them. (Here, not in a screen:
        // started again behind a game, Twin can have only its bottom screen.)
        android.os.StrictMode.setVmPolicy(android.os.StrictMode.VmPolicy.Builder().build())
        prefs = appCtx.getSharedPreferences("twin", Context.MODE_PRIVATE)
        boot = bootCount(appCtx)
        val sameBoot = boot >= 0 && prefs.getInt("scr.boot", -1) == boot &&
            prefs.getLong("scr.at", Long.MAX_VALUE) <= android.os.SystemClock.elapsedRealtime()
        if (restored || sameBoot) {
            topBusy = prefs.getBoolean("scr.topBusy", false)
            bottomBusy = prefs.getBoolean("scr.bottomBusy", false)
            bottomTakenByGame = bottomBusy && prefs.getBoolean("scr.bottomByGame", false)
            Rest.restore(prefs)
        }
        Rest.init(prefs)            // a black bottom screen of its own while a Windows game plays
        Db.init(appCtx)             // favorites, play time and picture framing live in the database
        listenForHome(appCtx)
        watchShortcuts()
        watchCards()
        SysStatus.start(appCtx)     // battery, Wi-Fi, Bluetooth, airplane mode for the status strip
        Framing.init(appCtx, prefs) // how each game's picture sits in the top screen's frame
        Wallpapers.init(prefs)      // your own wallpaper for the bottom screen
        NowPlaying.init(prefs)      // the bottom screen while a game plays up there
        PlayTime.init(appCtx)
        moveListsToDb()
        // One look in the database for all of them. It can't be read (the phone is full …)? Then Twin starts without them,
        // and nothing is written to it this time: they're all there again at the next start.
        val lists = try { Db.loadAllLists() } catch (_: Throwable) {
            try { Db.loadAllLists() } catch (_: Throwable) { Db.hold = true; emptyMap() }
        }
        fun list(k: String) = lists[k].orEmpty()
        NowPlaying.ownFromDb(lists["np.own"])     // games with their own Now playing screen
        fun oldList(k: String) = (prefs.getString(k, "") ?: "").split(SEP).filter { it.isNotEmpty() }
        // Favorites from version 0.1 were app keys without a prefix.
        loadFavorites(oldList("favs2") + (prefs.getString("favs", "") ?: "").split('|').filter { it.isNotEmpty() }.map { "app:$it" })
        recent.addAll(list("recent"))
        showFavs = prefs.getBoolean("showFavs", true)
        gridSize = GridSize.values().firstOrNull { it.name == prefs.getString("gridSize", "") } ?: GridSize.NORMAL
        for (line in list("roots2")) {
            val path = line.substringBefore('\t')
            folders[path] = line.substringAfter('\t', Tab.AUTO)
        }
        list("roots").forEach { folders.putIfAbsent(it, Tab.AUTO) }   // from version 0.2
        sortMode = prefs.getInt("sort", if (prefs.getBoolean("sortSys", false)) SORT_SYSTEM else SORT_NAME)
        customOrder.addAll(list("order"))
        appOrder.addAll(list("appOrder"))
        hidden.addAll(list("hidden"))
        for (line in list("names")) {
            // "path<TAB>name": the name never has a tab (they're taken out), a path could
            val i = line.lastIndexOf('\t')
            if (i > 0 && i < line.length - 1) names[line.substring(0, i)] = line.substring(i + 1)
        }
        for (line in list("gameEmus")) {
            // "path<TAB>emulator" (the same way)
            val i = line.lastIndexOf('\t')
            if (i > 0 && i < line.length - 1) gameEmus[line.substring(0, i)] = line.substring(i + 1)
        }
        hiddenApps.addAll(list("hiddenApps"))
        grouped.addAll(list("groups"))
        gameApps.addAll(list("gameApps"))
        seenShortcuts.addAll(list("seenShortcuts"))
        dockReady = Db.hold || Db.hasList("dock")
        dock.addAll(list("dock"))
        lastGameTab = prefs.getString("tab", null)
        loadLook()
        appsUseFreeScreen = prefs.getBoolean("freeScreen", true)
        // Game grid: older versions had an on/off "pagedGrid" (on = Pages, off = Scroll)
        gridStyle = prefs.getString("gridStyle", null)?.let { s -> GridStyle.entries.firstOrNull { it.name == s } }
            ?: if (prefs.getBoolean("pagedGrid", true)) GridStyle.PAGES else GridStyle.SCROLL
        showFileName = prefs.getBoolean("showFile", true)
        showLogo = prefs.getBoolean("showLogo", true)
        mapLogo = prefs.getInt("mapLogo", 0).coerceIn(0, 1)
        metroLogo = prefs.getInt("metroLogo", 0).coerceIn(0, 1)
        squarePics = prefs.getBoolean("squarePics", false)
        cornerPct = prefs.getInt("cornerPct", -1).takeIf { it in 0..100 }
            ?: intArrayOf(0, 14, 32, 58, 100)[prefs.getInt("corners", 2).coerceIn(0, 4)]   // from the older 5-step setting
        val savedBottom = prefs.getString("bottomStyle", null)?.let { s -> BottomStyle.entries.firstOrNull { it.name == s } }
        bottomStyle = when {
            savedBottom == null -> BottomStyle.MATCH
            // Before "Match top screen" existed: if what you had is exactly the match, switch to matching
            // (nothing changes on screen now, and the bottom follows when you pick another top style).
            !prefs.getBoolean("bottomMatch", false) && savedBottom == matchFor(topStyle) -> BottomStyle.MATCH
            else -> savedBottom
        }
        prefs.edit().putBoolean("bottomMatch", true).putString("bottomStyle", bottomStyle.name).apply()
        hasFileAccess = Library.hasAccess()
        Sgdb.init(appCtx)
        Ra.init(appCtx)             // RetroAchievements (nothing shows or is asked for until you sign in)
        if (topBusy) GameMode.covered()     // started again behind a game: small from the start
    }

    /** [init] was called. */
    val ready get() = ::appCtx.isInitialized

    private fun loadLook() {
        topStyle = prefs.getString("topStyle", null)?.let { s -> TopStyle.entries.firstOrNull { it.name == s } }
            ?: if (prefs.getBoolean("topShowcase", true)) TopStyle.SHOWCASE else TopStyle.CARD   // older on/off setting
        theme = prefs.getString("theme", null)?.let { s -> Theme.entries.firstOrNull { it.name == s } }
            // Older light / dark switch (it only changed Card): Card in dark stays dark
            ?: if (topStyle == TopStyle.CARD && prefs.getBoolean("dark", false)) Theme.DARK else Theme.OWN
        accentIndex = prefs.getInt("accent", 0)
        soundOn = prefs.getBoolean("sound", true)
    }

    /** Android started Twin only for its keyboard: just your theme, color and sounds (all the rest waits for [init]). */
    fun lookOnly(ctx: Context) {
        if (ready) return
        prefs = ctx.applicationContext.getSharedPreferences("twin", Context.MODE_PRIVATE)
        loadLook()
    }

    /**
     * An SD card is there (again), a while after Twin started or while it runs: Android says nothing about the files on it, so
     * its games and pictures are looked for again.
     */
    private fun watchCards() {
        try {
            appCtx.getSystemService(android.os.storage.StorageManager::class.java)?.registerStorageVolumeCallback(appCtx.mainExecutor,
                object : android.os.storage.StorageManager.StorageVolumeCallback() {
                    override fun onStateChanged(volume: android.os.storage.StorageVolume) {
                        if (volume.state != android.os.Environment.MEDIA_MOUNTED) return
                        main.removeCallbacks(cardBack)
                        main.postDelayed(cardBack, 2000)
                    }
                })
        } catch (_: Exception) { }
    }
    private val cardBack = Runnable { RomWatcher.forget(); Art.cardBack(); romsChanged() }

    /**
     * Favorites are kept in the database, in the order you arranged them. Older versions kept them in
     * SharedPreferences ("favs2", and "favs" from version 0.1): [old] is that list, moved once.
     */
    private fun loadFavorites(old: List<String>) {
        try {
            if (prefs.contains("favs2") || prefs.contains("favs")) {
                Db.importFavorites(old.distinct())                  // if this fails, the old data stays where it was
                prefs.edit().remove("favs2").remove("favs").apply()
            }
            favorites.addAll(Db.loadFavorites())
        } catch (_: Throwable) { }
    }

    /** Writes the favorites (and their order) to the database. */
    private fun saveFavorites() = Db.saveFavorites(favorites.toList())

    fun addListener(l: Listener) { listeners.add(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }

    private fun notifyItems() {
        listeners.toList().forEach { it.onItemsChanged() }
        listeners.toList().forEach { it.onSelectionChanged() }
    }
    private fun notifySelection() = listeners.toList().forEach { it.onSelectionChanged() }
    /** The selection changed without the list index changing (a Free style widget was selected). */
    fun selectionTouched() = notifySelection()
    /** Free style changed a layout: both screens redraw (the D-pad / previews follow). */
    fun layoutChanged() = notifyStyle()
    private fun notifyStyle() = listeners.toList().forEach { it.onStyleChanged() }

    /** Ask both screens to redraw (e.g. scraping progress). */
    fun refreshUi() = notifyStyle()

    // ---------------------------------------------------------------- play (with animation)

    /** How long the Play button animates before the game actually opens. */
    const val LAUNCH_DELAY = 420L

    /** The item that is starting right now (the top screen's Play button animates for it). */
    var launching: Item? = null; private set
    var launchStart = 0L; private set
    private val endLaunchRun = Runnable { endLaunch() }

    /**
     * Start a game or app the way a console does: the Play button on the top screen
     * squeezes, pops and shows a spinner, then the game opens a moment later.
     */
    fun play(ctx: Context, item: Item) {
        if (item is FolderItem) { openFolder(item.sys.id); Sounds.ok(); return }   // A on a folder opens it
        if (launching != null) return          // already starting something
        if (stillPlaying(ctx, item)) return
        lastTopLaunch = android.os.SystemClock.uptimeMillis()
        if (PreviewView.shown == null) {
            // No Play button on screen (the top screen shows the grid): open right away.
            Sounds.ok()
            Launch.item(ctx, item)
            return
        }
        launching = item
        launchStart = lastTopLaunch
        Sounds.ok()
        notifyStyle()
        main.postDelayed({
            if (launching !== item) return@postDelayed
            if (!Launch.item(ctx, item)) endLaunch()   // no emulator etc. → stop the spinner now
        }, LAUNCH_DELAY)
        // Safety net: never leave the spinner running if we don't come back through onResume.
        main.removeCallbacks(endLaunchRun)
        main.postDelayed(endLaunchRun, LAUNCH_DELAY + 4000)
    }

    private var askedAt = 0L

    /**
     * [item] is the game that's running on the top screen right now (the controller can be with your games down here, and A
     * is easily pressed): starting it again would close it, so that takes a second press.
     */
    private fun stillPlaying(ctx: Context, item: Item): Boolean {
        val g = (item as? GameItem)?.game ?: return false
        if (!topBusy) return false
        // (Twin was stopped and started again behind it: only its play time still knows the game)
        if (NowPlaying.game?.key != g.key && (lastTopLaunch != 0L || PlayTime.runningMs(g.key) == null)) return false
        if (g.isApp && g.system != Game.PC) return false          // (an Android game just comes to the front)
        val now = android.os.SystemClock.uptimeMillis()
        if (now - askedAt < 5000L) { askedAt = 0L; return false }
        askedAt = now
        Notes.show(ctx, "“${item.title}” is already running on the top screen. Press again to start it over.", long = true)
        return true
    }

    /** The game has opened (or failed): stop the Play button animation. */
    fun endLaunch() {
        main.removeCallbacks(endLaunchRun)
        if (launching == null) return
        launching = null
        notifyStyle()
    }

    fun isLaunching(item: Item) = launching?.key == item.key

    // ---------------------------------------------------------------- bottom screen taken by another app

    /**
     * Another app is showing on the bottom screen, so our grid down there is hidden behind it.
     * The top screen then shows the whole grid itself, with a "Move grid to bottom" button.
     */
    var bottomBusy = false; private set
    /** The app on the bottom screen came from a game we just started (e.g. a DS emulator's second screen). */
    var bottomTakenByGame = false; private set
    /** The top screen is showing the "Move grid to bottom" button right now. */
    var screenButtonShown = false
    private var lastTopLaunch = 0L
    private var lastBottomOpen = 0L
    private val applyBottomRun = Runnable { notifyStyle() }

    /** Our bottom screen became visible again (the app there closed, or Home was pressed down there). */
    fun onBottomShown() {
        Rest.woke()
        if (!bottomBusy) return
        bottomBusy = false
        bottomTakenByGame = false
        saveScreens()
        NowPlaying.activity()       // (you just used it: your games stay a while before Now playing covers them)
        Rest.bottomFree()
        if (zone == Zone.SCREEN) zone = Zone.GRID
        main.removeCallbacks(applyBottomRun)
        main.postDelayed(applyBottomRun, 150)
    }

    /** Our bottom screen got covered. Screen off doesn't count. */
    fun onBottomHidden(ctx: Context) {
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        if (pm != null && !pm.isInteractive) return
        if (Launch.secondaryDisplay(ctx) == null) return
        if (Rest.on) { Art.screenCovered(); return }        // only Twin's own black screen is over it
        val now = android.os.SystemClock.uptimeMillis()
        bottomBusy = true
        // Covered within a few seconds of starting a game → the game put something there (we take it back later).
        // Covered any other time → you put an app there on purpose (we leave it alone).
        bottomTakenByGame = now - lastTopLaunch < 10_000 && now - lastBottomOpen > 3_000
        saveScreens()
        Rest.bottomTaken()          // (next to a Windows game: that stays the app in front)
        if (zone != Zone.GRID) zone = Zone.GRID
        Art.screenCovered()         // (a game on the bottom screen, or its second screen there)
        // Wait a moment: quick hand-overs (our own screens swapping) shouldn't flash the layout.
        main.removeCallbacks(applyBottomRun)
        main.postDelayed(applyBottomRun, 350)
    }

    // ---------------------------------------------------------------- top screen in use

    /** A game or app is on the top screen right now (our top screen is behind it). */
    @Volatile var topBusy = false; private set
    /** The app we last put on the top screen, so tapping that same app again just brings it back up there. */
    var lastTopPkg: String? = null
    /** The emulator (or app) the game that was just opened runs in; used to measure its real play time. */
    var lastGamePkg: String? = null
    /** Setting: when the top screen is in use, a new app opens on the bottom screen instead of replacing it. */
    var appsUseFreeScreen = true; private set

    fun onTopShown() {
        topBusy = false
        saveScreens()
        NowPlaying.ended()
        Rest.topShown()
        GameMode.uncovered()
    }

    fun onTopHidden(ctx: Context) {
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        if (pm != null && !pm.isInteractive) return    // screen off doesn't count
        topBusy = true
        Rest.topHidden()
        saveScreens()
        NowPlaying.topCovered()
        GameMode.covered()          // Twin gets small: the game has the memory
    }

    fun toggleFreeScreen() {
        appsUseFreeScreen = !appsUseFreeScreen
        prefs.edit().putBoolean("freeScreen", appsUseFreeScreen).apply()
        notifyStyle()
    }

    // ---------------------------------------------------------------- Home button on the bottom screen

    private var lastTopHome = 0L
    /** The top screen came to the front / got Home. */
    fun onTopHome() { lastTopHome = android.os.SystemClock.uptimeMillis() }

    private val homeCheck = Runnable {
        // Home went to the top screen (we got it up there): nothing to fix down here.
        if (android.os.SystemClock.uptimeMillis() - lastTopHome < 1500) return@Runnable
        if (BottomActivity.shownOnDisplay != -1 || Rest.on) return@Runnable   // our bottom screen is showing: fine
        val a = MainActivity.current ?: return@Runnable
        if (a.isFinishing || a.isDestroyed || Launch.secondaryDisplay(a) == null) return@Runnable
        // Home on the bottom screen opened AYN's own screen there. Put ours back on top of it.
        reclaimBottom(a)
    }

    /** Android tells everyone when the Home button is pressed (not which screen, so we check after). */
    private val homeKeyReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.getStringExtra("reason") != "homekey") return
            main.removeCallbacks(homeCheck)
            main.postDelayed(homeCheck, 600)
        }
    }

    private fun listenForHome(ctx: Context) {
        val f = android.content.IntentFilter("android.intent.action.CLOSE_SYSTEM_DIALOGS")
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(homeKeyReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            else ctx.registerReceiver(homeKeyReceiver, f)
        } catch (_: Exception) { }
    }

    /** We are opening an app on the bottom screen on purpose ("Open on bottom screen"). */
    fun markBottomOpen() { lastBottomOpen = android.os.SystemClock.uptimeMillis() }

    /** "Move grid to bottom": our grid comes back to the bottom screen; the app there keeps running behind it. */
    fun reclaimBottom(a: android.app.Activity) {
        bottomBusy = false
        bottomTakenByGame = false
        saveScreens()
        if (zone == Zone.SCREEN) zone = Zone.GRID
        notifyStyle()
        Launch.showBottom(a)
        checkBottomSoon(a)
    }

    /** If the bottom screen still isn't ours in a moment (the system said no), show the grid up top instead. */
    fun checkBottomSoon(a: android.app.Activity) {
        main.postDelayed({
            if (a.isFinishing || a.isDestroyed || bottomBusy || Rest.on) return@postDelayed
            if (BottomActivity.shownOnDisplay != -1 || Launch.secondaryDisplay(a) == null) return@postDelayed
            val pm = a.getSystemService(android.os.PowerManager::class.java)
            if (pm != null && !pm.isInteractive) return@postDelayed
            bottomBusy = true
            bottomTakenByGame = false
            saveScreens()
            notifyStyle()
        }, 1500)
    }

    /**
     * Which screens have a game or app on them, saved as it changes: if Android stops Twin while you play, Twin starts
     * again with it (see [init]). Read only then, and only in the same start of the Thor ([boot], and the time since it).
     */
    internal fun saveScreens() {
        if (!::prefs.isInitialized) return
        prefs.edit().putBoolean("scr.topBusy", topBusy).putBoolean("scr.bottomBusy", bottomBusy)
            .putBoolean("scr.bottomByGame", bottomTakenByGame).also { Rest.save(it) }
            .putInt("scr.boot", boot).putLong("scr.at", android.os.SystemClock.elapsedRealtime()).apply()
    }

    /** How many times the Thor has started (Android counts them): this start's number, or -1 if unknown. */
    private var boot = -1
    /** (Swapped in tests.) */
    internal var bootCount: (Context) -> Int = { c ->
        try { android.provider.Settings.Global.getInt(c.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1) } catch (_: Throwable) { -1 }
    }

    // ---------------------------------------------------------------- apps

    /**
     * An app was installed, updated or removed: read the list again in a moment (Play Store updating many apps
     * sends many of these: one reload for the lot). Icons aren't made here (see AppIcons), so it's light.
     */
    fun reloadAppsSoon() {
        main.removeCallbacks(reloadRun)
        main.postDelayed(reloadRun, 600)
    }
    private val reloadRun = Runnable { reloadApps() }

    /** Android tells Twin about app changes through its shortcut watch (the older app-change message isn't needed then). */
    val watchingApps get() = shortcutWatch != null

    fun reloadApps() {
        main.removeCallbacks(reloadRun)
        if (appsLoading) { appsDirty = true; return }
        appsLoading = true
        appsDirty = false
        worker.execute {
            var read = true
            val list = try { loadApps() } catch (_: Throwable) { read = false; allApps }
            if (read && list.isNotEmpty()) AppIcons.keepOnly(list)    // icon files of apps that are gone or were updated
            val inst = try {
                @Suppress("DEPRECATION")
                appCtx.packageManager.getInstalledApplications(0).map { it.packageName }.toSet()
            } catch (_: Throwable) { installed }
            main.post {
                appsLoading = false
                allApps = list
                installed = inst
                addNewPcShortcuts()
                rebuildTabs()
                if (appsDirty) reloadApps()
            }
        }
    }

    /**
     * Every app on the device that can be opened: the ones with a normal app icon, plus apps that
     * only have a TV-style start screen (some emulators, players and tools ship like that and
     * other launchers miss them).
     */
    private fun loadApps(): List<AppEntry> {
        val pm = appCtx.packageManager
        fun query(category: String) = try {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)
        } catch (_: Throwable) { emptyList() }
        val phone = query(Intent.CATEGORY_LAUNCHER)
        val withIcon = phone.mapNotNull { it.activityInfo?.packageName }.toHashSet()
        val tvOnly = query(Intent.CATEGORY_LEANBACK_LAUNCHER).filter { it.activityInfo?.packageName !in withIcon }
        val out = ArrayList<AppEntry>(phone.size + tvOnly.size)
        val seen = HashSet<String>()
        for ((ri, tv) in phone.map { it to false } + tvOnly.map { it to true }) {
            val ai = ri.activityInfo ?: continue
            if (ai.packageName == appCtx.packageName) continue
            if (!seen.add(ai.packageName + "/" + ai.name)) continue
            val label = ri.loadLabel(pm).toString().trim().ifEmpty { ai.packageName }
            // (the icon isn't made here: only when it's shown, see AppIcons)
            // Play Store games say they are games (category "Game")
            val app = ai.applicationInfo
            @Suppress("DEPRECATION")
            val isGame = app != null && (app.category == android.content.pm.ApplicationInfo.CATEGORY_GAME ||
                (app.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME) != 0)
            out.add(AppEntry(label, ai.packageName, ai.name, null, isGame, tv, src = app?.sourceDir.orEmpty()))
        }
        out.addAll(loadShortcuts())
        out.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        return out
    }

    // ---------------------------------------------------------------- shortcuts apps pin to Twin

    private val launcherApps: android.content.pm.LauncherApps?
        get() = try { appCtx.getSystemService(android.content.pm.LauncherApps::class.java) } catch (_: Throwable) { null }

    /**
     * True when apps can pin shortcuts to Twin and Twin can open them: Android only allows that for
     * the default home app.
     */
    val canUseShortcuts: Boolean
        get() = try { launcherApps?.hasShortcutHostPermission() == true } catch (_: Throwable) { false }

    /** Whether Twin was allowed to when it read the apps the last time (null: not read yet). */
    @Volatile private var shortcutsRead: Boolean? = null

    /**
     * Twin is on a screen again: did it become your home app meanwhile, or isn't it any more? Then the Windows games
     * pinned to it come back (or go). A moment later, as Android needs one after you chose it.
     */
    fun checkShortcuts() {
        main.removeCallbacks(shortcutCheck)
        main.postDelayed(shortcutCheck, 800)
    }
    private val shortcutCheck = Runnable {
        worker.execute { if (shortcutsRead.let { it != null && it != canUseShortcuts }) main.post { reloadApps() } }
    }

    /** How many pinned shortcuts Twin has (Winlator games …). */
    val shortcutCount: Int get() = allApps.count { it.shortcut != null }

    /**
     * Shortcuts apps pinned to Twin ("Add to home screen" in Winlator …). Android keeps a separate
     * list per home app, so shortcuts pinned to another launcher before have to be added again.
     */
    private fun loadShortcuts(): List<AppEntry> {
        val la = launcherApps ?: return emptyList()
        val can = canUseShortcuts
        shortcutsRead = can
        if (!can) return emptyList()
        val q = android.content.pm.LauncherApps.ShortcutQuery()
            .setQueryFlags(android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        val found = try { la.getShortcuts(q, android.os.Process.myUserHandle()) } catch (_: Throwable) { null } ?: return emptyList()
        val dpi = appCtx.resources.displayMetrics.densityDpi
        val out = ArrayList<AppEntry>()
        for (si in found) {
            if (!si.isEnabled || si.`package` == appCtx.packageName) continue
            val label = (si.shortLabel ?: si.longLabel ?: si.id).toString().trim().ifEmpty { si.id }
            val icon = try { la.getShortcutIconDrawable(si, dpi)?.let { toBitmap(it) } } catch (_: Throwable) { null }
                ?: try { toBitmap(appCtx.packageManager.getApplicationIcon(si.`package`)) } catch (_: Throwable) { null }
            out.add(AppEntry(label, si.`package`, AppEntry.SHORTCUT + si.id, icon,
                isGame = AppEntry.isPcPackage(si.`package`), shortcut = si.id))
        }
        return out
    }

    /** Takes a shortcut off Twin (Android forgets it; the app can pin it again). */
    fun removeShortcut(app: AppEntry) {
        val id = app.shortcut ?: return
        val la = launcherApps ?: return
        try {
            val q = android.content.pm.LauncherApps.ShortcutQuery()
                .setPackage(app.pkg)
                .setQueryFlags(android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            val keep = la.getShortcuts(q, android.os.Process.myUserHandle()).orEmpty().map { it.id }.filter { it != id }
            la.pinShortcuts(app.pkg, keep, android.os.Process.myUserHandle())
        } catch (_: Throwable) { }
        gameApps.remove(app.key); saveList("gameApps", gameApps)
        reloadApps()
    }

    /** A shortcut that was just pinned goes straight into the game list (it shows once the apps reload). */
    fun addGameAppKey(key: String) {
        seenShortcuts.add(key); saveList("seenShortcuts", seenShortcuts)
        if (gameApps.add(key)) saveList("gameApps", gameApps)
    }

    /** Windows-game shortcuts Twin has seen (each joins the games once; "Remove from game list" then sticks). */
    private val seenShortcuts = LinkedHashSet<String>()

    /** Winlator & co. shortcuts that are new to Twin join the game list by themselves. */
    private fun addNewPcShortcuts() {
        val fresh = allApps.filter { it.isPc && it.key !in seenShortcuts }
        if (fresh.isEmpty()) return
        fresh.forEach { seenShortcuts.add(it.key); gameApps.add(it.key) }
        saveList("seenShortcuts", seenShortcuts)
        saveList("gameApps", gameApps)
    }

    /** The line under an app game's name: "Windows game · Winlator" or "Android game". */
    fun appGameText(g: Game): String {
        if (g.system != Game.PC) return "Android game"
        val pkg = g.appKey.substringBefore('/')
        val via = allApps.firstOrNull { it.pkg == pkg && it.shortcut == null }?.label
        return if (via != null) "Windows game · $via" else "Windows game"
    }

    /** The same line for a folder with only app games: "Windows games · Winlator" or "Android games". */
    fun appGamesText(f: FolderItem): String {
        if (f.sys.id != Game.PC) return "Android games"
        val one = f.games.mapTo(HashSet()) { appGameText(it.game) }.singleOrNull() ?: return "Windows games"
        return one.replaceFirst("game", "games")
    }

    /** The shortcut behind an app game or an app tile, or null for a normal app. */
    fun isShortcut(app: AppEntry) = app.shortcut != null

    private var shortcutWatch: android.content.pm.LauncherApps.Callback? = null

    /** Apps pinning, changing or removing shortcuts → reload (and installs / removals as before). */
    private fun watchShortcuts() {
        val la = launcherApps ?: return
        val cb = object : android.content.pm.LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String?, user: android.os.UserHandle?) = reloadAppsSoon()
            override fun onPackageAdded(packageName: String?, user: android.os.UserHandle?) = reloadAppsSoon()
            override fun onPackageChanged(packageName: String?, user: android.os.UserHandle?) = reloadAppsSoon()
            override fun onPackagesAvailable(packageNames: Array<out String>?, user: android.os.UserHandle?, replacing: Boolean) = reloadAppsSoon()
            override fun onPackagesUnavailable(packageNames: Array<out String>?, user: android.os.UserHandle?, replacing: Boolean) = reloadAppsSoon()
            // Apps change their own (dynamic) shortcuts often: only pinned ones show in Twin
            override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<android.content.pm.ShortcutInfo>, user: android.os.UserHandle) {
                if (shortcuts.any { it.isPinned } || allApps.any { it.shortcut != null && it.pkg == packageName }) reloadAppsSoon()
            }
        }
        try { la.registerCallback(cb, main); shortcutWatch = cb } catch (_: Throwable) { }
    }

    private fun toBitmap(d: Drawable): Bitmap = AppIcons.render(d)

    // ---------------------------------------------------------------- games

    /** Returns true when file access was just granted (caller may want to rescan). */
    fun refreshAccess(): Boolean {
        val before = hasFileAccess
        hasFileAccess = Library.hasAccess()
        if (before != hasFileAccess) { scanFresh = false; notifyItems() }
        return hasFileAccess && !before
    }

    /**
     * Look through the game folders again. [manual] = you asked for it (Rescan button, adding / removing a
     * folder): both screens refresh right away and when it ends. Automatic scans (coming back to the home
     * screen, every 10 minutes) stay quiet and only redraw if the games really changed.
     */
    fun rescan(manual: Boolean = false) {
        if (scanning) { if (manual) scanAgain = true; return }
        scanAgain = false
        refreshAccess()
        if (!manual && scanFresh && !romsDirty && System.currentTimeMillis() - lastScan < RESCAN_MAX_AGE) return   // nothing changed
        scanning = true
        val seq = changeSeq
        if (manual) { Art.refreshChoices(); notifyItems() }
        val custom = folders.map { (p, sys) -> File(p) to Systems.byId[sys] }
        worker.execute {
          try {
            if (!cacheLoaded) {
                cacheLoaded = true
                val cached = Library.loadCache(appCtx)
                val cachedSig = listSig(cached)
                if (cached.isNotEmpty()) main.post { if (romGames.isEmpty()) { romGames = cached; romSig = cachedSig; rebuildTabs() } }
            }
            val access = Library.hasAccess()
            Library.volumes(appCtx)   // storage list for pictures; folders are never searched by themselves
            // Only the folders you added in Settings → Games & folders (nothing is found automatically)
            val auto = emptyList<File>()
            val roots = custom.distinctBy { runCatching { it.first.canonicalPath }.getOrDefault(it.first.path) }
            // After a restart the storage (SD card, sometimes even internal) may not be ready yet:
            // folders then look empty. Never let that wipe the games or the saved list.
            val unreadable = roots.filter { runCatching { it.first.listFiles() == null }.getOrDefault(true) }
            val scanned = if (access) Library.scan(roots) else null
            val found = if (scanned != null && unreadable.isNotEmpty()) {
                val prefixes = unreadable.map { RomAccess.norm(it.first.absolutePath).trimEnd('/') + "/" }
                val kept = Library.loadCache(appCtx).filter { g -> prefixes.any { RomAccess.norm(g.path).startsWith(it) } }
                (scanned + kept).distinctBy { it.path }.sortedBy { it.title.lowercase() }
            } else scanned
            val notReady = !access || unreadable.isNotEmpty()
            val watchDirs = if (notReady) null else RomWatcher.dirsOf(roots.map { it.first })
            // `found` already holds the saved games of any folder that wasn't readable, so it is safe to save:
            // before, one missing SD-card folder kept the saved list from ever being updated.
            // (not rewritten when it is the same list as the last one saved)
            if (found != null) {
                val sig = found.fold(found.size) { h, g -> 31 * h + (g.path + "\t" + g.system + "\t" + g.title).hashCode() }
                if (sig != savedSig && Library.saveCache(appCtx, found)) savedSig = sig
            }
            val foundSig = found?.let { listSig(it) }      // compared on the screen's thread below: just two numbers
            main.post {
                scanning = false
                if (notReady && scanRetries < 8) {
                    scanRetries++
                    main.postDelayed({ rescan() }, 4000L)   // storage not mounted yet: try again soon
                } else {
                    scanRetries = 0
                    lastScan = System.currentTimeMillis()
                }
                scanFresh = !notReady && watchDirs != null && seq == changeSeq
                lastScanOk = !notReady && found != null
                autoRoots = auto.map { it.path }
                watchDirs?.let { d -> RomWatcher.start(d) { romsChanged() } }
                // Only drop the picture cache when the game list really changed: clearing it on every
                // rescan made all tiles reload and flash.
                // (order doesn't matter: the saved list and a fresh scan can sort equal titles differently)
                val changed = found != null && foundSig != romSig
                if (found != null && foundSig != null) { romGames = found; romSig = foundSig }
                if (changed) Art.forgetMissing()     // (new games may have pictures; the ones in memory stay: no blink)
                if (changed || manual || tabs.isEmpty()) rebuildTabs()
                // Optional: find covers for new games automatically.
                // (only when the games changed, you asked for a rescan, or it hasn't run yet this time)
                if (Sgdb.autoScrape && Sgdb.hasKey && !Sgdb.Auto.running && Art.folderReady && (changed || manual || !autoChecked)) {
                    autoChecked = true
                    Sgdb.Auto.start(games)
                }
                // Files changed while this scan was running: look once more (or when you're back at the home screen).
                if (scanAgain) rescan(true)
                else if (seq != changeSeq && !notReady) {
                    if (homeVisible) { romsDirty = false; rescan() } else romsDirty = true
                }
            }
          } catch (_: Throwable) {
            main.post { scanning = false; if (scanAgain) rescan(true) }      // never leave "scanning" stuck on: later scans would be skipped
          }
        }
    }

    /** Set (or add) a folder and what's in it: a system id, or "auto". */
    fun setFolder(path: String, system: String) {
        folders[path] = system
        saveFolders()
        choosingFor = null
        notifyStyle()
        rescan(true)
    }

    fun removeFolder(path: String) {
        if (folders.remove(path) != null) {
            saveFolders()
            rescan(true)
        }
    }

    fun chooseSystemFor(path: String?) {
        choosingFor = path
        if (path != null) optionsOpen = true
        notifyStyle()
    }

    private fun saveFolders() {
        saveList("roots2", folders.map { (p, s) -> "$p\t$s" })
        saveList("roots", emptyList())      // (the list from version 0.2 is not needed any more)
    }

    fun cycleSort() = setSort((sortMode + 1) % 3)

    /** A–Z ([SORT_NAME]), by system, or your own order. */
    fun setSort(mode: Int) {
        if (mode !in 0..2 || mode == sortMode) return
        sortMode = mode
        if (sortMode == SORT_CUSTOM && customOrder.isEmpty()) {
            // Start "My order" from what you see now.
            tabs.firstOrNull { it.id == Tab.ALL }?.items?.mapTo(customOrder) { it.key }
            saveList("order", customOrder)
        }
        prefs.edit().putInt("sort", sortMode).apply()
        rebuildTabs()
    }

    val sortName: String get() = when (sortMode) { SORT_SYSTEM -> "System"; SORT_CUSTOM -> "My order"; else -> "A–Z" }

    /** Writes a list (your order, hidden items, groups, recent, dock …) to the database, in its order. */
    private fun saveList(k: String, v: Collection<String>) = Db.saveList(k, v.toList())

    /** The lists older versions kept as long text in SharedPreferences. */
    private val LIST_NAMES = listOf(
        "recent", "roots2", "roots", "order", "appOrder", "hidden", "hiddenApps", "groups", "gameApps", "seenShortcuts", "dock",
    )

    /** Moves those lists into the database once; the old copies are removed only after that worked. */
    private fun moveListsToDb() {
        try {
            val old = HashMap<String, List<String>>()
            for (k in LIST_NAMES) {
                if (prefs.contains(k)) old[k] = (prefs.getString(k, "") ?: "").split(SEP).filter { it.isNotEmpty() }
            }
            if (old.isEmpty()) return
            Db.importLists(old)                    // if this fails, the old data stays where it was
            val e = prefs.edit()
            for (k in old.keys) e.remove(k)
            e.apply()
        } catch (_: Throwable) { }
    }

    // ---------------------------------------------------------------- emulators

    fun isInstalled(pkg: String) = pkg in installed

    fun installedEmus(sys: GameSystem): List<Emu> =
        (sys.emus.filter { isInstalled(it.pkg) } + azaharForks(sys) + listOfNotNull(customEmu(sys))).distinctBy { it.id }

    /**
     * 3DS: apps made from Azahar's code (Azahar RF and other forks) keep its insides, so they open games the same way.
     * Found by their start screen; shown with their own name. (Worked out again only when the app list changes.)
     */
    private fun azaharForks(sys: GameSystem): List<Emu> {
        if (sys.id != "3ds") return emptyList()
        val apps = allApps
        if (apps !== forksOf) {
            val known = sys.emus.mapTo(HashSet()) { it.pkg }
            forks = apps.filter { it.shortcut == null && it.pkg !in known && it.cls.startsWith(AZAHAR_CODE) }
                .distinctBy { it.pkg }
                .map { azaharEmu(it.label, it.pkg) }
            forksOf = apps
        }
        return forks.filter { isInstalled(it.pkg) }
    }
    private const val AZAHAR_CODE = "org.citra.citra_emu."
    private var forksOf: List<AppEntry>? = null
    private var forks: List<Emu> = emptyList()
    private fun azaharEmu(name: String, pkg: String) =
        Emu(name, pkg, AZAHAR_CODE + "activities.EmulationActivity", Intent.ACTION_VIEW, Rom.PROVIDER)

    /**
     * Games with their own emulator (Y → Emulator on that game): the game's path → the emulator's id, or for an app
     * you picked yourself [OWN_APP] + "package|screen|name". Every other game opens with its system's emulator.
     */
    private val gameEmus = LinkedHashMap<String, String>()
    private const val OWN_APP = "app:"

    /** The emulator this game alone opens with (if it has one and it's still installed). */
    fun ownEmu(g: Game, sys: GameSystem): Emu? {
        val v = gameEmus[g.path] ?: return null
        if (v.startsWith(OWN_APP)) {
            val parts = v.removePrefix(OWN_APP).split('|')
            val pkg = parts.getOrNull(0)?.takeIf { it.isNotEmpty() && isInstalled(it) } ?: return null
            return Emu(parts.getOrNull(2)?.takeIf { it.isNotEmpty() } ?: pkg, pkg, parts.getOrNull(1) ?: "",
                Intent.ACTION_VIEW, Rom.PROVIDER, custom = true)
        }
        return installedEmus(sys).firstOrNull { it.id == v }
    }

    /** The emulator a game opens with: its own, else its system's. */
    fun emuFor(g: Game, sys: GameSystem): Emu? = ownEmu(g, sys) ?: emuFor(sys)

    /** Y → Emulator on one game: only that game opens with [emu] (null: with its system's again). */
    fun setGameEmu(g: Game, emu: Emu?) {
        val v = emu?.let { e ->
            if (e.custom) OWN_APP + listOf(e.pkg, e.activity, e.name).joinToString("|") { it.replace(Regex("[\t\r\n|]"), " ") }
            else e.id
        }
        val changed = if (v == null) gameEmus.remove(g.path) != null else gameEmus.put(g.path, v) != v
        if (!changed) return
        saveList("gameEmus", gameEmus.map { (path, e) -> path + "\t" + e })
        notifySelection()
        notifyStyle()
    }

    /** "Other app…" on one game: that app opens only this game. */
    fun setGameCustomEmu(g: Game, app: AppEntry) =
        setGameEmu(g, Emu(app.label, app.pkg, app.cls, Intent.ACTION_VIEW, Rom.PROVIDER, custom = true))

    /** "Other app…": any installed app you picked as this system's emulator. */
    fun customEmu(sys: GameSystem): Emu? {
        val v = prefs.getString("custom_emu_" + sys.id, null) ?: return null
        val parts = v.split('|')
        val pkg = parts.getOrNull(0) ?: return null
        if (!isInstalled(pkg)) return null
        return Emu(parts.getOrNull(2) ?: pkg, pkg, parts.getOrNull(1) ?: "", Intent.ACTION_VIEW, Rom.PROVIDER, custom = true)
    }

    fun setCustomEmu(sys: GameSystem, app: AppEntry) {
        prefs.edit().putString("custom_emu_" + sys.id, "${app.pkg}|${app.cls}|${app.label}").apply()
        customEmu(sys)?.let { setEmu(sys, it) }
    }

    fun emuFor(sys: GameSystem): Emu? {
        val list = installedEmus(sys)
        val pref = prefs.getString("emu_" + sys.id, null)
        return list.firstOrNull { it.id == pref } ?: list.firstOrNull()
    }

    fun setEmu(sys: GameSystem, emu: Emu) {
        prefs.edit().putString("emu_" + sys.id, emu.id).apply()
        notifySelection()
        notifyStyle()
    }

    fun cycleEmu(sys: GameSystem) {
        val list = installedEmus(sys)
        if (list.size < 2) return
        val cur = list.indexOf(emuFor(sys))
        val next = list[(cur + 1) % list.size]
        prefs.edit().putString("emu_" + sys.id, next.id).apply()
        notifySelection()
    }

    // ---------------------------------------------------------------- tabs

    /** After a start: false until the games from your folders are in too (apps come first). Until then what was saved counts. */
    private var placesBack = false

    private fun rebuildTabs() {
        val keepTab = (if (!placesBack && tab?.isApps != true && openFolder == null) lastGameTab else null) ?: tabs.getOrNull(tabIndex)?.id ?: lastGameTab
        val oldKeys = (tabs + folderTabs.values).associate { t -> t.id to t.items.getOrNull(selectedByTab[t.id] ?: 0)?.key }
        val byKey = HashMap<String, Item>()
        // Every app stays reachable from the dock and Favorites; ••• shows the ones you didn't hide.
        val appItems = ordered(allApps.map { AppItem(it) }, appOrder).onEach { byKey[it.key] = it }
            .filter { it.app.key !in hiddenApps }
        // Android apps you added as games join the ROMs (sorted together by name).
        val byAppKey = allApps.associateBy { it.key }
        val appGames = gameApps.mapNotNull { k ->
            byAppKey[k]?.let { Game(Game.APP_PREFIX + k, if (it.isPc) Game.PC else Game.ANDROID, it.label) }
        }
        // Games you renamed show (and sort by) your name; the file's name stays in fileTitle (their pictures use it)
        games = (romGames + appGames).let { all ->
            if (names.isEmpty()) all else all.map { g -> names[g.path]?.let { Game(g.path, g.system, it, g.fileTitle) } ?: g }
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        gameByKey = games.associateBy { it.key }
        val gameItems = games.filter { it.key !in hidden }.map { GameItem(it) }.onEach { byKey[it.key] = it }
        if (!dockReady && allApps.isNotEmpty()) fillDefaultDock()

        val sorted = when (sortMode) {
            SORT_SYSTEM -> gameItems.sortedBy { Systems.order[it.game.system] ?: 999 }
            SORT_CUSTOM -> ordered(gameItems, customOrder)
            else -> gameItems
        }
        // System folders: those games leave "All games" and sit in one folder tile instead.
        val folderItems = sorted.filter { it.game.system in grouped }
            .groupBy { it.game.system }
            .mapNotNull { (id, items) -> Systems.byId[id]?.let { FolderItem(it, items) } }
            .sortedBy { Systems.order[it.sys.id] ?: 999 }
            .onEach { byKey[it.key] = it }
        val loose = sorted.filter { it.game.system !in grouped }
        fun sysOf(i: Item) = when (i) { is FolderItem -> i.sys.id; is GameItem -> i.game.system; else -> "" }
        val allItems: List<Item> = when (sortMode) {
            SORT_SYSTEM -> (folderItems + loose).sortedBy { Systems.order[sysOf(it)] ?: 999 }
            SORT_CUSTOM -> {
                val o = ordered(folderItems + loose, customOrder)
                val known = customOrder.toHashSet()
                val fresh = o.filter { it is FolderItem && it.key !in known }   // new folders start at the front
                fresh + o.filter { it !in fresh }
            }
            else -> folderItems + loose        // A–Z: folders first, then games
        }
        folderTabs = folderItems.associate { f -> f.sys.id to Tab(Tab.FOLDER + f.sys.id, f.sys.name, f.sys.short, f.sys.color, f.games) }
        if (openFolder != null && openFolder !in folderTabs) openFolder = null

        val list = ArrayList<Tab>()
        list.add(Tab(Tab.ALL, "All games", "All", 0xFF90A4AE.toInt(), allItems))
        // Favorites: only when it's switched on in Settings and has something in it
        val favItems = favorites.mapNotNull { byKey[it] }
        if (showFavs && favItems.isNotEmpty()) list.add(Tab(Tab.FAVS, "Favorites", "Favorites", 0, favItems))
        list.add(Tab(Tab.APPS, "All apps", "•••", 0xFF90A4AE.toInt(), appItems))

        val newSel = HashMap<String, Int>()
        for (t in list + folderTabs.values) {
            fun at(k: String?) = if (k != null) t.items.indexOfFirst { it.key == k } else -1
            val saved = pendingSel["sel_" + t.id] ?: prefs.getString("sel_" + t.id, null)   // after a restart: the game you were on
            var idx = at(if (placesBack) oldKeys[t.id] ?: saved else saved)
            if (idx < 0 && !placesBack) idx = at(oldKeys[t.id])
            newSel[t.id] = if (idx >= 0) idx else (selectedByTab[t.id] ?: 0).coerceIn(0, max(0, t.items.size - 1))
        }
        selectedByTab.clear()
        selectedByTab.putAll(newSel)
        tabs = list
        val i = list.indexOfFirst { it.id == keepTab }
        tabIndex = if (i >= 0) i else 0
        if (romGames.isNotEmpty() || lastScan > 0L) placesBack = true
        notifyItems()
    }

    /** L / R: move between game tabs. "All apps" is only reached with X or the ••• button. */
    fun switchTab(dir: Int): Boolean {
        val gameTabs = tabs.indices.filter { !tabs[it].isApps }
        if (gameTabs.isEmpty()) return false
        val pos = gameTabs.indexOf(tabIndex)
        val next = if (pos < 0) gameTabs.first() else gameTabs.getOrNull(pos + dir) ?: return false
        return setTab(next)
    }

    fun setTab(i: Int): Boolean {
        if (i !in tabs.indices || (i == tabIndex && openFolder == null)) return false
        FreeGrid.stopEditing()
        openFolder = null          // changing filters closes an open system folder
        moving = false
        tabIndex = i
        val t = tabs[i]
        if (!t.isApps) {
            lastGameTab = t.id
            prefs.edit().putString("tab", t.id).apply()
        }
        notifyItems()
        return true
    }

    fun openApps() = setTab(tabs.indexOfFirst { it.isApps })

    // ---------------------------------------------------------------- system folders

    fun isGrouped(systemId: String) = systemId in grouped

    /** Put all games of a system in one folder tile on "All games" (or take them out again; [game]: the one you're at). */
    fun setGrouped(systemId: String, on: Boolean, game: Game? = null) {
        if (on == (systemId in grouped)) return
        val atFolder = openFolder == systemId || selectedItem()?.key == "folder:$systemId"
        if (on) grouped.add(systemId) else grouped.remove(systemId)
        saveList("groups", grouped)
        if (!on && openFolder == systemId) openFolder = null
        rebuildTabs()
        if (on && openFolder == null) selectInAll("folder:$systemId")   // the new folder is selected
        if (!on && atFolder) {          // the folder is gone: its game (or its first one) is
            val key = game?.key ?: tabs.firstOrNull { it.id == Tab.ALL }?.items?.firstOrNull { (it as? GameItem)?.game?.system == systemId }?.key
            if (key != null) selectInAll(key)
        }
    }

    private fun selectInAll(key: String) {
        val all = tabs.firstOrNull { it.id == Tab.ALL } ?: return
        val idx = all.items.indexOfFirst { it.key == key }
        if (idx >= 0 && tab?.id == Tab.ALL) { selectedByTab[Tab.ALL] = idx; tab?.let { saveSelected(it, idx) }; notifySelection() }
    }

    /** Open a system folder: the grid shows only its games. */
    fun openFolder(systemId: String) {
        if (systemId !in folderTabs) return
        FreeGrid.stopEditing()
        openFolder = systemId
        moving = false
        notifyItems()
    }

    /** B / ‹ in a folder: back to "All games", with the folder tile selected. */
    fun closeFolder(): Boolean {
        val id = openFolder ?: return false
        FreeGrid.stopEditing()
        openFolder = null
        moving = false
        val all = tabs.firstOrNull { it.id == Tab.ALL }
        val idx = all?.items?.indexOfFirst { it.key == "folder:$id" } ?: -1
        if (idx >= 0) selectedByTab[Tab.ALL] = idx
        notifyItems()
        return true
    }

    /** Systems you have games for (for Settings → System folders). */
    fun systemsWithGames(): List<GameSystem> =
        games.map { it.system }.distinct().mapNotNull { Systems.byId[it] }.sortedBy { Systems.order[it.id] ?: 999 }

    fun gameCount(systemId: String) = games.count { it.system == systemId }

    fun closeApps(): Boolean {
        val i = tabs.indexOfFirst { it.id == lastGameTab }
        return setTab(if (i >= 0) i else 0)
    }

    /** Leave ••• Apps and show your games again (after opening an app, or pressing Home). */
    fun backToGames() {
        if (tab?.isApps == true && !moving) closeApps()
    }

    /** After an app opens: switch back to the games a moment later, behind the app. */
    fun backToGamesSoon() {
        main.postDelayed({ backToGames() }, 600)
    }

    /** D-pad: move by columns (dx) or rows (dy) in the visible grid. */
    fun moveBy(dx: Int, dy: Int): Boolean {
        if (FreeGrid.active()) return FreeGrid.nav(dx, dy)     // Free style: by where the tiles really are
        val n = visible.size
        if (n == 0) return false
        val rows = gridRows.coerceAtLeast(1)
        val cols = (n + rows - 1) / rows
        var i = selected
        if (dy != 0) {
            // (a list of files: down from the last line goes on to the next page, up from the first one back)
            val nr = i % rows + dy
            if ((!gridList && nr !in 0 until rows) || i + dy !in 0 until n) return false
            i += dy
        }
        if (dx != 0) {
            i += dx * rows
            if (i >= n) {
                if (selected / rows < cols - 1) i = n - 1 else return false
            }
            if (i < 0) return false
        }
        return select(i)
    }

    fun select(i: Int): Boolean {
        if (zone != Zone.GRID) { zone = Zone.GRID; notifyStyle() }
        if (FreeGrid.clearWidgetSelection()) {
            // From a widget back to a tile: always tell the screens (the index may be the same as before)
            val t = tab ?: return false
            if (t.items.isEmpty()) return false
            val n = i.coerceIn(0, t.items.size - 1)
            selectedByTab[t.id] = n
            saveSelected(t, n)
            notifySelection()
            return true
        }
        val t = tab ?: return false
        if (t.items.isEmpty()) return false
        val n = i.coerceIn(0, t.items.size - 1)
        if (n == selected) return false
        selectedByTab[t.id] = n
        saveSelected(t, n)
        notifySelection()
        return true
    }

    /** Remember which game you were on in this tab, so it is selected again after a restart. */
    private fun saveSelected(t: Tab, i: Int) {
        val k = t.items.getOrNull(i)?.key ?: return
        // Not on every D-pad step (each save rewrites the whole settings file): once you've stopped for a moment
        pendingSel["sel_" + t.id] = k
        main.removeCallbacks(flushSel)
        main.postDelayed(flushSel, 1500)
    }

    /** Saves now what's waiting a moment to be saved (where you are in each tab, a moved tile's order). */
    fun saveNow() {
        main.removeCallbacks(flushSel)
        flushSel.run()
        saveMovedOrder()
    }

    private val pendingSel = HashMap<String, String>()
    private val flushSel = Runnable {
        if (pendingSel.isEmpty()) return@Runnable
        val e = prefs.edit()
        for ((k, v) in pendingSel) e.putString(k, v)
        pendingSel.clear()
        e.apply()
    }

    /** Sort [items] by their place in [order]; items not in it go last (keeping their order). */
    private fun <T : Item> ordered(items: List<T>, order: List<String>): List<T> {
        if (order.isEmpty()) return items
        val idx = HashMap<String, Int>(order.size * 2)
        order.forEachIndexed { i, k -> idx[k] = i }
        return items.sortedBy { idx[it.key] ?: Int.MAX_VALUE }
    }

    // ---------------------------------------------------------------- moving tiles

    /** Tiles can be moved in All games, Favorites, All apps and system folders. */
    fun canMove(): Boolean = tab?.let { it.id == Tab.ALL || it.id == Tab.FAVS || it.id == Tab.APPS || it.isFolder } == true

    /**
     * Move the tile at [from] to [to] in the current page, and remember the new order. [save] false (carrying it
     * with the D-pad): the order is saved once you put it down (or stop for a moment), not on every step.
     */
    fun moveItem(from: Int, to: Int, save: Boolean = true) {
        val t = tab ?: return
        if (!canMove()) return
        val keys = t.items.map { it.key }.toMutableList()
        if (from !in keys.indices) return
        val dest = to.coerceIn(0, keys.size - 1)
        if (dest == from) return
        keys.add(dest, keys.removeAt(from))
        val shown = keys.toHashSet()
        fun merge(target: MutableCollection<String>) {
            val rest = target.filter { it !in shown }
            target.clear()
            target.addAll(keys)
            target.addAll(rest)
        }
        when (t.id) {
            Tab.ALL -> {
                merge(customOrder)
                unsaved += "order"
                if (sortMode != SORT_CUSTOM) {
                    sortMode = SORT_CUSTOM
                    prefs.edit().putInt("sort", sortMode).apply()
                }
            }
            Tab.FAVS -> { merge(favorites); unsaved += "favs" }
            Tab.APPS -> { merge(appOrder); unsaved += "appOrder" }
            else -> if (t.isFolder) {
                // Inside a system folder: your own order, like on "All games" (the rest starts from what you see now)
                if (sortMode != SORT_CUSTOM && customOrder.isEmpty()) tabs.firstOrNull { it.id == Tab.ALL }?.items?.mapTo(customOrder) { it.key }
                merge(customOrder)
                unsaved += "order"
                if (sortMode != SORT_CUSTOM) {
                    sortMode = SORT_CUSTOM
                    prefs.edit().putInt("sort", sortMode).apply()
                }
            }
        }
        // The moved tile stays selected: rebuildTabs follows it to its new place.
        selectedByTab[t.id] = from
        rebuildTabs()
        main.removeCallbacks(saveOrderRun)
        if (save) saveMovedOrder() else main.postDelayed(saveOrderRun, 1500)
    }

    /** Orders changed by moving tiles and not saved yet ("order", "favs", "appOrder"). */
    private val unsaved = HashSet<String>()
    private val saveOrderRun = Runnable { saveMovedOrder() }

    private fun saveMovedOrder() {
        main.removeCallbacks(saveOrderRun)
        if (unsaved.isEmpty()) return
        if ("order" in unsaved) saveList("order", customOrder)
        if ("favs" in unsaved) saveFavorites()
        if ("appOrder" in unsaved) saveList("appOrder", appOrder)
        unsaved.clear()
    }

    fun startMoving() {
        if (FreeGrid.on && FreeGrid.active()) { FreeGrid.startEditing(carry = true); return }   // Free style: Edit, carrying the tile
        if (!canMove() || visible.isEmpty()) return
        if (FreeGrid.flowStartMove()) return        // widgets or bigger tiles in the list: carried like in Edit
        moving = true
        notifyStyle()
        notifySelection()
    }

    fun stopMoving() {
        if (!moving) return
        moving = false
        notifyStyle()
        notifySelection()
    }

    /** D-pad while moving: carry the selected tile one step. */
    fun moveSelectedBy(dx: Int, dy: Int): Boolean {
        val n = visible.size
        if (n == 0) return false
        val rows = gridRows.coerceAtLeast(1)
        val from = selected
        var to = from + dy + dx * rows
        if (dy != 0 && !gridList && (from % rows + dy) !in 0 until rows) return false
        // In the first / last column there's nothing further that way (it doesn't jump to the first / last place)
        if (!gridList && (dx < 0 && from < rows || dx > 0 && from / rows == (n - 1) / rows)) return false
        to = to.coerceIn(0, n - 1)
        if (to == from) return false
        moveItem(from, to, save = false)
        return true
    }

    // ---------------------------------------------------------------- dock

    fun dockApps(): List<AppEntry> {
        val byKey = allApps.associateBy { "app:" + it.key }
        return dock.mapNotNull { byKey[it] }
    }

    fun isDocked(app: AppEntry) = ("app:" + app.key) in dock

    /** Returns false if the dock is full. */
    fun toggleDock(app: AppEntry): Boolean {
        val k = "app:" + app.key
        if (!dock.remove(k)) {
            if (dockApps().size >= MAX_DOCK) return false
            dock.add(k)
        }
        saveList("dock", dock)
        notifyStyle()
        return true
    }

    fun moveDock(from: Int, to: Int) {
        val shown = dockApps().map { "app:" + it.key }.toMutableList()
        if (from !in shown.indices) return
        shown.add(to.coerceIn(0, shown.size - 1), shown.removeAt(from))
        val rest = dock.filter { it !in shown }
        dock.clear()
        dock.addAll(shown)
        dock.addAll(rest)
        saveList("dock", dock)
        notifyStyle()
    }

    /** First start: put Settings, Play Store and a browser in the dock if you have them. */
    private fun fillDefaultDock() {
        dockReady = true
        val wanted = listOf("com.android.settings", "com.android.vending", "com.android.chrome", "org.mozilla.firefox", "com.google.android.youtube")
        for (pkg in wanted) {
            if (dock.size >= 4) break
            allApps.firstOrNull { it.pkg == pkg && it.shortcut == null }?.let { dock.add("app:" + it.key) }
        }
        saveList("dock", dock)
    }

    // ---------------------------------------------------------------- Android apps as games

    fun appFor(g: Game): AppEntry? = if (g.isApp) allApps.firstOrNull { it.key == g.appKey } else null

    fun isGameApp(app: AppEntry) = app.key in gameApps

    fun addGameApp(app: AppEntry) {
        if (gameApps.add(app.key)) { saveList("gameApps", gameApps); rebuildTabs() }
    }

    fun removeGameApp(key: String) {
        if (gameApps.remove(key)) { saveList("gameApps", gameApps); rebuildTabs() }
    }

    /** Play Store games (category "Game") that aren't in the game list yet. Not emulators: many call themselves a game. */
    fun detectedGameApps(): List<AppEntry> = allApps.filter {
        it.isGame && it.shortcut == null && it.key !in gameApps && it.pkg !in Systems.emuPkgs && !PcApps.named(it.pkg, it.label)
    }

    fun addDetectedGameApps(): Int {
        val found = detectedGameApps()
        found.forEach { gameApps.add(it.key) }
        if (found.isNotEmpty()) { saveList("gameApps", gameApps); rebuildTabs() }
        return found.size
    }

    // ---------------------------------------------------------------- apps shown in •••

    fun isAppShown(app: AppEntry) = app.key !in hiddenApps
    /** Hidden apps that are still installed. */
    val hiddenAppCount: Int get() = allApps.count { it.key in hiddenApps }

    fun setAppShown(app: AppEntry, show: Boolean) {
        val changed = if (show) hiddenApps.remove(app.key) else hiddenApps.add(app.key)
        if (changed) { saveList("hiddenApps", hiddenApps); rebuildTabs() }
    }

    /** Show every app again ([show] = true), or hide them all so you can pick the few you want. */
    fun setAllAppsShown(show: Boolean) {
        if (show) hiddenApps.clear() else allApps.forEach { hiddenApps.add(it.key) }
        saveList("hiddenApps", hiddenApps)
        rebuildTabs()
    }

    // ---------------------------------------------------------------- hidden games

    /** Hidden games that are still in your folders. */
    val hiddenCount: Int get() = games.count { it.key in hidden }

    /** Your hidden games, A–Z (Settings → Games & folders → Hidden games). */
    fun hiddenGames(): List<Game> = games.filter { it.key in hidden }.sortedBy { it.title.lowercase() }

    fun isHidden(g: Game) = g.key in hidden

    /** Show one hidden game again (or hide it again from the same list). */
    fun setHidden(g: Game, hide: Boolean) {
        val changed = if (hide) hidden.add(g.key) else hidden.remove(g.key)
        if (changed) { saveList("hidden", hidden); rebuildTabs() }
    }

    fun hide(item: GameItem) {
        hidden.add(item.key)
        saveList("hidden", hidden)
        rebuildTabs()
    }

    /** True if you gave [g] your own name. */
    fun isRenamed(g: Game) = names.containsKey(g.path)

    /**
     * Shows [g] as [name] everywhere in Twin (the file isn't touched). Empty, or the file's own name: back to that.
     * What SteamGridDB found (or didn't) under the old name is forgotten, so the next search uses the new one.
     */
    fun setGameName(g: Game, name: String) {
        val n = name.replace(Regex("""[\t\r\n]+"""), " ").trim().take(MAX_NAME)
        val changed = if (n.isEmpty() || n == g.fileTitle) names.remove(g.path) != null else names.put(g.path, n) != n
        if (!changed) return
        namesRev++
        saveList("names", names.map { (path, v) -> path + "\t" + v })
        Sgdb.forgetSearch(g)
        rebuildTabs()
    }

    fun unhideAll() {
        hidden.clear()
        saveList("hidden", hidden)
        rebuildTabs()
    }

    // ---------------------------------------------------------------- favorites / recent

    fun isFavorite(item: Item) = item.key in favorites

    fun toggleFavorite(item: Item) {
        if (item is FolderItem) return         // folders aren't favorites; the games inside can be
        if (!favorites.remove(item.key)) favorites.add(item.key)
        saveFavorites()
        rebuildTabs()
    }

    fun favoriteItems(): List<Item> = favorites.mapNotNull { k -> tabs.firstOrNull { it.id == Tab.ALL }?.items?.firstOrNull { it.key == k } }

    fun recordPlayed(item: Item) {
        // Play time clock starts (games only; it stops when the launcher's top screen is back)
        if (item is GameItem) PlayTime.start(item.key, topAlreadyCovered = topBusy, pkg = lastGamePkg.orEmpty())
        recent.remove(item.key)
        recent.add(0, item.key)
        while (recent.size > MAX_RECENT) recent.removeAt(recent.size - 1)
        saveList("recent", recent)
        // Only the Last played widget shows it (it reads [recent]): draw it again later, after the game has opened.
        // (No rebuilding and sorting every list while the emulator is loading.)
        main.postDelayed({ refreshUi() }, 800)
    }

    // ---------------------------------------------------------------- look & options

    fun setOptions(open: Boolean) {
        if (open == optionsOpen) return
        if (open) FreeGrid.stopEditing()
        optionsOpen = open
        if (!open) { choosingFor = null; previewTop = null }
        if (open) quickScan()
        notifyStyle()
    }

    /** Settings → Look & sound → Top screen: pick a style from the list. */
    fun setTopStyle(t: TopStyle) {
        val hadPreview = previewTop != null
        previewTop = null
        if (t == topStyle) { if (hadPreview) notifyStyle(); return }
        topStyle = t
        prefs.edit().putString("topStyle", topStyle.name).apply()
        notifyStyle()
    }

    /** Theme: Style's own → Light → Dark → OLED → … */
    fun nextTheme() = setTheme(Theme.entries[(theme.ordinal + 1) % Theme.entries.size])

    fun setTheme(t: Theme) {
        if (t == theme) return
        theme = t
        prefs.edit().putString("theme", theme.name).apply()
        notifyStyle()
    }

    fun nextAccent() = setAccentIndex((accentIndex + 1) % Palette.accents.size)

    fun setAccentIndex(i: Int) {
        if (i !in Palette.accents.indices || i == accentIndex) return
        accentIndex = i
        prefs.edit().putInt("accent", accentIndex).apply()
        notifyStyle()
    }

    /** Settings → Look & sound → Bottom screen: Match top screen, or one look for the bottom only. */
    fun setBottomStyle(b: BottomStyle) {
        if (b == bottomStyle) return
        bottomStyle = b
        prefs.edit().putString("bottomStyle", bottomStyle.name).apply()
        notifyStyle()
    }

    fun toggleSquarePics() {
        squarePics = !squarePics
        prefs.edit().putBoolean("squarePics", squarePics).apply()
        notifyStyle()
    }

    fun toggleFileName() {
        showFileName = !showFileName
        prefs.edit().putBoolean("showFile", showFileName).apply()
        notifyStyle()
    }

    fun toggleLogo() {
        showLogo = !showLogo
        prefs.edit().putBoolean("showLogo", showLogo).apply()
        notifyStyle()
    }

    fun setMapLogo(v: Int) {
        val n = v.coerceIn(0, 1)
        if (n == mapLogo) return
        mapLogo = n
        prefs.edit().putInt("mapLogo", n).apply()
        notifyStyle()
    }

    fun setMetroLogo(v: Int) {
        val n = v.coerceIn(0, 1)
        if (n == metroLogo) return
        metroLogo = n
        prefs.edit().putInt("metroLogo", n).apply()
        notifyStyle()
    }

    /** A Clock widget's look, "style|font" (see [ClockLooks]), by its widget id; "" = as before. */
    fun clockLook(id: String): String =
        if (::prefs.isInitialized) prefs.getString("clock:$id", "") ?: "" else ""

    /** Save a Clock widget's look ("" = forget it). */
    fun setClockLook(id: String, v: String) {
        if (!::prefs.isInitialized) return
        val e = prefs.edit()
        if (v.isEmpty()) e.remove("clock:$id") else e.putString("clock:$id", v)
        e.apply()
    }

    /** How many games the bottom screen shows at once (Settings → Look & sound → Game grid size). */
    enum class GridSize(val label: String, val rows: Int, val cols: Int) {
        BIG("Big · 2 × 3", 2, 3),
        NORMAL("Normal · 3 × 4", 3, 4),
        COMPACT("Compact · 3 × 5", 3, 5),
        MANY("Many · 4 × 6", 4, 6),
    }
    var gridSize = GridSize.NORMAL; private set

    fun nextGridSize() = setGridSize(GridSize.values()[(gridSize.ordinal + 1) % GridSize.values().size])

    fun setGridSize(g: GridSize) {
        if (g == gridSize) return
        gridSize = g
        prefs.edit().putString("gridSize", gridSize.name).apply()
        notifyStyle()
    }

    /** Settings: Scroll → Pages → Free style (Scroll) → Free style (Pages) → Scroll … */
    fun nextGridStyle() = setGridStyle(GridStyle.entries[(gridStyle.ordinal + 1) % GridStyle.entries.size])

    fun setGridStyle(s: GridStyle) {
        if (s == gridStyle) return
        FreeGrid.stopEditing()
        moving = false
        gridStyle = s
        prefs.edit().putString("gridStyle", s.name).apply()
        notifyItems()
    }

    fun toggleSound() {
        soundOn = !soundOn
        prefs.edit().putBoolean("sound", soundOn).apply()
        notifyStyle()
    }
}
