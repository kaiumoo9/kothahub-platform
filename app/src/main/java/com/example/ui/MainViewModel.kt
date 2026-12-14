package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KothaHubApplication
import com.example.R
import com.example.model.DiscoveredNavRoutes
import com.example.model.HubNotification
import com.example.model.NotificationCategory
import com.example.notifications.NotificationDispatcher
import com.example.notifications.NotificationSyncWorker
import com.example.webview.CapturedWebNotification
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface WebViewCommand {
    data class LoadUrl(val url: String) : WebViewCommand
    data object ReloadLastValid : WebViewCommand
    data object TriggerJsScan : WebViewCommand
}

data class MainUiState(
    val isOnline: Boolean = true,
    val hasLoadError: Boolean = false,
    val isInitialLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val loadProgress: Int = 0,
    val unreadAlertCount: Int = 0,
    val unreadMessageCount: Int = 0,
    val notifications: List<HubNotification> = emptyList(),
    val latestBannerNotification: HubNotification? = null,
    val showReconnectedBanner: Boolean = false,
    val pushNotificationsEnabled: Boolean = true,
    val autoReconnectEnabled: Boolean = true,
    val showPermissionBanner: Boolean = false,
    val showNotificationsSheet: Boolean = false,
    val discoveredRoutes: DiscoveredNavRoutes = DiscoveredNavRoutes(),
    val lastValidUrl: String = HOME_URL
) {
    val showOfflineScreen: Boolean
        get() = !isOnline || hasLoadError

    companion object {
        const val HOME_URL = "https://kothahub.com/"
        const val HOST_NAME = "kothahub.com"
    }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as KothaHubApplication
    private val prefs = app.preferencesRepository
    private val connectivity = app.connectivityObserver

    private val _uiState = MutableStateFlow(
        MainUiState(isOnline = connectivity.checkCurrentlyOnline())
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _commands = MutableSharedFlow<WebViewCommand>(extraBufferCapacity = 16)
    val commands: SharedFlow<WebViewCommand> = _commands.asSharedFlow()

    private var wasOffline = !_uiState.value.isOnline

    init {
        observePreferences()
        observeNetworkConnectivity()
        refreshPermissionBannerState()
    }

    fun getRequiredRuntimePermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    fun hasAllCorePermissions(): Boolean {
        return getRequiredRuntimePermissions().all { permission ->
            ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            prefs.notifications.collectLatest { list ->
                _uiState.update { it.copy(notifications = list) }
            }
        }
        viewModelScope.launch {
            prefs.pushNotificationsEnabled.collectLatest { enabled ->
                _uiState.update { it.copy(pushNotificationsEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            prefs.autoReconnectEnabled.collectLatest { enabled ->
                _uiState.update { it.copy(autoReconnectEnabled = enabled) }
            }
        }
    }

    private fun observeNetworkConnectivity() {
        viewModelScope.launch {
            connectivity.isOnline.collectLatest { online ->
                val previouslyOffline = wasOffline
                wasOffline = !online
                _uiState.update { it.copy(isOnline = online) }

                if (!online) {
                    _uiState.update { it.copy(isRefreshing = false, isInitialLoading = false) }
                    NotificationSyncWorker.enqueueOnReconnect(app)
                } else if (previouslyOffline) {
                    onInternetRestored()
                }
            }
        }
    }

    private fun onInternetRestored() {
        viewModelScope.launch {
            if (_uiState.value.autoReconnectEnabled) {
                _uiState.update {
                    it.copy(
                        hasLoadError = false,
                        showReconnectedBanner = true,
                        isRefreshing = true
                    )
                }
                _commands.tryEmit(WebViewCommand.ReloadLastValid)
                NotificationSyncWorker.enqueueOnReconnect(app)

                delay(3500)
                _uiState.update { it.copy(showReconnectedBanner = false) }
            }
        }
    }

    fun refreshPermissionBannerState() {
        viewModelScope.launch {
            val allGranted = hasAllCorePermissions()
            if (allGranted) {
                _uiState.update { it.copy(showPermissionBanner = false) }
            } else {
                prefs.permissionBannerDismissed.collectLatest { dismissed ->
                    _uiState.update {
                        it.copy(showPermissionBanner = !hasAllCorePermissions() && !dismissed)
                    }
                }
            }
        }
    }

    fun onPermissionsResult(results: Map<String, Boolean>) {
        val allGranted = hasAllCorePermissions()
        if (allGranted || results.values.any { it }) {
            viewModelScope.launch {
                prefs.dismissPermissionBanner()
            }
            _uiState.update { it.copy(showPermissionBanner = false) }
            _commands.tryEmit(WebViewCommand.TriggerJsScan)
        }
    }

    fun dismissPermissionBanner() {
        viewModelScope.launch {
            prefs.dismissPermissionBanner()
            _uiState.update { it.copy(showPermissionBanner = false) }
        }
    }

    fun onPageStarted(url: String?) {
        if (url != null && url != "about:blank" && isInternalHost(url)) {
            _uiState.update { it.copy(isRefreshing = true) }
        }
    }

    fun onProgressChanged(progress: Int) {
        _uiState.update {
            it.copy(
                loadProgress = progress,
                isInitialLoading = it.isInitialLoading && progress < 85 && it.isOnline && !it.hasLoadError
            )
        }
    }

    fun onPageFinished(url: String?) {
        if (url == null || url == "about:blank") return
        if (isInternalHost(url) && _uiState.value.isOnline) {
            _uiState.update {
                it.copy(
                    lastValidUrl = url,
                    hasLoadError = false,
                    isInitialLoading = false,
                    isRefreshing = false
                )
            }
            viewModelScope.launch {
                delay(1000)
                _commands.tryEmit(WebViewCommand.TriggerJsScan)
                delay(2800)
                _commands.tryEmit(WebViewCommand.TriggerJsScan)
            }
        }
    }

    fun onMainFrameError() {
        val online = connectivity.refreshState()
        _uiState.update {
            it.copy(
                isOnline = online,
                hasLoadError = true,
                isInitialLoading = false,
                isRefreshing = false
            )
        }
        NotificationSyncWorker.enqueueOnReconnect(app)
    }

    fun onRetryConnection() {
        val online = connectivity.refreshState()
        _uiState.update { it.copy(isOnline = online) }
        if (online) {
            _uiState.update { it.copy(hasLoadError = false, isRefreshing = true) }
            _commands.tryEmit(WebViewCommand.ReloadLastValid)
        }
    }

    fun onPullToRefresh() {
        val online = connectivity.refreshState()
        if (!online) {
            _uiState.update { it.copy(isOnline = false, isRefreshing = false) }
            return
        }
        _uiState.update { it.copy(isRefreshing = true, hasLoadError = false) }
        _commands.tryEmit(WebViewCommand.ReloadLastValid)
    }

    fun openNotificationsSheet() {
        _uiState.update { it.copy(showNotificationsSheet = true) }
        _commands.tryEmit(WebViewCommand.TriggerJsScan)
    }

    fun closeSheets() {
        _uiState.update { it.copy(showNotificationsSheet = false) }
    }

    fun onNotificationClicked(notification: HubNotification) {
        viewModelScope.launch {
            prefs.markRead(notification.id)
        }
        _uiState.update {
            it.copy(
                showNotificationsSheet = false,
                latestBannerNotification = null
            )
        }
        val targetUrl = resolveUrl(notification.targetPath, MainUiState.HOME_URL)
        if (_uiState.value.isOnline) {
            _uiState.update { it.copy(hasLoadError = false) }
            _commands.tryEmit(WebViewCommand.LoadUrl(targetUrl))
        }
    }

    fun onIntentTargetPath(targetPath: String?) {
        if (targetPath.isNullOrBlank()) return
        val targetUrl = resolveUrl(targetPath, MainUiState.HOME_URL)
        _uiState.update {
            it.copy(
                showNotificationsSheet = false,
                hasLoadError = false
            )
        }
        _commands.tryEmit(WebViewCommand.LoadUrl(targetUrl))
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            prefs.markAllRead()
            _uiState.update { it.copy(unreadAlertCount = 0) }
        }
    }

    fun clearAllNotifications() {
        viewModelScope.launch {
            prefs.clearAllNotifications()
            _uiState.update { it.copy(unreadAlertCount = 0) }
        }
    }

    fun syncNotificationsNow() {
        _commands.tryEmit(WebViewCommand.TriggerJsScan)
        NotificationSyncWorker.enqueueOnReconnect(app)
    }

    fun dismissBannerNotification() {
        _uiState.update { it.copy(latestBannerNotification = null) }
    }

    fun onWebNotificationReceived(captured: CapturedWebNotification) {
        viewModelScope.launch {
            val cleanTitle = NotificationDispatcher.stripUrls(captured.title)
                .ifBlank { app.getString(R.string.app_name) }
            val cleanBody = NotificationDispatcher.stripUrls(captured.body)
                .ifBlank { app.getString(R.string.notif_new_activity_body_single) }

            val created = prefs.recordNotificationIfNew(
                signature = captured.signature,
                title = cleanTitle,
                body = cleanBody,
                targetPath = captured.targetPath,
                category = captured.category
            )
            if (created != null) {
                deliverNotification(created)
            }
        }
    }

    fun onBadgeSnapshotReceived(
        titleCount: Int,
        alertCount: Int,
        msgCount: Int,
        items: List<CapturedWebNotification>,
        navRoutes: DiscoveredNavRoutes
    ) {
        _uiState.update {
            it.copy(
                unreadAlertCount = maxOf(alertCount, titleCount),
                unreadMessageCount = msgCount,
                discoveredRoutes = navRoutes
            )
        }

        viewModelScope.launch {
            var pushedAnyItem = false
            for (item in items.take(8)) {
                val cleanBody = NotificationDispatcher.stripUrls(item.body)
                if (cleanBody.isBlank()) continue
                val created = prefs.recordNotificationIfNew(
                    signature = item.signature,
                    title = NotificationDispatcher.stripUrls(item.title).ifBlank {
                        app.getString(R.string.app_name)
                    },
                    body = cleanBody,
                    targetPath = item.targetPath,
                    category = item.category
                )
                if (created != null) {
                    deliverNotification(created)
                    pushedAnyItem = true
                }
            }

            val delta = prefs.getAndUpdateBadgeDeltas(
                titleCount = titleCount,
                alertCount = alertCount,
                msgCount = msgCount
            )

            if (delta.newMessages > 0) {
                for (i in 1..delta.newMessages.coerceAtMost(5)) {
                    val created = prefs.recordNotificationIfNew(
                        signature = "fg_msg_${System.currentTimeMillis() / 30000}_${msgCount}_$i",
                        title = app.getString(R.string.notif_new_message_title),
                        body = if (delta.newMessages == 1) {
                            app.getString(R.string.notif_new_message_body_single)
                        } else {
                            app.getString(R.string.notif_new_message_body_multi, delta.newMessages)
                        },
                        targetPath = navRoutes.messagesUrl ?: "/messages",
                        category = NotificationCategory.MESSAGE
                    )
                    if (created != null) {
                        deliverNotification(created)
                    }
                }
            }

            val effectiveNewAlerts = maxOf(delta.newAlerts, delta.newTitleTotal - delta.newMessages)
            if (!pushedAnyItem && effectiveNewAlerts > 0) {
                for (i in 1..effectiveNewAlerts.coerceAtMost(5)) {
                    val created = prefs.recordNotificationIfNew(
                        signature = "fg_alert_${System.currentTimeMillis() / 30000}_${titleCount}_$i",
                        title = app.getString(R.string.notif_new_activity_title),
                        body = if (effectiveNewAlerts == 1) {
                            app.getString(R.string.notif_new_activity_body_single)
                        } else {
                            app.getString(R.string.notif_new_activity_body_multi, effectiveNewAlerts)
                        },
                        targetPath = navRoutes.notificationsUrl ?: "/notifications",
                        category = NotificationCategory.ALERT
                    )
                    if (created != null) {
                        deliverNotification(created)
                    }
                }
            }
        }
    }

    private suspend fun deliverNotification(item: HubNotification) {
        if (_uiState.value.pushNotificationsEnabled) {
            NotificationDispatcher.pushNotification(app, item)
        }
        _uiState.update { it.copy(latestBannerNotification = item) }
        viewModelScope.launch {
            delay(4500)
            _uiState.update { state ->
                if (state.latestBannerNotification?.id == item.id) {
                    state.copy(latestBannerNotification = null)
                } else {
                    state
                }
            }
        }
    }

    fun isInternalHost(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return try {
            val host = Uri.parse(url).host?.lowercase().orEmpty()
            host == MainUiState.HOST_NAME || host.endsWith(".${MainUiState.HOST_NAME}")
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveUrl(pathOrUrl: String?, fallback: String): String {
        if (pathOrUrl.isNullOrBlank()) return fallback
        val trimmed = pathOrUrl.trim()
        return when {
            trimmed.startsWith("https://", ignoreCase = true) && isInternalHost(trimmed) -> trimmed
            trimmed.startsWith("/") -> "https://${MainUiState.HOST_NAME}$trimmed"
            else -> fallback
        }
    }

    companion object {
        fun formatRelativeTime(context: Context, timestampMillis: Long): String {
            val diffSec = ((System.currentTimeMillis() - timestampMillis) / 1000).coerceAtLeast(0)
            return when {
                diffSec < 60 -> "Just now"
                diffSec < 3600 -> "${diffSec / 60}m ago"
                diffSec < 86400 -> "${diffSec / 3600}h ago"
                else -> "${diffSec / 86400}d ago"
            }
        }
    }
}
