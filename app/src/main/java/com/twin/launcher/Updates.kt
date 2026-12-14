package com.twin.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Settings → About → Check for updates: asks GitHub for Twin's newest release. Only when you tap it – never on its own,
 * never in the background, nothing is sent but the request. A newer version: the row opens its page on GitHub (you
 * download the APK there; Twin installs nothing itself).
 */
object Updates {
    const val API_URL = "https://api.github.com/repos/K1M5AN/Twin-Launcher/releases/latest"
    const val PAGE_URL = "https://github.com/K1M5AN/Twin-Launcher/releases/latest"
    /** A release page is opened only on Twin's own GitHub. */
    private const val PAGE_PREFIX = "https://github.com/K1M5AN/Twin-Launcher/"

    enum class State { IDLE, CHECKING, NEWEST, NEWER, NONE, ERROR }

    class Result(val state: State, val version: String? = null, val page: String = PAGE_URL, val error: String? = null)

    @Volatile var state = State.IDLE; private set
    /** The newest version on GitHub ("1.2.0"), once asked. */
    var latest: String? = null; private set
    /** Its page on GitHub. */
    var page: String = PAGE_URL; private set
    /** Why it couldn't check. */
    var error: String? = null; private set

    /** How it asks GitHub: (HTTP code, text). (Swapped in tests.) */
    internal var fetch: (String) -> Pair<Int, String> = ::httpGet
    /** How it opens the page. (Swapped in tests.) */
    internal var open: (Context, String) -> Unit = { c, u -> Launch.openUrl(c, u) }

    private val main = Handler(Looper.getMainLooper())
    /** One low-priority thread, only while asking (it ends 30 s after). */
    private val worker = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r -> Thread({ lowPriority(); r.run() }, "twin-updates") }
        .apply { allowCoreThreadTimeOut(true) }

    /** You tapped the row: a newer version → its page; otherwise ask GitHub (again). [current]: this Twin's version. */
    fun tap(ctx: Context, current: String, redraw: () -> Unit) {
        when (state) {
            State.CHECKING -> return
            State.NEWER -> open(ctx, page)
            else -> check(current, redraw)
        }
    }

    /** Asks GitHub once; [redraw] when it starts and when the answer is in. Main thread. */
    fun check(current: String, redraw: () -> Unit) {
        if (state == State.CHECKING) return
        state = State.CHECKING
        redraw()
        worker.execute {
            val r = try { result(current, fetch(API_URL)) } catch (_: Throwable) { Result(State.ERROR, error = "No connection to GitHub") }
            main.post {
                state = r.state
                latest = r.version
                page = r.page
                error = r.error
                redraw()
            }
        }
    }

    /** What GitHub's answer means for [current]. */
    internal fun result(current: String, answer: Pair<Int, String>): Result {
        val (code, text) = answer
        return when (code) {
            200 -> try {
                val o = org.json.JSONObject(text)
                val tag = o.optString("tag_name", "")
                val url = o.optString("html_url", "")
                val v = versionIn(tag) ?: return Result(State.ERROR, error = "Couldn't read the version on GitHub")
                val page = if (url.startsWith(PAGE_PREFIX)) url else PAGE_URL
                if (newer(v, current)) Result(State.NEWER, v, page) else Result(State.NEWEST, v, page)
            } catch (_: Throwable) { Result(State.ERROR, error = "Couldn't read GitHub's answer") }
            404 -> Result(State.NONE)                                               // no release published yet
            403, 429 -> Result(State.ERROR, error = "GitHub is busy – try again later")
            else -> Result(State.ERROR, error = "GitHub didn't answer ($code)")
        }
    }

    /** The version number in a tag or name: "v1.2.0" → "1.2.0", "Twin Launcher 1.1.8" → "1.1.8"; none → null. */
    internal fun versionIn(s: String): String? = Regex("""\d+(\.\d+)*""").find(s)?.value

    /** True if version [a] is newer than [b] ("1.1.10" > "1.1.9", "1.2" > "1.1.7", "1.2.0" = "1.2"). */
    internal fun newer(a: String, b: String): Boolean {
        val x = parts(a) ?: return false
        val y = parts(b) ?: return true          // (this one's number unknown: show what's there)
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { 0L }
            val q = y.getOrElse(i) { 0L }
            if (p != q) return p > q
        }
        return false
    }

    private fun parts(v: String): List<Long>? = versionIn(v)?.split('.')?.map { it.toLongOrNull() ?: 0L }

    private fun httpGet(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "TwinLauncher")     // (GitHub answers no request without one)
            val code = c.responseCode
            if (code != 200) return code to ""
            // A release's text is small; more than 2 MB is not one
            val text = c.inputStream.use { ins ->
                val buf = java.io.ByteArrayOutputStream()
                val b = ByteArray(16 * 1024)
                while (true) {
                    val n = ins.read(b)
                    if (n < 0) break
                    buf.write(b, 0, n)
                    if (buf.size() > 2 * 1024 * 1024) throw java.io.IOException("too big")
                }
                buf.toString("UTF-8")
            }
            return code to text
        } finally {
            c.disconnect()
        }
    }
}
