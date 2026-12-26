package io.github.bqj6666.sonyear

import android.content.Context

/**
 * Maps Sony Tandem V2 `WEARING_STATUS_DETECTOR` (`0x06`) earbud-tip fit test values
 * into localized display labels. `NOT_STARTED` / `OUT_OF_RANGE` / blank return null
 * so the row stays hidden until a test has actually run.
 */
internal object WearingStatusFormatter {

    fun format(ctx: Context?, status: String?, result: String?): String? {
        val kind = if (ctx != null) Lang.resolveKind(ctx) else Lang.resolveKind(Lang.MODE_AUTO)
        val zh = kind != Lang.Kind.EN
        val tw = kind == Lang.Kind.ZH_TW
        return format(status, result, zh, tw)
    }

    fun format(status: String?, result: String?, zh: Boolean, tw: Boolean): String? {
        val s = status?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        val r = result?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        fun t(sc: String, tc: String, en: String): String = when {
            tw -> tc
            zh -> sc
            else -> en
        }
        return when (s) {
            "STARTED" -> t("检测中", "檢測中", "Checking")
            "COMPLETED_SUCCESSFULLY" -> when (r) {
                "GOOD" -> t("贴合良好", "貼合良好", "Good seal")
                "POOR" -> t("贴合欠佳", "貼合欠佳", "Adjust fit")
                else -> t("已完成", "已完成", "Completed")
            }
            "COMPLETED_UNSUCCESSFULLY" -> t("检测未通过", "檢測未通過", "Check failed")
            else -> null
        }
    }
}
