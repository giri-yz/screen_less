package com.hk.focusguard

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import java.util.Calendar

/** Measures foreground time per app from raw usage events (more accurate than daily buckets). */
object UsageRepo {
    private const val RESUMED = 1      // ACTIVITY_RESUMED (old name MOVE_TO_FOREGROUND)
    private const val PAUSED = 2       // ACTIVITY_PAUSED  (old name MOVE_TO_BACKGROUND)
    private const val SCREEN_OFF = 16  // SCREEN_NON_INTERACTIVE
    private const val SHUTDOWN = 26    // DEVICE_SHUTDOWN

    fun startOfDay(daysAgo: Int = 0): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, -daysAgo)
        return c.timeInMillis
    }

    fun hasPermission(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Foreground milliseconds per package between [start] and [end]. */
    fun usage(ctx: Context, start: Long, end: Long): Map<String, Long> {
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val totals = HashMap<String, Long>()
        val active = HashMap<String, MutableSet<String>>() // resumed activities per app
        val since = HashMap<String, Long>()                  // when the app came to foreground
        val seen = HashSet<String>()
        val events = usm.queryEvents(start, end) ?: return totals
        val e = UsageEvents.Event()

        fun add(pkg: String, ms: Long) {
            if (ms > 0) totals[pkg] = (totals[pkg] ?: 0L) + ms
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            val cls = e.className ?: ""
            val t = e.timeStamp
            when (e.eventType) {
                RESUMED -> {
                    seen.add(pkg)
                    val set = active.getOrPut(pkg) { HashSet() }
                    if (set.isEmpty()) since[pkg] = t
                    set.add(cls)
                }
                PAUSED -> {
                    val set = active[pkg]
                    if (set == null) {
                        // App was already open when the window started (e.g. across midnight)
                        if (seen.add(pkg)) add(pkg, t - start)
                    } else if (set.remove(cls) && set.isEmpty()) {
                        since.remove(pkg)?.let { add(pkg, t - it) }
                    }
                }
                SCREEN_OFF, SHUTDOWN -> {
                    for ((p, s) in since) add(p, t - s)
                    since.clear()
                    active.clear()
                }
            }
        }
        // Only the most recently opened app is really on screen right now
        since.maxByOrNull { it.value }?.let { add(it.key, end - it.value) }
        return totals
    }

    fun today(ctx: Context): Map<String, Long> = usage(ctx, startOfDay(), System.currentTimeMillis())

    fun usageFor(ctx: Context, pkg: String): Long = today(ctx)[pkg] ?: 0L

    fun launcherPackages(ctx: Context): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        @Suppress("DEPRECATION")
        val list = ctx.packageManager.queryIntentActivities(home, 0)
        return list.map { it.activityInfo.packageName }.toSet()
    }

    /** Packages that should not count as "screen time" or be limitable. */
    fun excludedPackages(ctx: Context): Set<String> =
        launcherPackages(ctx) + setOf("com.android.systemui", ctx.packageName)

    fun totalOf(map: Map<String, Long>, excluded: Set<String>): Long =
        map.filterKeys { it !in excluded }.values.sum()
}
