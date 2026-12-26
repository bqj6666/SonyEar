package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

data class DeviceSettingItem(
    val settingId: Int,
    val packageName: String? = null,
    val className: String? = null,
    val intentAction: String? = null,
    val preferenceKey: String? = null,
    val highlighted: Boolean = false,
    val groupIndex: Int? = null,
    val isOptional: Boolean = false,
    val extras: Bundle? = null,
) : Parcelable {
    override fun describeContents(): Int = 0

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        val processedExtras = (if (extras != null) Bundle(extras) else Bundle()).apply {
            if (groupIndex != null) {
                putInt(GROUP_INDEX_KEY, groupIndex)
            }
            putBoolean(IS_OPTIONAL_KEY, isOptional)
        }
        parcel.writeInt(settingId)
        parcel.writeString(packageName)
        parcel.writeString(className)
        parcel.writeString(intentAction)
        parcel.writeBoolean(highlighted)
        parcel.writeString(preferenceKey)
        parcel.writeBundle(processedExtras)
    }

    companion object {
        private const val GROUP_INDEX_KEY = "groupIndex"
        private const val IS_OPTIONAL_KEY = "isOptional"

        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSettingItem> =
            object : Parcelable.Creator<DeviceSettingItem> {
                override fun createFromParcel(parcel: Parcel): DeviceSettingItem {
                    val settingId = parcel.readInt()
                    val packageName = parcel.readString()
                    val className = parcel.readString()
                    val intentAction = parcel.readString()
                    val highlighted = parcel.readBoolean()
                    val preferenceKey = parcel.readString()
                    val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
                    val groupIndex = extras.getInt(GROUP_INDEX_KEY, -1).let { if (it == -1) null else it }
                    val isOptional = extras.getBoolean(IS_OPTIONAL_KEY, false)
                    return DeviceSettingItem(
                        settingId = settingId,
                        packageName = packageName,
                        className = className,
                        intentAction = intentAction,
                        preferenceKey = preferenceKey,
                        highlighted = highlighted,
                        groupIndex = groupIndex,
                        isOptional = isOptional,
                        extras = extras,
                    )
                }

                override fun newArray(size: Int): Array<DeviceSettingItem?> = arrayOfNulls(size)
            }
    }
}
