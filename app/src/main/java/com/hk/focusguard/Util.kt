package com.hk.focusguard

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.TextView

val BG: Int = Color.parseColor("#0F1115")
val CARD: Int = Color.parseColor("#1A1E25")
val BAR: Int = Color.parseColor("#2C333D")
val ACCENT: Int = Color.parseColor("#6EE7B7")
val MUTED: Int = Color.parseColor("#9AA4B2")
val RED: Int = Color.parseColor("#F87171")

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.tv(s: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = s
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

fun fmtDuration(ms: Long): String {
    val m = ms / 60_000L
    return when {
        m < 1 -> "<1m"
        m < 60 -> "${m}m"
        else -> "${m / 60}h ${"%02d".format(m % 60)}m"
    }
}

fun fmtLimit(min: Int): String = if (min == 0) "blocked" else fmtDuration(min * 60_000L)

fun appLabel(ctx: Context, pkg: String): String = try {
    val pm = ctx.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
} catch (e: Exception) {
    pkg
}
