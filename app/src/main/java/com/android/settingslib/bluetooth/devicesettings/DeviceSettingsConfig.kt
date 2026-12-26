package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

data class DeviceSettingsConfig(
    val mainContentItems: List<DeviceSettingItem>,
    val moreSettingsItems: List<DeviceSettingItem> = emptyList(),
    val moreSettingsHelpItem: DeviceSettingItem? = null,
    val settingGroups: List<DeviceSettingGroup>? = null,
    val extras: Bundle? = null,
) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        val outExtras = if (settingGroups != null) {
            (if (extras != null) Bundle(extras) else Bundle()).apply {
                putParcelableArrayList(SETTING_GROUPS_KEY, ArrayList(settingGroups))
            }
        } else {
            extras ?: Bundle.EMPTY
        }
        parcel.writeTypedList(mainContentItems)
        parcel.writeTypedList(moreSettingsItems)
        parcel.writeParcelable(moreSettingsHelpItem, flags)
        parcel.writeBundle(outExtras)
    }

    companion object {
        private const val SETTING_GROUPS_KEY = "settingGroups"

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
                    extras.classLoader = DeviceSettingGroup::class.java.classLoader
                    val settingGroups: List<DeviceSettingGroup>? =
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            extras.getParcelableArrayList(SETTING_GROUPS_KEY, DeviceSettingGroup::class.java)
                        } else {
                            extras.getParcelableArrayList(SETTING_GROUPS_KEY)
                        }
                    return DeviceSettingsConfig(
                        mainContentItems = mainContentItems,
                        moreSettingsItems = moreSettingsItems,
                        moreSettingsHelpItem = moreSettingsHelpItem,
                        settingGroups = settingGroups,
                        extras = extras,
                    )
                }

                override fun newArray(size: Int): Array<DeviceSettingsConfig?> = arrayOfNulls(size)
            }
    }
}
