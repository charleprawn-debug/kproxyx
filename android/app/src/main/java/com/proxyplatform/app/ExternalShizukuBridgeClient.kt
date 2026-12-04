package com.proxyplatform.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

internal object ExternalShizukuBridgeClient {
    suspend fun <T> use(context: Context, block: (IExternalShizukuBridge) -> T): T {
        val app = context.applicationContext
        val ready = CompletableDeferred<IExternalShizukuBridge>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val bridge = binder?.let { IExternalShizukuBridge.Stub.asInterface(it) }
                if (bridge == null) ready.completeExceptionally(IllegalStateException("External Shizuku bridge returned a null binder"))
                else ready.complete(bridge)
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                if (!ready.isCompleted) ready.completeExceptionally(IllegalStateException("External Shizuku bridge disconnected"))
            }
            override fun onBindingDied(name: ComponentName?) {
                if (!ready.isCompleted) ready.completeExceptionally(IllegalStateException("External Shizuku bridge binding died"))
            }
            override fun onNullBinding(name: ComponentName?) {
                if (!ready.isCompleted) ready.completeExceptionally(IllegalStateException("External Shizuku bridge returned no service"))
            }
        }
        val bound = app.bindService(
            Intent(app, ExternalShizukuBridgeService::class.java), connection, Context.BIND_AUTO_CREATE,
        )
        check(bound) { "Could not start isolated Shizuku process" }
        try {
            val binder = withTimeout(20_000L) { ready.await() }
            return block(binder)
        } finally {
            runCatching { app.unbindService(connection) }
        }
    }
}
