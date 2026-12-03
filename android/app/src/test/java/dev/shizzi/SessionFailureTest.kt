package dev.shizzi

import org.junit.Assert.*
import org.junit.Test

class SessionFailureTest {
    @Test fun `startup stages have stable distinct failure codes`() {
        val stages = listOf(SessionPhase.TEST_NETWORK, SessionPhase.DATAPATH, SessionPhase.VPN,
            SessionPhase.UPSTREAM_SELECTION, SessionPhase.HOTSPOT, SessionPhase.UPSTREAM_VERIFICATION)
        assertEquals(stages.size, stages.map { it.errorCode }.toSet().size)
        assertTrue(stages.all { it.errorCode.endsWith("_FAILED") })
    }

    @Test fun `pm must exit successfully and explicitly confirm staging`() {
        assertTrue(isSuccessfulApexStage(0, "Success\n"))
        assertTrue(isSuccessfulApexStage(0, "Note: staged install\n  Success \n"))
        // PackageManagerShellCommand on Android 11 and 12 uses this exact
        // message after waiting for a staged APEX session to become ready.
        assertTrue(isSuccessfulApexStage(0, "Success. Reboot device to apply staged session\n"))
        assertFalse(isSuccessfulApexStage(1, "Success. Reboot device to apply staged session"))
        assertFalse(isSuccessfulApexStage(0, "Success. Reboot device to apply staged session\nFailure [INSTALL_FAILED]"))
        assertFalse(isSuccessfulApexStage(1, "Success"))
        assertFalse(isSuccessfulApexStage(0, ""))
        assertFalse(isSuccessfulApexStage(0, "Failure [INSTALL_FAILED]"))
        assertFalse(isSuccessfulApexStage(0, "Error: no success reported"))
        assertFalse(isSuccessfulApexStage(0, "Success\nFailure [INSTALL_FAILED]"))
        assertFalse(isSuccessfulApexStage(0, "Success\nError: session failed"))
    }
}
