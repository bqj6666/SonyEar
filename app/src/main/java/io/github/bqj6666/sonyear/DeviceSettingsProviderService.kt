package io.github.bqj6666.sonyear

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Binder
import android.os.DeadObjectException
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import com.android.settingslib.bluetooth.devicesettings.ActionSwitchPreference
import com.android.settingslib.bluetooth.devicesettings.ActionSwitchPreferenceState
import com.android.settingslib.bluetooth.devicesettings.DeviceInfo
import com.android.settingslib.bluetooth.devicesettings.DeviceSetting
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingAction
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingId
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingIntentAction
import com.android.settingslib.bluetooth.devicesettings.DeviceSettingPendingIntentAction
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
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Implements AOSP 15 QPR2 / 16 / 17 IDeviceSettingsProviderService backing native
 * DEVICE_SETTING_ID_ANC, Ambient Voice/Wind/DSEE switches, Connection Quality, and Open SonyEar row.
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
            val callerUid = Binder.getCallingUid()
            HookIpc.enforceCaller(
                this@DeviceSettingsProviderService,
                allowSettings = true,
                allowSoundConnect = false,
                allowSystemUi = true,
            )
            val cb = callback ?: return
            val addr = device?.bluetoothAddress?.trim()?.uppercase().orEmpty()
            val ctx = appCtx ?: this@DeviceSettingsProviderService
            val token = Binder.clearCallingIdentity()
            try {
                val isSystemUi = HookIpc.isPackageUid(this@DeviceSettingsProviderService, callerUid, HookIpc.SYSTEM_UI)
                val entry = ListenerEntry(addr, cb, cb.asBinder(), isSystemUi = isSystemUi)
                listeners.removeAll { it.binder == entry.binder }
                listeners.add(entry)
                AppLog.i("DevSetProv", "register caller=${if (isSystemUi) "systemui" else "settings"} addr=$addr")
                // Queue an immediate forced push so DeviceSettingServiceConnection.waitUntilNonOptionalProviderReady() resolves.
                pushExecutor.execute { pushToListener(ctx, entry, force = true) }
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
            listeners.removeAll { it.binder == target }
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
                val s = SonyEngineManager.state.value
                val connAddr = s.connectedDevice?.address?.trim()?.uppercase()
                if (connAddr == null) return
                val reqName = if (!reqAddr.isNullOrEmpty() && reqAddr != connAddr) remoteNameFor(reqAddr) else null
                val connName = s.connectedDevice?.name ?: s.deviceInfo.modelName
                if (!DeviceSettingsCore.matchesDeviceAddress(reqAddr, connAddr, reqName, connName)) return
                val nowMs = SystemClock.elapsedRealtime()
                when (settingId) {
                    DeviceSettingId.DEVICE_SETTING_ID_ANC -> {
                        val toggle = params.preferenceState as? MultiTogglePreferenceState ?: return
                        val uiMode = DeviceSettingsCore.mapSelectedIndexToUiMode(toggle.state) ?: return
                        val ancSupported = SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_CONTROL)
                        val liveUiMode = SonyAncModel.toUiMode(s.noiseControlState.controlMode)
                        val decision = updateGuard.evaluateAncUpdate(
                            requestedUiMode = uiMode,
                            liveAncUiMode = liveUiMode,
                            ready = s.capabilitiesKnown,
                            ancSupported = ancSupported,
                            nowMs = nowMs,
                        )
                        if (!decision.accepted) {
                            logRejectedUpdate(settingId, "idx=${toggle.state}/ui=$uiMode", "ui=$liveUiMode", decision.reason, nowMs)
                            return
                        }
                        AppLog.i("DevSetProv", "accept id=$settingId idx=${toggle.state} ui=$uiMode live=$liveUiMode")
                        AncBridge.setAncMode(uiMode, "device-settings")
                    }
                    DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE -> {
                        val sw = params.preferenceState as? ActionSwitchPreferenceState ?: return
                        val liveAnc = SonyAncModel.toUiMode(s.noiseControlState.controlMode)
                        val ancSupported = SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_CONTROL)
                        val supportsAmbient = s.capabilitiesKnown &&
                            (SonyEngineManager.supportsFeature(s, HeadphoneFeature.AMBIENT_LEVEL) || ancSupported) &&
                            liveAnc == SonyAncModel.UI_MODE_AMBIENT
                        val liveVoice = s.noiseControlState.ambientVoiceMode
                        val decision = updateGuard.evaluateSwitchUpdate(
                            settingId = settingId,
                            requestedChecked = sw.checked,
                            liveChecked = liveVoice,
                            supported = supportsAmbient,
                            nowMs = nowMs,
                        )
                        if (!decision.accepted) {
                            logRejectedUpdate(settingId, sw.checked.toString(), "$liveVoice/anc=$liveAnc", decision.reason, nowMs)
                            return
                        }
                        AppLog.i("DevSetProv", "accept id=$settingId checked=${sw.checked} live=$liveVoice")
                        SonyControlBridge.setAmbientVoiceMode(sw.checked)
                    }
                    DeviceSettingsCore.SETTING_ID_SONY_WIND -> {
                        val sw = params.preferenceState as? ActionSwitchPreferenceState ?: return
                        val windSupported = s.capabilitiesKnown &&
                            s.connectedProfile?.capabilities?.supportsWindNoiseReduction == true
                        val liveWind = s.noiseControlState.windNoiseReduction
                        val decision = updateGuard.evaluateSwitchUpdate(
                            settingId = settingId,
                            requestedChecked = sw.checked,
                            liveChecked = liveWind,
                            supported = windSupported,
                            nowMs = nowMs,
                        )
                        if (!decision.accepted) {
                            logRejectedUpdate(settingId, sw.checked.toString(), liveWind.toString(), decision.reason, nowMs)
                            return
                        }
                        AppLog.i("DevSetProv", "accept id=$settingId checked=${sw.checked} live=$liveWind")
                        SonyControlBridge.setWindNoiseReduction(sw.checked)
                    }
                    DeviceSettingsCore.SETTING_ID_SONY_DSEE -> {
                        val sw = params.preferenceState as? ActionSwitchPreferenceState ?: return
                        val dseeSupported = s.capabilitiesKnown &&
                            SonyEngineManager.supportsFeature(s, HeadphoneFeature.UPSCALING)
                        val liveDsee = s.upscalingEnabled == true
                        val decision = updateGuard.evaluateSwitchUpdate(
                            settingId = settingId,
                            requestedChecked = sw.checked,
                            liveChecked = liveDsee,
                            supported = dseeSupported,
                            nowMs = nowMs,
                        )
                        if (!decision.accepted) {
                            logRejectedUpdate(settingId, sw.checked.toString(), liveDsee.toString(), decision.reason, nowMs)
                            return
                        }
                        AppLog.i("DevSetProv", "accept id=$settingId checked=${sw.checked} live=$liveDsee")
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
        private const val REQ_TOGGLE_CONN_QUALITY = 21004

        private data class ListenerEntry(
            val address: String,
            val listener: IDeviceSettingsListener,
            val binder: IBinder,
            val isSystemUi: Boolean = false,
            @Volatile var lastSignature: String? = null,
        )

        @Volatile private var appCtx: Context? = null
        private val listeners = CopyOnWriteArrayList<ListenerEntry>()
        private val pushExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "SonyEar-DevSetPush").apply { isDaemon = true }
        }
        @Volatile private var cachedDensity = 0f
        @Volatile private var cachedIcons: List<Bitmap>? = null
        private val cachedMonoIcons = ConcurrentHashMap<Int, Bitmap>()
        private val updateGuard = DeviceSettingsCore.UpdateGuard()
        @Volatile private var lastRejectLogMs = 0L

        private fun logRejectedUpdate(
            settingId: Int,
            req: String,
            live: String,
            reason: String,
            nowMs: Long,
        ) {
            if (nowMs - lastRejectLogMs < 400L) return
            lastRejectLogMs = nowMs
            AppLog.w("DevSetProv", "ignored id=$settingId req=$req live=$live reason=$reason")
        }

        @Suppress("DEPRECATION")
        @SuppressLint("MissingPermission")
        private fun remoteNameFor(addr: String): String? = runCatching {
            BluetoothAdapter.getDefaultAdapter()?.getRemoteDevice(addr)?.name
        }.getOrNull()

        @JvmStatic
        fun notifyStateChanged() {
            val ctx = appCtx ?: return
            if (listeners.isEmpty()) return
            pushExecutor.execute {
                for (entry in listeners) {
                    pushToListener(ctx, entry, force = false)
                }
            }
        }

        private fun pushToListener(ctx: Context, entry: ListenerEntry, force: Boolean) {
            if (!listeners.contains(entry)) return
            val s = SonyEngineManager.state.value
            val connAddr = s.connectedDevice?.address?.trim()?.uppercase()
            val reqName = if (entry.address.isNotEmpty() && entry.address != connAddr) {
                remoteNameFor(entry.address)
            } else null
            val connName = s.connectedDevice?.name ?: s.deviceInfo.modelName
            val matches = DeviceSettingsCore.matchesDeviceAddress(entry.address, connAddr, reqName, connName)
            val ready = matches && s.capabilitiesKnown
            val ancSupported = matches && SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_CONTROL)
            val ancUiMode = if (matches) SonyAncModel.toUiMode(s.noiseControlState.controlMode) else -1
            val supportsAmbient = matches && (SonyEngineManager.supportsFeature(s, HeadphoneFeature.AMBIENT_LEVEL) || ancSupported)
            val ambientVoice = s.noiseControlState.ambientVoiceMode
            val windSupported = matches && ready && s.connectedProfile?.capabilities?.supportsWindNoiseReduction == true
            val windOn = s.noiseControlState.windNoiseReduction
            val dseeSupported = matches && ready && SonyEngineManager.supportsFeature(s, HeadphoneFeature.UPSCALING)
            val dseeGen = s.soundQualityState.dseeGeneration?.name.orEmpty()
            val dseeOn = s.upscalingEnabled == true
            val cqSupported = matches && ready && SonyEngineManager.supportsFeature(s, HeadphoneFeature.CONNECTION_QUALITY)
            val cqMode = s.connectionQualityMode?.name.orEmpty()
            val cqEnabled = s.connectionQualityEnabled != false && !s.connectionQualitySwitching
            val cqSwitching = s.connectionQualitySwitching
            val isSonyTarget = entry.address.isEmpty() ||
                matches ||
                DeviceSettingsConfigService.isSonyAddressOrBondedName(ctx, entry.address, connAddr)
            val langTag = Lang.resolveKind(ctx).name

            val baseSig = DeviceSettingsCore.providerStateSignature(
                connected = matches,
                ready = ready,
                ancSupported = ancSupported,
                ancUiMode = ancUiMode,
                supportsAmbient = supportsAmbient,
                ambientVoice = ambientVoice,
                windSupported = windSupported,
                windOn = windOn,
                dseeSupported = dseeSupported,
                dseeGen = dseeGen,
                dseeOn = dseeOn,
                cqSupported = cqSupported,
                cqMode = cqMode,
                cqEnabled = cqEnabled,
                cqSwitching = cqSwitching,
                isSonyTarget = isSonyTarget,
                langTag = langTag,
            )
            val sig = "${if (entry.isSystemUi) "sysui" else "cfg"}|$baseSig"
            if (!force && sig == entry.lastSignature) return

            val settings = runCatching {
                buildSettingsFor(
                    ctx = ctx,
                    matches = matches,
                    ready = ready,
                    ancSupported = ancSupported,
                    ancUiMode = ancUiMode,
                    supportsAmbient = supportsAmbient,
                    ambientVoice = ambientVoice,
                    windSupported = windSupported,
                    windOn = windOn,
                    dseeSupported = dseeSupported,
                    dseeGen = dseeGen,
                    dseeOn = dseeOn,
                    cqSupported = cqSupported,
                    cqMode = cqMode,
                    cqEnabled = cqEnabled,
                    cqSwitching = cqSwitching,
                    isSonyTarget = isSonyTarget,
                    ancOnly = entry.isSystemUi,
                )
            }.getOrElse { err ->
                Log.w(TAG, "buildSettingsFor failed (force=$force): $err")
                if (force) emptyList() else return
            }

            try {
                val nowMs = SystemClock.elapsedRealtime()
                if (force) {
                    updateGuard.recordForceRegister(nowMs)
                }
                if (!matches) {
                    updateGuard.reset()
                } else {
                    if (settings.any { it.settingId == DeviceSettingId.DEVICE_SETTING_ID_ANC }) {
                        val effectiveAncMode = if (ready && ancUiMode in 0..2) ancUiMode else SonyAncModel.UI_MODE_OFF
                        updateGuard.recordAncPush(effectiveAncMode, nowMs)
                    }
                    updateGuard.recordSwitchPush(
                        DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE,
                        checked = ambientVoice,
                        present = ready && supportsAmbient && ancUiMode == SonyAncModel.UI_MODE_AMBIENT,
                        nowMs = nowMs,
                    )
                    updateGuard.recordSwitchPush(
                        DeviceSettingsCore.SETTING_ID_SONY_WIND,
                        checked = windOn,
                        present = windSupported,
                        nowMs = nowMs,
                    )
                    updateGuard.recordSwitchPush(
                        DeviceSettingsCore.SETTING_ID_SONY_DSEE,
                        checked = dseeOn,
                        present = dseeSupported,
                        nowMs = nowMs,
                    )
                }
                entry.listener.onDeviceSettingsChanged(settings)
                entry.lastSignature = sig
                AppLog.i(
                    "DevSetProv",
                    "push caller=${if (entry.isSystemUi) "systemui" else "settings"} force=$force matches=$matches ready=$ready anc=$ancUiMode ids=${settings.map { it.settingId }}",
                )
            } catch (err: DeadObjectException) {
                Log.d(TAG, "listener binder dead, pruning: $err")
                listeners.remove(entry)
            } catch (err: Throwable) {
                Log.w(TAG, "listener push failed (force=$force): $err")
                if (force) {
                    runCatching { entry.listener.onDeviceSettingsChanged(emptyList()) }
                }
            }
        }

        private fun buildSettingsFor(
            ctx: Context,
            matches: Boolean,
            ready: Boolean,
            ancSupported: Boolean,
            ancUiMode: Int,
            supportsAmbient: Boolean,
            ambientVoice: Boolean,
            windSupported: Boolean,
            windOn: Boolean,
            dseeSupported: Boolean,
            dseeGen: String,
            dseeOn: Boolean,
            cqSupported: Boolean,
            cqMode: String,
            cqEnabled: Boolean,
            cqSwitching: Boolean,
            isSonyTarget: Boolean,
            ancOnly: Boolean = false,
        ): List<DeviceSetting> {
            val result = ArrayList<DeviceSetting>(if (ancOnly) 1 else 6)

            val snapshot = DeviceSettingsCore.AncSnapshot(
                connected = matches,
                ready = ready,
                ancSupported = ancSupported,
                ancMode = ancUiMode,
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

            if (ancOnly) return result

            if (matches && ready && supportsAmbient && ancUiMode == SonyAncModel.UI_MODE_AMBIENT) {
                val voicePref = ActionSwitchPreference(
                    title = Lang.t(ctx, "关注人声", "關注人聲", "Focus on voice"),
                    summary = Lang.t(ctx, "环境声模式下增强人声", "環境聲模式下增強人聲", "Emphasize voices in ambient sound"),
                    icon = resolveMonoIcon(ctx, R.drawable.ic_voice),
                    hasSwitch = true,
                    checked = ambientVoice,
                    isAllowedChangingState = true,
                )
                result.add(DeviceSetting(DeviceSettingsCore.SETTING_ID_SONY_AMBIENT_VOICE, voicePref))
            }

            if (windSupported) {
                val windPref = ActionSwitchPreference(
                    title = Lang.t(ctx, "抗风噪", "抗風噪", "Wind noise reduction"),
                    summary = Lang.t(ctx, "降低户外风噪干扰", "降低戶外風噪干擾", "Reduce outdoor wind noise"),
                    icon = resolveMonoIcon(ctx, R.drawable.ic_air),
                    hasSwitch = true,
                    checked = windOn,
                    isAllowedChangingState = true,
                )
                result.add(DeviceSetting(DeviceSettingsCore.SETTING_ID_SONY_WIND, windPref))
            }

            if (dseeSupported) {
                val dseePref = ActionSwitchPreference(
                    title = DeviceSettingsCore.dseeTitle(dseeGen),
                    summary = Lang.t(ctx, "高音质音频升频", "高音質音訊升頻", "Audio upscaling"),
                    icon = resolveMonoIcon(ctx, R.drawable.ic_dsee),
                    hasSwitch = true,
                    checked = dseeOn,
                    isAllowedChangingState = true,
                )
                result.add(DeviceSetting(DeviceSettingsCore.SETTING_ID_SONY_DSEE, dseePref))
            }

            if (cqSupported) {
                val cqSummary = when {
                    cqSwitching -> Lang.t(ctx, "切换中…", "切換中…", "Switching…")
                    !cqEnabled -> Lang.t(ctx, "当前不可切换", "目前無法切換", "Unavailable")
                    else -> ControlPanel.connectionQualityLabel(ctx, cqMode)
                }
                val cqAction = if (cqEnabled) {
                    val dialogIntent = Intent(ctx, ConnectionQualityDialogActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val pi = PendingIntent.getActivity(
                        ctx,
                        REQ_TOGGLE_CONN_QUALITY,
                        dialogIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    DeviceSettingPendingIntentAction(pi)
                } else {
                    DeviceSettingAction.EMPTY_ACTION
                }
                val cqPref = ActionSwitchPreference(
                    title = Lang.t(ctx, "连接质量", "連線品質", "Connection quality"),
                    summary = cqSummary,
                    icon = resolveMonoIcon(ctx, R.drawable.ic_speed),
                    action = cqAction,
                    hasSwitch = false,
                    checked = false,
                    isAllowedChangingState = cqEnabled,
                )
                result.add(DeviceSetting(DeviceSettingsCore.SETTING_ID_SONY_CONN_QUALITY, cqPref))
            }

            if (isSonyTarget) {
                val launch = Intent().setClassName(ctx.packageName, "${ctx.packageName}.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val openPref = ActionSwitchPreference(
                    title = Lang.t(ctx, "打开“SonyEar”", "開啟「SonyEar」", "Open SonyEar"),
                    summary = Lang.t(ctx, "均衡器、手势与更多设置", "等化器、手勢與更多設定", "EQ, touch controls & more"),
                    icon = resolveMonoIcon(ctx, R.drawable.ic_open_in_new),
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
            val px = (24f * density).roundToInt().coerceIn(48, 72)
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
            val px = (24f * density).roundToInt().coerceIn(48, 72)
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
