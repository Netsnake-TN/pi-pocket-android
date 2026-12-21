package dev.pocketpi

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps the app process (and therefore the guest's Node server) alive while a session is open, and
 * owns the themed ongoing notification. No work happens here beyond the wake lock and the shade:
 * the server itself lives in the app process.
 */
class GuestService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val awake get() = wakeLock?.isHeld == true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Actions arrive as service intents from the notification's RemoteViews. Handle them before
        // anything else so an action never starts a second boot.
        when (intent?.action) {
            ServerNotification.ACTION_AWAKE -> {
                toggleWake()
                refreshNotification()
                return START_STICKY
            }
            ServerNotification.ACTION_RESTART -> {
                Guest.restartInBackground(applicationContext) { }
                return START_STICKY
            }
            ServerNotification.ACTION_EXIT -> {
                Guest.line("exit from the notification")
                releaseWakeLock()
                Guest.powerOff(applicationContext)
                // Dismiss the shade immediately; the guest shutdown continues on the app scope.
                stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ServerNotification.ACTION_THEME -> {
                refreshNotification()
                return START_STICKY
            }
        }

        if (awakeWanted()) acquireWakeLock() else releaseWakeLock()
        startForegroundSafely()
        startStatsLoop()
        return START_STICKY
    }

    private fun awakeWanted() = getSharedPreferences("pi-pocket", Context.MODE_PRIVATE)
        .getBoolean("wake_lock", true)

    private fun toggleWake() {
        val wanted = !awakeWanted()
        getSharedPreferences("pi-pocket", Context.MODE_PRIVATE).edit()
            .putBoolean("wake_lock", wanted).apply()
        if (wanted) acquireWakeLock() else releaseWakeLock()
        Guest.line("keep-awake toggled from the notification: $wanted")
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pi-pocket:server").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
        Guest.line("wake lock held — the server keeps working with the screen off")
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
    }

    private fun status() = when (Guest.state.value.phase) {
        Guest.Phase.Ready -> ServerStatus.RUNNING
        Guest.Phase.Failed -> ServerStatus.STOPPED
        else -> ServerStatus.STARTING
    }

    private fun stats(): ServerStats? {
        val s = dev.pocketpi.ui.latestSample ?: return null
        return ServerStats(
            cpu = String.format(java.util.Locale.US, "%.0f%%", s.cpuPct ?: 0f),
            ram = String.format(java.util.Locale.US, "%.0f MB", s.appPssMb),
            temp = s.tempC?.let { String.format(java.util.Locale.US, "%.1f°", it) } ?: "—",
            processes = s.procs.size.toString(),
        )
    }

    private fun notification(): Notification {
        val s = Guest.state.value
        return ServerNotification.build(
            service = this,
            status = status(),
            detail = s.detail.ifBlank { "127.0.0.1:${Guest.PORT}" },
            awake = awake,
            startedAt = Guest.serverStartedAt.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
            stats = if (status() == ServerStatus.RUNNING) stats() else null,
        )
    }

    private fun startForegroundSafely() {
        val n = notification()
        if (Build.VERSION.SDK_INT >= 34) {
            // The type here must match the manifest declaration, or the start is rejected.
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    /** Re-post the notification after a state or wake-lock change. */
    fun refreshNotification() {
        getSystemService(android.app.NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification())
    }

    /** Refresh the shade's live stats every 5 s, only while the screen is on (the spec's rule). */
    private fun startStatsLoop() {
        if (statsJob != null) return
        statsJob = scope.launch {
            while (isActive) {
                delay(5_000)
                val pm = getSystemService(PowerManager::class.java) ?: continue
                if (!pm.isInteractive) continue
                runCatching {
                    // Reuse the drawer's recent sample instead of re-walking /proc: the drawer samples
                    // every 2 s and this loop every 5 s, so the freshest result is already good enough.
                    if (dev.pocketpi.ui.sampleAgeMs() > 1_500L) {
                        dev.pocketpi.ui.sampleOnce(android.os.Process.myPid(), applicationContext)
                    }
                }
                refreshNotification()
            }
        }
    }

    private var statsJob: kotlinx.coroutines.Job? = null

    override fun onDestroy() {
        statsJob?.cancel()
        statsJob = null
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Rebuild the shade immediately when the page theme changes, without waiting for the 5 s stats tick. */
        fun themeChanged(ctx: android.content.Context) {
            runCatching {
                ctx.startService(
                    android.content.Intent(ctx, GuestService::class.java).setAction(ServerNotification.ACTION_THEME)
                )
            }
        }
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            val i = Intent(context, GuestService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) = context.stopService(Intent(context, GuestService::class.java))
    }
}
