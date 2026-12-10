package com.proxyplatform.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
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
    val savedInitial = remember(context) { AdvancedScreenSizeController.loadSavedSelection(context) }

    var dialogOpen by remember { mutableStateOf(false) }
    var dialogTab by remember { mutableStateOf("size") } // "size" | "resolution" | "custom"
    var loadingCurrent by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var currentMetrics by remember { mutableStateOf<DisplayMetricsInfo?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    var activeProfileId by remember { mutableStateOf(savedInitial.profileId ?: "original") }
    var activeResolutionId by remember { mutableStateOf(savedInitial.resolutionId ?: "res_original") }

    var selectedProfileId by remember {
        mutableStateOf(
            AdvancedScreenSizeController.deviceProfiles
                .firstOrNull { it.id == savedInitial.profileId }?.id ?: "original"
        )
    }
    var selectedResolutionId by remember {
        mutableStateOf(
            AdvancedScreenSizeController.resolutionTiers
                .firstOrNull { it.id == savedInitial.resolutionId }?.id ?: "res_original"
        )
    }

    var customWidth by remember { mutableStateOf("") }
    var customHeight by remember { mutableStateOf("") }
    var customDensity by remember { mutableStateOf("") }
    var customAutoDensity by remember { mutableStateOf(true) }
    var dialogError by remember { mutableStateOf<String?>(null) }

    fun refreshCurrentMetrics() {
        if (!wirelessReady) return
        loadingCurrent = true
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) { AdvancedScreenSizeController.readCurrent(context) }
            result.onSuccess { info ->
                currentMetrics = info
                if (!info.isOverridden) {
                    activeProfileId = "original"
                    activeResolutionId = "res_original"
                }
                val active = info.activeSize
                if (active != null && customWidth.isBlank() && customHeight.isBlank()) {
                    customWidth = active.width.toString()
                    customHeight = active.height.toString()
                }
                if (info.activeDensity != null && customDensity.isBlank()) {
                    customDensity = info.activeDensity.toString()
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

    fun openDialogOn(tab: String) {
        dialogTab = tab
        dialogError = null
        dialogOpen = true
        refreshCurrentMetrics()
    }

    fun applySelection() {
        if (!wirelessReady) {
            dialogError = tr("فعّل اتصال Wireless ADB أولًا من تبويب ADB.", "Enable Wireless ADB first from the ADB tab.")
            return
        }
        if (dialogTab == "custom") {
            val validated = AdvancedScreenSizeController.validateCustomInput(
                widthText = customWidth,
                heightText = customHeight,
                densityText = if (customAutoDensity) "" else customDensity,
            ).getOrElse {
                dialogError = it.message ?: tr("القيم المدخلة غير صالحة.", "Entered values are invalid.")
                return
            }
            val (targetSize, targetDpi) = validated
            applying = true
            dialogError = null
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) {
                    AdvancedScreenSizeController.applyCustom(
                        context = context,
                        target = targetSize,
                        customDensity = targetDpi,
                        autoScaleDensity = customAutoDensity,
                    )
                }
                applying = false
                result.fold(
                    onSuccess = { updated ->
                        currentMetrics = updated
                        activeProfileId = if (updated.isOverridden) "custom" else "original"
                        activeResolutionId = if (updated.isOverridden) "custom" else "res_original"
                        statusIsError = false
                        statusText = tr(
                            "تم تطبيق الحجم المخصص بنجاح.",
                            "Custom screen size applied successfully.",
                        )
                        dialogOpen = false
                    },
                    onFailure = { failure ->
                        val msg = failure.message ?: tr("تحقق من اتصال Wireless ADB.", "Check Wireless ADB connection.")
                        dialogError = msg
                        statusIsError = true
                        statusText = msg
                    },
                )
            }
            return
        }

        val profile = AdvancedScreenSizeController.deviceProfiles.firstOrNull { it.id == selectedProfileId }
            ?: AdvancedScreenSizeController.deviceProfiles.first()
        val resolution = AdvancedScreenSizeController.resolutionTiers.firstOrNull { it.id == selectedResolutionId }
            ?: AdvancedScreenSizeController.resolutionTiers.first()

        applying = true
        dialogError = null
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                AdvancedScreenSizeController.applyProfileAndResolution(context, profile, resolution)
            }
            applying = false
            result.fold(
                onSuccess = { updated ->
                    currentMetrics = updated
                    activeProfileId = if (updated.isOverridden) profile.id else "original"
                    activeResolutionId = if (updated.isOverridden) resolution.id else "res_original"
                    statusIsError = false
                    statusText = if (!updated.isOverridden) {
                        tr("تمت استعادة حجم ودقة الشاشة الأصلية.", "Restored original screen size and resolution.")
                    } else {
                        tr(
                            "تم التطبيق: ${profile.title} · ${resolution.title}",
                            "Applied: ${profile.title} · ${resolution.title}",
                        )
                    }
                    dialogOpen = false
                },
                onFailure = { failure ->
                    val msg = failure.message ?: tr("تحقق من اتصال Wireless ADB.", "Check Wireless ADB connection.")
                    dialogError = msg
                    statusIsError = true
                    statusText = msg
                },
            )
        }
    }

    fun restoreOriginal() {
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
                    activeProfileId = "original"
                    activeResolutionId = "res_original"
                    selectedProfileId = "original"
                    selectedResolutionId = "res_original"
                    statusIsError = false
                    statusText = tr(
                        "تمت استعادة حجم ودقة الشاشة الأصليين بنجاح.",
                        "Original screen size and resolution restored.",
                    )
                },
                onFailure = { failure ->
                    statusIsError = true
                    statusText = tr(
                        "تعذرت الاستعادة: ${failure.message ?: "تحقق من Wireless ADB."}",
                        "Could not restore: ${failure.message ?: "Check Wireless ADB."}",
                    )
                },
            )
        }
    }

    val currentModeBadge: String = remember(activeProfileId, activeResolutionId, currentMetrics, AppLanguage.isArabic) {
        val isOverridden = currentMetrics?.isOverridden == true
        if (!isOverridden && activeProfileId == "original" && activeResolutionId == "res_original") {
            tr("الوضع الأصلي", "Original")
        } else if (activeProfileId == "custom" || activeResolutionId == "custom") {
            tr("حجم مخصص", "Custom")
        } else {
            val profile = AdvancedScreenSizeController.deviceProfiles.firstOrNull { it.id == activeProfileId }
            val res = AdvancedScreenSizeController.resolutionTiers.firstOrNull { it.id == activeResolutionId }
            when {
                profile != null && profile.id != "original" -> profile.badge
                res != null && res.id != "res_original" -> res.badge
                isOverridden -> tr("معدّل", "Modified")
                else -> tr("الوضع الأصلي", "Original")
            }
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
                    tr("حجم ودقة الشاشة", "Screen size & resolution"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                FeaturePill(
                    text = currentModeBadge,
                    color = if (currentMetrics?.isOverridden == true) KunPalette.Primary else KunPalette.Success,
                    container = if (currentMetrics?.isOverridden == true) MaterialTheme.colorScheme.primaryContainer else KunPalette.SuccessSoft,
                )
            }
            Text(
                tr(
                    "حوّل واجهة الهاتف بين موبايل صغير أو كبير أو تابلت، أو غيّر دقة الشاشة فورًا عبر Wireless ADB المدمج دون تشويه الأبعاد.",
                    "Switch between compact phone, large phone, or tablet layouts, or change screen sharpness immediately via built-in Wireless ADB.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KUNPrimaryButton(
                    text = tr("تغيير حجم الشاشة", "Change screen size"),
                    onClick = { openDialogOn("size") },
                    enabled = wirelessReady && !busyExternally && !applying,
                    loading = applying && !dialogOpen,
                    modifier = Modifier.weight(1f),
                )
                KUNSecondaryButton(
                    text = tr("تغيير دقة الشاشة", "Change resolution"),
                    onClick = { openDialogOn("resolution") },
                    enabled = wirelessReady && !busyExternally && !applying,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedButton(
                onClick = ::restoreOriginal,
                enabled = wirelessReady && !busyExternally && !applying,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    tr("استعادة الحجم والدقة الأصلية", "Restore original size & resolution"),
                    fontWeight = FontWeight.SemiBold,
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
        val selectedProfile = AdvancedScreenSizeController.deviceProfiles
            .firstOrNull { it.id == selectedProfileId } ?: AdvancedScreenSizeController.deviceProfiles.first()
        val selectedResolution = AdvancedScreenSizeController.resolutionTiers
            .firstOrNull { it.id == selectedResolutionId } ?: AdvancedScreenSizeController.resolutionTiers.first()

        AlertDialog(
            onDismissRequest = { if (!applying) dialogOpen = false },
            title = {
                Text(
                    if (dialogTab == "resolution") tr("تغيير دقة الشاشة", "Change screen resolution")
                    else tr("تغيير حجم الشاشة", "Change screen size"),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = dialogTab == "size",
                            onClick = { dialogTab = "size"; dialogError = null },
                            label = { Text(tr("حجم الشاشة", "Screen size")) },
                            enabled = !applying,
                        )
                        FilterChip(
                            selected = dialogTab == "resolution",
                            onClick = { dialogTab = "resolution"; dialogError = null },
                            label = { Text(tr("دقة الشاشة", "Resolution")) },
                            enabled = !applying,
                        )
                        FilterChip(
                            selected = dialogTab == "custom",
                            onClick = { dialogTab = "custom"; dialogError = null },
                            label = { Text(tr("مخصص", "Custom")) },
                            enabled = !applying,
                        )
                    }

                    if (loadingCurrent) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                            Text(
                                tr("جارٍ قراءة إعدادات الشاشة الحالية…", "Reading current display settings…"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    when (dialogTab) {
                        "size" -> {
                            Text(
                                tr(
                                    "اختر نوع وحجم العرض الذي تريده ليطبّق فورًا على الهاتف:",
                                    "Choose the device layout size to apply immediately:",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AdvancedScreenSizeController.deviceProfiles.forEach { profile ->
                                    val isSelected = selectedProfileId == profile.id
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !applying) {
                                                selectedProfileId = profile.id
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
                                                .padding(horizontal = 10.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            DeviceSilhouetteBadge(
                                                visual = profile.visual,
                                                selected = isSelected,
                                            )
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        profile.title,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Bold,
                                                    )
                                                    Surface(
                                                        color = if (isSelected) MaterialTheme.colorScheme.primary else KunPalette.SurfaceSoft,
                                                        shape = CircleShape,
                                                    ) {
                                                        Text(
                                                            profile.badge,
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = if (isSelected) Color.White else KunPalette.Muted,
                                                        )
                                                    }
                                                }
                                                Text(
                                                    profile.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            RadioButton(
                                                selected = isSelected,
                                                onClick = {
                                                    if (!applying) {
                                                        selectedProfileId = profile.id
                                                        dialogError = null
                                                    }
                                                },
                                                enabled = !applying,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        "resolution" -> {
                            Text(
                                tr(
                                    "اختر مستوى وضوح ودقة الشاشة؛ تُحسب الأبعاد تلقائيًا لتناسب شاشة هاتفك دون أي حواف سوداء:",
                                    "Choose your display sharpness level; dimensions are automatically matched to your phone's screen ratio:",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AdvancedScreenSizeController.resolutionTiers.forEach { tier ->
                                    val isSelected = selectedResolutionId == tier.id
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !applying) {
                                                selectedResolutionId = tier.id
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
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Surface(
                                                color = if (isSelected) MaterialTheme.colorScheme.primary else KunPalette.SurfaceSoft,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.size(width = 46.dp, height = 34.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        tier.badge,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        color = if (isSelected) Color.White else KunPalette.PrimaryDeep,
                                                    )
                                                }
                                            }
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    tier.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                Text(
                                                    tier.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            RadioButton(
                                                selected = isSelected,
                                                onClick = {
                                                    if (!applying) {
                                                        selectedResolutionId = tier.id
                                                        dialogError = null
                                                    }
                                                },
                                                enabled = !applying,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            Text(
                                tr(
                                    "للمستخدمين المتقدمين: أدخل أبعاد الشاشة بالبكسل وكثافة العرض (DPI) يدويًا.",
                                    "For advanced users: enter screen dimensions in pixels and display density (DPI) manually.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !applying) { customAutoDensity = !customAutoDensity },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = customAutoDensity,
                                    onCheckedChange = { customAutoDensity = it },
                                    enabled = !applying,
                                )
                                Text(
                                    tr("حساب الكثافة (DPI) تلقائيًا", "Auto-calculate density (DPI)"),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (!customAutoDensity) {
                                OutlinedTextField(
                                    value = customDensity,
                                    onValueChange = { customDensity = it.filter(Char::isDigit).take(3); dialogError = null },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(tr("كثافة العرض (DPI)", "Display density (DPI)")) },
                                    singleLine = true,
                                    enabled = !applying,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                    shape = RoundedCornerShape(14.dp),
                                )
                            }
                        }
                    }

                    if (dialogTab != "custom") {
                        Surface(
                            color = KunPalette.SurfaceSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    tr("الاختيار الجاهز للتطبيق:", "Ready to apply:"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    "${selectedProfile.title} · ${selectedResolution.title}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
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
                    onClick = ::applySelection,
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

@Composable
private fun DeviceSilhouetteBadge(
    visual: DeviceProfileVisual,
    selected: Boolean,
) {
    val (boxWidth, boxHeight, corner) = when (visual) {
        DeviceProfileVisual.COMPACT_PHONE -> Triple(16.dp, 26.dp, 4.dp)
        DeviceProfileVisual.STANDARD_PHONE -> Triple(18.dp, 30.dp, 5.dp)
        DeviceProfileVisual.LARGE_PHONE -> Triple(20.dp, 34.dp, 5.dp)
        DeviceProfileVisual.PHABLET -> Triple(25.dp, 34.dp, 6.dp)
        DeviceProfileVisual.MINI_TABLET -> Triple(28.dp, 36.dp, 6.dp)
        DeviceProfileVisual.FULL_TABLET -> Triple(34.dp, 28.dp, 6.dp)
    }
    val strokeColor = if (selected) MaterialTheme.colorScheme.primary else KunPalette.Muted
    val fillColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else KunPalette.SurfaceSoft

    Box(
        modifier = Modifier.size(40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(boxWidth)
                .height(boxHeight)
                .clip(RoundedCornerShape(corner))
                .background(fillColor)
                .border(1.75.dp, strokeColor, RoundedCornerShape(corner)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .padding(bottom = 3.dp)
                    .width(boxWidth * 0.42f)
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(strokeColor),
            )
        }
    }
}
