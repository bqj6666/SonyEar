package io.github.bqj6666.sonyear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBackgroundTest {

    @Test
    fun shouldRequestActivityTranslucent_onlyInLiveWallpaperOutsideMultiWindow() {
        assertTrue(AppBackground.shouldRequestActivityTranslucent(usesLiveWallpaper = true, inMultiWindow = false))
        assertFalse(AppBackground.shouldRequestActivityTranslucent(usesLiveWallpaper = true, inMultiWindow = true))
        assertFalse(AppBackground.shouldRequestActivityTranslucent(usesLiveWallpaper = false, inMultiWindow = false))
        assertFalse(AppBackground.shouldRequestActivityTranslucent(usesLiveWallpaper = false, inMultiWindow = true))
    }

    @Test
    fun resolveAmoledActive_requiresDarkAndNoBackground() {
        assertTrue(AppBackground.resolveAmoledActive(amoledPref = true, dark = true, bgActive = false))
        assertFalse(AppBackground.resolveAmoledActive(amoledPref = true, dark = true, bgActive = true))
        assertFalse(AppBackground.resolveAmoledActive(amoledPref = true, dark = false, bgActive = false))
        assertFalse(AppBackground.resolveAmoledActive(amoledPref = false, dark = true, bgActive = false))
    }

    @Test
    fun clampMode_boundsOutOfRangeValuesToDefault() {
        assertEquals(AppBackground.MODE_DEFAULT, AppBackground.clampMode(-1))
        assertEquals(AppBackground.MODE_DEFAULT, AppBackground.clampMode(0))
        assertEquals(AppBackground.MODE_CUSTOM, AppBackground.clampMode(1))
        assertEquals(AppBackground.MODE_WALLPAPER, AppBackground.clampMode(2))
        assertEquals(AppBackground.MODE_DEFAULT, AppBackground.clampMode(99))
    }

    @Test
    fun scrimAlpha_scalesWithDarkContrastAndClamps() {
        assertEquals(0, AppBackground.scrimAlpha(dark = false, contrastLevel = 0.0, bgTransparencyPercent = 0))
        assertEquals(0, AppBackground.scrimAlpha(dark = true, contrastLevel = 0.0, bgTransparencyPercent = 0))
        val light35 = AppBackground.scrimAlpha(dark = false, contrastLevel = 0.0, bgTransparencyPercent = 35)
        val dark35 = AppBackground.scrimAlpha(dark = true, contrastLevel = 0.0, bgTransparencyPercent = 35)
        val highContrast = AppBackground.scrimAlpha(dark = true, contrastLevel = 0.8, bgTransparencyPercent = 35)
        assertTrue(dark35 > light35)
        assertTrue(highContrast > dark35)
        assertTrue(AppBackground.scrimAlpha(dark = true, contrastLevel = 1.0, bgTransparencyPercent = 100) <= 230)
    }

    @Test
    fun windowBlurBehindPx_handlesZeroInvalidAndPositiveInputs() {
        assertEquals(0, AppBackground.windowBlurBehindPx(0, 3f))
        assertEquals(0, AppBackground.windowBlurBehindPx(20, 0f))
        assertEquals(0, AppBackground.windowBlurBehindPx(20, Float.NaN))
        assertTrue(AppBackground.windowBlurBehindPx(20, 3f) > 0)
        assertTrue(AppBackground.windowBlurBehindPx(999, 10f) <= M3Blur.MAX_BLUR_RADIUS_PX.toInt())
    }
}
