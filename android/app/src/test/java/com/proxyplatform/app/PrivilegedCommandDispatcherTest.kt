package com.proxyplatform.app

import org.junit.Assert.*
import org.junit.Test

class PrivilegedCommandDispatcherTest {
    @Test fun liveBinderDoesNotActivateAdbEvenWhenWifiIsUnavailable() {
        var commands = 0
        val dispatcher = PrivilegedCommandDispatcher(
            isReady = { true },
            activate = { error("Wi-Fi/ADB must not be needed") },
            executeRemote = { commands++; "shell:$it" },
        )
        assertEquals("shell:settings get global http_proxy", dispatcher.execute("settings get global http_proxy").getOrThrow())
        assertEquals(1, commands)
    }

    @Test fun coldStartActivatesBeforeExecutingExactlyOnce() {
        var ready = false
        val events = mutableListOf<String>()
        val dispatcher = PrivilegedCommandDispatcher(
            isReady = { ready },
            activate = { events += "start"; ready = true },
            executeRemote = { events += it; "ok" },
        )
        assertEquals("ok", dispatcher.execute("change-setting").getOrThrow())
        assertEquals(listOf("start", "change-setting"), events)
    }

    @Test fun failedBootstrapDoesNotExecuteCommand() {
        val failure = IllegalStateException("Wi-Fi unavailable")
        val dispatcher = PrivilegedCommandDispatcher(
            isReady = { false },
            activate = { throw failure },
            executeRemote = { error("Must not execute without Binder") },
        )
        assertSame(failure, dispatcher.execute("settings put global http_proxy :0").exceptionOrNull())
    }

    @Test fun bootstrapReturningWithoutBinderIsNotSuccess() {
        var executed = false
        val dispatcher = PrivilegedCommandDispatcher(
            isReady = { false },
            activate = {},
            executeRemote = { executed = true; "" },
        )
        assertTrue(dispatcher.execute("id").isFailure)
        assertFalse(executed)
    }

    @Test fun binderDeathAfterDispatchNeverReplaysAMutatingCommand() {
        var activations = 0
        var executions = 0
        val uncertainOutcome = IllegalStateException("Binder died after setting was changed")
        val dispatcher = PrivilegedCommandDispatcher(
            isReady = { true },
            activate = { activations++ },
            executeRemote = { executions++; throw uncertainOutcome },
        )
        assertSame(uncertainOutcome, dispatcher.execute("settings put global example 1").exceptionOrNull())
        assertEquals(1, executions)
        assertEquals(0, activations)
    }

    @Test fun nonZeroExitAndTimeoutAreNotRetried() {
        for (reason in listOf("exit 1", "timeout", "missing completion marker")) {
            var count = 0
            val dispatcher = PrivilegedCommandDispatcher(
                isReady = { true },
                activate = { error("Must not reconnect") },
                executeRemote = { count++; error(reason) },
            )
            assertEquals(reason, dispatcher.execute("mutating-command").exceptionOrNull()?.message)
            assertEquals(1, count)
        }
    }

    @Test fun failedCommandDoesNotPreventNextIndependentCommand() {
        val dispatcher = PrivilegedCommandDispatcher(
            isReady = { true },
            activate = { error("Must not reconnect") },
            executeRemote = { if (it == "bad") error("Rejected") else "ok" },
        )
        assertTrue(dispatcher.execute("bad").isFailure)
        assertEquals("ok", dispatcher.execute("next").getOrThrow())
    }
}
