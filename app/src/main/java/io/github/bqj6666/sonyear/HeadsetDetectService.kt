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
            handler.postDelayed(this, POLL_MS)
        }
    }

    private val sleepCheck = Runnable { updateIdle(false) }

    override fun onCreate() {
        super.onCreate()
        createdAt = SystemClock.elapsedRealtime()
        anyProxyBound = false
        RUNNING = true
        SonyEngineManager.ensureStarted(this)
        registerReceivers()
        bindProfiles()
        handler.post(pollTask)
        KeepAlive.ensure(this)
        Log.i(TAG, "HeadsetDetectService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        stopping = false
        RUNNING = true
        if (intent?.action == ACTION_MANUAL_CONTROL) {
            idleTimeout = HeadsetIdleTimeout(SystemClock.elapsedRealtime())
        }
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopping = true
        RUNNING = false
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
        a2dpProxy = null
        headsetProxy = null
        leAudioProxy = null
        sSharedA2dp = null
        sSharedHeadset = null
        sSharedLeAudio = null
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
                handler.post { pollConnected() }
            }

            override fun onServiceDisconnected(profile: Int) {
                when (profile) {
                    BluetoothProfile.A2DP -> {
                        a2dpProxy = null
                        sSharedA2dp = null
                    }
                    BluetoothProfile.HEADSET -> {
                        headsetProxy = null
                        sSharedHeadset = null
                    }
                    BluetoothProfile.LE_AUDIO -> {
                        leAudioProxy = null
                        sSharedLeAudio = null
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

    private fun pollConnected() {
        if (!hasBtPermission()) {
            updateIdle(false)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val connectedSony = collectConnectedSonyDevices()
        val connectedAddrs = connectedSony.map { it.address.uppercase() }.toSet()

        if (connectedSony.isEmpty()) {
            if (!anyProxyBound && now - createdAt < PROXY_GRACE_MS) {
                Log.d(TAG, "waiting for Bluetooth profile proxies before clearing session")
                return
            }
            val cur = SonyEngineManager.connectedAddress()
            if (cur != null) {
                Log.i(TAG, "no Sony audio device present; clearing session for $cur")
                SonyEngineManager.disconnect()
                PopupGate.onDisconnected(cur, SonyEngineManager.connectedName())
            }
            connectInitiated = false
            attemptAddr = null
            updateIdle(false)
            return
        }

        updateIdle(true)

        val currentAddr = SonyEngineManager.connectedAddress()
        if (currentAddr != null) {
            val stillPresent = isCurrentLinkStillPresent(currentAddr, connectedAddrs)
            if (stillPresent) {
                connectInitiated = false
                attemptAddr = null
                failAddr = null
                backoffUntil = 0L
                return
            }
            Log.i(TAG, "current Sony link $currentAddr left snapshot=$connectedAddrs; disconnecting")
            SonyEngineManager.disconnect()
            PopupGate.onDisconnected(currentAddr, SonyEngineManager.connectedName())
            connectInitiated = false
            attemptAddr = null
            return
        }

        if (SonyEngineManager.isOfficialHandoverActive()) {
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

        if (failAddr != null && failAddr != targetAddr) {
            failAddr = null
            backoffUntil = 0L
        }
        if (now < backoffUntil) {
            return
        }
        if (connectInitiated && attemptAddr == targetAddr) {
            if (now - attemptAt >= CONNECT_TIMEOUT_MS) {
                Log.w(TAG, "Tandem connect timed out for $targetAddr after ${CONNECT_TIMEOUT_MS}ms; backing off")
                connectInitiated = false
                attemptAddr = null
                failAddr = targetAddr
                backoffUntil = now + BACKOFF_MS
                SonyEngineManager.disconnect()
            }
            return
        }

        connectInitiated = true
        attemptAddr = targetAddr
        attemptAt = now
        AppLog.i(TAG, "auto-connecting Tandem to $targetName ($targetAddr)")
        SonyEngineManager.connect(targetAddr, targetName)
        PopupGate.tryShowConnectedDeferred(this, targetAddr, targetName)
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

        internal fun isCurrentLinkStillPresent(
            curAddr: String,
            nowAddresses: Set<String>,
        ): Boolean {
            val normCur = curAddr.trim().uppercase()
            if (nowAddresses.any { it.trim().uppercase() == normCur }) return true
            val curRec = HeadsetRegistry.recordFor(normCur) ?: return false
            return nowAddresses.any { other ->
                val otherRec = HeadsetRegistry.recordFor(other.trim().uppercase())
                otherRec != null && otherRec.controlAddress == curRec.controlAddress &&
                    curRec.controlAddress != null
            }
        }
    }
}
