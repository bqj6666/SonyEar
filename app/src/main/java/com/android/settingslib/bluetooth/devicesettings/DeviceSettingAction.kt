package com.android.settingslib.bluetooth.devicesettings

import android.os.Parcel

abstract class DeviceSettingAction(
    val actionType: Int,
) {
    open fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(actionType)
    }

    companion object {
        @JvmField
        val EMPTY_ACTION: DeviceSettingAction =
            object : DeviceSettingAction(DeviceSettingActionType.DEVICE_SETTING_ACTION_TYPE_UNKNOWN) {}

        @JvmStatic
        fun readFromParcel(parcel: Parcel): DeviceSettingAction = when (parcel.readInt()) {
            DeviceSettingActionType.DEVICE_SETTING_ACTION_TYPE_INTENT ->
                DeviceSettingIntentAction.readFromParcel(parcel)
            DeviceSettingActionType.DEVICE_SETTING_ACTION_TYPE_PENDING_INTENT ->
                DeviceSettingPendingIntentAction.readFromParcel(parcel)
            else -> EMPTY_ACTION
        }
    }
}
