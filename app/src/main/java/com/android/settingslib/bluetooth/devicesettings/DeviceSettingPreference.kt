package com.android.settingslib.bluetooth.devicesettings

import android.os.Parcel

abstract class DeviceSettingPreference(
    val settingType: Int,
) {
    open fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(settingType)
    }

    companion object {
        val UNKNOWN: DeviceSettingPreference =
            object : DeviceSettingPreference(DeviceSettingType.DEVICE_SETTING_TYPE_UNKNOWN) {}

        @JvmStatic
        fun readFromParcel(parcel: Parcel): DeviceSettingPreference = when (parcel.readInt()) {
            DeviceSettingType.DEVICE_SETTING_TYPE_ACTION_SWITCH -> ActionSwitchPreference.readFromParcel(parcel)
            DeviceSettingType.DEVICE_SETTING_TYPE_MULTI_TOGGLE -> MultiTogglePreference.readFromParcel(parcel)
            else -> UNKNOWN
        }
    }
}
