package io.github.bqj6666.sonyear

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.util.Log
import com.android.settingslib.bluetooth.devicesettings.DeviceInfo
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingConfigOptions
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingsConfigServiceStatus
import com.android.settingslib.bluetooth.devicesettings.IDeviceSettingsConfigProviderService
import com.android.settingslib.bluetooth.devicesettings.IGetDeviceSettingsConfigCallback

/**
 * Implements AOSP 15 QPR2 / 16 / 17 IDeviceSettingsConfigProviderService so Settings and SystemUI
 * can discover SonyEar's native DEVICE_SETTING_ID_ANC toggle alongside built-in rows.
 */
class DeviceSettingsConfigService : Service() {

    private val binder = object : IDeviceSettingsConfigProviderService.Stub() {
        override fun getDeviceSettingsConfig(
            device: DeviceInfo?,
            callback: IGetDeviceSettingsConfigCallback?,
        ) {
            handleGetConfig(device, callback)
        }

        override fun getDeviceSettingsConfigWithOptions(
            device: DeviceInfo?,
            callback: IGetDeviceSettingsConfigCallback?,
            options: DeviceSettingConfigOptions?,
        ) {
            handleGetConfig(device, callback)
        }
    }

    override fun onCreate() {
        super.onCreate()
        SonyDeviceMatcher.loadPersisted(this)
        SonyEngineManager.ensureStarted(this)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun handleGetConfig(
        device: DeviceInfo?,
        callback: IGetDeviceSettingsConfigCallback?,
    ) {
        HookIpc.enforceCaller(
            this,
            allowSettings = true,
            allowSoundConnect = false,
            allowSystemUi = true,
        )
        val cb = callback ?: return
        val token = Binder.clearCallingIdentity()
        try {
            val addr = device?.bluetoothAddress?.trim()?.uppercase()
            val connectedAddr = SonyEngineManager.state.value.connectedDevice?.address?.trim()?.uppercase()
            val isSony = !addr.isNullOrEmpty() && (
                SonyDeviceMatcher.isSony(address = addr) ||
                    (connectedAddr != null && connectedAddr == addr)
                )
            if (!isSony) {
                runCatching { cb.onResult(DeviceSettingsConfigServiceStatus(success = false), null) }
                return
            }
            val cfg = DeviceSettingsCore.buildConfig(
                appPackage = packageName,
                providerClassName = DeviceSettingsProviderService::class.java.name,
            )
            runCatching { cb.onResult(DeviceSettingsConfigServiceStatus(success = true), cfg) }
                .onFailure { Log.w(TAG, "onResult callback failed: $it") }
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    companion object {
        private const val TAG = "SonyEar/DevSetCfg"
    }
}
