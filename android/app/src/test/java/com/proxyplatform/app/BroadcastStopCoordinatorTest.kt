package com.proxyplatform.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BroadcastStopCoordinatorTest {
    @Test fun `confirmed stop does not destroy or rebind the daemon`() = runBlocking {
        val result = BroadcastStopCoordinator(
            stopRemote = { true },
            releaseFailedDaemon = { error("must keep daemon") },
            isDownstreamStopped = { error("no additional probe needed") },
            pause = { error("no delay needed") },
        ).stop()
        assertTrue(result.isSuccess)
    }

    @Test fun `lost Binder reply followed by actual release is success`() = runBlocking {
        var cleanup = 0
        var reads = 0
        var pauses = 0
        val result = BroadcastStopCoordinator(
            stopRemote = { throw IllegalStateException("Binder reply lost") },
            releaseFailedDaemon = { cleanup++ },
            isDownstreamStopped = { ++reads >= 3 },
            pause = { pauses++ },
        ).stop()
        assertTrue(result.isSuccess)
        assertEquals(1, cleanup)
        assertEquals(3, reads)
        assertEquals(3, pauses)
    }

    @Test fun `remote error followed by confirmed release is not a false failure`() = runBlocking {
        val result = BroadcastStopCoordinator(
            stopRemote = { false }, releaseFailedDaemon = {},
            isDownstreamStopped = { true }, pause = {},
        ).stop()
        assertTrue(result.isSuccess)
    }

    @Test fun `an active or unreadable hotspot never counts as stopped`() = runBlocking {
        for (reading in listOf(false, null)) {
            var calls = 0
            val result = BroadcastStopCoordinator(
                stopRemote = { false }, releaseFailedDaemon = {},
                isDownstreamStopped = { calls++; reading }, pause = {}, attempts = 4,
            ).stop()
            assertTrue(result.isFailure)
            assertEquals(4, calls)
        }
    }

    @Test fun `a failed cleanup is harmless only when downstream release is proven`() = runBlocking {
        val result = BroadcastStopCoordinator(
            stopRemote = { false }, releaseFailedDaemon = { error("already dead") },
            isDownstreamStopped = { true }, pause = {},
        ).stop()
        assertTrue(result.isSuccess)
    }

    @Test fun `cancellation is not turned into a success or an ordinary failure`() = runBlocking {
        var cleanup = false
        try {
            BroadcastStopCoordinator(
                stopRemote = { throw CancellationException("cancelled") },
                releaseFailedDaemon = { cleanup = true },
                isDownstreamStopped = { true }, pause = {},
            ).stop()
            fail("Expected cancellation")
        } catch (_: CancellationException) {
            assertFalse(cleanup)
        }
    }
}
