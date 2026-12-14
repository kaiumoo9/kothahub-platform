package com.example

import com.example.notifications.NotificationDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun notificationStripUrls_removesHttpsAndDomain() {
        val raw = "Karim liked your post on https://kothahub.com/posts/42 and kothahub.com/u/karim"
        val cleaned = NotificationDispatcher.stripUrls(raw)
        assertEquals("Karim liked your post on and", cleaned)
        assertFalse(cleaned.contains("kothahub.com", ignoreCase = true))
        assertFalse(cleaned.contains("https://", ignoreCase = true))
    }

    @Test
    fun notificationStripUrls_preservesNormalNotificationText() {
        val raw = "Sarah sent you a friend request"
        assertEquals(raw, NotificationDispatcher.stripUrls(raw))
    }
}
