package com.proxyplatform.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedScreenSizeControllerTest {
    @Test
    fun parsesPhysicalOnlyWmSizeOutput() {
        val (physical, override) = AdvancedScreenSizeController.parseWmSizeOutput("Physical size: 1080x2400\n")
        assertEquals(ScreenSize(1080, 2400), physical)
        assertNull(override)
    }

    @Test
    fun parsesPhysicalAndOverrideWmSizeOutput() {
        val output = "Physical size: 1080x2400\nOverride size: 720x1600\n"
        val (physical, override) = AdvancedScreenSizeController.parseWmSizeOutput(output)
        assertEquals(ScreenSize(1080, 2400), physical)
        assertEquals(ScreenSize(720, 1600), override)
    }

    @Test
    fun parsesWmDensityOutput() {
        val (physical, override) = AdvancedScreenSizeController.parseWmDensityOutput(
            "Physical density: 440\nOverride density: 293\n"
        )
        assertEquals(440, physical)
        assertEquals(293, override)
    }

    @Test
    fun scalesDensityProportionallyAndClampsToSafeRange() {
        val scaledDown = AdvancedScreenSizeController.computeScaledDensity(
            physicalSize = ScreenSize(1080, 2400),
            physicalDensity = 450,
            targetSize = ScreenSize(720, 1600),
        )
        assertEquals(300, scaledDown)

        val clampedLow = AdvancedScreenSizeController.computeScaledDensity(
            physicalSize = ScreenSize(2160, 4800),
            physicalDensity = 400,
            targetSize = ScreenSize(320, 720),
        )
        assertEquals(AdvancedScreenSizeController.MIN_DENSITY, clampedLow)

        val clampedHigh = AdvancedScreenSizeController.computeScaledDensity(
            physicalSize = ScreenSize(720, 1280),
            physicalDensity = 320,
            targetSize = ScreenSize(2160, 3840),
        )
        assertEquals(AdvancedScreenSizeController.MAX_DENSITY, clampedHigh)
    }

    @Test
    fun validatesCustomSizeWithinSafeBounds() {
        val ok = AdvancedScreenSizeController.validateCustomSize("1080", "2340")
        assertTrue(ok.isSuccess)
        assertEquals(ScreenSize(1080, 2340), ok.getOrThrow())

        assertTrue(AdvancedScreenSizeController.validateCustomSize("100", "2000").isFailure)
        assertTrue(AdvancedScreenSizeController.validateCustomSize("1080", "100").isFailure)
        assertTrue(AdvancedScreenSizeController.validateCustomSize("abc", "1920").isFailure)
        assertTrue(AdvancedScreenSizeController.validateCustomSize("5000", "2400").isFailure)
    }

    @Test
    fun buildsApplyCommandsWithScaledDensity() {
        val current = DisplayMetricsInfo(
            physicalSize = ScreenSize(1080, 2400),
            overrideSize = null,
            physicalDensity = 450,
            overrideDensity = null,
        )
        val commands = AdvancedScreenSizeController.buildApplyCommands(
            target = ScreenSize(720, 1600),
            current = current,
            scaleDensity = true,
        )
        assertEquals(listOf("wm size 720x1600", "wm density 300"), commands)
    }

    @Test
    fun buildsApplyCommandsWithoutDensityWhenDisabled() {
        val current = DisplayMetricsInfo(
            physicalSize = ScreenSize(1080, 2400),
            overrideSize = null,
            physicalDensity = 450,
            overrideDensity = null,
        )
        val commands = AdvancedScreenSizeController.buildApplyCommands(
            target = ScreenSize(720, 1600),
            current = current,
            scaleDensity = false,
        )
        assertEquals(listOf("wm size 720x1600"), commands)
    }

    @Test
    fun resetsWhenTargetMatchesPhysicalSize() {
        val current = DisplayMetricsInfo(
            physicalSize = ScreenSize(1080, 2400),
            overrideSize = ScreenSize(720, 1600),
            physicalDensity = 450,
            overrideDensity = 300,
        )
        val commands = AdvancedScreenSizeController.buildApplyCommands(
            target = ScreenSize(1080, 2400),
            current = current,
            scaleDensity = true,
        )
        assertEquals(listOf("wm size reset", "wm density reset"), commands)
    }

    @Test
    fun presetsAreUniqueAndWithinSafeBounds() {
        val ids = AdvancedScreenSizeController.presets.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertFalse(ids.isEmpty())
        AdvancedScreenSizeController.presets.forEach { preset ->
            assertTrue(preset.width in AdvancedScreenSizeController.MIN_WIDTH..AdvancedScreenSizeController.MAX_WIDTH)
            assertTrue(preset.height in AdvancedScreenSizeController.MIN_HEIGHT..AdvancedScreenSizeController.MAX_HEIGHT)
        }
    }
}
