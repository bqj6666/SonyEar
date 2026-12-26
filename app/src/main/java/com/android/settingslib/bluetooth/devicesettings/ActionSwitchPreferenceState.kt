package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

class ActionSwitchPreferenceState(
    val checked: Boolean,
    val extras: Bundle? = null,
) : DeviceSettingPreferenceState(DeviceSettingType.DEVICE_SETTING_TYPE_ACTION_SWITCH), Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        super.writeToParcel(dest, flags)
        dest.writeBoolean(checked)
        dest.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @JvmStatic
        fun readFromParcel(parcel: Parcel): ActionSwitchPreferenceState {
            val checked = parcel.readBoolean()
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            return ActionSwitchPreferenceState(checked, extras)
        }

        @JvmField
        val CREATOR: Parcelable.Creator<ActionSwitchPreferenceState> =
            object : Parcelable.Creator<ActionSwitchPreferenceState> {
                override fun createFromParcel(parcel: Parcel): ActionSwitchPreferenceState {
                    parcel.readInt()
                    return readFromParcel(parcel)
                }

                override fun newArray(size: Int): Array<ActionSwitchPreferenceState?> =
                    arrayOfNulls(size)
            }
    }
}
