package com.proxyplatform.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Shared, short-lived binding to the isolated external-Shizuku process.
 *
 * The binding is kept for a while after the last call instead of being torn
 * down per call: status polling would otherwise recreate the helper process
 * state (and its UserService binding) every few seconds, and an unbound helper
 * is the first thing vendor ROMs kill. Before each call the manager Binder held
 * by the main process is relayed, so a recycled helper is usable immediately.
 */
internal object ExternalShizukuBridgeClient {
    private const val BIND_TIMEOUT_MS = 20_000L
    private const val IDLE_RELEASE_MS = 30_000L

    private class Link(val connection: ServiceConnection) {
        @Volatile var bridge: IExternalShizukuBridge? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var link: Link? = null
    private var activeCalls = 0
    private var idleRelease: Job? = null

    suspend fun <T> use(context: Context, block: (IExternalShizukuBridge) -> T): T {
        val app = context.applicationContext
        val bridge = mutex.withLock {
            idleRelease?.cancel()
            idleRelease = null
            val connected = connect(app)
            activeCalls++
            connected
        }
        try {
            return withContext(Dispatchers.IO) {
                ExternalShizukuBinderStore.live()?.let { binder ->
                    runCatching { bridge.attachShizukuBinder(binder) }
                }
                block(bridge)
            }
        } catch (failure: RemoteException) {
            // The helper process died mid-call; never reuse this binding.
            withContext(NonCancellable) { mutex.withLock { disconnect(app) } }
            throw failure
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    activeCalls--
                    if (activeCalls <= 0) {
                        activeCalls = 0
                        idleRelease?.cancel()
                        idleRelease = scope.launch {
                            delay(IDLE_RELEASE_MS)
                            mutex.withLock { if (activeCalls == 0) disconnect(app) }
                        }
                    }
                }
            }
        }
    }

    /** Caller holds [mutex]. */
    private suspend fun connect(app: Context): IExternalShizukuBridge {
        link?.bridge?.let { existing ->
            if (runCatching { existing.asBinder().pingBinder() }.getOrDefault(false)) return existing
        }
        disconnect(app)

        val ready = CompletableDeferred<IExternalShizukuBridge>()
        lateinit var created: Link
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val bridge = binder?.let { IExternalShizukuBridge.Stub.asInterface(it) }
                if (bridge == null) {
                    ready.completeExceptionally(IllegalStateException("External Shizuku bridge returned a null binder"))
                } else {
                    created.bridge = bridge
                    ready.complete(bridge)
                }
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                created.bridge = null
                ready.completeExceptionally(IllegalStateException("External Shizuku bridge disconnected"))
            }
            override fun onBindingDied(name: ComponentName?) {
                created.bridge = null
                ready.completeExceptionally(IllegalStateException("External Shizuku bridge binding died"))
            }
            override fun onNullBinding(name: ComponentName?) {
                ready.completeExceptionally(IllegalStateException("External Shizuku bridge returned no service"))
            }
        }
        created = Link(connection)
        val bound = app.bindService(
            Intent(app, ExternalShizukuBridgeService::class.java), connection, Context.BIND_AUTO_CREATE,
        )
        if (!bound) {
            runCatching { app.unbindService(connection) }
            error("Could not start isolated Shizuku process")
        }
        link = created
        return try {
            withTimeout(BIND_TIMEOUT_MS) { ready.await() }
        } catch (failure: Throwable) {
            disconnect(app)
            throw failure
        }
    }

    /** Caller holds [mutex]. */
    private fun disconnect(app: Context) {
        val current = link ?: return
        link = null
        current.bridge = null
        runCatching { app.unbindService(current.connection) }
    }
}
