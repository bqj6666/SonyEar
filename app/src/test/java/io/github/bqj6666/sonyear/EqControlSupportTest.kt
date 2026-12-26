package io.github.bqj6666.sonyear

import dev.sonypods.data.SonyHeadphoneUiState
import dev.sonypods.headphones.ConnectedHeadphoneProfile
import dev.sonypods.headphones.EqDeviceConfig
import dev.sonypods.headphones.HeadphoneCapabilities
import dev.sonypods.headphones.HeadphoneFeature
import dev.sonypods.headphones.HeadphoneFormFactor
import dev.sonypods.headphones.HeadphoneProtocolVariant
import dev.sonypods.headphones.HeadphoneTransport
import dev.sonypods.headphones.SonyCapabilityProbe
import dev.sonypods.headphones.TandemChannel
import dev.sonypods.headphones.buildFeatureBindings
import dev.sonypods.protocol.EqEbbInquiredType
import dev.sonypods.protocol.EqPresetId
import dev.sonypods.protocol.NcAsmInquiredType
import dev.sonypods.protocol.SonySupportedFunction
import dev.sonypods.protocol.SonyV1FunctionType
import dev.sonypods.protocol.SonyV2FunctionType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EqControlSupportTest {
    private fun fnV2(type: SonyV2FunctionType, priority: Int = 0) =
        SonySupportedFunction(type.code, priority)

    private fun fnV1(type: SonyV1FunctionType, priority: Int = 0) =
        SonySupportedFunction(type.code, priority)

    private fun baseCapabilities() = HeadphoneCapabilities(
        features = setOf(HeadphoneFeature.DEVICE_INFO),
        formFactor = HeadphoneFormFactor.TRUE_WIRELESS,
        batteryQueries = emptyList(),
        noiseControlQueryTypes = emptyList(),
        writableNoiseControlTypes = emptySet(),
        eqConfig = EqDeviceConfig(
            availablePresets = listOf(EqPresetId.OFF),
            writeInquiredType = EqEbbInquiredType.PRESET_EQ,
            statusQueryTypes = emptyList(),
            paramQueryTypes = emptyList(),
            bandCount = 0,
            hasClearBass = false,
        ),
    )

    private fun stateWith(profile: ConnectedHeadphoneProfile?): SonyHeadphoneUiState =
        SonyHeadphoneUiState(connectedProfile = profile)

    @Test
    fun canWriteFeature_allowsEqAndClearBassOnV2PresetEqAndEbbProfile() {
        val protoMap = mapOf(
            HeadphoneFeature.DEVICE_INFO to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
            HeadphoneFeature.EQ to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
            HeadphoneFeature.CLEAR_BASS to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
        )
        val base = ConnectedHeadphoneProfile(
            adapterId = "sony-tandem",
            brand = "Sony",
            modelName = "TEST-V2",
            displayName = "Sony Test Headset",
            protocolName = "Sony Tandem V2",
            transport = HeadphoneTransport.SPP,
            featureProtocolMap = protoMap,
            capabilities = baseCapabilities(),
        )
        val caps = SonyCapabilityProbe.capabilitiesFromFunctions(
            functions = listOf(fnV2(SonyV2FunctionType.PRESET_EQ, 0), fnV2(SonyV2FunctionType.EBB, 1)),
            fallback = base.capabilities,
            profile = base,
        )
        val profile = base.copy(
            capabilities = caps,
            featureBindings = buildFeatureBindings(protoMap, caps, setOf(TandemChannel.SPP_MDR)),
        )
        val state = stateWith(profile)

        assertTrue(SonyEngineManager.canWriteFeature(state, HeadphoneFeature.EQ))
        assertTrue(SonyEngineManager.canWriteFeature(state, HeadphoneFeature.CLEAR_BASS))
    }

    @Test
    fun canWriteFeature_allowsEqOnV1PresetEqProfile() {
        val protoMap = mapOf(
            HeadphoneFeature.DEVICE_INFO to HeadphoneProtocolVariant.SONY_TANDEM_V1_TABLE1,
            HeadphoneFeature.EQ to HeadphoneProtocolVariant.SONY_TANDEM_V1_TABLE1,
            HeadphoneFeature.CLEAR_BASS to HeadphoneProtocolVariant.SONY_TANDEM_V1_TABLE1,
        )
        val base = ConnectedHeadphoneProfile(
            adapterId = "sony-tandem",
            brand = "Sony",
            modelName = "TEST-V1",
            displayName = "Sony Test Headset V1",
            protocolName = "Sony Tandem V1",
            transport = HeadphoneTransport.SPP,
            featureProtocolMap = protoMap,
            capabilities = baseCapabilities().copy(formFactor = HeadphoneFormFactor.HEADSET),
        )
        val caps = SonyCapabilityProbe.capabilitiesFromFunctions(
            functions = listOf(fnV1(SonyV1FunctionType.PRESET_EQ, 0), fnV1(SonyV1FunctionType.EBB, 1)),
            fallback = base.capabilities,
            profile = base,
        )
        val profile = base.copy(
            capabilities = caps,
            featureBindings = buildFeatureBindings(protoMap, caps, setOf(TandemChannel.SPP_MDR)),
        )
        val state = stateWith(profile)

        assertTrue(SonyEngineManager.canWriteFeature(state, HeadphoneFeature.EQ))
        assertTrue(SonyEngineManager.canWriteFeature(state, HeadphoneFeature.CLEAR_BASS))
    }

    @Test
    fun canWriteFeature_tenBandProfileAllowsEqAndDisablesClearBass() {
        val eqConfig = EqDeviceConfig(
            availablePresets = listOf(EqPresetId.OFF, EqPresetId.CUSTOM),
            writeInquiredType = EqEbbInquiredType.PRESET_EQ,
            statusQueryTypes = listOf(EqEbbInquiredType.PRESET_EQ),
            paramQueryTypes = listOf(EqEbbInquiredType.PRESET_EQ),
            bandCount = 10,
            hasClearBass = false,
            isTenBand = true,
        )
        val caps = baseCapabilities().copy(
            features = setOf(HeadphoneFeature.DEVICE_INFO, HeadphoneFeature.EQ),
            eqConfig = eqConfig,
        )
        val protoMap = mapOf(
            HeadphoneFeature.DEVICE_INFO to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
            HeadphoneFeature.EQ to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
            HeadphoneFeature.CLEAR_BASS to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
        )
        val profile = ConnectedHeadphoneProfile(
            adapterId = "sony-tandem",
            brand = "Sony",
            modelName = "TEST-10B",
            displayName = "Sony Test 10-Band",
            protocolName = "Sony Tandem V2",
            transport = HeadphoneTransport.GATT_HPC,
            featureProtocolMap = protoMap,
            capabilities = caps,
            featureBindings = buildFeatureBindings(protoMap, caps, setOf(TandemChannel.GATT_V2_HPC)),
        )
        val state = stateWith(profile)

        assertTrue(SonyEngineManager.canWriteFeature(state, HeadphoneFeature.EQ))
        assertFalse(SonyEngineManager.canWriteFeature(state, HeadphoneFeature.CLEAR_BASS))
    }

    @Test
    fun canWriteFeature_returnsFalseWhenProfileIsNullOrUnsupported() {
        assertFalse(SonyEngineManager.canWriteFeature(stateWith(null), HeadphoneFeature.EQ))
        assertFalse(SonyEngineManager.canWriteFeature(stateWith(null), HeadphoneFeature.CLEAR_BASS))

        val unsupportedCaps = baseCapabilities()
        val protoMap = mapOf(
            HeadphoneFeature.DEVICE_INFO to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
            HeadphoneFeature.EQ to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
        )
        val profile = ConnectedHeadphoneProfile(
            adapterId = "sony-tandem",
            brand = "Sony",
            modelName = "TEST-NO-EQ",
            displayName = "Sony Test No EQ",
            protocolName = "Sony Tandem V2",
            transport = HeadphoneTransport.SPP,
            featureProtocolMap = protoMap,
            capabilities = unsupportedCaps,
            featureBindings = buildFeatureBindings(protoMap, unsupportedCaps, setOf(TandemChannel.SPP_MDR)),
        )

        assertFalse(SonyEngineManager.canWriteFeature(stateWith(profile), HeadphoneFeature.EQ))
        assertFalse(SonyEngineManager.canWriteFeature(stateWith(profile), HeadphoneFeature.CLEAR_BASS))
    }

    @Test
    fun canWriteFeature_noiseControlMatchesAdapterRegistryWritableTypesCheck() {
        val protoMap = mapOf(
            HeadphoneFeature.DEVICE_INFO to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
            HeadphoneFeature.NOISE_CONTROL to HeadphoneProtocolVariant.SONY_TANDEM_V2_TABLE1,
        )
        val withoutWritable = baseCapabilities().copy(
            features = setOf(HeadphoneFeature.DEVICE_INFO, HeadphoneFeature.NOISE_CONTROL),
            writableNoiseControlTypes = emptySet(),
        )
        val withWritable = withoutWritable.copy(
            writableNoiseControlTypes = setOf(
                NcAsmInquiredType.MODE_NC_ASM_DUAL_NC_MODE_SWITCH_AND_ASM_SEAMLESS,
            ),
        )
        val profileBlocked = ConnectedHeadphoneProfile(
            adapterId = "sony-tandem",
            brand = "Sony",
            modelName = "TEST-NC",
            displayName = "Sony Test NC",
            protocolName = "Sony Tandem V2",
            transport = HeadphoneTransport.SPP,
            featureProtocolMap = protoMap,
            capabilities = withoutWritable,
            featureBindings = buildFeatureBindings(protoMap, withoutWritable, setOf(TandemChannel.SPP_MDR)),
        )
        val profileWritable = profileBlocked.copy(
            capabilities = withWritable,
            featureBindings = buildFeatureBindings(protoMap, withWritable, setOf(TandemChannel.SPP_MDR)),
        )

        assertFalse(SonyEngineManager.canWriteFeature(stateWith(profileBlocked), HeadphoneFeature.NOISE_CONTROL))
        assertTrue(SonyEngineManager.canWriteFeature(stateWith(profileWritable), HeadphoneFeature.NOISE_CONTROL))
    }
}
