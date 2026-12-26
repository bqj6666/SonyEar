package io.github.bqj6666.sonyear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Probes whether Root / LSPosed GMS hook is active.
 */
object EnvProbe {
    const val ACTION_FASTPAIR_PING = "io.github.bqj6666.sonyear.FASTPAIR_PING"
    const val ACTION_FASTPAIR_PONG = "io.github.bqj6666.sonyear.FASTPAIR_PONG"
    const val ACTION_SYSTEMUI_PING = "io.github.bqj6666.sonyear.SYSTEMUI_PING"
    const val ACTION_SYSTEMUI_PONG = "io.github.bqj6666.sonyear.SYSTEMUI_PONG"

    private const val PKG_GMS = "com.google.android.gms"
    private const val PKG_SYSTEM_UI = "com.android.systemui"
    private const val PING_TIMEOUT_MS = 10_000L
    private const val SYSUI_PING_TIMEOUT_MS = 2_000L
    private const val NEGATIVE_TTL_MS = 30_000L

    @Volatile private var sRooted: Boolean? = null
    @Volatile private var sHookActive: Boolean? = null
    @Volatile private var sHookActiveAt = 0L
    @Volatile private var sSystemUiHookActive: Boolean? = null
    private val probeLock = Any()

    private fun negativeExpired(): Boolean =
        SystemClock.elapsedRealtime() - sHookActiveAt >= NEGATIVE_TTL_MS

    @JvmStatic
    fun isRooted(): Boolean {
        sRooted?.let { return it }
        return detectRoot().also { sRooted = it }
    }

    private fun detectRoot(): Boolean {
        val dirs = ArrayList<String>()
        System.getenv("PATH")?.split(":")?.forEach { d ->
            if (d.isNotBlank()) dirs.add(d.trim())
        }
        dirs.addAll(listOf("/sbin", "/su/bin", "/system/bin", "/system/xbin", "/system/sbin", "/system/bin/magisk"))
        for (d in dirs) {
            runCatching {
                if (File(d, "su").exists() || File(d, "magisk").exists() ||
                    File(d, "magisk64").exists() || File(d, "ksud").exists() || File(d, "kp").exists()
                ) return true
            }
        }
        return false
    }

    @JvmStatic
    fun isFastPairHookActive(ctx: Context?): Boolean {
        sHookActive?.let { cached ->
            if (cached || !negativeExpired()) {
                if (cached && sSystemUiHookActive == null) {
                    sSystemUiHookActive = pingSystemUiHook(ctx)
                }
                return cached
            }
        }
        synchronized(probeLock) {
            sHookActive?.let { cached ->
                if (cached || !negativeExpired()) {
                    if (cached && sSystemUiHookActive == null) {
                        sSystemUiHookActive = pingSystemUiHook(ctx)
                    }
                    return cached
                }
            }
            val active = pingHook(ctx)
            sHookActive = active
            sHookActiveAt = SystemClock.elapsedRealtime()
            sSystemUiHookActive = pingSystemUiHook(ctx)
            return active
        }
    }

    @JvmStatic
    fun isSystemUiHookActive(ctx: Context?): Boolean {
        sSystemUiHookActive?.let { return it }
        return pingSystemUiHook(ctx).also { sSystemUiHookActive = it }
    }

    @JvmStatic
    fun systemUiHookActiveCached(): Boolean? = sSystemUiHookActive

    @JvmStatic
    fun hookActiveCached(): Boolean? {
        val v = sHookActive ?: return null
        if (v) return true
        return if (negativeExpired()) null else false
    }

    @JvmStatic
    fun retryHookProbe() {
        synchronized(probeLock) {
            sHookActive = null
            sHookActiveAt = 0L
            sSystemUiHookActive = null
        }
    }

    private fun pingHook(ctx: Context?): Boolean {
        if (ctx == null) return false
        val appCtx = ctx.applicationContext ?: ctx
        val t0 = SystemClock.elapsedRealtime()
        val got = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent?) {
                got.set(true)
                latch.countDown()
            }
        }
        var registered = false
        try {
            HookIpc.registerInternal(appCtx, receiver, IntentFilter(ACTION_FASTPAIR_PONG))
            registered = true
            appCtx.sendBroadcast(Intent(ACTION_FASTPAIR_PING).setPackage(PKG_GMS))
            latch.await(PING_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            AppLog.w("EnvProbe", "pingHook: ${t.message}")
        } finally {
            if (registered) runCatching { appCtx.unregisterReceiver(receiver) }
        }
        val waited = SystemClock.elapsedRealtime() - t0
        AppLog.i("EnvProbe", "hook probe result=${got.get()} waited=${waited}ms")
        return got.get()
    }

    private fun pingSystemUiHook(ctx: Context?): Boolean {
        if (ctx == null) return false
        val appCtx = ctx.applicationContext ?: ctx
        val t0 = SystemClock.elapsedRealtime()
        val got = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent?) {
                got.set(true)
                latch.countDown()
            }
        }
        var registered = false
        try {
            HookIpc.registerInternal(appCtx, receiver, IntentFilter(ACTION_SYSTEMUI_PONG))
            registered = true
            appCtx.sendBroadcast(Intent(ACTION_SYSTEMUI_PING).setPackage(PKG_SYSTEM_UI))
            latch.await(SYSUI_PING_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            AppLog.w("EnvProbe", "pingSystemUiHook: ${t.message}")
        } finally {
            if (registered) runCatching { appCtx.unregisterReceiver(receiver) }
        }
        val waited = SystemClock.elapsedRealtime() - t0
        AppLog.i("EnvProbe", "systemui probe result=${got.get()} waited=${waited}ms")
        return got.get()
    }

    @JvmStatic
    fun hookUsable(): Boolean = hookActiveCached() != false

    @JvmStatic
    fun runModeName(ctx: Context?): String {
        if (ctx == null) return ""
        val hook = hookActiveCached()
        return when {
            hook == null -> Lang.t(ctx, "检测中…", "檢測中…", "Detecting…")
            hook -> Lang.t(ctx, "LSPosed 增强模式", "LSPosed 增強模式", "LSPosed enhanced mode")
            else -> Lang.t(ctx, "无 Root 独立模式", "無 Root 獨立模式", "Standalone mode (no root)")
        }
    }

    @JvmStatic
    fun runModeDetail(ctx: Context?): String {
        if (ctx == null) return ""
        return when (hookActiveCached()) {
            true -> if (sSystemUiHookActive == true) {
                Lang.t(ctx, "GMS / 设置 / 系统界面集成已激活", "GMS / 設定 / 系統介面整合已啟用", "GMS, Settings & SystemUI integration active")
            } else {
                Lang.t(ctx, "GMS 与设置已激活（建议在 LSPosed 勾选系统界面）", "GMS 與設定已啟用（建議在 LSPosed 勾選系統介面）", "GMS & Settings active (enable SystemUI scope for full features)")
            }
            false -> Lang.t(ctx, "耳机控制可用；未启用系统弹窗/详情页集成", "耳機控制可用；未啟用系統彈窗/詳情頁整合", "Direct control works; system hooks inactive")
            null -> Lang.t(ctx, "正在探测 LSPosed 模块状态…", "正在探測 LSPosed 模組狀態…", "Probing LSPosed module status…")
        }
    }
}
