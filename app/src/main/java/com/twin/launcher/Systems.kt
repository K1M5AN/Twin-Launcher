package com.twin.launcher

import android.content.Intent

/** How the ROM is handed to an emulator. */
enum class Rom {
    NONE,      // not in the intent data
    PATH,      // plain path: /storage/emulated/0/ROMs/gba/game.gba
    FILE,      // file:///storage/... uri (the real path, for older emulators that read files themselves)
    PROVIDER,  // content:// uri from our own RomProvider, with a read/write grant (like NeoStation's file sharer)
    SAF,       // content://com.android.externalstorage.documents/tree/… from a folder you shared (RomAccess), with a grant
}

/**
 * One emulator and how to start it with a game.
 * String extras may contain {path}, {file}, {provider} or {saf}; they are filled in at launch.
 * {saf} is the shared folder's link to the game (RomAccess), or Twin's own content:// link if none.
 */
class Emu(
    val name: String,
    val pkg: String,
    val activity: String,                 // full class name, or ".Name" relative to pkg
    val action: String? = Intent.ACTION_VIEW,
    val data: Rom = Rom.PROVIDER,
    val mime: String? = null,
    val extras: List<Pair<String, Any>> = emptyList(),
    val raCore: String? = null,           // RetroArch core name (adds ROM / LIBRETRO / CONFIGFILE)
    /** Any app you picked yourself ("Other app…"): Twin asks Android which screen of it opens the file. */
    val custom: Boolean = false,
    /** Extra Intent.FLAG_ACTIVITY_* flags this emulator is started with (NO_HISTORY …). */
    val flags: Int = 0,
    /** A .m3u disc list is opened as its first disc (the emulator can't read the list itself). */
    val m3u: Boolean = false,
) {
    val id: String = when {
        custom -> "custom:$pkg"
        raCore != null -> "$pkg#$raCore"
        else -> "$pkg/$activity"
    }
    /** Same emulator, however its activity is written (".Main" or "pkg.Main"). */
    val key: String get() = when {
        custom -> id
        raCore != null -> "$pkg#$raCore"
        else -> "$pkg/" + if (activity.startsWith(".")) pkg + activity else activity
    }
}

class GameSystem(
    val id: String,
    val name: String,
    val short: String,
    val color: Int,
    val folders: List<String>,
    val exts: Set<String>,
    builtIn: List<Emu>,
) {
    /**
     * Emulators for this system, best first: Twin's own list (tested order), with the many extra
     * versions from EmuDb (Turnip builds, Play Store builds, forks …) added after them.
     * Standalone emulators go before RetroArch where Twin's own list does the same.
     */
    val emus: List<Emu> by lazy {
        val db = EmuDb.forSystem(id)
        val dbByKey = db.associateBy { it.key }
        val base = builtIn.map { dbByKey[it.key] ?: it }          // the community-tested launch details win
        val have = base.map { it.key }.toHashSet()
        val extraStd = db.filter { it.raCore == null && it.key !in have }
        val extraRa = db.filter { it.raCore != null && it.key !in have }
        val lastStd = base.indexOfLast { it.raCore == null }
        val merged = if (lastStd >= 0) base.subList(0, lastStd + 1) + extraStd + base.subList(lastStd + 1, base.size)
                     else base + extraStd
        (merged + extraRa).distinctBy { it.key }
    }
}

/**
 * Known systems: which folder names they use, which file types are games,
 * and which emulators can play them (best first).
 */
object Systems {
    private const val RA_ACT = "com.retroarch.browser.retroactivity.RetroActivityFuture"
    private const val EMU_ACT = "com.imagine.BaseActivity"        // the ".emu" family
    private const val MAIN = Intent.ACTION_MAIN

    private fun ra(core: String, label: String) = listOf(
        Emu("RetroArch · $label", "com.retroarch.aarch64", RA_ACT, MAIN, Rom.NONE, raCore = core),
        Emu("RetroArch · $label", "com.retroarch", RA_ACT, MAIN, Rom.NONE, raCore = core),
    )

    private fun view(name: String, pkg: String, act: String, data: Rom = Rom.PROVIDER, mime: String? = null) =
        Emu(name, pkg, act, Intent.ACTION_VIEW, data, mime)

    private fun extra(name: String, pkg: String, act: String, vararg ex: Pair<String, Any>, action: String? = MAIN) =
        Emu(name, pkg, act, action, Rom.NONE, extras = ex.toList())

    private fun x(s: String) = s.split(' ').filter { it.isNotEmpty() }.toSet()
    private const val CART = " zip 7z"

    private fun c(v: Long) = v.toInt()

    // ---- emulator groups reused by several systems ----
    private val pizzaBoyC = listOf(
        extra("Pizza Boy C Pro", "it.dbtecno.pizzaboypro", "it.dbtecno.pizzaboypro.MainActivity", "rom_uri" to "{provider}"),
        extra("Pizza Boy C", "it.dbtecno.pizzaboy", "it.dbtecno.pizzaboy.MainActivity", "rom_uri" to "{provider}"),
    )
    private val gbcEmu = view("GBC.emu", "com.explusalpha.GbcEmu", EMU_ACT)
    private val mdEmu = view("MD.emu", "com.explusalpha.MdEmu", EMU_ACT)
    private val pizzaSC = extra("Pizza Boy SC Pro", "it.dbtecno.pizzaboyscpro", ".MainActivity", "rom_uri" to "{provider}")
    private val dolphins = listOf(
        view("Dolphin", "org.dolphinemu.dolphinemu", ".ui.main.MainActivity"),
        view("Dolphin MMJR2", "org.dolphinemu.mmjr", "org.dolphinemu.dolphinemu.ui.main.MainActivity"),
        view("Dolphin MMJR", "org.mm.jr", "org.dolphinemu.dolphinemu.ui.main.MainActivity"),
        view("Dolphin Handheld", "org.dolphinemu.handheld", "org.dolphinemu.dolphinemu.ui.main.MainActivity"),
    ) + ra("dolphin", "Dolphin")

    val all: List<GameSystem> = listOf(
        GameSystem("nes", "Nintendo Entertainment System", "NES", c(0xFFE53935),
            listOf("nes", "famicom", "fc", "nintendo", "nintendo entertainment system"),
            x("nes fds unf unif$CART"),
            ra("fceumm", "FCEUmm") + ra("nestopia", "Nestopia") + view("NES.emu", "com.explusalpha.NesEmu", EMU_ACT)),

        GameSystem("snes", "Super Nintendo", "SNES", c(0xFF7E57C2),
            listOf("snes", "sfc", "superfamicom", "super nintendo", "snesna"),
            x("sfc smc fig swc bs st$CART"),
            ra("snes9x", "Snes9x") + view("Snes9x EX+", "com.explusalpha.Snes9xPlus", EMU_ACT)),

        GameSystem("gb", "Game Boy", "GB", c(0xFF7CB342),
            listOf("gb", "gameboy", "game boy"),
            x("gb dmg$CART"),
            pizzaBoyC + ra("gambatte", "Gambatte") + ra("mgba", "mGBA") + gbcEmu),

        GameSystem("gbc", "Game Boy Color", "GBC", c(0xFF26A69A),
            listOf("gbc", "gameboycolor", "game boy color"),
            x("gbc cgb$CART"),
            pizzaBoyC + ra("gambatte", "Gambatte") + ra("mgba", "mGBA") + gbcEmu),

        GameSystem("gba", "Game Boy Advance", "GBA", c(0xFF5E35B1),
            listOf("gba", "gameboyadvance", "game boy advance"),
            x("gba agb$CART"),
            listOf(
                extra("Pizza Boy GBA Pro", "it.dbtecno.pizzaboygbapro", "it.dbtecno.pizzaboygbapro.MainActivity", "rom_uri" to "{provider}"),
                extra("Pizza Boy GBA", "it.dbtecno.pizzaboygba", "it.dbtecno.pizzaboygba.MainActivity", "rom_uri" to "{provider}"),
            ) + ra("mgba", "mGBA") + ra("gpsp", "gpSP") + listOf(
                extra("GBA DS (dual screen)", "io.github.kyannon.gbads", ".LauncherActivity", "rom" to "{path}"),
                view("GBA.emu", "com.explusalpha.GbaEmu", EMU_ACT),
                view("SkyEmu", "com.sky.SkyEmu", ".EnhancedNativeActivity"),
            )),

        GameSystem("nds", "Nintendo DS", "NDS", c(0xFF546E7A),
            listOf("nds", "ds", "nintendods", "nintendo ds"),
            x("nds dsi$CART"),
            listOf(
                Emu("DraStic", "com.dsemu.drastic", ".DraSticActivity", Intent.ACTION_VIEW, Rom.FILE, extras = listOf("GAMEPATH" to "{path}")),
                Emu("melonDS", "me.magnum.melonds", ".ui.emulator.EmulatorActivity", "me.magnum.melonds.LAUNCH_ROM", Rom.PROVIDER),
                Emu("melonDS Nightly", "me.magnum.melonds.nightly", "me.magnum.melonds.ui.emulator.EmulatorActivity", "me.magnum.melonds.nightly.LAUNCH_ROM", Rom.PROVIDER),
            ) + ra("melonds", "melonDS") + ra("desmume", "DeSmuME") +
                extra("NooDS", "com.hydra.noods", ".FileBrowser", "LaunchPath" to "{path}")),

        GameSystem("3ds", "Nintendo 3DS", "3DS", c(0xFFD32F2F),
            listOf("3ds", "n3ds", "nintendo3ds", "nintendo 3ds"),
            // (z…: Azahar's compressed files, b…: its bundled ones – the same games). Not the install files
            // (.cia, .zcia, .bcia): see INSTALL_ONLY
            x("3ds cci cxi 3dsx app zcci zcxi z3dsx bcci bcxi"),
            listOf(
                view("Azahar", "org.azahar_emu.azahar", "org.citra.citra_emu.activities.EmulationActivity"),
                view("Azahar Plus", "io.github.azaharplus.android", "org.citra.citra_emu.activities.EmulationActivity"),
                // github.com/rfandango/azahar-rf (installs next to Azahar)
                view("Azahar RF", "io.github.rfandango.azahar", "org.citra.citra_emu.activities.EmulationActivity"),
                view("Azahar (Play Store)", "io.github.lime3ds.android", "org.citra.citra_emu.activities.EmulationActivity"),
                view("Lime3DS", "io.github.lime3ds.android", ".activities.EmulationActivity"),
                view("Mandarine", "io.github.mandarine3ds.mandarine", ".activities.EmulationActivity"),
                view("Borked3DS", "io.github.borked3ds.android", ".activities.EmulationActivity"),
                view("Citra", "org.citra.citra_emu", "org.citra.citra_emu.activities.EmulationActivity"),
            ) + ra("citra", "Citra")),

        GameSystem("n64", "Nintendo 64", "N64", c(0xFF43A047),
            listOf("n64", "nintendo64", "nintendo 64"),
            x("n64 z64 v64 ndd$CART"),
            listOf(
                view("Mupen64Plus FZ", "org.mupen64plusae.v3.fzurita", "paulscode.android.mupen64plusae.SplashActivity"),
                view("Mupen64Plus FZ Pro", "org.mupen64plusae.v3.fzurita.pro", "paulscode.android.mupen64plusae.SplashActivity"),
            ) + ra("mupen64plus_next_gles3", "Mupen64Plus-Next") + ra("parallel_n64", "ParaLLEl")),

        GameSystem("gc", "GameCube", "GC", c(0xFF6A1B9A),
            listOf("gc", "gamecube", "ngc", "nintendo gamecube"),
            x("iso rvz gcz ciso gcm wia dol elf m3u"),
            dolphins),

        GameSystem("wii", "Wii", "Wii", c(0xFF29B6F6),
            listOf("wii", "nintendo wii"),
            x("iso rvz wbfs wia gcz ciso wad dol elf m3u"),
            dolphins),

        GameSystem("switch", "Nintendo Switch", "Switch", c(0xFFE60012),
            listOf("switch", "nintendo switch", "nsw"),
            x("nsp xci nro nca"),
            listOf(
                Emu("Eden", "dev.eden.eden_emulator", "org.yuzu.yuzu_emu.activities.EmulationActivity", "android.nfc.action.TECH_DISCOVERED"),
                Emu("Citron", "org.citron.citron_emu", "org.citron.citron_emu.activities.EmulationActivity", "android.nfc.action.TECH_DISCOVERED"),
                Emu("Sudachi", "org.sudachi.sudachi_emu", "org.sudachi.sudachi_emu.activities.EmulationActivity", "android.nfc.action.TECH_DISCOVERED"),
                extra("Kenji-NX", "org.kenjinx.android", ".MainActivity", "bootPath" to "{path}", action = "org.kenjinx.android.LAUNCH_GAME"),
            )),

        GameSystem("psx", "PlayStation", "PS1", c(0xFF78909C),
            listOf("psx", "ps1", "playstation", "sony playstation"),
            x("cue chd pbp m3u iso img ecm ccd toc mds exe"),
            listOf(
                extra("DuckStation", "com.github.stenzek.duckstation", ".EmulationActivity",
                    "bootPath" to "{path}", "resumeState" to false, action = Intent.ACTION_VIEW),
            ) + ra("swanstation", "SwanStation") + ra("pcsx_rearmed", "PCSX ReARMed") + listOf(
                extra("ePSXe", "com.epsxe.ePSXe", ".ePSXe", "com.epsxe.ePSXe.isoName" to "{path}"),
                view("FPse64", "com.emulator.fpse64", ".Main"),
            )),

        GameSystem("ps2", "PlayStation 2", "PS2", c(0xFF1E88E5),
            listOf("ps2", "playstation2", "playstation 2"),
            x("iso chd cso gz bin img m3u elf mdf"),
            listOf(
                extra("NetherSX2", "xyz.aethersx2.android", ".EmulationActivity", "bootPath" to "{saf}"),
                view("ARMSX2", "com.armsx2", ".Main"),
            ) + ra("play", "Play!")),

        GameSystem("psp", "PlayStation Portable", "PSP", c(0xFF37474F),
            listOf("psp", "playstationportable", "playstation portable", "pspminis"),
            x("iso cso pbp chd elf prx"),
            listOf(
                view("PPSSPP Gold", "org.ppsspp.ppssppgold", "org.ppsspp.ppsspp.PpssppActivity", mime = "application/octet-stream"),
                view("PPSSPP", "org.ppsspp.ppsspp", ".PpssppActivity", mime = "application/octet-stream"),
            ) + ra("ppsspp", "PPSSPP")),

        GameSystem("md", "Mega Drive / Genesis", "MD", c(0xFF263238),
            listOf("genesis", "megadrive", "md", "sega genesis", "sega mega drive", "mega drive"),
            x("md gen smd bin 68k sgd$CART"),
            ra("genesis_plus_gx", "Genesis Plus GX") + ra("picodrive", "PicoDrive") + mdEmu + pizzaSC),

        GameSystem("sms", "Master System", "SMS", c(0xFF1565C0),
            listOf("mastersystem", "sms", "sega master system", "master system", "mark3"),
            x("sms sg$CART"),
            ra("genesis_plus_gx", "Genesis Plus GX") + ra("gearsystem", "Gearsystem") + mdEmu + pizzaSC),

        GameSystem("gg", "Game Gear", "GG", c(0xFF424242),
            listOf("gamegear", "gg", "sega game gear", "game gear"),
            x("gg$CART"),
            ra("genesis_plus_gx", "Genesis Plus GX") + ra("gearsystem", "Gearsystem") + pizzaSC),

        GameSystem("32x", "Sega 32X", "32X", c(0xFFC62828),
            listOf("sega32x", "32x"),
            x("32x$CART"),
            ra("picodrive", "PicoDrive")),

        GameSystem("segacd", "Sega CD / Mega-CD", "SCD", c(0xFF00838F),
            listOf("segacd", "megacd", "scd", "mcd", "sega cd"),
            x("cue chd iso m3u"),
            ra("genesis_plus_gx", "Genesis Plus GX") + ra("picodrive", "PicoDrive") + mdEmu),

        GameSystem("saturn", "Sega Saturn", "SAT", c(0xFF455A64),
            listOf("saturn", "sat", "sega saturn"),
            x("cue chd iso ccd mds m3u"),
            listOf(
                extra("Yaba Sanshiro 2 Pro", "org.devmiyax.yabasanshioro2.pro", "org.uoyabause.android.Yabause", "org.uoyabause.android.FileNameUri" to "{provider}"),
                extra("Yaba Sanshiro 2", "org.devmiyax.yabasanshioro2", "org.uoyabause.android.Yabause", "org.uoyabause.android.FileNameUri" to "{provider}"),
            ) + ra("yabasanshiro", "YabaSanshiro") + ra("mednafen_saturn", "Beetle Saturn") +
                view("Saturn.emu", "com.explusalpha.SaturnEmu", EMU_ACT)),

        GameSystem("dc", "Dreamcast", "DC", c(0xFFFF6F00),
            listOf("dreamcast", "dc", "sega dreamcast"),
            x("chd gdi cdi cue m3u"),
            listOf(
                view("Redream", "io.recompiled.redream", ".MainActivity"),
                view("Flycast", "com.flycast.emulator", "com.flycast.emulator.MainActivity", Rom.SAF),
            ) + ra("flycast", "Flycast")),

        GameSystem("arcade", "Arcade", "ARC", c(0xFFFFB300),
            listOf("arcade", "mame", "fbneo", "fba", "fbn", "cps1", "cps2", "cps3", "mame2003", "mame2003plus", "hbmame"),
            x("zip 7z chd"),
            ra("fbneo", "FBNeo") + ra("mame2003_plus", "MAME 2003-Plus") + listOf(
                view("MAME4droid 2024", "com.seleuco.mame4d2024", "com.seleuco.mame4droid.MAME4droid"),
                view("MAME4droid", "com.seleuco.mame4droid", ".MAME4droid"),
            )),

        GameSystem("neogeo", "Neo Geo", "NEO", c(0xFFBF9000),
            listOf("neogeo", "neo geo", "neogeoaes", "neogeomvs"),
            x("zip 7z neo"),
            ra("fbneo", "FBNeo") + ra("geolith", "Geolith")),

        GameSystem("pce", "PC Engine / TurboGrafx-16", "PCE", c(0xFFF4511E),
            listOf("pcengine", "pce", "tg16", "turbografx16", "turbografx", "pc engine"),
            x("pce sgx$CART"),
            ra("mednafen_pce_fast", "Beetle PCE")),

        GameSystem("pcecd", "PC Engine CD", "PCECD", c(0xFFD84315),
            listOf("pcenginecd", "pcecd", "tgcd", "turbografxcd"),
            x("cue chd ccd m3u"),
            ra("mednafen_pce_fast", "Beetle PCE")),

        GameSystem("atari2600", "Atari 2600", "2600", c(0xFF8D6E63),
            listOf("atari2600", "2600", "atari"),
            x("a26 bin$CART"),
            ra("stella", "Stella")),

        GameSystem("atari7800", "Atari 7800", "7800", c(0xFF6D4C41),
            listOf("atari7800", "7800"),
            x("a78 bin$CART"),
            ra("prosystem", "ProSystem")),

        GameSystem("lynx", "Atari Lynx", "LYNX", c(0xFFFF8F00),
            listOf("atarilynx", "lynx"),
            x("lnx o$CART"),
            ra("handy", "Handy")),

        GameSystem("ngp", "Neo Geo Pocket", "NGP", c(0xFF00897B),
            listOf("ngp", "ngpc", "neogeopocket", "neogeopocketcolor"),
            x("ngp ngc$CART"),
            ra("mednafen_ngp", "Beetle NeoPop")),

        GameSystem("ws", "WonderSwan", "WS", c(0xFF3949AB),
            listOf("wonderswan", "wonderswancolor", "ws", "wsc"),
            x("ws wsc$CART"),
            ra("mednafen_wswan", "Beetle WonderSwan")),

        GameSystem("vb", "Virtual Boy", "VB", c(0xFFB71C1C),
            listOf("virtualboy", "vb"),
            x("vb vboy$CART"),
            ra("mednafen_vb", "Beetle VB")),

        GameSystem("dos", "DOS", "DOS", c(0xFF5D4037),
            listOf("dos", "msdos"),
            x("zip dosz exe com bat conf"),
            ra("dosbox_pure", "DOSBox Pure")),

        // Windows games: shortcuts pinned from Winlator & co. ("Add to home screen" there) start themselves.
        // A "windows" folder with .desktop files (exported by Winlator CMod forks) opens them with that Winlator.
        GameSystem(Game.PC, "Windows (PC)", "PC", c(0xFF0078D4),
            listOf("windows", "pc", "win", "winlator", "win32", "windows games"),
            x("desktop exe"),
            emptyList()),
        // Android games from the Play Store, added from "All apps" (they run by themselves, no emulator).
        GameSystem(Game.ANDROID, "Android", "Android", c(0xFF3DDC84), emptyList(), emptySet(), emptyList()),
    )

    val byId: Map<String, GameSystem> = all.associateBy { it.id }
    /** The packages of all the emulators Twin knows. */
    val emuPkgs: Set<String> by lazy { all.flatMapTo(HashSet()) { s -> s.emus.map { it.pkg } } }
    val order: Map<String, Int> = all.withIndex().associate { it.value.id to it.index }

    private val byFolder: Map<String, GameSystem> = HashMap<String, GameSystem>().apply {
        // Android / PC have no game files (they are apps and shortcuts), so no folder means them
        for (s in all) if (s.exts.isNotEmpty()) for (f in listOf(s.id) + s.folders) putIfAbsent(norm(f), s)
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** File types too generic to guess a system from (they need a folder name or a chosen system). */
    private val GENERIC = setOf(
        "o", "app", "bat", "com", "conf", "elf", "dol", "prx", "nca", "sg", "st", "bs", "rom", "exe",
        "md", "gz", "wad", "dmg", "toc",   // also used by documents, archives, Doom, macOS …
    )

    /** File types that belong to exactly one system: .gba → GBA, .nds → DS, .sfc → SNES … */
    /**
     * 3DS install files (.cia, and Azahar's .zcia / .bcia): an emulator installs them (a game, an update or DLC) and
     * starts the game from its own list – it can't start one handed to it. So Twin doesn't show them as games.
     */
    val INSTALL_ONLY = setOf("cia", "zcia", "bcia")
    /** A 3DS install file (from a saved list of an older version). */
    fun installOnly(g: Game) = g.system == "3ds" && g.ext in INSTALL_ONLY

    val byUniqueExt: Map<String, GameSystem> = run {
        val count = HashMap<String, MutableList<GameSystem>>()
        for (s in all) for (e in s.exts) count.getOrPut(e) { ArrayList() }.add(s)
        count.filter { it.value.size == 1 && it.key !in GENERIC }.mapValues { it.value[0] }
    }

    private val FILLER = setOf("games", "game", "roms", "rom", "isos", "iso", "collection", "my", "all", "set", "files", "backup", "backups")

    /** "Game Boy Advance", "gba", "GBA", "PS1 Games", "SNES roms" … → that system. */
    fun forFolder(name: String): GameSystem? {
        byFolder[norm(name)]?.let { return it }
        val words = name.lowercase().split(' ', '_', '-', '.').filter { it.isNotEmpty() && it !in FILLER }
        if (words.isEmpty()) return null
        return byFolder[words.joinToString("") { norm(it) }]
    }
}
