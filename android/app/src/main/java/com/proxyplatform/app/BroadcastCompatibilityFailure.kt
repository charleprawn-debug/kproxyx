package com.proxyplatform.app

import dev.shizzi.CapabilityResult
import dev.shizzi.isFixableByModuleInstall

/** Keep the privileged report intact; do not turn a repairable device into a generic error. */
internal class BroadcastCompatibilityFailure(
    val capabilities: List<CapabilityResult>,
    val canInstallModule: Boolean,
) : IllegalStateException("Required tethering APIs are unavailable: $capabilities")

internal fun broadcastModuleRepairAllowed(
    capabilities: List<CapabilityResult>,
    sdkInt: Int,
    abis: List<String>,
    installedVersion: Long?,
    repairVersion: Long,
): Boolean = capabilities.isFixableByModuleInstall(sdkInt, abis) &&
    (installedVersion == null || installedVersion < repairVersion)
