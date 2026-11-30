package com.proxyplatform.app

import org.junit.Assert.*
import org.junit.Test

class BroadcastDownstreamStatusTest {
    @Test fun `only confirmed inactive WiFi counts as stopped`() {
        assertEquals(true, broadcastDownstreamStopped("Tethering:\n  Tether state:\n    wlan0 - AvailableState - lastError = 0"))
        assertEquals(false, broadcastDownstreamStopped("Tethering:\n  Tether state:\n    wlan0-ap - TetheredState - lastError = 0"))
    }

    @Test fun `empty and denied reports are unknown not success`() {
        for (raw in listOf("", "Tethering:", "Can't find service: tethering",
            "Permission Denial: can't dump Tethering", "SecurityException: Tether state:\n",
            "Tethering:\n  Tether state:\nPermission denied")) {
            assertNull(broadcastDownstreamStopped(raw))
        }
    }

    @Test fun `unowned Ethernet and USB do not make hotspot stop fail`() {
        val raw = """
            Tethering:
              Configuration:
                tetherableWifiRegexs: [wlan\d+]
                tetherableUsbRegexs: [rndis\d+]
              Tether state:
                eth0 - TetheredState - lastError = 0
                rndis0 - TetheredState - lastError = 0
                wlan0 - AvailableState - lastError = 0
        """.trimIndent()
        assertEquals(true, broadcastDownstreamStopped(raw))
    }
}
