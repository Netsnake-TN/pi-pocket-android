package dev.pocketpi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.graphics.toArgb

object Notifications {

    const val ACTION_APPROVE = "dev.pocketpi.APPROVE"

    private data class Posted(
        val title: String, val body: String, val tag: String?,
        val urgency: String?, val approvalJson: String?, val at: Long,
    )
    @Volatile private var posted = mutableMapOf<Int, Posted>()

    /** Two-tone cookie bitmap recoloured from the live page palette, for every notification surface. */
    fun themedCookieBitmap(ctx: Context, size: Int = 128): android.graphics.Bitmap {
        val bmp = android.graphics.Bitmap.createBitmap(
            size, size, android.graphics.Bitmap.Config.ARGB_8888,
        )
        val canvas = android.graphics.Canvas(bmp)
        val cookie = androidx.core.content.ContextCompat.getDrawable(ctx, R.drawable.startup_badge)?.mutate()
        cookie?.setBounds(0, 0, size, size)
        cookie?.setTint(dev.pocketpi.ui.D.clay.toArgb())
        cookie?.draw(canvas)
        val glyph = androidx.core.content.ContextCompat.getDrawable(ctx, R.drawable.ic_pi_glyph)?.mutate()
        val g = (size * 1.14f).toInt()
        val off = (size - g) / 2
        glyph?.setBounds(off, off, off + g, off + g)
        glyph?.setTint(dev.pocketpi.ui.D.onClay.toArgb())
        glyph?.draw(canvas)
        return bmp
    }

    /** Re-post live event notifications with the current theme's accent and icon. */
    fun refreshTheme(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val active = runCatching { nm.activeNotifications.map { it.id }.toSet() }.getOrNull()
        if (active != null) posted.keys.removeAll { it !in active }
        posted.toList().forEach { (_, p) ->
            show(ctx, p.title, p.body, p.tag, p.urgency, p.approvalJson, force = true)
        }
    }

    /**
     * Whether the person wants notifications at all — the page's "This device" switch writes here
     * through the bridge (PocketBridge.setNotifications). The key is public because two files read
     * and write it: the gate in [show] and the stream's start decision in Guest.
     */
    const val PREF_ENABLED = "notifications_enabled"

    private const val CH_STATUS = "status"       // the server itself: low, ongoing
    private const val CH_EVENTS = "events"       // agent activity: default
    private const val CH_APPROVALS = "approvals" // things that need a human: high, with actions

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, "Server status", NotificationManager.IMPORTANCE_LOW).apply {
                description = "The Pi Pocket server running in the background"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_EVENTS, "Agent activity", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Runs finished, mentions, retries"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_APPROVALS, "Approvals", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Calls that wait for an allow or deny"
            }
        )
    }

    /**
     * Shows one notification. [tag] makes a newer one replace an older with the same tag, as the web
     * push spec intends. [approvalJson] is the bridge's approval object when there is one.
     */
    fun show(
        ctx: Context, title: String, body: String, tag: String?, urgency: String?,
        approvalJson: String?, force: Boolean = false,
    ) {
        // The one gate every delivery path crosses: the page's embedder hand-off and the app's own
        // stream both end here, so this preference — the sheet's switch — controls them both. Without
        // it, switching off in the page would silence nothing, because the app's stream keeps
        // delivering whatever the server sends.
        if (!userEnabled(ctx)) {
            Guest.line("notif: dropped (switched off in the app): $title")
            return
        }
        channels(ctx)
        val approval = approvalJson?.let { json ->
            runCatching { org.json.JSONObject(json) }.getOrNull()
        }
        val channel = if (approval != null || urgency == "high") CH_APPROVALS else CH_EVENTS
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, WebActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val theme = dev.pocketpi.ui.PageThemeStore.load(ctx)
        // Only apply a theme the page actually reported. An empty store would re-apply the dark
        // fallback here — on the notification path this ran on every event and every stats tick,
        // flipping the open drawer back to the default palette a second after it followed the page.
        if (theme.background != null) dev.pocketpi.ui.D.apply(theme)
        val accent = dev.pocketpi.ui.D.clay

        val builder = Notification.Builder(ctx, channel)
            .setSmallIcon(dev.pocketpi.R.drawable.ic_stat_pi)
            .setColor(accent.toArgb())
            .setContentTitle(title.take(120))
            .setContentText(body.take(180))
            .setStyle(
                android.app.Notification.BigTextStyle()
                    .bigText(if (approval != null) "${body.take(160)}\n${approval.optString("call")}" else body)
            )
            .setLargeIcon(themedCookieBitmap(ctx))
            .setContentIntent(open)
            .setAutoCancel(true)

        if (approval != null && Build.VERSION.SDK_INT >= 26) {
            val id = approval.optString("id")
            val may = approval.optBoolean("may", false)
            if (may && id.isNotBlank()) {
                builder.addAction(
                    0, "Allow",
                    approve(ctx, id, true),
                )
                builder.addAction(
                    0, "Deny",
                    approve(ctx, id, false),
                )
            }
        }

        val nm = ctx.getSystemService(NotificationManager::class.java)
        val enabled = runCatching { nm.areNotificationsEnabled() }.getOrDefault(false)
        val ch = runCatching { nm.getNotificationChannel(channel) }.getOrNull()
        val importance = ch?.importance ?: -1
        if (!enabled) {
            Guest.line("notif: app notifications are DISABLED in Android settings - nothing can show")
        } else if (importance == NotificationManager.IMPORTANCE_NONE) {
            Guest.line("notif: channel '$channel' is blocked (importance NONE) - re-enable it in Android settings")
        }
        val key = tag ?: "pi"
        val now = SystemClock.elapsedRealtime()
        val previous = posted[key.hashCode()]
        if (!force && previous != null && previous.title == title && previous.body == body &&
            previous.urgency == urgency && previous.approvalJson == approvalJson &&
            now - previous.at < 1_500L
        ) {
            Guest.line("notif: deduped tag=$key")
            return
        }
        posted[key.hashCode()] = Posted(title, body, tag, urgency, approvalJson, now)
        runCatching { nm.notify(key, key.hashCode(), builder.build()) }
            .onSuccess { Guest.line("notif: posted tag=$key channel=$channel importance=$importance enabled=$enabled") }
            .onFailure { Guest.line("notif: notify() threw ${it.javaClass.simpleName}: ${it.message}") }
    }

    /** Called at startup so the channels exist (and their state can be reported) before anything posts. */
    fun reportState(ctx: Context) {
        runCatching {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val enabled = nm.areNotificationsEnabled()
            val can = if (Build.VERSION.SDK_INT >= 33)
                ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            else true
            Guest.line("notif: enabled=$enabled postPermission=$can channels=" +
                listOf(CH_STATUS, CH_EVENTS, CH_APPROVALS).joinToString(",") { n ->
                    val c = nm.getNotificationChannel(n)
                    "$n=${c?.importance ?: -1}"
                })
        }
    }

    fun userEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences("pi-pocket", Context.MODE_PRIVATE)
            .getBoolean(PREF_ENABLED, true)

    private fun approve(ctx: Context, id: String, allow: Boolean): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, if (allow) id.hashCode() else id.hashCode() xor 0x5f5f5f5f,
            Intent(ctx, NotifyReceiver::class.java)
                .setAction(ACTION_APPROVE)
                .putExtra("id", id)
                .putExtra("allow", allow),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

/** Answers approvals from the shade: the event goes into the page, which answers with its own sign-in. */
class NotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Notifications.ACTION_APPROVE) return
        val id = intent.getStringExtra("id") ?: return
        val allow = intent.getBooleanExtra("allow", false)
        Guest.line("approval answered from the notification: $id allow=$allow")
        WebActivity.pushHostEvent(
            org.json.JSONObject()
                .put("type", "approve")
                .put("id", id)
                .put("allow", allow)
                .toString()
        )
    }
}
