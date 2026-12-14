package com.hk.focusguard

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * - Kicks you out of an app once its daily limit is used up.
 * - Counts reels / shorts: it finds the full-screen video pager and counts each time a
 *   different page fills the screen. It only looks at the size of on-screen elements,
 *   never at text, images or anything you type.
 * - Drives the pill around the camera notch.
 */
class BlockerService : AccessibilityService() {
    companion object {
        /** Lets the dashboard refresh the notch pill right after a setting changes. */
        var instance: BlockerService? = null
            private set

        /** Last result of the reels detector, shown on the dashboard for troubleshooting. */
        @Volatile
        var detectorStatus: String = "Waiting for a reels app"
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var currentPkg: String? = null
    private var launchers: Set<String> = emptySet()
    private var lastBlockAt = 0L
    private val warned = HashSet<String>()
    private var overlay: NotchOverlay? = null
    private var timeText = ""

    // Reel detection: identity of the page currently filling the pager
    private var pageId: Int? = null
    private val bounds = Rect()
    private val childBounds = Rect()

    // While a reels app is open, look for a page change every 0.7 s
    private val pagePoll = object : Runnable {
        override fun run() {
            val p = currentPkg
            if (p != null && p in ReelStore.APPS) {
                checkPage(p)
                handler.postDelayed(this, 700L)
            }
        }
    }

    // After a scroll, check again once the swipe has settled
    private val settleCheck = Runnable {
        val p = currentPkg
        if (p != null && p in ReelStore.APPS) checkPage(p)
    }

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
        if (pkg != currentPkg) pageId = null
        currentPkg = pkg
        check(pkg)
        updateOverlay(refreshTime = true)
        handler.removeCallbacks(pagePoll)
        if (pkg in ReelStore.APPS) handler.postDelayed(pagePoll, 700L)
    }

    private fun onScrolled(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in ReelStore.APPS) return
        handler.removeCallbacks(settleCheck)
        handler.postDelayed(settleCheck, 350L)
    }

    /**
     * Finds a scrolling container that covers most of the screen and has one child that
     * fills it completely: that is a reels/shorts video page. When a different page
     * fills it than last time, you swiped to a new video. Feeds never have a child that
     * fills the whole list, so they are ignored.
     */
    private fun checkPage(pkg: String) {
        val root = try { rootInActiveWindow } catch (e: Exception) { null } ?: return
        if (root.packageName?.toString() != pkg) return
        val id = findPageId(root)
        val app = ReelStore.APPS[pkg] ?: pkg
        if (id == null) {
            detectorStatus = "$app · no full-screen video on screen"
            return
        }
        val prev = pageId
        pageId = id
        if (prev != null && prev != id) {
            ReelStore.increment(this, pkg)
            updateOverlay(refreshTime = false)
        }
        detectorStatus = "$app · video page detected ✓"
    }

    private fun findPageId(root: AccessibilityNodeInfo): Int? {
        val screenH = resources.displayMetrics.heightPixels
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 500) {
            val n = queue.removeFirst()
            visited++
            n.getBoundsInScreen(bounds)
            val cls = n.className?.toString() ?: ""
            val listLike = n.isScrollable || cls.contains("RecyclerView") || cls.contains("ViewPager")
            if (listLike && bounds.height() >= screenH * 0.6f) {
                val h = bounds.height()
                for (i in 0 until n.childCount) {
                    val c = n.getChild(i) ?: continue
                    c.getBoundsInScreen(childBounds)
                    if (childBounds.height() >= h * 0.9f && childBounds.width() >= bounds.width() * 0.9f) {
                        return c.hashCode()
                    }
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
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
        handler.removeCallbacks(pagePoll)
        handler.removeCallbacks(settleCheck)
        overlay?.hide()
        instance = null
        super.onDestroy()
    }
}
