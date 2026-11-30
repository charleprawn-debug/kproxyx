package com.proxyplatform.app

import kotlinx.coroutines.CancellationException

/**
 * A lost stop reply is not evidence that Android failed to stop tethering.
 * Confirm through independent downstream state, never a freshly-bound idle
 * daemon. Null means unknown; it must never be reported as success.
 */
internal class BroadcastStopCoordinator(
    private val stopRemote: suspend () -> Boolean,
    private val releaseFailedDaemon: () -> Unit,
    private val isDownstreamStopped: suspend () -> Boolean?,
    private val pause: suspend () -> Unit,
    private val onUncertain: (Throwable) -> Unit = {},
    private val attempts: Int = 8,
) {
    suspend fun stop(): Result<Unit> {
        val failure = try {
            if (stopRemote()) return Result.success(Unit)
            IllegalStateException("Remote stop did not confirm release")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            error
        }
        onUncertain(failure)
        // Cleanup may finish a stop whose Binder reply was lost. It does not
        // itself prove that the hotspot is down.
        runCatching { releaseFailedDaemon() }
        repeat(attempts) {
            pause()
            val stopped = try {
                isDownstreamStopped()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (stopped == true) return Result.success(Unit)
        }
        return Result.failure(failure)
    }
}
