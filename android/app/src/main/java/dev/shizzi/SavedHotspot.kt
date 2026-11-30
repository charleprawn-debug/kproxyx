package dev.shizzi

import android.content.Context

/** Backported from carlelieser/shizzi, c22f24f (MIT; see THIRD_PARTY_NOTICES.md). */
fun hotspotBandFallback(savedBand: Int): Int? =
    if (savedBand and 1 != 0) null else savedBand or 1

sealed interface BandFallback {
    data class Ready(val config: Any, val savedBand: Int, val band: Int) : BandFallback
    data class NotNeeded(val savedBand: Int) : BandFallback
    data class Unavailable(val reason: String) : BandFallback
}

class SavedHotspot(private val context: Context) {
    fun bandFallback(): BandFallback = runCatching<BandFallback> {
        val wifi = context.getSystemService(Context.WIFI_SERVICE)
            ?: error("wifi service unavailable")
        val saved = wifi.javaClass.getMethod("getSoftApConfiguration").invoke(wifi)
            ?: error("no saved hotspot configuration")
        val savedBand = saved.javaClass.getMethod("getBand").invoke(saved) as Int
        val band = hotspotBandFallback(savedBand) ?: return@runCatching BandFallback.NotNeeded(savedBand)
        val builderClass = Class.forName("android.net.wifi.SoftApConfiguration\$Builder")
        val builder = builderClass.getConstructor(saved.javaClass).newInstance(saved)
        builderClass.getMethod("setBand", Int::class.javaPrimitiveType).invoke(builder, band)
        // Request-scoped clone: never overwrite the user's saved SSID/password/config.
        BandFallback.Ready(builderClass.getMethod("build").invoke(builder)!!, savedBand, band)
    }.getOrElse { BandFallback.Unavailable("${it.cause?.message ?: it.message}") }
}
