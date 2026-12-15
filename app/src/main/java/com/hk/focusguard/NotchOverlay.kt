package com.hk.focusguard

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Small black pill just under the front camera: reels count on the left, time on the right.
 * Uses "Display over other apps" (no Accessibility). It ignores touches and is slightly
 * transparent, which Android requires for touches to pass through to the app below.
 */
class NotchOverlay(private val ctx: Context) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private var left: TextView? = null
    private var right: TextView? = null

    fun show(leftText: String, rightText: String) {
        if (!Settings.canDrawOverlays(ctx)) {
            hide()
            return
        }
        if (root == null) create()
        left?.text = leftText
        right?.text = rightText
    }

    fun hide() {
        val v = root ?: return
        try {
            wm.removeView(v)
        } catch (e: Exception) {
        }
        root = null
    }

    private fun statusBarHeight(): Int {
        val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) ctx.resources.getDimensionPixelSize(id) else ctx.dp(24)
    }

    private fun topCutout(): Rect? {
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            val metrics = wm.currentWindowMetrics
            val screenW = metrics.bounds.width()
            metrics.windowInsets.displayCutout?.boundingRects
                ?.firstOrNull { it.top <= 0 && it.width() < screenW / 2 }
        } catch (e: Exception) {
            null
        }
    }

    private fun create() {
        val pillH = ctx.dp(26)
        val sideW = ctx.dp(58)
        val l = TextView(ctx).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            maxLines = 1
        }
        val r = TextView(ctx).apply {
            setTextColor(ACCENT)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            maxLines = 1
        }
        val dot = View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#2A3140"))
            }
        }
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(10), 0, ctx.dp(10), 0)
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = pillH / 2f
            }
            addView(l, LinearLayout.LayoutParams(sideW, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(dot, LinearLayout.LayoutParams(ctx.dp(6), ctx.dp(6)).apply {
                leftMargin = ctx.dp(8)
                rightMargin = ctx.dp(8)
            })
            addView(r, LinearLayout.LayoutParams(sideW, LinearLayout.LayoutParams.MATCH_PARENT))
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            pillH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = statusBarHeight() + ctx.dp(4)
        lp.alpha = 0.8f // Android 12+ only lets touches pass through overlays at 80% opacity or less
        val cut = topCutout()
        if (cut != null) lp.x = cut.centerX() - ctx.resources.displayMetrics.widthPixels / 2
        try {
            wm.addView(pill, lp)
            root = pill
            left = l
            right = r
        } catch (e: Exception) {
            root = null
        }
    }
}
