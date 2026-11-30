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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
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

    LaunchedEffect(Unit) {
        while (true) {
            serverReady = NetworkBroadcastController.isServerReady(context)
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
                            message = BroadcastUiMessages.operationResult("ERROR", false)
                            messageIsError = true
                        }
                    }
                }
            }
            delay(2_500)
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
                        onClick = {
                            stopping = running
                            val stopRequested = stopping
                            operationVersion++
                            busy = true
                            message = null
                            scope.launch {
                                try {
                                    val result = if (stopRequested) NetworkBroadcastController.stop(context)
                                        else NetworkBroadcastController.start(context)
                                    result.fold(
                                        onSuccess = { raw ->
                                            applyStatus(raw)
                                            val state = runCatching { JSONObject(raw).optString("state") }.getOrDefault("")
                                            messageIsError = if (stopRequested) state !in setOf("IDLE", "READY")
                                                else state !in setOf("ACTIVE", "STARTING")
                                            message = BroadcastUiMessages.operationResult(state, stopRequested)
                                        },
                                        onFailure = {
                                            messageIsError = true
                                            message = if (stopRequested)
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
                        },
                        enabled = serverReady || running,
                        loading = busy,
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
                    ConnectionDetailRow(tr("خدمة ADB", "ADB service"),
                        if (serverReady) tr("جاهزة", "Ready") else tr("تحتاج إعداد", "Setup needed"), serverReady)
                    ConnectionDetailRow(tr("اتصال VPN", "VPN connection"),
                        if (vpnReady) tr("نشط", "Active") else tr("اختياري", "Optional"), vpnReady)
                    if (!serverReady) KUNSecondaryButton(
                        tr("إعداد اتصال ADB", "Set up ADB"), onGoToAdb, enabled = !busy,
                    )
                }
            }
        }
        item {
            Text(
                tr("إيقاف البث لا يوقف خدمة ADB أو بقية ميزات التطبيق. يتم استخدام اسم نقطة الاتصال وكلمة المرور المحفوظين في إعدادات هاتفك.",
                    "Stopping broadcast leaves ADB and the other app features running. Your phone's saved hotspot name and password are used."),
                Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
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
