package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

data class DeviceInfo(
    val bluetoothAddress: String,
    val extras: Bundle? = null,
) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(bluetoothAddress)
        dest.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @JvmStatic
        fun readFromParcel(parcel: Parcel): DeviceInfo {
            val bluetoothAddress = requireNotNull(parcel.readString()) { "Bluetooth address must be set" }
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            return DeviceInfo(bluetoothAddress, extras)
        }

        @JvmField
        val CREATOR: Parcelable.Creator<DeviceInfo> = object : Parcelable.Creator<DeviceInfo> {
            override fun createFromParcel(parcel: Parcel): DeviceInfo = readFromParcel(parcel)
            override fun newArray(size: Int): Array<DeviceInfo?> = arrayOfNulls(size)
        }
    }
}
