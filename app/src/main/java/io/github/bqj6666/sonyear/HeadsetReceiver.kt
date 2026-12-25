package io.github.bqj6666.sonyear

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
class HeadsetReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent?) {
        val action = i?.action ?: return
        AncBridge.bind(c)
        SonyEngineManager.ensureStarted(c)

        when (action) {
            AncBridge.ACTION_FP_MODE_CHANGED -> {
                val mode = i.getIntExtra("mode", -1)
                if (SonyAncModel.isValidMode(mode)) {
                    if (mode == AncBridge.getCurrentMode()) {
                        Log.i(TAG, "fastpair mode echo ignored -> $mode")
                        return
                    }
                    AncBridge.setAncMode(mode, "fp-popup")
                }
                return
            }
            AncBridge.ACTION_FP_MODE_REQUEST -> {
                AncBridge.sendModeState()
                AncBridge.sendAncStatus(AncBridge.getAncStatus())
                return
            }
            ACTION_FP_SHEET_CLOSED -> {
                val closedName = i.getStringExtra("device_name")
                val closedAddr = i.getStringExtra("android.bluetooth.device.extra.ADDRESS")
                PopupGate.markUserClosed(closedAddr, closedName)
                return
            }
            PopupGate.ACTION_FP_NATIVE_SHOWN -> {
                val nativeName = i.getStringExtra("device_name")
                val nativeAddr = i.getStringExtra("android.bluetooth.device.extra.ADDRESS")
                PopupGate.onNativeFastPairShown(nativeAddr, nativeName)
                return
            }
            ACTION_OFFICIAL_LEASE_ACQUIRE -> {
                val leaseId = i.getStringExtra("lease_id") ?: "sc-default"
                SonyEngineManager.acquireOfficialLease(c, leaseId)
                return
            }
            ACTION_OFFICIAL_LEASE_RELEASE -> {
                val leaseId = i.getStringExtra("lease_id") ?: "sc-default"
                SonyEngineManager.releaseOfficialLease(c, leaseId)
                return
            }
        }

        val dev = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
        val name = dev?.let { runCatching { it.name }.getOrNull() }
            ?: i.getStringExtra(BluetoothDevice.EXTRA_NAME)
        val address = dev?.address ?: i.getStringExtra("android.bluetooth.device.extra.ADDRESS")

        if (action == ACTION_BATTERY_LEVEL_CHANGED) {
            val level = i.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
            if (address != null && level in 0..100) {
                BatteryStore.setSystem(address, level)
                if (SonyDeviceMatcher.isSony(dev) || SonyDeviceMatcher.isSony(address = address, name = name)) {
                    DeviceNotif.update(c)
                }
            }
            return
        }

        if (action == BluetoothDevice.ACTION_ACL_CONNECTED ||
            (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED &&
                i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED) ||
            (action == BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED &&
                i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED) ||
            (action == ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED &&
                i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED)
        ) {
            if (address != null && (SonyDeviceMatcher.isSony(dev) || SonyDeviceMatcher.isSony(address = address, name = name))) {
                SonyDeviceMatcher.remember(c, address, name)
                AppLog.i(TAG, "connected broadcast: $name ($address)")
                if (KeepAlive.enabled(c)) {
                    runCatching { c.startService(Intent(c, HeadsetDetectService::class.java)) }
                }
                PopupGate.tryShowConnectedDeferred(c, address, name)
            }
            return
        }

        if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED ||
            (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED &&
                i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_DISCONNECTED) ||
            (action == ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED &&
                i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_DISCONNECTED)
        ) {
            if (address != null && (SonyDeviceMatcher.isSony(dev) || SonyDeviceMatcher.isSony(address = address, name = name))) {
                AppLog.i(TAG, "disconnected broadcast: $name ($address)")
                if (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED ||
                    action == ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED
                ) {
                    PopupGate.onDisconnected(address, name)
                }
            }
        }
    }

    companion object {
        private const val TAG = "SonyEar/Receiver"
        const val ACTION_FP_SHEET_CLOSED = "io.github.bqj6666.sonyear.FASTPAIR_SHEET_CLOSED"
        const val ACTION_OFFICIAL_LEASE_ACQUIRE = "io.github.bqj6666.sonyear.OFFICIAL_LEASE_ACQUIRE"
        const val ACTION_OFFICIAL_LEASE_RELEASE = "io.github.bqj6666.sonyear.OFFICIAL_LEASE_RELEASE"
        const val ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED = "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED"
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
    }
}
