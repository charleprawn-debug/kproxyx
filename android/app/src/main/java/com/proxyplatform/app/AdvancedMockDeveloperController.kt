package com.proxyplatform.app

import android.content.Context

/** Enables this app as a mock-location provider, launches it, then disables Developer options. */
internal object AdvancedMockDeveloperController {
    fun enableMockLocationAndDisableDeveloperOptions(context: Context): Result<Unit> {
        val packageName = context.packageName
        val command = listOf(
            "appops set $packageName MOCK_LOCATION allow",
            "appops set $packageName android:mock_location allow",
            "monkey -p $packageName -c android.intent.category.LAUNCHER 1",
            "settings put global development_settings_enabled 0",
        ).joinToString(" && ")

        AdvancedOperationLog.info(
            context,
            "تفعيل AppOps للموقع الوهمي للتطبيق $packageName، تشغيله، ثم إطفاء خيارات المطوّر عبر Wireless ADB.",
        )
        return WirelessDebuggingManager.executeCommandResult(context, command)
            .map { Unit }
            .onSuccess {
                AdvancedOperationLog.output(context, "اكتمل أمر الموقع الوهمي وإطفاء خيارات المطوّر للتطبيق $packageName.")
            }
            .onFailure { AdvancedOperationLog.exception(context, "فشل تفعيل الموقع الوهمي أو إطفاء خيارات المطوّر", it) }
    }
}
