package com.proxyplatform.app

import android.content.Context
import kotlin.math.roundToInt

internal data class ScreenSize(val width: Int, val height: Int) {
    val wmArg: String get() = "${width}x${height}"
    val displayLabel: String get() = "$width × $height"
}

internal data class ScreenSizePreset(
    val id: String,
    val width: Int,
    val height: Int,
    private val titleAr: String,
    private val titleEn: String,
    private val detailAr: String,
    private val detailEn: String,
) {
    val size: ScreenSize get() = ScreenSize(width, height)
    val title: String get() = tr(titleAr, titleEn)
    val detail: String get() = tr(detailAr, detailEn)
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

/** Reads, applies, and restores Android display resolution through embedded Wireless ADB. */
internal object AdvancedScreenSizeController {
    const val MIN_WIDTH = 320
    const val MAX_WIDTH = 4320
    const val MIN_HEIGHT = 480
    const val MAX_HEIGHT = 7680
    const val MIN_DENSITY = 120
    const val MAX_DENSITY = 640

    private val physicalSizeRegex = Regex("""Physical size:\s*(\d+)x(\d+)""", RegexOption.IGNORE_CASE)
    private val overrideSizeRegex = Regex("""Override size:\s*(\d+)x(\d+)""", RegexOption.IGNORE_CASE)
    private val physicalDensityRegex = Regex("""Physical density:\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val overrideDensityRegex = Regex("""Override density:\s*(\d+)""", RegexOption.IGNORE_CASE)

    val presets: List<ScreenSizePreset> = listOf(
        ScreenSizePreset(
            id = "hd_16_9",
            width = 720,
            height = 1280,
            titleAr = "HD قياسي",
            titleEn = "HD Standard",
            detailAr = "16:9 · خفيف وموفّر للأداء",
            detailEn = "16:9 · Lightweight and smooth",
        ),
        ScreenSizePreset(
            id = "hd_plus_20_9",
            width = 720,
            height = 1600,
            titleAr = "HD+ حديث",
            titleEn = "HD+ Modern",
            detailAr = "20:9 · مناسب للشاشات الطويلة",
            detailEn = "20:9 · Tall modern screens",
        ),
        ScreenSizePreset(
            id = "fhd_16_9",
            width = 1080,
            height = 1920,
            titleAr = "Full HD قياسي",
            titleEn = "Full HD Standard",
            detailAr = "16:9 · دقة قياسية متوازنة",
            detailEn = "16:9 · Balanced standard clarity",
        ),
        ScreenSizePreset(
            id = "fhd_plus_19_5_9",
            width = 1080,
            height = 2340,
            titleAr = "Full HD+ (19.5:9)",
            titleEn = "Full HD+ (19.5:9)",
            detailAr = "19.5:9 · شائع في الهواتف الحديثة",
            detailEn = "19.5:9 · Common modern phone ratio",
        ),
        ScreenSizePreset(
            id = "fhd_plus_20_9",
            width = 1080,
            height = 2400,
            titleAr = "Full HD+ (20:9)",
            titleEn = "Full HD+ (20:9)",
            detailAr = "20:9 · دقة عالية متوازنة",
            detailEn = "20:9 · Crisp tall display",
        ),
        ScreenSizePreset(
            id = "fhd_wide",
            width = 1170,
            height = 2532,
            titleAr = "FHD+ عريض",
            titleEn = "FHD+ Wide",
            detailAr = "19.5:9 · مساحة عرض إضافية",
            detailEn = "19.5:9 · Extra screen workspace",
        ),
        ScreenSizePreset(
            id = "k15_plus",
            width = 1280,
            height = 2772,
            titleAr = "1.5K عالي الدقة",
            titleEn = "1.5K High Clarity",
            detailAr = "19.5:9 · حدة عالية مع استهلاك معتدل",
            detailEn = "19.5:9 · Sharp detail with moderate load",
        ),
        ScreenSizePreset(
            id = "qhd_16_9",
            width = 1440,
            height = 2560,
            titleAr = "QHD (2K) قياسي",
            titleEn = "QHD (2K) Standard",
            detailAr = "16:9 · تفاصيل فائقة",
            detailEn = "16:9 · Ultra-sharp detail",
        ),
        ScreenSizePreset(
            id = "qhd_plus_20_9",
            width = 1440,
            height = 3200,
            titleAr = "QHD+ (2K+)",
            titleEn = "QHD+ (2K+)",
            detailAr = "20:9 · أقصى دقة للشاشات الرائدة",
            detailEn = "20:9 · Flagship high-density display",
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

    fun computeScaledDensity(
        physicalSize: ScreenSize?,
        physicalDensity: Int?,
        targetSize: ScreenSize,
    ): Int? {
        if (physicalSize == null || physicalDensity == null) return null
        if (physicalSize.width <= 0 || physicalDensity <= 0) return null
        val ratio = targetSize.width.toDouble() / physicalSize.width.toDouble()
        return (physicalDensity * ratio).roundToInt().coerceIn(MIN_DENSITY, MAX_DENSITY)
    }

    fun validateCustomSize(widthText: String, heightText: String): Result<ScreenSize> = runCatching {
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
        ScreenSize(width, height)
    }

    fun buildApplyCommands(
        target: ScreenSize,
        current: DisplayMetricsInfo?,
        scaleDensity: Boolean,
    ): List<String> {
        require(target.width in MIN_WIDTH..MAX_WIDTH && target.height in MIN_HEIGHT..MAX_HEIGHT) {
            tr("أبعاد الشاشة خارج النطاق الآمن.", "Screen dimensions are outside the safe range.")
        }
        if (current?.physicalSize == target) {
            return buildResetCommands()
        }
        val commands = mutableListOf("wm size ${target.wmArg}")
        if (scaleDensity) {
            val scaled = computeScaledDensity(current?.physicalSize, current?.physicalDensity, target)
            if (scaled != null) {
                commands += "wm density $scaled"
            }
        }
        return commands
    }

    fun buildResetCommands(): List<String> = listOf("wm size reset", "wm density reset")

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

    fun apply(
        context: Context,
        target: ScreenSize,
        scaleDensity: Boolean = true,
    ): Result<DisplayMetricsInfo> = runCatching {
        require(target.width in MIN_WIDTH..MAX_WIDTH && target.height in MIN_HEIGHT..MAX_HEIGHT) {
            tr("أبعاد الشاشة خارج النطاق الآمن.", "Screen dimensions are outside the safe range.")
        }
        AdvancedOperationLog.info(context, "قراءة حجم الشاشة الحالي قبل تطبيق الدقة ${target.wmArg}.")
        val current = readCurrent(context).getOrNull()
        val commands = buildApplyCommands(target, current, scaleDensity)
        for (cmd in commands) {
            WirelessDebuggingManager.executeCommandResult(context, cmd).getOrThrow()
        }
        val updated = readCurrent(context).getOrThrow()
        val expectedReset = current?.physicalSize == target
        if (expectedReset) {
            check(updated.overrideSize == null || updated.activeSize == target) {
                tr("لم يؤكد Android استعادة حجم الشاشة الأصلي.", "Android did not confirm restoring the original screen size.")
            }
        } else {
            check(updated.activeSize == target) {
                tr(
                    "لم يؤكد Android تطبيق الدقة ${target.displayLabel}.",
                    "Android did not confirm applying resolution ${target.displayLabel}.",
                )
            }
        }
        AdvancedOperationLog.output(context, "تم تطبيق حجم الشاشة ${target.wmArg} والتحقق منه عبر Wireless ADB.")
        updated
    }.onFailure {
        AdvancedOperationLog.exception(context, "فشل تغيير حجم الشاشة عبر Wireless ADB", it)
    }

    fun reset(context: Context): Result<DisplayMetricsInfo> = runCatching {
        AdvancedOperationLog.info(context, "استعادة حجم وكثافة الشاشة الأصليين عبر Wireless ADB.")
        for (cmd in buildResetCommands()) {
            WirelessDebuggingManager.executeCommandResult(context, cmd).getOrThrow()
        }
        val updated = readCurrent(context).getOrThrow()
        check(updated.overrideSize == null) {
            tr("لم يؤكد Android استعادة حجم الشاشة الأصلي.", "Android did not confirm restoring the original screen size.")
        }
        AdvancedOperationLog.output(context, "تمت استعادة حجم الشاشة الأصلي بنجاح.")
        updated
    }.onFailure {
        AdvancedOperationLog.exception(context, "فشلت استعادة حجم الشاشة الأصلي", it)
    }
}
