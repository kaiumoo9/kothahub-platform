package com.example.notifications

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
import com.example.MainActivity
import com.example.R
import com.example.model.HubNotification
import com.example.model.NotificationCategory

object NotificationDispatcher {

    const val CHANNEL_ALERTS = "kothahub_alerts"
    const val CHANNEL_MESSAGES = "kothahub_messages"
    const val EXTRA_TARGET_PATH = "extra_target_path"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    private const val GROUP_KEY_KOTHAHUB = "com.example.KOTHAHUB_NOTIFICATIONS"
    private const val SUMMARY_ID = 900001

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS,
                context.getString(R.string.notif_channel_alerts_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_channel_alerts_desc)
                enableVibration(true)
                enableLights(true)
            }

            val messagesChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                context.getString(R.string.notif_channel_messages_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_channel_messages_desc)
                enableVibration(true)
                enableLights(true)
            }

            manager.createNotificationChannel(alertsChannel)
            manager.createNotificationChannel(messagesChannel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun pushNotification(context: Context, item: HubNotification) {
        if (!hasNotificationPermission(context)) return

        val channelId = when (item.category) {
            NotificationCategory.MESSAGE -> CHANNEL_MESSAGES
            NotificationCategory.ALERT -> CHANNEL_ALERTS
        }

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_PATH, item.targetPath)
            putExtra(EXTRA_NOTIFICATION_ID, item.id)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            item.androidNotifId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cleanTitle = stripUrls(item.title).ifBlank { context.getString(R.string.app_name) }
        val cleanBody = stripUrls(item.body).ifBlank {
            context.getString(R.string.notif_new_activity_body_single)
        }

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notif_bell)
            .setContentTitle(cleanTitle)
            .setContentText(cleanBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(cleanBody))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(
                if (item.category == NotificationCategory.MESSAGE) {
                    NotificationCompat.CATEGORY_MESSAGE
                } else {
                    NotificationCompat.CATEGORY_SOCIAL
                }
            )
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setGroup(GROUP_KEY_KOTHAHUB)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(item.androidNotifId, notification)
            val summary = NotificationCompat.Builder(context, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_notif_bell)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(cleanBody)
                .setGroup(GROUP_KEY_KOTHAHUB)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(SUMMARY_ID, summary)
        }
    }

    fun stripUrls(input: String): String {
        return input
            .replace(Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("kothahub\\.com[^\\s]*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }
}
