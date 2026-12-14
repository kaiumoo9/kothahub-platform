package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.HubNotification
import com.example.notifications.NotificationDispatcher
import com.example.ui.MainViewModel
import com.example.ui.components.KothaHubWebView
import com.example.ui.components.NotificationSheet
import com.example.ui.components.OfflineScreen
import com.example.ui.theme.HubSuccessGreen
import com.example.ui.theme.KothaHubTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleNotificationIntent(intent)

        setContent {
            KothaHubTheme {
                KothaHubApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val targetPath = intent?.getStringExtra(NotificationDispatcher.EXTRA_TARGET_PATH)
        if (!targetPath.isNullOrBlank()) {
            viewModel.onIntentTargetPath(targetPath)
        }
    }
}

@Composable
fun KothaHubApp(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingAllowMultiple by remember { mutableStateOf(false) }
    var showMediaSourceSheet by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingWebPermissionRequest by remember { mutableStateOf<PermissionRequest?>(null) }

    val singlePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val cb = pendingFileCallback
        pendingFileCallback = null
        if (uri != null) {
            cb?.onReceiveValue(arrayOf(uri))
        } else {
            cb?.onReceiveValue(null)
        }
    }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        val cb = pendingFileCallback
        pendingFileCallback = null
        if (uris.isNotEmpty()) {
            cb?.onReceiveValue(uris.toTypedArray())
        } else {
            cb?.onReceiveValue(null)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val cb = pendingFileCallback
        val uri = pendingCameraUri
        pendingFileCallback = null
        pendingCameraUri = null
        if (success && uri != null) {
            cb?.onReceiveValue(arrayOf(uri))
        } else {
            cb?.onReceiveValue(null)
        }
    }

    val cameraPermissionForChooser = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createTempCameraUri(context)
            if (uri != null) {
                pendingCameraUri = uri
                takePictureLauncher.launch(uri)
            } else {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = null
            }
        } else {
            // Fall back smoothly to Photo Picker if camera permission denied
            val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            if (pendingAllowMultiple) {
                multiPhotoPicker.launch(request)
            } else {
                singlePhotoPicker.launch(request)
            }
        }
    }

    val webRtcPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val req = pendingWebPermissionRequest
        pendingWebPermissionRequest = null
        if (req != null) {
            val grantedResources = mutableListOf<String>()
            val requested = req.resources ?: emptyArray()
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in requested &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                grantedResources.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
            }
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in requested &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                grantedResources.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
            }
            if (grantedResources.isNotEmpty()) {
                req.grant(grantedResources.toTypedArray())
            } else {
                req.deny()
            }
        }
    }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.onPermissionsResult(results)
    }

    fun launchGalleryPicker() {
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
        if (pendingAllowMultiple) {
            multiPhotoPicker.launch(request)
        } else {
            singlePhotoPicker.launch(request)
        }
    }

    fun launchCameraCapture() {
        val hasCamera = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCamera) {
            val uri = createTempCameraUri(context)
            if (uri != null) {
                pendingCameraUri = uri
                takePictureLauncher.launch(uri)
            } else {
                launchGalleryPicker()
            }
        } else {
            cameraPermissionForChooser.launch(Manifest.permission.CAMERA)
        }
    }

    BackHandler(
        enabled = uiState.showNotificationsSheet ||
            showMediaSourceSheet ||
            (canGoBack && !uiState.showOfflineScreen)
    ) {
        when {
            showMediaSourceSheet -> {
                showMediaSourceSheet = false
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = null
            }
            uiState.showNotificationsSheet -> viewModel.closeSheets()
            canGoBack && !uiState.showOfflineScreen -> webViewRef?.goBack()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Pure web-first experience using KothaHub's own Feed, Reels, Messages, Alerts, and Menu
            KothaHubWebView(
                initialUrl = uiState.lastValidUrl,
                isHiddenForOffline = uiState.showOfflineScreen,
                isRefreshing = uiState.isRefreshing,
                commands = viewModel.commands,
                isInternalHost = { viewModel.isInternalHost(it) },
                onPageStarted = { viewModel.onPageStarted(it) },
                onPageFinished = { viewModel.onPageFinished(it) },
                onProgressChanged = { viewModel.onProgressChanged(it) },
                onMainFrameError = { viewModel.onMainFrameError() },
                onPullToRefresh = { viewModel.onPullToRefresh() },
                onLaunchFilePicker = { allowMultiple, preferCamera, callback ->
                    pendingFileCallback?.onReceiveValue(null)
                    pendingFileCallback = callback
                    pendingAllowMultiple = allowMultiple
                    if (preferCamera) {
                        launchCameraCapture()
                    } else {
                        showMediaSourceSheet = true
                    }
                },
                onWebPermissionRequest = { req ->
                    pendingWebPermissionRequest = req
                    webRtcPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.CAMERA,
                            Manifest.permission.RECORD_AUDIO
                        )
                    )
                },
                onWebNotificationReceived = { viewModel.onWebNotificationReceived(it) },
                onBadgeSnapshotReceived = { titleCount, alertCount, msgCount, items, nav ->
                    viewModel.onBadgeSnapshotReceived(titleCount, alertCount, msgCount, items, nav)
                },
                onCanGoBackChanged = { canGoBack = it },
                onWebViewReady = { webViewRef = it },
                modifier = Modifier.fillMaxSize()
            )

            // Native Offline Screen — zero domain URLs exposed
            AnimatedVisibility(
                visible = uiState.showOfflineScreen,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                OfflineScreen(
                    onRetryClick = { viewModel.onRetryConnection() },
                    onViewSavedAlertsClick = { viewModel.openNotificationsSheet() },
                    savedAlertsCount = uiState.notifications.size
                )
            }

            // Initial Branded Loading Overlay using user's KH Logo
            AnimatedVisibility(
                visible = uiState.isInitialLoading && !uiState.showOfflineScreen,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            painter = painterResource(id = R.drawable.img_launcher_fg),
                            contentDescription = stringResource(R.string.cd_app_logo),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(88.dp)
                                .clip(RoundedCornerShape(22.dp))
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(30.dp),
                            strokeWidth = 3.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.loading_feed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Thin Loading Progress Bar at the top edge
            if (!uiState.showOfflineScreen && uiState.loadProgress in 1..95) {
                LinearProgressIndicator(
                    progress = { uiState.loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.TopCenter),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            // Floating Top Banners (Reconnect status & Incoming Push Alerts)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedVisibility(
                    visible = uiState.showReconnectedBanner && uiState.isOnline,
                    enter = slideInVertically { -it } + fadeIn(),
                    exit = slideOutVertically { -it } + fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = HubSuccessGreen,
                        shadowElevation = 4.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.reconnected_banner),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = uiState.latestBannerNotification != null,
                    enter = slideInVertically { -it } + fadeIn(),
                    exit = slideOutVertically { -it } + fadeOut()
                ) {
                    uiState.latestBannerNotification?.let { item ->
                        IncomingNotificationBanner(
                            notification = item,
                            onClick = { viewModel.onNotificationClicked(item) },
                            onDismiss = { viewModel.dismissBannerNotification() }
                        )
                    }
                }
            }
        }
    }

    if (uiState.showPermissionBanner) {
        PermissionsSetupDialog(
            onAllowAllClick = {
                multiPermissionLauncher.launch(viewModel.getRequiredRuntimePermissions())
            },
            onDismissClick = { viewModel.dismissPermissionBanner() }
        )
    }

    if (showMediaSourceSheet) {
        MediaChooserSheet(
            onGalleryClick = {
                showMediaSourceSheet = false
                launchGalleryPicker()
            },
            onCameraClick = {
                showMediaSourceSheet = false
                launchCameraCapture()
            },
            onDismiss = {
                showMediaSourceSheet = false
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = null
            }
        )
    }

    if (uiState.showNotificationsSheet) {
        NotificationSheet(
            notifications = uiState.notifications,
            isOnline = uiState.isOnline,
            onDismiss = { viewModel.closeSheets() },
            onNotificationClick = { viewModel.onNotificationClicked(it) },
            onMarkAllRead = { viewModel.markAllNotificationsRead() },
            onClearAll = { viewModel.clearAllNotifications() },
            onSyncNow = { viewModel.syncNotificationsNow() }
        )
    }
}

private fun createTempCameraUri(context: Context): Uri? {
    return runCatching {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()
}

@Composable
private fun PermissionsSetupDialog(
    onAllowAllClick: () -> Unit,
    onDismissClick: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissClick,
        title = {
            Text(
                text = stringResource(R.string.perm_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.perm_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PermissionRow(
                    icon = Icons.Outlined.Phone,
                    title = stringResource(R.string.perm_item_phone),
                    desc = stringResource(R.string.perm_item_phone_desc)
                )
                PermissionRow(
                    icon = Icons.Outlined.Contacts,
                    title = stringResource(R.string.perm_item_contacts),
                    desc = stringResource(R.string.perm_item_contacts_desc)
                )
                PermissionRow(
                    icon = Icons.Outlined.Notifications,
                    title = stringResource(R.string.perm_item_notifications),
                    desc = stringResource(R.string.perm_item_notifications_desc)
                )
                PermissionRow(
                    icon = Icons.Outlined.CameraAlt,
                    title = stringResource(R.string.perm_item_camera),
                    desc = stringResource(R.string.perm_item_camera_desc)
                )
                PermissionRow(
                    icon = Icons.Outlined.PhotoLibrary,
                    title = stringResource(R.string.perm_item_gallery),
                    desc = stringResource(R.string.perm_item_gallery_desc)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onAllowAllClick,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("perm_allow_all_button")
            ) {
                Text(text = stringResource(R.string.perm_allow_all))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismissClick,
                modifier = Modifier.testTag("perm_later_button")
            ) {
                Text(text = stringResource(R.string.perm_later))
            }
        }
    )
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    desc: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaChooserSheet(
    onGalleryClick: () -> Unit,
    onCameraClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.chooser_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onGalleryClick)
                    .testTag("chooser_gallery_button")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        text = stringResource(R.string.chooser_gallery),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onCameraClick)
                    .testTag("chooser_camera_button")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        text = stringResource(R.string.chooser_camera),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomingNotificationBanner(
    notification: HubNotification,
    onClick: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("incoming_notification_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = notification.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = notification.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
