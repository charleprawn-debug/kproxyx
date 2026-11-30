package com.proxyplatform.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AdbSetupPolicyTest {
    private fun state(
        supported: Boolean = true,
        ready: Boolean = false,
        developer: Boolean = true,
        usb: Boolean = true,
        wireless: Boolean = true,
        paired: Boolean = false,
    ) = AdbSetupPolicy.state(supported, ready, developer, usb, wireless, paired)

    @Test fun `USB debugging is requested before pairing or connecting`() {
        assertEquals(WirelessDebuggingManager.DebuggingState.USB_DISABLED, state(usb = false))
        assertEquals(WirelessDebuggingManager.DebuggingState.USB_DISABLED, state(usb = false, paired = true))
        assertEquals(WirelessDebuggingManager.DebuggingState.WIRELESS_DISABLED, state(wireless = false))
    }

    @Test fun `a live service does not become disconnected when bootstrap settings are off`() {
        assertEquals(WirelessDebuggingManager.DebuggingState.READY,
            state(ready = true, developer = false, usb = false, wireless = false))
    }

    @Test fun `developer options and platform checks precede USB setup`() {
        assertEquals(WirelessDebuggingManager.DebuggingState.UNSUPPORTED_ANDROID_VERSION, state(supported = false))
        assertEquals(WirelessDebuggingManager.DebuggingState.DEVELOPER_DISABLED, state(developer = false, usb = false))
    }

    @Test fun `pairing state is respected after setup and after service death`() {
        assertEquals(WirelessDebuggingManager.DebuggingState.NOT_PAIRED, state())
        assertEquals(WirelessDebuggingManager.DebuggingState.PAIRED_NOT_CONNECTED, state(paired = true))
        assertEquals(WirelessDebuggingManager.DebuggingState.USB_DISABLED, state(ready = false, usb = false, paired = true))
    }
}
