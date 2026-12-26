package io.github.bqj6666.sonyear

/**
 * Pure metadata/battery/summary synthesis for framework `BluetoothDevice.getMetadata(int)`,
 * `BluetoothDevice.getBatteryLevel()`, and Settings `AdvancedBluetoothDetailsHeaderController`.
 *
 * Hooking the boot-classpath `BluetoothDevice.getMetadata(int)` API makes SystemUI Volume Panel
 * ANC, Settings DeviceSettings AIDL discovery, and real headset icons immune to R8 renaming of
 * `SettingsLib`'s `BluetoothUtils` inside Pixel `SystemUIGoogle`.
 */
internal object BluetoothMetadataBridge {
    const val METADATA_MAIN_ICON = 5
    const val METADATA_IS_UNTETHERED_HEADSET = 6
    const val METADATA_UNTETHERED_LEFT_ICON = 7
    const val METADATA_UNTETHERED_RIGHT_ICON = 8
    const val METADATA_UNTETHERED_CASE_ICON = 9
    const val METADATA_UNTETHERED_LEFT_BATTERY = 10
    const val METADATA_UNTETHERED_RIGHT_BATTERY = 11
    const val METADATA_UNTETHERED_CASE_BATTERY = 12
    const val METADATA_UNTETHERED_LEFT_CHARGING = 13
    const val METADATA_UNTETHERED_RIGHT_CHARGING = 14
    const val METADATA_UNTETHERED_CASE_CHARGING = 15
    const val METADATA_DEVICE_TYPE = 17
    const val METADATA_MAIN_BATTERY = 18
    const val METADATA_FAST_PAIR_CUSTOMIZED_FIELDS = 25

    const val DEVICE_TYPE_DEFAULT = "Default"
    const val DEVICE_TYPE_UNTETHERED_HEADSET = "Untethered Headset"
    const val PREF_UNTETHERED_HEADER = "feat_detail_untethered_header"
    const val KEY_HEARABLE_CONTROL_SLICE = "HEARABLE_CONTROL_SLICE_WITH_WIDTH"
    const val METADATA_MAX_LENGTH = 2048

    private val RELEVANT_KEYS = setOf(
        METADATA_MAIN_ICON,
        METADATA_IS_UNTETHERED_HEADSET,
        METADATA_UNTETHERED_LEFT_ICON,
        METADATA_UNTETHERED_RIGHT_ICON,
        METADATA_UNTETHERED_CASE_ICON,
        METADATA_UNTETHERED_LEFT_BATTERY,
        METADATA_UNTETHERED_RIGHT_BATTERY,
        METADATA_UNTETHERED_CASE_BATTERY,
        METADATA_UNTETHERED_LEFT_CHARGING,
        METADATA_UNTETHERED_RIGHT_CHARGING,
        METADATA_UNTETHERED_CASE_CHARGING,
        METADATA_DEVICE_TYPE,
        METADATA_MAIN_BATTERY,
        METADATA_FAST_PAIR_CUSTOMIZED_FIELDS,
    )

    fun isRelevantMetadataKey(key: Int): Boolean = key in RELEVANT_KEYS

    data class DeviceMetaSnapshot(
        val connected: Boolean = false,
        val ready: Boolean = false,
        val connectedAddress: String? = null,
        val officialEnabled: Boolean = true,
        val selfDrawPanel: Boolean = true,
        val untetheredHeader: Boolean = false,
        val hasIcon: Boolean = false,
        val iconVer: Int = 0,
        val formFactor: String = BatteryStore.FORM_UNKNOWN,
        val battSingle: Int = -1,
        val battLeft: Int = -1,
        val battRight: Int = -1,
        val battCase: Int = -1,
        val battSystem: Int = -1,
    ) {
        val hasTws: Boolean
            get() = battLeft in 0..100 || battRight in 0..100 || battCase in 0..100

        val isTwsHeadset: Boolean
            get() = formFactor == BatteryStore.FORM_TRUE_WIRELESS || hasTws

        val useUntetheredHeader: Boolean
            get() = untetheredHeader && isTwsHeadset
    }

    fun overallBattery(snapshot: DeviceMetaSnapshot): Int {
        if (snapshot.battSingle in 0..100) return snapshot.battSingle
        val validBuds = listOf(snapshot.battLeft, snapshot.battRight).filter { it in 0..100 }
        if (validBuds.isNotEmpty()) return validBuds.min()
        if (snapshot.battCase in 0..100) return snapshot.battCase
        if (snapshot.battSystem in 0..100) return snapshot.battSystem
        return -1
    }

    fun matchesConnected(address: String?, snapshot: DeviceMetaSnapshot): Boolean {
        if (!snapshot.connected) return false
        val target = address?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val conn = snapshot.connectedAddress?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return target.equals(conn, ignoreCase = true)
    }

    fun upsertXmlTag(raw: String, tag: String, value: String): String {
        val replacement = "<$tag>$value</$tag>"
        val regex = Regex("<${Regex.escape(tag)}>.*?</${Regex.escape(tag)}>", setOf(RegexOption.DOT_MATCHES_ALL))
        return if (regex.containsMatchIn(raw)) {
            regex.replace(raw, Regex.escapeReplacement(replacement))
        } else {
            raw + replacement
        }
    }

    fun extractXmlTag(raw: String, tag: String): String? {
        val regex = Regex("<${Regex.escape(tag)}>(.*?)</${Regex.escape(tag)}>", setOf(RegexOption.DOT_MATCHES_ALL))
        return regex.find(raw)?.groupValues?.getOrNull(1)
    }

    fun removeXmlTag(raw: String, tag: String): String {
        val regex = Regex("<${Regex.escape(tag)}>.*?</${Regex.escape(tag)}>", setOf(RegexOption.DOT_MATCHES_ALL))
        return regex.replace(raw, "")
    }

    fun hasXmlTag(raw: String, tag: String): Boolean {
        val regex = Regex("<${Regex.escape(tag)}>.*?</${Regex.escape(tag)}>", setOf(RegexOption.DOT_MATCHES_ALL))
        return regex.containsMatchIn(raw)
    }

    /**
     * Builds updated METADATA_FAST_PAIR_CUSTOMIZED_FIELDS bytes to persist via
     * BluetoothDevice.setMetadata(25, bytes), or null when no write should happen.
     */
    fun buildPersistedFastPairFields(
        original: ByteArray?,
        address: String?,
        officialEnabled: Boolean,
    ): ByteArray? {
        val raw = original?.toString(Charsets.UTF_8).orEmpty()
        val updated = if (officialEnabled) {
            var merged = raw
            merged = upsertXmlTag(merged, DeviceSettingsCore.KEY_META_PACKAGE, HookIpc.APP)
            merged = upsertXmlTag(
                merged,
                DeviceSettingsCore.KEY_META_CLASS,
                DeviceSettingsConfigService::class.java.name,
            )
            merged = upsertXmlTag(
                merged,
                DeviceSettingsCore.KEY_META_ACTION,
                DeviceSettingsCore.ACTION_DEVICE_SETTINGS_CONFIG,
            )
            if (!address.isNullOrBlank() && !hasXmlTag(merged, KEY_HEARABLE_CONTROL_SLICE)) {
                val encodedAddr = java.net.URLEncoder.encode(address, "UTF-8")
                val sliceUri = "content://${HearableSliceProvider.AUTHORITY}/hearable?address=$encodedAddr&name=&view_width="
                merged = upsertXmlTag(merged, KEY_HEARABLE_CONTROL_SLICE, sliceUri)
            }
            merged
        } else {
            if (extractXmlTag(raw, DeviceSettingsCore.KEY_META_PACKAGE) != HookIpc.APP) {
                return null
            }
            var cleaned = removeXmlTag(raw, DeviceSettingsCore.KEY_META_PACKAGE)
            cleaned = removeXmlTag(cleaned, DeviceSettingsCore.KEY_META_CLASS)
            cleaned = removeXmlTag(cleaned, DeviceSettingsCore.KEY_META_ACTION)
            val sliceVal = extractXmlTag(cleaned, KEY_HEARABLE_CONTROL_SLICE)
            if (sliceVal != null && sliceVal.startsWith("content://${HearableSliceProvider.AUTHORITY}/")) {
                cleaned = removeXmlTag(cleaned, KEY_HEARABLE_CONTROL_SLICE)
            }
            cleaned
        }
        val bytes = updated.toByteArray(Charsets.UTF_8)
        if (bytes.size > METADATA_MAX_LENGTH) return null
        if (original != null && bytes.contentEquals(original)) return null
        return bytes
    }

    /**
     * Computes replacement metadata bytes for a Sony Bluetooth device, or null to keep [original].
     */
    fun resolveMetadata(
        key: Int,
        original: ByteArray?,
        address: String?,
        snapshot: DeviceMetaSnapshot,
        isSystemUi: Boolean,
    ): ByteArray? = when (key) {
        METADATA_FAST_PAIR_CUSTOMIZED_FIELDS -> {
            if (!snapshot.officialEnabled || (!isSystemUi && snapshot.selfDrawPanel)) {
                null
            } else {
                var merged = original?.toString(Charsets.UTF_8).orEmpty()
                merged = upsertXmlTag(merged, DeviceSettingsCore.KEY_META_PACKAGE, HookIpc.APP)
                merged = upsertXmlTag(
                    merged,
                    DeviceSettingsCore.KEY_META_CLASS,
                    DeviceSettingsConfigService::class.java.name,
                )
                merged = upsertXmlTag(
                    merged,
                    DeviceSettingsCore.KEY_META_ACTION,
                    DeviceSettingsCore.ACTION_DEVICE_SETTINGS_CONFIG,
                )
                if (isSystemUi && !address.isNullOrBlank() && !hasXmlTag(merged, KEY_HEARABLE_CONTROL_SLICE)) {
                    val encodedAddr = java.net.URLEncoder.encode(address, "UTF-8")
                    val sliceUri = "content://${HearableSliceProvider.AUTHORITY}/hearable?address=$encodedAddr&name=&view_width="
                    merged = upsertXmlTag(merged, KEY_HEARABLE_CONTROL_SLICE, sliceUri)
                }
                merged.toByteArray(Charsets.UTF_8)
            }
        }
        METADATA_MAIN_ICON -> {
            if ((original == null || original.isEmpty()) && snapshot.hasIcon) {
                "${IconStore.URI}?v=${snapshot.iconVer}".toByteArray(Charsets.UTF_8)
            } else {
                null
            }
        }
        METADATA_IS_UNTETHERED_HEADSET -> when {
            snapshot.useUntetheredHeader -> "true".toByteArray(Charsets.UTF_8)
            !snapshot.untetheredHeader &&
                original?.toString(Charsets.UTF_8).equals("true", ignoreCase = true) ->
                "false".toByteArray(Charsets.UTF_8)
            else -> null
        }
        METADATA_DEVICE_TYPE -> when {
            snapshot.useUntetheredHeader -> DEVICE_TYPE_UNTETHERED_HEADSET.toByteArray(Charsets.UTF_8)
            (original == null || original.isEmpty()) && snapshot.hasIcon ->
                DEVICE_TYPE_DEFAULT.toByteArray(Charsets.UTF_8)
            !snapshot.untetheredHeader &&
                original?.toString(Charsets.UTF_8).equals(DEVICE_TYPE_UNTETHERED_HEADSET, ignoreCase = true) ->
                DEVICE_TYPE_DEFAULT.toByteArray(Charsets.UTF_8)
            else -> null
        }
        METADATA_UNTETHERED_LEFT_ICON -> {
            if (snapshot.useUntetheredHeader && (original == null || original.isEmpty())) {
                "${IconStore.LEFT_URI}?v=${snapshot.iconVer}".toByteArray(Charsets.UTF_8)
            } else {
                null
            }
        }
        METADATA_UNTETHERED_RIGHT_ICON -> {
            if (snapshot.useUntetheredHeader && (original == null || original.isEmpty())) {
                "${IconStore.RIGHT_URI}?v=${snapshot.iconVer}".toByteArray(Charsets.UTF_8)
            } else {
                null
            }
        }
        METADATA_UNTETHERED_CASE_ICON -> {
            if (snapshot.useUntetheredHeader && (original == null || original.isEmpty())) {
                "${IconStore.CASE_URI}?v=${snapshot.iconVer}".toByteArray(Charsets.UTF_8)
            } else {
                null
            }
        }
        METADATA_UNTETHERED_LEFT_BATTERY -> resolveUntetheredBattery(snapshot.battLeft, address, snapshot)
        METADATA_UNTETHERED_RIGHT_BATTERY -> resolveUntetheredBattery(snapshot.battRight, address, snapshot)
        METADATA_UNTETHERED_CASE_BATTERY -> resolveUntetheredBattery(snapshot.battCase, address, snapshot)
        METADATA_UNTETHERED_LEFT_CHARGING,
        METADATA_UNTETHERED_RIGHT_CHARGING,
        METADATA_UNTETHERED_CASE_CHARGING -> {
            if (snapshot.useUntetheredHeader && matchesConnected(address, snapshot) &&
                (original == null || original.isEmpty())
            ) {
                "false".toByteArray(Charsets.UTF_8)
            } else {
                null
            }
        }
        METADATA_MAIN_BATTERY -> {
            if ((original == null || original.isEmpty()) && matchesConnected(address, snapshot)) {
                val overall = overallBattery(snapshot)
                if (overall in 0..100) overall.toString().toByteArray(Charsets.UTF_8) else null
            } else {
                null
            }
        }
        else -> null
    }

    private fun resolveUntetheredBattery(
        level: Int,
        address: String?,
        snapshot: DeviceMetaSnapshot,
    ): ByteArray? {
        if (!snapshot.useUntetheredHeader || !matchesConnected(address, snapshot)) return null
        return when {
            level in 0..100 -> level.toString().toByteArray(Charsets.UTF_8)
            snapshot.hasTws -> "-1".toByteArray(Charsets.UTF_8)
            else -> null
        }
    }

    /**
     * Computes replacement value for `BluetoothDevice.getBatteryLevel()`, or null to keep [original].
     */
    fun resolveBatteryLevel(
        original: Int,
        address: String?,
        snapshot: DeviceMetaSnapshot,
    ): Int? {
        if (!matchesConnected(address, snapshot)) return null
        val overall = overallBattery(snapshot)
        return if (overall in 0..100 && overall != original) overall else null
    }

    private val TWS_BREAKDOWN_SUFFIX =
        Regex("""(?:\s*·\s*)?(?:(?:左|右|盒|L|R|C)\s+\d+%(?:\s*·\s*(?:左|右|盒|L|R|C)\s+\d+%)*)$""")

    fun headerRefreshSignature(snapshot: DeviceMetaSnapshot): String =
        "${snapshot.connected}|${snapshot.hasIcon}|${snapshot.iconVer}|" +
            "${snapshot.battSingle}|${snapshot.battLeft}|${snapshot.battRight}|" +
            "${snapshot.battCase}|${snapshot.battSystem}|${snapshot.useUntetheredHeader}"

    /**
     * Appends or replaces localized L/R/Case breakdown on Settings' header summary cleanly.
     */
    fun formatTwsHeaderSummary(
        existingSummary: String?,
        snapshot: DeviceMetaSnapshot,
        zh: Boolean,
        tw: Boolean,
    ): String? {
        if (!snapshot.hasTws) return null
        val lLabel = if (zh) "左" else "L"
        val rLabel = if (zh) "右" else "R"
        val cLabel = if (zh) "盒" else "C"
        val parts = ArrayList<String>(3)
        if (snapshot.battLeft in 0..100) parts.add("$lLabel ${snapshot.battLeft}%")
        if (snapshot.battRight in 0..100) parts.add("$rLabel ${snapshot.battRight}%")
        if (snapshot.battCase in 0..100) parts.add("$cLabel ${snapshot.battCase}%")
        if (parts.isEmpty()) return null
        val breakdown = parts.joinToString(" · ")
        val cur = existingSummary?.trim().orEmpty()
        val base = cur.replace(TWS_BREAKDOWN_SUFFIX, "").trim().trimEnd('·').trim()
        val result = if (base.isEmpty()) breakdown else "$base · $breakdown"
        return if (result == cur) null else result
    }
}
