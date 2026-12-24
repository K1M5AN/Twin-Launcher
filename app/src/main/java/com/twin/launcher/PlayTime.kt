package com.twin.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

/**
 * Play time per game (like NeoStation): total time played, when you last played, and how often.
 *
 * How it's measured: the clock starts when a game opens on the top screen and stops when the
 * launcher comes back up there. Time with the screen off doesn't count. Very short starts (the
 * emulator closed right away) don't count either. The running session is saved, so it still
 * counts if Android closes the launcher in the background while you play.
 *
 * Real time (optional): if you give Twin "Usage access" in Android's settings, the time the emulator was
 * really on screen is used instead (see [UsageTime]). Without it, or when Android has nothing for that app,
 * the timer above is used.
 *
 * Everything is kept in the database (see [Db]); what screens ask for is read from memory, so
 * drawing never waits for the disk. Older versions used SharedPreferences: see [movePrefsToDb].
 */
object PlayTime {

    private const val MIN_SESSION = 10_000L               // shorter than this: didn't really play
    private const val OPEN_MS = 30_000L                   // a game that hasn't covered Twin by then didn't open
    private const val MAX_SESSION = 12 * 60 * 60_000L     // left running overnight: count 12 h at most

    /** Loaded once at start; every change is also written to the database. Keyed like [Item.key]. */
    private val stats = ConcurrentHashMap<String, Db.Played>()
    private var session: Db.Session? = null
    @Volatile private var ready = false
    private lateinit var appCtx: Context

    /** Usage access is on (kept up to date by [refreshUsageAccess], so drawing never asks Android). */
    @Volatile var usageAllowed = false; private set

    /** Looks again whether Usage access is on (you may have just turned it on or off). True if that changed. */
    fun refreshUsageAccess(): Boolean {
        if (!ready) return false
        val was = usageAllowed
        usageAllowed = UsageTime.allowed(appCtx)
        return was != usageAllowed
    }

    fun init(ctx: Context) {
        if (ready) return
        val app = ctx.applicationContext
        appCtx = app
        Db.init(app)
        try { movePrefsToDb(app) } catch (_: Throwable) { }   // if this fails, the old data stays and is tried again next start
        try {
            stats.putAll(Db.loadPlayTime())
            // A session left over from an earlier run (Android or you closed the launcher while a game was open):
            // it still counts if it is recent. One older than the longest session we accept can't be trusted
            // (the screen-off time while the launcher wasn't running is unknown), so it is dropped, not credited.
            val left = Db.loadSession()
            if (left != null && now - left.start > MAX_SESSION) {
                Db.clearSession()
            } else {
                session = left
            }
        } catch (_: Throwable) { }
        ready = true
        usageAllowed = UsageTime.allowed(app)
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SHUTDOWN)      // (switched off with a game open: that time isn't played either)
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(screen, f)
        } catch (_: Exception) { }
    }

    /** Older versions kept play time in SharedPreferences ("playtime": t: / l: / n: per game, s: for the session): move it once. */
    private fun movePrefsToDb(ctx: Context) {
        val old = ctx.getSharedPreferences("playtime", Context.MODE_PRIVATE)
        val all = old.all
        if (all.isEmpty()) return
        val found = HashMap<String, Db.Played>()
        val keys = all.keys.filter { k -> k.length > 2 && (k.startsWith("t:") || k.startsWith("l:") || k.startsWith("n:")) }
            .map { it.substring(2) }.toSet()
        for (k in keys) {
            val total = all["t:$k"] as? Long ?: 0L
            val last = all["l:$k"] as? Long ?: 0L
            val count = all["n:$k"] as? Int ?: 0
            if (total > 0L || last > 0L || count > 0) found[k] = Db.Played(total, last, count)
        }
        val running = (all["s:key"] as? String)?.let { key ->
            Db.Session(key, all["s:start"] as? Long ?: now, all["s:off"] as? Long ?: 0L,
                all["s:offSince"] as? Long ?: 0L, all["s:left"] as? Boolean ?: false)
        }
        Db.importPlayTime(found, running)          // if this fails, the old file stays where it was
        ctx.deleteSharedPreferences("playtime")
    }

    // ---------------------------------------------------------------- totals

    fun total(key: String): Long = stats[key]?.total ?: 0L
    fun last(key: String): Long = stats[key]?.last ?: 0L
    fun count(key: String): Int = stats[key]?.count ?: 0

    // ---------------------------------------------------------------- the running session

    private val now get() = System.currentTimeMillis()

    /** Keeps the running session in memory and in the database (null = none is running). */
    private fun setSession(s: Db.Session?) {
        session = s
        if (s != null) Db.putSession(s) else Db.clearSession()
    }

    /** A game just opened. [topAlreadyCovered] = something else was already on the top screen. */
    @Synchronized
    fun start(key: String, topAlreadyCovered: Boolean, pkg: String = "") {
        if (!ready) return
        finish()                                   // switching games: the old one stops here
        setSession(Db.Session(key, now, 0L, 0L, topAlreadyCovered, pkg))
    }

    /** The launcher's top screen went behind something (the game opened). */
    @Synchronized
    fun topCovered() {
        main.removeCallbacks(ending)
        val s = session ?: return
        // (Covered only much later: the game never came up, this is something else)
        if (!s.covered) setSession(if (now - s.start > OPEN_MS) null else s.copy(covered = true))
    }

    /** The launcher's top screen is back: the game was closed or left. Count the time. */
    fun topBack() {
        val changed = refreshUsageAccess()         // (coming back from Android's settings page)
        main.removeCallbacks(ending)
        val s = session
        if (s != null && s.covered && now - s.start < MIN_SESSION) {
            // Too short to count. Not over at once: some emulators open in steps, and Twin can show for an instant in between
            main.postDelayed(ending, 300L)
            if (changed) LauncherState.refreshUi()
            return
        }
        val counted = finish()
        if (counted || changed) LauncherState.refreshUi()
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val ending = Runnable { finish() }

    /** How long [key]'s running session has gone, without the time the screen was off (null: it isn't the one running). */
    @Synchronized
    fun runningMs(key: String): Long? {
        val s = session ?: return null
        if (s.key != key) return null
        val t = now
        val off = s.off + (if (s.offSince > 0L) t - s.offSince else 0L)
        return (t - s.start - off).coerceIn(0L, MAX_SESSION)
    }

    /** Ends the session. Returns true if time was added. */
    @Synchronized
    private fun finish(): Boolean {
        val s = session ?: return false
        val t = now
        var off = s.off
        if (s.offSince > 0L) off += t - s.offSince
        val estimate = (t - s.start - off).coerceIn(0L, MAX_SESSION)
        setSession(null)
        // With Usage access: how long the emulator was really on screen (null / 0 = Android has nothing: use the timer).
        val real = if (s.pkg.isNotEmpty() && UsageTime.allowed(appCtx)) {
            UsageTime.onScreen(appCtx, s.pkg, s.start, t)?.takeIf { it > 0L }?.coerceAtMost(MAX_SESSION)
        } else null
        val played = real ?: estimate
        // The game never covered the launcher (it didn't open) or closed at once: don't count it.
        val counts = (real != null || s.covered) && played >= MIN_SESSION
        if (counts) {
            val was = stats[s.key]
            val p = Db.Played((was?.total ?: 0L) + played, t, (was?.count ?: 0) + 1)
            stats[s.key] = p
            Db.putPlayTime(s.key, p)
        }
        return counts
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { onScreen(i.action) }
    }

    @Synchronized
    private fun onScreen(action: String?) {
        val s = session ?: return
        when (action) {
            Intent.ACTION_SCREEN_OFF, Intent.ACTION_SHUTDOWN ->
                if (s.offSince == 0L) setSession(s.copy(offSince = now))
            Intent.ACTION_SCREEN_ON ->
                if (s.offSince > 0L) setSession(s.copy(off = s.off + (now - s.offSince), offSince = 0L))
        }
    }

    // ---------------------------------------------------------------- words

    /** "2 h 15 min", "25 min", "Less than a minute". */
    fun totalText(ms: Long): String {
        val min = ms / 60_000L
        return when {
            min < 1 -> "Less than a minute"
            min < 60 -> "$min min"
            min < 100 * 60 -> if (min % 60 == 0L) "${min / 60} h" else "${min / 60} h ${min % 60} min"
            else -> "${min / 60} h"
        }
    }
    /** The same in the middle of a sentence ("Played less than a minute"). */
    fun inText(ms: Long) = totalText(ms).replaceFirstChar { it.lowercaseChar() }

    /** "today", "yesterday", "3 days ago", "2 weeks ago", "12 Nov 2026". */
    fun lastText(time: Long): String {
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val days = if (time >= today) 0L else (today - time) / 86_400_000L + 1
        return when {
            days == 0L -> "today"
            days == 1L -> "yesterday"
            days < 7 -> "$days days ago"
            days < 28 -> "${days / 7} week${if (days / 7 > 1) "s" else ""} ago"
            else -> java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(time))
        }
    }
}
