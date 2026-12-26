package io.github.bqj6666.sonyear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBackgroundTest {

    @Test
    fun rootWallpaperCandidatePaths_usesUserDirectoryAndPreferredOrder() {
        assertEquals(
            listOf(
                "/data/system/users/0/wallpaper",
                "/data/system/users/0/wallpaper_orig",
            ),
            AppBackground.rootWallpaperCandidatePaths(0),
        )
        assertEquals(
            listOf(
                "/data/system/users/10/wallpaper",
                "/data/system/users/10/wallpaper_orig",
            ),
            AppBackground.rootWallpaperCandidatePaths(10),
        )
    }

    @Test
    fun isValidExternalWallpaperSize_boundsStagingPayload() {
        assertFalse(AppBackground.isValidExternalWallpaperSize(-1L))
        assertFalse(AppBackground.isValidExternalWallpaperSize(0L))
        assertTrue(AppBackground.isValidExternalWallpaperSize(1L))
        assertTrue(AppBackground.isValidExternalWallpaperSize(AppBackground.MAX_EXTERNAL_WALLPAPER_BYTES))
        assertFalse(AppBackground.isValidExternalWallpaperSize(AppBackground.MAX_EXTERNAL_WALLPAPER_BYTES + 1L))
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

    @Test
    fun effectiveLiveWallpaperBlurDp_fallsBackToCardBlurWhenBgBlurZero() {
        assertEquals(0f, AppBackground.effectiveLiveWallpaperBlurDp(0, cardBlurEnabled = false, cardBlurRadiusDp = 22), 0.01f)
        assertEquals(18f, AppBackground.effectiveLiveWallpaperBlurDp(18, cardBlurEnabled = false, cardBlurRadiusDp = 22), 0.01f)
        assertEquals(18f, AppBackground.effectiveLiveWallpaperBlurDp(18, cardBlurEnabled = true, cardBlurRadiusDp = 30), 0.01f)
        val fallback22 = AppBackground.effectiveLiveWallpaperBlurDp(0, cardBlurEnabled = true, cardBlurRadiusDp = 22)
        assertEquals(14.3f, fallback22, 0.05f)
        assertEquals(6f, AppBackground.effectiveLiveWallpaperBlurDp(0, cardBlurEnabled = true, cardBlurRadiusDp = 1), 0.01f)
        assertEquals(23.4f, AppBackground.effectiveLiveWallpaperBlurDp(0, cardBlurEnabled = true, cardBlurRadiusDp = 99), 0.05f)
    }
}
