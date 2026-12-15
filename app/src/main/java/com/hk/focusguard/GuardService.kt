package com.hk.focusguard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast

/**
 * The app blocker. Runs as a foreground service and checks once a second which app is open
 * (from Android's usage events). No Accessibility needed, so payment apps like Google Pay
 * keep working. The block screen is shown using "Display over other apps".
 *
 * It also counts reels/shorts without Accessibility: every new video starts a new
 * sound player, and Android tells any app when players start (not what they play).
 * While a reels app is on screen, each new player = one video.
 */
class GuardService : Service() {
    companion object {
        private const val CHANNEL = "guard"
        private const val NOTIF_ID = 1

        /** Payment apps: the notch pill always hides here. */
        val PAYMENT_APPS = setOf(
            "com.google.android.apps.nbu.paisa.user", // Google Pay
            "com.phonepe.app",
            "net.one97.paytm",
            "in.org.npci.upiapp", // BHIM
            "in.amazon.mShop.android.shopping",
            "com.dreamplug.androidapp", // CRED
        )

        var instance: GuardService? = null
            private set

        @Volatile
        var detectorStatus: String = "Waiting for a reels app"
            private set

        fun start(ctx: Context) {
            if (!UsageRepo.hasPermission(ctx)) return
            try {
                ctx.startForegroundService(Intent(ctx, GuardService::class.java))
            } catch (e: Exception) {
                // Not allowed to start right now (e.g. app in background); it starts next time
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var fgPkg: String? = null
    private var queryFrom = 0L
    private var launchers: Set<String> = emptySet()
    private var cachedPkg: String? = null
    private var cachedUsed = 0L
    private var cachedAt = 0L
    private var lastBlockAt = 0L
    private val warned = HashSet<String>()

    // Reels counting through audio players
    private var audioCb: AudioManager.AudioPlaybackCallback? = null
    private var activeIds: Set<Int> = emptySet()
    private var lastCountAt = 0L

    // Notch pill
    private var overlay: NotchOverlay? = null
    private var lastFg: String? = null
    private var timeText = ""
    private var timeAt = 0L

    private val loop = object : Runnable {
        override fun run() {
            try {
                tick()
            } catch (e: Exception) {
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        launchers = UsageRepo.launcherPackages(this)
        queryFrom = System.currentTimeMillis() - 60_000L
        startAsForeground()
        instance = this
        overlay = NotchOverlay(this)
        registerAudio()
        handler.post(loop)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
        audioCb?.let { getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(it) }
        overlay?.hide()
        instance = null
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "FocusGuard active", NotificationManager.IMPORTANCE_MIN)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("FocusGuard is active")
            .setContentText("Watching your app limits")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val events = usm.queryEvents(queryFrom, now)
        val e = UsageEvents.Event()
        if (events != null) {
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                when (e.eventType) {
                    1 -> fgPkg = e.packageName      // ACTIVITY_RESUMED
                    16 -> fgPkg = null              // SCREEN_NON_INTERACTIVE
                }
            }
        }
        // Overlap a few seconds so events written slightly late are not missed
        queryFrom = now - 3_000L

        val fg = fgPkg
        if (fg != lastFg) {
            lastFg = fg
            updateOverlay(refreshTime = true)
        } else if (now - timeAt > 15_000L) {
            updateOverlay(refreshTime = true)
        }

        val pkg = fg ?: return
        if (pkg == packageName || pkg in launchers) return
        val limitMin = LimitStore.get(this, pkg) ?: return
        val used = usedNow(pkg, now)
        val limitMs = limitMin * 60_000L
        if (used >= limitMs) {
            if (now - lastBlockAt < 1500L) return
            lastBlockAt = now
            cachedPkg = null
            startActivity(
                Intent(this, BlockActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra(BlockActivity.EXTRA_PKG, pkg)
                    .putExtra(BlockActivity.EXTRA_USED, used)
                    .putExtra(BlockActivity.EXTRA_LIMIT, limitMin)
            )
        } else if (limitMs - used <= 5 * 60_000L) {
            val key = pkg + LimitStore.today()
            if (warned.add(key)) {
                Toast.makeText(
                    this, "${appLabel(this, pkg)}: ${fmtDuration(limitMs - used)} left today", Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun registerAudio() {
        val am = getSystemService(AudioManager::class.java)
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                onAudio(configs ?: emptyList())
            }
        }
        try {
            activeIds = mediaIds(am.activePlaybackConfigurations)
            am.registerAudioPlaybackCallback(cb, handler)
            audioCb = cb
        } catch (e: Exception) {
            detectorStatus = "Audio signals unavailable on this phone"
        }
    }

    private fun mediaIds(configs: List<AudioPlaybackConfiguration>): Set<Int> =
        configs.filter {
            val u = it.audioAttributes.usage
            u == AudioAttributes.USAGE_MEDIA || u == AudioAttributes.USAGE_UNKNOWN || u == AudioAttributes.USAGE_GAME
        }.map { it.hashCode() }.toSet()

    private fun onAudio(configs: List<AudioPlaybackConfiguration>) {
        val ids = mediaIds(configs)
        val added = ids - activeIds
        activeIds = ids
        val pkg = fgPkg ?: return
        if (pkg !in ReelStore.APPS) return
        val app = ReelStore.APPS[pkg] ?: pkg
        if (added.isEmpty()) {
            detectorStatus = "$app · listening for new videos"
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastCountAt < 700L) return
        lastCountAt = now
        ReelStore.increment(this, pkg)
        detectorStatus = "$app · new video detected ✓"
        updateOverlay(refreshTime = false)
    }

    fun updateOverlay(refreshTime: Boolean) {
        val ov = overlay ?: return
        val mode = LimitStore.overlayMode(this)
        val pkg = fgPkg
        val inReels = pkg != null && pkg in ReelStore.APPS
        val visible = when (mode) {
            1 -> inReels
            2 -> pkg != null && pkg !in PAYMENT_APPS
            else -> false
        }
        if (!visible) {
            ov.hide()
            return
        }
        if (refreshTime || timeText.isEmpty()) {
            val usage = UsageRepo.today(this)
            val ms = if (inReels && pkg != null) usage[pkg] ?: 0L
            else UsageRepo.totalOf(usage, launchers + setOf("com.android.systemui", packageName))
            timeText = fmtDuration(ms)
            timeAt = System.currentTimeMillis()
        }
        ov.show("▶ ${ReelStore.totalToday(this)}", timeText)
    }

    /** Exact usage every 15 s; in between, add the time the app has stayed open. */
    private fun usedNow(pkg: String, now: Long): Long {
        if (pkg != cachedPkg || now - cachedAt > 15_000L) {
            cachedPkg = pkg
            cachedUsed = UsageRepo.usageFor(this, pkg)
            cachedAt = now
            return cachedUsed
        }
        return cachedUsed + (now - cachedAt)
    }
}
