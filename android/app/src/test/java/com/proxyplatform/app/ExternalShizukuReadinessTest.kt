package com.proxyplatform.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalShizukuReadinessTest {
    @Test fun `only shell or root binder identities count as ready`() {
        assertTrue(externalShizukuReady("READY:2000"))
        assertTrue(externalShizukuReady("READY:0"))
        assertFalse(externalShizukuReady("READY:1000"))
        assertFalse(externalShizukuReady("READY:unknown"))
    }

    @Test fun `install run and permission states are never treated as ready`() {
        for (status in listOf("NOT_INSTALLED", "NOT_RUNNING", "PERMISSION_REQUIRED", "UNSUPPORTED_UID:10000", "")) {
            assertFalse(status, externalShizukuReady(status))
        }
    }
}
