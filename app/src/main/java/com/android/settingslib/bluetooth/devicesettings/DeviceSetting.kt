package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

class DeviceSetting(
    val settingId: Int,
    val preference: DeviceSettingPreference,
    val extras: Bundle? = null,
) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(settingId)
        dest.writeBundle(extras ?: Bundle.EMPTY)
        preference.writeToParcel(dest, flags)
    }

    companion object {
        @JvmStatic
        fun readFromParcel(parcel: Parcel): DeviceSetting {
            val settingId = parcel.readInt()
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            val preference = DeviceSettingPreference.readFromParcel(parcel)
            return DeviceSetting(settingId, preference, extras)
        }

        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSetting> =
            object : Parcelable.Creator<DeviceSetting> {
                override fun createFromParcel(parcel: Parcel): DeviceSetting = readFromParcel(parcel)
                override fun newArray(size: Int): Array<DeviceSetting?> = arrayOfNulls(size)
            }
    }
}
