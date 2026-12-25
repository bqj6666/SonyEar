package io.github.bqj6666.sonyear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ThemeUtilTest {
    @Test
    fun clampUiScaleHandlesBoundsAndNonFiniteValues() {
        assertEquals(ThemeUtil.DEFAULT_UI_SCALE, ThemeUtil.clampUiScale(Float.NaN), 0.001f)
        assertEquals(ThemeUtil.DEFAULT_UI_SCALE, ThemeUtil.clampUiScale(Float.POSITIVE_INFINITY), 0.001f)
        assertEquals(ThemeUtil.DEFAULT_UI_SCALE, ThemeUtil.clampUiScale(Float.NEGATIVE_INFINITY), 0.001f)
        assertEquals(ThemeUtil.MIN_UI_SCALE, ThemeUtil.clampUiScale(0.2f), 0.001f)
        assertEquals(ThemeUtil.MAX_UI_SCALE, ThemeUtil.clampUiScale(2.5f), 0.001f)
        assertEquals(1.05f, ThemeUtil.clampUiScale(1.05f), 0.001f)
    }

    @Test
    fun m3SchemeRolesGenerateLightDarkAndHighContrastSchemes() {
        val seed = 0xFF6750A4.toInt()
        val light = M3Scheme.roles(seed, M3SchemeVariant.EXPRESSIVE, dark = false, spec = ColorSpec.SPEC_2025, contrastLevel = 0.0)
        val dark = M3Scheme.roles(seed, M3SchemeVariant.EXPRESSIVE, dark = true, spec = ColorSpec.SPEC_2025, contrastLevel = 0.0)
        val highContrast = M3Scheme.roles(seed, M3SchemeVariant.EXPRESSIVE, dark = false, spec = ColorSpec.SPEC_2025, contrastLevel = 1.0)

        assertNotNull(light)
        assertNotNull(dark)
        assertNotNull(highContrast)
        assertEquals(31, light!!.size)
        assertEquals(31, dark!!.size)
        assertEquals(31, highContrast!!.size)

        assertNotEquals(light["surface"], dark["surface"])
        assertNotEquals(light["primary"], highContrast["primary"])
        assertNotEquals(light["onSurface"], light["surface"])
        assertNotEquals(dark["onSurface"], dark["surface"])
    }
}
