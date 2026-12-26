package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

data class DeviceSettingGroup(
    val preferenceCategoryTitle: String? = null,
    val extras: Bundle? = null,
) : Parcelable {

    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeString(preferenceCategoryTitle)
        parcel.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSettingGroup> =
            object : Parcelable.Creator<DeviceSettingGroup> {
                override fun createFromParcel(parcel: Parcel): DeviceSettingGroup =
                    DeviceSettingGroup(
                        preferenceCategoryTitle = parcel.readString(),
                        extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY,
                    )

                override fun newArray(size: Int): Array<DeviceSettingGroup?> = arrayOfNulls(size)
            }
    }
}
