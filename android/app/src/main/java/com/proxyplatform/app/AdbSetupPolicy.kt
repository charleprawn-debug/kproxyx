package com.proxyplatform.app

/** Startup settings are not a substitute for the detached Binder's liveness. */
internal object AdbSetupPolicy {
    fun state(
        supported: Boolean,
        serviceReady: Boolean,
        developerEnabled: Boolean,
        usbEnabled: Boolean,
        wirelessEnabled: Boolean,
        paired: Boolean,
    ): WirelessDebuggingManager.DebuggingState = when {
        !supported -> WirelessDebuggingManager.DebuggingState.UNSUPPORTED_ANDROID_VERSION
        serviceReady -> WirelessDebuggingManager.DebuggingState.READY
        !developerEnabled -> WirelessDebuggingManager.DebuggingState.DEVELOPER_DISABLED
        !usbEnabled -> WirelessDebuggingManager.DebuggingState.USB_DISABLED
        !wirelessEnabled -> WirelessDebuggingManager.DebuggingState.WIRELESS_DISABLED
        paired -> WirelessDebuggingManager.DebuggingState.PAIRED_NOT_CONNECTED
        else -> WirelessDebuggingManager.DebuggingState.NOT_PAIRED
    }
}
