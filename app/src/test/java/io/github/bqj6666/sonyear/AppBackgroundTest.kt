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
    fun resolveDrawBitmapInBackground_drawsOnlyCustomOrCachedStaticWallpaper() {
        assertFalse(AppBackground.resolveDrawBitmapInBackground(AppBackground.MODE_DEFAULT, hasStaticCache = false))
        assertFalse(AppBackground.resolveDrawBitmapInBackground(AppBackground.MODE_DEFAULT, hasStaticCache = true))
        assertTrue(AppBackground.resolveDrawBitmapInBackground(AppBackground.MODE_CUSTOM, hasStaticCache = false))
        assertTrue(AppBackground.resolveDrawBitmapInBackground(AppBackground.MODE_CUSTOM, hasStaticCache = true))
        assertFalse(AppBackground.resolveDrawBitmapInBackground(AppBackground.MODE_WALLPAPER, hasStaticCache = false))
        assertTrue(AppBackground.resolveDrawBitmapInBackground(AppBackground.MODE_WALLPAPER, hasStaticCache = true))
    }

    @Test
    fun shouldUseFreshWindowRelaunch_triggersOnlyOnLiveWallpaperWindowToggle() {
        assertFalse(AppBackground.shouldUseFreshWindowRelaunch(appliedLiveWp = null, wantLiveWp = false))
        assertFalse(AppBackground.shouldUseFreshWindowRelaunch(appliedLiveWp = null, wantLiveWp = true))
        assertFalse(AppBackground.shouldUseFreshWindowRelaunch(appliedLiveWp = false, wantLiveWp = false))
        assertFalse(AppBackground.shouldUseFreshWindowRelaunch(appliedLiveWp = true, wantLiveWp = true))
        assertTrue(AppBackground.shouldUseFreshWindowRelaunch(appliedLiveWp = false, wantLiveWp = true))
        assertTrue(AppBackground.shouldUseFreshWindowRelaunch(appliedLiveWp = true, wantLiveWp = false))
    }

    @Test
    fun isLiveSnapshotFresh_respectsTtlAndClockSkew() {
        assertFalse(AppBackground.isLiveSnapshotFresh(savedAtMs = 0L, nowMs = 1_000L, ttlMs = 30_000L))
        assertTrue(AppBackground.isLiveSnapshotFresh(savedAtMs = 1_000L, nowMs = 1_000L, ttlMs = 30_000L))
        assertTrue(AppBackground.isLiveSnapshotFresh(savedAtMs = 1_000L, nowMs = 30_999L, ttlMs = 30_000L))
        assertFalse(AppBackground.isLiveSnapshotFresh(savedAtMs = 1_000L, nowMs = 31_000L, ttlMs = 30_000L))
        assertFalse(AppBackground.isLiveSnapshotFresh(savedAtMs = 5_000L, nowMs = 4_999L, ttlMs = 30_000L))
    }

    @Test
    fun isSnapshotMeaningful_rejectsEmptyTransparentAndBlankBlackFrames() {
        assertFalse(AppBackground.isSnapshotMeaningful(intArrayOf()))
        assertFalse(AppBackground.isSnapshotMeaningful(intArrayOf(0x00000000, 0x05FFFFFF)))
        assertFalse(AppBackground.isSnapshotMeaningful(intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt())))
        assertTrue(AppBackground.isSnapshotMeaningful(intArrayOf(0x00000000, 0xFF102030.toInt())))
        assertTrue(AppBackground.isSnapshotMeaningful(intArrayOf(0x10112233)))
    }
}
