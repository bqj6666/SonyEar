package io.github.bqj6666.sonyear

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context

@SuppressLint("MissingPermission")
object HeadsetGate {
    @JvmStatic
    fun findConnectedSonyDevice(ctx: Context): BluetoothDevice? {
        HeadsetDetectService.findSonyDeviceWithProxy()?.let { return it }
        return runCatching {
            val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return@runCatching null
            runCatching { bm.getConnectedDevices(BluetoothProfile.GATT) }.getOrNull().orEmpty()
                .firstOrNull { SonyDeviceMatcher.isSony(it) }
        }.getOrNull()
    }
}
