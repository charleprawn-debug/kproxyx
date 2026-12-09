package com.proxyplatform.app

import dev.shizzi.CapabilityResult

/** Which privileged channel carries the broadcast session. */
internal enum class BroadcastRoute { EMBEDDED_ADB, EXTERNAL_SHIZUKU }

/**
 * Wireless ADB with the embedded server stays the default. The external
 * Shizuku manager (the channel Shizzi itself uses) takes over when the device
 * was already switched to it, when the embedded helper could not be reached, or
 * when the embedded helper reports that a required tethering API is missing.
 *
 * @param embeddedCapabilities null while the embedded helper has not answered.
 */
internal fun broadcastStartRoute(
    externalRouteSelected: Boolean,
    embeddedHelperFailed: Boolean,
    embeddedCapabilities: List<CapabilityResult>?,
): BroadcastRoute = when {
    externalRouteSelected -> BroadcastRoute.EXTERNAL_SHIZUKU
    embeddedHelperFailed -> BroadcastRoute.EXTERNAL_SHIZUKU
    embeddedCapabilities == null -> BroadcastRoute.EMBEDDED_ADB
    embeddedCapabilities.isEmpty() -> BroadcastRoute.EXTERNAL_SHIZUKU
    embeddedCapabilities.any { !it.isPresent } -> BroadcastRoute.EXTERNAL_SHIZUKU
    else -> BroadcastRoute.EMBEDDED_ADB
}

/** A helper that just failed is not retried by background polling for a while. */
internal fun embeddedHelperBackoffActive(failedAtMs: Long, nowMs: Long, windowMs: Long): Boolean =
    failedAtMs > 0L && nowMs >= failedAtMs && nowMs - failedAtMs < windowMs
