package dev.sonypods.data

import dev.sonypods.ble.DiscoveredSonyDevice
import dev.sonypods.headphones.EqBandStepScale
import dev.sonypods.headphones.EqDeviceConfig
import dev.sonypods.headphones.EqWriteContext
import dev.sonypods.headphones.HeadphoneAdapterRegistry
import dev.sonypods.headphones.SonyTandemHeadphoneAdapter
import dev.sonypods.protocol.EqEbbInquiredType
import dev.sonypods.protocol.EqPresetId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EqStateTest {
    @Test
    fun clearBassSyncUpdatesCachedRawBandBeforeNextBandWrite() {
        val cachedRawSteps = listOf(0x13, 0x0A, 0x0A, 0x0A, 0x0B, 0x0C)
        val synced = EqState(
            preset = EqPresetId.USER_SETTING2,
            clearBass = 9,
            rawBandSteps = cachedRawSteps,
            bandSteps = displayEqBands(cachedRawSteps),
        ).withClearBassSynced(3)

        assertEquals(3, synced.clearBass)
        assertEquals(listOf(0x0D, 0x0A, 0x0A, 0x0A, 0x0B, 0x0C), synced.rawBandSteps)
        assertEquals(listOf(0, 0, 0, 1, 2), synced.bandSteps)

        val nextRawSteps = synced.rawBandSteps.toMutableList()
            .also { it[1] = displayEqStepToRaw(1) }
        val profile = HeadphoneAdapterRegistry.resolve(
            DiscoveredSonyDevice(
                name = "LinkBuds S",
                address = "00:11:22:33:44:55",
                rssi = 0,
                source = "test",
                isLikelyControlEndpoint = true,
            )
        )
        val context = EqWriteContext(rawBandSteps = nextRawSteps)

        val command = SonyTandemHeadphoneAdapter.buildSetEqBandCommands(
            profile = profile,
            rawSteps = nextRawSteps,
            preset = synced.preset,
            context = context,
        ).single()

        assertArrayEquals(
            byteArrayOf(0x0E, 0x58, 0x00, 0xA2.toByte(), 0x06, 0x0D, 0x0B, 0x0A, 0x0A, 0x0B, 0x0C),
            command.bytes,
        )
    }

    @Test
    fun tenBandDisplayKeepsAllTenBandsWithCenterSix() {
        // WF-1000XM6-style raw array (SC `EqBandSteps10band`, 0..12 centered
        // at 6): ten frequency steps and no Clear Bass slot — none dropped.
        val raw = listOf(6, 7, 5, 6, 6, 8, 6, 4, 6, 12)

        assertEquals(
            listOf(0, 1, -1, 0, 0, 2, 0, -2, 0, 6),
            displayEqBands(raw, clearBassSlot = false, scale = EqBandStepScale.TEN_BAND),
        )
        assertEquals(6, displayEqStepToRaw(0, EqBandStepScale.TEN_BAND))
        assertEquals(12, displayEqStepToRaw(6, EqBandStepScale.TEN_BAND))
        assertEquals(0, displayEqStepToRaw(-6, EqBandStepScale.TEN_BAND))
        assertEquals(6, displayEqStep(12, EqBandStepScale.TEN_BAND))
    }

    @Test
    fun resolveRawEqBandsForEdit_handlesPopulatedEmptyTenBandAndNonCustomizable() {
        val standardConfig = EqDeviceConfig(
            availablePresets = listOf(EqPresetId.OFF, EqPresetId.CUSTOM),
            writeInquiredType = EqEbbInquiredType.PRESET_EQ,
            statusQueryTypes = emptyList(),
            paramQueryTypes = emptyList(),
            bandCount = 6,
            hasClearBass = true,
        )
        val populated = EqState(
            preset = EqPresetId.CUSTOM,
            clearBass = 3,
            rawBandSteps = listOf(13, 10, 11, 10, 9, 12),
        )
        assertEquals(
            listOf(13, 10, 14, 10, 9, 12),
            resolveRawEqBandsForEdit(populated, standardConfig, index = 1, level = 4),
        )

        val emptyStandard = EqState(preset = EqPresetId.OFF, clearBass = 2)
        assertEquals(
            listOf(12, 13, 10, 10, 10, 10),
            resolveRawEqBandsForEdit(emptyStandard, standardConfig, index = 0, level = 3),
        )

        val tenBandConfig = standardConfig.copy(bandCount = 10, hasClearBass = false, isTenBand = true)
        val emptyTenBand = EqState(preset = EqPresetId.OFF)
        assertEquals(
            listOf(6, 6, 9, 6, 6, 6, 6, 6, 6, 6),
            resolveRawEqBandsForEdit(emptyTenBand, tenBandConfig, index = 2, level = 3),
        )

        val nonCustomConfig = standardConfig.copy(writeInquiredType = EqEbbInquiredType.PRESET_EQ_NONCUSTOMIZABLE)
        assertNull(resolveRawEqBandsForEdit(populated, nonCustomConfig, index = 0, level = 1))
        assertNull(resolveFlatRawEqBands(populated, nonCustomConfig))
    }

    @Test
    fun resolveFlatRawEqBands_andBandEditPreset_behaveForStandardAndTenBand() {
        val standardConfig = EqDeviceConfig(
            availablePresets = listOf(EqPresetId.OFF, EqPresetId.CUSTOM),
            writeInquiredType = EqEbbInquiredType.PRESET_EQ,
            statusQueryTypes = emptyList(),
            paramQueryTypes = emptyList(),
            bandCount = 6,
            hasClearBass = true,
        )
        val tenBandConfig = standardConfig.copy(bandCount = 10, hasClearBass = false, isTenBand = true)

        assertEquals(List(6) { 10 }, resolveFlatRawEqBands(EqState(), standardConfig))
        assertEquals(List(10) { 6 }, resolveFlatRawEqBands(EqState(), tenBandConfig))

        assertEquals(EqPresetId.CUSTOM, EqState(preset = EqPresetId.CUSTOM).bandEditPreset())
        assertEquals(EqPresetId.USER_SETTING1, EqState(preset = EqPresetId.USER_SETTING1).bandEditPreset())
        assertEquals(EqPresetId.USER_SETTING2, EqState(preset = EqPresetId.USER_SETTING2).bandEditPreset())
        assertEquals(EqPresetId.USER_SETTING3, EqState(preset = EqPresetId.USER_SETTING3).bandEditPreset())
        assertEquals(EqPresetId.USER_SETTING4, EqState(preset = EqPresetId.USER_SETTING4).bandEditPreset())
        assertEquals(EqPresetId.USER_SETTING5, EqState(preset = EqPresetId.USER_SETTING5).bandEditPreset())
        assertEquals(EqPresetId.CUSTOM, EqState(preset = EqPresetId.OFF).bandEditPreset())
        assertEquals(EqPresetId.CUSTOM, EqState(preset = EqPresetId.BASS).bandEditPreset())
    }
}
