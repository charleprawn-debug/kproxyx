package com.proxyplatform.app

internal fun externalShizukuReady(status: String): Boolean {
    if (!status.startsWith("READY:")) return false
    return status.substringAfter(':').toIntOrNull() in setOf(0, 2_000)
}
