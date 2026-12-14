package com.hk.focusguard

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout

/** Full-screen "time's up" wall. No snooze; it only sends you home. */
class BlockActivity : Activity() {
    companion object {
        const val EXTRA_PKG = "pkg"
        const val EXTRA_USED = "used"
        const val EXTRA_LIMIT = "limit"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: ""
        val used = intent.getLongExtra(EXTRA_USED, 0L)
        val limit = intent.getIntExtra(EXTRA_LIMIT, 0)
        val name = appLabel(this, pkg)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BG)
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        fun center(v: android.widget.TextView) = v.apply { gravity = Gravity.CENTER }

        root.addView(center(tv("⏳", 64f, Color.WHITE)))
        root.addView(center(tv("Time's up", 30f, Color.WHITE, bold = true)))
        val msg = if (limit == 0) "$name is blocked."
        else "You've used $name for ${fmtDuration(used)} today.\nYour limit is ${fmtLimit(limit)}."
        root.addView(center(tv(msg, 16f, MUTED)).apply { setPadding(0, dp(16), 0, 0) })
        root.addView(center(tv("It unlocks at midnight.", 16f, ACCENT, bold = true)).apply {
            setPadding(0, dp(12), 0, 0)
        })
        val btn = Button(this).apply {
            text = "Go to home screen"
            setOnClickListener { goHome() }
        }
        root.addView(btn, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(32) })
        setContentView(root)
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        goHome()
    }
}
