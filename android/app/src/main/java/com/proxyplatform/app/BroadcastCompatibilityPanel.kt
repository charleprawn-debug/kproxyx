package com.proxyplatform.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.shizzi.ApexDownloader
import dev.shizzi.Capability
import dev.shizzi.CapabilityResult
import dev.shizzi.TetheringApex
import dev.shizzi.TetheringModuleInfo
import dev.shizzi.isFixableByModuleInstall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Optional Shizzi compatibility repair. Never modifies Android without consent. */
@Composable
internal fun BroadcastCompatibilityPanel(
    serverReady: Boolean,
    running: Boolean,
    operationBusy: Boolean,
    onBusyChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<CapabilityResult>?>(null) }
    var repairable by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var confirmInstall by remember { mutableStateOf(false) }
    var staged by remember { mutableStateOf(false) }

    suspend fun check() {
        checking = true
        repairable = false
        val checked = NetworkBroadcastController.checkCompatibility(context)
        results = checked.getOrNull()
        if (results?.isFixableByModuleInstall() == true) {
            repairable = withContext(Dispatchers.IO) {
                val installed = TetheringModuleInfo(context).read().versionCode
                installed == null || installed < TetheringApex.VERSION_CODE
            }
        }
        note = if (checked.isFailure)
            tr("تعذر فحص التوافق. تأكد من خدمة ADB وأعد الفحص.",
                "Compatibility check failed. Check the ADB service and retry.") else null
        checking = false
    }

    LaunchedEffect(serverReady) {
        if (serverReady) check() else {
            results = null
            repairable = false
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("توافق الجهاز", "Device compatibility"), style = MaterialTheme.typography.titleMedium)
            Text(when {
                !serverReady -> tr("فعّل خدمة ADB لفحص قدرات البث.", "Activate the ADB service to check broadcast support.")
                checking -> tr("جارٍ فحص واجهات النظام…", "Checking system APIs…")
                results?.all { it.isPresent } == true -> tr("واجهات البث المطلوبة متوفرة.", "Required broadcast APIs are available.")
                repairable -> tr("وحدة مشاركة الإنترنت قديمة. يتوفر إصلاح Shizzi الاختياري لهذا الإصدار من Android.",
                    "The tethering module is outdated. Shizzi's optional repair is available for this Android version.")
                results != null -> tr("بعض واجهات النظام غير متوفرة. لا يمكن إصلاحها بأمان تلقائيًا على هذا الجهاز.",
                    "Some system APIs are unavailable. There is no safe automatic repair for this device.")
                else -> tr("اضغط فحص التوافق لمعرفة حالة الجهاز.", "Check compatibility to inspect this device.")
            }, style = MaterialTheme.typography.bodyMedium)
            results?.forEach { result ->
                val label = when (result.capability) {
                    Capability.TEST_NETWORK -> tr("الشبكة الافتراضية", "Test network")
                    Capability.PREFER_TEST_NETWORKS -> tr("اختيار شبكة البث", "Tethering upstream selection")
                }
                Text("$label: " + if (result.isPresent) tr("متوفر", "Available") else tr("غير متوفر", "Unavailable"),
                    style = MaterialTheme.typography.bodySmall)
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (staged) Text(
                tr("تم تجهيز تحديث النظام. أعد تشغيل الهاتف يدويًا ثم فعّل ADB وأعد الفحص.",
                    "System update staged. Restart the phone manually, reactivate ADB and check again."),
            )
            KUNSecondaryButton(
                tr("فحص التوافق", "Check compatibility"),
                onClick = { scope.launch { check() } },
                enabled = serverReady && !checking && !operationBusy && !staged,
            )
            if (repairable && !staged) {
                KUNSecondaryButton(
                    tr("مراجعة إصلاح التوافق", "Review compatibility repair"),
                    onClick = { confirmInstall = true },
                    enabled = serverReady && !running && !operationBusy && !checking,
                )
                Text(tr("الإصلاح يغيّر وحدة مشاركة الإنترنت في النظام ويتطلب إعادة تشغيل. لا يُنفّذ دون موافقتك.",
                    "Repair changes Android's tethering module and requires a restart. Nothing is installed without your approval."),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (confirmInstall) AlertDialog(
        onDismissRequest = { confirmInstall = false },
        title = { Text(tr("تثبيت وحدة التوافق؟", "Install compatibility module?")) },
        text = { Text(tr(
            "سيتم تنزيل نفس وحدة Shizzi المثبّتة برقم إصدار وبصمة تحقق، ثم طلب تجهيزها كتحديث للنظام. قد يرفضها Android حسب الشركة والتوقيع. تحتاج إلى إعادة تشغيل الهاتف يدويًا، وقد تتوقف مشاركة الإنترنت حتى ذلك الوقت. لا يحذف هذا بيانات التطبيق ولا يعيد التشغيل تلقائيًا.",
            "Downloads Shizzi's pinned, checksum-verified tethering module and asks Android to stage it as a system update. Android may reject it depending on vendor and signature. A manual restart is required; tethering may be unavailable until then. App data is not deleted and the phone will not restart automatically.",
        )) },
        dismissButton = { TextButton(onClick = { confirmInstall = false }) { Text(tr("إلغاء", "Cancel")) } },
        confirmButton = { TextButton(onClick = {
            confirmInstall = false
            onBusyChanged(true)
            scope.launch {
                try {
                    val downloaded = withContext(Dispatchers.IO) { ApexDownloader(context).download {} }
                    val outcome = downloaded.fold(
                        onSuccess = { NetworkBroadcastController.installTetheringModule(context, it.absolutePath) },
                        onFailure = { Result.failure(it) },
                    )
                    staged = outcome.getOrNull()?.isStaged == true
                    note = if (staged) null else tr(
                        "تعذر تجهيز وحدة التوافق. لم يتم تأكيد التثبيت؛ لا تعِد تشغيل الهاتف لهذا الإجراء.",
                        "Could not stage the compatibility module. Installation was not confirmed; do not restart for this operation.",
                    )
                } finally {
                    onBusyChanged(false)
                }
            }
        }) { Text(tr("تنزيل وتجهيز التحديث", "Download and stage update")) } },
    )
}
