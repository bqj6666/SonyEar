package io.github.bqj6666.sonyear

import dev.sonypods.data.SonyHeadphoneUiState
import dev.sonypods.protocol.ConnectionQualityMode
import dev.sonypods.protocol.EqPresetId
import dev.sonypods.protocol.GestureNoiseControlMode
import dev.sonypods.protocol.NoiseAdaptiveSensitivity
import dev.sonypods.protocol.SmartTalkingDetectionSensitivity
import dev.sonypods.protocol.SmartTalkingModeOutTime

/**
 * Control facade exposing strictly Sony-supported commands (no GAIA Gain/LED/Spatial/ENC/LHDC).
 */
object SonyControlBridge {
    @JvmStatic
    fun state(): SonyHeadphoneUiState = SonyEngineManager.state.value

    @JvmStatic
    fun setAncMode(uiMode: Int) = AncBridge.setAncMode(uiMode, "bridge")

    @JvmStatic
    fun setAmbientLevel(level: Int) = SonyEngineManager.setAmbientLevel(level.coerceIn(1, 20))

    @JvmStatic
    fun setAmbientVoiceMode(enabled: Boolean) = SonyEngineManager.setAmbientVoiceMode(enabled)

    @JvmStatic
    fun setWindNoiseReduction(enabled: Boolean) = SonyEngineManager.setWindNoiseReduction(enabled)

    @JvmStatic
    fun setSpeakToChatEnabled(enabled: Boolean) = SonyEngineManager.setSpeakToChatEnabled(enabled)

    @JvmStatic
    fun setSpeakToChatSensitivity(sensitivity: SmartTalkingDetectionSensitivity) =
        SonyEngineManager.setSpeakToChatSensitivity(sensitivity)

    @JvmStatic
    fun setSpeakToChatModeOutTime(modeOutTime: SmartTalkingModeOutTime) =
        SonyEngineManager.setSpeakToChatModeOutTime(modeOutTime)

    @JvmStatic
    fun setNoiseAdaptive(enabled: Boolean) = SonyEngineManager.setNoiseAdaptive(enabled)

    @JvmStatic
    fun setNoiseAdaptiveSensitivity(sensitivity: NoiseAdaptiveSensitivity) =
        SonyEngineManager.setNoiseAdaptiveSensitivity(sensitivity)

    @JvmStatic
    fun setUpscalingEnabled(enabled: Boolean) = SonyEngineManager.setUpscalingEnabled(enabled)

    @JvmStatic
    fun setConnectionQuality(mode: ConnectionQualityMode) = SonyEngineManager.setConnectionQuality(mode)

    @JvmStatic
    fun setLeAudioEnabled(enabled: Boolean) = SonyEngineManager.setLeAudioEnabled(enabled)

    @JvmStatic
    fun replyLeAudioAlert(positive: Boolean) = SonyEngineManager.replyLeAudioAlert(positive)

    @JvmStatic
    fun setEqPreset(preset: EqPresetId) = SonyEngineManager.setEqPreset(preset)

    @JvmStatic
    fun setClearBass(level: Int) = SonyEngineManager.setClearBass(level)

    @JvmStatic
    fun setCustomEqBand(index: Int, level: Int) = SonyEngineManager.setCustomEqBand(index, level)

    @JvmStatic
    fun resetCustomEqToFlat() = SonyEngineManager.resetCustomEqToFlat()

    @JvmStatic
    fun setMultipointEnabled(enabled: Boolean) = SonyEngineManager.setMultipointEnabled(enabled)

    @JvmStatic
    fun replyMultipointAlert(positive: Boolean) = SonyEngineManager.replyMultipointAlert(positive)

    @JvmStatic
    fun setMultipointPairingMode(enabled: Boolean) = SonyEngineManager.setMultipointPairingMode(enabled)

    @JvmStatic
    fun connectMultipointDevice(address: String) = SonyEngineManager.connectMultipointDevice(address)

    @JvmStatic
    fun disconnectMultipointDevice(address: String) = SonyEngineManager.disconnectMultipointDevice(address)

    @JvmStatic
    fun unpairMultipointDevice(address: String) = SonyEngineManager.unpairMultipointDevice(address)

    @JvmStatic
    fun setFixedSource(address: String) = SonyEngineManager.setFixedSource(address)

    @JvmStatic
    fun setSourceSwitchEnabled(enabled: Boolean) = SonyEngineManager.setSourceSwitchEnabled(enabled)

    @JvmStatic
    fun setMusicHandOverEnabled(enabled: Boolean) = SonyEngineManager.setMusicHandOverEnabled(enabled)

    @JvmStatic
    fun setGesturePreset(keyCode: Int, presetCode: Int) = SonyEngineManager.setGesturePreset(keyCode, presetCode)

    @JvmStatic
    fun setGestureFunction(keyCode: Int, actionCode: Int, functionCode: Int) =
        SonyEngineManager.setGestureFunction(keyCode, actionCode, functionCode)

    @JvmStatic
    fun setGestureAmbientModes(modes: Set<GestureNoiseControlMode>) =
        SonyEngineManager.setGestureAmbientModes(modes)

    @JvmStatic
    fun setQuickAccessFunction(actionIndex: Int, functionCode: Int) =
        SonyEngineManager.setQuickAccessFunction(actionIndex, functionCode)

    @JvmStatic
    fun powerOff() = SonyEngineManager.powerOff()

    @JvmStatic
    fun startSafeListeningPoll() = SonyEngineManager.startSafeListeningPoll()

    @JvmStatic
    fun stopSafeListeningPoll() = SonyEngineManager.stopSafeListeningPoll()

    @JvmStatic
    fun playbackPrevious() = SonyEngineManager.playbackPrevious()

    @JvmStatic
    fun playbackPlayPause() = SonyEngineManager.playbackPlayPause()

    @JvmStatic
    fun playbackNext() = SonyEngineManager.playbackNext()

    @JvmStatic
    fun setPlaybackVolume(volume: Int) = SonyEngineManager.setPlaybackVolume(volume)

    @JvmStatic
    fun sendRawDebugHex(hex: String) = SonyEngineManager.sendRawDebugHex(hex)
}
