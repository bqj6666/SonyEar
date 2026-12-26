package io.github.bqj6666.sonyear

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Binder
import android.os.IBinder
import android.util.Log
import com.android.settingslib.bluetooth.devicesettings.ActionSwitchPreference
import com.android.settingslib.bluetooth.devicesettings.ActionSwitchPreferenceState
import com.android.settingslib.bluetooth.devicesettings.DeviceInfo
import com.android.settingslib.bluetooth.devicesettings.DeviceSetting
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingId
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingIntentAction
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingState
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingsProviderServiceStatus
import com.android.settingslib.bluetooth.devicesettings.IDeviceSettingsListener
import com.android.settingslib.bluetooth.devicesettings.IDeviceSettingsProviderService
import com.android.settingslib.bluetooth.devicesettings.MultiTogglePreference
import com.android.settingslib.bluetooth.devicesettings.MultiTogglePreferenceState
import com.android.settingslib.bluetooth.devicesettings.ToggleInfo
import dev.sonypods.headphones.HeadphoneFeature
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt

/**
 * Implements AOSP 15 QPR2 / 16 / 17 IDeviceSettingsProviderService backing native
 * DEVICE_SETTING_ID_ANC, Wind/DSEE switches, and Open SonyEar row in Settings and SystemUI Volume Panel.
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
            val settingId = params?.settingId ?: return
            val token = Binder.clearCallingIdentity()
            try {
                val reqAddr = device?.bluetoothAddress?.trim()?.uppercase()
                val connAddr = SonyEngineManager.state.value.connectedDevice?.address?.trim()?.uppercase()
                if (connAddr == null) return
                if (!reqAddr.isNullOrEmpty() && reqAddr != connAddr) return
                when (settingId) {
                    DeviceSettingId.DEVICE_SETTING_ID_ANC -> {
                        val toggle = params.preferenceState as? MultiTogglePreferenceState ?: return
                        val uiMode = DeviceSettingsCore.mapSelectedIndexToUiMode(toggle.state) ?: return
                        AncBridge.setAncMode(uiMode, "device-settings")
                    }
                    DeviceSettingsCore.SETTING_ID_SONY_WIND -> {
                        val sw = params.preferenceState as? ActionSwitchPreferenceState ?: return
                        SonyControlBridge.setWindNoiseReduction(sw.checked)
                    }
                    DeviceSettingsCore.SETTING_ID_SONY_DSEE -> {
                        val sw = params.preferenceState as? ActionSwitchPreferenceState ?: return
                        SonyControlBridge.setUpscalingEnabled(sw.checked)
                    }
                }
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
        private val cachedMonoIcons = ConcurrentHashMap<Int, Bitmap>()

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
            val ready = matches && s.capabilitiesKnown
            val ancSupported = matches && SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_CONTROL)
            val result = ArrayList<DeviceSetting>(4)

            val snapshot = DeviceSettingsCore.AncSnapshot(
                connected = matches,
                ready = ready,
                ancSupported = ancSupported,
                ancMode = if (matches) SonyAncModel.toUiMode(s.noiseControlState.controlMode) else -1,
            )
            val model = DeviceSettingsCore.mapAncSnapshot(snapshot)
            if (model != null) {
                val icons = resolveIcons(ctx)
                if (icons.size == SonyAncModel.SUPPORTED_MODES.size) {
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
                    result.add(DeviceSetting(DeviceSettingId.DEVICE_SETTING_ID_ANC, pref))
                }
            }

            if (matches && ready && s.connectedProfile?.capabilities?.supportsWindNoiseReduction == true) {
                val windPref = ActionSwitchPreference(
                    title = Lang.t(ctx, "抗风噪", "抗風噪", "Wind noise reduction"),
                    icon = resolveMonoIcon(ctx, R.drawable.ic_air),
                    hasSwitch = true,
                    checked = s.noiseControlState.windNoiseReduction,
                    isAllowedChangingState = true,
                )
                result.add(DeviceSetting(DeviceSettingsCore.SETTING_ID_SONY_WIND, windPref))
            }

            if (matches && ready && SonyEngineManager.supportsFeature(s, HeadphoneFeature.UPSCALING)) {
                val dseePref = ActionSwitchPreference(
                    title = DeviceSettingsCore.dseeTitle(s.soundQualityState.dseeGeneration?.name),
                    summary = Lang.t(ctx, "高音质音频升频", "高音質音訊升頻", "Audio upscaling"),
                    icon = resolveMonoIcon(ctx, R.drawable.ic_dsee),
                    hasSwitch = true,
                    checked = s.upscalingEnabled == true,
                    isAllowedChangingState = true,
                )
                result.add(DeviceSetting(DeviceSettingsCore.SETTING_ID_SONY_DSEE, dseePref))
            }

            val isSonyTarget = targetAddress.isEmpty() || SonyDeviceMatcher.isSony(address = targetAddress) || matches
            if (isSonyTarget) {
                val launch = Intent().setClassName(ctx.packageName, "${ctx.packageName}.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val openPref = ActionSwitchPreference(
                    title = Lang.t(ctx, "打开 \"SonyEar\"", "開啟 \"SonyEar\"", "Open SonyEar"),
                    summary = Lang.t(ctx, "均衡器、手势与更多设置", "等化器、手勢與更多設定", "EQ, touch controls & more"),
                    icon = resolveMonoIcon(ctx, R.drawable.ic_headphones),
                    action = DeviceSettingIntentAction(launch),
                    hasSwitch = false,
                    checked = false,
                    isAllowedChangingState = true,
                )
                result.add(DeviceSetting(DeviceSettingsCore.SETTING_ID_SONY_OPEN_APP, openPref))
            }

            return result
        }

        private fun ensureDensityCache(density: Float) {
            if (cachedDensity != density) {
                cachedDensity = density
                cachedIcons = null
                cachedMonoIcons.clear()
            }
        }

        private fun resolveIcons(ctx: Context): List<Bitmap> {
            val density = ctx.resources.displayMetrics.density
            ensureDensityCache(density)
            val existing = cachedIcons
            if (existing != null) return existing
            val px = (24f * density).roundToInt().coerceAtLeast(48)
            val rendered = SonyAncModel.SUPPORTED_MODES.toList().mapNotNull { mode ->
                renderIconBitmap(ctx, SonyAncModel.modeIconRes(mode), px)
            }
            if (rendered.size == SonyAncModel.SUPPORTED_MODES.size) {
                cachedIcons = rendered
            }
            return rendered
        }

        private fun resolveMonoIcon(ctx: Context, resId: Int): Bitmap? {
            val density = ctx.resources.displayMetrics.density
            ensureDensityCache(density)
            cachedMonoIcons[resId]?.let { return it }
            val px = (24f * density).roundToInt().coerceAtLeast(48)
            return renderIconBitmap(ctx, resId, px)?.also { cachedMonoIcons[resId] = it }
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
