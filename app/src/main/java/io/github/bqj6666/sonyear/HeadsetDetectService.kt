package io.github.bqj6666.sonyear

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.sonypods.device.HeadsetRegistry
import dev.sonypods.device.SonyDeviceService

/**
 * Background monitor service running in the App process.
 * Uses a single connect/retry state machine (20s hard timeout, 30s backoff,
 * full-address + HeadsetRegistry alias check so dual-identity Sony LE Audio
 * devices never trigger false disconnect/reconnect storms).
 */
@SuppressLint("MissingPermission")
class HeadsetDetectService : Service() {
    private var connectInitiated = false
    private var attemptAddr: String? = null
    private var attemptAt = 0L
    private var backoffUntil = 0L
    private var failAddr: String? = null
    private var lastAudioSeen = HashSet<String>()

    private var receiver: HeadsetReceiver? = null
    private var registered = false
    private val handler = Handler(Looper.getMainLooper())
    private var a2dpProxy: BluetoothA2dp? = null
    private var headsetProxy: BluetoothHeadset? = null
    private var leAudioProxy: BluetoothProfile? = null
    private var createdAt = 0L
    @Volatile private var anyProxyBound = false
    private var idleTimeout = HeadsetIdleTimeout(SystemClock.elapsedRealtime())
    private var lastStartId = 0
    private var stopping = false

    private val pollTask = object : Runnable {
        override fun run() {
            if (stopping) return
            pollConnected()
            if (stopping) return
            handler.postDelayed(this, POLL_MS)
        }
    }

    private val immediatePollRunnable = Runnable {
        if (stopping) return@Runnable
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
    }

    private val sleepCheck = Runnable { updateIdle(false) }

    override fun onCreate() {
        super.onCreate()
        createdAt = SystemClock.elapsedRealtime()
        anyProxyBound = false
        RUNNING = true
        AppLog.init(this)
        SonyEngineManager.ensureStarted(this)
        AncBridge.bind(this)
        SonyDeviceMatcher.loadPersisted(this)
        runCatching { KeepAlive.ensure(this) }
        registerReceivers()
        bindProfiles()
        Log.i(TAG, "HeadsetDetectService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val manual = intent?.action == ACTION_MANUAL_CONTROL
        if (manual && KeepAlive.enabled(this)) KeepAlive.wake(this)
        val monitoring = KeepAlive.shouldRecover(this)
        if (!monitoring && !manual) {
            AliveReceiver.cancel(this)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        stopping = false
        RUNNING = true
        idleTimeout = HeadsetIdleTimeout(SystemClock.elapsedRealtime())
        updateIdle(false)
        if (intent?.action == ACTION_CONNECTION) pollConnected()
        if (stopping) return START_NOT_STICKY
        handler.removeCallbacks(pollTask)
        handler.postDelayed(pollTask, POLL_MS)
        if (monitoring) {
            AliveReceiver.scheduleNext(this)
        } else {
            AliveReceiver.cancel(this)
        }
        return if (monitoring) START_STICKY else START_NOT_STICKY
    }

    private fun scheduleImmediatePoll() {
        handler.removeCallbacks(pollTask)
        handler.removeCallbacks(immediatePollRunnable)
        handler.postDelayed(immediatePollRunnable, IMMEDIATE_POLL_DEBOUNCE_MS)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopping = true
        RUNNING = false
        if (!KeepAlive.enabled(this)) {
            AliveReceiver.cancel(this)
        }
        handler.removeCallbacksAndMessages(null)
        if (registered && receiver != null) {
            runCatching { unregisterReceiver(receiver) }
        }
        registered = false
        val adapter = adapter()
        a2dpProxy?.let { runCatching { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) } }
        headsetProxy?.let { runCatching { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, it) } }
        if (Build.VERSION.SDK_INT >= 33) {
            leAudioProxy?.let { runCatching { adapter?.closeProfileProxy(BluetoothProfile.LE_AUDIO, it) } }
        }
        if (sSharedA2dp === a2dpProxy) sSharedA2dp = null
        if (sSharedHeadset === headsetProxy) sSharedHeadset = null
        if (sSharedLeAudio === leAudioProxy) sSharedLeAudio = null
        a2dpProxy = null
        headsetProxy = null
        leAudioProxy = null
        super.onDestroy()
    }

    private fun adapter(): BluetoothAdapter? =
        (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun hasBtPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun bindProfiles() {
        val bt = adapter() ?: return
        if (!hasBtPermission()) return
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (stopping) {
                    runCatching { adapter()?.closeProfileProxy(profile, proxy) }
                    return
                }
                anyProxyBound = true
                when (profile) {
                    BluetoothProfile.A2DP -> {
                        a2dpProxy = proxy as? BluetoothA2dp
                        sSharedA2dp = proxy
                    }
                    BluetoothProfile.HEADSET -> {
                        headsetProxy = proxy as? BluetoothHeadset
                        sSharedHeadset = proxy
                    }
                    BluetoothProfile.LE_AUDIO -> {
                        leAudioProxy = proxy
                        sSharedLeAudio = proxy
                    }
                }
                scheduleImmediatePoll()
            }

            override fun onServiceDisconnected(profile: Int) {
                if (stopping) return
                when (profile) {
                    BluetoothProfile.A2DP -> {
                        if (sSharedA2dp === a2dpProxy) sSharedA2dp = null
                        a2dpProxy = null
                    }
                    BluetoothProfile.HEADSET -> {
                        if (sSharedHeadset === headsetProxy) sSharedHeadset = null
                        headsetProxy = null
                    }
                    BluetoothProfile.LE_AUDIO -> {
                        if (sSharedLeAudio === leAudioProxy) sSharedLeAudio = null
                        leAudioProxy = null
                    }
                }
            }
        }
        runCatching { bt.getProfileProxy(this, listener, BluetoothProfile.A2DP) }
        runCatching { bt.getProfileProxy(this, listener, BluetoothProfile.HEADSET) }
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { bt.getProfileProxy(this, listener, BluetoothProfile.LE_AUDIO) }
        }
    }

    private fun registerReceivers() {
        val r = HeadsetReceiver()
        val sysFilter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(HeadsetReceiver.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
            addAction(HeadsetReceiver.ACTION_BATTERY_LEVEL_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(r, sysFilter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(r, sysFilter)
        }
        receiver = r
        registered = true
    }

    private fun clearManualDisconnectedIfGone(connectedAddrs: Set<String>) {
        for (prev in lastAudioSeen) {
            val stillPresent = connectedAddrs.any { cur ->
                cur.equals(prev, ignoreCase = true) || SonyDeviceService.sameHeadset(prev, cur)
            }
            if (!stillPresent) {
                SonyEngineManager.clearManualDisconnected(prev)
            }
        }
    }

    private fun pollConnected() {
        if (!hasBtPermission()) {
            updateIdle(false)
            return
        }
        val bt = adapter()
        if (bt == null || !bt.isEnabled) {
            updateIdle(false)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val connectedSony = collectConnectedSonyDevices()
        val connectedAddrs = connectedSony.map { it.address.uppercase() }.toSet()

        if (connectedSony.isEmpty()) {
            if (!anyProxyBound && now - createdAt < PROXY_GRACE_MS) {
                Log.d(TAG, "waiting for Bluetooth profile proxies before clearing session")
                updateIdle(false)
                return
            }
            clearManualDisconnectedIfGone(connectedAddrs)
            val cur = SonyEngineManager.connectedAddress()
            val endpointDiag = SonyEngineManager.state.value.endpointDiagnostic != null
            if (cur != null && !endpointDiag &&
                (SonyEngineManager.isManualSession(cur) || SonyEngineManager.isConnectInFlight())
            ) {
                Log.d(TAG, "keeping manual/in-flight session for $cur while no audio profile is present")
                lastAudioSeen.clear()
                updateIdle(false)
                return
            }
            if (cur != null) {
                Log.i(TAG, "no Sony audio device present; clearing session for $cur")
                val curName = SonyEngineManager.connectedName()
                SonyEngineManager.disconnect()
                PopupGate.onDisconnected(cur, curName)
            }
            lastAudioSeen.clear()
            connectInitiated = false
            attemptAddr = null
            updateIdle(false)
            return
        }

        clearManualDisconnectedIfGone(connectedAddrs)
        updateIdle(true)

        val currentAddr = SonyEngineManager.connectedAddress()
        if (currentAddr != null) {
            val endpointDiag = SonyEngineManager.state.value.endpointDiagnostic != null
            if (endpointDiag) {
                Log.w(TAG, "current Sony link $currentAddr has endpoint diagnostic; disconnecting")
                val curName = SonyEngineManager.connectedName()
                SonyEngineManager.disconnect()
                PopupGate.onDisconnected(currentAddr, curName)
                connectInitiated = false
                attemptAddr = null
                failAddr = currentAddr.trim().uppercase()
                backoffUntil = now + BACKOFF_MS
                lastAudioSeen = HashSet(connectedAddrs)
                return
            }
            val stillPresent = isCurrentLinkStillPresent(currentAddr, connectedAddrs) ||
                SonyEngineManager.isManualSession(currentAddr)
            if (stillPresent) {
                connectInitiated = false
                attemptAddr = null
                failAddr = null
                backoffUntil = 0L
                lastAudioSeen = HashSet(connectedAddrs)
                return
            }
            Log.i(TAG, "current Sony link $currentAddr left snapshot=$connectedAddrs; disconnecting")
            val curName = SonyEngineManager.connectedName()
            SonyEngineManager.disconnect()
            PopupGate.onDisconnected(currentAddr, curName)
            connectInitiated = false
            attemptAddr = null
            lastAudioSeen = HashSet(connectedAddrs)
            return
        }

        if (SonyEngineManager.isOfficialHandoverActive()) {
            lastAudioSeen = HashSet(connectedAddrs)
            return
        }

        // Prefer a classic/control address over an LE-only identity when both appear.
        val target = connectedSony.firstOrNull { d ->
            val rec = HeadsetRegistry.recordFor(d.address)
            rec == null || !rec.isLeIdentity(d.address)
        } ?: connectedSony.first()
        val targetAddr = target.address.uppercase()
        val targetName = runCatching { target.name }.getOrNull()
        SonyDeviceMatcher.remember(this, targetAddr, targetName)

        if (SonyEngineManager.isManualDisconnected(targetAddr)) {
            lastAudioSeen = HashSet(connectedAddrs)
            return
        }
        val mig = SonyEngineManager.pendingTandemMigrationTarget()
        if (mig != null && !mig.equals(targetAddr, ignoreCase = true)) {
            lastAudioSeen = HashSet(connectedAddrs)
            return
        }
        if (SonyEngineManager.leAudioPairingTargets().any { it.equals(targetAddr, ignoreCase = true) }) {
            lastAudioSeen = HashSet(connectedAddrs)
            return
        }

        if (failAddr != null && failAddr != targetAddr) {
            failAddr = null
            backoffUntil = 0L
        }
        if (now < backoffUntil) {
            lastAudioSeen = HashSet(connectedAddrs)
            return
        }
        if (connectInitiated && attemptAddr == targetAddr) {
            if (!SonyEngineManager.isConnectInFlight() && SonyEngineManager.hasFailureSince(attemptAt)) {
                Log.w(TAG, "Tandem connect failed quickly for $targetAddr; backing off")
                connectInitiated = false
                attemptAddr = null
                failAddr = targetAddr
                backoffUntil = now + BACKOFF_MS
                lastAudioSeen = HashSet(connectedAddrs)
                return
            }
            if (now - attemptAt >= CONNECT_TIMEOUT_MS) {
                Log.w(TAG, "Tandem connect timed out for $targetAddr after ${CONNECT_TIMEOUT_MS}ms; backing off")
                connectInitiated = false
                attemptAddr = null
                failAddr = targetAddr
                backoffUntil = now + BACKOFF_MS
                SonyEngineManager.disconnect()
            }
            lastAudioSeen = HashSet(connectedAddrs)
            return
        }

        val triggerPopup = shouldTriggerPollPopup(targetAddr, connectedAddrs, lastAudioSeen)
        connectInitiated = true
        attemptAddr = targetAddr
        attemptAt = now
        AppLog.i(TAG, "auto-connecting Tandem to $targetName ($targetAddr)")
        SonyEngineManager.connect(targetAddr, targetName)
        if (triggerPopup) {
            PopupGate.tryShowConnectedDeferred(this, targetAddr, targetName)
        }
        lastAudioSeen = HashSet(connectedAddrs)
    }

    private fun collectConnectedSonyDevices(): List<BluetoothDevice> {
        val result = LinkedHashMap<String, BluetoothDevice>()
        fun addAll(list: List<BluetoothDevice>?) {
            list?.forEach { d ->
                val addr = d.address?.uppercase() ?: return@forEach
                if (SonyDeviceMatcher.isSony(d)) {
                    result.putIfAbsent(addr, d)
                }
            }
        }
        runCatching { addAll(a2dpProxy?.connectedDevices) }
        runCatching { addAll(headsetProxy?.connectedDevices) }
        runCatching { addAll(leAudioProxy?.connectedDevices) }
        return result.values.toList()
    }

    private fun updateIdle(connected: Boolean) {
        handler.removeCallbacks(sleepCheck)
        if (stopping) return
        val remaining = idleTimeout.remainingMs(
            SystemClock.elapsedRealtime(),
            connected,
            KeepAlive.enabled(this),
        ) ?: return
        if (remaining == 0L) {
            if (stopSelfResult(lastStartId)) {
                Log.i(TAG, "monitor idle lease expired")
                stopping = true
                RUNNING = false
                if (KeepAlive.enabled(this)) DeviceNotif.cancelAll(this)
                KeepAlive.markIdle(this)
            }
        } else {
            handler.postDelayed(sleepCheck, remaining)
        }
    }

    companion object {
        private const val TAG = "SonyEar/Service"
        private const val POLL_MS = 5_000L
        private const val PROXY_GRACE_MS = 3_000L
        private const val CONNECT_TIMEOUT_MS = 20_000L
        private const val BACKOFF_MS = 30_000L
        private const val IMMEDIATE_POLL_DEBOUNCE_MS = 50L

        const val ACTION_CONNECTION = "io.github.bqj6666.sonyear.ACTION_CONNECTION"
        const val ACTION_MANUAL_CONTROL = "io.github.bqj6666.sonyear.MANUAL_CONTROL"

        @JvmField @Volatile var RUNNING = false
        @JvmField var sSharedA2dp: BluetoothProfile? = null
        @JvmField var sSharedHeadset: BluetoothProfile? = null
        @JvmField var sSharedLeAudio: BluetoothProfile? = null

        @JvmStatic
        fun findSonyDeviceWithProxy(): BluetoothDevice? {
            return runCatching {
                sSharedA2dp?.connectedDevices?.firstOrNull { SonyDeviceMatcher.isSony(it) }
                    ?: sSharedHeadset?.connectedDevices?.firstOrNull { SonyDeviceMatcher.isSony(it) }
                    ?: sSharedLeAudio?.connectedDevices?.firstOrNull { SonyDeviceMatcher.isSony(it) }
            }.getOrNull()
        }

        internal fun shouldTriggerPollPopup(
            addr: String,
            audioAddrs: Set<String>,
            prevAudioAddrs: Set<String>,
        ): Boolean {
            val norm = addr.trim().uppercase()
            if (norm.isEmpty()) return false
            if (audioAddrs.none { it.trim().uppercase() == norm }) return false
            return prevAudioAddrs.none {
                it.trim().uppercase() == norm || SonyDeviceService.sameHeadset(it, norm)
            }
        }

        internal fun isCurrentLinkStillPresent(
            curAddr: String,
            nowAddresses: Set<String>,
        ): Boolean {
            val normCur = curAddr.trim().uppercase()
            if (nowAddresses.any { it.trim().uppercase() == normCur }) return true
            if (nowAddresses.any { SonyDeviceService.sameHeadset(normCur, it) }) return true
            val curRec = HeadsetRegistry.recordFor(normCur) ?: return false
            return nowAddresses.any { other ->
                val otherRec = HeadsetRegistry.recordFor(other.trim().uppercase())
                otherRec != null && otherRec.controlAddress == curRec.controlAddress &&
                    curRec.controlAddress != null
            }
        }
    }
}
