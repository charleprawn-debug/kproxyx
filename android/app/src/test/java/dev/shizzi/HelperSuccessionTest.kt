package dev.shizzi

import org.junit.Assert.*
import org.junit.Test

class HelperSuccessionTest {
    private val name = "com.proxyplatform.app:probe"

    @Test fun `debug and release runtime process names are accepted without accepting other processes`() {
        val pkg = "com.proxyplatform.app"
        assertTrue(isBroadcastHelperName("$pkg:probe", pkg))
        assertTrue(isBroadcastHelperName("$pkg:user_service", pkg))
        for (candidate in listOf(pkg, "$pkg:feature_proxy", "${pkg}.debug:probe", "dev.shizzi:probe"))
            assertFalse(isBroadcastHelperName(candidate, pkg))
    }

    @Test fun `only exact older broadcast helpers are selected`() {
        val commands = mapOf(
            100 to name,
            101 to "$name\u0000--old-arg",
            102 to "com.proxyplatform.app",
            103 to "com.proxyplatform.app:feature_proxy",
            104 to "kproxyx_shizuku_com_proxyplatform_app",
            105 to "dev.shizzi:probe",
            106 to "com.proxyplatform.app.debug:probe",
            107 to "${name}_other",
        )
        assertEquals(listOf(101), otherHelperPids(commands, 100, name))
    }

    @Test fun `own process is never selected and output order is deterministic`() {
        assertEquals(listOf(10, 30), otherHelperPids(mapOf(30 to name, 20 to name, 10 to name), 20, name))
        assertTrue(otherHelperPids(mapOf(20 to name), 20, name).isEmpty())
        assertTrue(otherHelperPids(emptyMap(), 20, name).isEmpty())
    }
}
