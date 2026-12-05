package com.proxyplatform.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun NetworkBroadcastScreen(
    vm: AppViewModel,
    padding: PaddingValues,
    onGoToAdb: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var serverReady by remember { mutableStateOf(NetworkBroadcastController.isServerReady(context)) }
    var running by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var operationVersion by remember { mutableStateOf(0L) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var clients by remember { mutableStateOf<Int?>(null) }
    var traffic by remember { mutableStateOf<Long?>(null) }
    var vpnReady by remember { mutableStateOf(ProxyVpnService.isRunning(context)) }
    var canRepairModule by remember { mutableStateOf(false) }
    var showRepairConsent by remember { mutableStateOf(false) }
    var showShizukuSetup by remember { mutableStateOf(false) }
    var shizukuStatus by remember { mutableStateOf("NOT_CHECKED") }
    var shizukuFlowForRepair by remember { mutableStateOf(true) }
    var shizukuSelectsRoute by remember { mutableStateOf(false) }
    var externalRoute by remember { mutableStateOf(NetworkBroadcastController.externalRouteSelected(context)) }
    var moduleStaged by remember { mutableStateOf(NetworkBroadcastController.moduleStaged(context)) }

    fun applyStatus(raw: String) {
        val parsed = runCatching { JSONObject(raw) }.getOrNull() ?: return
        when (parsed.optString("state")) {
            "ACTIVE" -> running = true
            "READY", "IDLE", "ERROR" -> running = false
        }
        clients = if (parsed.has("clientCount")) parsed.optInt("clientCount") else null
        traffic = if (parsed.has("bytesUp") && parsed.has("bytesDown"))
            parsed.optLong("bytesUp") + parsed.optLong("bytesDown") else null
    }

    fun runOperation(stopRequested: Boolean) {
        if (busy) return
        stopping = stopRequested
        operationVersion++
        busy = true
        message = null
        canRepairModule = false
        scope.launch {
            try {
                val result = if (stopRequested) NetworkBroadcastController.stop(context)
                    else NetworkBroadcastController.start(context)
                externalRoute = NetworkBroadcastController.externalRouteSelected(context)
                result.fold(
                    onSuccess = { raw ->
                        applyStatus(raw)
                        val state = runCatching { JSONObject(raw).optString("state") }.getOrDefault("")
                        messageIsError = if (stopRequested) state !in setOf("IDLE", "READY")
                            else state !in setOf("ACTIVE", "STARTING")
                        message = if (!stopRequested && state == "ERROR")
                            BroadcastUiMessages.startFailure(JSONObject(raw).optString("errorCode"))
                        else BroadcastUiMessages.operationResult(state, stopRequested)
                    },
                    onFailure = { failure ->
                        messageIsError = true
                        canRepairModule = (failure is BroadcastCompatibilityFailure && failure.canInstallModule) ||
                            (failure is ExternalShizukuRequired && failure.repairRequired)
                        if (failure is ExternalShizukuRequired) {
                            // Guide the user through install / start / permission,
                            // then retry Start automatically through Shizuku.
                            shizukuStatus = failure.status
                            shizukuFlowForRepair = false
                            shizukuSelectsRoute = false
                            showShizukuSetup = true
                        }
                        if (failure is BroadcastCompatibilityFailure && failure.canInstallModule &&
                            !NetworkBroadcastController.moduleStaged(context)) {
                            // Shizuku is ready here: offer the same repair Shizzi performs.
                            showRepairConsent = true
                        }
                        message = if (failure is BroadcastCompatibilityFailure)
                            BroadcastUiMessages.startFailure("MISSING_APIS")
                        else if (failure is ExternalShizukuRequired)
                            tr("يحتاج هذا الجهاز إلى Shizuku لتشغيل البث. ثبّته وشغّله وامنح الإذن لهذا التطبيق.",
                                "This device needs Shizuku to run the broadcast. Install it, start it and authorize this app.")
                        else if (stopRequested)
                            BroadcastUiMessages.operationResult("ERROR", true)
                        else BroadcastUiMessages.failure(
                            NetworkBroadcastController.isServerReady(context), serverReady,
                        )
                    },
                )
            } finally {
                busy = false
                stopping = false
            }
        }
    }

    fun onShizukuReady() {
        showShizukuSetup = false
        when {
            shizukuFlowForRepair -> showRepairConsent = true
            shizukuSelectsRoute -> {
                NetworkBroadcastController.selectExternalRoute(context)
                externalRoute = true
                messageIsError = false
                message = tr("Shizuku جاهز وتم اختياره لهذا الجهاز. اضغط تشغيل البث.",
                    "Shizuku is ready and selected for this device. Tap Start broadcast.")
            }
            !running -> runOperation(false)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            serverReady = NetworkBroadcastController.isServerReady(context)
            externalRoute = NetworkBroadcastController.externalRouteSelected(context)
            moduleStaged = NetworkBroadcastController.moduleStaged(context)
            vpnReady = ProxyVpnService.isRunning(context)
            if (!busy) {
                val ticket = operationVersion
                val result = NetworkBroadcastController.status(context)
                // A status read begun BEFORE Stop must not overwrite its
                // confirmed outcome or display a transient teardown error.
                if (!busy && ticket == operationVersion) {
                    result.onSuccess { raw ->
                        applyStatus(raw)
                        if (runCatching { JSONObject(raw).optString("state") }.getOrNull() == "ERROR") {
                            // Preserve a more useful operation/repair error rather
                            // than replacing it with a generic polling message.
                            if (!messageIsError) message = BroadcastUiMessages.startFailure(
                                JSONObject(raw).optString("errorCode"),
                            )
                            messageIsError = true
                        }
                    }
                }
            }
            delay(2_500)
        }
    }

    LaunchedEffect(showShizukuSetup) {
        while (showShizukuSetup) {
            shizukuStatus = runCatching { NetworkBroadcastController.externalShizukuState(context) }
                .getOrDefault("NOT_RUNNING")
            if (externalShizukuReady(shizukuStatus)) {
                onShizukuReady()
                break
            }
            delay(1_500)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            PageHeading(
                eyebrow = tr("الاتصال والمشاركة", "CONNECTION & SHARING"),
                title = tr("بث الشبكة", "Network broadcast"),
                subtitle = tr("شارك اتصالك مع أجهزتك من مكان واحد.", "Share your connection with your devices in one place."),
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = KunPalette.PrimaryDeep),
            ) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(62.dp).clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_nav_broadcast), null,
                                Modifier.size(34.dp), tint = Color.White)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(tr("نقطة الاتصال", "Wi-Fi hotspot"), color = Color.White.copy(alpha = 0.7f),
                                style = MaterialTheme.typography.labelLarge)
                            Text(
                                when {
                                    busy && stopping -> tr("جارٍ الإيقاف…", "Stopping…")
                                    busy -> tr("جارٍ التشغيل…", "Starting…")
                                    running -> tr("البث نشط", "Broadcast active")
                                    else -> tr("جاهز للمشاركة", "Ready to share")
                                },
                                color = Color.White, style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Text(
                        when {
                            busy && stopping -> tr("ننتظر تأكيد إيقاف نقطة الاتصال.", "Waiting for the hotspot to finish stopping.")
                            running -> tr("يمكن لأجهزتك الاتصال بنقطة الوصول الخاصة بالهاتف.", "Your devices can connect to this phone's hotspot.")
                            externalRoute -> tr("يعمل البث على هذا الجهاز عبر Shizuku. اضغط تشغيل لبدء المشاركة.", "Broadcast on this device runs through Shizuku. Tap Start to begin sharing.")
                            serverReady -> tr("اضغط تشغيل لبدء مشاركة الاتصال.", "Tap Start to begin sharing your connection.")
                            else -> tr("أكمل إعداد ADB أولاً، ثم ابدأ البث.", "Complete ADB setup first, then start sharing.")
                        },
                        color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium,
                    )
                    KUNPrimaryButton(
                        text = when {
                            busy && stopping -> tr("جارٍ إيقاف البث", "Stopping broadcast")
                            busy -> tr("جارٍ تجهيز البث", "Preparing broadcast")
                            running -> tr("إيقاف البث", "Stop broadcast")
                            else -> tr("تشغيل البث", "Start broadcast")
                        },
                        onClick = { runOperation(running) },
                        enabled = serverReady || running || externalRoute,
                        loading = busy,
                    )
                }
            }
        }
        if (canRepairModule || moduleStaged) item {
            KUNCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (moduleStaged)
                            tr("تم تجهيز تحديث التوافق. أعد تشغيل الهاتف يدوياً، ثم شغّل Shizuku وارجع إلى التطبيق.",
                                "The compatibility update is staged. Restart your phone manually, then start Shizuku and return to the app.")
                        else tr("مثل Shizzi، قد تحتاج بعض أجهزة Android 11 و12 إلى تحديث مكوّن مشاركة الشبكة.",
                            "Like Shizzi, some Android 11 and 12 devices need a tethering-module update."),
                    )
                    if (!moduleStaged) KUNSecondaryButton(
                        tr("مراجعة إصلاح التوافق", "Review compatibility repair"),
                        { scope.launch {
                            shizukuFlowForRepair = true
                            shizukuSelectsRoute = false
                            shizukuStatus = runCatching { NetworkBroadcastController.externalShizukuState(context) }
                                .getOrDefault("NOT_RUNNING")
                            if (externalShizukuReady(shizukuStatus)) showRepairConsent = true
                            else showShizukuSetup = true
                        } }, enabled = !busy && !running,
                    )
                }
            }
        }
        message?.let { text ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor =
                        if (messageIsError) KunPalette.ErrorSoft else KunPalette.SuccessSoft),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(text, Modifier.fillMaxWidth().padding(16.dp),
                        color = if (messageIsError) KunPalette.Error else KunPalette.Success,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (running) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BroadcastMetric(tr("الأجهزة المتصلة", "Connected devices"),
                    clients?.toString() ?: "—", Modifier.weight(1f))
                BroadcastMetric(tr("البيانات المنقولة", "Data transferred"),
                    traffic?.let { android.text.format.Formatter.formatShortFileSize(context, it) } ?: "—",
                    Modifier.weight(1f))
            }
        }
        item {
            KUNCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(tr("حالة الاتصال", "Connection status"), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    ConnectionDetailRow(
                        if (externalRoute) tr("مسار Shizuku", "Shizuku route") else tr("خدمة ADB", "ADB service"),
                        if (externalRoute) tr("محدد", "Selected")
                        else if (serverReady) tr("جاهزة", "Ready") else tr("تحتاج إعداد", "Setup needed"),
                        serverReady || externalRoute,
                    )
                    ConnectionDetailRow(tr("اتصال VPN", "VPN connection"),
                        if (vpnReady) tr("نشط", "Active") else tr("اختياري", "Optional"), vpnReady)
                    if (!serverReady && !externalRoute) KUNSecondaryButton(
                        tr("إعداد اتصال ADB", "Set up ADB"), onGoToAdb, enabled = !busy,
                    )
                    if (!externalRoute && !running) KUNSecondaryButton(
                        tr("استخدام Shizuku بدلاً من ADB", "Use Shizuku instead of ADB"),
                        { scope.launch {
                            shizukuFlowForRepair = false
                            shizukuSelectsRoute = true
                            shizukuStatus = runCatching { NetworkBroadcastController.externalShizukuState(context) }
                                .getOrDefault("NOT_RUNNING")
                            if (externalShizukuReady(shizukuStatus)) onShizukuReady()
                            else showShizukuSetup = true
                        } }, enabled = !busy,
                    )
                    if (externalRoute && !running) KUNSecondaryButton(
                        tr("العودة إلى Wireless ADB", "Switch back to Wireless ADB"),
                        {
                            NetworkBroadcastController.selectEmbeddedRoute(context)
                            externalRoute = false
                            message = null
                        }, enabled = !busy,
                    )
                }
            }
        }
        item { BroadcastTerminal() }
        item {
            Text(
                tr("إيقاف البث لا يوقف خدمة ADB أو بقية ميزات التطبيق. يتم استخدام اسم نقطة الاتصال وكلمة المرور المحفوظين في إعدادات هاتفك.",
                    "Stopping broadcast leaves ADB and the other app features running. Your phone's saved hotspot name and password are used."),
                Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (showRepairConsent) AlertDialog(
        onDismissRequest = { showRepairConsent = false },
        title = { Text(tr("تحديث مكوّن النظام", "System module update")) },
        text = { Text(tr(
            "سيُنزّل نفس مكوّن APEX المستخدم في Shizzi، مع التحقق من حجمه وبصمته، ثم يُطلب من Android تجهيزه للتثبيت. هذا تغيير في مكوّن مشاركة الشبكة بالنظام وقد يرفضه جهازك. يحتاج إعادة تشغيل يدوية؛ لن نعيد تشغيل الهاتف تلقائياً. لن يتغير اسم نقطة الاتصال أو كلمة مرورها. هل توافق؟",
            "This downloads the APEX module used by Shizzi, verifies its size and checksum, then asks Android to stage it. This changes the system tethering module and your device may reject it. A manual reboot is required; your phone will not reboot automatically. Your hotspot name and password will not change. Continue?",
        )) },
        dismissButton = { TextButton(onClick = { showRepairConsent = false }) {
            Text(tr("إلغاء", "Cancel"))
        } },
        confirmButton = { TextButton(onClick = {
            showRepairConsent = false
            operationVersion++
            busy = true
            message = tr("جارٍ تنزيل تحديث التوافق وتجهيزه…", "Downloading and staging the compatibility update…")
            messageIsError = false
            scope.launch {
                try {
                    NetworkBroadcastController.repairCompatibility(context).fold(
                        onSuccess = {
                            externalRoute = NetworkBroadcastController.externalRouteSelected(context)
                            moduleStaged = true
                            canRepairModule = false
                            message = tr("تم التجهيز. أعد تشغيل الهاتف يدوياً لتطبيق التحديث.",
                                "Update staged. Restart your phone manually to apply it.")
                        },
                        onFailure = { failure ->
                            messageIsError = true
                            if (failure is ExternalShizukuRequired) {
                                canRepairModule = true
                                shizukuStatus = failure.status
                                shizukuFlowForRepair = true
                                shizukuSelectsRoute = false
                                showShizukuSetup = true
                                message = tr("Shizuku غير جاهز. شغّله وامنح الإذن ثم أعد محاولة الإصلاح.",
                                    "Shizuku is not ready. Start it, grant permission, then retry the repair.")
                            } else {
                                canRepairModule = true
                                message = broadcastRepairFailureMessage(failure, arabic = AppLanguage.isArabic)
                            }
                        },
                    )
                } finally { busy = false }
            }
        }) { Text(tr("تنزيل وتجهيز التحديث", "Download and stage update")) } },
    )
    if (showShizukuSetup) AlertDialog(
        onDismissRequest = { showShizukuSetup = false },
        title = { Text(if (shizukuFlowForRepair) tr("إعداد Shizuku لإصلاح التوافق", "Set up Shizuku for compatibility repair")
            else tr("إعداد Shizuku لتشغيل البث", "Set up Shizuku for broadcast")) },
        text = { Text(when {
            shizukuStatus == "NOT_INSTALLED" -> tr("يحتاج هذا الجهاز إلى تطبيق Shizuku لتشغيل البث. ثبّته ثم ابدأ الخدمة من داخله وارجع إلى هنا.", "This device needs the Shizuku app to run the broadcast. Install it, start its service, then return here.")
            shizukuStatus == "NOT_RUNNING" -> tr("ابدأ خدمة Shizuku من تطبيقه ثم ارجع إلى هنا. سنكمل تلقائياً فور جاهزيته.", "Start the Shizuku service in its app, then return here. We will continue automatically once it is ready.")
            shizukuStatus == "PERMISSION_REQUIRED" -> tr("امنح KProxyX إذن Shizuku. لن يُطلب هذا الإذن على الأجهزة التي تعمل عبر Wireless ADB.", "Grant KProxyX Shizuku permission. This is not requested on devices that work over Wireless ADB.")
            shizukuStatus.startsWith("UNSUPPORTED_UID") -> tr("هوية Shizuku غير مدعومة. شغّله بهوية shell أو root ثم أعد المحاولة.", "This Shizuku identity is unsupported. Start it with shell or root identity and retry.")
            else -> tr("جارٍ التحقق من حالة Shizuku…", "Checking Shizuku status…")
        }) },
        dismissButton = { TextButton(onClick = { showShizukuSetup = false }) { Text(tr("إغلاق", "Close")) } },
        confirmButton = { TextButton(onClick = {
            when {
                shizukuStatus == "NOT_INSTALLED" -> ShizukuGate.openDownloadPage(context)
                shizukuStatus == "NOT_RUNNING" -> ShizukuGate.openManager(context)
                shizukuStatus == "PERMISSION_REQUIRED" -> scope.launch {
                    runCatching { NetworkBroadcastController.requestExternalShizukuPermission(context) }
                }
                externalShizukuReady(shizukuStatus) -> onShizukuReady()
                else -> ShizukuGate.openManager(context)
            }
        }) { Text(when {
            shizukuStatus == "NOT_INSTALLED" -> tr("تنزيل Shizuku", "Download Shizuku")
            shizukuStatus == "NOT_RUNNING" -> tr("فتح Shizuku", "Open Shizuku")
            shizukuStatus == "PERMISSION_REQUIRED" -> tr("طلب الإذن", "Request permission")
            else -> tr("إعادة الفحص", "Check again")
        }) } },
    )
}

@Composable
private fun BroadcastMetric(label: String, value: String, modifier: Modifier) {
    KUNCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = KunPalette.Muted)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun ConnectionDetailRow(label: String, value: String, ready: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(8.dp).background(if (ready) KunPalette.Success else KunPalette.Muted, CircleShape))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.labelLarge,
            color = if (ready) KunPalette.Success else KunPalette.Muted, fontWeight = FontWeight.SemiBold)
    }
}

/** Live transcript of every broadcast, Binder, server and ADB operation. */
@Composable
private fun BroadcastTerminal() {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }
    val scroll = androidx.compose.foundation.rememberScrollState()
    LaunchedEffect(Unit) {
        while (true) {
            val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { NetworkBroadcastController.diagnostics(context) }
                    .getOrElse { "diagnostics failed: ${it.message}" }
            }
            if (updated != text) {
                val wasAtBottom = scroll.value >= scroll.maxValue - 120
                text = updated
                if (wasAtBottom) {
                    delay(16)
                    scroll.scrollTo(scroll.maxValue)
                }
            }
            delay(2_500)
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0D1117)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("سجل العمليات", "Operations log"), color = Color(0xFF7EE787),
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("broadcast-log", text))
                    copied = true
                }) { Text(if (copied) tr("تم النسخ", "Copied") else tr("نسخ", "Copy"), color = Color.White) }
                TextButton(onClick = {
                    NetworkBroadcastController.clearLogs(context)
                    text = ""
                    copied = false
                }) { Text(tr("مسح", "Clear"), color = Color(0xFFFF7B72)) }
            }
            Box(
                Modifier.fillMaxWidth().height(320.dp)
                    .background(Color.Black, RoundedCornerShape(10.dp))
                    .padding(8.dp),
            ) {
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(
                        text.ifBlank { tr("لا توجد سجلات بعد", "No logs yet") },
                        modifier = Modifier.fillMaxWidth().verticalScroll(scroll),
                        color = Color(0xFFC9D1D9),
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
