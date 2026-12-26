package io.github.bqj6666.sonyear

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.Context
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
        val callerUid = Binder.getCallingUid()
        HookIpc.enforceCaller(
            this,
            allowSettings = true,
            allowSoundConnect = false,
            allowSystemUi = true,
        )
        val cb = callback ?: return
        val token = Binder.clearCallingIdentity()
        try {
            val isSettingsCaller = HookIpc.isPackageUid(this, callerUid, HookIpc.SETTINGS)
            val isSystemUiCaller = HookIpc.isPackageUid(this, callerUid, HookIpc.SYSTEM_UI)
            val callerLabel = when {
                isSystemUiCaller -> "systemui"
                isSettingsCaller -> "settings"
                else -> "other($callerUid)"
            }
            val sp = getSharedPreferences("cfg", Context.MODE_PRIVATE)
            val officialEnabled = sp.getBoolean("feat_official_panel", true)
            val selfDrawPanel = sp.getBoolean("feat_detail_anc_selfdraw", true)
            if (!DeviceSettingsCore.shouldServeConfig(officialEnabled, selfDrawPanel, isSettingsCaller)) {
                AppLog.i("DevSetCfg", "skip config caller=$callerLabel official=$officialEnabled selfDraw=$selfDrawPanel")
                runCatching { cb.onResult(DeviceSettingsConfigServiceStatus(success = false), null) }
                return
            }
            val addr = device?.bluetoothAddress?.trim()?.uppercase()
            val connectedAddr = SonyEngineManager.state.value.connectedDevice?.address?.trim()?.uppercase()
            val isSony = !addr.isNullOrEmpty() && isSonyAddressOrBondedName(this, addr, connectedAddr)
            if (!isSony) {
                AppLog.i("DevSetCfg", "non-Sony config caller=$callerLabel addr=$addr")
                runCatching { cb.onResult(DeviceSettingsConfigServiceStatus(success = false), null) }
                return
            }
            val cfg = DeviceSettingsCore.buildConfig(
                appPackage = packageName,
                providerClassName = DeviceSettingsProviderService::class.java.name,
            )
            AppLog.i("DevSetCfg", "serve config caller=$callerLabel addr=$addr")
            runCatching { cb.onResult(DeviceSettingsConfigServiceStatus(success = true), cfg) }
                .onFailure { Log.w(TAG, "onResult callback failed: $it") }
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    companion object {
        private const val TAG = "SonyEar/DevSetCfg"

        @Suppress("DEPRECATION")
        @SuppressLint("MissingPermission")
        internal fun isSonyAddressOrBondedName(
            ctx: Context,
            addr: String,
            connectedAddr: String?,
        ): Boolean {
            if (SonyDeviceMatcher.isSony(address = addr)) return true
            if (connectedAddr != null && connectedAddr == addr) return true
            val btName = runCatching {
                BluetoothAdapter.getDefaultAdapter()?.getRemoteDevice(addr)?.name
            }.getOrNull()
            if (!btName.isNullOrBlank() && SonyDeviceMatcher.isSony(address = addr, name = btName)) {
                SonyDeviceMatcher.remember(ctx, addr, btName)
                return true
            }
            return false
        }
    }
}
