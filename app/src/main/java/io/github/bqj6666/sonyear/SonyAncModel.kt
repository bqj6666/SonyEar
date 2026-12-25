package io.github.bqj6666.sonyear

import android.content.Context
import dev.sonypods.protocol.NoiseControlMode

/**
 * Fixed 3-mode Sony noise-control contract shared by the App UI, Notification,
 * QS Tile, Bluetooth Details Panel, Hearable Slice, and Fast Pair popup.
 *
 * UI/GFPS index order matches Google Hearable Controls:
 *  - 0: Off
 *  - 1: Noise Cancelling (ANC)
 *  - 2: Ambient Sound
 */
object SonyAncModel {
    const val UI_MODE_OFF = 0
    const val UI_MODE_ANC = 1
    const val UI_MODE_AMBIENT = 2

    @JvmField
    val SUPPORTED_MODES: IntArray = intArrayOf(UI_MODE_OFF, UI_MODE_ANC, UI_MODE_AMBIENT)

    @JvmStatic
    fun toUiMode(mode: NoiseControlMode?): Int = when (mode) {
        NoiseControlMode.OFF -> UI_MODE_OFF
        NoiseControlMode.NOISE_CANCELLING -> UI_MODE_ANC
        NoiseControlMode.AMBIENT_SOUND -> UI_MODE_AMBIENT
        null -> -1
    }

    @JvmStatic
    fun toSonyMode(uiMode: Int): NoiseControlMode? = when (uiMode) {
        UI_MODE_OFF -> NoiseControlMode.OFF
        UI_MODE_ANC -> NoiseControlMode.NOISE_CANCELLING
        UI_MODE_AMBIENT -> NoiseControlMode.AMBIENT_SOUND
        else -> null
    }

    @JvmStatic
    fun isValidMode(uiMode: Int): Boolean = uiMode in UI_MODE_OFF..UI_MODE_AMBIENT

    @JvmStatic
    fun nextCycleMode(current: Int): Int = when (current) {
        UI_MODE_OFF -> UI_MODE_ANC
        UI_MODE_ANC -> UI_MODE_AMBIENT
        UI_MODE_AMBIENT -> UI_MODE_OFF
        else -> UI_MODE_ANC
    }

    @JvmStatic
    fun modeNames(context: Context? = null): Array<String> = arrayOf(
        Lang.t(context, "关闭", "關閉", "Off"),
        Lang.t(context, "降噪", "降噪", "ANC"),
        Lang.t(context, "环境声", "環境聲", "Ambient"),
    )

    @JvmStatic
    fun modeLabel(uiMode: Int, context: Context? = null): String =
        modeNames(context).getOrElse(uiMode) { Lang.t(context, "未知", "未知", "Unknown") }

    @JvmStatic
    fun modeIconRes(uiMode: Int): Int = when (uiMode) {
        UI_MODE_OFF -> R.drawable.ic_anc_off
        UI_MODE_ANC -> R.drawable.ic_anc_on
        UI_MODE_AMBIENT -> R.drawable.ic_anc_passthrough
        else -> R.drawable.ic_anc_off
    }
}
