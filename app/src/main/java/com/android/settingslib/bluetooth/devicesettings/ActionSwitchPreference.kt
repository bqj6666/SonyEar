package com.android.settingslib.bluetooth.devicesettings

import android.graphics.Bitmap
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

class ActionSwitchPreference(
    val title: String,
    val summary: String? = null,
    val icon: Bitmap? = null,
    val action: DeviceSettingAction = DeviceSettingAction.EMPTY_ACTION,
    val hasSwitch: Boolean = false,
    val checked: Boolean = false,
    val isAllowedChangingState: Boolean = true,
    val extras: Bundle? = null,
) : DeviceSettingPreference(DeviceSettingType.DEVICE_SETTING_TYPE_ACTION_SWITCH), Parcelable {

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        super.writeToParcel(dest, flags)
        dest.writeString(title)
        dest.writeString(summary)
        dest.writeParcelable(icon, flags)
        action.writeToParcel(dest, flags)
        dest.writeBoolean(hasSwitch)
        dest.writeBoolean(checked)
        dest.writeBoolean(isAllowedChangingState)
        dest.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @Suppress("DEPRECATION")
        @JvmStatic
        fun readFromParcel(parcel: Parcel): ActionSwitchPreference {
            val title = parcel.readString() ?: ""
            val summary = parcel.readString()
            val icon: Bitmap? = parcel.readParcelable(Bitmap::class.java.classLoader)
            val action = DeviceSettingAction.readFromParcel(parcel)
            val hasSwitch = parcel.readBoolean()
            val checked = parcel.readBoolean()
            val allowChangingState = parcel.readBoolean()
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            return ActionSwitchPreference(
                title = title,
                summary = summary,
                icon = icon,
                action = action,
                hasSwitch = hasSwitch,
                checked = checked,
                isAllowedChangingState = allowChangingState,
                extras = extras,
            )
        }

        @JvmField
        val CREATOR: Parcelable.Creator<ActionSwitchPreference> =
            object : Parcelable.Creator<ActionSwitchPreference> {
                override fun createFromParcel(parcel: Parcel): ActionSwitchPreference {
                    parcel.readInt()
                    return readFromParcel(parcel)
                }

                override fun newArray(size: Int): Array<ActionSwitchPreference?> = arrayOfNulls(size)
            }
    }
}
