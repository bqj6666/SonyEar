package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

data class DeviceSettingsConfigServiceStatus(
    val success: Boolean,
    val extras: Bundle? = null,
) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeBoolean(success)
        parcel.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSettingsConfigServiceStatus> =
            object : Parcelable.Creator<DeviceSettingsConfigServiceStatus> {
                override fun createFromParcel(parcel: Parcel): DeviceSettingsConfigServiceStatus =
                    DeviceSettingsConfigServiceStatus(
                        success = parcel.readBoolean(),
                        extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY,
                    )

                override fun newArray(size: Int): Array<DeviceSettingsConfigServiceStatus?> =
                    arrayOfNulls(size)
            }
    }
}
