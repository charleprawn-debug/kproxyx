package com.proxyplatform.app

import android.content.Context
import com.proxyplatform.app.adb.AdbShizukuServerSession
import dev.shizzi.TetherClient
import dev.shizzi.UsbTethering
import dev.shizzi.VpnMode
import dev.shizzi.TetheringApex
import dev.shizzi.TetheringModuleInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Broadcast controller backed by the embedded Shizuku-compatible Binder server.
 * The old app_process/LocalSocket helper is deliberately not used here.
 */
internal object NetworkBroadcastController {
    private const val PREFS = "network_broadcast_diagnostics"
    private const val LOG_KEY = "events"
    private const val MAX_LOG_CHARS = 60_000

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val operationMutex = Mutex()
    private val tetherClient = TetherClient()

    private fun server(context: Context) = AdbShizukuServerSession.get(context)

    private suspend fun <T> execute(block: suspend () -> T): T =
        controllerScope.async {
            operationMutex.lock()
            try {
                block()
            } finally {
                operationMutex.unlock()
            }
        }.await()

    suspend fun start(context: Context): Result<String> = execute {
        runCatching {
            require(isServerReady(context) ||
                WirelessDebuggingManager.checkState(context) == WirelessDebuggingManager.DebuggingState.READY) {
                tr("اتصال Wireless ADB غير جاهز. افتح صفحة ADB وأعد الاتصال.", "Wireless ADB is not ready. Open the ADB page and reconnect.")
            }
            appendLog(context, "START requested on ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} " +
                "(android ${android.os.Build.VERSION.RELEASE}, sdk ${android.os.Build.VERSION.SDK_INT}, " +
                "abi ${android.os.Build.SUPPORTED_ABIS.joinToString()})")
            appendLog(context, "STEP 1/3: reusing embedded server or launching it through Wireless ADB")
            guardedStep(context, "SERVER_START", SERVER_START_TIMEOUT_MS) { server(context).start().getOrThrow() }
            appendLog(context, "STEP 2/3: Binder READY; binding TetherService and checking compatibility")
            val capabilities = guardedStep(context, "COMPATIBILITY", COMPATIBILITY_TIMEOUT_MS) {
                tetherClient.checkCompatibility()
            }
            appendLog(context, "COMPATIBILITY: $capabilities")
            if (capabilities.any { !it.isPresent }) {
                throw BroadcastCompatibilityFailure(capabilities, canRepairModule(context, capabilities))
            }
            val vpnMode = if (ProxyVpnService.isRunning(context)) VpnMode.NEVER else VpnMode.AUTO
            appendLog(context, "STEP 3/3: starting session (vpnMode=$vpnMode)")
            val result = guardedStep(context, "SESSION_START", SESSION_START_TIMEOUT_MS) {
                tetherClient.start(
                    logging = true,
                    vpnMode = vpnMode,
                    usbTethering = UsbTethering.NEVER,
                )
            }
            appendResult(context, "START", result)
            result
        }.onFailure {
            appendFailure(context, "START", it)
            tetherClient.unbindAndStopDaemon()
        }
    }

    /**
     * Binder calls cannot be cancelled, so a step that never answers would keep
     * the Start button spinning forever on some vendor ROMs. Race it against a
     * deadline, log the elapsed time, and fail with a readable error instead.
     */
    private suspend fun <T> guardedStep(
        context: Context,
        name: String,
        timeoutMs: Long,
        block: suspend () -> T,
    ): T {
        val startedAt = System.currentTimeMillis()
        val work = controllerScope.async { block() }
        val value = withTimeoutOrNull(timeoutMs) { runCatching { work.await() } }
        val elapsed = System.currentTimeMillis() - startedAt
        if (value == null) {
            appendLog(context, "$name TIMEOUT after ${elapsed}ms (limit ${timeoutMs}ms)")
            runCatching { appendLog(context, "REMOTE LOG at timeout:\n" + server(context).readRemoteLog().getOrDefault("<none>").takeLast(6_000)) }
            throw IllegalStateException("$name did not answer within ${timeoutMs / 1000}s")
        }
        appendLog(context, "$name finished in ${elapsed}ms")
        return value.getOrThrow()
    }

    private const val SERVER_START_TIMEOUT_MS = 60_000L
    private const val COMPATIBILITY_TIMEOUT_MS = 45_000L
    private const val SESSION_START_TIMEOUT_MS = 90_000L

    fun isServerReady(context: Context): Boolean = server(context).isReady()

    private fun canRepairModule(context: Context, capabilities: List<dev.shizzi.CapabilityResult>): Boolean =
        broadcastModuleRepairAllowed(
            capabilities, android.os.Build.VERSION.SDK_INT, android.os.Build.SUPPORTED_ABIS.toList(),
            TetheringModuleInfo(context).read().versionCode, TetheringApex.VERSION_CODE,
        )

    /** Invoked only after the user accepts the system-module warning. */
    suspend fun repairCompatibility(context: Context): Result<Unit> = execute {
        runCatching {
            check(isServerReady(context)) { "Privileged server unavailable" }
            check(JSONObject(tetherClient.status()).optString("state") in setOf("IDLE", "ERROR")) {
                "Stop broadcast before staging a module"
            }
            check(canRepairModule(context, tetherClient.checkCompatibility())) {
                "This device is not eligible for the compatibility module"
            }
            val file = dev.shizzi.ApexDownloader(context).download {}.getOrThrow()
            try {
                // Recheck after the download: don't stage on changed capability/module state.
                check(canRepairModule(context, tetherClient.checkCompatibility())) {
                    "Device eligibility changed during download"
                }
                val outcome = tetherClient.installTetheringApex(file.absolutePath)
                appendLog(context, "MODULE: ${outcome.rawOutput}")
                check(outcome.isStaged) { "Android rejected the compatibility module: ${outcome.rawOutput}" }
            } finally {
                file.delete()
            }
        }.onFailure { appendFailure(context, "MODULE", it) }
    }

    suspend fun checkCompatibility(context: Context): Result<List<dev.shizzi.CapabilityResult>> = execute {
        runCatching {
            check(isServerReady(context))
            tetherClient.checkCompatibility().also { appendLog(context, "COMPATIBILITY: $it") }
        }.onFailure { appendFailure(context, "COMPATIBILITY", it) }
    }

    suspend fun installTetheringModule(context: Context, path: String): Result<dev.shizzi.StagingOutcome> = execute {
        runCatching {
            check(isServerReady(context))
            val state = JSONObject(tetherClient.status()).optString("state")
            check(state != "ACTIVE" && state != "STARTING") { "Stop broadcast before staging a module" }
            // Revalidate on the privileged connection; never stage on a
            // compatible or unsupported device merely because UI is stale.
            check(canRepairModule(context, tetherClient.checkCompatibility())) {
                "This device is not eligible for the compatibility module"
            }
            tetherClient.installTetheringApex(path).also { appendLog(context, "MODULE: ${it.rawOutput}") }
        }.onFailure { appendFailure(context, "MODULE", it) }
    }

    suspend fun stop(context: Context): Result<String> = execute {
        appendLog(context, "STOP requested; waiting for confirmed downstream release")
        BroadcastStopCoordinator(
            stopRemote = {
                check(server(context).isReady()) { "Privileged server unavailable" }
                val raw = tetherClient.stop()
                appendResult(context, "STOP_RPC", raw)
                // Keep a successfully stopped daemon bound. Terminating it
                // on every Stop races status reads and needlessly respawns it.
                JSONObject(raw).optString("state") in setOf("READY", "IDLE")
            },
            releaseFailedDaemon = tetherClient::unbindAndStopDaemon,
            isDownstreamStopped = {
                // Independent shell Binder, NOT TetherClient.status(), which
                // could bind a new idle daemon while Android is still stopping.
                val raw = server(context).execute("dumpsys tethering", 3_000L).getOrThrow()
                broadcastDownstreamStopped(raw)
            },
            pause = { delay(250) },
            onUncertain = { appendFailure(context, "STOP_REPLY_UNCERTAIN", it) },
        ).stop().map {
            JSONObject().put("state", "IDLE").put("detail", "Stopped").toString()
                .also { appendResult(context, "STOP_CONFIRMED", it) }
        }.onFailure { appendFailure(context, "STOP", it) }
    }

    suspend fun status(context: Context): Result<String> = execute {
        runCatching {
            if (!server(context).isReady()) {
                return@runCatching JSONObject().put("state", "READY").put("detail", "Stopped").toString()
            }
            val raw = tetherClient.status()
            appendResult(context, "STATUS", raw)
            raw
        }.onFailure { appendFailure(context, "STATUS", it) }
    }

    fun logs(context: Context): String = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(LOG_KEY, "")
        .orEmpty()

    fun diagnostics(context: Context): String {
        val appLog = AdvancedOperationLog.readLines(context, maxLines = 700).joinToString("\n")
        val broadcastLog = logs(context)
        val remoteLog = server(context).readRemoteLog().getOrDefault("<لا يوجد سجل server أو ADB غير متصل>")
        return buildString {
            appendLine("===== Broadcast controller / Binder transcript =====")
            appendLine(broadcastLog.ifBlank { "<لا يوجد سجل عمليات البث>" })
            appendLine("===== Embedded Shizuku server log (UID shell) =====")
            appendLine(remoteLog.ifBlank { "<سجل server فارغ>" })
            appendLine("===== ADB / application transcript =====")
            append(appLog.ifBlank { "<لا يوجد سجل ADB بعد>" })
        }.takeLast(MAX_LOG_CHARS)
    }

    fun clearLogs(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(LOG_KEY).apply()
        AdvancedOperationLog.clear(context)
    }

    private fun appendResult(context: Context, operation: String, raw: String) {
        appendLog(context, "$operation result: $raw")
    }

    private fun appendFailure(context: Context, operation: String, failure: Throwable) {
        val chain = generateSequence(failure) { it.cause }
            .map { cause -> "${cause.javaClass.name}: ${cause.message.orEmpty()}" }
            .joinToString(" <- ")
        appendLog(context, "$operation FAILED: $chain\n${failure.stackTraceToString().take(8_000)}")
    }

    private fun appendLog(context: Context, line: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
            .format(java.util.Date())
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = prefs.getString(LOG_KEY, "").orEmpty()
        val next = (current + "[$stamp] $line\n").takeLast(MAX_LOG_CHARS)
        prefs.edit().putString(LOG_KEY, next).apply()
    }
}
