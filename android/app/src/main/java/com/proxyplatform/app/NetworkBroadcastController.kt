package com.proxyplatform.app

import android.content.Context
import com.proxyplatform.app.adb.AdbShizukuServerSession
import dev.shizzi.TetherClient
import dev.shizzi.UsbTethering
import dev.shizzi.VpnMode
import dev.shizzi.isFixableByModuleInstall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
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
            appendLog(context, "START requested; reusing embedded server or launching it through Wireless ADB")
            server(context).start().getOrThrow()
            appendLog(context, "Binder READY; binding TetherService through Shizuku UserService")
            val capabilities = tetherClient.checkCompatibility()
            appendLog(context, "COMPATIBILITY: $capabilities")
            check(capabilities.all { it.isPresent }) {
                "Required tethering APIs missing; use the compatibility panel before starting"
            }
            val vpnMode = if (ProxyVpnService.isRunning(context)) VpnMode.NEVER else VpnMode.AUTO
            val result = tetherClient.start(
                logging = true,
                vpnMode = vpnMode,
                usbTethering = UsbTethering.NEVER,
            )
            appendResult(context, "START", result)
            result
        }.onFailure {
            appendFailure(context, "START", it)
            tetherClient.unbindAndStopDaemon()
        }
    }

    fun isServerReady(context: Context): Boolean = server(context).isReady()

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
            check(tetherClient.checkCompatibility().isFixableByModuleInstall()) {
                "This device is not eligible for the compatibility module"
            }
            tetherClient.installTetheringApex(path).also { appendLog(context, "MODULE: ${it.rawOutput}") }
        }.onFailure { appendFailure(context, "MODULE", it) }
    }

    suspend fun stop(context: Context): Result<String> = execute {
        runCatching {
            appendLog(context, "STOP requested; calling TetherService over Binder")
            val result = try {
                if (server(context).isReady()) tetherClient.stop()
                else JSONObject().put("state", "READY").put("detail", "Stopped").toString()
            } finally {
                // A failed RPC must not leave the daemon/hotspot orphaned.
                tetherClient.unbindAndStopDaemon()
                // The privileged server is shared with SIM, proxy, location,
                // language and timezone. Stopping broadcast must not stop it.
            }
            appendResult(context, "STOP", result)
            result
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
