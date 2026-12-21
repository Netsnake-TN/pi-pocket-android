package dev.pocketpi

import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.compose.ui.graphics.toArgb

enum class ServerStatus { STARTING, RUNNING, STOPPED }
data class ServerStats(val cpu: String, val ram: String, val temp: String, val processes: String)

object ServerNotification {
    const val CHANNEL = "server_status"
    const val ACTION_AWAKE = "dev.pocketpi.AWAKE"
    const val ACTION_RESTART = "dev.pocketpi.RESTART"
    const val ACTION_EXIT = "dev.pocketpi.EXIT"
    const val ACTION_THEME = "dev.pocketpi.THEME"

    /** startedAt is SystemClock.elapsedRealtime() at the moment the server became ready. */
    fun build(
        service: Service, status: ServerStatus, detail: String, awake: Boolean,
        startedAt: Long = SystemClock.elapsedRealtime(), stats: ServerStats? = null
    ): Notification {
        service.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Server status", NotificationManager.IMPORTANCE_LOW)
        )
        fun action(name: String, code: Int) = PendingIntent.getService(
            service, code, Intent(service, service.javaClass).setAction(name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val running = status == ServerStatus.RUNNING
        // Same palette bridge as the drawer and the launch screen. RemoteViews cannot use Compose,
        // but it can take explicit ARGB colours from the page's reported tokens.
        val theme = dev.pocketpi.ui.PageThemeStore.load(service)
        // Same guard as Notifications.show(): with an empty store this re-applied the dark fallback
        // on every 5 s stats tick and flipped the open drawer off the page's palette.
        if (theme.background != null) dev.pocketpi.ui.D.apply(theme)
        // Every surface and every ink role follows the page palette, so a light page produces a
        // light notification and a dark page a dark one, including after a process restart.
        val card = dev.pocketpi.ui.D.surface.toArgb()
        val toolbarColor = dev.pocketpi.ui.D.insetDeep.toArgb()
        val ink = dev.pocketpi.ui.D.text.toArgb()
        val subInk = dev.pocketpi.ui.D.muted.toArgb()
        val onAccent = dev.pocketpi.ui.D.onClay.toArgb()
        val accent = dev.pocketpi.ui.D.clay.toArgb()
        fun luminance(argb: Int): Float {
            fun channel(v: Int): Float {
                val c = v / 255f
                return if (c <= 0.04045f) c / 12.92f
                else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
            }
            return 0.2126f * channel((argb shr 16) and 0xFF) +
                0.7152f * channel((argb shr 8) and 0xFF) +
                0.0722f * channel(argb and 0xFF)
        }
        val lightPage = luminance(ink) < luminance(card)
        // Swap shaped drawables by palette instead of setBackgroundColor, which flattens the M3
        // corner radii. Text and icons still take exact colours from the page theme.
        fun shapedBackground(views: RemoteViews, id: Int, lightRes: Int, darkRes: Int) {
            views.setInt(id, "setBackgroundResource", if (lightPage) lightRes else darkRes)
        }
        fun tintShape(views: RemoteViews, id: Int, color: Int) {
            views.setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(color))
        }
        val surfaceTint = dev.pocketpi.ui.D.tonal.toArgb()
        val dangerTint = dev.pocketpi.ui.D.dangerBg.toArgb()
        val title = when (status) {
            ServerStatus.STARTING -> "Starting"
            ServerStatus.RUNNING -> "Server running"
            ServerStatus.STOPPED -> "Server stopped"
        }
        fun visible(show: Boolean) = if (show) View.VISIBLE else View.GONE

        val big = RemoteViews(service.packageName, R.layout.notif_expanded).apply {
            setInt(R.id.notif_bg, "setColorFilter", card)
            setInt(R.id.notif_toolbar_bg, "setColorFilter", toolbarColor)
            listOf(R.id.stat_cpu, R.id.stat_ram, R.id.stat_temp, R.id.stat_proc).forEach {
                shapedBackground(this, it, R.drawable.notif_pill_light, R.drawable.notif_pill)
                tintShape(this, it, surfaceTint)
            }
            shapedBackground(this, R.id.uptime, R.drawable.notif_pill_light, R.drawable.notif_pill)
            tintShape(this, R.id.uptime, surfaceTint)
            setImageViewBitmap(R.id.cookie, Notifications.themedCookieBitmap(service, 88))
            setTextViewText(R.id.title, title)
            setTextViewText(R.id.detail, detail)
            setViewVisibility(R.id.uptime, visible(running))
            setChronometer(R.id.uptime, startedAt, null, running)
            setTextColor(R.id.uptime, ink)
            setViewVisibility(R.id.stats, visible(running && stats != null))
            stats?.let {
                setTextViewText(R.id.cpu, it.cpu)
                setTextViewText(R.id.ram, it.ram)
                setTextViewText(R.id.temp, it.temp)
                setTextViewText(R.id.proc, it.processes)
            }
            val buttonInk = if (awake) onAccent else accent
            setViewVisibility(R.id.awake, if (running) View.VISIBLE else View.GONE)
            if (awake) {
                setInt(R.id.awake, "setBackgroundResource", R.drawable.notif_btn_on)
                tintShape(this, R.id.awake, accent)
            } else {
                shapedBackground(this, R.id.awake, R.drawable.notif_btn_tonal_light, R.drawable.notif_btn_tonal)
                tintShape(this, R.id.awake, surfaceTint)
            }
            setInt(R.id.awake_icon, "setColorFilter", buttonInk)
            setTextColor(R.id.awake_label, buttonInk)
            shapedBackground(this, R.id.restart, R.drawable.notif_btn_tonal_light, R.drawable.notif_btn_tonal)
            tintShape(this, R.id.restart, surfaceTint)
            shapedBackground(this, R.id.exit, R.drawable.notif_btn_danger_light, R.drawable.notif_btn_danger)
            tintShape(this, R.id.exit, dangerTint)
            setInt(R.id.restart_icon, "setColorFilter", ink)
            setInt(R.id.exit_icon, "setColorFilter", dev.pocketpi.ui.D.danger.toArgb())
            setTextColor(R.id.title, ink)
            setTextColor(R.id.detail, subInk)
            listOf(R.id.cpu, R.id.ram, R.id.temp, R.id.proc).forEach { setTextColor(it, ink) }
            setInt(R.id.stat_cpu_icon, "setColorFilter", dev.pocketpi.ui.D.link.toArgb())
            setInt(R.id.stat_ram_icon, "setColorFilter", dev.pocketpi.ui.D.purple.toArgb())
            setInt(R.id.stat_temp_icon, "setColorFilter", dev.pocketpi.ui.D.amber.toArgb())
            setInt(R.id.stat_proc_icon, "setColorFilter", dev.pocketpi.ui.D.ok.toArgb())
            setTextViewText(R.id.awake_label, if (awake) "Awake" else "Keep awake")
            setViewVisibility(R.id.restart, visible(status != ServerStatus.STARTING))
            setOnClickPendingIntent(R.id.awake, action(ACTION_AWAKE, 1))
            setOnClickPendingIntent(R.id.restart, action(ACTION_RESTART, 2))
            setOnClickPendingIntent(R.id.exit, action(ACTION_EXIT, 3))
        }
        val summary = if (running && stats != null)
            "${stats.cpu} · ${stats.ram}" + if (awake) " · awake" else ""
        else detail
        val small = RemoteViews(service.packageName, R.layout.notif_collapsed).apply {
            setInt(R.id.notif_small_bg, "setColorFilter", card)
            setTextViewText(R.id.title, title)
            setTextViewText(R.id.detail, summary)
            setTextColor(R.id.title, ink)
            setTextColor(R.id.detail, subInk)
            setImageViewBitmap(R.id.notif_small_cookie, Notifications.themedCookieBitmap(service, 72))
        }
        val open = PendingIntent.getActivity(
            service, 0, Intent(service, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(service, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pi)
            .setColor(accent)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
    }
}
