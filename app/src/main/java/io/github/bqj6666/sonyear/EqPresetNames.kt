package io.github.bqj6666.sonyear

import android.content.Context
import dev.sonypods.protocol.EqPresetId

/**
 * Localized Sony EQ preset display names.
 */
object EqPresetNames {
    @JvmStatic
    fun label(ctx: Context?, preset: EqPresetId?): String = when (preset) {
        EqPresetId.OFF -> Lang.t(ctx, "关闭", "關閉", "Off")
        EqPresetId.ROCK -> Lang.t(ctx, "摇滚", "搖滾", "Rock")
        EqPresetId.POP -> Lang.t(ctx, "流行", "流行", "Pop")
        EqPresetId.JAZZ -> Lang.t(ctx, "爵士", "爵士", "Jazz")
        EqPresetId.DANCE -> Lang.t(ctx, "舞曲", "舞曲", "Dance")
        EqPresetId.EDM -> "EDM"
        EqPresetId.R_AND_B_HIP_HOP -> "R&B / Hip-Hop"
        EqPresetId.ACOUSTIC -> Lang.t(ctx, "原声", "原聲", "Acoustic")
        EqPresetId.BRIGHT -> Lang.t(ctx, "明亮", "明亮", "Bright")
        EqPresetId.EXCITED -> Lang.t(ctx, "激昂", "激昂", "Excited")
        EqPresetId.MELLOW -> Lang.t(ctx, "柔和", "柔和", "Mellow")
        EqPresetId.RELAXED -> Lang.t(ctx, "轻松", "輕鬆", "Relaxed")
        EqPresetId.VOCAL -> Lang.t(ctx, "人声", "人聲", "Vocal")
        EqPresetId.TREBLE -> Lang.t(ctx, "高音增强", "高音增強", "Treble Boost")
        EqPresetId.BASS -> Lang.t(ctx, "低音增强", "低音增強", "Bass Boost")
        EqPresetId.SPEECH -> Lang.t(ctx, "语音", "語音", "Speech")
        EqPresetId.GAMING_EQ -> Lang.t(ctx, "游戏", "遊戲", "Gaming")
        EqPresetId.FPS_1 -> "FPS 1"
        EqPresetId.FPS_2 -> "FPS 2"
        EqPresetId.FPS_3 -> "FPS 3"
        EqPresetId.HEAVY -> Lang.t(ctx, "重低音", "重低音", "Heavy")
        EqPresetId.CLEAR -> Lang.t(ctx, "清晰", "清晰", "Clear")
        EqPresetId.HARD -> Lang.t(ctx, "硬朗", "硬朗", "Hard")
        EqPresetId.SOFT -> Lang.t(ctx, "柔顺", "柔順", "Soft")
        EqPresetId.FLAT -> Lang.t(ctx, "平坦", "平坦", "Flat")
        EqPresetId.LIVE_SOUND -> "Live Sound"
        EqPresetId.ULT -> "ULT"
        EqPresetId.ULT_1 -> "ULT 1"
        EqPresetId.ULT_2 -> "ULT 2"
        EqPresetId.CUSTOM -> Lang.t(ctx, "自定义", "自訂", "Custom")
        EqPresetId.USER_SETTING1 -> Lang.t(ctx, "自定义 1", "自訂 1", "Custom 1")
        EqPresetId.USER_SETTING2 -> Lang.t(ctx, "自定义 2", "自訂 2", "Custom 2")
        EqPresetId.USER_SETTING3 -> Lang.t(ctx, "自定义 3", "自訂 3", "Custom 3")
        EqPresetId.USER_SETTING4 -> Lang.t(ctx, "自定义 4", "自訂 4", "Custom 4")
        EqPresetId.USER_SETTING5 -> Lang.t(ctx, "自定义 5", "自訂 5", "Custom 5")
        EqPresetId.UNSPECIFIED, null -> Lang.t(ctx, "未知", "未知", "Unknown")
    }
}
