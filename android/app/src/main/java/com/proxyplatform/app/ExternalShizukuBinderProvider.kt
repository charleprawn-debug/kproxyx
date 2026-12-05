package com.proxyplatform.app

import android.annotation.SuppressLint
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.util.Log
import moe.shizuku.api.BinderContainer

/**
 * The external Shizuku manager pushes its Binder to `<package>.shizuku` only
 * when it starts or when this app comes to the foreground; there is no way to
 * ask for it again. The Binder is therefore received in the long-lived main
 * process and merely stored. [ExternalShizukuBridgeClient] relays it to the
 * isolated `:external_shizuku` process on every call, so that process may be
 * recycled by the system at any time without losing Shizuku.
 *
 * The Shizuku client state of this process is deliberately never touched: it
 * belongs to the embedded server reached through Wireless ADB.
 */
// BinderContainer is the wire format of the Shizuku manager handshake.
@SuppressLint("RestrictedApi")
class ExternalShizukuBinderProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != METHOD_SEND_BINDER || extras == null) return null
        // The manifest permission already limits callers to privileged
        // identities; only a Shizuku server (shell or root) or the system
        // may hand over a Binder.
        val caller = Binder.getCallingUid()
        if (caller != Process.ROOT_UID && caller != Process.SHELL_UID && caller != Process.SYSTEM_UID) {
            Log.w(TAG, "Ignoring Shizuku binder from unexpected uid $caller")
            return null
        }
        extras.classLoader = BinderContainer::class.java.classLoader
        @Suppress("DEPRECATION")
        val container: BinderContainer? = extras.getParcelable(EXTRA_BINDER)
        val binder = container?.binder ?: return null
        ExternalShizukuBinderStore.accept(binder)
        Log.i(TAG, "External Shizuku binder received from uid $caller")
        return Bundle()
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?,
    ): Int = 0

    private companion object {
        const val TAG = "KProxyXExternalShizuku"
        const val METHOD_SEND_BINDER = "sendBinder"
        const val EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER"
    }
}

/** Main-process holder of the most recent external Shizuku manager Binder. */
internal object ExternalShizukuBinderStore {
    @Volatile private var binder: IBinder? = null

    fun accept(received: IBinder) {
        binder = received
    }

    /** The stored Binder, or null when none was received or its server died. */
    fun live(): IBinder? = binder?.takeIf { candidate ->
        runCatching { candidate.pingBinder() }.getOrDefault(false)
    }
}
