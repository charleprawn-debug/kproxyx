package com.proxyplatform.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import rikka.shizuku.Shizuku

internal sealed interface ShizukuStatus {
    data object NotInstalled : ShizukuStatus
    data object NotRunning : ShizukuStatus
    data object PermissionRequired : ShizukuStatus
    data class UnsupportedIdentity(val uid: Int) : ShizukuStatus
    data class Ready(val uid: Int) : ShizukuStatus
}

internal object ShizukuGate {
    const val REQUEST_CODE = 4_281
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"

    fun status(context: Context): ShizukuStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !isInstalled(context)) {
            return ShizukuStatus.NotInstalled
        }
        return runCatching {
            if (!Shizuku.pingBinder()) return ShizukuStatus.NotRunning
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                return ShizukuStatus.PermissionRequired
            }
            val uid = Shizuku.getUid()
            if (uid !in setOf(0, 2_000)) ShizukuStatus.UnsupportedIdentity(uid)
            else ShizukuStatus.Ready(uid)
        }.getOrDefault(ShizukuStatus.NotRunning)
    }

    fun isInstalled(context: Context): Boolean = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
    }.isSuccess

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    fun openDownloadPage(context: Context) {
        open(context, Uri.parse(SHIZUKU_DOWNLOAD_URL))
    }

    fun openManager(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        if (launch != null) {
            runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        } else {
            openDownloadPage(context)
        }
    }

    private fun open(context: Context, uri: Uri) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun isReady(context: Context): Boolean = status(context) is ShizukuStatus.Ready
}
