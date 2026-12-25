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

    private const val PKG_GMS = "com.google.android.gms"
    private const val PING_TIMEOUT_MS = 10_000L
    private const val NEGATIVE_TTL_MS = 30_000L

    @Volatile private var sRooted: Boolean? = null
    @Volatile private var sHookActive: Boolean? = null
    @Volatile private var sHookActiveAt = 0L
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
            if (cached || !negativeExpired()) return cached
        }
        synchronized(probeLock) {
            sHookActive?.let { cached ->
                if (cached || !negativeExpired()) return cached
            }
            val active = pingHook(ctx)
            sHookActive = active
            sHookActiveAt = SystemClock.elapsedRealtime()
            return active
        }
    }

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
            true -> Lang.t(ctx, "GMS 与系统设置集成已激活", "GMS 與系統設定整合已啟用", "GMS and Settings integration active")
            false -> Lang.t(ctx, "耳机控制可用；未启用系统弹窗/详情页集成", "耳機控制可用；未啟用系統彈窗/詳情頁整合", "Direct control works; system hooks inactive")
            null -> Lang.t(ctx, "正在探测 LSPosed 模块状态…", "正在探測 LSPosed 模組狀態…", "Probing LSPosed module status…")
        }
    }
}
