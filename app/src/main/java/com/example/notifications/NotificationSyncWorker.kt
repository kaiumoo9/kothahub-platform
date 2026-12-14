package com.example.notifications

import android.content.Context
import android.webkit.CookieManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.AppPreferencesRepository
import com.example.model.NotificationCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class NotificationSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val repo = AppPreferencesRepository(applicationContext)
        if (!repo.isPushEnabledSync()) {
            return@withContext Result.success()
        }

        val cookies = runCatching {
            CookieManager.getInstance().getCookie(HOME_URL)
        }.getOrNull().orEmpty()

        // If user has not signed in or has no session cookies yet, nothing to poll in background.
        if (cookies.isBlank()) {
            return@withContext Result.success()
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        val request = Request.Builder()
            .url(HOME_URL)
            .header("Cookie", cookies)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 KothaHubApp/1.0"
            )
            .build()

        return@withContext try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.retry()
                }
                val html = response.body?.string().orEmpty()
                if (html.isNotEmpty()) {
                    processHtmlSignals(repo, html)
                }
                Result.success()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private suspend fun processHtmlSignals(
        repo: AppPreferencesRepository,
        html: String
    ) {
        val titleMatch = Regex("<title[^>]*>(.*?)</title>", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1).orEmpty()
        val titleCount = Regex("^\\s*\\((\\d+)\\)")
            .find(titleMatch)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        val alertCount = extractBadgeCount(
            html,
            listOf(
                "data-notifications-count=\"(\\d+)\"",
                "notifications[_-]?count[^>]*>\\s*(\\d+)\\s*<",
                "unread[_-]?notifications[^>]*>\\s*(\\d+)\\s*<"
            )
        )

        val msgCount = extractBadgeCount(
            html,
            listOf(
                "data-messages-count=\"(\\d+)\"",
                "messages[_-]?count[^>]*>\\s*(\\d+)\\s*<",
                "unread[_-]?messages[^>]*>\\s*(\\d+)\\s*<"
            )
        )

        val delta = repo.getAndUpdateBadgeDeltas(
            titleCount = titleCount,
            alertCount = alertCount,
            msgCount = msgCount
        )

        if (delta.newMessages > 0) {
            for (i in 1..delta.newMessages.coerceAtMost(5)) {
                val created = repo.recordNotificationIfNew(
                    signature = "bg_msg_${System.currentTimeMillis() / 60000}_${msgCount}_$i",
                    title = applicationContext.getString(R.string.notif_new_message_title),
                    body = if (delta.newMessages == 1) {
                        applicationContext.getString(R.string.notif_new_message_body_single)
                    } else {
                        applicationContext.getString(
                            R.string.notif_new_message_body_multi,
                            delta.newMessages
                        )
                    },
                    targetPath = "/messages",
                    category = NotificationCategory.MESSAGE
                )
                if (created != null) {
                    NotificationDispatcher.pushNotification(applicationContext, created)
                }
            }
        }

        val effectiveNewAlerts = maxOf(delta.newAlerts, delta.newTitleTotal - delta.newMessages)
        if (effectiveNewAlerts > 0) {
            for (i in 1..effectiveNewAlerts.coerceAtMost(5)) {
                val created = repo.recordNotificationIfNew(
                    signature = "bg_alert_${System.currentTimeMillis() / 60000}_${titleCount}_$i",
                    title = applicationContext.getString(R.string.notif_new_activity_title),
                    body = if (effectiveNewAlerts == 1) {
                        applicationContext.getString(R.string.notif_new_activity_body_single)
                    } else {
                        applicationContext.getString(
                            R.string.notif_new_activity_body_multi,
                            effectiveNewAlerts
                        )
                    },
                    targetPath = "/notifications",
                    category = NotificationCategory.ALERT
                )
                if (created != null) {
                    NotificationDispatcher.pushNotification(applicationContext, created)
                }
            }
        }
    }

    private fun extractBadgeCount(html: String, patterns: List<String>): Int {
        for (pattern in patterns) {
            val match = Regex(pattern, RegexOption.IGNORE_CASE).find(html)
            val value = match?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (value != null && value >= 0) return value
        }
        return 0
    }

    companion object {
        private const val HOME_URL = "https://kothahub.com/"
        private const val PERIODIC_WORK_NAME = "kothahub_periodic_sync"
        private const val RECONNECT_WORK_NAME = "kothahub_reconnect_sync"

        fun schedulePeriodicSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<NotificationSyncWorker>(
                15,
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun enqueueOnReconnect(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<NotificationSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                RECONNECT_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
