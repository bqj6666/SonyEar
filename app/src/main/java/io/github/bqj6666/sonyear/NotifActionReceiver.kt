package io.github.bqj6666.sonyear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class NotifActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != DeviceNotif.ACTION_ANC) return
        val mode = intent.getIntExtra(DeviceNotif.EXTRA_MODE, -1)
        if (!SonyAncModel.isValidMode(mode)) return
        SonyEngineManager.ensureStarted(context)
        AncBridge.setAncMode(mode, "notif")
    }
}
