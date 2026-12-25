package io.github.bqj6666.sonyear

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (!KeepAlive.enabled(context)) return
        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                KeepAlive.wake(context)
                runCatching { context.startService(Intent(context, HeadsetDetectService::class.java)) }
                KeepAlive.ensure(context)
            }
            BluetoothDevice.ACTION_ACL_CONNECTED,
            "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED",
            "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED",
            HeadsetReceiver.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED -> {
                KeepAlive.wake(context)
                runCatching { context.startService(Intent(context, HeadsetDetectService::class.java)) }
            }
        }
    }
}
