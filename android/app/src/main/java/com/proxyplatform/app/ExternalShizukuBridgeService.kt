package com.proxyplatform.app

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.Process
import dev.shizzi.TetherClient
import dev.shizzi.UsbTethering
import dev.shizzi.VpnMode
import dev.shizzi.toJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import rikka.shizuku.Shizuku

/** Runs in its own process so the external manager Binder never replaces the embedded Binder. */
class ExternalShizukuBridgeService : Service() {
    private val client = TetherClient()
    private val lock = Mutex()

    private val binder = object : IExternalShizukuBridge.Stub() {
        override fun state(): String {
            val state = ShizukuGate.status(this@ExternalShizukuBridgeService)
            val result = when (state) {
                ShizukuStatus.NotInstalled -> "NOT_INSTALLED"
                ShizukuStatus.NotRunning -> "NOT_RUNNING"
                ShizukuStatus.PermissionRequired -> "PERMISSION_REQUIRED"
                is ShizukuStatus.UnsupportedIdentity -> "UNSUPPORTED_UID:${state.uid}"
                is ShizukuStatus.Ready -> "READY:${state.uid}"
            }
            if (state is ShizukuStatus.NotRunning || state is ShizukuStatus.NotInstalled) {
                // The provider receives Shizuku's Binder when its process starts.
                // Recycle this helper after the status reply so the next check,
                // after the user starts Shizuku, performs a fresh handshake.
                Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 700L)
            }
            return result
        }

        override fun requestPermission() {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(ShizukuGate.REQUEST_CODE)
            }
        }

        override fun compatibility(): String = call { client.checkCompatibility().toJson() }
        override fun status(): String = call { client.status() }
        override fun start(logging: Boolean, vpnMode: String?, usbTethering: String?): String = call {
            client.start(logging, VpnMode.valueOf(vpnMode ?: "AUTO"), UsbTethering.valueOf(usbTethering ?: "NEVER"))
        }
        override fun stop(): String = call { client.stop() }
        override fun installApex(path: String?): String = call {
            client.installTetheringApex(requireNotNull(path) { "APEX path missing" }).toJson()
        }
        override fun dumpsysTethering(): String = call {
            // Same shell identity, but independent of the app's embedded server lifecycle.
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", "dumpsys tethering"))
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            val stderr = process.errorStream.bufferedReader().use { it.readText() }
            check(process.waitFor() == 0) { stderr.ifBlank { "dumpsys tethering failed" } }
            stdout
        }
        override fun clearSessionLog(): String = call { client.clearLog().orEmpty() }
    }

    private fun <T> call(block: suspend () -> T): T = runBlocking(Dispatchers.IO) {
        lock.withLock { block() }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        client.unbind()
        super.onDestroy()
    }
}
