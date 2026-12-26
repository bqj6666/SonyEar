package com.android.settingslib.bluetooth.devicesettings

import android.app.PendingIntent
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

class DeviceSettingPendingIntentAction(
    val pendingIntent: PendingIntent,
    val extras: Bundle = Bundle.EMPTY,
) : DeviceSettingAction(DeviceSettingActionType.DEVICE_SETTING_ACTION_TYPE_PENDING_INTENT), Parcelable {

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        super.writeToParcel(dest, flags)
        dest.writeParcelable(pendingIntent, flags)
        dest.writeBundle(extras)
    }

    companion object {
        @JvmStatic
        fun readFromParcel(parcel: Parcel): DeviceSettingPendingIntentAction {
            @Suppress("DEPRECATION")
            val pendingIntent = parcel.readParcelable<PendingIntent>(PendingIntent::class.java.classLoader)
                ?: throw IllegalArgumentException("PendingIntent must be set")
            val extras = parcel.readBundle(Bundle::class.java.classLoader) ?: Bundle.EMPTY
            return DeviceSettingPendingIntentAction(pendingIntent, extras)
        }

        @JvmField
        val CREATOR: Parcelable.Creator<DeviceSettingPendingIntentAction> =
            object : Parcelable.Creator<DeviceSettingPendingIntentAction> {
                override fun createFromParcel(parcel: Parcel): DeviceSettingPendingIntentAction {
                    parcel.readInt()
                    return readFromParcel(parcel)
                }

                override fun newArray(size: Int): Array<DeviceSettingPendingIntentAction?> =
                    arrayOfNulls(size)
            }
    }
}
