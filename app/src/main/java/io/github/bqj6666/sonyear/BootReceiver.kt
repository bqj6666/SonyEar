package io.github.bqj6666.sonyear

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            AliveReceiver.cancel(context)
        }
        if (!KeepAlive.enabled(context)) {
            AliveReceiver.cancel(context)
            return
        }
        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val serviceStarted = runCatching {
                    context.startService(Intent(context, HeadsetDetectService::class.java)) != null
                }.onFailure {
                    AppLog.w(TAG, "start HeadsetDetectService failed on $action: $it")
                }.getOrDefault(false)
                if (serviceStarted) {
                    KeepAlive.wake(context)
                }
            }
            BluetoothDevice.ACTION_ACL_CONNECTED,
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            HeadsetReceiver.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED -> {
                SonyDeviceMatcher.loadPersisted(context)
                val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                val address = device?.address ?: intent.getStringExtra("android.bluetooth.device.extra.ADDRESS")
                val remoteName = device?.let { runCatching { it.name }.getOrNull() }
                val name = if (action == BluetoothDevice.ACTION_ACL_CONNECTED) {
                    resolveAclName(remoteName, address) { target -> bondedNameFor(context, target) }
                        ?: intent.getStringExtra(BluetoothDevice.EXTRA_NAME)
                } else {
                    remoteName ?: intent.getStringExtra(BluetoothDevice.EXTRA_NAME)
                }
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                val isSony = SonyDeviceMatcher.isSony(device) ||
                    SonyDeviceMatcher.isSony(address = address, name = name)
                if (!acceptsConnection(action, state, isSony)) return
                if (address != null || !name.isNullOrBlank()) {
                    SonyDeviceMatcher.remember(context, address, name)
                }
                val serviceIntent = Intent(context, HeadsetDetectService::class.java).apply {
                    this.action = HeadsetDetectService.ACTION_CONNECTION
                }
                val serviceStarted = runCatching { context.startService(serviceIntent) != null }
                    .onFailure { AppLog.w(TAG, "start HeadsetDetectService failed on $action: $it") }
                    .getOrDefault(false)
                if (serviceStarted) {
                    KeepAlive.wake(context)
                }
                runCatching {
                    AncBridge.bind(context)
                    PopupGate.tryShowConnectedDeferred(context, address, name, serviceStarted = serviceStarted)
                }
            }
        }
    }

    private fun bondedNameFor(context: Context, address: String?): String? {
        val norm = address?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            bm?.adapter?.bondedDevices
                ?.firstOrNull { it.address?.equals(norm, ignoreCase = true) == true }
                ?.name
        }.getOrNull()
    }

    companion object {
        private const val TAG = "SonyEar/BootReceiver"

        internal fun resolveAclName(
            deviceName: String?,
            address: String?,
            bondedName: (String) -> String?,
        ): String? {
            if (deviceName != null) return deviceName
            if (address == null) return null
            return try { bondedName(address) } catch (_: SecurityException) { null }
        }

        internal fun acceptsConnection(action: String?, state: Int, isSony: Boolean): Boolean {
            if (!isSony) return false
            return when (action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> true
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                HeadsetReceiver.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED ->
                    state == BluetoothProfile.STATE_CONNECTED
                else -> false
            }
        }
    }
}
