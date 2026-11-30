package com.proxyplatform.app

import dev.shizzi.DownstreamReading
import dev.shizzi.TetheringType
import dev.shizzi.UpstreamObservation
import dev.shizzi.readDownstream

/** Fail closed on denied, malformed, missing-service, or truncated dumps. */
internal fun broadcastDownstreamStopped(raw: String): Boolean? {
    if (raw.contains("permission denial", ignoreCase = true) ||
        raw.contains("permission denied", ignoreCase = true) ||
        raw.contains("exception", ignoreCase = true) ||
        !Regex("""(?im)^\s*Tether state:\s*$""").containsMatchIn(raw)) return null
    return when (readDownstream(UpstreamObservation(raw, emptyList(), false), listOf(TetheringType.WIFI))) {
        DownstreamReading.None -> true
        DownstreamReading.Unknown -> null
        is DownstreamReading.Tethered -> false
    }
}
