package io.github.bqj6666.sonyear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class NotifActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            DeviceNotif.ACTION_ANC -> {
                val mode = intent.getIntExtra(DeviceNotif.EXTRA_MODE, -1)
                if (!SonyAncModel.isValidMode(mode)) return
                SonyEngineManager.ensureStarted(context)
                AncBridge.setAncMode(mode, "notif")
            }
            ACTION_TOGGLE_CONN_QUALITY -> {
                SonyEngineManager.ensureStarted(context)
                val s = SonyEngineManager.state.value
                if (s.connectedDevice == null || !s.capabilitiesKnown ||
                    s.connectionQualityEnabled == false || s.connectionQualitySwitching
                ) {
                    return
                }
                val next = DeviceSettingsCore.nextConnectionQualityMode(s.connectionQualityMode?.name)
                SonyControlBridge.setConnectionQuality(next)
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_CONN_QUALITY = "io.github.bqj6666.sonyear.ACTION_TOGGLE_CONN_QUALITY"
    }
}
