package com.proxyplatform.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedScreenSizeControllerTest {
    @Test
    fun parsesPhysicalAndOverrideWmSizeOutputWithFlexibleSpacing() {
        val output = "Physical size: 1080 x 2400\nOverride size: 720x1600\n"
        val (physical, override) = AdvancedScreenSizeController.parseWmSizeOutput(output)
        assertEquals(ScreenSize(1080, 2400), physical)
        assertEquals(ScreenSize(720, 1600), override)
    }

    @Test
    fun parsesWmDensityOutput() {
        val (physical, override) = AdvancedScreenSizeController.parseWmDensityOutput(
            "Physical density: 440\nOverride density: 270\n"
        )
        assertEquals(440, physical)
        assertEquals(270, override)
    }

    @Test
    fun matchesAspectRatioAndProducesEvenDimensions() {
        val physicalPortrait = ScreenSize(1080, 2400) // 20:9
        val hd = AdvancedScreenSizeController.computeAspectMatchedSize(physicalPortrait, 720)
        assertEquals(ScreenSize(720, 1600), hd)
        assertEquals(0, hd.width % 2)
        assertEquals(0, hd.height % 2)

        val qhd = AdvancedScreenSizeController.computeAspectMatchedSize(physicalPortrait, 1440)
        assertEquals(ScreenSize(1440, 3200), qhd)

        val physicalLandscape = ScreenSize(2560, 1600)
        val hdLandscape = AdvancedScreenSizeController.computeAspectMatchedSize(physicalLandscape, 800)
        assertEquals(ScreenSize(1280, 800), hdLandscape)
    }

    @Test
    fun computesDensityForPhoneAndTabletProfiles() {
        val fhd = ScreenSize(1080, 2400)
        assertEquals(480, AdvancedScreenSizeController.computeDensityForSwDp(fhd, 360)) // compact phone
        assertEquals(270, AdvancedScreenSizeController.computeDensityForSwDp(fhd, 640)) // mini tablet (sw640dp)
        assertEquals(216, AdvancedScreenSizeController.computeDensityForSwDp(fhd, 800)) // full tablet (sw800dp)
    }

    @Test
    fun buildsPlanForTabletProfileWithOriginalResolution() {
        val current = DisplayMetricsInfo(
            physicalSize = ScreenSize(1080, 2400),
            overrideSize = null,
            physicalDensity = 440,
            overrideDensity = null,
        )
        val miniTablet = AdvancedScreenSizeController.deviceProfiles.first { it.id == "mini_tablet" }
        val nativeRes = AdvancedScreenSizeController.resolutionTiers.first { it.id == "res_original" }

        val plan = AdvancedScreenSizeController.buildProfileAndResolutionPlan(miniTablet, nativeRes, current)
        assertTrue(plan.resetSize)
        assertFalse(plan.resetDensity)
        assertEquals(270, plan.targetDensity)
        assertEquals(listOf("wm size reset", "wm density 270"), plan.toShellCommands())
    }

    @Test
    fun buildsPlanForTabletProfileWithHdResolution() {
        val current = DisplayMetricsInfo(
            physicalSize = ScreenSize(1080, 2400),
            overrideSize = null,
            physicalDensity = 440,
            overrideDensity = null,
        )
        val miniTablet = AdvancedScreenSizeController.deviceProfiles.first { it.id == "mini_tablet" }
        val hdRes = AdvancedScreenSizeController.resolutionTiers.first { it.id == "res_hd" }

        val plan = AdvancedScreenSizeController.buildProfileAndResolutionPlan(miniTablet, hdRes, current)
        assertFalse(plan.resetSize)
        assertEquals(ScreenSize(720, 1600), plan.targetSize)
        assertEquals(180, plan.targetDensity)
        assertEquals(listOf("wm size 720x1600", "wm density 180"), plan.toShellCommands())
    }

    @Test
    fun buildsResetPlanForOriginalProfileAndOriginalResolution() {
        val current = DisplayMetricsInfo(
            physicalSize = ScreenSize(1080, 2400),
            overrideSize = ScreenSize(720, 1600),
            physicalDensity = 440,
            overrideDensity = 180,
        )
        val originalProfile = AdvancedScreenSizeController.deviceProfiles.first { it.id == "original" }
        val originalRes = AdvancedScreenSizeController.resolutionTiers.first { it.id == "res_original" }

        val plan = AdvancedScreenSizeController.buildProfileAndResolutionPlan(originalProfile, originalRes, current)
        assertTrue(plan.resetSize)
        assertTrue(plan.resetDensity)
        assertNull(plan.targetSize)
        assertNull(plan.targetDensity)
        assertEquals(listOf("wm size reset", "wm density reset"), plan.toShellCommands())
    }

    @Test
    fun validatesCustomSizeAndOptionalDensity() {
        val okAutoDpi = AdvancedScreenSizeController.validateCustomInput("1081", "2401", "")
        assertTrue(okAutoDpi.isSuccess)
        val (size, dpi) = okAutoDpi.getOrThrow()
        assertEquals(0, size.width % 2)
        assertEquals(0, size.height % 2)
        assertNull(dpi)

        val okManualDpi = AdvancedScreenSizeController.validateCustomInput("1080", "2400", "320")
        assertTrue(okManualDpi.isSuccess)
        assertEquals(320, okManualDpi.getOrThrow().second)

        assertTrue(AdvancedScreenSizeController.validateCustomInput("100", "2000", "").isFailure)
        assertTrue(AdvancedScreenSizeController.validateCustomInput("1080", "2400", "50").isFailure)
        assertTrue(AdvancedScreenSizeController.validateCustomInput("1080", "2400", "900").isFailure)
    }

    @Test
    fun profilesAndResolutionTiersHaveUniqueIds() {
        val profileIds = AdvancedScreenSizeController.deviceProfiles.map { it.id }
        assertEquals(profileIds.size, profileIds.toSet().size)
        assertFalse(profileIds.isEmpty())

        val resIds = AdvancedScreenSizeController.resolutionTiers.map { it.id }
        assertEquals(resIds.size, resIds.toSet().size)
        assertFalse(resIds.isEmpty())
    }
}
