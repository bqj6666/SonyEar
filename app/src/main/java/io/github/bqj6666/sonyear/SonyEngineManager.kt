package io.github.bqj6666.sonyear

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.sonypods.config.CapabilityStorage
import dev.sonypods.config.CloudModelInfoStore
import dev.sonypods.data.DebugLogEntry
import dev.sonypods.data.SonyHeadphoneRepository
import dev.sonypods.data.SonyHeadphoneUiState
import dev.sonypods.device.SonyDeviceService
import dev.sonypods.headphones.HeadphoneAdapterRegistry
import dev.sonypods.headphones.HeadphoneFeature
import dev.sonypods.headphones.HeadphoneFormFactor
import dev.sonypods.protocol.ConnectionQualityMode
import dev.sonypods.protocol.EqPresetId
import dev.sonypods.protocol.GestureNoiseControlMode
import dev.sonypods.protocol.NoiseAdaptiveSensitivity
import dev.sonypods.protocol.NoiseControlMode
import dev.sonypods.protocol.SmartTalkingDetectionSensitivity
import dev.sonypods.protocol.SmartTalkingModeOutTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * App-process owner of [SonyHeadphoneRepository].
 * Coordinates state mirroring into [BatteryStore], [AncBridge], [DeviceNotif],
 * [AncTileService], [PopupGate], [SonyCloudImageManager], and [CtrlBus],
 * and manages optional official Sound Connect handover leases.
 */
object SonyEngineManager {
    private const val TAG = "SonyEar/Engine"
    private const val RELEASE_GRACE_MS = 2_000L
    const val ACTION_STATE_UPDATED = "io.github.bqj6666.sonyear.STATE_UPDATED"

    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val _state = MutableStateFlow(SonyHeadphoneUiState())
    val state: StateFlow<SonyHeadphoneUiState> = _state.asStateFlow()

    private val _debugLogs = MutableStateFlow<List<DebugLogEntry>>(emptyList())
    val debugLogs: StateFlow<List<DebugLogEntry>> = _debugLogs.asStateFlow()

    @Volatile private var appContext: Context? = null
    @Volatile private var repo: SonyHeadphoneRepository? = null
    @Volatile private var observing = false
    @Volatile private var lastBatteryBroadcastSig = ""
    @Volatile private var manualSessionAddr: String? = null
    @Volatile private var manualDisconnectedAddr: String? = null
    @Volatile private var lastFailureAtMs: Long = 0L
    @Volatile private var lastFailureReason: String? = null

    private val activeOfficialLeases = HashSet<String>()
    private val leaseDeaths = HashMap<String, Pair<IBinder, IBinder.DeathRecipient>>()
    private var pausedTargetAddress: String? = null
    private var pausedTargetName: String? = null
    private var resumeRunnable: Runnable? = null

    @JvmStatic
    fun ensureStarted(context: Context): SonyHeadphoneRepository {
        val ctx = context.applicationContext ?: context
        appContext = ctx
        AppLog.init(ctx)
        dev.sonypods.hook.Log.sink = { priority, tag, message ->
            when (priority) {
                Log.ERROR -> AppLog.e(tag, message)
                Log.WARN -> AppLog.w(tag, message)
                Log.INFO -> AppLog.i(tag, message)
                else -> AppLog.d(tag, message)
            }
        }
        AncBridge.bind(ctx)
        SonyDeviceMatcher.loadPersisted(ctx)

        val current = repo
        if (current != null) return current

        return synchronized(this) {
            repo ?: SonyHeadphoneRepository.getInstance(
                resourceContext = ctx,
                systemContext = ctx,
                remoteModelInfoReader = {
                    CloudModelInfoStore.readCachedJson(CloudModelInfoStore.preferences(ctx))
                },
                debugLogForwarder = { msg, kind ->
                    AppLog.d("Tandem/$kind", msg)
                },
            ).also { created ->
                runCatching { created.attachCapabilityStorage(CapabilityStorage(ctx)) }
                    .onFailure { Log.w(TAG, "attachCapabilityStorage failed", it) }
                repo = created
                startObserving(ctx, created)
            }
        }
    }

    private fun startObserving(ctx: Context, repository: SonyHeadphoneRepository) {
        if (observing) return
        observing = true
        scope.launch {
            repository.state.collect { snapshot ->
                _state.value = snapshot
                onSnapshot(ctx, snapshot)
            }
        }
        scope.launch {
            repository.debugLogs.collect { logs ->
                _debugLogs.value = logs
            }
        }
    }

    private fun onSnapshot(ctx: Context, s: SonyHeadphoneUiState) {
        if (s.permissionIssue != null && s.connectedDevice == null) {
            lastFailureAtMs = SystemClock.elapsedRealtime()
            lastFailureReason = s.permissionIssue
        }
        if (s.endpointDiagnostic != null) {
            lastFailureAtMs = SystemClock.elapsedRealtime()
            lastFailureReason = s.endpointDiagnostic.reason
        }
        if (s.connectedDevice == null && !isConnectInFlight()) {
            manualSessionAddr = null
        }

        val dev = s.connectedDevice
        val addr = dev?.address
        val name = dev?.name ?: s.deviceInfo.modelName
        if (addr != null) {
            SonyDeviceMatcher.remember(ctx, addr, name)
            val formStr = when (s.connectedProfile?.capabilities?.formFactor) {
                HeadphoneFormFactor.HEADSET -> BatteryStore.FORM_HEADSET
                HeadphoneFormFactor.TRUE_WIRELESS -> BatteryStore.FORM_TRUE_WIRELESS
                else -> BatteryStore.FORM_UNKNOWN
            }
            BatteryStore.updateFromSony(
                address = addr,
                formFactor = formStr,
                single = s.batteryState.single,
                left = s.batteryState.left,
                right = s.batteryState.right,
                cradle = s.batteryState.cradle,
            )
            // Push battery snapshot to GMS popup only when values change
            runCatching {
                val bat = BatteryStore.resolve(addr)
                val sig = "$addr|${bat.formFactor}|${bat.single}|${bat.left}|${bat.right}|${bat.cradle}|${bat.system}"
                if (sig != lastBatteryBroadcastSig) {
                    lastBatteryBroadcastSig = sig
                    ctx.sendBroadcast(
                        Intent(PopupGate.ACTION_FP_BATTERY_UPDATE)
                            .setPackage(PopupGate.PKG_GMS)
                            .putExtra("form_factor", bat.formFactor)
                            .putExtra("single", bat.single)
                            .putExtra("left", bat.left)
                            .putExtra("right", bat.right)
                            .putExtra("case", bat.cradle)
                            .putExtra("sys", bat.system)
                    )
                }
            }

            val supportsAnc = supportsFeature(s, HeadphoneFeature.NOISE_CONTROL)
            val ancStatus = when {
                !s.capabilitiesKnown -> AncBridge.STATUS_PROBING
                supportsAnc -> AncBridge.STATUS_SUPPORTED
                else -> AncBridge.STATUS_UNSUPPORTED
            }
            val uiMode = SonyAncModel.toUiMode(s.noiseControlState.controlMode)
            AncBridge.updateFromSonyState(uiMode, ancStatus)

            if (s.essentialValuesReady && s.endpointDiagnostic == null) {
                PopupGate.flushPendingIfReady(addr, name)
            }

            SonyCloudImageManager.onState(ctx, s) {
                repositoryOrNull()?.refreshModelImageCatalog()
            }
        } else {
            lastBatteryBroadcastSig = ""
            AncBridge.updateFromSonyState(-1, AncBridge.STATUS_PROBING)
        }

        DeviceNotif.update(ctx)
        AncTileService.requestRefresh(ctx)
        CtrlBus.postDcChanged()
        notifyUiChanged(ctx)
    }

    private fun notifyUiChanged(ctx: Context) {
        runCatching {
            ctx.sendBroadcast(Intent(ACTION_STATE_UPDATED).setPackage(ctx.packageName))
        }
    }

    fun repositoryOrNull(): SonyHeadphoneRepository? = repo

    fun isConnected(): Boolean = _state.value.let { it.connectedDevice != null && it.endpointDiagnostic == null }

    fun hasLiveTransport(): Boolean = repo?.hasLiveTransport() == true

    fun isConnectInFlight(): Boolean = repo?.isTandemConnectInFlight() == true

    fun pendingTandemMigrationTarget(): String? = repo?.pendingTandemMigrationTarget()

    fun leAudioPairingTargets(): Set<String> = repo?.leAudioPairingTargets().orEmpty()

    fun retryPendingTandem(reason: String) {
        repo?.retryPendingTandem(reason)
    }

    fun connectedAddress(): String? = _state.value.connectedDevice?.address

    fun connectedName(): String? =
        _state.value.connectedDevice?.name ?: _state.value.deviceInfo.modelName

    fun currentState(): SonyHeadphoneUiState = repo?.state?.value ?: _state.value

    fun supportsFeature(s: SonyHeadphoneUiState, feature: HeadphoneFeature): Boolean =
        s.connectedProfile?.supports(feature) == true

    fun canWriteFeature(s: SonyHeadphoneUiState, feature: HeadphoneFeature): Boolean =
        s.connectedProfile?.let { HeadphoneAdapterRegistry.canWrite(it, feature) } == true

    private fun matchesAddress(stored: String?, candidate: String?): Boolean {
        val a = stored?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return false
        val b = candidate?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return false
        return a == b || SonyDeviceService.sameHeadset(a, b)
    }

    fun connectManual(address: String, name: String? = null) {
        val norm = address.trim().uppercase().takeIf { it.isNotEmpty() }
        if (norm != null) {
            clearManualDisconnected(norm)
        }
        manualSessionAddr = norm
        lastFailureAtMs = 0L
        lastFailureReason = null
        connect(address, name)
    }

    fun disconnectManual() {
        manualDisconnectedAddr = connectedAddress()?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: manualSessionAddr
        manualSessionAddr = null
        disconnect()
    }

    fun isManualSession(address: String?): Boolean = matchesAddress(manualSessionAddr, address)

    fun isManualDisconnected(address: String?): Boolean = matchesAddress(manualDisconnectedAddr, address)

    fun clearManualDisconnected(address: String?) {
        if (address == null || matchesAddress(manualDisconnectedAddr, address)) {
            manualDisconnectedAddr = null
        }
    }

    fun hasFailureSince(sinceElapsedMs: Long): Boolean =
        lastFailureAtMs > 0L && lastFailureAtMs >= sinceElapsedMs

    fun connect(address: String, name: String? = null) {
        val ctx = appContext ?: return
        synchronized(activeOfficialLeases) {
            if (activeOfficialLeases.isNotEmpty() && handoverEnabled(ctx)) {
                pausedTargetAddress = address
                pausedTargetName = name
                Log.i(TAG, "connect deferred: official Sound Connect lease active")
                return
            }
        }
        val r = ensureStarted(ctx)
        r.connect(address, name)
    }

    fun disconnect() {
        val addr = connectedAddress()
        repo?.disconnect()
        if (addr != null) BatteryStore.clearDevice(addr)
        appContext?.let {
            DeviceNotif.cancelAll(it)
            AncTileService.requestRefresh(it)
        }
    }

    fun refreshBasics(force: Boolean = true) {
        repo?.refreshBasics(initial = force)
    }

    fun startScan() {
        val ctx = appContext ?: return
        ensureStarted(ctx).startScan()
    }

    fun stopScan() {
        repo?.stopScan()
    }

    fun isOfficialHandoverActive(): Boolean = synchronized(activeOfficialLeases) {
        activeOfficialLeases.isNotEmpty()
    }

    private fun handoverEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).getBoolean("feat_sc_handover", true)

    fun acquireOfficialLease(ctx: Context, leaseId: String, token: IBinder? = null) {
        if (!handoverEnabled(ctx)) return
        resumeRunnable?.let { mainHandler.removeCallbacks(it) }
        resumeRunnable = null
        val app = ctx.applicationContext ?: ctx
        val shouldDisconnect = synchronized(activeOfficialLeases) {
            if (token != null && leaseId !in leaseDeaths) {
                val recipient = IBinder.DeathRecipient {
                    Log.w(TAG, "Sound Connect binder died; releasing lease=$leaseId")
                    mainHandler.post { releaseOfficialLease(app, leaseId) }
                }
                val linked = runCatching { token.linkToDeath(recipient, 0) }.isSuccess
                if (linked) {
                    leaseDeaths[leaseId] = token to recipient
                } else {
                    Log.w(TAG, "Sound Connect lease token already dead; ignoring lease=$leaseId")
                    return
                }
            }
            val wasEmpty = activeOfficialLeases.isEmpty()
            activeOfficialLeases.add(leaseId)
            wasEmpty
        }
        if (shouldDisconnect) {
            pausedTargetAddress = connectedAddress()
            pausedTargetName = connectedName()
            Log.i(TAG, "yielding Tandem link to official Sound Connect (lease=$leaseId)")
            repo?.disconnect()
            CtrlBus.postDcChanged()
            notifyUiChanged(app)
        }
    }

    fun releaseOfficialLease(ctx: Context, leaseId: String) {
        val app = ctx.applicationContext ?: ctx
        val deathEntry: Pair<IBinder, IBinder.DeathRecipient>?
        val nowEmpty = synchronized(activeOfficialLeases) {
            deathEntry = leaseDeaths.remove(leaseId)
            activeOfficialLeases.remove(leaseId)
            activeOfficialLeases.isEmpty()
        }
        deathEntry?.let { (binder, recipient) ->
            runCatching { binder.unlinkToDeath(recipient, 0) }
        }
        if (!nowEmpty) return
        val targetAddr = pausedTargetAddress
        val targetName = pausedTargetName
        pausedTargetAddress = null
        pausedTargetName = null
        resumeRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            resumeRunnable = null
            if (!isOfficialHandoverActive() && targetAddr != null && handoverEnabled(app)) {
                Log.i(TAG, "resuming Tandem link after Sound Connect handover: $targetAddr")
                PopupGate.suppressNextPopup = true
                connect(targetAddr, targetName)
            }
        }
        resumeRunnable = r
        mainHandler.postDelayed(r, RELEASE_GRACE_MS)
    }

    fun formatDebugLogs(): String = _debugLogs.value.joinToString("\n") { "[${it.kind}] ${it.text}" }

    fun setNoiseControlMode(mode: NoiseControlMode) { repo?.setNoiseControlMode(mode) }
    fun setAmbientLevel(level: Int) { repo?.setAmbientLevel(level) }
    fun setAmbientVoiceMode(enabled: Boolean) { repo?.setAmbientVoiceMode(enabled) }
    fun setWindNoiseReduction(enabled: Boolean) { repo?.setWindNoiseReduction(enabled) }
    fun setSpeakToChatEnabled(enabled: Boolean) { repo?.setSpeakToChatEnabled(enabled) }
    fun setSpeakToChatSensitivity(s: SmartTalkingDetectionSensitivity) { repo?.setSpeakToChatSensitivity(s) }
    fun setSpeakToChatModeOutTime(t: SmartTalkingModeOutTime) { repo?.setSpeakToChatModeOutTime(t) }
    fun setNoiseAdaptive(enabled: Boolean) { repo?.setNoiseAdaptive(enabled) }
    fun setNoiseAdaptiveSensitivity(s: NoiseAdaptiveSensitivity) { repo?.setNoiseAdaptiveSensitivity(s) }
    fun setUpscalingEnabled(enabled: Boolean) { repo?.setUpscalingEnabled(enabled) }
    fun setConnectionQuality(mode: ConnectionQualityMode) { repo?.setConnectionQuality(mode) }
    fun setLeAudioEnabled(enabled: Boolean) { repo?.setLeAudioEnabled(enabled) }
    fun replyLeAudioAlert(positive: Boolean) { repo?.replyLeAudioAlert(positive) }
    fun setEqPreset(preset: EqPresetId) { repo?.setEqPreset(preset) }
    fun setClearBass(level: Int) { repo?.setClearBass(level) }
    fun setCustomEqBand(index: Int, level: Int) { repo?.setCustomEqBand(index, level) }
    fun resetCustomEqToFlat() { repo?.resetCustomEqToFlat() }
    fun setMultipointEnabled(enabled: Boolean) { repo?.setMultipointEnabled(enabled) }
    fun replyMultipointAlert(positive: Boolean) { repo?.replyMultipointAlert(positive) }
    fun setMultipointPairingMode(enabled: Boolean) { repo?.setMultipointPairingMode(enabled) }
    fun connectMultipointDevice(addr: String) { repo?.connectMultipointDevice(addr) }
    fun disconnectMultipointDevice(addr: String) { repo?.disconnectMultipointDevice(addr) }
    fun unpairMultipointDevice(addr: String) { repo?.unpairMultipointDevice(addr) }
    fun setFixedSource(addr: String) { repo?.setFixedSource(addr) }
    fun setSourceSwitchEnabled(enabled: Boolean) { repo?.setSourceSwitchEnabled(enabled) }
    fun setMusicHandOverEnabled(enabled: Boolean) { repo?.setMusicHandOverEnabled(enabled) }
    fun setGesturePreset(keyCode: Int, presetCode: Int) { repo?.setGesturePreset(keyCode, presetCode) }
    fun setGestureFunction(keyCode: Int, actionCode: Int, functionCode: Int) {
        repo?.setGestureFunction(keyCode, actionCode, functionCode)
    }
    fun setGestureAmbientModes(modes: Set<GestureNoiseControlMode>) { repo?.setGestureAmbientModes(modes) }
    fun setQuickAccessFunction(actionIndex: Int, functionCode: Int) {
        repo?.setQuickAccessFunction(actionIndex, functionCode)
    }
    fun powerOff() { repo?.powerOff() }
    fun startSafeListeningPoll() { repo?.startSafeListeningPoll() }
    fun stopSafeListeningPoll() { repo?.stopSafeListeningPoll() }
    fun playbackPrevious() { repo?.playbackPrevious() }
    fun playbackPlayPause() { repo?.playbackPlayPause() }
    fun playbackNext() { repo?.playbackNext() }
    fun setPlaybackVolume(volume: Int) { repo?.setPlaybackVolume(volume) }
    fun sendRawDebugHex(hex: String) { repo?.runDebugAction("raw", hex) }
}
