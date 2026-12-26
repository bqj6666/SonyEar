package io.github.bqj6666.sonyear

import com.android.settingslib.bluetooth.devicesettings.DeviceSettingId
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingItem
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingsConfig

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

    const val SETTING_ID_SONY_WIND = 10001
    const val SETTING_ID_SONY_DSEE = 10002
    const val SETTING_ID_SONY_OPEN_APP = 10003

    fun dseeTitle(dseeGen: String?): String = when (dseeGen) {
        "DSEE_HX" -> "DSEE HX"
        "DSEE_HX_AI" -> "DSEE Extreme"
        "DSEE_ULTIMATE" -> "DSEE Ultimate"
        else -> "DSEE"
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

    fun buildConfig(
        appPackage: String,
        providerClassName: String,
    ): DeviceSettingsConfig {
        fun builtin(settingId: Int, preferenceKey: String) = DeviceSettingItem(
            settingId = settingId,
            preferenceKey = preferenceKey,
        )
        // All provider items MUST keep isOptional=false because AOSP DeviceSettingServiceConnection
        // keys its services map by EndPoint(package, class, action, isOptional) while deduplicating
        // optional duplicates of a non-optional service.
        fun providerItem(settingId: Int) = DeviceSettingItem(
            settingId = settingId,
            packageName = appPackage,
            className = providerClassName,
            intentAction = ACTION_DEVICE_SETTINGS_PROVIDER,
            preferenceKey = null,
            highlighted = false,
            isOptional = false,
        )

        val mainItems = listOf(
            builtin(DeviceSettingId.DEVICE_SETTING_ID_HEADER, "bluetooth_details_banner"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_GENERAL_BLUETOOTH_DEVICE_HEADER, "general_bluetooth_device_header"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_ADVANCED_HEADER, "advanced_bluetooth_device_header"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_LE_AUDIO_HEADER, "le_audio_bluetooth_device_header"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_HEARING_AID_PAIR_OTHER_BUTTON, "hearing_aid_pair_other_button"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_HEARING_AID_SPACE_LAYOUT, "hearing_aid_space_layout"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_ACTION_BUTTONS, "action_buttons"),
            providerItem(DeviceSettingId.DEVICE_SETTING_ID_ANC),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_UNKNOWN, DeviceDetailsPanel.KEY),
            providerItem(SETTING_ID_SONY_WIND),
            providerItem(SETTING_ID_SONY_DSEE),
            providerItem(SETTING_ID_SONY_OPEN_APP),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_DEVICE_STYLUS, "device_stylus"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_UNKNOWN, "audio_sharing_control"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_DEVICE_SLICE_CATEGORY, "bt_device_slice_category"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_DEVICE_COMPANION_APPS, "device_companion_apps"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_HEARING_DEVICE_GROUP, "hearing_device_group"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_AUDIO_DEVICE_TYPE_GROUP, "bluetooth_audio_device_type_group"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_SPATIAL_AUDIO_GROUP, "spatial_audio_group"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_PROFILES, "bluetooth_profiles"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_EXTRA_OPTIONS, "bt_extra_options"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_BLUETOOTH_RELATED_TOOLS, "bluetooth_related_tools"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_DATA_SYNC_GROUP, "data_sync_group"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_KEYBOARD_SETTINGS, "keyboard_settings"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_GAME_CONTROLLER_SETTINGS, "game_controller_settings"),
            builtin(DeviceSettingId.DEVICE_SETTING_ID_DEVICE_DETAILS_FOOTER, "device_details_footer"),
        )
        return DeviceSettingsConfig(
            mainContentItems = mainItems,
            moreSettingsItems = emptyList(),
            moreSettingsHelpItem = null,
        )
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
}
