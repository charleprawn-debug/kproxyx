package dev.shizzi

import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class BroadcastCompatibilityRegressionTest {
    @Test fun `band fallback adds 2GHz without dropping saved bands`() {
        assertNull(hotspotBandFallback(1))
        assertNull(hotspotBandFallback(3))
        assertNull(hotspotBandFallback(7))
        assertEquals(3, hotspotBandFallback(2))
        assertEquals(5, hotspotBandFallback(4))
        assertEquals(7, hotspotBandFallback(6))
    }

    private val configured = """
        Tethering:
          Configuration:
            tetherableUsbRegexs: [rndis\d+, usb\d+]
            tetherableNcmRegexs: [ncm\d+]
            tetherableWifiRegexs: [ap_br_wlan\d+, wlan\d+-ap]
            tetherableWifiP2pRegexs: [p2p-wlan\d+-\d+]
            tetherableBluetoothRegexs: [bt-pan]
          Tether state:
            ap_br_wlan0 - TetheredState - lastError = 0
            wlan1-ap - TetheredState - lastError = 0
            rndis0 - TetheredState - lastError = 0
            ncm0 - TetheredState - lastError = 0
            bt-pan - TetheredState - lastError = 0
            eth0.10 - TetheredState - lastError = 0
            p2p-wlan0-0 - TetheredState - lastError = 0
            wlan9 - AvailableState - lastError = 0
    """.trimIndent()

    private fun observed(dump: String, timeout: Boolean = false) =
        UpstreamObservation(dump, emptyList(), timeout)

    @Test fun `OEM interfaces are typed by system regexes not their names`() {
        assertEquals(
            setOf(TetheringType.WIFI, TetheringType.USB, TetheringType.NCM,
                TetheringType.BLUETOOTH, TetheringType.ETHERNET),
            activeDownstreamTypes(configured),
        )
        val wifi = readDownstream(observed(configured), listOf(TetheringType.WIFI))
        assertEquals(listOf("ap_br_wlan0", "wlan1-ap"), (wifi as DownstreamReading.Tethered).names)
        assertEquals(TetheringType.ETHERNET, typedTetheredInterfaces(configured)?.get("eth0.10"))
        assertNull(typedTetheredInterfaces(configured)?.get("p2p-wlan0-0"))
    }

    @Test fun `timeout is unknown and never confirms release`() {
        assertEquals(DownstreamReading.Unknown, readDownstream(observed(configured, true), TetheringType.entries))
        assertNotNull(DownstreamReading.Unknown.problem)
        assertNull(DownstreamReading.None.problem)
    }

    @Test fun `legacy dumps still recognize hyphenated hotspot interfaces`() {
        val dump = "wlan0-ap - TetheredState - lastError = 0"
        assertNull(activeDownstreamTypes(dump))
        val wifi = readDownstream(observed(dump), listOf(TetheringType.WIFI))
        assertEquals(listOf("wlan0-ap"), (wifi as DownstreamReading.Tethered).names)
    }

    @Test fun `restart restores unowned tethering without claiming it`() {
        val plan = planDownstreamRestart(
            listOf(TetheringType.WIFI),
            setOf(TetheringType.WIFI, TetheringType.USB, TetheringType.ETHERNET),
            DownstreamReading.Tethered(listOf("rndis0")),
        )
        assertEquals(listOf(TetheringType.WIFI, TetheringType.USB, TetheringType.ETHERNET), plan.toStop)
        assertEquals(listOf(TetheringType.USB, TetheringType.ETHERNET), plan.toRestore)
    }

    @Test fun `idle USB remains untouched and owned types are not restored`() {
        val plan = planDownstreamRestart(
            listOf(TetheringType.WIFI, TetheringType.USB), setOf(TetheringType.WIFI), DownstreamReading.None,
        )
        assertEquals(listOf(TetheringType.WIFI), plan.toStop)
        assertTrue(plan.toRestore.isEmpty())
    }

    @Test fun `VPN DNS is kept in order instead of forcing public DNS`() {
        val vpn = listOf(InetAddress.getByName("10.8.0.1"), InetAddress.getByName("fd00::53"))
        assertEquals(vpn, chooseSessionDns(vpn))
        assertEquals(listOf("2001:4860:4860::8888", "8.8.8.8").map(InetAddress::getByName),
            chooseSessionDns(emptyList()))
    }

    @Test fun `module repair is limited to old arm64 platforms with missing selection API`() {
        val missingSelection = listOf(
            CapabilityResult(Capability.TEST_NETWORK, true, ""),
            CapabilityResult(Capability.PREFER_TEST_NETWORKS, false, ""),
        )
        for (sdk in listOf(30, 31, 32)) assertTrue(missingSelection.isFixableByModuleInstall(sdk, listOf("arm64-v8a")))
        for (sdk in listOf(26, 29, 33, 34, 35, 36)) assertFalse(missingSelection.isFixableByModuleInstall(sdk, listOf("arm64-v8a")))
        for (abi in listOf("armeabi-v7a", "x86", "x86_64")) assertFalse(missingSelection.isFixableByModuleInstall(30, listOf(abi)))
        assertFalse(missingSelection.map { it.copy(isPresent = true) }.isFixableByModuleInstall(30, listOf("arm64-v8a")))
        assertFalse(missingSelection.map { it.copy(isPresent = false) }.isFixableByModuleInstall(30, listOf("arm64-v8a")))
    }
}
