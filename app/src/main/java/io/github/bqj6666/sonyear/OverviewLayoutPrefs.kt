package io.github.bqj6666.sonyear

import android.content.Context

/**
 * SonyEar overview card order & visibility persistence.
 */
object OverviewLayoutPrefs {
    const val PREF_ORDER = "overview_card_order"
    const val PREF_HIDDEN = "overview_card_hidden"

    const val CARD_STATUS_PANEL = "status_panel"
    const val CARD_DEVICE_INFO = "device_info"
    const val CARD_ANC_CONTROL = "anc_control"
    const val CARD_SOUND_AUDIO = "sound_audio"
    const val CARD_MULTIPOINT = "multipoint"
    const val CARD_TOUCH_GESTURE = "touch_gesture"
    const val CARD_EXTRA_FEATURES = "extra_features"

    @JvmField
    val DEFAULT_ORDER: List<String> = listOf(
        CARD_STATUS_PANEL,
        CARD_DEVICE_INFO,
        CARD_ANC_CONTROL,
        CARD_SOUND_AUDIO,
        CARD_MULTIPOINT,
        CARD_TOUCH_GESTURE,
        CARD_EXTRA_FEATURES,
    )

    private val VALID_IDS: Set<String> = DEFAULT_ORDER.toSet()

    @JvmStatic
    fun normalizeOrder(raw: String?): List<String> {
        val result = ArrayList<String>(DEFAULT_ORDER.size)
        if (!raw.isNullOrBlank()) {
            for (token in raw.split(',')) {
                val id = token.trim()
                if (id in VALID_IDS && id !in result) result.add(id)
            }
        }
        for (id in DEFAULT_ORDER) {
            if (id !in result) result.add(id)
        }
        return result
    }

    @JvmStatic
    fun parseHidden(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        val result = LinkedHashSet<String>()
        for (token in raw.split(',')) {
            val id = token.trim()
            if (id in VALID_IDS) result.add(id)
        }
        return result
    }

    @JvmStatic
    fun serializeOrder(order: List<String>): String =
        normalizeOrder(order.joinToString(",")).joinToString(",")

    @JvmStatic
    fun serializeHidden(hidden: Set<String>): String =
        hidden.filter { it in VALID_IDS }.distinct().joinToString(",")

    @JvmStatic
    fun moveItem(order: List<String>, fromIndex: Int, toIndex: Int): List<String> {
        val list = normalizeOrder(order.joinToString(",")).toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return list
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        return list
    }

    @JvmStatic
    fun layoutSignature(order: List<String>, hidden: Set<String>): String =
        serializeOrder(order) + "|" +
            serializeHidden(hidden).split(',').filter { it.isNotEmpty() }.sorted().joinToString(",")

    @JvmStatic
    fun loadOrder(ctx: Context): List<String> =
        normalizeOrder(ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).getString(PREF_ORDER, null))

    @JvmStatic
    fun saveOrder(ctx: Context, order: List<String>) {
        ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .edit().putString(PREF_ORDER, serializeOrder(order)).commit()
    }

    @JvmStatic
    fun loadHidden(ctx: Context): Set<String> =
        parseHidden(ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).getString(PREF_HIDDEN, null))

    @JvmStatic
    fun saveHidden(ctx: Context, hidden: Set<String>) {
        ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .edit().putString(PREF_HIDDEN, serializeHidden(hidden)).commit()
    }

    @JvmStatic
    fun reset(ctx: Context) {
        ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .edit().remove(PREF_ORDER).remove(PREF_HIDDEN).commit()
    }

    @JvmStatic
    fun titleFor(ctx: Context?, id: String): String = when (id) {
        CARD_STATUS_PANEL -> Lang.t(ctx, "连接状态与电量", "連線狀態與電量", "Status & Battery")
        CARD_DEVICE_INFO -> Lang.t(ctx, "设备信息", "裝置資訊", "Device Info")
        CARD_ANC_CONTROL -> Lang.t(ctx, "降噪与环境声", "降噪與環境聲", "Noise Control & Ambient")
        CARD_SOUND_AUDIO -> Lang.t(ctx, "音质与连接", "音質與連線", "Sound & Connection")
        CARD_MULTIPOINT -> Lang.t(ctx, "双设备管理", "雙裝置管理", "Multipoint")
        CARD_TOUCH_GESTURE -> Lang.t(ctx, "手势与快捷操作", "手勢與快捷操作", "Gestures & Quick Access")
        CARD_EXTRA_FEATURES -> Lang.t(ctx, "更多功能", "更多功能", "More Controls")
        else -> id
    }
}
