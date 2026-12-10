package com.proxyplatform.app

import android.content.Context
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class ScreenSize(val width: Int, val height: Int) {
    val wmArg: String get() = "${width}x${height}"
    val displayLabel: String get() = "$width × $height"
}

internal enum class DeviceProfileVisual {
    COMPACT_PHONE,
    STANDARD_PHONE,
    LARGE_PHONE,
    PHABLET,
    MINI_TABLET,
    FULL_TABLET,
}

/**
 * High-level device form-factor profile driven by Android's smallestScreenWidthDp (swDp).
 * - < 600dp renders Phone UI (compact -> large).
 * - >= 600dp activates Android Tablet UI (multi-pane layouts, tablet browser tabs, etc.).
 */
internal data class DeviceSizeProfile(
    val id: String,
    val targetSwDp: Int?,
    val visual: DeviceProfileVisual,
    private val titleAr: String,
    private val titleEn: String,
    private val subtitleAr: String,
    private val subtitleEn: String,
    private val badgeAr: String,
    private val badgeEn: String,
) {
    val title: String get() = tr(titleAr, titleEn)
    val subtitle: String get() = tr(subtitleAr, subtitleEn)
    val badge: String get() = tr(badgeAr, badgeEn)
}

/**
 * Display sharpness/resolution tier that preserves the phone's exact physical aspect ratio
 * so every size applies cleanly without black bars, clipped navigation bars, or touch offset.
 */
internal data class ResolutionQualityTier(
    val id: String,
    val targetShortSidePx: Int?,
    private val titleAr: String,
    private val titleEn: String,
    private val subtitleAr: String,
    private val subtitleEn: String,
    private val badgeAr: String,
    private val badgeEn: String,
) {
    val title: String get() = tr(titleAr, titleEn)
    val subtitle: String get() = tr(subtitleAr, subtitleEn)
    val badge: String get() = tr(badgeAr, badgeEn)
}

internal data class DisplayMetricsInfo(
    val physicalSize: ScreenSize?,
    val overrideSize: ScreenSize?,
    val physicalDensity: Int?,
    val overrideDensity: Int?,
) {
    val activeSize: ScreenSize? get() = overrideSize ?: physicalSize
    val activeDensity: Int? get() = overrideDensity ?: physicalDensity
    val isOverridden: Boolean get() = overrideSize != null || overrideDensity != null
}

internal data class ScreenApplyPlan(
    val targetSize: ScreenSize?,
    val targetDensity: Int?,
    val resetSize: Boolean,
    val resetDensity: Boolean,
) {
    fun toShellCommands(): List<String> = buildList {
        if (resetSize) {
            add("wm size reset")
        } else if (targetSize != null) {
            add("wm size ${targetSize.wmArg}")
        }
        if (resetDensity) {
            add("wm density reset")
        } else if (targetDensity != null) {
            add("wm density $targetDensity")
        }
    }
}

internal data class SavedDisplaySelection(
    val profileId: String?,
    val resolutionId: String?,
)

/** Reads, applies, and restores Android screen form-factor and resolution via embedded Wireless ADB. */
internal object AdvancedScreenSizeController {
    const val MIN_WIDTH = 320
    const val MAX_WIDTH = 4320
    const val MIN_HEIGHT = 480
    const val MAX_HEIGHT = 7680
    const val MIN_DENSITY = 120
    const val MAX_DENSITY = 640

    private const val PREFS = "advanced_screen_size"
    private const val KEY_PROFILE_ID = "profile_id"
    private const val KEY_RESOLUTION_ID = "resolution_id"
    private const val SETTLE_DELAY_MS = 250L
    private const val RETRY_SETTLE_DELAY_MS = 350L

    private val physicalSizeRegex = Regex("""Physical\s+size:\s*(\d+)\s*x\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val overrideSizeRegex = Regex("""Override\s+size:\s*(\d+)\s*x\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val physicalDensityRegex = Regex("""Physical\s+density:\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val overrideDensityRegex = Regex("""Override\s+density:\s*(\d+)""", RegexOption.IGNORE_CASE)

    val deviceProfiles: List<DeviceSizeProfile> = listOf(
        DeviceSizeProfile(
            id = "original",
            targetSwDp = null,
            visual = DeviceProfileVisual.STANDARD_PHONE,
            titleAr = "حجم الجهاز الأصلي",
            titleEn = "Original device size",
            subtitleAr = "الحجم الافتراضي المصنعي لشاشة هاتفك",
            subtitleEn = "Your phone's factory default display scale",
            badgeAr = "أصلي",
            badgeEn = "Default",
        ),
        DeviceSizeProfile(
            id = "compact_phone",
            targetSwDp = 360,
            visual = DeviceProfileVisual.COMPACT_PHONE,
            titleAr = "موبايل صغير",
            titleEn = "Compact phone",
            subtitleAr = "عناصر أكبر وواجهة مدمجة مريحة بيد واحدة",
            subtitleEn = "Larger elements and a compact one-handed layout",
            badgeAr = "موبايل",
            badgeEn = "Phone",
        ),
        DeviceSizeProfile(
            id = "standard_phone",
            targetSwDp = 411,
            visual = DeviceProfileVisual.STANDARD_PHONE,
            titleAr = "موبايل قياسي",
            titleEn = "Standard phone",
            subtitleAr = "الحجم المتوازن والمعتاد لمعظم الهواتف الذكية",
            subtitleEn = "Balanced everyday smartphone layout",
            badgeAr = "موبايل",
            badgeEn = "Phone",
        ),
        DeviceSizeProfile(
            id = "large_phone",
            targetSwDp = 480,
            visual = DeviceProfileVisual.LARGE_PHONE,
            titleAr = "موبايل كبير (Pro Max)",
            titleEn = "Large phone (Pro Max)",
            subtitleAr = "مساحة عرض أوسع ومحتوى أكثر على الشاشة",
            subtitleEn = "More room on screen like large flagship phones",
            badgeAr = "موبايل كبير",
            badgeEn = "Large",
        ),
        DeviceSizeProfile(
            id = "phablet",
            targetSwDp = 560,
            visual = DeviceProfileVisual.PHABLET,
            titleAr = "شاشة مطوية / فابلت",
            titleEn = "Foldable / Phablet",
            subtitleAr = "عرض واسع يجمع بين راحة الموبايل ومساحة التابلت",
            subtitleEn = "Wide layout between a large phone and a tablet",
            badgeAr = "فابلت",
            badgeEn = "Phablet",
        ),
        DeviceSizeProfile(
            id = "mini_tablet",
            targetSwDp = 640,
            visual = DeviceProfileVisual.MINI_TABLET,
            titleAr = "تابلت صغير (8 بوصة)",
            titleEn = "Mini tablet (8-inch)",
            subtitleAr = "يفعّل واجهة التابلت في التطبيقات والمتصفح",
            subtitleEn = "Enables Android tablet UI in apps and browsers",
            badgeAr = "تابلت",
            badgeEn = "Tablet",
        ),
        DeviceSizeProfile(
            id = "full_tablet",
            targetSwDp = 800,
            visual = DeviceProfileVisual.FULL_TABLET,
            titleAr = "تابلت كبير (11 بوصة)",
            titleEn = "Full tablet (11-inch)",
            subtitleAr = "واجهة تابلت كاملة بقوائم جانبية وتقسيم مريح",
            subtitleEn = "Full tablet workspace with split panes and desktop tabs",
            badgeAr = "تابلت كبير",
            badgeEn = "Large Tablet",
        ),
    )

    val resolutionTiers: List<ResolutionQualityTier> = listOf(
        ResolutionQualityTier(
            id = "res_original",
            targetShortSidePx = null,
            titleAr = "دقة الجهاز الأصلية",
            titleEn = "Original screen resolution",
            subtitleAr = "الوضوح الفيزيائي الحقيقي لشاشة هاتفك",
            subtitleEn = "Your screen's native physical resolution",
            badgeAr = "أصلية",
            badgeEn = "Native",
        ),
        ResolutionQualityTier(
            id = "res_hd",
            targetShortSidePx = 720,
            titleAr = "دقة اقتصادية (HD)",
            titleEn = "Performance (HD)",
            subtitleAr = "أداء أخف وأسرع مع استهلاك أقل للبطارية",
            subtitleEn = "Lighter GPU load and lower battery usage",
            badgeAr = "HD",
            badgeEn = "HD",
        ),
        ResolutionQualityTier(
            id = "res_fhd",
            targetShortSidePx = 1080,
            titleAr = "دقة قياسية (Full HD)",
            titleEn = "Balanced (Full HD)",
            subtitleAr = "توازن ممتاز بين الوضوح العالي وسلاسة الأداء",
            subtitleEn = "Crisp clarity with smooth everyday performance",
            badgeAr = "FHD",
            badgeEn = "FHD",
        ),
        ResolutionQualityTier(
            id = "res_1_5k",
            targetShortSidePx = 1280,
            titleAr = "دقة عالية (1.5K)",
            titleEn = "High clarity (1.5K)",
            subtitleAr = "تفاصيل أدق وحدة أوضح للنصوص والصور",
            subtitleEn = "Sharper text and finer visual detail",
            badgeAr = "1.5K",
            badgeEn = "1.5K",
        ),
        ResolutionQualityTier(
            id = "res_qhd",
            targetShortSidePx = 1440,
            titleAr = "دقة فائقة (2K / QHD)",
            titleEn = "Ultra sharp (2K / QHD)",
            subtitleAr = "أقصى وضوح ممكن للشاشات عالية الكثافة",
            subtitleEn = "Maximum sharpness for high-density displays",
            badgeAr = "2K",
            badgeEn = "2K",
        ),
    )

    fun parseWmSizeOutput(output: String): Pair<ScreenSize?, ScreenSize?> {
        val physical = physicalSizeRegex.find(output)?.let { match ->
            val w = match.groupValues[1].toIntOrNull()
            val h = match.groupValues[2].toIntOrNull()
            if (w != null && h != null && w > 0 && h > 0) ScreenSize(w, h) else null
        }
        val override = overrideSizeRegex.find(output)?.let { match ->
            val w = match.groupValues[1].toIntOrNull()
            val h = match.groupValues[2].toIntOrNull()
            if (w != null && h != null && w > 0 && h > 0) ScreenSize(w, h) else null
        }
        return physical to override
    }

    fun parseWmDensityOutput(output: String): Pair<Int?, Int?> {
        val physical = physicalDensityRegex.find(output)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
        val override = overrideDensityRegex.find(output)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
        return physical to override
    }

    /**
     * Scales a target short-side resolution to match the phone's exact physical aspect ratio
     * and orientation, rounding to even pixel values for SurfaceFlinger / HWComposer stability.
     */
    fun computeAspectMatchedSize(physicalSize: ScreenSize?, targetShortSidePx: Int): ScreenSize {
        val base = physicalSize ?: ScreenSize(1080, 2400)
        val isLandscapeNative = base.width > base.height
        val physShort = min(base.width, base.height).coerceAtLeast(1)
        val physLong = max(base.width, base.height).coerceAtLeast(1)
        val aspect = physLong.toDouble() / physShort.toDouble()

        val clampedShort = roundToEven(targetShortSidePx.coerceIn(MIN_WIDTH, MAX_WIDTH))
        val computedLong = roundToEven((clampedShort * aspect).roundToInt().coerceIn(MIN_HEIGHT, MAX_HEIGHT))

        return if (isLandscapeNative) {
            ScreenSize(width = computedLong, height = clampedShort)
        } else {
            ScreenSize(width = clampedShort, height = computedLong)
        }
    }

    /**
     * Computes the exact Android density (DPI) needed so that a screen with [targetSize]
     * presents the requested smallestScreenWidthDp ([targetSwDp]).
     */
    fun computeDensityForSwDp(targetSize: ScreenSize, targetSwDp: Int): Int {
        val shortSide = min(targetSize.width, targetSize.height)
        return ((shortSide * 160.0) / targetSwDp.toDouble())
            .roundToInt()
            .coerceIn(MIN_DENSITY, MAX_DENSITY)
    }

    /**
     * Computes proportional density when changing resolution while keeping the device's original scale.
     */
    fun computeProportionalDensity(
        physicalSize: ScreenSize?,
        physicalDensity: Int?,
        targetSize: ScreenSize,
    ): Int? {
        if (physicalSize == null || physicalDensity == null) return null
        val physShort = min(physicalSize.width, physicalSize.height)
        val targetShort = min(targetSize.width, targetSize.height)
        if (physShort <= 0 || physicalDensity <= 0) return null
        val ratio = targetShort.toDouble() / physShort.toDouble()
        return (physicalDensity * ratio).roundToInt().coerceIn(MIN_DENSITY, MAX_DENSITY)
    }

    /**
     * Builds a safe, deterministic apply plan combining a Device Size Profile (phone/tablet)
     * and a Resolution Quality Tier (HD/FHD/1.5K/2K/Original).
     */
    fun buildProfileAndResolutionPlan(
        profile: DeviceSizeProfile,
        resolution: ResolutionQualityTier,
        current: DisplayMetricsInfo?,
    ): ScreenApplyPlan {
        val physicalSize = current?.physicalSize
        val physicalDensity = current?.physicalDensity

        val resolvedSize: ScreenSize? = when (val shortPx = resolution.targetShortSidePx) {
            null -> physicalSize
            else -> computeAspectMatchedSize(physicalSize, shortPx)
        }

        val isNativeSize = resolution.targetShortSidePx == null ||
            (physicalSize != null && resolvedSize == physicalSize)

        val effectiveSizeForDensity = resolvedSize ?: physicalSize ?: ScreenSize(1080, 2400)

        val (targetDensity, resetDensity) = when (val swDp = profile.targetSwDp) {
            null -> {
                if (isNativeSize) {
                    null to true
                } else {
                    val proportional = computeProportionalDensity(physicalSize, physicalDensity, effectiveSizeForDensity)
                    if (proportional != null && proportional != physicalDensity) {
                        proportional to false
                    } else {
                        null to true
                    }
                }
            }
            else -> {
                val dpi = computeDensityForSwDp(effectiveSizeForDensity, swDp)
                if (physicalDensity != null && dpi == physicalDensity) {
                    null to true
                } else {
                    dpi to false
                }
            }
        }

        return ScreenApplyPlan(
            targetSize = if (isNativeSize) null else resolvedSize,
            targetDensity = targetDensity,
            resetSize = isNativeSize,
            resetDensity = resetDensity,
        )
    }

    fun validateCustomInput(
        widthText: String,
        heightText: String,
        densityText: String,
    ): Result<Pair<ScreenSize, Int?>> = runCatching {
        val width = widthText.trim().toIntOrNull()
            ?: throw IllegalArgumentException(tr("أدخل قيمة عرض صحيحة بالأرقام.", "Enter a valid numeric width."))
        val height = heightText.trim().toIntOrNull()
            ?: throw IllegalArgumentException(tr("أدخل قيمة ارتفاع صحيحة بالأرقام.", "Enter a valid numeric height."))
        require(width in MIN_WIDTH..MAX_WIDTH) {
            tr(
                "يجب أن يكون العرض بين $MIN_WIDTH و $MAX_WIDTH بكسل.",
                "Width must be between $MIN_WIDTH and $MAX_WIDTH px.",
            )
        }
        require(height in MIN_HEIGHT..MAX_HEIGHT) {
            tr(
                "يجب أن يكون الارتفاع بين $MIN_HEIGHT و $MAX_HEIGHT بكسل.",
                "Height must be between $MIN_HEIGHT and $MAX_HEIGHT px.",
            )
        }
        val density = if (densityText.isBlank()) {
            null
        } else {
            val parsed = densityText.trim().toIntOrNull()
                ?: throw IllegalArgumentException(tr("أدخل قيمة DPI صحيحة بالأرقام.", "Enter a valid numeric DPI."))
            require(parsed in MIN_DENSITY..MAX_DENSITY) {
                tr(
                    "يجب أن تكون كثافة الشاشة (DPI) بين $MIN_DENSITY و $MAX_DENSITY.",
                    "Display density (DPI) must be between $MIN_DENSITY and $MAX_DENSITY.",
                )
            }
            parsed
        }
        ScreenSize(roundToEven(width), roundToEven(height)) to density
    }

    fun buildResetCommands(): List<String> = listOf("wm size reset", "wm density reset")

    fun loadSavedSelection(context: Context): SavedDisplaySelection {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return SavedDisplaySelection(
            profileId = prefs.getString(KEY_PROFILE_ID, null),
            resolutionId = prefs.getString(KEY_RESOLUTION_ID, null),
        )
    }

    private fun saveSelection(context: Context, profileId: String?, resolutionId: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (profileId == null) remove(KEY_PROFILE_ID) else putString(KEY_PROFILE_ID, profileId)
            if (resolutionId == null) remove(KEY_RESOLUTION_ID) else putString(KEY_RESOLUTION_ID, resolutionId)
            apply()
        }
    }

    fun readCurrent(context: Context): Result<DisplayMetricsInfo> = runCatching {
        val sizeOutput = WirelessDebuggingManager.executeCommandResult(context, "wm size").getOrThrow()
        val (physicalSize, overrideSize) = parseWmSizeOutput(sizeOutput)
        val densityOutput = runCatching {
            WirelessDebuggingManager.executeCommandResult(context, "wm density").getOrThrow()
        }.getOrDefault("")
        val (physicalDensity, overrideDensity) = parseWmDensityOutput(densityOutput)
        DisplayMetricsInfo(
            physicalSize = physicalSize,
            overrideSize = overrideSize,
            physicalDensity = physicalDensity,
            overrideDensity = overrideDensity,
        )
    }

    fun applyProfileAndResolution(
        context: Context,
        profile: DeviceSizeProfile,
        resolution: ResolutionQualityTier,
    ): Result<DisplayMetricsInfo> = runCatching {
        AdvancedOperationLog.info(
            context,
            "تطبيق وضع الشاشة (${profile.id}) والدقة (${resolution.id}) عبر Wireless ADB.",
        )
        val current = readCurrent(context).getOrThrow()
        val plan = buildProfileAndResolutionPlan(profile, resolution, current)
        val updated = executeAndVerifyPlan(context, plan)
        if (plan.resetSize && plan.resetDensity) {
            saveSelection(context, null, null)
        } else {
            saveSelection(context, profile.id, resolution.id)
        }
        AdvancedOperationLog.output(
            context,
            "تم تطبيق وضع الشاشة والدقة بنجاح: size=${updated.activeSize?.wmArg}, density=${updated.activeDensity}.",
        )
        updated
    }.onFailure {
        AdvancedOperationLog.exception(context, "فشل تطبيق حجم/دقة الشاشة عبر Wireless ADB", it)
    }

    fun applyCustom(
        context: Context,
        target: ScreenSize,
        customDensity: Int?,
        autoScaleDensity: Boolean,
    ): Result<DisplayMetricsInfo> = runCatching {
        require(target.width in MIN_WIDTH..MAX_WIDTH && target.height in MIN_HEIGHT..MAX_HEIGHT) {
            tr("أبعاد الشاشة خارج النطاق الآمن.", "Screen dimensions are outside the safe range.")
        }
        val current = readCurrent(context).getOrThrow()
        val isNative = current.physicalSize == target
        val resolvedDensity = when {
            customDensity != null -> customDensity.coerceIn(MIN_DENSITY, MAX_DENSITY)
            isNative -> null
            autoScaleDensity -> computeProportionalDensity(current.physicalSize, current.physicalDensity, target)
            else -> null
        }
        val plan = ScreenApplyPlan(
            targetSize = if (isNative) null else target,
            targetDensity = resolvedDensity,
            resetSize = isNative,
            resetDensity = resolvedDensity == null && isNative,
        )
        val updated = executeAndVerifyPlan(context, plan)
        if (plan.resetSize && plan.resetDensity) {
            saveSelection(context, null, null)
        } else {
            saveSelection(context, "custom", "custom")
        }
        AdvancedOperationLog.output(
            context,
            "تم تطبيق الحجم المخصص ${target.wmArg} (DPI=${updated.activeDensity}) بنجاح عبر Wireless ADB.",
        )
        updated
    }.onFailure {
        AdvancedOperationLog.exception(context, "فشل تطبيق حجم الشاشة المخصص عبر Wireless ADB", it)
    }

    fun reset(context: Context): Result<DisplayMetricsInfo> = runCatching {
        AdvancedOperationLog.info(context, "استعادة حجم ودقة الشاشة الأصليين عبر Wireless ADB.")
        val plan = ScreenApplyPlan(
            targetSize = null,
            targetDensity = null,
            resetSize = true,
            resetDensity = true,
        )
        val updated = executeAndVerifyPlan(context, plan)
        saveSelection(context, null, null)
        AdvancedOperationLog.output(context, "تمت استعادة حجم ودقة الشاشة الأصليين بنجاح.")
        updated
    }.onFailure {
        AdvancedOperationLog.exception(context, "فشلت استعادة حجم الشاشة الأصلي", it)
    }

    private fun executeAndVerifyPlan(context: Context, plan: ScreenApplyPlan): DisplayMetricsInfo {
        val commands = plan.toShellCommands()
        for (cmd in commands) {
            WirelessDebuggingManager.executeCommandResult(context, cmd).getOrThrow()
        }
        // Give WindowManager / SurfaceFlinger a brief moment to commit the display configuration.
        runCatching { Thread.sleep(SETTLE_DELAY_MS) }
        var updated = readCurrent(context).getOrThrow()
        if (!matchesPlan(updated, plan)) {
            runCatching { Thread.sleep(RETRY_SETTLE_DELAY_MS) }
            updated = readCurrent(context).getOrThrow()
        }
        check(matchesPlan(updated, plan)) {
            tr(
                "لم يؤكد Android تطبيق الإعداد الجديد للشاشة. قد يقيّد النظام هذه الدقة على هذا الجهاز.",
                "Android did not confirm the new display setting. Your device may restrict this resolution.",
            )
        }
        return updated
    }

    private fun matchesPlan(actual: DisplayMetricsInfo, plan: ScreenApplyPlan): Boolean {
        val sizeOk = when {
            plan.resetSize -> actual.overrideSize == null
            plan.targetSize != null -> actual.activeSize == plan.targetSize
            else -> true
        }
        val densityOk = when {
            plan.resetDensity -> actual.overrideDensity == null
            plan.targetDensity != null -> actual.activeDensity == plan.targetDensity
            else -> true
        }
        return sizeOk && densityOk
    }

    private fun roundToEven(value: Int): Int {
        val even = (value / 2.0).roundToInt() * 2
        return if (even < 2) 2 else even
    }
}
