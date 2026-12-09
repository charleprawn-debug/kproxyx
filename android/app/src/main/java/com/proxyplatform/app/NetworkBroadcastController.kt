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
 * Adaptive broadcast controller. Wireless ADB with the embedded Binder is the
 * default. When the embedded helper cannot be reached or reports a missing
 * tethering API, the session moves to the external Shizuku manager in its
 * isolated process (the channel Shizzi uses), which also stages the
 * compatibility module on eligible Android 11/12 devices.
 * The old app_process/LocalSocket helper is unused.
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
    @Volatile private var embeddedHelperFailedAt = 0L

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
            appendLog(context, "START requested on ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} " +
                "(android ${android.os.Build.VERSION.RELEASE}, sdk ${android.os.Build.VERSION.SDK_INT}, " +
                "abi ${android.os.Build.SUPPORTED_ABIS.joinToString()})")
            if (broadcastStartRoute(externalRouteSelected(context), false, null) == BroadcastRoute.EXTERNAL_SHIZUKU) {
                return@runCatching startThroughExternal(context, "route saved for this device", null)
            }
            // A helper that failed moments ago is skipped only when Shizuku can
            // take over right now; otherwise Wireless ADB gets another chance.
            if (embeddedHelperBackoff() && externalShizukuReady(probeExternalState(context))) {
                return@runCatching startThroughExternal(context, "embedded helper failed recently", null)
            }
            require(isServerReady(context) ||
                WirelessDebuggingManager.checkState(context) == WirelessDebuggingManager.DebuggingState.READY) {
                tr("اتصال Wireless ADB غير جاهز. افتح صفحة ADB وأعد الاتصال.", "Wireless ADB is not ready. Open the ADB page and reconnect.")
            }
            appendLog(context, "STEP 1/3: reusing embedded server or launching it through Wireless ADB")
            guardedStep(context, "SERVER_START", SERVER_START_TIMEOUT_MS) { server(context).start().getOrThrow() }
            appendLog(context, "STEP 2/3: Binder READY; binding TetherService and checking compatibility")
            val capabilities = try {
                guardedStep(context, "COMPATIBILITY", COMPATIBILITY_TIMEOUT_MS) {
                    tetherClient.checkCompatibility()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (helperFailure: Throwable) {
                // The embedded helper could not be bound on this ROM. Shizzi
                // works on such devices through the Shizuku manager, so hand
                // the session to it instead of reporting a dead end.
                embeddedHelperFailedAt = System.currentTimeMillis()
                appendFailure(context, "EMBEDDED_HELPER", helperFailure)
                tetherClient.unbindAndStopDaemon()
                return@runCatching startThroughExternal(context, "embedded helper unavailable", null)
            }
            embeddedHelperFailedAt = 0L
            appendLog(context, "COMPATIBILITY: $capabilities")
            if (broadcastStartRoute(false, false, capabilities) == BroadcastRoute.EXTERNAL_SHIZUKU) {
                return@runCatching startThroughExternal(context, "embedded compatibility check incomplete", capabilities)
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
            if (it !is ExternalShizukuRequired && it !is BroadcastCompatibilityFailure &&
                !externalRouteSelected(context)) {
                tetherClient.unbindAndStopDaemon()
            }
        }
    }

    /**
     * Runs the session exactly the way Shizzi does: a UserService started by
     * the external Shizuku manager. Requires Shizuku to be installed, running
     * and authorized; the screen guides the user through that when it is not.
     *
     * @param embeddedCapabilities the embedded helper's report, when it answered.
     */
    private suspend fun startThroughExternal(
        context: Context,
        reason: String,
        embeddedCapabilities: List<dev.shizzi.CapabilityResult>?,
    ): String {
        appendLog(context, "ROUTE external Shizuku ($reason)")
        val state = probeExternalState(context)
        appendLog(context, "External Shizuku state: $state")
        if (!externalShizukuReady(state)) {
            val repairRequired = embeddedCapabilities != null && canRepairModule(context, embeddedCapabilities)
            throw ExternalShizukuRequired(state, repairRequired)
        }
        val raw = ExternalShizukuBridgeClient.use(context) { it.status() }
        val current = runCatching { JSONObject(raw).optString("state") }.getOrDefault("")
        if (current == "ACTIVE" || current == "STARTING") {
            selectExternalRoute(context)
            return raw
        }
        val capabilities = guardedStep(context, "EXTERNAL_COMPATIBILITY", COMPATIBILITY_TIMEOUT_MS) {
            parseCapabilities(ExternalShizukuBridgeClient.use(context) { it.compatibility() })
        }
        appendLog(context, "External Shizuku compatibility: $capabilities")
        if (capabilities.isEmpty() || capabilities.any { !it.isPresent }) {
            throw BroadcastCompatibilityFailure(capabilities, canRepairModule(context, capabilities))
        }
        val vpnMode = if (ProxyVpnService.isRunning(context)) VpnMode.NEVER else VpnMode.AUTO
        appendLog(context, "STEP 3/3: starting session through external Shizuku (vpnMode=$vpnMode)")
        val result = guardedStep(context, "EXTERNAL_SESSION_START", SESSION_START_TIMEOUT_MS) {
            ExternalShizukuBridgeClient.use(context) { it.start(true, vpnMode.name, UsbTethering.NEVER.name) }
        }
        val started = runCatching { JSONObject(result).optString("state") }.getOrDefault("")
        if (started == "ACTIVE" || started == "STARTING") selectExternalRoute(context)
        appendResult(context, "EXTERNAL_START", result)
        return result
    }

    /** Never throws: an unreachable helper process is reported as not running. */
    private suspend fun probeExternalState(context: Context): String =
        runCatching { ExternalShizukuBridgeClient.use(context) { it.state() } }
            .getOrElse { failure ->
                appendFailure(context, "EXTERNAL_STATE", failure)
                "NOT_RUNNING"
            }

    private fun embeddedHelperBackoff(): Boolean = embeddedHelperBackoffActive(
        embeddedHelperFailedAt, System.currentTimeMillis(), EMBEDDED_HELPER_BACKOFF_MS,
    )

    /** Use the Shizuku manager for broadcast on this device from now on. */
    fun selectExternalRoute(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(EXTERNAL_ROUTE_KEY, true).apply()
    }

    /** Return to Wireless ADB; a staged compatibility update is unaffected. */
    fun selectEmbeddedRoute(context: Context) {
        embeddedHelperFailedAt = 0L
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(EXTERNAL_ROUTE_KEY, false).apply()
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
    private const val EMBEDDED_HELPER_BACKOFF_MS = 5 * 60_000L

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
            val externalState = probeExternalState(context)
            if (!externalShizukuReady(externalState)) throw ExternalShizukuRequired(externalState, repairRequired = true)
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
            // Do not respawn a helper that just failed every few seconds.
            if (!server(context).isReady() || embeddedHelperBackoff()) {
                return@runCatching JSONObject().put("state", "READY").put("detail", "Stopped").toString()
            }
            val raw = try {
                tetherClient.status()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (helperFailure: Throwable) {
                embeddedHelperFailedAt = System.currentTimeMillis()
                throw helperFailure
            }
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

    suspend fun externalShizukuState(context: Context): String = probeExternalState(context)

    suspend fun requestExternalShizukuPermission(context: Context) {
        ExternalShizukuBridgeClient.use(context) { it.requestPermission() }
    }
}

internal class ExternalShizukuRequired(val status: String, val repairRequired: Boolean) : IllegalStateException(
    "External Shizuku is required for this eligible compatibility repair ($status)",
)
