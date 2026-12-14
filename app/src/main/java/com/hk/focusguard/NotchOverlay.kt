package com.hk.focusguard

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A small black pill wrapped around the front camera, like a "dynamic island":
 * reels count on the left of the camera, time on the right.
 * Uses an accessibility overlay, so no "draw over other apps" permission is needed.
 * It ignores touches, so it never blocks taps on the status bar.
 */
class NotchOverlay(private val svc: AccessibilityService) {
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private var left: TextView? = null
    private var right: TextView? = null

    fun show(leftText: String, rightText: String) {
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
        val id = svc.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) svc.resources.getDimensionPixelSize(id) else svc.dp(24)
    }

    /** The camera hole / notch at the top of the screen, if Android reports one. */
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
        val ctx: Context = svc
        val sbh = statusBarHeight()
        val cut = topCutout()
        val gap = if (cut != null) cut.width() + ctx.dp(10) else ctx.dp(32)
        val screenW = svc.resources.displayMetrics.widthPixels
        val sideW = ctx.dp(62)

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
        val pillH = (sbh * 0.85f).toInt()
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(10), 0, ctx.dp(10), 0)
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = pillH / 2f
            }
            addView(l, LinearLayout.LayoutParams(sideW, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(View(ctx), LinearLayout.LayoutParams(gap, 1))
            addView(r, LinearLayout.LayoutParams(sideW, LinearLayout.LayoutParams.MATCH_PARENT))
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            pillH,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = (sbh - pillH) / 2
        if (cut != null) lp.x = cut.centerX() - screenW / 2
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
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
