package io.github.bqj6666.sonyear

import dev.sonypods.protocol.NoiseControlMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SonyAncModelTest {
    @Test
    fun mapsBidirectionally() {
        assertEquals(SonyAncModel.UI_MODE_OFF, SonyAncModel.toUiMode(NoiseControlMode.OFF))
        assertEquals(SonyAncModel.UI_MODE_ANC, SonyAncModel.toUiMode(NoiseControlMode.NOISE_CANCELLING))
        assertEquals(SonyAncModel.UI_MODE_AMBIENT, SonyAncModel.toUiMode(NoiseControlMode.AMBIENT_SOUND))
        assertEquals(-1, SonyAncModel.toUiMode(null))

        assertEquals(NoiseControlMode.OFF, SonyAncModel.toSonyMode(0))
        assertEquals(NoiseControlMode.NOISE_CANCELLING, SonyAncModel.toSonyMode(1))
        assertEquals(NoiseControlMode.AMBIENT_SOUND, SonyAncModel.toSonyMode(2))
        assertNull(SonyAncModel.toSonyMode(3))
        assertNull(SonyAncModel.toSonyMode(-1))
    }

    @Test
    fun supportedModesAndValidation() {
        assertArrayEquals(intArrayOf(0, 1, 2), SonyAncModel.SUPPORTED_MODES)
        assertTrue(SonyAncModel.isValidMode(0))
        assertTrue(SonyAncModel.isValidMode(1))
        assertTrue(SonyAncModel.isValidMode(2))
        assertFalse(SonyAncModel.isValidMode(3))
    }

    @Test
    fun cyclesInOrder() {
        assertEquals(SonyAncModel.UI_MODE_ANC, SonyAncModel.nextCycleMode(SonyAncModel.UI_MODE_OFF))
        assertEquals(SonyAncModel.UI_MODE_AMBIENT, SonyAncModel.nextCycleMode(SonyAncModel.UI_MODE_ANC))
        assertEquals(SonyAncModel.UI_MODE_OFF, SonyAncModel.nextCycleMode(SonyAncModel.UI_MODE_AMBIENT))
        assertEquals(SonyAncModel.UI_MODE_ANC, SonyAncModel.nextCycleMode(-1))
    }
}
