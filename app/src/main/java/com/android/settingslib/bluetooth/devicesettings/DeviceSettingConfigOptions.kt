package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

class DeviceSettingConfigOptions(
    val options: Bundle? = null,
) : Parcelable {
    val isOptionalItemSupported: Boolean
        get() = options?.getBoolean(OPTIONAL_ITEMS_KEY, false) == true

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeBundle(options ?: Bundle.EMPTY)
    }

    companion object {
        private const val OPTIONAL_ITEMS_KEY = "optionalItems"

        @JvmStatic
        fun readFromParcel(parcel: Parcel): DeviceSettingConfigOptions {
            val options = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            return DeviceSettingConfigOptions(options)
        }

        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSettingConfigOptions> =
            object : Parcelable.Creator<DeviceSettingConfigOptions> {
                override fun createFromParcel(parcel: Parcel): DeviceSettingConfigOptions =
                    readFromParcel(parcel)

                override fun newArray(size: Int): Array<DeviceSettingConfigOptions?> =
                    arrayOfNulls(size)
            }
    }
}
