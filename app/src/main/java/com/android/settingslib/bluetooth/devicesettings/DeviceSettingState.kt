package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

class DeviceSettingState(
    val settingId: Int,
    val preferenceState: DeviceSettingPreferenceState,
    val extras: Bundle? = null,
) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(settingId)
        dest.writeBundle(extras ?: Bundle.EMPTY)
        preferenceState.writeToParcel(dest, flags)
    }

    companion object {
        @JvmStatic
        fun readFromParcel(parcel: Parcel): DeviceSettingState {
            val settingId = parcel.readInt()
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            val preferenceState = DeviceSettingPreferenceState.readFromParcel(parcel)
            return DeviceSettingState(settingId, preferenceState, extras)
        }

        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSettingState> =
            object : Parcelable.Creator<DeviceSettingState> {
                override fun createFromParcel(parcel: Parcel): DeviceSettingState =
                    readFromParcel(parcel)

                override fun newArray(size: Int): Array<DeviceSettingState?> = arrayOfNulls(size)
            }
    }
}
