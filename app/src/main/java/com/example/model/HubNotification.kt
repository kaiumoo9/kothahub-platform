package com.example.model

enum class NotificationCategory {
    ALERT,
    MESSAGE
}

data class HubNotification(
    val id: String,
    val androidNotifId: Int,
    val title: String,
    val body: String,
    val targetPath: String,
    val category: NotificationCategory,
    val timestampMillis: Long,
    val isRead: Boolean = false
)

data class DiscoveredNavRoutes(
    val feedUrl: String? = null,
    val messagesUrl: String? = null,
    val notificationsUrl: String? = null,
    val profileUrl: String? = null
)
