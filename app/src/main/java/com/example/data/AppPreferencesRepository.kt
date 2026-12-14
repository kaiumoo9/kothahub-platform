package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.HubNotification
import com.example.model.NotificationCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.kothaHubDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kothahub_preferences"
)

class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val PUSH_ENABLED = booleanPreferencesKey("push_notifications_enabled")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect_enabled")
        val PERMISSION_BANNER_DISMISSED = booleanPreferencesKey("notif_banner_dismissed")
        val NOTIFICATIONS_JSON = stringPreferencesKey("saved_notifications_json")
        val SEEN_SIGNATURES = stringSetPreferencesKey("seen_notification_signatures")
        val LAST_TITLE_BADGE = intPreferencesKey("last_title_badge")
        val LAST_ALERT_BADGE = intPreferencesKey("last_alert_badge")
        val LAST_MSG_BADGE = intPreferencesKey("last_msg_badge")
        val NEXT_ANDROID_ID = intPreferencesKey("next_android_notif_id")
    }

    val pushNotificationsEnabled: Flow<Boolean> =
        context.kothaHubDataStore.data.map { it[Keys.PUSH_ENABLED] ?: true }

    val autoReconnectEnabled: Flow<Boolean> =
        context.kothaHubDataStore.data.map { it[Keys.AUTO_RECONNECT] ?: true }

    val permissionBannerDismissed: Flow<Boolean> =
        context.kothaHubDataStore.data.map { it[Keys.PERMISSION_BANNER_DISMISSED] ?: false }

    val notifications: Flow<List<HubNotification>> =
        context.kothaHubDataStore.data.map { prefs ->
            parseNotificationsJson(prefs[Keys.NOTIFICATIONS_JSON] ?: "[]")
        }

    suspend fun setPushNotificationsEnabled(enabled: Boolean) {
        context.kothaHubDataStore.edit { it[Keys.PUSH_ENABLED] = enabled }
    }

    suspend fun setAutoReconnectEnabled(enabled: Boolean) {
        context.kothaHubDataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun dismissPermissionBanner() {
        context.kothaHubDataStore.edit { it[Keys.PERMISSION_BANNER_DISMISSED] = true }
    }

    suspend fun isPushEnabledSync(): Boolean = pushNotificationsEnabled.first()

    suspend fun isAutoReconnectSync(): Boolean = autoReconnectEnabled.first()

    /**
     * Records a notification only if its deduplication signature has not been seen recently.
     * Returns the persisted [HubNotification] if it is new, or null if duplicate.
     */
    suspend fun recordNotificationIfNew(
        signature: String,
        title: String,
        body: String,
        targetPath: String,
        category: NotificationCategory
    ): HubNotification? {
        var created: HubNotification? = null
        context.kothaHubDataStore.edit { prefs ->
            val seen = (prefs[Keys.SEEN_SIGNATURES] ?: emptySet()).toMutableList()
            if (signature in seen) {
                return@edit
            }
            seen.add(signature)
            val trimmedSeen = if (seen.size > 150) seen.takeLast(150).toSet() else seen.toSet()
            prefs[Keys.SEEN_SIGNATURES] = trimmedSeen

            val nextId = (prefs[Keys.NEXT_ANDROID_ID] ?: 1000) + 1
            prefs[Keys.NEXT_ANDROID_ID] = if (nextId > 999999) 1000 else nextId

            val existing = parseNotificationsJson(prefs[Keys.NOTIFICATIONS_JSON] ?: "[]").toMutableList()
            val item = HubNotification(
                id = "${System.currentTimeMillis()}_$nextId",
                androidNotifId = nextId,
                title = title,
                body = body,
                targetPath = targetPath,
                category = category,
                timestampMillis = System.currentTimeMillis(),
                isRead = false
            )
            existing.add(0, item)
            val trimmedList = existing.take(60)
            prefs[Keys.NOTIFICATIONS_JSON] = serializeNotificationsJson(trimmedList)
            created = item
        }
        return created
    }

    suspend fun getAndUpdateBadgeDeltas(
        titleCount: Int,
        alertCount: Int,
        msgCount: Int
    ): BadgeDelta {
        var delta = BadgeDelta(0, 0, 0)
        context.kothaHubDataStore.edit { prefs ->
            val prevTitle = prefs[Keys.LAST_TITLE_BADGE] ?: 0
            val prevAlert = prefs[Keys.LAST_ALERT_BADGE] ?: 0
            val prevMsg = prefs[Keys.LAST_MSG_BADGE] ?: 0

            val titleDiff = if (titleCount > prevTitle) titleCount - prevTitle else 0
            val alertDiff = if (alertCount > prevAlert) alertCount - prevAlert else 0
            val msgDiff = if (msgCount > prevMsg) msgCount - prevMsg else 0

            prefs[Keys.LAST_TITLE_BADGE] = titleCount
            prefs[Keys.LAST_ALERT_BADGE] = alertCount
            prefs[Keys.LAST_MSG_BADGE] = msgCount

            delta = BadgeDelta(
                newAlerts = alertDiff,
                newMessages = msgDiff,
                newTitleTotal = titleDiff
            )
        }
        return delta
    }

    suspend fun markAllRead() {
        context.kothaHubDataStore.edit { prefs ->
            val list = parseNotificationsJson(prefs[Keys.NOTIFICATIONS_JSON] ?: "[]")
                .map { it.copy(isRead = true) }
            prefs[Keys.NOTIFICATIONS_JSON] = serializeNotificationsJson(list)
        }
    }

    suspend fun markRead(id: String) {
        context.kothaHubDataStore.edit { prefs ->
            val list = parseNotificationsJson(prefs[Keys.NOTIFICATIONS_JSON] ?: "[]")
                .map { if (it.id == id) it.copy(isRead = true) else it }
            prefs[Keys.NOTIFICATIONS_JSON] = serializeNotificationsJson(list)
        }
    }

    suspend fun clearAllNotifications() {
        context.kothaHubDataStore.edit { prefs ->
            prefs[Keys.NOTIFICATIONS_JSON] = "[]"
        }
    }

    private fun parseNotificationsJson(raw: String): List<HubNotification> {
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val cat = runCatching {
                        NotificationCategory.valueOf(obj.optString("category", "ALERT"))
                    }.getOrDefault(NotificationCategory.ALERT)
                    add(
                        HubNotification(
                            id = obj.optString("id"),
                            androidNotifId = obj.optInt("androidNotifId", 1000 + i),
                            title = obj.optString("title"),
                            body = obj.optString("body"),
                            targetPath = obj.optString("targetPath"),
                            category = cat,
                            timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
                            isRead = obj.optBoolean("isRead", false)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeNotificationsJson(list: List<HubNotification>): String {
        val array = JSONArray()
        list.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("androidNotifId", item.androidNotifId)
                put("title", item.title)
                put("body", item.body)
                put("targetPath", item.targetPath)
                put("category", item.category.name)
                put("timestampMillis", item.timestampMillis)
                put("isRead", item.isRead)
            }
            array.put(obj)
        }
        return array.toString()
    }
}

data class BadgeDelta(
    val newAlerts: Int,
    val newMessages: Int,
    val newTitleTotal: Int
)
