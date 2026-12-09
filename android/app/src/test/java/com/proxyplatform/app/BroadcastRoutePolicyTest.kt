package com.proxyplatform.app

import dev.shizzi.Capability
import dev.shizzi.CapabilityResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BroadcastRoutePolicyTest {
    private val complete = listOf(
        CapabilityResult(Capability.TEST_NETWORK, true, "present"),
        CapabilityResult(Capability.PREFER_TEST_NETWORKS, true, "present"),
    )
    private val missingPreference = complete.map {
        if (it.capability == Capability.PREFER_TEST_NETWORKS) it.copy(isPresent = false) else it
    }

    @Test fun `compatible devices keep using Wireless ADB`() {
        assertEquals(BroadcastRoute.EMBEDDED_ADB, broadcastStartRoute(false, false, complete))
        assertEquals(BroadcastRoute.EMBEDDED_ADB, broadcastStartRoute(false, false, null))
    }

    @Test fun `devices needing compatibility repair use Shizuku`() {
        assertEquals(BroadcastRoute.EXTERNAL_SHIZUKU, broadcastStartRoute(false, false, missingPreference))
        assertEquals(BroadcastRoute.EXTERNAL_SHIZUKU, broadcastStartRoute(false, false, emptyList()))
    }

    @Test fun `an unreachable embedded helper falls back to Shizuku`() {
        assertEquals(BroadcastRoute.EXTERNAL_SHIZUKU, broadcastStartRoute(false, true, null))
    }

    @Test fun `a device switched to Shizuku stays on Shizuku`() {
        assertEquals(BroadcastRoute.EXTERNAL_SHIZUKU, broadcastStartRoute(true, false, complete))
    }

    @Test fun `helper failure backoff expires after its window`() {
        assertFalse(embeddedHelperBackoffActive(0L, 10_000L, 5_000L))
        assertTrue(embeddedHelperBackoffActive(8_000L, 10_000L, 5_000L))
        assertFalse(embeddedHelperBackoffActive(1_000L, 10_000L, 5_000L))
        assertFalse(embeddedHelperBackoffActive(20_000L, 10_000L, 5_000L))
    }
}
