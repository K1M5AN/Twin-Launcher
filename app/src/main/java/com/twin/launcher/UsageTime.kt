package com.twin.launcher

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * Real play time from Android's own usage records (like NeoStation): how long an emulator app was
 * really on screen. It needs the "Usage access" permission, which Android only lets you give in
 * Settings. Without it Twin keeps using its own timer (see [PlayTime]). Only the one app Twin just
 * opened is asked about, and nothing leaves the phone.
 */
object UsageTime {
    /** True when Usage access is on for Twin. */
    fun allowed(ctx: Context): Boolean = try {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        ops != null && ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) {
        false
    }

    /**
     * Which of [pkg]'s screens (activities) are up, after Android's records between [from] and [to]: one that started
     * is up until it stops (a pause alone isn't leaving: the other screen got a touch). Each screen's last record
     * wins in [up] (screen → up), so reading a stretch that overlaps the one before changes nothing it already knew.
     * False if Android can't tell.
     */
    fun track(ctx: Context, pkg: String, from: Long, to: Long, up: HashMap<String, Boolean>): Boolean {
        if (pkg.isEmpty() || to <= from) return false
        return try {
            val usage = ctx.getSystemService(UsageStatsManager::class.java) ?: return false
            val events = usage.queryEvents(from, to) ?: return false
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.packageName != pkg) continue
                when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> up[e.className ?: ""] = true
                    UsageEvents.Event.ACTIVITY_STOPPED -> up[e.className ?: ""] = false
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /** The app (not Twin) that came up last in the last [ms], or null if there was none or Android can't tell. */
    fun lastUp(ctx: Context, ms: Long): String? = try {
        val now = System.currentTimeMillis()
        val events = ctx.getSystemService(UsageStatsManager::class.java)?.queryEvents(now - ms, now)
        val e = UsageEvents.Event()
        var pkg: String? = null
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && e.packageName != ctx.packageName) pkg = e.packageName
        }
        pkg
    } catch (_: Exception) {
        null
    }

    /**
     * Milliseconds the app [pkg] had a screen up between [from] and [to], or null if that can't be told.
     * An app can have several screens (activities); the clock runs while at least one is up.
     */
    fun onScreen(ctx: Context, pkg: String, from: Long, to: Long): Long? {
        if (pkg.isEmpty() || to <= from) return null
        return try {
            val usage = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
            val events = usage.queryEvents(from, to) ?: return null
            val e = UsageEvents.Event()
            val up = HashSet<String>()          // this app's screens that are up right now
            var since = 0L
            var total = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.packageName != pkg) continue
                when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        if (up.isEmpty()) since = e.timeStamp
                        up.add(e.className ?: "")
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED -> {
                        if (up.remove(e.className ?: "") && up.isEmpty()) total += (e.timeStamp - since).coerceAtLeast(0L)
                    }
                }
            }
            if (up.isNotEmpty()) total += (to - since).coerceAtLeast(0L)     // still on screen at the end
            total
        } catch (_: Exception) {
            null
        }
    }
}
