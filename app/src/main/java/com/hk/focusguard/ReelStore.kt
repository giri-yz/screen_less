package com.hk.focusguard

import android.content.Context

/** Counts reels / shorts swiped per app per day (kept for 7 days, encrypted). */
object ReelStore {
    val APPS: Map<String, String> = linkedMapOf(
        "com.instagram.android" to "Instagram",
        "com.google.android.youtube" to "YouTube",
        "com.facebook.katana" to "Facebook",
        "com.snapchat.android" to "Snapchat",
        "in.mohalla.video" to "Moj",
        "com.eterno.shortvideos" to "Josh",
        "in.mohalla.sharechat" to "ShareChat",
        "com.zhiliaoapp.musically" to "TikTok",
    )

    private fun key(day: String, pkg: String) = "r_${day}_$pkg"

    fun increment(ctx: Context, pkg: String) {
        val d = LimitStore.today()
        val cutoff = LimitStore.day(-7)
        SecureStore.edit(ctx) { o ->
            val k = key(d, pkg)
            o.put(k, o.optInt(k, 0) + 1)
            val old = o.keys().asSequence()
                .filter { it.startsWith("r_") && it.length > 10 && it.substring(2, 10) < cutoff }
                .toList()
            old.forEach { o.remove(it) }
        }
    }

    /** Today's count per app (only apps with at least one swipe). */
    fun today(ctx: Context): Map<String, Int> {
        val d = LimitStore.today()
        return APPS.keys.associateWith { SecureStore.getInt(ctx, key(d, it), 0) }.filterValues { it > 0 }
    }

    fun totalToday(ctx: Context): Int = today(ctx).values.sum()
}
