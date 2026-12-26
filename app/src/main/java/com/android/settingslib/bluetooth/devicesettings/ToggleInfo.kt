package com.android.settingslib.bluetooth.devicesettings

import android.graphics.Bitmap
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

data class ToggleInfo(
    val label: String,
    val icon: Bitmap,
    val extras: Bundle? = null,
) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(label)
        dest.writeParcelable(icon, flags)
        dest.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @Suppress("DEPRECATION")
        @JvmStatic
        fun readFromParcel(parcel: Parcel): ToggleInfo {
            val label = requireNotNull(parcel.readString()) { "Label must be set" }
            val icon = requireNotNull(parcel.readParcelable<Bitmap>(Bitmap::class.java.classLoader)) {
                "Icon must be set"
            }
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            return ToggleInfo(label, icon, extras)
        }

        @JvmField
        val CREATOR: Parcelable.Creator<ToggleInfo> = object : Parcelable.Creator<ToggleInfo> {
            override fun createFromParcel(parcel: Parcel): ToggleInfo = readFromParcel(parcel)
            override fun newArray(size: Int): Array<ToggleInfo?> = arrayOfNulls(size)
        }
    }
}
