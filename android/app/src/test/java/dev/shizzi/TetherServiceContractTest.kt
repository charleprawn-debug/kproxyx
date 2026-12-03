package dev.shizzi

import org.junit.Assert.*
import org.junit.Test

class TetherServiceContractTest {
    @Test fun `destroy uses Shizuku reserved transaction without renumbering existing RPCs`() {
        val transactions = mapOf(
            "start" to 0, "setLogging" to 1, "stop" to 2, "getStatus" to 3,
            "runProbes" to 4, "clearLog" to 5, "checkCompatibility" to 6,
            "installTetheringApex" to 7, "rebootDevice" to 8, "getContractVersion" to 9,
            "destroy" to 16777114,
        )
        transactions.forEach { (name, number) ->
            val field = ITetherService.Stub::class.java.getDeclaredField("TRANSACTION_$name")
            field.isAccessible = true
            assertEquals(name, 1 + number, field.getInt(null))
        }
        assertEquals(Void.TYPE, ITetherService::class.java.getMethod("destroy").returnType)
        assertNotNull(TetherService::class.java.getDeclaredMethod("destroy"))
    }
}
