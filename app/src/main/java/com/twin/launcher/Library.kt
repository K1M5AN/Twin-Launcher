package com.twin.launcher

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import org.json.JSONArray
import java.io.File

/**
 * [title] is the name shown (yours, if you renamed the game with Y → Change name); [fileTitle] is the name from its
 * file (or its app). Its pictures are saved under [fileTitle], so a new name never loses them.
 */
class Game @JvmOverloads constructor(val path: String, val system: String, val title: String, val fileTitle: String = title) {
    val key: String = "game:$path"
    val ext: String get() = path.substringAfterLast('.', "").lowercase()

    /** An Android app you added to the game list (path = "app://package/Activity"), or a pinned shortcut. */
    val isApp: Boolean get() = path.startsWith(APP_PREFIX)
    val appKey: String get() = path.removePrefix(APP_PREFIX)
    /** What kind of app game this is, for labels: "PC" (a Winlator game …) or "Android". */
    val appKind: String get() = if (system == PC) "PC" else "Android"

    companion object {
        const val APP_PREFIX = "app://"
        const val ANDROID = "android"
        /** Windows games pinned from Winlator and similar apps. */
        const val PC = "windows"
    }
}

/**
 * Finds games. Layout it understands (like ES-DE / NeoStation):
 *
 *   <storage>/ROMs/gba/Some Game (USA).gba
 *   <storage>/ROMs/psx/Big Game/Big Game.m3u
 *
 * Only the folders you add in Settings → Games & folders are searched (nothing is found on its own).
 */
object Library {

    val SKIP_DIRS = setOf(
        "media", "images", "videos", "manuals", "downloaded_media", "covers", "boxart", "box2dfront",
        "screenshots", "snaps", "titles", "marquees", "wheel", "fanart", "3dboxes", "backcovers",
        "physicalmedia", "miximages", "thumbnails", "bios", "saves", "states",
    )
    private const val MAX_DEPTH = 3

    fun hasAccess(): Boolean = try { Environment.isExternalStorageManager() } catch (_: Throwable) { false }

    /** Last known storage roots (internal + SD), used by Art. */
    @Volatile var volumeDirs: List<File> = emptyList(); private set

    /** Internal storage + SD cards. */
    fun volumes(ctx: Context): List<File> {
        val out = ArrayList<File>()
        try {
            ctx.getSystemService(StorageManager::class.java)?.storageVolumes?.forEach { v -> v.directory?.let { out.add(it) } }
        } catch (_: Throwable) { }
        if (out.isEmpty()) out.add(Environment.getExternalStorageDirectory())
        volumeDirs = out
        return out
    }

    /** ROMs folders found automatically. */
    fun autoRoots(ctx: Context): List<File> {
        val out = ArrayList<File>()
        for (vol in volumes(ctx)) {
            val kids = vol.listFiles() ?: continue
            for (k in kids) {
                if (!k.isDirectory) continue
                when (k.name.lowercase()) {
                    "roms", "games" -> out.add(k)
                    "emulation" -> k.listFiles()?.firstOrNull { it.isDirectory && it.name.equals("roms", true) }?.let { out.add(it) }
                }
            }
        }
        return out
    }

    /**
     * Scan folders. Each folder is either:
     *  - set to one system (every matching file inside is that system), or
     *  - "Mixed" (system == null): each game is detected by its file type (.gba, .nds, .sfc …),
     *    or by a folder name on the way (psx/, Dreamcast/ …) for shared types like .iso / .chd / .zip.
     */
    fun scan(roots: List<Pair<File, GameSystem?>>): List<Game> {
        val out = ArrayList<Game>()
        val seen = HashSet<String>()
        val listed = HashSet<String>()
        // (A folder inside another one you added: its own setting counts for its games, so it goes first)
        for ((root, sys) in roots.sortedByDescending { it.first.path.length }) walk(root, sys, sys != null, out, seen, listed, 0)
        if (listed.isNotEmpty()) out.removeAll { it.path.lowercase() in listed }
        out.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        return out
    }

    /** [listed]: the discs (their whole paths, small letters) of every .m3u that is a game: they can be in another folder than it. */
    private fun walk(dir: File, inherited: GameSystem?, forced: Boolean, out: MutableList<Game>, seen: MutableSet<String>,
                     listed: MutableSet<String>, depth: Int) {
        val files = dir.listFiles() ?: return
        val dirSys = if (forced) inherited else Systems.forFolder(dir.name) ?: inherited
        // One look at each entry (on an SD card every look at a file is slow): a game file Twin may use, a folder,
        // or nothing. Only names that could be a game get the "is it a file?" look; the rest the "is it a folder?" one.
        // Track files listed in a .cue / .m3u / .gdi are not separate games.
        val hidden = HashSet<String>()
        val games = HashMap<File, GameSystem>()
        val dirs = HashSet<File>()
        for (f in files) {
            val name = f.name
            val e = name.substringAfterLast('.', "").lowercase()
            val list = e == "cue" || e == "m3u" || e == "gdi"
            if (name.startsWith(".")) {
                // Never a game or a folder to look in; a list there still hides its tracks (as before)
                if (list && f.isFile) hidden.addAll(referenced(f))
                continue
            }
            val sys = when {
                dirSys != null && e in dirSys.exts -> dirSys
                forced -> null
                else -> Systems.byUniqueExt[e]
            }
            if ((sys != null || list) && f.isFile) {
                if (list) {
                    // (A PS2 game as .cue + .bin: its emulators open the .bin, so the first track is the game)
                    val tracks = referenced(f)
                    hidden.addAll(if (sys == null && e == "cue" && dirSys?.id == "ps2") tracks.drop(1) else tracks)
                    if (sys != null && e == "m3u") listed.addAll(discsOf(f))
                }
                if (sys != null) {
                    games[f] = sys
                    // The disc picture that belongs to a .mds / .ccd is not a separate game
                    if (e == "mds") hidden += name.dropLast(4).lowercase() + ".mdf"
                    if (e == "ccd") hidden += name.dropLast(4).lowercase() + ".img"
                }
                continue
            }
            if (f.isDirectory) dirs += f
        }
        // In name order, folders and games mixed (as before)
        for (f in files.sortedBy { it.name.lowercase() }) {
            if (f in dirs) {
                val n = f.name.lowercase()
                if (depth < MAX_DEPTH && n !in SKIP_DIRS && n != "android") walk(f, dirSys, forced, out, seen, listed, depth + 1)
                continue
            }
            val sys = games[f] ?: continue
            if (f.name.lowercase() in hidden) continue
            if (!seen.add(f.absolutePath)) continue
            out.add(Game(f.absolutePath, sys.id, cleanTitle(f.name)))
        }
    }

    private val CUE_FILE = Regex("""FILE\s+"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val GDI_FILE = Regex("""\S+\.(bin|raw|iso)""", RegexOption.IGNORE_CASE)
    /** "(USA)", "[!]" … in a file name. */
    private val TAGS = Regex("""\s*[(\[][^)\]]*[)\]]""")

    private fun referenced(f: File): List<String> {
        if (f.length() > 256 * 1024) return emptyList()
        val text = try { f.readText() } catch (_: Throwable) { return emptyList() }
        val names = ArrayList<String>()
        when (f.extension.lowercase()) {
            "cue" -> CUE_FILE.findAll(text).forEach { names.add(it.groupValues[1]) }
            "m3u" -> text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEach { names.add(it) }
            "gdi" -> GDI_FILE.findAll(text).forEach { names.add(it.value.trim('"')) }
        }
        return names.map { it.replace('\\', '/').substringAfterLast('/').lowercase() }
    }

    /** The whole paths (small letters) of the discs a .m3u lists. */
    private fun discsOf(m3u: File): List<String> {
        if (m3u.length() > 256 * 1024) return emptyList()
        val lines = try { m3u.readLines() } catch (_: Throwable) { return emptyList() }
        return lines.map { it.trim().removePrefix("\uFEFF").replace('\\', '/') }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { n -> (if (n.startsWith("/")) File(n) else File(m3u.parentFile, n)).normalize().path.lowercase() }
            .filter { it != m3u.absolutePath.lowercase() }
    }

    /** "Super Game (USA) (Rev 1) [!].sfc" → "Super Game" */
    fun cleanTitle(fileName: String): String {
        val base = fileName.substringBeforeLast('.')
        val clean = base.replace(TAGS, "").replace('_', ' ').trim()
        return clean.ifEmpty { base }
    }

    // ---- saved list (database) so the games show instantly on the next start ----

    /** True if the list is now in the database. */
    fun saveCache(ctx: Context, games: List<Game>): Boolean = try {
        Db.init(ctx)
        Db.replaceGames(games)
        true
    } catch (_: Throwable) {
        false
    }

    fun loadCache(ctx: Context): List<Game> = try {
        Db.init(ctx)
        importOldJson(ctx)
        // (3DS install files saved by an older version: not games any more)
        Db.loadGames().filter { Systems.byId.containsKey(it.system) && !Systems.installOnly(it) }
    } catch (_: Throwable) {
        emptyList()
    }

    /** Older versions kept the list in library.json: move it into the database once. */
    private fun importOldJson(ctx: Context) {
        val f = File(ctx.filesDir, "library.json")
        if (!f.isFile) return
        try {
            if (Db.gameCount() == 0) {
                val arr = JSONArray(f.readText())
                Db.replaceGames(List(arr.length()) { i -> arr.getJSONObject(i).let { Game(it.getString("p"), it.getString("s"), it.getString("t")) } })
            }
        } catch (_: Throwable) {
            // Unreadable old file: not worth retrying on every start, the next scan rebuilds the list anyway.
        }
        f.delete()
    }

    /** Short, friendly path for the Options screen. */
    fun pretty(path: String): String = when {
        path.startsWith("/storage/emulated/0") -> "Internal" + path.removePrefix("/storage/emulated/0")
        path.startsWith("/storage/") -> "SD card/" + path.removePrefix("/storage/").substringAfter('/', "")
        else -> path
    }
}
