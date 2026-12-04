package com.proxyplatform.app

import android.content.Context
import com.proxyplatform.app.adb.AdbShizukuServerSession
import dev.shizzi.TetherClient
import dev.shizzi.UsbTethering
import dev.shizzi.VpnMode
import dev.shizzi.TetheringApex
import dev.shizzi.TetheringModuleInfo
import dev.shizzi.parseCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Uses the embedded Binder by default. Only an actually missing compatibility
 * capability on an eligible Android 11/12 device may select the isolated
 * external Shizuku process. The old app_process/LocalSocket helper is unused.
 */
internal object NetworkBroadcastController {
    private const val PREFS = "network_broadcast_diagnostics"
    private const val LOG_KEY = "events"
    private const val LOG_FILE = "broadcast-controller.log"
    private const val EXTERNAL_ROUTE_KEY = "external_shizuku_route"
    private const val MODULE_STAGED_KEY = "compatibility_module_staged"

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val operationMutex = Mutex()
    private val tetherClient = TetherClient()
    @Volatile private var clearInProgress = false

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
            val externalSelected = externalRouteSelected(context)
            if (externalSelected) {
                appendLog(context, "START selected external Shizuku route from persisted repair eligibility")
                val state = ExternalShizukuBridgeClient.use(context) { it.state() }
                if (!externalShizukuReady(state)) throw ExternalShizukuRequired(state, repairRequired = false)
                val raw = ExternalShizukuBridgeClient.use(context) { it.status() }
                val current = JSONObject(raw).optString("state")
                if (current == "ACTIVE" || current == "STARTING") return@runCatching raw
                val vpnMode = if (ProxyVpnService.isRunning(context)) VpnMode.NEVER else VpnMode.AUTO
                val started = guardedStep(context, "EXTERNAL_SESSION_START", SESSION_START_TIMEOUT_MS) {
                    ExternalShizukuBridgeClient.use(context) { it.start(true, vpnMode.name, UsbTethering.NEVER.name) }
                }
                appendResult(context, "EXTERNAL_START", started)
                return@runCatching started
            }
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
                val repairEligible = canRepairModule(context, capabilities)
                if (repairEligible) {
                    appendLog(context, "Eligible Android 11/12 compatibility failure: probing external Shizuku in isolated process")
                    val externalState = ExternalShizukuBridgeClient.use(context) { it.state() }
                    if (!externalShizukuReady(externalState)) throw ExternalShizukuRequired(externalState, repairRequired = true)
                    val externalCapabilities = parseCapabilities(
                        ExternalShizukuBridgeClient.use(context) { it.compatibility() },
                    )
                    appendLog(context, "External Shizuku compatibility: $externalCapabilities")
                    if (externalCapabilities.any { !it.isPresent }) {
                        throw BroadcastCompatibilityFailure(externalCapabilities, true)
                    }
                    val vpnMode = if (ProxyVpnService.isRunning(context)) VpnMode.NEVER else VpnMode.AUTO
                    appendLog(context, "STEP 3/3: starting session through external Shizuku (vpnMode=$vpnMode)")
                    val result = guardedStep(context, "EXTERNAL_SESSION_START", SESSION_START_TIMEOUT_MS) {
                        ExternalShizukuBridgeClient.use(context) {
                            it.start(true, vpnMode.name, UsbTethering.NEVER.name)
                        }
                    }
                    val state = runCatching { JSONObject(result).optString("state") }.getOrDefault("")
                    if (state == "ACTIVE" || state == "STARTING") {
                        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                            .putBoolean(EXTERNAL_ROUTE_KEY, true).apply()
                    }
                    appendResult(context, "EXTERNAL_START", result)
                    return@runCatching result
                }
                throw BroadcastCompatibilityFailure(capabilities, false)
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(EXTERNAL_ROUTE_KEY, false).apply()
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
            runCatching { appendLog(context, "REMOTE LOG at timeout:\n" + server(context).readRemoteLog().getOrDefault("<none>")) }
            throw IllegalStateException("$name did not answer within ${timeoutMs / 1000}s")
        }
        appendLog(context, "$name finished in ${elapsed}ms")
        return value.getOrThrow()
    }

    private const val SERVER_START_TIMEOUT_MS = 60_000L
    private const val COMPATIBILITY_TIMEOUT_MS = 45_000L
    private const val SESSION_START_TIMEOUT_MS = 90_000L

    fun isServerReady(context: Context): Boolean = server(context).isReady()

    fun externalRouteSelected(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getBoolean(EXTERNAL_ROUTE_KEY, false)

    fun moduleStaged(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(MODULE_STAGED_KEY, false)) return false
        val installedVersionCode = TetheringModuleInfo(context).read().versionCode
        if (installedVersionCode != null && installedVersionCode >= TetheringApex.VERSION_CODE) {
            prefs.edit().putBoolean(MODULE_STAGED_KEY, false).apply()
            return false
        }
        return true
    }

    private fun canRepairModule(context: Context, capabilities: List<dev.shizzi.CapabilityResult>): Boolean =
        broadcastModuleRepairAllowed(
            capabilities, android.os.Build.VERSION.SDK_INT, android.os.Build.SUPPORTED_ABIS.toList(),
            TetheringModuleInfo(context).read().versionCode, TetheringApex.VERSION_CODE,
        )

    /** Invoked only after the user accepts the system-module warning. */
    suspend fun repairCompatibility(context: Context): Result<Unit> = execute {
        var phase = "PRECHECK"
        runCatching {
            val externalState = ExternalShizukuBridgeClient.use(context) { it.state() }
            check(externalShizukuReady(externalState)) { "External Shizuku is not ready ($externalState)" }
            check(JSONObject(ExternalShizukuBridgeClient.use(context) { it.status() }).optString("state") in setOf("IDLE", "ERROR")) {
                "Stop broadcast before staging a module"
            }
            check(canRepairModule(context, parseCapabilities(ExternalShizukuBridgeClient.use(context) { it.compatibility() }))) {
                "This device is not eligible for the compatibility module"
            }
            phase = "DOWNLOAD"
            appendLog(context, "MODULE phase=$phase: downloading pinned APEX")
            val file = dev.shizzi.ApexDownloader(context).download {}.getOrThrow()
            try {
                appendLog(context, "MODULE download verified (${file.length()} bytes)")
                // Recheck after the download: don't stage on changed capability/module state.
                phase = "POST_DOWNLOAD_PRECHECK"
                check(canRepairModule(context, parseCapabilities(ExternalShizukuBridgeClient.use(context) { it.compatibility() }))) {
                    "Device eligibility changed during download"
                }
                phase = "ANDROID_STAGE"
                appendLog(context, "MODULE phase=$phase: requesting staged APEX install")
                val outcome = org.json.JSONObject(ExternalShizukuBridgeClient.use(context) { it.installApex(file.absolutePath) })
                val rawOutput = outcome.optString("output")
                appendLog(context, "MODULE: $rawOutput")
                check(outcome.optBoolean("staged")) { "Android rejected the compatibility module: $rawOutput" }
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(EXTERNAL_ROUTE_KEY, true)
                    .putBoolean(MODULE_STAGED_KEY, true)
                    .apply()
            } finally {
                file.delete()
            }
        }.onFailure {
            appendLog(context, "MODULE failed during phase=$phase")
            appendFailure(context, "MODULE", it)
        }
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
        if (context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(EXTERNAL_ROUTE_KEY, false)) {
            return@execute runCatching {
                val raw = ExternalShizukuBridgeClient.use(context) { it.stop() }
                appendResult(context, "EXTERNAL_STOP_RPC", raw)
                val stopped = BroadcastStopCoordinator(
                    stopRemote = { JSONObject(raw).optString("state") in setOf("READY", "IDLE") },
                    releaseFailedDaemon = { },
                    isDownstreamStopped = {
                        val dump = ExternalShizukuBridgeClient.use(context) { it.dumpsysTethering() }
                        broadcastDownstreamStopped(dump)
                    },
                    pause = { delay(250) },
                    onUncertain = { appendFailure(context, "EXTERNAL_STOP_UNCERTAIN", it) },
                ).stop()
                stopped.getOrThrow()
                JSONObject().put("state", "IDLE").put("detail", "Stopped").toString()
                    .also { appendResult(context, "EXTERNAL_STOP_CONFIRMED", it) }
            }.onFailure { appendFailure(context, "EXTERNAL_STOP", it) }
        }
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
            if (context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(EXTERNAL_ROUTE_KEY, false)) {
                return@runCatching ExternalShizukuBridgeClient.use(context) { it.status() }
                    .also { appendResult(context, "EXTERNAL_STATUS", it) }
            }
            if (!server(context).isReady()) {
                return@runCatching JSONObject().put("state", "READY").put("detail", "Stopped").toString()
            }
            val raw = tetherClient.status()
            appendResult(context, "STATUS", raw)
            raw
        }.onFailure { appendFailure(context, "STATUS", it) }
    }

    fun logs(context: Context): String = runCatching {
        val file = java.io.File(context.filesDir, LOG_FILE)
        val legacy = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LOG_KEY, "").orEmpty()
        if (file.exists()) file.readText(Charsets.UTF_8) else legacy
    }.getOrDefault("<تعذر قراءة سجل البث>")

    fun diagnostics(context: Context): String {
        val appLog = AdvancedOperationLog.readLines(context).joinToString("\n")
        val broadcastLog = logs(context)
        val remoteLog = if (clearInProgress) "<clearing app-owned remote logs>"
            else server(context).readRemoteLog().getOrDefault("<لا يوجد سجل server أو ADB غير متصل>")
        return buildString {
            appendLine("===== Broadcast controller / Binder transcript =====")
            appendLine(broadcastLog.ifBlank { "<لا يوجد سجل عمليات البث>" })
            appendLine("===== Embedded Shizuku server log (UID shell) =====")
            appendLine(remoteLog.ifBlank { "<سجل server فارغ>" })
            appendLine("===== ADB / application transcript =====")
            append(appLog.ifBlank { "<لا يوجد سجل ADB بعد>" })
        }
    }

    fun clearLogs(context: Context) {
        clearInProgress = true
        synchronized(NetworkBroadcastController) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(LOG_KEY).apply()
            java.io.File(context.filesDir, LOG_FILE).delete()
            java.io.File(context.filesDir, "embedded-server-remote.log").delete()
            context.getSharedPreferences("embedded_server_diagnostics", Context.MODE_PRIVATE)
                .edit().remove("last_log").apply()
        }
        AdvancedOperationLog.clear(context)
        controllerScope.async(Dispatchers.IO) {
            try {
                runCatching { server(context).clearRemoteLogs() }
                if (externalRouteSelected(context)) {
                    runCatching { ExternalShizukuBridgeClient.use(context) { it.clearSessionLog() } }
                }
            } finally {
                clearInProgress = false
            }
        }
    }

    private fun appendResult(context: Context, operation: String, raw: String) {
        appendLog(context, "$operation result: $raw")
    }

    private fun appendFailure(context: Context, operation: String, failure: Throwable) {
        val chain = generateSequence(failure) { it.cause }
            .map { cause -> "${cause.javaClass.name}: ${cause.message.orEmpty()}" }
            .joinToString(" <- ")
        appendLog(context, "$operation FAILED: $chain\n${failure.stackTraceToString()}")
    }

    private fun appendLog(context: Context, line: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
            .format(java.util.Date())
        synchronized(NetworkBroadcastController) {
            val file = java.io.File(context.filesDir, LOG_FILE)
            runCatching {
                file.parentFile?.mkdirs()
                if (!file.exists()) {
                    val legacy = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .getString(LOG_KEY, "").orEmpty()
                    if (legacy.isNotEmpty()) file.writeText(legacy, Charsets.UTF_8)
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(LOG_KEY).apply()
                }
                file.appendText("[$stamp] ${AdvancedOperationLog.redactText(line)}\n", Charsets.UTF_8)
            }.onFailure { android.util.Log.e("BroadcastLog", "Unable to persist broadcast transcript", it) }
        }
    }

    suspend fun externalShizukuState(context: Context): String =
        ExternalShizukuBridgeClient.use(context) { it.state() }

    suspend fun requestExternalShizukuPermission(context: Context) {
        ExternalShizukuBridgeClient.use(context) { it.requestPermission() }
    }
}

internal class ExternalShizukuRequired(val status: String, val repairRequired: Boolean) : IllegalStateException(
    "External Shizuku is required for this eligible compatibility repair ($status)",
)
