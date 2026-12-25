package io.github.bqj6666.sonyear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class M3BlurTest {
    @Test
    fun clampsTransparencyAndBlurRadius() {
        assertEquals(M3Blur.MIN_TRANSPARENCY, M3Blur.clampTransparency(-10))
        assertEquals(M3Blur.MAX_TRANSPARENCY, M3Blur.clampTransparency(100))
        assertEquals(42, M3Blur.clampTransparency(42))

        assertEquals(M3Blur.MIN_RADIUS_DP, M3Blur.clampBlurRadiusDp(0))
        assertEquals(M3Blur.MAX_RADIUS_DP, M3Blur.clampBlurRadiusDp(99))
        assertEquals(20, M3Blur.clampBlurRadiusDp(20))

        assertEquals(0f, M3Blur.clampBlurRadiusPx(Float.NaN), 0.001f)
        assertEquals(0f, M3Blur.clampBlurRadiusPx(Float.POSITIVE_INFINITY), 0.001f)
        assertEquals(0f, M3Blur.clampBlurRadiusPx(-5f), 0.001f)
        assertEquals(M3Blur.MAX_BLUR_RADIUS_PX, M3Blur.clampBlurRadiusPx(999f), 0.001f)
    }

    @Test
    fun roleBlurRadiusScalesExpectedly() {
        assertEquals(20f, M3Blur.roleBlurRadiusDp(20, M3Blur.SurfaceRole.CARD), 0.001f)
        assertEquals(17f, M3Blur.roleBlurRadiusDp(20, M3Blur.SurfaceRole.TOP_BAR), 0.001f)
        assertEquals(22f, M3Blur.roleBlurRadiusDp(20, M3Blur.SurfaceRole.DRAWER), 0.001f)
        assertEquals(19f, M3Blur.roleBlurRadiusDp(20, M3Blur.SurfaceRole.DIALOG), 0.001f)
    }

    @Test
    fun frostedAndFallbackAlphasRespectContrastAndAmoled() {
        val baseCard = M3Blur.frostedAlpha(M3Blur.SurfaceRole.CARD, dark = false, amoledOn = false, contrastLevel = 0.0, transparencyPercent = 50)
        val amoledCard = M3Blur.frostedAlpha(M3Blur.SurfaceRole.CARD, dark = true, amoledOn = true, contrastLevel = 0.0, transparencyPercent = 50)
        val highContrastCard = M3Blur.frostedAlpha(M3Blur.SurfaceRole.CARD, dark = false, amoledOn = false, contrastLevel = 1.0, transparencyPercent = 50)
        assertTrue(amoledCard > baseCard)
        assertTrue(highContrastCard > baseCard)
        assertTrue(baseCard in 45..245)

        val fallback = M3Blur.cardFallbackAlpha(dark = true, contrastLevel = 0.0)
        val fallbackHc = M3Blur.cardFallbackAlpha(dark = true, contrastLevel = 0.8)
        assertEquals(220, fallback)
        assertEquals(238, fallbackHc)
    }

    @Test
    fun headerBlurFractionBlendAndDialogDimWork() {
        assertEquals(0f, M3Blur.headerBlurFraction(Float.NaN), 0.001f)
        assertEquals(0f, M3Blur.headerBlurFraction(0.02f), 0.001f)
        assertEquals(1f, M3Blur.headerBlurFraction(1.0f), 0.001f)

        val opaqueTop = M3Blur.blendHeaderFill(0xFF102030.toInt(), 0xFF405060.toInt(), 0f, blurred = true, frostedAlpha = 180)
        assertEquals(0xFF, opaqueTop ushr 24)
        val transparentTop = M3Blur.blendHeaderFill(0xFF102030.toInt(), 0xFF405060.toInt(), 0f, blurred = true, frostedAlpha = 180, transparentAtTop = true)
        assertEquals(0, transparentTop ushr 24)
        val scrolled = M3Blur.blendHeaderFill(0xFF102030.toInt(), 0xFF405060.toInt(), 1f, blurred = true, frostedAlpha = 180)
        assertEquals(180, scrolled ushr 24)
        assertEquals(0x405060, scrolled and 0x00FFFFFF)

        assertEquals(0.50f, M3Blur.dialogDimAmount(blurred = false, dark = true), 0.001f)
        assertEquals(0.34f, M3Blur.dialogDimAmount(blurred = true, dark = true), 0.001f)
        assertEquals(0.28f, M3Blur.dialogDimAmount(blurred = true, dark = false), 0.001f)
    }
}
