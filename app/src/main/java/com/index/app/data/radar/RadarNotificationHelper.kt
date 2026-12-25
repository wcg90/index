package com.index.app.data.radar

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.index.app.MainActivity
import com.index.app.data.local.RadarAlertEntity

object RadarNotificationHelper {
    const val CHANNEL_ID = "index_radar_alerts"
    const val NOTIFICATION_ID = 4001
    const val EXTRA_OPEN_TAB = "extra_open_tab"
    const val TAB_RADAR = "radar"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Radar Alerts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Grouped weekly alerts for Libby holds, streaming drops, and upcoming releases."
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Posts a single grouped InboxStyle summary notification so multiple findings never spam.
     */
    fun postGroupedSummary(context: Context, alerts: List<RadarAlertEntity>) {
        if (alerts.isEmpty() || !hasNotificationPermission(context)) return
        ensureChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_RADAR)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val inboxStyle = NotificationCompat.InboxStyle()
            .setBigContentTitle("${alerts.size} Index Radar update${if (alerts.size == 1) "" else "s"}")
        alerts.take(5).forEach { alert ->
            inboxStyle.addLine("${alert.title}: ${alert.message}")
        }
        if (alerts.size > 5) {
            inboxStyle.setSummaryText("+${alerts.size - 5} more in Radar")
        }

        val summaryText = if (alerts.size == 1) {
            "${alerts.first().title} — ${alerts.first().message}"
        } else {
            "${alerts.size} new updates: Libby, streaming, releases, or Letterboxd"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Index Radar")
            .setContentText(summaryText)
            .setStyle(inboxStyle)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }
}
