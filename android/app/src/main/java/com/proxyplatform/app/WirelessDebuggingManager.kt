package com.proxyplatform.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.proxyplatform.app.adb.AdbPairingNotifier
import com.proxyplatform.app.adb.AdbShizukuServerSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** Wireless ADB starts the local Binder service; features use Binder thereafter. */
object WirelessDebuggingManager {
    private const val TAG = "WirelessDebuggingManager"

    enum class DebuggingState {
        UNSUPPORTED_ANDROID_VERSION,
        DEVELOPER_DISABLED,
        USB_DISABLED,
        WIRELESS_DISABLED,
        NOT_PAIRED,
        PAIRED_NOT_CONNECTED,
        READY
    }

    fun checkState(context: Context): DebuggingState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return DebuggingState.UNSUPPORTED_ANDROID_VERSION
        }
        // Wi-Fi and adb_wifi_enabled are startup prerequisites, not liveness
        // signals. A detached shell service survives their disappearance.
        if (AdbShizukuServerSession.get(context).isReady()) return DebuggingState.READY
        return runCatching {
            val developer = areDeveloperOptionsEnabled(context)
            val usb = isUsbDebuggingEnabled(context)
            val wireless = isWirelessDebuggingEnabled(context)
            AdbSetupPolicy.state(
                supported = true, serviceReady = false, developerEnabled = developer,
                usbEnabled = usb, wirelessEnabled = wireless,
                paired = developer && usb && wireless && EmbeddedAdbManager.get(context).wasPaired(),
            )
        }.onFailure {
            // ADB is optional. A broken provider, stale Keystore entry, or a
            // device-side pairing reset must never crash the Compose screen.
            Log.e(TAG, "Wireless ADB state check failed", it)
        }.getOrDefault(DebuggingState.NOT_PAIRED)
    }

    @SuppressLint("HardwareIds")
    fun areDeveloperOptionsEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(
            context.contentResolver,
            Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
            0
        ) != 0
    }.getOrDefault(false)

    @SuppressLint("HardwareIds")
    fun isWirelessDebuggingEnabled(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching {
            Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) != 0
        }.getOrDefault(false)

    fun isUsbDebuggingEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) != 0
    }.getOrDefault(false)

    private fun requireStartupSettings(context: Context) {
        // Only guard activation. A working detached service must not be
        // reported dead simply because a bootstrap setting was switched off.
        if (AdbShizukuServerSession.get(context).isReady()) return
        check(isUsbDebuggingEnabled(context)) {
            tr("فعّل تصحيح USB من خيارات المطوّر ثم أعد المحاولة. لا تحتاج كابل USB.",
                "Enable USB debugging in Developer options, then try again. No USB cable is needed.")
        }
    }

    fun pair(context: Context, pairingCode: String): Result<Unit> {
        AdvancedOperationLog.info(context, "بدء اقتران Wireless ADB؛ رمز الاقتران مستثنى من السجل.")
        val result = runCatching {
            requireStartupSettings(context)
            EmbeddedAdbManager.get(context).pair(
                EmbeddedAdbManager.DEFAULT_TIMEOUT_MS,
                pairingCode
            ).getOrThrow()
            AdvancedOperationLog.info(context, "قبل Android الاقتران؛ جارٍ إنشاء اتصال TLS.")
            EmbeddedAdbManager.get(context).connect(
                EmbeddedAdbManager.DEFAULT_TIMEOUT_MS
            ).getOrThrow()
            startLocalService(context)
        }
        result.onSuccess {
            AdvancedOperationLog.output(context, "اتصال Wireless ADB جاهز.")
        }.onFailure {
            AdvancedOperationLog.exception(context, "فشل اقتران/اتصال Wireless ADB", it)
        }
        return result
    }

    /** The connection port is discovered via mDNS; the old integer is ignored. */
    fun connect(context: Context, ignoredPort: Int): Boolean {
        AdvancedOperationLog.info(context, "بدء إعادة اتصال Wireless ADB عبر mDNS/TLS.")
        val result = runCatching {
            requireStartupSettings(context)
            if (!AdbShizukuServerSession.get(context).isReady()) {
                EmbeddedAdbManager.get(context).connect(EmbeddedAdbManager.DEFAULT_TIMEOUT_MS).getOrThrow()
                startLocalService(context)
            }
        }
        result.onSuccess {
            AdvancedOperationLog.output(context, "تمت إعادة اتصال Wireless ADB.")
        }.onFailure {
            Log.w(TAG, "ADB auto-connect failed", it)
            AdvancedOperationLog.exception(context, "فشلت إعادة اتصال Wireless ADB", it)
        }
        return result.isSuccess
    }

    fun executeCommandResult(context: Context, command: String): Result<String> {
        val server = AdbShizukuServerSession.get(context)
        return PrivilegedCommandDispatcher(
            isReady = server::isReady,
            activate = {
                requireStartupSettings(context)
                val adb = EmbeddedAdbManager.get(context)
                if (!adb.isConnected()) adb.connect(EmbeddedAdbManager.DEFAULT_TIMEOUT_MS).getOrThrow()
                startLocalService(context)
            },
            executeRemote = { executeShellCommand(context, it) },
        ).execute(command).onFailure {
            AdvancedOperationLog.exception(context, "فشل أمر الخدمة المحلية؛ لم تتم إعادة إرسال الأمر", it)
        }
    }

    private fun startLocalService(context: Context) = runBlocking(Dispatchers.IO) {
        AdbShizukuServerSession.get(context).start().getOrThrow()
    }

    private fun executeShellCommand(
        context: Context,
        command: String,
    ): String {
        val wrappedCommand = AdbShellCommand.wrap(command)
        AdvancedOperationLog.command(context, wrappedCommand)
        val rawResponse = AdbShizukuServerSession.get(context).execute(wrappedCommand).getOrThrow()
        val response = AdbShellCommand.parse(rawResponse)
        AdvancedOperationLog.output(
            context,
            response.output.ifBlank { "<مخرجات فارغة؛ وصل رد انتهاء الأمر>" }
        )
        AdvancedOperationLog.info(context, "رمز خروج أمر ADB: ${response.exitCode}.")
        if (response.exitCode != 0) {
            throw RemoteShellCommandException(
                response.exitCode,
                response.output.ifBlank { tr("<بلا تفاصيل>", "<no details>") }
            )
        }
        return response.output
    }

    private class RemoteShellCommandException(exitCode: Int, output: String) :
        IllegalStateException(tr("انتهى أمر ADB برمز $exitCode: $output", "The ADB command exited with code $exitCode: $output"))

    fun executeCommand(context: Context, command: String): Boolean =
        executeCommandResult(context, command).isSuccess

    fun resetState(context: Context) {
        EmbeddedAdbManager.get(context).close()
    }

    fun showPairingNotification(context: Context): Boolean = AdbPairingNotifier.showPairing(context)

    fun getDebuggingSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("package:${context.packageName}"))
        }
}
