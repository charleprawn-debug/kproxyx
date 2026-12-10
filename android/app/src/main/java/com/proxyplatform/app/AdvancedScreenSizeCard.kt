package com.proxyplatform.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AdvancedScreenSizeCard(
    context: Context,
    wirelessReady: Boolean,
    busyExternally: Boolean,
) {
    val coroutineScope = rememberCoroutineScope()
    var dialogOpen by remember { mutableStateOf(false) }
    var loadingCurrent by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var currentMetrics by remember { mutableStateOf<DisplayMetricsInfo?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    var pickerMode by remember { mutableStateOf("preset") }
    var selectedPresetId by remember { mutableStateOf(AdvancedScreenSizeController.presets.first().id) }
    var customWidth by remember { mutableStateOf("") }
    var customHeight by remember { mutableStateOf("") }
    var scaleDensity by remember { mutableStateOf(true) }
    var dialogError by remember { mutableStateOf<String?>(null) }

    fun refreshCurrentMetrics() {
        if (!wirelessReady) return
        loadingCurrent = true
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) { AdvancedScreenSizeController.readCurrent(context) }
            result.onSuccess { info ->
                currentMetrics = info
                val active = info.activeSize
                if (active != null) {
                    val matchingPreset = AdvancedScreenSizeController.presets.firstOrNull {
                        it.width == active.width && it.height == active.height
                    }
                    if (matchingPreset != null) {
                        selectedPresetId = matchingPreset.id
                    }
                    if (customWidth.isBlank() && customHeight.isBlank()) {
                        customWidth = active.width.toString()
                        customHeight = active.height.toString()
                    }
                }
            }
            loadingCurrent = false
        }
    }

    LaunchedEffect(wirelessReady) {
        if (wirelessReady && currentMetrics == null) {
            refreshCurrentMetrics()
        }
    }

    fun applySelectedResolution() {
        if (!wirelessReady) {
            dialogError = tr("فعّل اتصال Wireless ADB أولًا من تبويب ADB.", "Enable Wireless ADB first from the ADB tab.")
            return
        }
        val targetResult = if (pickerMode == "custom") {
            AdvancedScreenSizeController.validateCustomSize(customWidth, customHeight)
        } else {
            val preset = AdvancedScreenSizeController.presets.firstOrNull { it.id == selectedPresetId }
            if (preset != null) Result.success(preset.size)
            else Result.failure(IllegalArgumentException(tr("اختر دقة شاشة أولًا.", "Select a screen resolution first.")))
        }
        val target = targetResult.getOrElse {
            dialogError = it.message ?: tr("قيمة الدقة غير صالحة.", "Invalid resolution value.")
            return
        }
        applying = true
        dialogError = null
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                AdvancedScreenSizeController.apply(context, target, scaleDensity = scaleDensity)
            }
            applying = false
            result.fold(
                onSuccess = { updated ->
                    currentMetrics = updated
                    statusIsError = false
                    statusText = tr(
                        "تم تطبيق دقة الشاشة: ${target.displayLabel}",
                        "Applied screen resolution: ${target.displayLabel}",
                    )
                    dialogOpen = false
                },
                onFailure = { failure ->
                    val message = failure.message ?: tr("تحقق من اتصال Wireless ADB.", "Check the Wireless ADB connection.")
                    dialogError = tr("تعذر تطبيق الدقة: $message", "Could not apply resolution: $message")
                    statusIsError = true
                    statusText = dialogError
                },
            )
        }
    }

    fun restoreOriginalSize() {
        if (!wirelessReady) {
            statusIsError = true
            statusText = tr("فعّل اتصال Wireless ADB أولًا من تبويب ADB.", "Enable Wireless ADB first from the ADB tab.")
            return
        }
        applying = true
        statusText = null
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) { AdvancedScreenSizeController.reset(context) }
            applying = false
            result.fold(
                onSuccess = { updated ->
                    currentMetrics = updated
                    statusIsError = false
                    val restoredLabel = updated.physicalSize?.displayLabel
                    statusText = if (restoredLabel != null) {
                        tr("تمت استعادة الحجم الأصلي للشاشة: $restoredLabel", "Restored original screen size: $restoredLabel")
                    } else {
                        tr("تمت استعادة الحجم الأصلي للشاشة.", "Restored original screen size.")
                    }
                },
                onFailure = { failure ->
                    statusIsError = true
                    statusText = tr(
                        "تعذرت استعادة الحجم الأصلي: ${failure.message ?: "تحقق من Wireless ADB."}",
                        "Could not restore original size: ${failure.message ?: "Check Wireless ADB."}",
                    )
                },
            )
        }
    }

    KUNCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tr("حجم الشاشة", "Screen size"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                currentMetrics?.activeSize?.let { active ->
                    FeaturePill(
                        text = active.displayLabel,
                        color = if (currentMetrics?.isOverridden == true) KunPalette.Primary else KunPalette.Success,
                        container = if (currentMetrics?.isOverridden == true) MaterialTheme.colorScheme.primaryContainer else KunPalette.SuccessSoft,
                    )
                }
            }
            Text(
                tr(
                    "غيّر دقة وحجم الشاشة فورًا عبر Wireless ADB المدمج، مع إمكانية استعادة الحجم الأصلي في أي وقت.",
                    "Change the display resolution and size immediately via built-in Wireless ADB, and restore the original size anytime.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            currentMetrics?.let { info ->
                val physicalLabel = info.physicalSize?.displayLabel
                val activeLabel = info.activeSize?.displayLabel
                if (physicalLabel != null && activeLabel != null) {
                    Text(
                        if (info.overrideSize != null) {
                            tr(
                                "الدقة الحالية: $activeLabel · الأصلية: $physicalLabel",
                                "Current: $activeLabel · Original: $physicalLabel",
                            )
                        } else {
                            tr(
                                "الدقة الأصلية النشطة: $physicalLabel",
                                "Original active resolution: $physicalLabel",
                            )
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KUNPrimaryButton(
                    text = tr("تغيير حجم الشاشة", "Change screen size"),
                    onClick = {
                        dialogError = null
                        dialogOpen = true
                        refreshCurrentMetrics()
                    },
                    enabled = wirelessReady && !busyExternally && !applying,
                    loading = applying && !dialogOpen,
                    modifier = Modifier.weight(1f),
                )
                KUNSecondaryButton(
                    text = tr("استعادة الأصلية", "Restore original"),
                    onClick = ::restoreOriginalSize,
                    enabled = wirelessReady && !busyExternally && !applying,
                    modifier = Modifier.weight(1f),
                )
            }
            statusText?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else KunPalette.Success,
                )
            }
        }
    }

    if (dialogOpen) {
        AlertDialog(
            onDismissRequest = { if (!applying) dialogOpen = false },
            title = {
                Text(
                    tr("تغيير حجم الشاشة", "Change screen size"),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        tr(
                            "اختر الدقة المناسبة من القائمة أو أدخل حجمًا مخصصًا، ثم اضغط تطبيق لتفعيلها فورًا عبر Wireless ADB.",
                            "Choose a resolution from the list or enter a custom size, then tap Apply to activate it immediately via Wireless ADB.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (loadingCurrent) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                tr("جارٍ قراءة دقة الشاشة الحالية…", "Reading current display resolution…"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        currentMetrics?.physicalSize?.let { physical ->
                            Surface(
                                color = KunPalette.SurfaceSoft,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        tr("الدقة الأصلية للجهاز: ${physical.displayLabel}", "Device physical size: ${physical.displayLabel}"),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    currentMetrics?.overrideSize?.let { override ->
                                        Text(
                                            tr("الدقة المطبّقة حاليًا: ${override.displayLabel}", "Current override size: ${override.displayLabel}"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = pickerMode == "preset",
                            onClick = { pickerMode = "preset"; dialogError = null },
                            label = { Text(tr("الدقات الجاهزة", "Preset sizes")) },
                            enabled = !applying,
                        )
                        FilterChip(
                            selected = pickerMode == "custom",
                            onClick = { pickerMode = "custom"; dialogError = null },
                            label = { Text(tr("حجم مخصص", "Custom size")) },
                            enabled = !applying,
                        )
                    }

                    if (pickerMode == "preset") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AdvancedScreenSizeController.presets.forEach { preset ->
                                val isSelected = selectedPresetId == preset.id
                                val isPhysical = currentMetrics?.physicalSize == preset.size
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !applying) {
                                            selectedPresetId = preset.id
                                            dialogError = null
                                        },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else KunPalette.Border,
                                    ),
                                ) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = {
                                                if (!applying) {
                                                    selectedPresetId = preset.id
                                                    dialogError = null
                                                }
                                            },
                                            enabled = !applying,
                                        )
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    preset.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Text(
                                                    preset.size.displayLabel,
                                                    style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Ltr),
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                            Text(
                                                if (isPhysical) {
                                                    "${preset.detail} · ${tr("الحجم الأصلي", "Original")}"
                                                } else {
                                                    preset.detail
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = customWidth,
                                onValueChange = { customWidth = it.filter(Char::isDigit).take(4); dialogError = null },
                                modifier = Modifier.weight(1f),
                                label = { Text(tr("العرض (px)", "Width (px)")) },
                                singleLine = true,
                                enabled = !applying,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                shape = RoundedCornerShape(14.dp),
                            )
                            OutlinedTextField(
                                value = customHeight,
                                onValueChange = { customHeight = it.filter(Char::isDigit).take(4); dialogError = null },
                                modifier = Modifier.weight(1f),
                                label = { Text(tr("الارتفاع (px)", "Height (px)")) },
                                singleLine = true,
                                enabled = !applying,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                shape = RoundedCornerShape(14.dp),
                            )
                        }
                        Text(
                            tr(
                                "النطاق المسموح: العرض ${AdvancedScreenSizeController.MIN_WIDTH}–${AdvancedScreenSizeController.MAX_WIDTH}، الارتفاع ${AdvancedScreenSizeController.MIN_HEIGHT}–${AdvancedScreenSizeController.MAX_HEIGHT}.",
                                "Allowed range: width ${AdvancedScreenSizeController.MIN_WIDTH}–${AdvancedScreenSizeController.MAX_WIDTH}, height ${AdvancedScreenSizeController.MIN_HEIGHT}–${AdvancedScreenSizeController.MAX_HEIGHT}.",
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !applying) { scaleDensity = !scaleDensity },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = scaleDensity,
                            onCheckedChange = { scaleDensity = it },
                            enabled = !applying,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                tr("ضبط كثافة الشاشة (DPI) تلقائيًا", "Auto-adjust display density (DPI)"),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                tr("يحافظ على تناسق حجم الأيقونات والنصوص مع الدقة الجديدة.", "Keeps icons and text proportional to the new resolution."),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    dialogError?.let { err ->
                        Text(
                            err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = ::applySelectedResolution,
                    enabled = wirelessReady && !applying,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (applying) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text(tr("تطبيق", "Apply"), fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { dialogOpen = false },
                    enabled = !applying,
                ) {
                    Text(tr("إلغاء", "Cancel"))
                }
            },
        )
    }
}
