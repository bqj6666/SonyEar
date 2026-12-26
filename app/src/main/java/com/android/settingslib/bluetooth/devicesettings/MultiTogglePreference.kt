package com.android.settingslib.bluetooth.devicesettings

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

class MultiTogglePreference(
    val title: String,
    val toggleInfos: List<ToggleInfo>,
    val state: Int,
    val isActive: Boolean,
    val isAllowedChangingState: Boolean,
    val extras: Bundle? = null,
) : DeviceSettingPreference(DeviceSettingType.DEVICE_SETTING_TYPE_MULTI_TOGGLE), Parcelable {
    init {
        require(state >= 0) { "State must be a non-negative integer" }
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        super.writeToParcel(dest, flags)
        dest.writeString(title)
        dest.writeTypedList(toggleInfos, flags)
        dest.writeInt(state)
        dest.writeBoolean(isActive)
        dest.writeBoolean(isAllowedChangingState)
        dest.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @JvmStatic
        fun readFromParcel(parcel: Parcel): MultiTogglePreference {
            val title = requireNotNull(parcel.readString()) { "Title must be set" }
            val toggleInfos = ArrayList<ToggleInfo>()
            parcel.readTypedList(toggleInfos, ToggleInfo.CREATOR)
            val state = parcel.readInt()
            val isActive = parcel.readBoolean()
            val allowChangingState = parcel.readBoolean()
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            return MultiTogglePreference(
                title = title,
                toggleInfos = toggleInfos,
                state = state,
                isActive = isActive,
                isAllowedChangingState = allowChangingState,
                extras = extras,
            )
        }

        @JvmField
        val CREATOR: Parcelable.Creator<MultiTogglePreference> =
            object : Parcelable.Creator<MultiTogglePreference> {
                override fun createFromParcel(parcel: Parcel): MultiTogglePreference {
                    parcel.readInt()
                    return readFromParcel(parcel)
                }

                override fun newArray(size: Int): Array<MultiTogglePreference?> = arrayOfNulls(size)
            }
    }
}
