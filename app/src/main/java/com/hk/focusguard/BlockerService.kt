package com.hk.focusguard

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import kotlin.math.abs

/**
 * - Kicks you out of an app once its daily limit is used up.
 * - Counts reels / shorts swipes from scroll events (it never reads screen content).
 * - Drives the pill around the camera notch.
 */
class BlockerService : AccessibilityService() {
    companion object {
        /** Lets the dashboard refresh the notch pill right after a setting changes. */
        var instance: BlockerService? = null
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var currentPkg: String? = null
    private var launchers: Set<String> = emptySet()
    private var lastBlockAt = 0L
    private val warned = HashSet<String>()
    private var overlay: NotchOverlay? = null
    private var timeText = ""

    // Reel swipe detection state
    private var reelPkg: String? = null
    private var reelIndex = -1
    private var lastSwipeAt = 0L

    // Every 15 s: re-check the limit and refresh the time in the pill
    private val tick = object : Runnable {
        override fun run() {
            currentPkg?.let { check(it) }
            updateOverlay(refreshTime = true)
            handler.postDelayed(this, 15_000L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        launchers = UsageRepo.launcherPackages(this)
        overlay = NotchOverlay(this)
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> onWindowChanged(event)
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> onScrolled(event)
        }
    }

    private fun onWindowChanged(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui") return
        // Ignore keyboards, overlays etc.: only real apps and the home screen
        val isApp = pkg == packageName || pkg in launchers ||
            packageManager.getLaunchIntentForPackage(pkg) != null
        if (!isApp) return
        if (pkg != currentPkg) {
            reelPkg = null
            reelIndex = -1
        }
        currentPkg = pkg
        check(pkg)
        updateOverlay(refreshTime = true)
    }

    private fun onScrolled(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in ReelStore.APPS) return
        if (!isReelSwipe(pkg, event)) return
        ReelStore.increment(this, pkg)
        updateOverlay(refreshTime = false)
    }

    /**
     * A reel/short player shows exactly one full-screen item at a time. So a vertical
     * scroll that settles on a single visible item with a new index counts as one swipe.
     * A normal feed shows several items at once, so it is ignored.
     * Apps that don't report item positions fall back to "scrolled about one screen height".
     */
    private fun isReelSwipe(pkg: String, e: AccessibilityEvent): Boolean {
        if (Build.VERSION.SDK_INT >= 28 && abs(e.scrollDeltaX) > abs(e.scrollDeltaY)) return false
        val from = e.fromIndex
        val to = e.toIndex
        if (from >= 0 && to >= 0) {
            if (to != from) return false
            val counted = pkg == reelPkg && reelIndex >= 0 && from != reelIndex
            reelPkg = pkg
            reelIndex = from
            return counted
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val now = SystemClock.uptimeMillis()
            val h = resources.displayMetrics.heightPixels
            if (abs(e.scrollDeltaY) > h * 0.5f && now - lastSwipeAt > 400L) {
                lastSwipeAt = now
                return true
            }
        }
        return false
    }

    fun updateOverlay(refreshTime: Boolean) {
        val ov = overlay ?: return
        val mode = LimitStore.overlayMode(this)
        val pkg = currentPkg
        val inReels = pkg != null && pkg in ReelStore.APPS
        val visible = mode == 2 || (mode == 1 && inReels)
        if (!visible) {
            ov.hide()
            return
        }
        if (refreshTime || timeText.isEmpty()) {
            timeText = if (UsageRepo.hasPermission(this)) {
                val usage = UsageRepo.today(this)
                val ms = if (inReels && pkg != null) usage[pkg] ?: 0L
                else UsageRepo.totalOf(usage, launchers + setOf("com.android.systemui", packageName))
                fmtDuration(ms)
            } else ""
        }
        ov.show("▶ ${ReelStore.totalToday(this)}", timeText)
    }

    private fun check(pkg: String) {
        if (pkg == packageName || pkg in launchers) return
        val limitMin = LimitStore.get(this, pkg) ?: return
        if (!UsageRepo.hasPermission(this)) return
        val used = UsageRepo.usageFor(this, pkg)
        val limitMs = limitMin * 60_000L
        if (used >= limitMs) {
            block(pkg, used, limitMin)
        } else if (limitMs - used <= 5 * 60_000L) {
            val key = pkg + LimitStore.today()
            if (warned.add(key)) {
                val left = fmtDuration(limitMs - used)
                Toast.makeText(this, "${appLabel(this, pkg)}: $left left today", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun block(pkg: String, used: Long, limitMin: Int) {
        val now = System.currentTimeMillis()
        if (now - lastBlockAt < 800L) return
        lastBlockAt = now
        currentPkg = null
        overlay?.hide()
        performGlobalAction(GLOBAL_ACTION_HOME)
        val i = Intent(this, BlockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(BlockActivity.EXTRA_PKG, pkg)
            .putExtra(BlockActivity.EXTRA_USED, used)
            .putExtra(BlockActivity.EXTRA_LIMIT, limitMin)
        startActivity(i)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        overlay?.hide()
        instance = null
        super.onDestroy()
    }
}
