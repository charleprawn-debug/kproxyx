package com.proxyplatform.app

import org.junit.Assert.*
import org.junit.Test

class SimInstrumentationResultTest {
    @Test fun acceptsConfirmedAndroidResultOk() {
        assertTrue(SimInstrumentationResult.succeeded("INSTRUMENTATION_RESULT: success=true\nINSTRUMENTATION_CODE: -1\n"))
    }
    @Test fun acceptsConfirmedZeroForCompatibleImplementations() {
        assertTrue(SimInstrumentationResult.succeeded("INSTRUMENTATION_RESULT: success=true\r\nINSTRUMENTATION_CODE: 0\r\n"))
    }
    @Test fun rejectsEmptyOrTruncatedOutput() {
        for (output in listOf("", "INSTRUMENTATION_CODE: 0", "INSTRUMENTATION_RESULT: success=true")) {
            assertFalse(SimInstrumentationResult.succeeded(output))
        }
    }
    @Test fun rejectsExplicitFailureEvenWhenShellExitIsZero() {
        assertFalse(SimInstrumentationResult.succeeded("INSTRUMENTATION_RESULT: success=false\nINSTRUMENTATION_CODE: 0\n"))
    }
    @Test fun scansAllResultLinesForErrors() {
        assertFalse(SimInstrumentationResult.succeeded(
            "INSTRUMENTATION_RESULT: success=true\nINSTRUMENTATION_RESULT: error=permission denied\nINSTRUMENTATION_CODE: -1\n"
        ))
    }
    @Test fun rejectsUnexpectedInstrumentationExit() {
        assertFalse(SimInstrumentationResult.succeeded("INSTRUMENTATION_RESULT: success=true\nINSTRUMENTATION_CODE: 1\n"))
    }
}
