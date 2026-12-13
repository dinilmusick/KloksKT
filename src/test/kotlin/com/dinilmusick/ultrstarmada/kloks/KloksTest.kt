package com.dinilmusick.ultrstarmada.kloks

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KloksTest {
    @Test
    fun `SseParser parses multi-line events and ignores comments`() {
        val parser = SseParser()
        val payload = ": keepalive\nid: 42\nevent: worker.update\nretry: 1500\ndata: line1\ndata: line2\n\n"
        val events = parser.parse(payload)
        assertEquals(1, events.size)
        assertEquals("42", events[0].id)
        assertEquals("worker.update", events[0].event)
        assertEquals("line1\nline2", events[0].data)
        assertEquals(1500L, events[0].retryMs)
    }

    @Test
    fun `AuthSessionManager persists and expires sessions`() {
        val manager = AuthSessionManager(InMemoryKeyValueStore())
        manager.saveSession(AuthSession("tok-123", "acc-1", 1_000L))
        assertNotNull(manager.currentSession(500L))
        assertTrue(manager.isAuthenticated(999L))
        assertNull(manager.currentSession(1_000L))
        assertFalse(manager.isAuthenticated(1_500L))
    }

    @Test
    fun `UpdateChecker distinguishes upToDate, optional, and mandatory updates`() {
        val manifest = AppUpdateManifest("2.0.0", "1.5.0", "https://updates.example.com/app.apk")
        assertEquals(UpdateCheckResult.UpToDate, UpdateChecker.check("2.0.0", manifest))
        assertTrue(UpdateChecker.check("1.6.0", manifest) is UpdateCheckResult.OptionalUpdate)
        assertTrue(UpdateChecker.check("1.4.9", manifest) is UpdateCheckResult.MandatoryUpdate)
    }
}
