package com.android.settingslib.bluetooth.devicesettings

import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

class DeviceSettingIntentAction(
    val intent: Intent,
    val extras: Bundle? = null,
) : DeviceSettingAction(DeviceSettingActionType.DEVICE_SETTING_ACTION_TYPE_INTENT), Parcelable {

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        super.writeToParcel(dest, flags)
        dest.writeParcelable(intent, flags)
        dest.writeBundle(extras ?: Bundle.EMPTY)
    }

    companion object {
        @Suppress("DEPRECATION")
        @JvmStatic
        fun readFromParcel(parcel: Parcel): DeviceSettingIntentAction {
            val intent: Intent = requireNotNull(parcel.readParcelable(Intent::class.java.classLoader))
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            return DeviceSettingIntentAction(intent, extras)
        }

        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSettingIntentAction> =
            object : Parcelable.Creator<DeviceSettingIntentAction> {
                override fun createFromParcel(parcel: Parcel): DeviceSettingIntentAction {
                    parcel.readInt()
                    return readFromParcel(parcel)
                }

                override fun newArray(size: Int): Array<DeviceSettingIntentAction?> = arrayOfNulls(size)
            }
    }
}
