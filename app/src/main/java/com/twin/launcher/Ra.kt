package com.twin.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * RetroAchievements (retroachievements.org): your achievements on the games that have them.
 *
 * You sign in with your username and your Web API key (retroachievements.org → Settings → Authentication), not your
 * password. The key is kept like the SteamGridDB key: encrypted in [Secret], out of backups, and only ever sent to
 * RetroAchievements' own API over https (never along a redirect). Signed out, Twin shows nothing of it anywhere but
 * Settings, and asks RetroAchievements nothing.
 *
 * Which game a file is: its RetroAchievements hash ([RaHash], the same one your emulator uses) looked up in the list of
 * games with achievements of its system (downloaded once a week, kept in files/ra); when Twin can't hash that kind of
 * file, or the hash isn't on the list, by its name. You can pick another game, or none (Y on the game). A game with no
 * achievements shows nothing.
 *
 * Your progress on a game is asked for when you look at it (kept 15 minutes, and asked again after you played).
 * Drawing only ever reads what is in memory; everything else happens on Twin's own low-priority threads.
 */
object Ra {
    private const val API = "https://retroachievements.org/API/"
    private const val MEDIA = "https://media.retroachievements.org/"
    const val SITE = "https://retroachievements.org"
    /** Where your Web API key is: Settings → Authentication (once you're signed in there). */
    const val KEY_PAGE = "https://retroachievements.org/settings"
    private const val KEY_NAME = "raKey"
    private const val UA = "TwinLauncher (Android)"
    private const val DAY = 24 * 60 * 60_000L
    private const val LIST_MAX_AGE = 7 * DAY
    private const val PROGRESS_FRESH = 15 * 60_000L
    private const val RETRY_AFTER = 2 * 60_000L

    /** How a game was found: by its ROM's hash, by its name, or chosen by you. */
    const val BY_HASH = 1
    const val BY_NAME = 2
    const val BY_YOU = 3

    class RaError(msg: String, val badKey: Boolean = false, val notFound: Boolean = false) : IOException(msg)

    /** A game on RetroAchievements' list for a system. */
    class RaGame(val id: Int, val title: String, val count: Int, val points: Int)

    class Ach(
        val id: Int, val title: String, val desc: String, val points: Int, val badge: String, val order: Int,
        /** When you unlocked it (RetroAchievements' time, UTC), "" if not. */
        val date: String, val dateHardcore: String, val type: String,
    ) {
        val earned get() = date.isNotEmpty() || dateHardcore.isNotEmpty()
        val hardcore get() = dateHardcore.isNotEmpty()
    }

    class Progress(
        val id: Int, val title: String, val console: String,
        val list: List<Ach>, val total: Int, val earned: Int, val earnedHardcore: Int,
        val points: Int, val earnedPoints: Int,
        /** "mastered", "completed", "beaten-hardcore", "beaten-softcore" or "". */
        val award: String,
        /** When it was asked for. */
        val at: Long,
    ) {
        val percent: Int get() = if (total <= 0) 0 else earned * 100 / total
    }

    class Profile(val user: String, val ulid: String, val pic: String, val points: Int, val softPoints: Int, val truePoints: Int)

    /** What Twin knows about one game right now. */
    class Status(
        val id: Int, val title: String, val how: Int,
        val progress: Progress?, val loading: Boolean, val error: String?,
    )

    // ================================================================ setup

    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File          // files/ra: which game each file is, your choices (small; backed up)
    private lateinit var store: File        // no_backup/ra: the lists and your progress (downloaded again any time: never backed up)
    private lateinit var pics: File         // cache/ra: badges and your picture
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var ready = false

    private fun pool(name: String, n: Int) = ThreadPoolExecutor(n, n, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread({ lowPriority(); r.run() }, name)
    }.apply { allowCoreThreadTimeOut(true) }

    /** Files, hashing and matching (one at a time, in order). */
    private val worker = pool("twin-ra", 1)
    /** Your profile and progress. */
    private val net = pool("twin-ra-net", 1)
    /** Badges and your picture. */
    private val picNet = pool("twin-ra-pics", 2)

    fun init(ctx: Context) {
        if (ready) return
        val app = ctx.applicationContext
        prefs = app.getSharedPreferences("twin_ra", Context.MODE_PRIVATE)
        Secret.init(app)
        dir = File(app.filesDir, "ra")
        store = File(app.noBackupFilesDir, "ra")
        pics = File(app.cacheDir, "ra")
        profile = readProfile(prefs.getString("profile", null))
        listsResetAt = prefs.getLong("listsReset", 0L)
        ready = true
        worker.execute {
            dir.mkdirs()
            store.mkdirs()
            pics.mkdirs()
            Secret.get(KEY_NAME)          // opened once here, so drawing never waits for the Keystore
            loadRecs()
            loadChoices()
            changed()
        }
    }

    // ================================================================ account

    /** Your RetroAchievements username ("" signed out). */
    val user: String get() = if (ready) prefs.getString("user", "") ?: "" else ""
    private val ulid: String get() = if (ready) prefs.getString("ulid", "") ?: "" else ""
    private val key: String get() = if (ready) Secret.get(KEY_NAME) else ""
    /** Who your progress is asked for: your ULID (it stays when you rename yourself), else your name. */
    private val who: String get() = ulid.ifEmpty { user }

    /** Signed in: your username and Web API key are both there. */
    val signedIn: Boolean get() = ready && user.isNotEmpty() && key.isNotEmpty()
    /** You signed in once, but the key couldn't be kept (this phone couldn't encrypt it) or opened: sign in again. */
    val needsKeyAgain: Boolean get() = ready && user.isNotEmpty() && key.isEmpty()
    /** The name to fill in when you sign in. */
    val lastUser: String get() = if (ready) (prefs.getString("user", null) ?: prefs.getString("lastUser", "") ?: "") else ""

    /** RetroAchievements refused the Web API key (changed on the site?): sign in again. */
    @Volatile var keyRejected = false; private set

    @Volatile var profile: Profile? = null; private set
    private var profileAt = 0L
    private var profileLoading = false

    /** The trophy and your progress in the clock strip on the top screen. */
    var showOnTop: Boolean
        get() = !ready || prefs.getBoolean("top", true)
        set(v) { prefs.edit().putBoolean("top", v).apply(); changed() }

    /**
     * Checks [name] and [webKey] with RetroAchievements; if they work you're signed in. [done] gets null, or why not.
     * Main thread.
     */
    fun signIn(ctx: Context, name: String, webKey: String, done: (String?) -> Unit) {
        val n = name.trim()
        val k = webKey.trim()
        if (n.isEmpty() || k.isEmpty()) { done("Fill in your username and your Web API key"); return }
        prefs.edit().putString("lastUser", n).apply()
        val attempt = ++signAttempt
        net.execute {
            var found: Profile? = null
            var json = ""
            val err: String? = try {
                json = get("API_GetUserProfile.php", listOf("u" to n), k)
                found = profileOf(JSONObject(json))
                if (found == null) "There's no RetroAchievements user called “$n”" else null
            } catch (e: RaError) {
                if (e.notFound) "There's no RetroAchievements user called “$n”" else e.message
            } catch (_: IOException) {
                "No connection to RetroAchievements"
            } catch (_: Exception) {
                "RetroAchievements gave an answer Twin can't read"
            }
            main.post {
                // (Cancelled while it was checked, or signed out / in again since: this answer counts no more)
                if (attempt != signAttempt) return@post
                val p = found
                if (err == null && p != null) {
                    val sameUser = p.user.equals(user, ignoreCase = true) || (p.ulid.isNotEmpty() && p.ulid == ulid)
                    prefs.edit().putString("user", p.user).putString("ulid", p.ulid).putString("lastUser", p.user)
                        .putString("profile", json).apply()
                    Secret.put(KEY_NAME, k) { saved ->
                        if (!saved) Notes.show(ctx, "This phone can't store the key safely, so Twin keeps it only until it restarts", long = true)
                    }
                    profile = p
                    profileAt = System.currentTimeMillis()
                    keyRejected = false
                    if (!sameUser) forgetProgress()
                    staleBefore = System.currentTimeMillis()
                    progressError.clear()
                    errorAt.clear()
                    listFailAt.clear()          // (a list that failed with the old key is asked for again at once)
                    checked.clear()
                    // Your newest picture (one small file, gone at once: never shown from the old file meanwhile)
                    try { File(pics, picFile(p.pic)).delete() } catch (_: Exception) { }
                    bitmaps.evictAll()
                    changed()
                }
                done(err)
            }
        }
    }

    /** Sign-ins so far: an answer from an older one (cancelled, or signed out since) is left alone. Main thread. */
    private var signAttempt = 0

    /** The sign-in being checked won't count (Cancel in the sign-in box). Main thread. */
    fun cancelSignIn() { signAttempt++ }

    /** Signs you out: the key and your progress go (which game each file is stays: it's the same for everyone). */
    fun signOut() {
        if (!ready) return
        signAttempt++                   // (a sign-in still being checked doesn't sign you in again afterwards)
        Secret.put(KEY_NAME, "")
        prefs.edit().remove("user").remove("ulid").remove("profile").apply()
        profile = null
        keyRejected = false
        forgetProgress()
        bitmaps.evictAll()
        changed()
    }

    /** Your points (asked again at most every 10 minutes, when Settings shows them). Main thread. */
    fun refreshProfile(force: Boolean = false) {
        if (!signedIn || profileLoading) return
        val now = System.currentTimeMillis()
        if (!force && now - profileAt < 10 * 60_000L) return
        profileLoading = true
        profileAt = now
        val k = key
        val u = who
        net.execute {
            var json: String? = null
            var p: Profile? = null
            var bad = false
            try {
                json = get("API_GetUserProfile.php", listOf("u" to u), k)
                p = profileOf(JSONObject(json))
            } catch (e: RaError) {
                bad = e.badKey
            } catch (_: Exception) {
            }
            main.post {
                profileLoading = false
                val got = p
                // (Signed out, or in again with another key or as someone else, while it was asked: not about this account)
                if (signedIn && k == key && who == u) {
                    if (bad) keyRejected = true
                    if (got != null) {
                        profile = got
                        keyRejected = false             // (the key worked)
                        prefs.edit().putString("profile", json).putString("user", got.user).apply()
                    }
                }
                changed()
            }
        }
    }

    private fun profileOf(o: JSONObject): Profile? {
        val u = str(o, "User")
        if (u.isEmpty()) return null
        return Profile(u, str(o, "ULID"), str(o, "UserPic"), o.optInt("TotalPoints", 0),
            o.optInt("TotalSoftcorePoints", 0), o.optInt("TotalTruePoints", 0))
    }

    private fun readProfile(json: String?): Profile? = try { json?.let { profileOf(JSONObject(it)) } } catch (_: Exception) { null }

    // ================================================================ telling the screens

    /** Called (main thread) when something here changed: a game was found, progress or a picture arrived. */
    val listeners = LinkedHashSet<() -> Unit>()
    private val notifyRun = Runnable { listeners.toList().forEach { it() } }
    /** (Many changes close together: one redraw.) */
    private fun changed() { main.removeCallbacks(notifyRun); main.postDelayed(notifyRun, 60) }

    // ================================================================ which game a file is

    /** RetroAchievements' systems for a Twin system, the most likely first. */
    private fun consoles(g: Game): IntArray? {
        if (g.isApp) return null
        return when (g.system) {
            // (Famicom Disk System games have a list of their own; a .zip can hold either)
            "nes" -> when (g.ext) { "fds" -> intArrayOf(81, 7); "zip" -> intArrayOf(7, 81); else -> intArrayOf(7) }
            "snes" -> intArrayOf(3)
            "gb" -> intArrayOf(4, 6)
            "gbc" -> intArrayOf(6, 4)
            "gba" -> intArrayOf(5)
            "nds" -> if (g.ext == "dsi") intArrayOf(78, 18) else intArrayOf(18, 78)
            "3ds" -> intArrayOf(62)
            "n64" -> intArrayOf(2)
            "gc" -> intArrayOf(16)
            "wii" -> intArrayOf(19)
            "psx" -> intArrayOf(12)
            "ps2" -> intArrayOf(21)
            "psp" -> intArrayOf(41)
            "md" -> intArrayOf(1)
            "sms" -> if (g.ext == "sg") intArrayOf(33, 11) else intArrayOf(11, 33)
            "gg" -> intArrayOf(15)
            "32x" -> intArrayOf(10)
            "segacd" -> intArrayOf(9)
            "saturn" -> intArrayOf(39)
            "dc" -> intArrayOf(40)
            "arcade", "neogeo" -> intArrayOf(27)
            "pce" -> intArrayOf(8)
            "pcecd" -> intArrayOf(76)
            "atari2600" -> intArrayOf(25)
            "atari7800" -> intArrayOf(51)
            "lynx" -> intArrayOf(13)
            "ngp" -> intArrayOf(14)
            "ws" -> intArrayOf(53)
            "vb" -> intArrayOf(28)
            "dos" -> intArrayOf(26)
            else -> null
        }
    }

    /** One system's games with achievements: by hash, by name. */
    private class GameList(val at: Long, val games: Map<Int, RaGame>, val byHash: Map<String, Int>, val byName: Map<String, Int>)

    private val lists = ConcurrentHashMap<Int, GameList>()
    private val listFailAt = ConcurrentHashMap<Int, Long>()
    /** Lists downloaded before this are downloaded again (Settings → Refresh). */
    @Volatile private var listsResetAt = 0L

    /** Worker thread: the list for [console] – from its file, downloaded when it's a week old (the old one stays if that fails). */
    private fun list(console: Int): GameList? {
        val now = System.currentTimeMillis()
        // (The clock was put back since Refresh: a time still to come can't be waited for)
        if (listsResetAt > now) listsResetAt = now
        var l = lists[console] ?: readList(console)?.also { lists[console] = it }
        val age = if (l == null) 0L else now - l.at
        val old = l == null || age < 0 || age > LIST_MAX_AGE || l.at < listsResetAt
        val k = key                     // (the key it's asked with)
        if (old && k.isNotEmpty() && signedIn && now - (listFailAt[console] ?: 0L) > RETRY_AFTER) {
            try {
                val fresh = downloadList(console, k)
                lists[console] = fresh
                main.post { checked.clear() }          // (a new list: games it didn't know before are looked at again)
                l = fresh
                listFailAt.remove(console)
            } catch (e: Exception) {
                // (Signed in again with another key while it was asked: nothing to say about that one, asked again at once)
                if (k == key) {
                    listFailAt[console] = now
                    if (e is RaError && e.badKey) main.post { if (k == key) keyRejected = true }
                }
            }
        }
        return l
    }

    private fun listFile(console: Int) = File(store, "list_$console.tsv")

    private fun downloadList(console: Int, webKey: String): GameList {
        val text = get("API_GetGameList.php", listOf("i" to "$console", "f" to "1", "h" to "1"), webKey, 64 * 1024 * 1024)
        val arr = JSONArray(text)
        val at = System.currentTimeMillis()
        val sb = StringBuilder(text.length / 2)
        sb.append("TWINRA1\t").append(at).append('\n')
        val rows = ArrayList<Pair<RaGame, List<String>>>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optInt("ID", 0)
            val count = o.optInt("NumAchievements", 0)
            if (id <= 0 || count <= 0) continue
            val title = str(o, "Title").replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
            val hashes = ArrayList<String>()
            o.optJSONArray("Hashes")?.let { h -> for (j in 0 until h.length()) h.optString(j).lowercase().takeIf { it.length == 32 }?.let(hashes::add) }
            val g = RaGame(id, title, count, o.optInt("Points", 0))
            rows += g to hashes
            sb.append(id).append('\t').append(count).append('\t').append(g.points).append('\t').append(title).append('\t')
                .append(hashes.joinToString(",")).append('\n')
        }
        // (Couldn't be kept – the phone full? – it's still used now, and downloaded again next time Twin starts)
        try { writeFile(listFile(console), sb.toString()) } catch (_: Exception) { }
        return build(at, rows)
    }

    private fun readList(console: Int): GameList? = try {
        val f = listFile(console)
        if (!f.isFile) null else {
            val lines = f.readLines()
            val head = lines.firstOrNull()?.split('\t')
            if (head == null || head.size < 2 || head[0] != "TWINRA1") null else {
                val rows = ArrayList<Pair<RaGame, List<String>>>(lines.size)
                for (i in 1 until lines.size) {
                    val p = lines[i].split('\t')
                    if (p.size < 5) continue
                    val id = p[0].toIntOrNull() ?: continue
                    rows += RaGame(id, p[3], p[1].toIntOrNull() ?: 0, p[2].toIntOrNull() ?: 0) to
                        p[4].split(',').filter { it.length == 32 }
                }
                build(head[1].toLongOrNull() ?: 0L, rows)
            }
        }
    } catch (_: Exception) { null }

    private fun build(at: Long, rows: List<Pair<RaGame, List<String>>>): GameList {
        val games = HashMap<Int, RaGame>(rows.size * 2)
        val byHash = HashMap<String, Int>(rows.size * 3)
        val byName = HashMap<String, Int>(rows.size * 2)
        for ((g, hashes) in rows) {
            games[g.id] = g
            for (h in hashes) byHash.putIfAbsent(h, g.id)
        }
        // Names: never a subset ("… [Subset - Bonus]") or a hack / homebrew ("~Hack~ …"); "A | B" is both names
        for ((g, _) in rows) {
            if (g.title.startsWith("~") || g.title.contains("[Subset", ignoreCase = true)) continue
            for (part in g.title.split(" | ")) norm(part).takeIf { it.isNotEmpty() }?.let { byName.putIfAbsent(it, g.id) }
        }
        return GameList(at, games, byHash, byName)
    }

    private val MARKS = Regex("\\p{M}+")
    private val TAGS = Regex("""\s*[(\[][^)\]]*[)\]]""")
    private val NOT_WORD = Regex("[^a-z0-9]+")

    /** A name to compare: no accents, (tags), "the", spaces or signs ("Legend of Zelda, The - Link's Awakening" → "legendofzeldalinksawakening"). */
    internal fun norm(s: String): String = words(s).joinToString("")

    private fun words(s: String): List<String> {
        val t = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(MARKS, "")
            .lowercase().replace(TAGS, " ").replace("&", " and ").replace("'", "")
        return t.split(NOT_WORD).filter { it.isNotEmpty() && it != "the" }
    }

    /** What Twin found for one file (by its path): the file it was (size, time), its hash ("" = none), the game (0 = none). */
    private class Rec(val size: Long, val time: Long, val hash: String, val id: Int, val how: Int, val stamp: Long)

    private val recs = ConcurrentHashMap<String, Rec>()
    /** Your own choice for a file: a RetroAchievements game, or -1 = none. */
    private val choices = ConcurrentHashMap<String, Int>()
    /** Files looked at this time (main thread): each one once, unless something changed (Refresh, a new list). */
    private val checked = HashSet<String>()
    private var pending: Game? = null
    private var pendingFresh = PROGRESS_FRESH
    private val pendingRun = Runnable { val g = pending; pending = null; if (g != null) want(g, now = true, fresh = pendingFresh) }
    /** The file it last rested on (asked about at once from then on, until it rests on another). */
    private var rested: String? = null

    /**
     * [g] is on screen: find out which game it is and get your progress (main thread, cheap to call on every draw).
     * [now] = right away (the options card); otherwise only once it rests on it a moment, so flying through the games
     * doesn't read every file or ask RetroAchievements about every game on the way. [fresh]: your progress is asked
     * for again once it's older than this (Now playing, while you play: more often).
     */
    fun want(g: Game, now: Boolean = false, fresh: Long = PROGRESS_FRESH) {
        if (!signedIn || consoles(g) == null) return
        if (!now && rested != g.path) {
            if (pending?.path != g.path) {
                pending = g
                main.removeCallbacks(pendingRun)
                main.postDelayed(pendingRun, 400)
            }
            pendingFresh = fresh
            return
        }
        if (pending?.path == g.path) { main.removeCallbacks(pendingRun); pending = null }
        rested = g.path
        val chosen = choices[g.path]
        if (chosen != null) {
            if (chosen > 0) wantProgress(chosen, fresh)
            return
        }
        recs[g.path]?.let { if (it.id > 0) wantProgress(it.id, fresh) }
        if (g.path !in checked) queue(g)
    }

    private fun queue(g: Game) {
        if (!checked.add(g.path)) return
        // The game you're playing may be read (Now playing's Achievements; the emulator has just read it too)
        val playing = NowPlaying.game?.path == g.path
        worker.execute {
            // (No other file is read while a game is on the top screen: it's looked at again once you see it)
            val busy = LauncherState.topBusy && !playing
            val decided = !busy && try { match(g) } catch (_: Throwable) { false }
            main.post {
                when {
                    decided -> { recs[g.path]?.let { if (it.id > 0) wantProgress(it.id) }; changed() }
                    // Nothing changed, so no redraw (that would ask again at once, over and over while offline):
                    // looked at again the next time it's on screen, or in a while when it was the list or the file
                    busy -> checked.remove(g.path)
                    else -> main.postDelayed({ checked.remove(g.path) }, RETRY_AFTER)
                }
            }
        }
    }

    /** Worker thread. Which game [g] is; false if that couldn't be decided now (no list, no connection, file not readable). */
    private fun match(g: Game): Boolean {
        val cs = consoles(g) ?: return true
        val f = File(g.path)
        if (!f.isFile) return false
        val size = f.length()
        val time = f.lastModified()
        val ls = ArrayList<GameList>(cs.size)
        for (c in cs) ls += list(c) ?: return false
        val stamp = ls.maxOf { it.at }
        val old = recs[g.path]
        val same = old != null && old.size == size && old.time == time
        if (same && old.stamp >= stamp) return true               // nothing new since last time
        val hash = if (same) old.hash else try {
            RaHash.of(g.path, g.system) ?: ""
        } catch (_: IOException) {
            if (!f.isFile) return false          // gone while reading (SD card out): decided later
            ""                                   // there but unreadable (a damaged zip …): found by name
        } catch (_: Exception) {
            ""
        }
        var id = 0
        var how = 0
        if (hash.isNotEmpty()) for (l in ls) { l.byHash[hash]?.let { id = it; how = BY_HASH }; if (id != 0) break }
        if (id == 0) {
            val names = listOf(g.fileTitle, g.title).map { norm(it) }.filter { it.isNotEmpty() }.distinct()
            loop@ for (l in ls) for (n in names) { l.byName[n]?.let { id = it; how = BY_NAME; break@loop } }
        }
        recs[g.path] = Rec(size, time, hash, id, how, stamp)
        saveRecsSoon()
        return true
    }

    /** The game [id] on the lists of [g]'s systems (only lists already in memory). */
    private fun listGame(g: Game, id: Int): RaGame? {
        val cs = consoles(g) ?: return null
        for (c in cs) lists[c]?.games?.get(id)?.let { return it }
        return null
    }

    /** RetroAchievements for [g] as Twin knows it right now; null = nothing to show. Main thread, memory only. */
    fun status(g: Game): Status? {
        if (!signedIn) return null
        if (consoles(g) == null) return null
        val chosen = choices[g.path]
        val id: Int
        val how: Int
        if (chosen != null) {
            if (chosen <= 0) return null
            id = chosen; how = BY_YOU
        } else {
            val r = recs[g.path] ?: return null
            if (r.id <= 0) return null
            id = r.id; how = r.how
        }
        val p = progress[id]
        if (p != null && p.total <= 0) return null            // no achievements (any more)
        val title = p?.title?.takeIf { it.isNotEmpty() } ?: listGame(g, id)?.title ?: ""
        return Status(id, title, how, p, id in loadingProgress, progressError[id])
    }

    // ---------------------------------------------------------------- your choice (Y → RetroAchievements game)

    /** You chose game [id] for [g] (-1 = none, null = let Twin find it again). */
    fun choose(g: Game, id: Int?) {
        if (id == null) choices.remove(g.path) else choices[g.path] = id
        if (id != null && id > 0) wantProgress(id)
        worker.execute { saveChoices() }
        changed()
    }

    /** Your choice for [g]: a game, -1 = none, null = Twin finds it. */
    fun choice(g: Game): Int? = choices[g.path]

    val choiceCount: Int get() = choices.size

    fun forgetChoices() {
        choices.clear()
        worker.execute { saveChoices() }
        changed()
    }

    /** Games on [g]'s lists with a name like its name, most alike first (worked out on the worker; null until then). */
    fun candidates(g: Game): List<RaGame>? {
        val c = cands
        if (c != null && c.first == g.path) return c.second
        if (candsFor != g.path) {
            candsFor = g.path
            worker.execute {
                val found = try { findCandidates(g) } catch (_: Throwable) { emptyList() }
                main.post { if (candsFor == g.path) { cands = g.path to found; changed() } }
            }
        }
        return null
    }
    private var cands: Pair<String, List<RaGame>>? = null
    private var candsFor: String? = null

    private fun findCandidates(g: Game): List<RaGame> {
        val cs = consoles(g) ?: return emptyList()
        val mine = (words(g.fileTitle) + words(g.title)).toSet()
        if (mine.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<RaGame, Float>>()
        val seen = HashSet<Int>()
        for (c in cs) {
            val l = list(c) ?: continue
            for (rg in l.games.values) {
                if (!seen.add(rg.id)) continue
                val theirs = words(rg.title).toSet()
                if (theirs.isEmpty()) continue
                val common = theirs.count { it in mine }
                if (common == 0) continue
                scored += rg to common.toFloat() / maxOf(mine.size, theirs.size)
            }
        }
        return scored.sortedWith(compareByDescending<Pair<RaGame, Float>> { it.second }.thenBy { it.first.title })
            .take(30).map { it.first }
    }

    // ================================================================ your progress

    private val progress = ConcurrentHashMap<Int, Progress>()
    private val progressError = ConcurrentHashMap<Int, String>()
    private val errorAt = HashMap<Int, Long>()                    // main thread
    private val loadingProgress = HashSet<Int>()                  // main thread
    /** Progress asked for before this is old: you played since (or signed in again). */
    @Volatile private var staleBefore = 0L

    private fun progressFile(id: Int) = File(File(store, "progress"), "$id.json")

    private fun wantProgress(id: Int, fresh: Long = PROGRESS_FRESH) {
        if (!signedIn || id in loadingProgress) return
        val now = System.currentTimeMillis()
        // (The clock was put back: times still to come can't be waited for, or it would ask again and again)
        if (staleBefore > now) staleBefore = now
        val p = progress[id]
        val age = if (p == null) -1L else now - p.at
        if (p != null && p.at >= staleBefore && age >= 0 && age < fresh) return
        val since = now - (errorAt[id] ?: 0L)
        if (since in 0 until 60_000L) return                         // (failed a moment ago: not again at once)
        loadingProgress.add(id)
        val k = key
        val u = who
        net.execute {
            // What was saved last time shows at once (yours only: not once you're signed out or in as someone else)
            if (progress[id] == null && signedIn && who == u) {
                try {
                    val f = progressFile(id)
                    if (f.isFile) progress.putIfAbsent(id, parseProgress(id, f.readText(), f.lastModified()))
                    changed()
                } catch (_: Exception) { }
            }
            var err: String? = null
            var bad = false
            try {
                val text = get("API_GetGameInfoAndUserProgress.php", listOf("g" to "$id", "u" to u, "a" to "1"), k)
                // (a game that's gone from RetroAchievements: an empty list instead of a game)
                if (text.trim() == "[]") throw RaError("Not found on RetroAchievements", notFound = true)
                val got = parseProgress(id, text, System.currentTimeMillis())
                // (Signed out, or in as someone else, while it was asked: not yours, so not kept)
                if (signedIn && who == u) {
                    progress[id] = got
                    // (Couldn't be kept – the phone full? – it still shows now: no error for that)
                    try {
                        progressFile(id).parentFile?.mkdirs()
                        writeFile(progressFile(id), text)
                    } catch (_: Exception) { }
                }
            } catch (e: RaError) {
                if (e.notFound) {
                    // Not on RetroAchievements (any more): no achievements, so nothing shows for it (asked again later)
                    if (signedIn && who == u) progress[id] = Progress(id, "", "", emptyList(), 0, 0, 0, 0, 0, "", System.currentTimeMillis())
                } else {
                    err = e.message
                    bad = e.badKey
                }
            } catch (_: IOException) {
                err = "No connection to RetroAchievements"
            } catch (_: Exception) {
                err = "RetroAchievements gave an answer Twin can't read"
            }
            main.post {
                loadingProgress.remove(id)
                // (Asked with another key or for someone else than who's signed in now: it says nothing about this
                // account, so no error and no "key not accepted" for it; the next look asks again)
                if (signedIn && k == key && who == u) {
                    if (err != null) {
                        progressError[id] = err
                        errorAt[id] = System.currentTimeMillis()
                        if (bad) keyRejected = true
                    } else {
                        progressError.remove(id)
                        errorAt.remove(id)
                        keyRejected = false             // (the key worked)
                    }
                }
                changed()
            }
        }
    }

    /** Ask for [g]'s progress again now (the Achievements page, after an error). Main thread. */
    fun retry(g: Game) {
        val s = status(g) ?: return
        errorAt.remove(s.id)
        progress[s.id]?.let { progress[s.id] = Progress(it.id, it.title, it.console, it.list, it.total, it.earned,
            it.earnedHardcore, it.points, it.earnedPoints, it.award, 0L) }
        wantProgress(s.id)
        changed()
    }

    private fun parseProgress(id: Int, text: String, at: Long): Progress {
        val o = JSONObject(text)
        val list = ArrayList<Ach>()
        fun add(a: JSONObject) {
            list += Ach(a.optInt("ID", 0), str(a, "Title"), str(a, "Description"), a.optInt("Points", 0), str(a, "BadgeName"),
                a.optInt("DisplayOrder", 0), str(a, "DateEarned"), str(a, "DateEarnedHardcore"),
                str(a, "Type").ifEmpty { str(a, "type") })
        }
        // (An object keyed by the achievements' ids; with none, PHP sends an empty list)
        when (val a = o.opt("Achievements")) {
            is JSONObject -> a.keys().forEach { k -> a.optJSONObject(k)?.let { add(it) } }
            is JSONArray -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(it) }
        }
        list.sortWith(compareBy<Ach>({ it.order }, { it.id }))
        val total = if (list.isNotEmpty()) list.size else o.optInt("NumAchievements", 0)
        val earned = if (list.isNotEmpty()) list.count { it.earned } else o.optInt("NumAwardedToUser", 0)
        val hard = if (list.isNotEmpty()) list.count { it.hardcore } else o.optInt("NumAwardedToUserHardcore", 0)
        return Progress(id, str(o, "Title"), str(o, "ConsoleName"), list, total, earned, hard,
            list.sumOf { it.points }, list.filter { it.earned }.sumOf { it.points }, str(o, "HighestAwardKind"), at)
    }

    private fun forgetProgress() {
        progress.clear()
        progressError.clear()
        errorAt.clear()
        // (On the thread that reads and writes them, so none of them is read again once you're signed out or in as
        // someone else; the worker can be busy for a while with a big game file)
        net.execute { File(store, "progress").listFiles()?.forEach { it.delete() } }
    }

    /** Back on Twin's top screen; [played] = a game or app was up there: your progress is asked for again when you look. */
    fun topBack(played: Boolean) {
        if (!played || !signedIn) return
        staleBefore = System.currentTimeMillis()
        profileAt = 0L
    }

    /**
     * Settings → Refresh: the lists are downloaded again when next needed, every game is looked at again (no file is
     * read again unless it changed), and your progress and points are asked for again.
     */
    fun refresh() {
        val now = System.currentTimeMillis()
        listsResetAt = now
        prefs.edit().putLong("listsReset", now).apply()
        listFailAt.clear()
        staleBefore = now
        progressError.clear()
        errorAt.clear()
        checked.clear()
        keyRejected = false
        refreshProfile(force = true)
        changed()
    }

    // ================================================================ pictures (badges, your picture)

    private val bitmaps = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val picLoading = HashSet<String>()                     // main thread
    private val picFailed = HashMap<String, Long>()                // main thread

    /** An achievement's badge (grey when [locked]); null while it loads. Main thread. */
    fun badge(name: String, locked: Boolean): Bitmap? {
        if (name.isEmpty() || !name.all { it.isLetterOrDigit() || it == '_' || it == '-' }) return null
        return picture(if (locked) "Badge/${name}_lock.png" else "Badge/$name.png")
    }

    /** Your picture; null while it loads. Main thread. */
    fun avatar(): Bitmap? = profile?.pic?.trimStart('/')?.takeIf { it.startsWith("UserPic/") }?.let { picture(it) }

    private fun picFile(path: String) = path.trimStart('/').replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun picture(path: String): Bitmap? {
        bitmaps.get(path)?.let { return it }
        if (path in picLoading) return null
        if (System.currentTimeMillis() - (picFailed[path] ?: 0L) < RETRY_AFTER) return null
        picLoading.add(path)
        picNet.execute {
            var bmp: Bitmap? = null
            try {
                val f = File(pics, picFile(path))
                if (!f.isFile) {
                    pics.mkdirs()
                    writeBytes(f, download(MEDIA + path))
                }
                bmp = BitmapFactory.decodeFile(f.path)
                if (bmp == null) f.delete()
            } catch (_: Throwable) { }
            main.post {
                picLoading.remove(path)
                if (bmp != null) bitmaps.put(path, bmp) else picFailed[path] = System.currentTimeMillis()
                changed()
            }
        }
        return null
    }

    /** A game started: its memory goes to the game (the badges load again from their files). */
    fun dropPictures() = bitmaps.evictAll()

    // ================================================================ files (worker thread)

    private fun recsFile() = File(dir, "games.tsv")
    private fun choicesFile() = File(dir, "choices.tsv")
    private val saveRecsRun = Runnable { worker.execute { saveRecs() } }
    private fun saveRecsSoon() { main.removeCallbacks(saveRecsRun); main.postDelayed(saveRecsRun, 3000) }

    private fun loadRecs() {
        try {
            val f = recsFile()
            if (!f.isFile) return
            for (line in f.readLines()) {
                val p = line.split('\t')
                if (p.size < 7) continue
                recs.putIfAbsent(p[0], Rec(p[1].toLongOrNull() ?: continue, p[2].toLongOrNull() ?: continue, p[3],
                    p[4].toIntOrNull() ?: continue, p[5].toIntOrNull() ?: 0, p[6].toLongOrNull() ?: 0L))
            }
        } catch (_: Exception) { }
    }

    private fun saveRecs() {
        val sb = StringBuilder()
        for ((path, r) in recs) {
            if (path.contains('\t') || path.contains('\n')) continue
            sb.append(path).append('\t').append(r.size).append('\t').append(r.time).append('\t').append(r.hash).append('\t')
                .append(r.id).append('\t').append(r.how).append('\t').append(r.stamp).append('\n')
        }
        try { writeFile(recsFile(), sb.toString()) } catch (_: Exception) { }
    }

    private fun loadChoices() {
        try {
            val f = choicesFile()
            if (!f.isFile) return
            for (line in f.readLines()) {
                val i = line.lastIndexOf('\t')
                if (i <= 0) continue
                line.substring(i + 1).toIntOrNull()?.let { choices.putIfAbsent(line.substring(0, i), it) }
            }
        } catch (_: Exception) { }
    }

    private fun saveChoices() {
        val sb = StringBuilder()
        for ((path, id) in choices) {
            if (path.contains('\n')) continue
            sb.append(path).append('\t').append(id).append('\n')
        }
        try { writeFile(choicesFile(), sb.toString()) } catch (_: Exception) { }
    }

    /** Written next to it first, then put in its place (a cut-off write never leaves half a file). */
    private fun writeFile(f: File, text: String) = writeBytes(f, text.toByteArray(Charsets.UTF_8))

    private fun writeBytes(f: File, bytes: ByteArray) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) { tmp.delete(); throw IOException("can't save") } }
    }

    // ================================================================ asking RetroAchievements

    /** GET one of RetroAchievements' API pages with the Web API key [webKey]. The key only ever goes there, over https. */
    private fun get(page: String, params: List<Pair<String, String>>, webKey: String, maxBytes: Int = 8 * 1024 * 1024): String {
        if (webKey.isEmpty()) throw RaError("Sign in to RetroAchievements first", badKey = true)
        val q = (params + ("y" to webKey)).joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        val url = API + page + "?" + q
        require(url.startsWith(API)) { "The key is only sent to RetroAchievements" }
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false            // never along a redirect
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept", "application/json")
            when (val code = c.responseCode) {
                200 -> return c.inputStream.use { read(it, maxBytes) }
                401 -> throw RaError("RetroAchievements didn't accept your Web API key", badKey = true)
                // (Not the key: a 403 can come from the site's firewall; it may work again later)
                403 -> throw RaError("RetroAchievements refused the request (403) – try again later")
                404, 422 -> throw RaError("Not found on RetroAchievements", notFound = true)
                429 -> throw RaError("RetroAchievements is busy – try again in a moment")
                else -> throw RaError("RetroAchievements didn't answer ($code)")
            }
        } finally {
            c.disconnect()
        }
    }

    /** A picture from RetroAchievements' picture server (no key). */
    private fun download(url: String): ByteArray {
        require(url.startsWith(MEDIA))
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", UA)
            if (c.responseCode !in 200..299) throw IOException("picture: ${c.responseCode}")
            return c.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val b = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(b)
                    if (n < 0) break
                    out.write(b, 0, n)
                    if (out.size() > 2 * 1024 * 1024) throw IOException("too big")
                }
                out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }

    private fun read(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val b = ByteArray(32 * 1024)
        while (true) {
            val n = input.read(b)
            if (n < 0) break
            out.write(b, 0, n)
            if (out.size() > maxBytes) throw IOException("answer too big")
        }
        return out.toString("UTF-8")
    }

    /** A text field ("" when it's missing or null). */
    private fun str(o: JSONObject, k: String): String = if (o.isNull(k)) "" else o.optString(k, "")

    // ================================================================ words

    /** "today", "3 days ago", "12 Nov 2026" for RetroAchievements' "2026-11-12 18:04:11" (UTC); "" if unreadable. */
    fun dateText(date: String): String = try {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        f.parse(date)?.time?.let { PlayTime.lastText(it) } ?: ""
    } catch (_: Exception) { "" }

    /** "Mastered", "Completed", "Beaten" or "". */
    fun awardText(award: String): String = when (award) {
        "mastered" -> "Mastered"
        "completed" -> "Completed"
        "beaten-hardcore", "beaten-softcore" -> "Beaten"
        else -> ""
    }

    /** The game's page on retroachievements.org. */
    fun gamePage(id: Int) = "$SITE/game/$id"
}
