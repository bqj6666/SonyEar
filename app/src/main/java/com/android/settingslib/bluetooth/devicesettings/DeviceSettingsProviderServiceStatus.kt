package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

data class DeviceSettingsProviderServiceStatus(
    val enabled: Boolean,
    val extras: Bundle? = null,
) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeBoolean(enabled)
        parcel.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSettingsProviderServiceStatus> =
            object : Parcelable.Creator<DeviceSettingsProviderServiceStatus> {
                override fun createFromParcel(parcel: Parcel): DeviceSettingsProviderServiceStatus =
                    DeviceSettingsProviderServiceStatus(
                        enabled = parcel.readBoolean(),
                        extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY,
                    )

                override fun newArray(size: Int): Array<DeviceSettingsProviderServiceStatus?> =
                    arrayOfNulls(size)
            }
    }
}
