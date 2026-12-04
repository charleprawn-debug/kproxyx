package com.proxyplatform.app

import dev.shizzi.Capability
import dev.shizzi.CapabilityResult
import org.junit.Assert.*
import org.junit.Test

class BroadcastModuleRepairTest {
    private val missingPreference = listOf(
        CapabilityResult(Capability.TEST_NETWORK, true, "test network exists"),
        CapabilityResult(Capability.PREFER_TEST_NETWORKS, false, "missing"),
    )

    private fun allowed(
        sdk: Int = 30,
        abis: List<String> = listOf("arm64-v8a"),
        installed: Long? = 300_000_000,
        capabilities: List<CapabilityResult> = missingPreference,
    ) = broadcastModuleRepairAllowed(capabilities, sdk, abis, installed, 311_314_000)

    @Test fun `Android 11 and 12 missing selection API retain recovery path`() {
        for (sdk in listOf(30, 31, 32)) assertTrue(allowed(sdk = sdk))
    }

    @Test fun `newer modules are never downgraded`() {
        for (version in listOf(311_314_000L, 331_000_000L, Long.MAX_VALUE))
            assertFalse(allowed(installed = version))
    }

    @Test fun `unknown module version may be offered but Android validates installation`() {
        assertTrue(allowed(installed = null))
    }

    @Test fun `compatible and incomplete reports cannot authorize repair`() {
        assertFalse(allowed(capabilities = missingPreference.map { it.copy(isPresent = true) }))
        assertFalse(allowed(capabilities = emptyList()))
        assertFalse(allowed(capabilities = missingPreference.filter { it.capability != Capability.TEST_NETWORK }))
        assertFalse(allowed(capabilities = missingPreference.map { it.copy(isPresent = false) }))
    }

    @Test fun `wrong SDK and ABI never receive arm64 module`() {
        for (sdk in listOf(26, 29, 33, 34, 35, 36)) assertFalse(allowed(sdk = sdk))
        for (abi in listOf("armeabi-v7a", "x86", "x86_64")) assertFalse(allowed(abis = listOf(abi)))
    }

    @Test fun `failure preserves capability details and explicit eligibility`() {
        val failure = BroadcastCompatibilityFailure(missingPreference, true)
        assertSame(missingPreference, failure.capabilities)
        assertTrue(failure.canInstallModule)
    }

    @Test fun `repair failure message preserves actual download or staging cause`() {
        val failure = IllegalStateException(
            "Android rejected the compatibility module",
            IllegalArgumentException("INSTALL_FAILED_INVALID_APK"),
        )

        val arabic = broadcastRepairFailureMessage(failure, arabic = true)
        val english = broadcastRepairFailureMessage(failure, arabic = false)

        assertTrue(arabic.contains("INSTALL_FAILED_INVALID_APK"))
        assertTrue(english.contains("Android rejected the compatibility module"))
        assertTrue(english.contains("diagnostics log"))
    }

    @Test fun `repair failure message collapses whitespace and caps displayed details`() {
        val failure = IllegalStateException("bad\n" + "x".repeat(500))
        val message = broadcastRepairFailureMessage(failure, arabic = false)

        assertFalse(message.contains('\n'))
        assertTrue(message.length < 400)
    }
}
