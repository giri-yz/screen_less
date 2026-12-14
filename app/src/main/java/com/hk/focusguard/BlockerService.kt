package com.hk.focusguard

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** Watches which app is in the foreground and kicks you out once its daily limit is used up. */
class BlockerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var currentPkg: String? = null
    private var launchers: Set<String> = emptySet()
    private var lastBlockAt = 0L
    private val warned = HashSet<String>()

    // Re-check every 15 s while you stay inside one app
    private val tick = object : Runnable {
        override fun run() {
            currentPkg?.let { check(it) }
            handler.postDelayed(this, 15_000L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        launchers = UsageRepo.launcherPackages(this)
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui") return
        // Ignore keyboards, overlays etc.: only real apps and the home screen
        val isApp = pkg == packageName || pkg in launchers ||
            packageManager.getLaunchIntentForPackage(pkg) != null
        if (!isApp) return
        currentPkg = pkg
        check(pkg)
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
        super.onDestroy()
    }
}
