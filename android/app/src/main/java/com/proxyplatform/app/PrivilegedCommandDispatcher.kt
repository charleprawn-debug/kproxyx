package com.proxyplatform.app

/**
 * ADB is a bootstrap mechanism only. Never replay an operation after an IPC
 * error: the remote operation may already have changed Android settings.
 * Kept independent of Android so startup and failure semantics are testable.
 */
internal class PrivilegedCommandDispatcher(
    private val isReady: () -> Boolean,
    private val activate: () -> Unit,
    private val executeRemote: (String) -> String,
) {
    fun execute(command: String): Result<String> = runCatching {
        if (!isReady()) activate()
        check(isReady()) { "The privileged service is not running. Start it from the ADB page." }
        executeRemote(command)
    }
}
