package io.github.bqj6666.sonyear

import com.android.settingslib.bluetooth.devicesettings.DeviceSettingId
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingItem
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingsConfig
import dev.sonypods.protocol.ConnectionQualityMode

/**
 * Pure mapping and configuration logic shared between the Xposed metadata hook
 * and the exported AOSP DeviceSettings AIDL services (Settings & SystemUI).
 */
internal object DeviceSettingsCore {
    const val ACTION_DEVICE_SETTINGS_CONFIG = "io.github.bqj6666.sonyear.action.DEVICE_SETTINGS_CONFIG"
    const val ACTION_DEVICE_SETTINGS_PROVIDER = "io.github.bqj6666.sonyear.action.DEVICE_SETTINGS_PROVIDER"

    const val KEY_META_PACKAGE = "DEVICE_SETTINGS_CONFIG_PACKAGE_NAME"
    const val KEY_META_CLASS = "DEVICE_SETTINGS_CONFIG_CLASS"
    const val KEY_META_ACTION = "DEVICE_SETTINGS_CONFIG_ACTION"

    const val PREF_KEY_NATIVE_ANC = "DEVICE_SETTING_1001"
    const val PREF_KEY_NATIVE_ANC_WRAPPER = "DEVICE_SETTING_CHAINED_WRAPPER_1001"

    const val SETTING_ID_SONY_PANEL = 10000
    const val SETTING_ID_SONY_WIND = 10001
    const val SETTING_ID_SONY_DSEE = 10002
    const val SETTING_ID_SONY_OPEN_APP = 10003
    const val SETTING_ID_SONY_CONN_QUALITY = 10004
    const val SETTING_ID_SONY_AMBIENT_VOICE = 10005

    const val PREF_KEY_SONY_GROUP = "GENERATED_CATEGORY_$SETTING_ID_SONY_PANEL"
    const val PREF_KEY_NATIVE_OPEN_APP = "DEVICE_SETTING_$SETTING_ID_SONY_OPEN_APP"
    const val PREF_KEY_NATIVE_OPEN_APP_WRAPPER = "DEVICE_SETTING_CHAINED_WRAPPER_$SETTING_ID_SONY_OPEN_APP"

    fun dseeTitle(dseeGen: String?): String = when (dseeGen) {
        "DSEE_HX" -> "DSEE HX"
        "DSEE_HX_AI" -> "DSEE Extreme"
        "DSEE_ULTIMATE" -> "DSEE Ultimate"
        else -> "DSEE"
    }

    fun nextConnectionQualityMode(currentModeName: String?): ConnectionQualityMode =
        if (currentModeName == ConnectionQualityMode.SOUND_QUALITY_PRIOR.name) {
            ConnectionQualityMode.CONNECTION_QUALITY_PRIOR
        } else {
            ConnectionQualityMode.SOUND_QUALITY_PRIOR
        }

    data class AncSnapshot(
        val connected: Boolean,
        val ready: Boolean,
        val ancSupported: Boolean,
        val ancMode: Int,
    )

    data class AncToggleModel(
        val stateIndex: Int,
        val isActive: Boolean,
        val isAllowedChangingState: Boolean,
    )

    fun isConfigMetadataKey(fieldKey: String?): Boolean =
        fieldKey == KEY_META_PACKAGE || fieldKey == KEY_META_CLASS || fieldKey == KEY_META_ACTION

    fun resolveMetadataField(
        fieldKey: String,
        isSony: Boolean,
        officialEnabled: Boolean,
        selfDrawPanel: Boolean,
        isSystemUi: Boolean,
    ): String? {
        if (!isSony || !officialEnabled) return null
        if (!isSystemUi && selfDrawPanel) return null
        return when (fieldKey) {
            KEY_META_PACKAGE -> HookIpc.APP
            KEY_META_CLASS -> DeviceSettingsConfigService::class.java.name
            KEY_META_ACTION -> ACTION_DEVICE_SETTINGS_CONFIG
            else -> null
        }
    }

    /**
     * Settings respects the user's self-draw panel preference even when Bluetooth metadata(25)
     * is persisted on the device, while SystemUI Volume Panel still receives native ANC.
     */
    fun shouldServeConfig(
        officialEnabled: Boolean,
        selfDrawPanel: Boolean,
        isSettingsCaller: Boolean,
    ): Boolean {
        if (!officialEnabled) return false
        if (isSettingsCaller && selfDrawPanel) return false
        return true
    }

    /**
     * Matches requested Bluetooth address against the active Tandem connection,
     * with a name fallback for dual-mode Classic/LE Audio address aliases.
     */
    fun matchesDeviceAddress(
        requestedAddr: String?,
        connectedAddr: String?,
        requestedName: String? = null,
        connectedName: String? = null,
    ): Boolean {
        if (connectedAddr.isNullOrBlank()) return false
        if (requestedAddr.isNullOrBlank()) return true
        if (requestedAddr.trim().equals(connectedAddr.trim(), ignoreCase = true)) return true
        if (!requestedName.isNullOrBlank() && !connectedName.isNullOrBlank() &&
            requestedName.trim().equals(connectedName.trim(), ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    fun buildConfig(
        appPackage: String,
        providerClassName: String,
    ): DeviceSettingsConfig {
        fun builtin(settingId: Int, preferenceKey: String, groupIndex: Int? = null) = DeviceSettingItem(
            settingId = settingId,
            preferenceKey = preferenceKey,
            groupIndex = groupIndex,
        )
        // All provider items MUST keep isOptional=false because AOSP DeviceSettingServiceConnection
        // keys its services map by EndPoint(package, class, action, isOptional) while deduplicating
        // optional duplicates of a non-optional service.
        fun providerItem(settingId: Int, groupIndex: Int? = null) = DeviceSettingItem(
            settingId = settingId,
            packageName = appPackage,
            className = providerClassName,
            intentAction = ACTION_DEVICE_SETTINGS_PROVIDER,
            preferenceKey = null,
            highlighted = false,
            groupIndex = groupIndex,
            isOptional = false,
        )

        // Pass settingGroups = null so AOSP creates untitled UntitledPreferenceCategory groups
        // directly from groupIndex without shipping custom DeviceSettingGroup Parcelables in extras.
        val mainItems = listOf(
            builtin(DeviceSettingId.DEVICE_SETTING_ID_HEADER, "bluetooth_details_banner"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_GENERAL_BLUETOOTH_DEVICE_HEADER, "general_bluetooth_device_header"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_ADVANCED_HEADER, "advanced_bluetooth_device_header"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_LE_AUDIO_HEADER, "le_audio_bluetooth_device_header"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_HEARING_AID_PAIR_OTHER_BUTTON, "hearing_aid_pair_other_button"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_HEARING_AID_SPACE_LAYOUT, "hearing_aid_space_layout"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_ACTION_BUTTONS, "action_buttons"),
            providerItem(DeviceSettingId.DEVICE_SETTING_ID_ANC, groupIndex = null),
            // Group 0: Sony Expressive card group (GENERATED_CATEGORY_10000), zero PreferenceCategory children.
            builtin(SETTING_ID_SONY_PANEL, DeviceDetailsPanel.KEY, groupIndex = 0),
            providerItem(SETTING_ID_SONY_AMBIENT_VOICE, groupIndex = 0),
            providerItem(SETTING_ID_SONY_WIND, groupIndex = 0),
            providerItem(SETTING_ID_SONY_DSEE, groupIndex = 0),
            providerItem(SETTING_ID_SONY_CONN_QUALITY, groupIndex = 0),
            providerItem(SETTING_ID_SONY_OPEN_APP, groupIndex = 0),
            // Ungrouped built-in PreferenceCategory containers (must never be nested in a generated category).
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_DEVICE_SLICE_CATEGORY, "bt_device_slice_category"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_DEVICE_COMPANION_APPS, "device_companion_apps"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_HEARING_DEVICE_GROUP, "hearing_device_group"),
            // Group 1: System Expressive settings (GENERATED_CATEGORY_7), ONLY ChainedPreferenceGroup and Preference.
            builtin(DeviceSettingId.DEVICE_SETTING_ID_DEVICE_STYLUS, "device_stylus", groupIndex = 1),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_UNKNOWN, "audio_sharing_control", groupIndex = 1),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_SPATIAL_AUDIO_GROUP, "spatial_audio_group", groupIndex = 1),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_PROFILES, "bluetooth_profiles", groupIndex = 1),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_AUDIO_DEVICE_TYPE_GROUP, "bluetooth_audio_device_type_group", groupIndex = 1),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_EXTRA_OPTIONS, "bt_extra_options", groupIndex = 1),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_DATA_SYNC_GROUP, "data_sync_group", groupIndex = 1),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_KEYBOARD_SETTINGS, "keyboard_settings", groupIndex = 1),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_GAME_CONTROLLER_SETTINGS, "game_controller_settings", groupIndex = 1),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_RELATED_TOOLS, "bluetooth_related_tools"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_DEVICE_DETAILS_FOOTER, "device_details_footer"),
        )
        return DeviceSettingsConfig(
            mainContentItems = mainItems,
            moreSettingsItems = emptyList(),
            moreSettingsHelpItem = null,
            settingGroups = null,
        )
    }

    /**
     * Determines whether the injected extension panel should be visible.
     * When state is unavailable under native delegation, keep it hidden to avoid flashing a blank card.
     */
    fun shouldShowPanel(
        featDetailPanel: Boolean,
        state: ControlPanel.State?,
        showAncRow: Boolean,
        hideNativeDelegatedRows: Boolean,
    ): Boolean {
        if (!featDetailPanel) return false
        if (state == null) return !hideNativeDelegatedRows
        return ControlPanel.hasVisibleContent(
            st = state,
            showAncRow = showAncRow,
            hideNativeDelegatedRows = hideNativeDelegatedRows,
        )
    }

    /**
     * Signature of only the fields rendered by [DeviceSettingsProviderService].
     * Unrelated battery/wearing ticks keep the same signature so Settings avoids IPC/UI thrashing.
     */
    fun providerStateSignature(
        connected: Boolean,
        ready: Boolean,
        ancSupported: Boolean,
        ancUiMode: Int,
        supportsAmbient: Boolean,
        ambientVoice: Boolean,
        windSupported: Boolean,
        windOn: Boolean,
        dseeSupported: Boolean,
        dseeGen: String,
        dseeOn: Boolean,
        cqSupported: Boolean,
        cqMode: String,
        cqEnabled: Boolean,
        cqSwitching: Boolean,
        isSonyTarget: Boolean,
        langTag: String,
    ): String = buildString(96) {
        append(if (connected) '1' else '0')
        append(if (ready) '1' else '0')
        append(if (ancSupported) '1' else '0')
        append('|').append(ancUiMode)
        append('|').append(if (supportsAmbient) '1' else '0')
        append(if (ambientVoice) '1' else '0')
        append(if (windSupported) '1' else '0')
        append(if (windOn) '1' else '0')
        append(if (dseeSupported) '1' else '0')
        append('|').append(dseeGen)
        append('|').append(if (dseeOn) '1' else '0')
        append(if (cqSupported) '1' else '0')
        append('|').append(cqMode)
        append('|').append(if (cqEnabled) '1' else '0')
        append(if (cqSwitching) '1' else '0')
        append(if (isSonyTarget) '1' else '0')
        append('|').append(langTag)
    }

    /**
     * Maps live Sony noise-control state into AOSP MultiTogglePreference fields.
     * Always yields a non-negative [AncToggleModel.stateIndex] to satisfy AOSP validation.
     */
    fun mapAncSnapshot(snapshot: AncSnapshot): AncToggleModel? {
        if (!snapshot.connected) return null
        if (snapshot.ready && !snapshot.ancSupported) return null
        if (!snapshot.ready) {
            return AncToggleModel(
                stateIndex = 0,
                isActive = false,
                isAllowedChangingState = false,
            )
        }
        val idx = SonyAncModel.SUPPORTED_MODES.indexOf(snapshot.ancMode)
        return AncToggleModel(
            stateIndex = if (idx >= 0) idx else 0,
            isActive = idx >= 0,
            isAllowedChangingState = true,
        )
    }

    fun mapSelectedIndexToUiMode(selectedIndex: Int): Int? =
        SonyAncModel.SUPPORTED_MODES.getOrNull(selectedIndex)

    fun isLeAudioEnabled(leaEnabledState: String?): Boolean =
        leaEnabledState?.contains("ENABLE", ignoreCase = true) == true

    fun connectionQualityConfirmMessage(
        modeLabel: String,
        leAudioEnabled: Boolean,
        kind: Lang.Kind,
    ): String = when (kind) {
        Lang.Kind.ZH_CN -> if (leAudioEnabled) {
            "切换到「$modeLabel」将会使耳机重启并短暂断开连接。\n\n检测到当前已开启 LE Audio (LC3) 模式，切换连接质量后将会自动关闭 LC3。\n\n确定要继续吗？"
        } else {
            "切换到「$modeLabel」将会使耳机重启并短暂断开连接。\n\n确定要继续吗？"
        }
        Lang.Kind.ZH_TW -> if (leAudioEnabled) {
            "切換至「$modeLabel」將會使耳機重新啟動並短暫斷開連線。\n\n偵測到目前已開啟 LE Audio (LC3) 模式，切換連線品質後將會自動關閉 LC3。\n\n確定要繼續嗎？"
        } else {
            "切換至「$modeLabel」將會使耳機重新啟動並短暫斷開連線。\n\n確定要繼續嗎？"
        }
        Lang.Kind.EN -> if (leAudioEnabled) {
            "Switching to \"$modeLabel\" will reboot your headset and temporarily disconnect it.\n\nLE Audio (LC3) is currently enabled and will be turned off automatically.\n\nContinue?"
        } else {
            "Switching to \"$modeLabel\" will reboot your headset and temporarily disconnect it.\n\nContinue?"
        }
    }

    fun connectionQualityConfirmMessage(
        ctx: android.content.Context,
        modeLabel: String,
        leAudioEnabled: Boolean,
    ): String = Lang.t(
        ctx,
        connectionQualityConfirmMessage(modeLabel, leAudioEnabled, Lang.Kind.ZH_CN),
        connectionQualityConfirmMessage(modeLabel, leAudioEnabled, Lang.Kind.ZH_TW),
        connectionQualityConfirmMessage(modeLabel, leAudioEnabled, Lang.Kind.EN),
    )

    data class GuardDecision(
        val accepted: Boolean,
        val reason: String,
    ) {
        companion object {
            fun accept(): GuardDecision = GuardDecision(true, "ok")
            fun reject(reason: String): GuardDecision = GuardDecision(false, reason)
        }
    }

    /**
     * Suppresses post-push bounce-backs, no-op echoes, initial-bind callbacks,
     * and rapid oscillation loops on `IDeviceSettingsProviderService.updateDeviceSettings`.
     */
    class UpdateGuard(
        private val registerSettleMs: Long = 350L,
        private val bounceWindowMs: Long = 500L,
        private val oscillationWindowMs: Long = 2_000L,
        private val oscillationThreshold: Int = 4,
        private val oscillationCooldownMs: Long = 2_500L,
    ) {
        private data class SwitchPushState(
            val prevChecked: Boolean?,
            val lastChecked: Boolean,
            val wasPresent: Boolean,
            val justInserted: Boolean,
            val lastPushMs: Long,
        )

        private var lastForceRegisterMs: Long = Long.MIN_VALUE
        private var prevAncMode: Int? = null
        private var lastAncMode: Int? = null
        private var lastAncPushMs: Long = Long.MIN_VALUE
        private val recentAncAcceptMs = ArrayDeque<Long>()
        private var ancCooldownUntilMs: Long = Long.MIN_VALUE
        private val switchStates = HashMap<Int, SwitchPushState>()

        @Synchronized
        fun reset() {
            lastForceRegisterMs = Long.MIN_VALUE
            prevAncMode = null
            lastAncMode = null
            lastAncPushMs = Long.MIN_VALUE
            recentAncAcceptMs.clear()
            ancCooldownUntilMs = Long.MIN_VALUE
            switchStates.clear()
        }

        @Synchronized
        fun recordForceRegister(nowMs: Long) {
            lastForceRegisterMs = nowMs
        }

        @Synchronized
        fun recordAncPush(effectiveUiMode: Int, nowMs: Long) {
            if (effectiveUiMode !in 0..2) return
            if (lastAncMode == null) {
                lastAncMode = effectiveUiMode
            } else if (lastAncMode != effectiveUiMode) {
                prevAncMode = lastAncMode
                lastAncMode = effectiveUiMode
            }
            lastAncPushMs = nowMs
        }

        @Synchronized
        fun recordSwitchPush(settingId: Int, checked: Boolean, present: Boolean, nowMs: Long) {
            val existing = switchStates[settingId]
            if (!present) {
                switchStates[settingId] = SwitchPushState(
                    prevChecked = existing?.lastChecked,
                    lastChecked = checked,
                    wasPresent = false,
                    justInserted = false,
                    lastPushMs = nowMs,
                )
                return
            }
            val justInserted = when {
                existing == null -> true
                !existing.wasPresent -> true
                existing.justInserted && (nowMs - existing.lastPushMs) in 0 until bounceWindowMs -> true
                else -> false
            }
            val prev = when {
                existing == null -> null
                !existing.wasPresent -> existing.lastChecked
                existing.lastChecked != checked -> existing.lastChecked
                else -> existing.prevChecked
            }
            switchStates[settingId] = SwitchPushState(
                prevChecked = prev,
                lastChecked = checked,
                wasPresent = true,
                justInserted = justInserted,
                lastPushMs = nowMs,
            )
        }

        @Synchronized
        fun evaluateAncUpdate(
            requestedUiMode: Int,
            liveAncUiMode: Int,
            ready: Boolean,
            ancSupported: Boolean,
            nowMs: Long,
        ): GuardDecision {
            if (!ready || !ancSupported) return GuardDecision.reject("not_ready")
            if (requestedUiMode !in 0..2) return GuardDecision.reject("invalid_mode")
            if (requestedUiMode == liveAncUiMode) return GuardDecision.reject("already_in_mode")
            if (ancCooldownUntilMs != Long.MIN_VALUE && nowMs < ancCooldownUntilMs) {
                return GuardDecision.reject("oscillation_cooldown")
            }
            if (lastForceRegisterMs != Long.MIN_VALUE && (nowMs - lastForceRegisterMs) in 0 until registerSettleMs) {
                return GuardDecision.reject("register_settle")
            }
            if (lastAncPushMs != Long.MIN_VALUE && (nowMs - lastAncPushMs) in 0 until bounceWindowMs) {
                if (requestedUiMode == lastAncMode) return GuardDecision.reject("push_echo")
                if (requestedUiMode == prevAncMode) return GuardDecision.reject("post_push_bounce")
            }

            pruneOld(recentAncAcceptMs, nowMs, oscillationWindowMs)
            recentAncAcceptMs.addLast(nowMs)
            if (recentAncAcceptMs.size >= oscillationThreshold) {
                ancCooldownUntilMs = nowMs + oscillationCooldownMs
                recentAncAcceptMs.clear()
                return GuardDecision.reject("oscillation_tripped")
            }
            return GuardDecision.accept()
        }

        @Synchronized
        fun evaluateSwitchUpdate(
            settingId: Int,
            requestedChecked: Boolean,
            liveChecked: Boolean,
            supported: Boolean,
            nowMs: Long,
        ): GuardDecision {
            if (!supported) return GuardDecision.reject("unsupported")
            if (requestedChecked == liveChecked) return GuardDecision.reject("no_op")
            if (lastForceRegisterMs != Long.MIN_VALUE && (nowMs - lastForceRegisterMs) in 0 until registerSettleMs) {
                return GuardDecision.reject("register_settle")
            }
            val pushed = switchStates[settingId]
            if (pushed != null && (nowMs - pushed.lastPushMs) in 0 until bounceWindowMs) {
                if (!pushed.wasPresent) return GuardDecision.reject("just_toggled_presence")
                if (pushed.justInserted) return GuardDecision.reject("just_inserted")
                if (requestedChecked == pushed.lastChecked) return GuardDecision.reject("push_echo")
                if (requestedChecked == pushed.prevChecked) return GuardDecision.reject("post_push_bounce")
            }
            if (settingId == SETTING_ID_SONY_AMBIENT_VOICE &&
                lastAncPushMs != Long.MIN_VALUE &&
                (nowMs - lastAncPushMs) in 0 until bounceWindowMs &&
                lastAncMode == SonyAncModel.UI_MODE_AMBIENT &&
                prevAncMode != SonyAncModel.UI_MODE_AMBIENT
            ) {
                return GuardDecision.reject("ambient_voice_rebind")
            }
            return GuardDecision.accept()
        }
    }

    /**
     * Global IPC circuit-breaker for [AncBridge.setAncMode] to prevent rapid ping-pong loops
     * across external channels (`device-settings`, `settings-panel`, `fp-popup`, `bridge`).
     */
    class AncIpcGuard(
        private val windowMs: Long = 1_500L,
        private val maxTransitions: Int = 4,
        private val cooldownMs: Long = 2_000L,
    ) {
        private val recentAcceptMs = ArrayDeque<Long>()
        private var lastMode: Int = -1
        private var cooldownUntilMs: Long = Long.MIN_VALUE

        @Synchronized
        fun reset() {
            recentAcceptMs.clear()
            lastMode = -1
            cooldownUntilMs = Long.MIN_VALUE
        }

        @Synchronized
        fun evaluateExternalTransition(targetUiMode: Int, nowMs: Long): GuardDecision {
            if (cooldownUntilMs != Long.MIN_VALUE && nowMs < cooldownUntilMs) {
                return GuardDecision.reject("ipc_cooldown")
            }
            pruneOld(recentAcceptMs, nowMs, windowMs)
            recentAcceptMs.addLast(nowMs)
            if (recentAcceptMs.size >= maxTransitions && lastMode >= 0 && lastMode != targetUiMode) {
                cooldownUntilMs = nowMs + cooldownMs
                recentAcceptMs.clear()
                return GuardDecision.reject("ipc_oscillation_tripped")
            }
            lastMode = targetUiMode
            return GuardDecision.accept()
        }
    }

    private fun pruneOld(queue: ArrayDeque<Long>, nowMs: Long, windowMs: Long) {
        while (queue.isNotEmpty()) {
            val age = nowMs - queue.first()
            if (age < 0 || age >= windowMs) {
                queue.removeFirst()
            } else {
                break
            }
        }
    }
}
