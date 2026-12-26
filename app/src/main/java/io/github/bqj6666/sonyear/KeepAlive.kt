package io.github.bqj6666.sonyear

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.util.Log

/**
 * Background monitor toggle and battery-optimization whitelist helper.
 */
object KeepAlive {
    private const val TAG = "SonyEar/KeepAlive"
    private const val SP_ASKED = "batt_whitelist_asked"
    private const val SP_IDLE = "monitor_idle"
    private const val SP_BG_HIDE = "bg_hide"
    private const val SP_LEGACY_HIDE_RECENTS = "hide_recents"

    @JvmStatic
    fun enabled(ctx: Context?): Boolean {
        val c = ctx ?: return false
        val sp = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        return sp.getBoolean("enable", true) && sp.getBoolean("auto_service", true)
    }

    @JvmStatic
    fun isBgHideEnabled(ctx: Context?): Boolean {
        val c = ctx ?: return false
        val sp = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        return if (sp.contains(SP_BG_HIDE)) {
            sp.getBoolean(SP_BG_HIDE, false)
        } else {
            sp.getBoolean(SP_LEGACY_HIDE_RECENTS, false)
        }
    }

    @JvmStatic
    fun setBgHideEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit()
            .putBoolean(SP_BG_HIDE, enabled)
            .remove(SP_LEGACY_HIDE_RECENTS)
            .commit()
    }

    @JvmStatic
    fun shouldRecover(ctx: Context): Boolean = enabled(ctx) &&
        !ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).getBoolean(SP_IDLE, false)

    @JvmStatic
    fun markIdle(ctx: Context) {
        ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit().putBoolean(SP_IDLE, true).apply()
        AliveReceiver.cancel(ctx)
    }

    @JvmStatic
    fun wake(ctx: Context) {
        ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit().putBoolean(SP_IDLE, false).apply()
    }

    @JvmStatic
    fun setEnabled(c: Context, enabled: Boolean) {
        c.getSharedPreferences("cfg", Context.MODE_PRIVATE).edit()
            .putBoolean("enable", enabled)
            .putBoolean("auto_service", enabled)
            .putBoolean(SP_IDLE, !enabled)
            .apply()
        if (enabled) {
            runCatching { c.startService(Intent(c, HeadsetDetectService::class.java)) }
                .onFailure { Log.w(TAG, "start monitor failed", it) }
        } else {
            AliveReceiver.cancel(c)
            runCatching { c.stopService(Intent(c, HeadsetDetectService::class.java)) }
                .onFailure { Log.w(TAG, "stop monitor failed", it) }
            SonyEngineManager.disconnect()
        }
    }

    @JvmStatic
    fun isWhitelisted(ctx: Context?): Boolean {
        val c = ctx ?: return false
        return try {
            val pm = c.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm != null && pm.isIgnoringBatteryOptimizations(c.packageName)
        } catch (_: Throwable) {
            true
        }
    }

    @JvmStatic
    fun ensure(ctx: Context?) {
        val c = ctx ?: return
        if (!shouldRecover(c)) {
            AliveReceiver.cancel(c)
            return
        }
        runCatching { AliveReceiver.scheduleNext(c) }
            .onFailure { Log.w(TAG, "schedule keepalive failed: $it") }
    }

    @JvmStatic
    fun requestWhitelistOnce(act: Activity?) {
        val a = act ?: return
        if (isWhitelisted(a)) return
        val sp = a.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        if (sp.getBoolean(SP_ASKED, false)) return
        sp.edit().putBoolean(SP_ASKED, true).apply()
        requestWhitelist(a)
    }

    @JvmStatic
    fun requestWhitelist(act: Activity?) {
        val a = act ?: return
        try {
            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            i.data = Uri.parse("package:" + a.packageName)
            a.startActivity(i)
        } catch (_: Throwable) {
            runCatching { a.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }
}
