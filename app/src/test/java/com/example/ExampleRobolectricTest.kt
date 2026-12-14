package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.notifications.NotificationDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches KothaHub`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("KothaHub", appName)
    }

    @Test
    fun `offline strings never expose domain URLs`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val offlineStrings = listOf(
            context.getString(R.string.offline_title),
            context.getString(R.string.offline_subtitle),
            context.getString(R.string.offline_auto_waiting),
            context.getString(R.string.reconnected_banner),
            context.getString(R.string.loading_feed)
        )
        offlineStrings.forEach { text ->
            assertFalse(text.contains("kothahub.com", ignoreCase = true))
            assertFalse(text.contains("http://", ignoreCase = true))
            assertFalse(text.contains("https://", ignoreCase = true))
        }
    }

    @Test
    fun `notification URL stripping removes domain links cleanly`() {
        val raw = "Rahim commented on your post at https://kothahub.com/post/123"
        val cleaned = NotificationDispatcher.stripUrls(raw)
        assertEquals("Rahim commented on your post at", cleaned)
    }
}
