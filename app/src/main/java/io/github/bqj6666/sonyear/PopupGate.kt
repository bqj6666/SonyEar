package io.github.bqj6666.sonyear

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Coordinates Fast Pair popup triggering for Sony headsets with:
 * - wait-until-ready or immediate timing
 * - configurable delay
 * - lock-screen & landscape suppression
 * - user-dismiss suppression per connection session
 * - native Fast Pair deduplication (for Sony models that already emit GMS Fast Pair natively)
 * - Sound Connect handover suppression
 */
object PopupGate {
    private const val TAG = "SonyEar/PopupGate"

    const val ACTION_FP_TRIGGER = "io.github.bqj6666.sonyear.FASTPAIR_TRIGGER"
    const val ACTION_FP_BATTERY_UPDATE = "io.github.bqj6666.sonyear.FASTPAIR_BATTERY_UPDATE"
    const val ACTION_FP_NATIVE_SHOWN = "io.github.bqj6666.sonyear.FASTPAIR_NATIVE_SHOWN"
    const val PKG_GMS = "com.google.android.gms"

    private const val CONNECT_POPUP_TIMEOUT_MS = 20_000L
    private const val NATIVE_DEDUP_WINDOW_MS = 30_000L

    private val handler = Handler(Looper.getMainLooper())
    private val connectedShown = HashSet<String>()
    private val userClosedKeys = HashSet<String>()
    private val nativeShownAt = HashMap<String, Long>()
    private val connectedNames = HashMap<String, String?>()

    private var appContext: Context? = null
    private var pendingAddr: String? = null
    private var pendingName: String? = null
    private var pendingActive = false
    private var pendingDelay: Runnable? = null

    @Volatile
    var suppressNextPopup: Boolean = false

    private val pendingTimeout = Runnable { onPendingTimeout() }

    private fun keyOf(address: String?, name: String?): String? =
        address?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: name?.takeIf { it.isNotEmpty() }

    private fun sp(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    private fun popupEnabled(c: Context): Boolean = sp(c).getBoolean("feat_popup", true)

    private fun waitReady(c: Context): Boolean = sp(c).getInt("popup_timing", 0) == 0

    private fun delaySec(c: Context): Int = sp(c).getInt("popup_delay", 0).coerceIn(0, 10)

    private fun skipLock(c: Context): Boolean = sp(c).getBoolean("popup_skip_lock", false)

    private fun skipLand(c: Context): Boolean = sp(c).getBoolean("popup_skip_land", false)

    private fun dedupNative(c: Context): Boolean = sp(c).getBoolean("feat_popup_dedup_native", true)

    private fun isLocked(c: Context): Boolean = try {
        val km = c.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        km?.isKeyguardLocked == true
    } catch (_: Throwable) {
        false
    }

    private fun isLandscape(c: Context): Boolean = try {
        c.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    @Synchronized
    fun onNativeFastPairShown(address: String?, name: String?) {
        val now = android.os.SystemClock.elapsedRealtime()
        keyOf(address, name)?.let { nativeShownAt[it] = now }
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { nativeShownAt[it] = now }
        cancelPending()
        val msg = "native Fast Pair shown for $name ($address); suppressing duplicate popup"
        Log.i(TAG, msg)
        AppLog.i(TAG, msg)
    }

    private fun wasNativeShownRecently(c: Context, address: String?, name: String?): Boolean {
        if (!dedupNative(c)) return false
        val now = android.os.SystemClock.elapsedRealtime()
        val keys = listOfNotNull(keyOf(address, name), name?.trim()?.takeIf { it.isNotEmpty() })
        return keys.any { k ->
            val at = nativeShownAt[k] ?: return@any false
            now - at < NATIVE_DEDUP_WINDOW_MS
        }
    }

    @JvmStatic
    @JvmOverloads
    @Synchronized
    fun tryShowConnectedDeferred(
        c: Context,
        address: String?,
        name: String?,
        serviceStarted: Boolean = true,
    ): Boolean {
        if (!popupEnabled(c)) return false
        if (suppressNextPopup) {
            suppressNextPopup = false
            val msg = "popup suppressed after Sound Connect handover"
            Log.i(TAG, msg)
            AppLog.i(TAG, msg)
            return false
        }
        if (!SonyDeviceMatcher.isSony(address = address, name = name)) return false
        val key = keyOf(address, name) ?: return false
        if (address != null) connectedNames[address.uppercase()] = name
        if (key in userClosedKeys || key in connectedShown) return false
        if (wasNativeShownRecently(c, address, name)) {
            connectedShown.add(key)
            val msg = "popup suppressed: native Fast Pair shown recently for $name ($address)"
            Log.i(TAG, msg)
            AppLog.i(TAG, msg)
            return false
        }

        appContext = c.applicationContext
        if (!waitReady(c) || !KeepAlive.enabled(c) || !serviceStarted) {
            connectedShown.add(key)
            schedulePopup(c.applicationContext, address, name)
            return true
        }

        pendingAddr = address
        pendingName = name
        pendingActive = true
        handler.removeCallbacks(pendingTimeout)
        handler.postDelayed(pendingTimeout, CONNECT_POPUP_TIMEOUT_MS)
        val msg = "deferred popup queued for $name ($address)"
        Log.i(TAG, msg)
        AppLog.i(TAG, msg)
        return true
    }

    @JvmStatic
    @Synchronized
    fun flushPendingIfReady(address: String?, name: String?) {
        if (!pendingActive) return
        val ctx = appContext ?: return
        val targetAddr = pendingAddr ?: address
        val targetName = pendingName ?: name
        pendingActive = false
        handler.removeCallbacks(pendingTimeout)
        val key = keyOf(targetAddr, targetName) ?: return
        if (key in userClosedKeys || wasNativeShownRecently(ctx, targetAddr, targetName)) return
        connectedShown.add(key)
        schedulePopup(ctx, targetAddr, targetName)
    }

    @Synchronized
    private fun onPendingTimeout() {
        if (!pendingActive) return
        val ctx = appContext ?: return
        val addr = pendingAddr
        val name = pendingName
        pendingActive = false
        pendingAddr = null
        pendingName = null
        val key = keyOf(addr, name) ?: return
        if (key in userClosedKeys || wasNativeShownRecently(ctx, addr, name)) return
        connectedShown.add(key)
        schedulePopup(ctx, addr, name)
    }

    private fun schedulePopup(ctx: Context, address: String?, name: String?) {
        cancelDelay()
        val sec = delaySec(ctx)
        if (sec <= 0) {
            emitPopup(ctx, address, name)
            return
        }
        var scheduled: Runnable? = null
        val r = Runnable {
            val fire = synchronized(this) {
                if (pendingDelay !== scheduled) false else {
                    pendingDelay = null
                    true
                }
            }
            if (fire) emitPopup(ctx, address, name)
        }
        scheduled = r
        pendingDelay = r
        handler.postDelayed(r, sec * 1000L)
    }

    private fun emitPopup(ctx: Context, address: String?, name: String?) {
        if (!popupEnabled(ctx)) return
        if (skipLock(ctx) && isLocked(ctx)) {
            val msg = "popup skipped: lock screen"
            Log.i(TAG, msg)
            AppLog.i(TAG, msg)
            return
        }
        if (skipLand(ctx) && isLandscape(ctx)) {
            val msg = "popup skipped: landscape"
            Log.i(TAG, msg)
            AppLog.i(TAG, msg)
            return
        }
        if (wasNativeShownRecently(ctx, address, name)) {
            val msg = "popup skipped: native Fast Pair already shown"
            Log.i(TAG, msg)
            AppLog.i(TAG, msg)
            return
        }
        val bat = BatteryStore.resolve(address)
        val intent = Intent(ACTION_FP_TRIGGER).apply {
            setPackage(PKG_GMS)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            putExtra("device_name", name ?: "Sony Headphones")
            putExtra("android.bluetooth.device.extra.ADDRESS", address ?: "")
            putExtra("battery_single", bat.single)
            putExtra("battery_left", bat.left)
            putExtra("battery_right", bat.right)
            putExtra("battery_case", bat.cradle)
            putExtra("form_factor", bat.formFactor)
            putExtra("battery_sys", bat.system)
        }
        runCatching { ctx.sendBroadcast(intent) }
            .onSuccess {
                val msg = "FASTPAIR_TRIGGER sent for $name ($address)"
                Log.i(TAG, msg)
                AppLog.i(TAG, msg)
            }
            .onFailure {
                val msg = "send FASTPAIR_TRIGGER failed: $it"
                Log.w(TAG, msg)
                AppLog.w(TAG, msg)
            }
    }

    @JvmStatic
    @Synchronized
    fun markUserClosed(address: String?, name: String?) {
        keyOf(address, name)?.let { userClosedKeys.add(it) }
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { userClosedKeys.add(it) }
        cancelPending()
        val msg = "user closed popup for $name ($address)"
        Log.i(TAG, msg)
        AppLog.i(TAG, msg)
    }

    @JvmStatic
    @Synchronized
    fun onDisconnected(address: String?, name: String?) {
        val norm = address?.trim()?.uppercase()
        val resolvedName = name ?: norm?.let { connectedNames[it] }
        if (norm != null) connectedNames.remove(norm)
        val keys = listOfNotNull(keyOf(address, resolvedName), resolvedName?.trim()?.takeIf { it.isNotEmpty() })
        keys.forEach { k ->
            connectedShown.remove(k)
            userClosedKeys.remove(k)
            nativeShownAt.remove(k)
        }
        cancelPending()
    }

    @JvmStatic
    @Synchronized
    fun cancelPending() {
        pendingActive = false
        handler.removeCallbacks(pendingTimeout)
        cancelDelay()
    }

    private fun cancelDelay() {
        pendingDelay?.let { handler.removeCallbacks(it) }
        pendingDelay = null
    }
}
