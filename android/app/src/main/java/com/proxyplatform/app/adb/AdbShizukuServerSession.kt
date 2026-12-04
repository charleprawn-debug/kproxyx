package com.proxyplatform.app.adb

import com.proxyplatform.app.tr

import android.content.Context
import android.annotation.SuppressLint
import com.proxyplatform.app.BuildConfig
import com.proxyplatform.app.EmbeddedAdbManager
import com.proxyplatform.embeddedshizuku.EmbeddedServerCommand
import com.proxyplatform.embeddedshizuku.EmbeddedShellExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import rikka.shizuku.Shizuku

/**
 * Starts the embedded Shizuku-compatible server as a separate app_process under
 * UID shell. The application process never pretends to be privileged; it only
 * receives the server Binder through its exported ShizukuProvider.
 */
internal class AdbShizukuServerSession private constructor(
    private val context: Context,
) {
    private val adb get() = EmbeddedAdbManager.get(context)
    private val lifecycleMutex = Mutex()

    suspend fun start(): Result<Unit> = lifecycleMutex.withLock { runCatching {
        // Reuse a live server; restarting it here would destroy an active
        // TetherService and its hotspot when the user presses Start again.
        if (isReady()) return@runCatching
        check(adb.isConnected()) { tr("Wireless ADB غير متصل", "Wireless ADB is not connected.") }
        stopRemoteProcess()
        val packageName = BuildConfig.APPLICATION_ID
        val command = EmbeddedServerCommand.start(packageName)
        val launch = adb.execute(command).getOrThrow()
        check(launch.contains("Embedded server detached; pid=")) {
            tr("تعذر فصل السيرفر عن جلسة ADB:\n$launch", "Could not detach the server from the ADB session:\n$launch")
        }
        check(waitForBinder()) {
            val serverLog = readRemoteLog().getOrDefault(tr("<تعذر قراءة سجل server>", "<Could not read the server log>"))
            tr("انتهت مهلة انتظار Binder\n$serverLog", "Timed out waiting for Binder\n$serverLog")
        }
    } }

    suspend fun stop(): Result<Unit> = lifecycleMutex.withLock { runCatching {
        stopRemoteProcess()
        check(waitForBinder(expected = false)) { tr("Binder ما زال ظاهراً بعد إيقاف server", "Binder is still available after stopping the server.") }
    } }

    fun isReady(): Boolean = runCatching {
        // A responsive Binder without shell/root permission is not ready.
        Shizuku.pingBinder() &&
            Shizuku.getUid() in setOf(0, 2000) &&
            Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun execute(command: String, timeoutMs: Long = 15_000L): Result<String> = runCatching {
        check(isReady()) { tr("الخدمة المحلية غير شغّالة؛ فعّلها من صفحة ADB.", "The local service is not running. Start it from the ADB page.") }
        EmbeddedShellExecutor.execute(command, timeoutMs)
    }

    fun readRemoteLog(): Result<String> {
        val command = """
        echo '--- stdout/stderr ---'
        cat '${EmbeddedServerCommand.logPath(BuildConfig.APPLICATION_ID)}' 2>/dev/null || true
        echo '--- UserService ---'
        cat '/data/local/tmp/kproxyx-${BuildConfig.APPLICATION_ID}-userservice.log' 2>/dev/null || true
        echo '--- Shizzi privileged session transcript ---'
        cat '/data/local/tmp/shizzi.log' 2>/dev/null || true
        echo '--- process ---'
        ps -A -o PID,PPID,UID,NAME 2>/dev/null | grep -F '${EmbeddedServerCommand.processName(BuildConfig.APPLICATION_ID)}' || true
        echo '--- logcat ---'
        logcat -d -v brief \
          -s KProxyXShizuku:V Service:V ShizukuServiceStarter:V UserServiceManager:V ShizukuProvider:V AndroidRuntime:E libc:F '*:S' \
          2>/dev/null || true
        """.trimIndent()
        // Binder stays available after Wireless ADB disappears. Use the
        // embedded server's existing, permission-checked process API to read
        // diagnostics without reconnecting Wi-Fi or requiring external apps.
        val result = if (isReady()) execute(command) else adb.execute(command)
        val cache = java.io.File(context.filesDir, "embedded-server-remote.log")
        result.getOrNull()?.takeIf { it.isNotBlank() }?.let {
            runCatching { cache.writeText(it, Charsets.UTF_8) }
        }
        return result.recoverCatching {
            val cached = runCatching { cache.takeIf(java.io.File::exists)?.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
            check(cached.isNotBlank()) { "السيرفر وADB غير متاحين لقراءة السجل" }
            "--- آخر سجل محفوظ؛ تعذر الاتصال بالسيرفر وADB حالياً ---\n$cached"
        }
    }

    fun clearRemoteLogs(): Result<Unit> = runCatching {
        java.io.File(context.filesDir, "embedded-server-remote.log").delete()
        context.getSharedPreferences("embedded_server_diagnostics", Context.MODE_PRIVATE)
            .edit().remove("last_log").apply()
        val packageName = BuildConfig.APPLICATION_ID
        val command = "rm -f '${EmbeddedServerCommand.logPath(packageName)}' '/data/local/tmp/kproxyx-$packageName-userservice.log' '/data/local/tmp/shizzi.log'"
        val result = if (isReady()) execute(command) else adb.execute(command)
        result.getOrThrow()
        Unit
    }

    // This application intentionally implements Shizuku's manager role.
    @SuppressLint("RestrictedApi")
    private suspend fun stopRemoteProcess() {
        if (isReady()) {
            runCatching { Shizuku.exit() }
            // exit() can close the Binder before replying. Its death, rather
            // than the RPC result or a stale ADB connection flag, proves stop.
            if (waitForBinder(expected = false)) return
        }
        if (adb.isConnected()) adb.execute(EmbeddedServerCommand.stop(BuildConfig.APPLICATION_ID)).getOrThrow()
        waitForBinder(expected = false)
    }

    private suspend fun waitForBinder(expected: Boolean = true): Boolean {
        repeat(BINDER_WAIT_ATTEMPTS) {
            if (isReady() == expected) return true
            delay(BINDER_WAIT_DELAY_MS)
        }
        return isReady() == expected
    }

    companion object {
        private const val BINDER_WAIT_ATTEMPTS = 50
        private const val BINDER_WAIT_DELAY_MS = 300L

        @Volatile private var instance: AdbShizukuServerSession? = null

        fun get(context: Context): AdbShizukuServerSession = instance ?: synchronized(this) {
            instance ?: AdbShizukuServerSession(context.applicationContext).also { instance = it }
        }
    }
}
