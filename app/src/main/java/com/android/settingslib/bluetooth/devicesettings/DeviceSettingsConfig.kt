package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

data class DeviceSettingsConfig(
    val mainContentItems: List<DeviceSettingItem>,
    val moreSettingsItems: List<DeviceSettingItem> = emptyList(),
    val moreSettingsHelpItem: DeviceSettingItem? = null,
    val extras: Bundle? = null,
) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeTypedList(mainContentItems)
        parcel.writeTypedList(moreSettingsItems)
        parcel.writeParcelable(moreSettingsHelpItem, flags)
        parcel.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @Suppress("DEPRECATION")
        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSettingsConfig> =
            object : Parcelable.Creator<DeviceSettingsConfig> {
                override fun createFromParcel(parcel: Parcel): DeviceSettingsConfig {
                    val mainContentItems = arrayListOf<DeviceSettingItem>().also {
                        parcel.readTypedList(it, DeviceSettingItem.CREATOR)
                    }
                    val moreSettingsItems = arrayListOf<DeviceSettingItem>().also {
                        parcel.readTypedList(it, DeviceSettingItem.CREATOR)
                    }
                    val moreSettingsHelpItem: DeviceSettingItem? =
                        parcel.readParcelable(DeviceSettingItem::class.java.classLoader)
                    val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
                    return DeviceSettingsConfig(
                        mainContentItems = mainContentItems,
                        moreSettingsItems = moreSettingsItems,
                        moreSettingsHelpItem = moreSettingsHelpItem,
                        extras = extras,
                    )
                }

                override fun newArray(size: Int): Array<DeviceSettingsConfig?> = arrayOfNulls(size)
            }
    }
}
