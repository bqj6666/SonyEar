package com.android.settingslib.bluetooth.devicesettings

import android.os.Parcel

abstract class DeviceSettingPreferenceState(
    val settingType: Int,
) {
    open fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(settingType)
    }

    companion object {
        val UNKNOWN: DeviceSettingPreferenceState =
            object : DeviceSettingPreferenceState(DeviceSettingType.DEVICE_SETTING_TYPE_UNKNOWN) {}

        @JvmStatic
        fun readFromParcel(parcel: Parcel): DeviceSettingPreferenceState = when (parcel.readInt()) {
            DeviceSettingType.DEVICE_SETTING_TYPE_ACTION_SWITCH ->
                ActionSwitchPreferenceState.readFromParcel(parcel)
            DeviceSettingType.DEVICE_SETTING_TYPE_MULTI_TOGGLE ->
                MultiTogglePreferenceState.readFromParcel(parcel)
            else -> UNKNOWN
        }
    }
}
