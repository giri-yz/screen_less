package com.hk.focusguard

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Daily limits in minutes (0 = block completely).
 * Hard mode: tightening a limit applies immediately; loosening or removing
 * one is only scheduled and takes effect from tomorrow.
 */
object LimitStore {
    private fun prefs(c: Context): SharedPreferences =
        c.getSharedPreferences("limits", Context.MODE_PRIVATE)

    fun today(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    private fun applyPending(c: Context, pkg: String) {
        val p = prefs(c)
        if (!p.contains("p_$pkg")) return
        val setOn = p.getString("pd_$pkg", "") ?: ""
        if (setOn < today()) {
            val v = p.getInt("p_$pkg", -1)
            val ed = p.edit()
            if (v < 0) ed.remove("l_$pkg") else ed.putInt("l_$pkg", v)
            ed.remove("p_$pkg").remove("pd_$pkg").apply()
        }
    }

    /** Current limit in minutes, or null if the app has no limit. */
    fun get(c: Context, pkg: String): Int? {
        applyPending(c, pkg)
        val v = prefs(c).getInt("l_$pkg", -1)
        return if (v < 0) null else v
    }

    /** Scheduled change for tomorrow: null = none, -1 = remove limit, else minutes. */
    fun pending(c: Context, pkg: String): Int? {
        val p = prefs(c)
        return if (p.contains("p_$pkg")) p.getInt("p_$pkg", -1) else null
    }

    /** @param minutes null removes the limit. @return true if applied now, false if scheduled. */
    fun set(c: Context, pkg: String, minutes: Int?): Boolean {
        val cur = get(c, pkg)
        val ed = prefs(c).edit()
        val immediate = cur == null || (minutes != null && minutes <= cur)
        if (immediate) {
            if (minutes == null) ed.remove("l_$pkg") else ed.putInt("l_$pkg", minutes)
            ed.remove("p_$pkg").remove("pd_$pkg")
        } else {
            ed.putInt("p_$pkg", minutes ?: -1).putString("pd_$pkg", today())
        }
        ed.apply()
        return immediate
    }
}
