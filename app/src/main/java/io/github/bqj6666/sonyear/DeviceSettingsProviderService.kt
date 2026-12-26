package io.github.bqj6666.sonyear

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Binder
import android.os.IBinder
import android.util.Log
import com.android.settingslib.bluetooth.devicesettings.DeviceInfo
import com.android.settingslib.bluetooth.devicesettings.DeviceSetting
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingId
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingState
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingsProviderServiceStatus
import com.android.settingslib.bluetooth.devicesettings.IDeviceSettingsListener
import com.android.settingslib.bluetooth.devicesettings.IDeviceSettingsProviderService
import com.android.settingslib.bluetooth.devicesettings.MultiTogglePreference
import com.android.settingslib.bluetooth.devicesettings.MultiTogglePreferenceState
import com.android.settingslib.bluetooth.devicesettings.ToggleInfo
import dev.sonypods.headphones.HeadphoneFeature
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt

/**
 * Implements AOSP 15 QPR2 / 16 / 17 IDeviceSettingsProviderService backing native
 * DEVICE_SETTING_ID_ANC controls in Settings (SegmentedButtonPreference) and SystemUI Volume Panel.
 */
class DeviceSettingsProviderService : Service() {

    private val binder = object : IDeviceSettingsProviderService.Stub() {
        override fun getServiceStatus(): DeviceSettingsProviderServiceStatus {
            HookIpc.enforceCaller(
                this@DeviceSettingsProviderService,
                allowSettings = true,
                allowSoundConnect = false,
                allowSystemUi = true,
            )
            return DeviceSettingsProviderServiceStatus(enabled = true)
        }

        override fun registerDeviceSettingsListener(
            device: DeviceInfo?,
            callback: IDeviceSettingsListener?,
        ) {
            HookIpc.enforceCaller(
                this@DeviceSettingsProviderService,
                allowSettings = true,
                allowSoundConnect = false,
                allowSystemUi = true,
            )
            val cb = callback ?: return
            val addr = device?.bluetoothAddress?.trim()?.uppercase().orEmpty()
            val entry = ListenerEntry(addr, cb, cb.asBinder())
            listeners.removeAll { it.binder === entry.binder }
            listeners.add(entry)
            val token = Binder.clearCallingIdentity()
            try {
                // Push immediately so DeviceSettingServiceConnection.waitUntilNonOptionalProviderReady() resolves.
                pushToListener(this@DeviceSettingsProviderService, entry)
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }

        override fun unregisterDeviceSettingsListener(
            device: DeviceInfo?,
            callback: IDeviceSettingsListener?,
        ) {
            HookIpc.enforceCaller(
                this@DeviceSettingsProviderService,
                allowSettings = true,
                allowSoundConnect = false,
                allowSystemUi = true,
            )
            val target = callback?.asBinder() ?: return
            listeners.removeAll { it.binder === target }
        }

        override fun updateDeviceSettings(
            device: DeviceInfo?,
            params: DeviceSettingState?,
        ) {
            HookIpc.enforceCaller(
                this@DeviceSettingsProviderService,
                allowSettings = true,
                allowSoundConnect = false,
                allowSystemUi = true,
            )
            if (params?.settingId != DeviceSettingId.DEVICE_SETTING_ID_ANC) return
            val toggle = params.preferenceState as? MultiTogglePreferenceState ?: return
            val uiMode = DeviceSettingsCore.mapSelectedIndexToUiMode(toggle.state) ?: return
            val token = Binder.clearCallingIdentity()
            try {
                val reqAddr = device?.bluetoothAddress?.trim()?.uppercase()
                val connAddr = SonyEngineManager.state.value.connectedDevice?.address?.trim()?.uppercase()
                if (connAddr == null) return
                if (!reqAddr.isNullOrEmpty() && reqAddr != connAddr) return
                AncBridge.setAncMode(uiMode, "device-settings")
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        appCtx = applicationContext
        SonyDeviceMatcher.loadPersisted(this)
        AncBridge.bind(this)
        SonyEngineManager.ensureStarted(this)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    companion object {
        private const val TAG = "SonyEar/DevSetProv"

        private data class ListenerEntry(
            val address: String,
            val listener: IDeviceSettingsListener,
            val binder: IBinder,
        )

        @Volatile private var appCtx: Context? = null
        private val listeners = CopyOnWriteArrayList<ListenerEntry>()
        @Volatile private var cachedDensity = 0f
        @Volatile private var cachedIcons: List<Bitmap>? = null

        @JvmStatic
        fun notifyStateChanged() {
            val ctx = appCtx ?: return
            if (listeners.isEmpty()) return
            for (entry in listeners) {
                pushToListener(ctx, entry)
            }
        }

        private fun pushToListener(ctx: Context, entry: ListenerEntry) {
            val settings = buildSettingsFor(ctx, entry.address)
            runCatching {
                entry.listener.onDeviceSettingsChanged(settings)
            }.onFailure { err ->
                Log.d(TAG, "listener push failed, pruning: $err")
                listeners.remove(entry)
            }
        }

        private fun buildSettingsFor(ctx: Context, targetAddress: String): List<DeviceSetting> {
            val s = SonyEngineManager.state.value
            val dev = s.connectedDevice
            val connAddr = dev?.address?.trim()?.uppercase()
            val matches = connAddr != null && (targetAddress.isEmpty() || connAddr == targetAddress)
            val ancSupported = matches && SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_CONTROL)
            val snapshot = DeviceSettingsCore.AncSnapshot(
                connected = matches,
                ready = matches && s.capabilitiesKnown,
                ancSupported = ancSupported,
                ancMode = if (matches) SonyAncModel.toUiMode(s.noiseControlState.controlMode) else -1,
            )
            val model = DeviceSettingsCore.mapAncSnapshot(snapshot) ?: return emptyList()
            val icons = resolveIcons(ctx)
            if (icons.size != SonyAncModel.SUPPORTED_MODES.size) return emptyList()
            val labels = SonyAncModel.modeNames(ctx)
            val toggles = SonyAncModel.SUPPORTED_MODES.indices.map { i ->
                ToggleInfo(
                    label = labels.getOrElse(i) { "" },
                    icon = icons[i],
                )
            }
            val pref = MultiTogglePreference(
                title = Lang.t(ctx, "降噪控制", "降噪控制", "Noise Control"),
                toggleInfos = toggles,
                state = model.stateIndex,
                isActive = model.isActive,
                isAllowedChangingState = model.isAllowedChangingState,
            )
            return listOf(DeviceSetting(DeviceSettingId.DEVICE_SETTING_ID_ANC, pref))
        }

        private fun resolveIcons(ctx: Context): List<Bitmap> {
            val density = ctx.resources.displayMetrics.density
            val existing = cachedIcons
            if (existing != null && cachedDensity == density) return existing
            val px = (24f * density).roundToInt().coerceAtLeast(48)
            val rendered = SonyAncModel.SUPPORTED_MODES.toList().mapNotNull { mode ->
                renderIconBitmap(ctx, SonyAncModel.modeIconRes(mode), px)
            }
            if (rendered.size == SonyAncModel.SUPPORTED_MODES.size) {
                cachedDensity = density
                cachedIcons = rendered
            }
            return rendered
        }

        private fun renderIconBitmap(ctx: Context, resId: Int, px: Int): Bitmap? = runCatching {
            val drawable = ctx.getDrawable(resId)?.mutate() ?: return@runCatching null
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, px, px)
            drawable.draw(canvas)
            bmp
        }.getOrNull()
    }
}
