package com.twin.launcher

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * SteamGridDB (https://www.steamgriddb.com) — the only art source we use.
 * Needs your free API key: steamgriddb.com → Profile → Preferences → API.
 *
 *   GET /search/autocomplete/{name}     → games
 *   GET /grids/game/{id}?dimensions=…   → square tiles (512x512, 1024x1024) and box art (600x900 …)
 *   GET /heroes/game/{id}               → backgrounds (1920x620 …)
 *   GET /logos/game/{id}                → logos (transparent PNG)
 */
object Sgdb {
    private const val BASE = "https://www.steamgriddb.com/api/v2"
    /** Where you sign in and press "Generate API Key" (free). */
    const val API_KEY_PAGE = "https://www.steamgriddb.com/profile/preferences/api"

    class Hit(val id: Int, val name: String, val year: String, val verified: Boolean)
    class Grid(val id: Int, val url: String, val thumb: String, val width: Int, val height: Int, val author: String)
    class ApiError(msg: String, val badKey: Boolean = false) : IOException(msg)


    // ---------------------------------------------------------------- settings

    private lateinit var prefs: SharedPreferences

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("twin", Context.MODE_PRIVATE)
        Secret.init(ctx)
        // Older versions saved the key as plain text in "twin": move it into the encrypted vault, then remove it.
        prefs.getString(KEY_NAME, null)?.let { plain ->
            Secret.adopt(KEY_NAME, plain) { prefs.edit().remove(KEY_NAME).apply() }
        }
        Db.init(ctx)
        Art.init(ctx)
    }

    // ---------------------------------------------------------------- matches / misses (SQLite)

    /** What is kept in memory (loaded once, on first use); every change is also written to the database. */
    private class Store(
        val matches: java.util.concurrent.ConcurrentHashMap<String, Db.Match>,
        val misses: MutableSet<String>,
        val noPics: MutableSet<String>,
    )

    private val store: Store by lazy { loadStore() }

    private fun loadStore(): Store {
        val matches = java.util.concurrent.ConcurrentHashMap<String, Db.Match>()
        val misses: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet<String>())
        val noPics: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet<String>())
        try { movePrefsToDb() } catch (_: Throwable) { }      // if this fails, the old data stays and is tried again next start
        try {
            matches.putAll(Db.loadMatches())
            misses.addAll(Db.loadMisses())
            noPics.addAll(Db.loadNoPics())
        } catch (_: Throwable) { }
        return Store(matches, misses, noPics)
    }

    /** Older versions kept these in SharedPreferences (a whole file rewritten on every change): move them once. */
    private fun movePrefsToDb() {
        val all = prefs.all
        val found = HashMap<String, Db.Match>()
        for ((k, v) in all) {
            if (k.startsWith("gid:") && v is Int && v > 0) {
                val key = k.removePrefix("gid:")
                found[key] = Db.Match(v, (all["gname:" + key] as? String).orEmpty())
            }
        }
        val miss = prefs.getStringSet("sgdbMiss", null)
        if (found.isEmpty() && miss.isNullOrEmpty()) return
        Db.importSgdb(found, miss.orEmpty())      // if this fails, the old data stays where it was
        val e = prefs.edit()
        for (k in all.keys) if (k.startsWith("gid:") || k.startsWith("gname:")) e.remove(k)
        e.remove("sgdbMiss")
        e.apply()
    }

    /** The API key lives encrypted in [Secret] (Android Keystore), never as plain text. */
    private const val KEY_NAME = "sgdbKey"
    val apiKey: String get() = Secret.get(KEY_NAME)

    /** Use the key at once and save it encrypted. [done] gets false if this phone couldn't store it safely. */
    fun saveApiKey(key: String, done: (Boolean) -> Unit = {}) = Secret.put(KEY_NAME, key, done)

    val hasKey get() = apiKey.isNotEmpty()

    /** Which of the 4 pictures auto-scrape downloads (all 4 by default). */
    fun autoKind(kind: ArtKind) = prefs.getBoolean("sgdbAuto_" + kind.file, true)
    fun toggleAutoKind(kind: ArtKind) = prefs.edit().putBoolean("sgdbAuto_" + kind.file, !autoKind(kind)).apply()
    private fun autoKinds() = ArtKind.entries.filter { autoKind(it) }

    /** The SteamGridDB game we matched to a ROM, so the picker can open its 4 boxes directly. */
    fun matchedId(g: Game): Int? = store.matches[g.key]?.id?.takeIf { it > 0 }
    fun matchedName(g: Game): String = store.matches[g.key]?.name ?: ""
    fun rememberMatch(g: Game, hit: Hit) {
        if (store.matches[g.key]?.id != hit.id) forgetSearch(g)     // ("not found" / "no picture" were about another game)
        store.matches[g.key] = Db.Match(hit.id, hit.name)
        Db.putMatch(g.key, hit.id, hit.name)
    }
    fun forgetMatch(g: Game) {
        if (store.matches.remove(g.key) != null) Db.removeMatch(g.key)
    }

    /** You renamed [g]: its match, "not found" and "no picture" marks go, so the next search uses the new name. */
    fun forgetSearch(g: Game) {
        forgetMatch(g)
        if (store.misses.remove(g.key)) Db.removeMiss(g.key)
        for (k in ArtKind.entries) noPicKey(g, k).let { if (store.noPics.remove(it)) Db.removeNoPic(it) }
    }

    var autoScrape: Boolean
        get() = prefs.getBoolean("sgdbAuto", false)
        set(v) { prefs.edit().putBoolean("sgdbAuto", v).apply() }

    /** Games auto-scrape couldn't match, so we don't ask again every time. */
    private fun missedNow(): Set<String> = synchronized(store.misses) { HashSet(store.misses) }
    val missedCount: Int get() = store.misses.size
    fun clearMissed() {
        store.misses.clear()
        store.noPics.clear()
        Db.clearMisses()
    }
    private fun noPicKey(g: Game, kind: ArtKind) = g.key + "|" + kind.file
    /** SteamGridDB already said it has no picture of this kind for this game: don't ask again. */
    private fun hasNoPic(g: Game, kind: ArtKind) = noPicKey(g, kind) in store.noPics
    private fun addNoPic(g: Game, kind: ArtKind) {
        val k = noPicKey(g, kind)
        if (store.noPics.add(k)) Db.addNoPic(k)
    }
    private fun addMissed(key: String) {
        if (store.misses.add(key)) Db.addMiss(key)
    }

    // ---------------------------------------------------------------- API

    fun search(term: String): List<Hit> {
        val q = URLEncoder.encode(term.trim(), "UTF-8").replace("+", "%20")
        val arr = getJson("$BASE/search/autocomplete/$q").optJSONArray("data") ?: return emptyList()
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val ts = o.optLong("release_date", 0L)
            val year = if (ts > 0) java.util.Calendar.getInstance().apply { timeInMillis = ts * 1000 }.get(java.util.Calendar.YEAR).toString() else ""
            Hit(o.getInt("id"), o.optString("name"), year, o.optBoolean("verified"))
        }
    }

    /** Pictures of one kind for a SteamGridDB game, best first. */
    fun assets(gameId: Int, kind: ArtKind): List<Grid> =
        assetsOrNull(gameId, kind) ?: throw ApiError("SteamGridDB is busy, try again later")

    /** Like [assets], but null when SteamGridDB couldn't answer (busy, server error): that is not "no pictures". */
    private fun assetsOrNull(gameId: Int, kind: ArtKind): List<Grid>? {
        val (type, dims) = when (kind) {
            ArtKind.SQUARE -> "grids" to "512x512,1024x1024"
            ArtKind.BOX -> "grids" to "600x900,342x482,660x930"
            ArtKind.HERO -> "heroes" to ""
            ArtKind.LOGO -> "logos" to ""
        }
        val q = StringBuilder("types=static&nsfw=false&humor=false")
        if (dims.isNotEmpty()) q.append("&dimensions=").append(dims)
        val json = try { getJson("$BASE/$type/game/$gameId?$q") } catch (e: ApiError) {
            if (e.badKey) throw e else return null
        }
        val arr = json.optJSONArray("data") ?: return emptyList()
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Grid(o.getInt("id"), o.getString("url"), o.optString("thumb", o.getString("url")),
                o.optInt("width"), o.optInt("height"), o.optJSONObject("author")?.optString("name").orEmpty())
        }
    }

    fun download(url: String): ByteArray {
        val c = open(url, auth = false)
        try {
            if (c.responseCode !in 200..299) throw ApiError("Download failed (${c.responseCode})")
            return c.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                input.copyTo(out)
                out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String, auth: Boolean): HttpURLConnection {
        // The key is only ever sent to SteamGridDB's own API (https), and never follows a redirect elsewhere.
        if (auth) require(url.startsWith("$BASE/")) { "The API key is only sent to SteamGridDB" }
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "TwinLauncher/0.9 (Android)")
        if (auth) {
            c.instanceFollowRedirects = false
            c.setRequestProperty("Authorization", "Bearer $apiKey")
        }
        return c
    }

    private fun getJson(url: String, retry: Boolean = true): JSONObject {
        if (!hasKey) throw ApiError("Add your SteamGridDB API key first", badKey = true)
        val c = open(url, auth = true)
        try {
            when (val code = c.responseCode) {
                in 200..299 -> return JSONObject(c.inputStream.bufferedReader().readText())
                401, 403 -> throw ApiError("SteamGridDB didn't accept the API key", badKey = true)
                429 -> {
                    if (!retry) throw ApiError("SteamGridDB is busy, try again later")
                    Thread.sleep(5_000)
                    return getJson(url, retry = false)
                }
                else -> throw ApiError("SteamGridDB error ($code)")
            }
        } finally {
            c.disconnect()
        }
    }

    /** Pick the best game from search results: same name first, then verified, then the first. */
    fun bestMatch(title: String, hits: List<Hit>): Hit? {
        fun n(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val t = n(title)
        return hits.firstOrNull { n(it.name) == t } ?: hits.firstOrNull { it.verified } ?: hits.firstOrNull()
    }

    // ---------------------------------------------------------------- automatic scraping

    object Auto {
        // Low priority: downloading and making pictures never takes the CPU from a game
        private val worker = Executors.newSingleThreadExecutor { r -> Thread({ lowPriority(); r.run() }, "twin-sgdb-auto") }
        private val main = Handler(Looper.getMainLooper())
        @Volatile var running = false; private set
        @Volatile private var stop = false
        /** Waiting: a game or app is on the top screen (it goes on when Twin's top screen is back). */
        @Volatile var paused = false; private set
        var done = 0; private set
        var total = 0; private set
        var found = 0; private set
        var message = ""; private set

        val status: String get() = when {
            running && paused -> "Paused while the top screen is in use – $done / $total  (tap to stop)"
            running -> "Scraping $done / $total…  (tap to stop)"
            message.isNotEmpty() -> message
            else -> ""
        }

        /** Find the missing pictures (of the kinds turned on) for every game. */
        fun start(games: List<Game>, retryMissed: Boolean = false) {
            if (running) return
            if (!hasKey) { message = "Add your API key first"; LauncherState.refreshUi(); return }
            if (retryMissed) clearMissed()
            running = true
            stop = false
            done = 0; found = 0; total = 0
            message = ""
            LauncherState.refreshUi()
            val skip = missedNow()
            val kinds = autoKinds()
            worker.execute {
                val todo = games.filter { g -> g.key !in skip && kinds.any { !hasNoPic(g, it) && !Art.has(g, it) } }
                total = todo.size
                post()
                var error: String? = null
                for (g in todo) {
                    if (!waitForTop()) break
                    try {
                        if (scrapeOne(g, kinds)) found++ else addMissed(g.key)
                    } catch (e: ApiError) {
                        if (e.badKey) { error = e.message; break }
                    } catch (e: IOException) {
                        error = "No connection to SteamGridDB"
                        break
                    } catch (_: Exception) {
                    }
                    done++
                    post()
                    Thread.sleep(250)   // be nice to the free API
                }
                main.post {
                    running = false
                    paused = false
                    message = error ?: (if (stop) "Stopped – " else "Done – ") + counted(found, "game") + " updated"
                    LauncherState.refreshUi()
                }
            }
        }

        fun stop() { stop = true }

        /** A game or app is on the top screen: no downloads or picture work while you play. False: stopped meanwhile. */
        private fun waitForTop(): Boolean {
            if (!LauncherState.topBusy) return !stop
            paused = true; post()
            while (!stop && LauncherState.topBusy) Thread.sleep(1000)
            paused = false; post()
            return !stop
        }

        /** The count only shows in Settings: just that is drawn again (not both screens after every game). */
        private fun post() = main.post { OptionsView.host?.invalidate() }

        /** Returns true if the game was found on SteamGridDB (even if some pictures don't exist). */
        private fun scrapeOne(g: Game, kinds: List<ArtKind>): Boolean {
            val id = matchedId(g) ?: run {
                var hits = search(g.title)
                if (hits.isEmpty()) {
                    // "Zelda: Minish Cap" → "Zelda", "Game - Subtitle" → "Game"
                    val short = g.title.split(":", " - ").first().trim()
                    if (short.isNotEmpty() && short != g.title) hits = search(short)
                }
                val hit = bestMatch(g.title, hits) ?: return false
                rememberMatch(g, hit)
                hit.id
            }
            for (kind in kinds) {
                if (!waitForTop()) break            // (a game may have started since the last picture)
                if (hasNoPic(g, kind) || Art.has(g, kind)) continue
                val list = assetsOrNull(id, kind) ?: continue          // couldn't ask (busy): try again next time
                if (list.isEmpty()) { addNoPic(g, kind); continue }   // really none: remembered, not asked again
                // (None of them can be used: remembered too. A download that failed is tried again next time)
                if (runCatching { saveBest(g, kind, list) }.getOrNull() == false) addNoPic(g, kind)
                Thread.sleep(150)
            }
            return true
        }

        /** "Auto-fill": the best picture for each empty box of one game (used by the picker). */
        fun fillGame(g: Game, id: Int): Int {
            var n = 0
            for (kind in ArtKind.entries) {
                if (Art.has(g, kind)) continue
                val list = assetsOrNull(id, kind) ?: continue
                if (runCatching { saveBest(g, kind, list) }.getOrDefault(false)) n++
            }
            return n
        }

        /**
         * Saves the best picture of [list]. One that can't be used (empty, not a picture): the next one, up to 4.
         * (You picked one yourself while it was downloading: yours stays.)
         */
        private fun saveBest(g: Game, kind: ArtKind, list: List<Grid>): Boolean =
            list.take(4).any { val bytes = download(it.url); Art.has(g, kind) || Art.save(g, kind, bytes) }
    }
}
