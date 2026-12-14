package com.hk.focusguard

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Daily limits in minutes (0 = block completely), stored encrypted.
 * Hard mode: tightening a limit applies immediately; loosening or removing
 * one is only scheduled and takes effect from tomorrow.
 */
object LimitStore {
    /** Day as yyyyMMdd; offset -1 = yesterday. */
    fun day(offset: Int = 0): String {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, offset)
        return SimpleDateFormat("yyyyMMdd", Locale.US).format(c.time)
    }

    fun today(): String = day(0)

    private fun applyPending(c: Context, pkg: String) {
        if (!SecureStore.has(c, "p_$pkg")) return
        val setOn = SecureStore.getString(c, "pd_$pkg", "")
        if (setOn < today()) {
            val v = SecureStore.getInt(c, "p_$pkg", -1)
            SecureStore.edit(c) { o ->
                if (v < 0) o.remove("l_$pkg") else o.put("l_$pkg", v)
                o.remove("p_$pkg")
                o.remove("pd_$pkg")
            }
        }
    }

    /** Current limit in minutes, or null if the app has no limit. */
    fun get(c: Context, pkg: String): Int? {
        applyPending(c, pkg)
        val v = SecureStore.getInt(c, "l_$pkg", -1)
        return if (v < 0) null else v
    }

    /** Scheduled change for tomorrow: null = none, -1 = remove limit, else minutes. */
    fun pending(c: Context, pkg: String): Int? =
        if (SecureStore.has(c, "p_$pkg")) SecureStore.getInt(c, "p_$pkg", -1) else null

    /** @param minutes null removes the limit. @return true if applied now, false if scheduled. */
    fun set(c: Context, pkg: String, minutes: Int?): Boolean {
        val cur = get(c, pkg)
        val immediate = cur == null || (minutes != null && minutes <= cur)
        SecureStore.edit(c) { o ->
            if (immediate) {
                if (minutes == null) o.remove("l_$pkg") else o.put("l_$pkg", minutes)
                o.remove("p_$pkg")
                o.remove("pd_$pkg")
            } else {
                o.put("p_$pkg", minutes ?: -1)
                o.put("pd_$pkg", today())
            }
        }
        return immediate
    }

    // Notch counter: 0 = off, 1 = only inside reels/shorts apps, 2 = always
    fun overlayMode(c: Context): Int = SecureStore.getInt(c, "s_overlay", 1)

    fun setOverlayMode(c: Context, mode: Int) = SecureStore.edit(c) { it.put("s_overlay", mode) }
}
