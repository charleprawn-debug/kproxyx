package dev.shizzi

/** Stable, non-sensitive failure identifiers shared by the helper and UI. */
enum class SessionPhase {
    IDLE, TEST_NETWORK, DATAPATH, VPN, UPSTREAM_SELECTION, HOTSPOT, UPSTREAM_VERIFICATION, ACTIVE;

    val errorCode: String get() = when (this) {
        TEST_NETWORK -> "TEST_NETWORK_FAILED"
        DATAPATH -> "DATAPATH_FAILED"
        VPN -> "VPN_FAILED"
        UPSTREAM_SELECTION -> "UPSTREAM_SELECTION_FAILED"
        HOTSPOT -> "HOTSPOT_FAILED"
        UPSTREAM_VERIFICATION -> "UPSTREAM_VERIFICATION_FAILED"
        else -> "START_FAILED"
    }
}
