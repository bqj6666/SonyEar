package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

class MultiTogglePreferenceState(
    val state: Int,
    val extras: Bundle? = null,
) : DeviceSettingPreferenceState(DeviceSettingType.DEVICE_SETTING_TYPE_MULTI_TOGGLE), Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        super.writeToParcel(dest, flags)
        dest.writeInt(state)
        dest.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @JvmStatic
        fun readFromParcel(parcel: Parcel): MultiTogglePreferenceState {
            val state = parcel.readInt()
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            return MultiTogglePreferenceState(state, extras)
        }

        @JvmField
        val CREATOR: Parcelable.Creator<MultiTogglePreferenceState> =
            object : Parcelable.Creator<MultiTogglePreferenceState> {
                override fun createFromParcel(parcel: Parcel): MultiTogglePreferenceState {
                    parcel.readInt()
                    return readFromParcel(parcel)
                }

                override fun newArray(size: Int): Array<MultiTogglePreferenceState?> =
                    arrayOfNulls(size)
            }
    }
}
