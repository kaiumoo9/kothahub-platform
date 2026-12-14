package com.example.webview

import android.webkit.JavascriptInterface
import com.example.model.DiscoveredNavRoutes
import com.example.model.NotificationCategory
import org.json.JSONArray
import org.json.JSONObject

data class CapturedWebNotification(
    val signature: String,
    val title: String,
    val body: String,
    val targetPath: String,
    val category: NotificationCategory
)

class KothaHubJsInterface(
    private val onWebNotificationReceived: (CapturedWebNotification) -> Unit,
    private val onBadgeUpdateReceived: (
        titleCount: Int,
        alertCount: Int,
        msgCount: Int,
        items: List<CapturedWebNotification>,
        navRoutes: DiscoveredNavRoutes
    ) -> Unit
) {

    @JavascriptInterface
    fun onWebNotification(
        title: String?,
        body: String?,
        targetUrl: String?,
        tag: String?,
        category: String?
    ) {
        val safeTitle = title?.trim().orEmpty().ifBlank { "KothaHub" }
        val safeBody = body?.trim().orEmpty()
        val safePath = sanitizeToInternalPath(targetUrl)
        val cat = if (category.equals("MESSAGE", ignoreCase = true) ||
            safePath.contains("message", ignoreCase = true) ||
            safePath.contains("chat", ignoreCase = true)
        ) {
            NotificationCategory.MESSAGE
        } else {
            NotificationCategory.ALERT
        }
        val sig = tag?.takeIf { it.isNotBlank() }
            ?: "web_${safeTitle.hashCode()}_${safeBody.hashCode()}_${safePath.hashCode()}"

        onWebNotificationReceived(
            CapturedWebNotification(
                signature = sig,
                title = safeTitle,
                body = safeBody,
                targetPath = safePath,
                category = cat
            )
        )
    }

    @JavascriptInterface
    fun onStateSnapshot(payloadJson: String?) {
        if (payloadJson.isNullOrBlank()) return
        try {
            val root = JSONObject(payloadJson)
            val titleCount = root.optInt("titleCount", 0)
            val alertCount = root.optInt("alertCount", 0)
            val msgCount = root.optInt("msgCount", 0)

            val items = mutableListOf<CapturedWebNotification>()
            val arr = root.optJSONArray("items") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val text = obj.optString("text", "").trim()
                val title = obj.optString("title", "KothaHub").trim()
                val href = sanitizeToInternalPath(obj.optString("href", ""))
                val isMsg = obj.optBoolean("isMessage", false)
                if (text.isNotBlank()) {
                    val sig = "dom_${title.hashCode()}_${text.hashCode()}_${href.hashCode()}"
                    items.add(
                        CapturedWebNotification(
                            signature = sig,
                            title = title.ifBlank { "KothaHub" },
                            body = text,
                            targetPath = href,
                            category = if (isMsg) NotificationCategory.MESSAGE else NotificationCategory.ALERT
                        )
                    )
                }
            }

            val navObj = root.optJSONObject("nav")
            val navRoutes = if (navObj != null) {
                DiscoveredNavRoutes(
                    feedUrl = navObj.optString("feed").takeIf { it.isNotBlank() },
                    messagesUrl = navObj.optString("messages").takeIf { it.isNotBlank() },
                    notificationsUrl = navObj.optString("notifications").takeIf { it.isNotBlank() },
                    profileUrl = navObj.optString("profile").takeIf { it.isNotBlank() }
                )
            } else {
                DiscoveredNavRoutes()
            }

            onBadgeUpdateReceived(titleCount, alertCount, msgCount, items, navRoutes)
        } catch (_: Exception) {
            // Ignore malformed DOM snapshot
        }
    }

    private fun sanitizeToInternalPath(rawUrl: String?): String {
        if (rawUrl.isNullOrBlank()) return "/"
        return try {
            val trimmed = rawUrl.trim()
            if (trimmed.startsWith("/")) {
                trimmed
            } else {
                val uri = android.net.Uri.parse(trimmed)
                val path = uri.path.orEmpty().ifBlank { "/" }
                val query = uri.query?.let { "?$it" }.orEmpty()
                "$path$query"
            }
        } catch (_: Exception) {
            "/"
        }
    }
}

object KothaHubScriptBridge {

    const val BRIDGE_NAME = "KothaHubAndroid"

    /**
     * Runs as early as possible (onPageCommitVisible & onPageFinished) to guarantee
     * crisp, zero-blur, instant 0.0001s thumbnails on all Reels and Videos.
     */
    val MEDIA_OPTIMIZER_SCRIPT = """
        (function() {
            try {
                if (!document.getElementById('kh-media-optimizer-style')) {
                    var style = document.createElement('style');
                    style.id = 'kh-media-optimizer-style';
                    style.textContent = [
                        'video, video[poster], [class*="reel"] img, [class*="video"] img, [class*="thumb"] img, [class*="poster"] img {',
                        '  filter: none !important;',
                        '  -webkit-filter: none !important;',
                        '  opacity: 1 !important;',
                        '  transition: none !important;',
                        '  image-rendering: -webkit-optimize-contrast !important;',
                        '  transform: translateZ(0);',
                        '}',
                        'video {',
                        '  background-color: transparent;',
                        '}'
                    ].join('\n');
                    (document.head || document.documentElement).appendChild(style);
                }

                function hydrateImage(img) {
                    if (!img || img.__khHydrated) return;
                    img.__khHydrated = true;
                    try {
                        img.loading = 'eager';
                        img.decoding = 'sync';
                        var lazySrc = img.getAttribute('data-src') || img.getAttribute('data-lazy') || img.getAttribute('data-original');
                        if (lazySrc && (!img.getAttribute('src') || img.getAttribute('src').indexOf('data:image') === 0)) {
                            img.setAttribute('src', lazySrc);
                        }
                        img.style.filter = 'none';
                        img.style.opacity = '1';
                    } catch (e) {}
                }

                function primeVideoAtFirstFrame(video) {
                    if (!video || video.__khPrimed) return;
                    video.__khPrimed = true;
                    try {
                        video.setAttribute('playsinline', '');
                        video.setAttribute('webkit-playsinline', '');
                        video.playsInline = true;
                        video.preload = 'auto';

                        var lazyPoster = video.getAttribute('data-poster') || video.getAttribute('data-thumb');
                        if (lazyPoster && !video.getAttribute('poster')) {
                            video.setAttribute('poster', lazyPoster);
                        }

                        var lazySrc = video.getAttribute('data-src');
                        if (lazySrc && !video.getAttribute('src') && !video.querySelector('source')) {
                            video.setAttribute('src', lazySrc);
                        }

                        var seekInstantFrame = function() {
                            try {
                                if (video.paused && video.currentTime === 0 && video.readyState >= 1) {
                                    video.currentTime = 0.0001;
                                }
                            } catch (e) {}
                        };

                        var capturePosterIfNeeded = function() {
                            try {
                                if (!video.getAttribute('poster') && video.videoWidth > 0 && video.videoHeight > 0) {
                                    var canvas = document.createElement('canvas');
                                    canvas.width = video.videoWidth;
                                    canvas.height = video.videoHeight;
                                    var ctx = canvas.getContext('2d');
                                    if (ctx) {
                                        ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
                                        var dataUrl = canvas.toDataURL('image/jpeg', 0.88);
                                        if (dataUrl && dataUrl.length > 64) {
                                            video.setAttribute('poster', dataUrl);
                                        }
                                    }
                                }
                            } catch (e) {}
                        };

                        video.addEventListener('loadedmetadata', seekInstantFrame, { once: true });
                        video.addEventListener('loadeddata', function() {
                            seekInstantFrame();
                            capturePosterIfNeeded();
                        }, { once: true });

                        if (video.readyState >= 1) {
                            seekInstantFrame();
                        }
                        if (video.readyState >= 2) {
                            capturePosterIfNeeded();
                        }
                    } catch (e) {}
                }

                function scanMedia() {
                    var imgs = document.querySelectorAll('img');
                    for (var i = 0; i < imgs.length; i++) hydrateImage(imgs[i]);
                    var videos = document.querySelectorAll('video');
                    for (var j = 0; j < videos.length; j++) primeVideoAtFirstFrame(videos[j]);
                }

                window.__kothaHubOptimizeMedia = scanMedia;
                scanMedia();

                if (!window.__khMediaObserverInstalled && typeof MutationObserver !== 'undefined') {
                    window.__khMediaObserverInstalled = true;
                    var mediaObs = new MutationObserver(function(mutations) {
                        for (var i = 0; i < mutations.length; i++) {
                            var added = mutations[i].addedNodes;
                            for (var j = 0; j < added.length; j++) {
                                var node = added[j];
                                if (node && node.nodeType === 1) {
                                    if (node.tagName === 'VIDEO') primeVideoAtFirstFrame(node);
                                    else if (node.tagName === 'IMG') hydrateImage(node);
                                    if (node.querySelectorAll) {
                                        var subVideos = node.querySelectorAll('video');
                                        for (var v = 0; v < subVideos.length; v++) primeVideoAtFirstFrame(subVideos[v]);
                                        var subImgs = node.querySelectorAll('img');
                                        for (var im = 0; im < subImgs.length; im++) hydrateImage(subImgs[im]);
                                    }
                                }
                            }
                        }
                    });
                    if (document.documentElement) {
                        mediaObs.observe(document.documentElement, { childList: true, subtree: true });
                    }
                }
            } catch (e) {}
        })();
    """.trimIndent()

    val INJECTION_SCRIPT = """
        (function() {
            $MEDIA_OPTIMIZER_SCRIPT
            if (window.__kothaHubBridgeInstalled) {
                if (typeof window.__kothaHubScan === 'function') {
                    window.__kothaHubScan();
                }
                return;
            }
            window.__kothaHubBridgeInstalled = true;

            function cleanText(str) {
                if (!str) return '';
                return str
                    .replace(/https?:\/\/\S+/gi, '')
                    .replace(/kothahub\.com\S*/gi, '')
                    .replace(/\s+/g, ' ')
                    .trim();
            }

            // 1. Polyfill window.Notification so web notifications fire native Android push alerts
            try {
                var NativeNotif = function(title, options) {
                    options = options || {};
                    var body = cleanText(options.body || '');
                    var url = options.data && options.data.url ? options.data.url : (options.url || '/notifications');
                    var tag = options.tag || '';
                    if (window.$BRIDGE_NAME) {
                        window.$BRIDGE_NAME.onWebNotification(cleanText(title || 'KothaHub'), body, String(url), String(tag), 'ALERT');
                    }
                    this.title = title;
                    this.body = body;
                    this.close = function() {};
                };
                NativeNotif.permission = 'granted';
                NativeNotif.requestPermission = function(cb) {
                    if (typeof cb === 'function') cb('granted');
                    return Promise.resolve('granted');
                };
                window.Notification = NativeNotif;

                if (navigator.serviceWorker && typeof ServiceWorkerRegistration !== 'undefined') {
                    var origShow = ServiceWorkerRegistration.prototype.showNotification;
                    ServiceWorkerRegistration.prototype.showNotification = function(title, options) {
                        options = options || {};
                        var body = cleanText(options.body || '');
                        var url = options.data && options.data.url ? options.data.url : '/notifications';
                        var tag = options.tag || '';
                        if (window.$BRIDGE_NAME) {
                            window.$BRIDGE_NAME.onWebNotification(cleanText(title || 'KothaHub'), body, String(url), String(tag), 'ALERT');
                        }
                        if (typeof origShow === 'function') {
                            try { return origShow.apply(this, arguments); } catch (e) {}
                        }
                        return Promise.resolve();
                    };
                }
            } catch (e) {}

            function parseCount(el) {
                if (!el) return 0;
                var txt = (el.textContent || el.getAttribute('data-count') || '').trim();
                var m = txt.match(/\d+/);
                return m ? parseInt(m[0], 10) : 0;
            }

            function findNavRoutes() {
                var nav = { feed: '', messages: '', notifications: '', profile: '' };
                try {
                    var links = document.querySelectorAll('a[href]');
                    for (var i = 0; i < links.length; i++) {
                        var a = links[i];
                        var href = a.getAttribute('href') || '';
                        if (!href || href === '#' || href.indexOf('javascript:') === 0) continue;
                        var lower = href.toLowerCase();
                        var text = (a.textContent || a.getAttribute('title') || a.getAttribute('aria-label') || '').toLowerCase();
                        if (!nav.messages && (lower.indexOf('/messages') !== -1 || lower.indexOf('/chat') !== -1 || text.indexOf('message') !== -1 || text.indexOf('chat') !== -1)) {
                            nav.messages = href;
                        } else if (!nav.notifications && (lower.indexOf('/notification') !== -1 || text.indexOf('notification') !== -1)) {
                            nav.notifications = href;
                        } else if (!nav.profile && (lower.indexOf('/profile') !== -1 || lower.indexOf('/settings') !== -1 || text.indexOf('profile') !== -1)) {
                            nav.profile = href;
                        } else if (!nav.feed && (lower === '/' || lower.indexOf('/home') !== -1 || lower.indexOf('/feed') !== -1)) {
                            nav.feed = href;
                        }
                    }
                } catch (e) {}
                return nav;
            }

            function collectSnapshot() {
                try {
                    var titleCount = 0;
                    var titleMatch = (document.title || '').match(/^\s*\((\d+)\)/);
                    if (titleMatch) {
                        titleCount = parseInt(titleMatch[1], 10) || 0;
                    }

                    var alertCount = 0;
                    var msgCount = 0;

                    var notifSelectors = [
                        '[data-notifications-count]', '.notifications-count', '.notification-count',
                        '.unread-notifications', '#notifications-count', '[class*="notif"] .badge',
                        '[href*="notification"] .badge', '[aria-label*="notification" i] .badge'
                    ];
                    for (var i = 0; i < notifSelectors.length; i++) {
                        var el = document.querySelector(notifSelectors[i]);
                        var val = parseCount(el);
                        if (val > alertCount) alertCount = val;
                    }

                    var msgSelectors = [
                        '[data-messages-count]', '.messages-count', '.message-count',
                        '.unread-messages', '#messages-count', '[class*="message"] .badge',
                        '[href*="message"] .badge', '[href*="chat"] .badge'
                    ];
                    for (var j = 0; j < msgSelectors.length; j++) {
                        var mEl = document.querySelector(msgSelectors[j]);
                        var mVal = parseCount(mEl);
                        if (mVal > msgCount) msgCount = mVal;
                    }

                    var items = [];
                    var itemEls = document.querySelectorAll(
                        '.notification-list li, .notifications-list li, [class*="notification-item"], [class*="notif-item"], .dropdown-notifications li'
                    );
                    for (var k = 0; k < Math.min(itemEls.length, 10); k++) {
                        var item = itemEls[k];
                        var rawText = cleanText(item.innerText || item.textContent || '');
                        if (rawText.length > 4) {
                            var anchor = item.querySelector('a[href]');
                            var href = anchor ? anchor.getAttribute('href') : '/notifications';
                            var isUnread = item.className && (
                                String(item.className).toLowerCase().indexOf('unread') !== -1 ||
                                String(item.className).toLowerCase().indexOf('new') !== -1 ||
                                String(item.className).toLowerCase().indexOf('active') !== -1
                            );
                            if (isUnread || alertCount > 0) {
                                items.push({
                                    title: 'KothaHub',
                                    text: rawText.slice(0, 180),
                                    href: href || '/notifications',
                                    isMessage: false
                                });
                            }
                        }
                    }

                    var payload = {
                        titleCount: titleCount,
                        alertCount: alertCount,
                        msgCount: msgCount,
                        items: items,
                        nav: findNavRoutes()
                    };
                    if (window.$BRIDGE_NAME) {
                        window.$BRIDGE_NAME.onStateSnapshot(JSON.stringify(payload));
                    }
                } catch (e) {}
            }

            window.__kothaHubScan = collectSnapshot;

            var scanTimer = null;
            function scheduleScan() {
                if (scanTimer) clearTimeout(scanTimer);
                scanTimer = setTimeout(collectSnapshot, 600);
            }

            try {
                var observer = new MutationObserver(scheduleScan);
                if (document.body) {
                    observer.observe(document.body, { childList: true, subtree: true, characterData: true });
                }
                var titleEl = document.querySelector('title');
                if (titleEl) {
                    observer.observe(titleEl, { childList: true, characterData: true, subtree: true });
                }
            } catch (e) {}

            window.addEventListener('online', function() {
                setTimeout(collectSnapshot, 1200);
                setTimeout(collectSnapshot, 3500);
                if (typeof window.__kothaHubOptimizeMedia === 'function') {
                    setTimeout(window.__kothaHubOptimizeMedia, 300);
                }
            });

            setTimeout(collectSnapshot, 800);
            setTimeout(collectSnapshot, 3000);
        })();
    """.trimIndent()
}
