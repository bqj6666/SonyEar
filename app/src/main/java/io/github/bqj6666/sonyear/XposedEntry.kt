package io.github.bqj6666.sonyear

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import io.github.bqj6666.sonyear.hook.FastPairHookEntry
import io.github.bqj6666.sonyear.hook.HearableControlHook
import io.github.bqj6666.sonyear.hook.SoundConnectHandoverHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * libxposed API 102 entry point for SonyEar.
 *
 * Scopes:
 * - `com.google.android.gms`: Fast Pair popup (3-mode ANC + Sony artwork + native dedup) & Hearable Controls bridge
 * - `com.android.settings`: Connected Devices entry + Sony-only Bluetooth Details panel, real icon/ring header & native DeviceSettings
 * - `com.android.systemui`: Volume Panel ANC (DeviceSettings + Slice fallback) & real Bluetooth QS dialog icons
 * - `com.sony.songpal.mdr`: Optional official Sound Connect handover lease
 */
class XposedEntry : XposedModule() {
    private val fastPairHook = FastPairHookEntry()
    private val deviceInfoByPref = Collections.synchronizedMap(WeakHashMap<Any, Pair<String?, String?>>())
    private val origChildVisByRow = Collections.synchronizedMap(WeakHashMap<ViewGroup, List<Pair<View, Int>>>())
    private val inMetaHook = ThreadLocal<Boolean>()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var settingsCtx: Context? = null
    @Volatile private var lastDetailFrag: Any? = null
    @Volatile private var detailWatchedFrag: WeakReference<Any>? = null
    @Volatile private var pendingExtrasRunnable: Runnable? = null
    @Volatile private var pendingFallbackRunnable: Runnable? = null
    @Volatile private var detailObserver: ContentObserver? = null
    @Volatile private var detailObserverCtx: Context? = null
    @Volatile private var detailBtReceiver: BroadcastReceiver? = null
    @Volatile private var detailBtReceiverCtx: Context? = null
    @Volatile private var sourceSliceAttached = false
    @Volatile private var activeSliceController: Any? = null
    @Volatile private var activeSliceFrag: Any? = null
    @Volatile private var nativeDeviceSettingsTargeted = false
    @Volatile private var loggedNativeMeta = false
    @Volatile private var persistableBypassInstalled = false
    @Volatile private var metaHooksInstalled = false
    @Volatile private var cachedMetaSnapshot: BluetoothMetadataBridge.DeviceMetaSnapshot? = null
    @Volatile private var cachedMetaAtMs: Long = 0L
    @Volatile private var metaObserver: ContentObserver? = null
    @Volatile private var metaObserverCtx: Context? = null
    @Volatile private var wallpaperObserver: ContentObserver? = null
    @Volatile private var wallpaperObserverCtx: Context? = null
    @Volatile private var wallpaperSyncReceiver: BroadcastReceiver? = null
    @Volatile private var wallpaperSyncReceiverCtx: Context? = null
    private val wallpaperSyncing = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var lastWallpaperSyncAtMs: Long = 0L
    @Volatile private var activeAdvHeaderCtrl: WeakReference<Any>? = null
    @Volatile private var lastHeaderRefreshSig: String? = null
    private val persistedMetaStateByAddr = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    @Volatile private var loggedPersistMetaOk = false
    @Volatile private var loggedPersistMetaFail = false
    @Volatile private var systemUiPingReceiver: BroadcastReceiver? = null
    @Volatile private var systemUiPingCtx: Context? = null
    @Volatile private var appOnCreateHooked = false
    @Volatile private var sysUiReadyHandled = false
    @Volatile private var settingsWpHandled = false

    private fun xlog(msg: String) {
        Log.d(TAG, msg)
        runCatching { log(Log.INFO, TAG, msg) }
    }

    private fun cancelPendingDetailRunnables() {
        pendingExtrasRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingExtrasRunnable = null
        pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingFallbackRunnable = null
    }

    private fun isFragmentActive(frag: Any?): Boolean =
        frag != null &&
            HookHelper.callMethod(frag, "isAdded") == true &&
            HookHelper.callMethod(frag, "getView") != null

    private fun isSonyDevice(addr: String?, name: String?): Boolean {
        val snap = cachedMetaSnapshot
        return SonyDeviceMatcher.isSony(address = addr, name = name) ||
            (snap != null && BluetoothMetadataBridge.matchesConnected(addr, snap))
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        xlog("onModuleLoaded: process=${param.processName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        xlog("onPackageReady: ${param.packageName}")
        installFor(param.packageName, param.classLoader)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        xlog("onHotReloading: cleaning up")
        cancelPendingDetailRunnables()
        clearDetailWatch()
        clearMetaObserver()
        clearWallpaperObserver()
        clearWallpaperSyncReceiver()
        clearSystemUiPingReceiver()
        origChildVisByRow.clear()
        persistedMetaStateByAddr.clear()
        nativeDeviceSettingsTargeted = false
        loggedNativeMeta = false
        loggedPersistMetaOk = false
        loggedPersistMetaFail = false
        persistableBypassInstalled = false
        metaHooksInstalled = false
        appOnCreateHooked = false
        sysUiReadyHandled = false
        settingsWpHandled = false
        cachedMetaSnapshot = null
        cachedMetaAtMs = 0L
        activeAdvHeaderCtrl = null
        lastHeaderRefreshSig = null
        runCatching { stopActiveSliceController() }
        runCatching { fastPairHook.unregisterAllReceivers() }
        runCatching { HearableControlHook.shutdownForHotReload() }
        runCatching { SoundConnectHandoverHook.onHotReloading() }
        runCatching { DexKitLocator.releaseBridge() }
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        xlog("onHotReloaded: process=${param.processName} oldHooks=${param.oldHookHandles.size}")
        param.oldHookHandles.forEach { runCatching { it.unhook() } }
        val cl = targetClassLoader() ?: return
        runCatching { installFor(param.processName, cl) }
            .onFailure { xlog("onHotReloaded reinstall failed: $it") }
    }

    private fun targetClassLoader(): ClassLoader? = runCatching {
        currentApplicationContext()?.classLoader
    }.getOrNull()

    private fun currentApplicationContext(): Context? = runCatching {
        val at = Class.forName("android.app.ActivityThread")
        HookHelper.callStaticMethod(at, "currentApplication") as? Context
    }.getOrNull()

    private fun hasNativeDeviceSettings(cl: ClassLoader): Boolean = runCatching {
        Class.forName(
            "com.android.settingslib.bluetooth.devicesettings.data.repository.DeviceSettingServiceConnection",
            false,
            cl,
        )
        true
    }.getOrDefault(false)

    private fun installFor(name: String, cl: ClassLoader) {
        when {
            name.startsWith(HookIpc.SETTINGS) -> {
                if (name == HookIpc.SETTINGS) runCatching { hookSliceManager() }
                hookPersistableUriBypass()
                hookBluetoothDeviceMetadata(isSystemUi = false)
                hookDeviceSettingsMetadata(cl, isSystemUi = false)
                hookAdvancedHeaderRefresh(cl)
                hookSlicePreferenceGuard(cl)
                hookSettingsDashboard(cl)
                hookDevicePanelBind(cl)
                hookUpdatePreferenceOrder(cl)
                hookDetailProfileVisibility(cl)
                hookApplicationOnCreate(isSystemUi = false)
                currentApplicationContext()?.let { onSettingsReady(it) }
            }
            name.startsWith(HookIpc.SYSTEM_UI) -> {
                if (name == HookIpc.SYSTEM_UI) runCatching { hookSliceManager() }
                hookPersistableUriBypass()
                hookBluetoothDeviceMetadata(isSystemUi = true)
                hookDeviceSettingsMetadata(cl, isSystemUi = true)
                hookApplicationOnCreate(isSystemUi = true)
                currentApplicationContext()?.let { onSystemUiReady(it) }
            }
            name.startsWith(HookIpc.GMS) -> {
                fastPairHook.onGmsLoaded(this, cl)
            }
            name.startsWith(HookIpc.SOUND_CONNECT) -> {
                SoundConnectHandoverHook.onSoundConnectLoaded(this, cl)
            }
        }
    }

    private fun hookApplicationOnCreate(isSystemUi: Boolean) {
        if (appOnCreateHooked) return
        runCatching {
            val m = android.app.Application::class.java.getDeclaredMethod("onCreate")
            hook(m).intercept { chain ->
                val res = chain.proceed()
                val app = chain.thisObject as? Context
                if (app != null) {
                    if (isSystemUi) onSystemUiReady(app) else onSettingsReady(app)
                }
                res
            }
            appOnCreateHooked = true
        }.onFailure { xlog("hookApplicationOnCreate failed (systemUi=$isSystemUi): $it") }
    }

    private fun onSystemUiReady(ctx: Context) {
        if (sysUiReadyHandled) return
        sysUiReadyHandled = true
        val appCtx = ctx.applicationContext ?: ctx
        registerWallpaperSyncReceiver(appCtx)
        ensurePrivilegedWallpaperObserver(appCtx, isSystemUi = true)
        registerSystemUiPingReceiver(appCtx)
        triggerInitialWallpaperSync(appCtx, isSystemUi = true)
        xlog("SystemUI host ready (observers, wp-receiver & ping installed)")
    }

    private fun onSettingsReady(ctx: Context) {
        if (settingsWpHandled) return
        settingsWpHandled = true
        val appCtx = ctx.applicationContext ?: ctx
        ensurePrivilegedWallpaperObserver(appCtx, isSystemUi = false)
        triggerInitialWallpaperSync(appCtx, isSystemUi = false)
    }

    private fun triggerInitialWallpaperSync(appCtx: Context, isSystemUi: Boolean) {
        triggerWallpaperSync(appCtx, isSystemUi, ignoreThrottle = true)
    }

    private fun triggerWallpaperSync(appCtx: Context, isSystemUi: Boolean, ignoreThrottle: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!ignoreThrottle && lastWallpaperSyncAtMs > 0L && now >= lastWallpaperSyncAtMs &&
            (now - lastWallpaperSyncAtMs) < 1500L
        ) {
            return
        }
        if (!wallpaperSyncing.compareAndSet(false, true)) return
        lastWallpaperSyncAtMs = now
        Thread({
            try {
                syncStaticWallpaperFromPrivilegedHost(appCtx, isSystemUi)
            } catch (t: Throwable) {
                xlog("wallpaper sync failed (systemUi=$isSystemUi): $t")
            } finally {
                wallpaperSyncing.set(false)
            }
        }, if (isSystemUi) "SonyEar-SysUiWpSync" else "SonyEar-SetWpSync").apply { isDaemon = true }.start()
    }

    private fun registerWallpaperSyncReceiver(appCtx: Context) {
        if (wallpaperSyncReceiver != null) return
        val rcv = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent?) {
                val action = intent?.action ?: return
                ensurePrivilegedWallpaperObserver(appCtx, isSystemUi = true)
                val ignoreThrottle = action == AppBackground.ACTION_REQUEST_WALLPAPER_SYNC ||
                    action == Intent.ACTION_USER_UNLOCKED
                triggerWallpaperSync(appCtx, isSystemUi = true, ignoreThrottle = ignoreThrottle)
            }
        }
        val filter = IntentFilter().apply {
            addAction(AppBackground.ACTION_REQUEST_WALLPAPER_SYNC)
            addAction(Intent.ACTION_USER_UNLOCKED)
            addAction(Intent.ACTION_WALLPAPER_CHANGED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                appCtx.registerReceiver(rcv, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appCtx.registerReceiver(rcv, filter)
            }
            wallpaperSyncReceiver = rcv
            wallpaperSyncReceiverCtx = appCtx
            xlog("wallpaper sync receiver registered (SystemUI)")
        }.onFailure { xlog("registerWallpaperSyncReceiver failed: $it") }
    }

    private fun clearWallpaperSyncReceiver() {
        wallpaperSyncReceiver?.let { rcv ->
            runCatching { wallpaperSyncReceiverCtx?.unregisterReceiver(rcv) }
        }
        wallpaperSyncReceiver = null
        wallpaperSyncReceiverCtx = null
    }

    private fun registerSystemUiPingReceiver(appCtx: Context) {
        if (systemUiPingReceiver != null) return
        val rcv = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent?) {
                runCatching {
                    val pong = Intent(EnvProbe.ACTION_SYSTEMUI_PONG)
                        .setPackage(HookIpc.APP)
                        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    HookIpc.sendToApp(context, pong)
                }.onFailure { xlog("systemui pong failed: $it") }
            }
        }
        val filter = IntentFilter(EnvProbe.ACTION_SYSTEMUI_PING)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                appCtx.registerReceiver(rcv, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appCtx.registerReceiver(rcv, filter)
            }
            systemUiPingReceiver = rcv
            systemUiPingCtx = appCtx
        }.onFailure { xlog("registerSystemUiPingReceiver failed: $it") }
    }

    private fun clearSystemUiPingReceiver() {
        systemUiPingReceiver?.let { rcv ->
            runCatching { systemUiPingCtx?.unregisterReceiver(rcv) }
        }
        systemUiPingReceiver = null
        systemUiPingCtx = null
    }

    private fun hookPersistableUriBypass() {
        if (persistableBypassInstalled) return
        runCatching {
            val crCls = Class.forName("android.content.ContentResolver")
            val m = crCls.getDeclaredMethod(
                "takePersistableUriPermission",
                Uri::class.java,
                Int::class.javaPrimitiveType,
            )
            hook(m).intercept { chain ->
                val uri = chain.args.getOrNull(0) as? Uri
                if (uri?.authority == PrefsProvider.AUTHORITY) {
                    return@intercept HookGuard.nullSafe(chain)
                }
                chain.proceed()
            }
            persistableBypassInstalled = true
            xlog("hookPersistableUriBypass installed")
        }.onFailure { xlog("hookPersistableUriBypass failed: $it") }
    }

    private fun ensureMetaObserver(ctx: Context) {
        if (metaObserver != null) return
        val appCtx = ctx.applicationContext ?: ctx
        val obs = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                cachedMetaAtMs = 0L
                val ctrl = activeAdvHeaderCtrl?.get() ?: return
                if (!isFragmentActive(lastDetailFrag)) return
                val snap = getCachedMetaSnapshot(appCtx) ?: return
                val sig = BluetoothMetadataBridge.headerRefreshSignature(snap)
                if (sig == lastHeaderRefreshSig) return
                lastHeaderRefreshSig = sig
                mainHandler.post {
                    runCatching { HookHelper.callMethod(ctrl, "refresh") }
                }
            }
        }
        runCatching {
            appCtx.contentResolver.registerContentObserver(Uri.parse(PrefsProvider.DC_CMD_URI), false, obs)
            metaObserver = obs
            metaObserverCtx = appCtx
        }
    }

    private fun clearMetaObserver() {
        metaObserver?.let { obs ->
            runCatching { metaObserverCtx?.contentResolver?.unregisterContentObserver(obs) }
        }
        metaObserver = null
        metaObserverCtx = null
    }

    private fun clearWallpaperObserver() {
        wallpaperObserver?.let { obs ->
            runCatching { wallpaperObserverCtx?.contentResolver?.unregisterContentObserver(obs) }
        }
        wallpaperObserver = null
        wallpaperObserverCtx = null
    }

    private fun ensurePrivilegedWallpaperObserver(ctx: Context, isSystemUi: Boolean) {
        if (wallpaperObserver != null) return
        val appCtx = ctx.applicationContext ?: ctx
        val obs = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (lastWallpaperSyncAtMs > 0L && now >= lastWallpaperSyncAtMs && (now - lastWallpaperSyncAtMs) < 1500L) {
                    return
                }
                if (!wallpaperSyncing.compareAndSet(false, true)) return
                lastWallpaperSyncAtMs = now
                Thread({
                    try {
                        syncStaticWallpaperFromPrivilegedHost(appCtx, isSystemUi)
                    } catch (t: Throwable) {
                        xlog("privileged wallpaper sync failed (systemUi=$isSystemUi): $t")
                    } finally {
                        wallpaperSyncing.set(false)
                    }
                }, if (isSystemUi) "SonyEar-SysUiWpSync" else "SonyEar-SetWpSync").apply { isDaemon = true }.start()
            }
        }
        runCatching {
            appCtx.contentResolver.registerContentObserver(Uri.parse(PrefsProvider.WALLPAPER_SYNC_URI), false, obs)
            wallpaperObserver = obs
            wallpaperObserverCtx = appCtx
            xlog("wallpaper observer installed (systemUi=$isSystemUi)")
        }
    }

    private fun syncStaticWallpaperFromPrivilegedHost(appCtx: Context, isSystemUi: Boolean) {
        val bgMode = runCatching {
            appCtx.contentResolver.query(
                Uri.parse("content://${PrefsProvider.AUTHORITY}/bg_mode"),
                null, null, null, null,
            )?.use { cur ->
                if (cur.moveToFirst()) cur.getInt(cur.getColumnIndexOrThrow("_value")) else -1
            } ?: -1
        }.getOrDefault(-1)
        if (bgMode != AppBackground.MODE_WALLPAPER) return

        val wm = runCatching { android.app.WallpaperManager.getInstance(appCtx) }.getOrNull() ?: return
        val isLive = wm.wallpaperInfo != null
        val wpId = runCatching { wm.getWallpaperId(android.app.WallpaperManager.FLAG_SYSTEM) }.getOrDefault(0)
        val cacheUri = Uri.parse(PrefsProvider.WALLPAPER_CACHE_URI)

        if (isLive) {
            if (!isSystemUi) return
            val wroteLive = writeLiveWallpaperSnapshot(appCtx, cacheUri)
            if (!wroteLive) {
                xlog("live wallpaper snapshot capture returned empty/failed (systemUi=true)")
                return
            }
            val commitUri = Uri.parse(PrefsProvider.WALLPAPER_COMMIT_URI).buildUpon()
                .appendQueryParameter("wpId", wpId.toString())
                .appendQueryParameter("live", "1")
                .build()
            runCatching {
                appCtx.contentResolver.query(commitUri, null, null, null, null)?.close()
            }.onFailure { xlog("live wallpaper commit failed: $it") }
            xlog("pushed live wallpaper snapshot (systemUi=true wpId=$wpId)")
            return
        }

        val wrote = runCatching {
            val userId = android.os.Process.myUid() / 100000
            val pfd = runCatching { wm.getWallpaperFile(android.app.WallpaperManager.FLAG_SYSTEM) }.getOrNull()
                ?: runCatching {
                    val m = wm.javaClass.getMethod(
                        "getWallpaperFile",
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType,
                    )
                    m.invoke(wm, android.app.WallpaperManager.FLAG_SYSTEM, userId, false) as? android.os.ParcelFileDescriptor
                }.getOrNull()
            if (pfd != null) {
                copyPfdToUri(appCtx, pfd, cacheUri)
            } else {
                var copiedFromFile = false
                if (!isSystemUi) {
                    for (path in AppBackground.rootWallpaperCandidatePaths(userId)) {
                        val f = java.io.File(path)
                        if (f.isFile && f.canRead() && AppBackground.isValidExternalWallpaperSize(f.length())) {
                            copiedFromFile = copyStreamToUri(appCtx, f.inputStream(), cacheUri)
                            if (copiedFromFile) break
                        }
                    }
                }
                if (copiedFromFile) {
                    true
                } else {
                    val d = runCatching { wm.drawable ?: wm.peekDrawable() }.getOrNull()
                        ?: if (wpId <= 0) runCatching { wm.builtInDrawable }.getOrNull() else null
                    if (d != null) drawableToJpegUri(appCtx, d, cacheUri) else false
                }
            }
        }.onFailure {
            xlog("static wallpaper read failed (systemUi=$isSystemUi wpId=$wpId): $it")
        }.getOrDefault(false)

        if (!wrote) {
            xlog("static wallpaper snapshot unavailable (systemUi=$isSystemUi wpId=$wpId)")
            return
        }
        val commitUri = Uri.parse(PrefsProvider.WALLPAPER_COMMIT_URI).buildUpon()
            .appendQueryParameter("wpId", wpId.toString())
            .appendQueryParameter("live", "0")
            .build()
        runCatching {
            appCtx.contentResolver.query(commitUri, null, null, null, null)?.close()
        }.onFailure { xlog("static wallpaper commit failed: $it") }
        xlog("pushed static wallpaper snapshot (systemUi=$isSystemUi wpId=$wpId)")
    }

    private fun copyPfdToUri(ctx: Context, pfd: android.os.ParcelFileDescriptor, dst: Uri): Boolean =
        copyStreamToUri(ctx, android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd), dst)

    private fun copyStreamToUri(ctx: Context, inputStream: java.io.InputStream, dst: Uri): Boolean =
        inputStream.use { input ->
            ctx.contentResolver.openOutputStream(dst, "wt")?.use { out ->
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > AppBackground.MAX_EXTERNAL_WALLPAPER_BYTES) return@use false
                    out.write(buf, 0, n)
                }
                out.flush()
                total > 0L
            } ?: false
        }

    private fun drawableToJpegUri(
        ctx: Context,
        drawable: android.graphics.drawable.Drawable,
        dst: Uri,
        maxDim: Int = 1920,
    ): Boolean {
        var owns = false
        val bmp: android.graphics.Bitmap = if (drawable is android.graphics.drawable.BitmapDrawable &&
            drawable.bitmap != null && !drawable.bitmap.isRecycled
        ) {
            val raw = drawable.bitmap
            val isHw = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                raw.config == android.graphics.Bitmap.Config.HARDWARE
            val soft = if (isHw) {
                runCatching { raw.copy(android.graphics.Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return false
            } else {
                raw
            }
            if (soft !== raw) owns = true
            val curMax = maxOf(soft.width, soft.height)
            if (curMax > maxDim) {
                val r = maxDim.toFloat() / curMax.toFloat()
                val scaled = android.graphics.Bitmap.createScaledBitmap(
                    soft,
                    Math.max(1, Math.round(soft.width * r)),
                    Math.max(1, Math.round(soft.height * r)),
                    true,
                )
                if (owns && scaled !== soft) runCatching { soft.recycle() }
                owns = scaled !== raw
                scaled
            } else {
                soft
            }
        } else {
            val w = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else maxDim
            val h = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else maxDim
            val curMax = maxOf(w, h)
            val r = if (curMax > maxDim) maxDim.toFloat() / curMax.toFloat() else 1f
            val dstW = Math.max(1, Math.round(w * r))
            val dstH = Math.max(1, Math.round(h * r))
            val out = android.graphics.Bitmap.createBitmap(dstW, dstH, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)
            drawable.setBounds(0, 0, dstW, dstH)
            drawable.draw(canvas)
            owns = true
            out
        }
        return try {
            ctx.contentResolver.openOutputStream(dst, "wt")?.use { out ->
                val ok = bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
                out.flush()
                ok
            } ?: false
        } finally {
            if (owns) runCatching { bmp.recycle() }
        }
    }

    private fun writeLiveWallpaperSnapshot(appCtx: Context, dst: Uri): Boolean {
        val shot = captureLiveWallpaperBitmap(appCtx) ?: return false
        return try {
            appCtx.contentResolver.openOutputStream(dst, "wt")?.use { out ->
                val ok = shot.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
                out.flush()
                ok
            } ?: false
        } finally {
            runCatching { shot.recycle() }
        }
    }

    private fun captureLiveWallpaperBitmap(appCtx: Context): android.graphics.Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        var mirror: android.view.SurfaceControl? = null
        var holder: android.view.SurfaceControl? = null
        var rawShot: android.graphics.Bitmap? = null
        return try {
            val wmgCls = Class.forName("android.view.WindowManagerGlobal")
            val wmg = wmgCls.getMethod("getInstance").invoke(null) ?: return null
            val displayId = runCatching {
                @Suppress("DEPRECATION")
                appCtx.display?.displayId ?: 0
            }.getOrDefault(0)
            mirror = wmgCls.getMethod("mirrorWallpaperSurface", Int::class.javaPrimitiveType)
                .invoke(wmg, displayId) as? android.view.SurfaceControl ?: return null
            holder = android.view.SurfaceControl.Builder().setName("SonyEarWpCapture").build()
            val tx = android.view.SurfaceControl.Transaction()
                .reparent(mirror, holder)
                .setLayer(mirror, 0)
            try {
                android.view.SurfaceControl.Transaction::class.java
                    .getMethod("apply", Boolean::class.javaPrimitiveType)
                    .invoke(tx, true)
            } catch (_: ReflectiveOperationException) {
                tx.apply()
            }
            Thread.sleep(150L)

            val dm = appCtx.resources.displayMetrics
            val w = dm.widthPixels.coerceAtLeast(1)
            val h = dm.heightPixels.coerceAtLeast(1)
            val scale = minOf(1f, 720f / maxOf(w, h).toFloat())
            val rect = android.graphics.Rect(0, 0, w, h)
            val scCls = runCatching { Class.forName("android.window.ScreenCaptureInternal") }
                .getOrElse { Class.forName("android.window.ScreenCapture") }
            val captureMethod = scCls.getMethod(
                "captureLayers",
                android.view.SurfaceControl::class.java,
                android.graphics.Rect::class.java,
                Float::class.javaPrimitiveType,
            )
            val buffer = captureMethod.invoke(null, holder, rect, scale) ?: return null
            rawShot = buffer.javaClass.getMethod("asBitmap").invoke(buffer) as? android.graphics.Bitmap
                ?: return null
            val soft = rawShot.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return null
            val grid = 16
            val samples = IntArray(grid * grid)
            val maxX = (soft.width - 1).coerceAtLeast(0)
            val maxY = (soft.height - 1).coerceAtLeast(0)
            var idx = 0
            for (gy in 0 until grid) {
                val py = if (grid > 1) gy * maxY / (grid - 1) else 0
                for (gx in 0 until grid) {
                    val px = if (grid > 1) gx * maxX / (grid - 1) else 0
                    samples[idx++] = soft.getPixel(px, py)
                }
            }
            if (!AppBackground.isSnapshotMeaningful(samples)) {
                soft.recycle()
                return null
            }
            soft
        } catch (t: Throwable) {
            xlog("captureLiveWallpaperBitmap failed: $t")
            null
        } finally {
            runCatching { rawShot?.recycle() }
            if (holder != null) {
                runCatching { android.view.SurfaceControl.Transaction().reparent(holder, null).apply() }
            }
            runCatching { mirror?.release() }
            runCatching { holder?.release() }
        }
    }

    private fun getCachedMetaSnapshot(ctx: Context): BluetoothMetadataBridge.DeviceMetaSnapshot? {
        val now = android.os.SystemClock.elapsedRealtime()
        val cur = cachedMetaSnapshot
        if (cur != null && cachedMetaAtMs > 0L && now >= cachedMetaAtMs && (now - cachedMetaAtMs) < META_CACHE_TTL_MS) {
            return cur
        }
        val fetched = fetchMetaSnapshot(ctx) ?: return cur
        cachedMetaSnapshot = fetched
        cachedMetaAtMs = now
        return fetched
    }

    private fun syncPersistedFastPairMetadata(dev: BluetoothDevice, officialEnabled: Boolean, original: ByteArray?) {
        val addr = runCatching { dev.address?.trim()?.uppercase() }.getOrNull() ?: return
        val updated = BluetoothMetadataBridge.buildPersistedFastPairFields(original, addr, officialEnabled)
        if (updated == null) {
            persistedMetaStateByAddr[addr] = officialEnabled
            return
        }
        if (persistedMetaStateByAddr[addr] == officialEnabled) return
        runCatching {
            val m = BluetoothDevice::class.java.getDeclaredMethod(
                "setMetadata",
                Int::class.javaPrimitiveType,
                ByteArray::class.java,
            )
            m.isAccessible = true
            val ok = m.invoke(dev, BluetoothMetadataBridge.METADATA_FAST_PAIR_CUSTOMIZED_FIELDS, updated) as? Boolean
            if (ok == true) {
                persistedMetaStateByAddr[addr] = officialEnabled
                if (!loggedPersistMetaOk) {
                    loggedPersistMetaOk = true
                    xlog("persisted DeviceSettings metadata(25) for $addr (official=$officialEnabled)")
                }
            }
        }.onFailure { err ->
            if (!loggedPersistMetaFail) {
                loggedPersistMetaFail = true
                xlog("persist metadata(25) failed for $addr: $err")
            }
        }
    }

    private fun hookBluetoothDeviceMetadata(isSystemUi: Boolean) {
        if (metaHooksInstalled) return
        runCatching {
            val getMetaM = BluetoothDevice::class.java.getDeclaredMethod("getMetadata", Int::class.javaPrimitiveType)
            hook(getMetaM).intercept { chain ->
                val key = chain.args.getOrNull(0) as? Int ?: return@intercept chain.proceed()
                val relevant = key == BluetoothMetadataBridge.METADATA_MAIN_ICON ||
                    key == BluetoothMetadataBridge.METADATA_DEVICE_TYPE ||
                    key == BluetoothMetadataBridge.METADATA_MAIN_BATTERY ||
                    key == BluetoothMetadataBridge.METADATA_FAST_PAIR_CUSTOMIZED_FIELDS
                if (!relevant || inMetaHook.get() == true) return@intercept chain.proceed()

                val original = chain.proceed() as? ByteArray
                inMetaHook.set(true)
                try {
                    val dev = chain.thisObject as? BluetoothDevice ?: return@intercept original
                    val ctx = settingsCtx ?: currentApplicationContext() ?: return@intercept original
                    ensureMetaObserver(ctx)
                    if (isSystemUi && wallpaperObserver == null) onSystemUiReady(ctx)
                    val addr = runCatching { dev.address }.getOrNull()
                    val name = runCatching { dev.name }.getOrNull()
                    val snap = getCachedMetaSnapshot(ctx)
                    val isSony = SonyDeviceMatcher.isSony(address = addr, name = name) ||
                        (snap != null && BluetoothMetadataBridge.matchesConnected(addr, snap))
                    if (!isSony) return@intercept original

                    if (key == BluetoothMetadataBridge.METADATA_FAST_PAIR_CUSTOMIZED_FIELDS) {
                        val effectiveSnap = snap ?: BluetoothMetadataBridge.DeviceMetaSnapshot(
                            officialEnabled = featEnabled(ctx, "feat_official_panel"),
                            selfDrawPanel = if (isSystemUi) false else featEnabled(ctx, "feat_detail_anc_selfdraw"),
                        )
                        if (!isSystemUi) {
                            syncPersistedFastPairMetadata(dev, effectiveSnap.officialEnabled, original)
                        }
                        val replaced = BluetoothMetadataBridge.resolveMetadata(
                            key = key,
                            original = original,
                            address = addr,
                            snapshot = effectiveSnap,
                            isSystemUi = isSystemUi,
                        )
                        if (replaced != null) {
                            if (!isSystemUi) nativeDeviceSettingsTargeted = true
                            if (!loggedNativeMeta) {
                                loggedNativeMeta = true
                                xlog("device metadata bridged via BluetoothDevice.getMetadata (systemUi=$isSystemUi)")
                            }
                            return@intercept HookGuard.safe(chain, replaced)
                        }
                        return@intercept original
                    }

                    val nonNullSnap = snap ?: return@intercept original
                    val replaced = BluetoothMetadataBridge.resolveMetadata(
                        key = key,
                        original = original,
                        address = addr,
                        snapshot = nonNullSnap,
                        isSystemUi = isSystemUi,
                    )
                    if (replaced != null) {
                        return@intercept HookGuard.safe(chain, replaced)
                    }
                    original
                } catch (_: Throwable) {
                    original
                } finally {
                    inMetaHook.set(false)
                }
            }

            runCatching {
                val getBattM = BluetoothDevice::class.java.getDeclaredMethod("getBatteryLevel")
                hook(getBattM).intercept { chain ->
                    val original = (chain.proceed() as? Int) ?: return@intercept -1
                    if (inMetaHook.get() == true) return@intercept original
                    inMetaHook.set(true)
                    try {
                        val dev = chain.thisObject as? BluetoothDevice ?: return@intercept original
                        val ctx = settingsCtx ?: currentApplicationContext() ?: return@intercept original
                        val snap = cachedMetaSnapshot ?: return@intercept original
                        val addr = runCatching { dev.address }.getOrNull()
                        BluetoothMetadataBridge.resolveBatteryLevel(original, addr, snap) ?: original
                    } catch (_: Throwable) {
                        original
                    } finally {
                        inMetaHook.set(false)
                    }
                }
            }
            metaHooksInstalled = true
            xlog("hookBluetoothDeviceMetadata installed (systemUi=$isSystemUi)")
        }.onFailure { xlog("hookBluetoothDeviceMetadata failed (systemUi=$isSystemUi): $it") }
    }

    private fun hookAdvancedHeaderRefresh(cl: ClassLoader) {
        runCatching {
            val advCls = DexKitLocator.resolveWithFallbackAndRelease(
                cl,
                DexKitLocator.BT_ADV_HEADER,
                "com.android.settings.bluetooth.AdvancedBluetoothDetailsHeaderController",
            )
            val refreshM = advCls.getDeclaredMethod("refresh")
            refreshM.isAccessible = true
            hook(refreshM).intercept { chain ->
                chain.proceed()
                runCatching {
                    val ctrl = chain.thisObject ?: return@runCatching
                    val ctx = (HookHelper.getObjectField(ctrl, "mContext") as? Context)
                        ?: settingsCtx
                        ?: currentApplicationContext()
                        ?: return@runCatching
                    val cached = cachedDeviceOf(ctrl) ?: return@runCatching
                    val addr = HookHelper.callMethod(cached, "getAddress") as? String
                    val name = HookHelper.callMethod(cached, "getName") as? String
                    val snap = getCachedMetaSnapshot(ctx) ?: return@runCatching
                    if (!snap.hasTws) return@runCatching
                    val isSony = isSonyDevice(addr, name)
                    if (!isSony || !BluetoothMetadataBridge.matchesConnected(addr, snap)) return@runCatching

                    activeAdvHeaderCtrl = WeakReference(ctrl)
                    lastHeaderRefreshSig = BluetoothMetadataBridge.headerRefreshSignature(snap)

                    val layoutPref = HookHelper.getObjectField(ctrl, "mLayoutPreference") ?: return@runCatching
                    val summaryId = ctx.resources.getIdentifier("entity_header_summary", "id", ctx.packageName)
                    if (summaryId == 0) return@runCatching
                    val summaryTv = HookHelper.callMethod(layoutPref, "findViewById", summaryId) as? android.widget.TextView
                        ?: return@runCatching
                    val patchSummary = Runnable {
                        runCatching {
                            val latest = getCachedMetaSnapshot(ctx) ?: snap
                            if (!latest.hasTws || !BluetoothMetadataBridge.matchesConnected(addr, latest)) return@runCatching
                            val updated = BluetoothMetadataBridge.formatTwsHeaderSummary(
                                existingSummary = summaryTv.text?.toString(),
                                snapshot = latest,
                                zh = langZh(ctx),
                                tw = false,
                            )
                            if (updated != null) summaryTv.text = updated
                        }
                    }
                    summaryTv.post(patchSummary)
                    summaryTv.postDelayed(patchSummary, 250L)
                }
                HookGuard.nullSafe(chain)
            }
            xlog("hookAdvancedHeaderRefresh installed (${advCls.name})")
        }.onFailure { xlog("hookAdvancedHeaderRefresh failed: $it") }
    }

    private fun hookDeviceSettingsMetadata(cl: ClassLoader, isSystemUi: Boolean) {
        runCatching {
            val btCls = DexKitLocator.resolveWithFallbackAndRelease(
                cl,
                DexKitLocator.BT_UTILS,
                "com.android.settingslib.bluetooth.BluetoothUtils",
            )
            val m = btCls.getDeclaredMethod(
                "getFastPairCustomizedField",
                BluetoothDevice::class.java,
                String::class.java,
            )
            hook(m).intercept { chain ->
                val fieldKey = chain.args.getOrNull(1) as? String
                if (fieldKey == null || !DeviceSettingsCore.isConfigMetadataKey(fieldKey)) {
                    return@intercept chain.proceed()
                }
                val resolved = runCatching {
                    val ctx = settingsCtx ?: currentApplicationContext() ?: return@runCatching null
                    val dev = chain.args.getOrNull(0) as? BluetoothDevice ?: return@runCatching null
                    val isSony = isSonyDevice(dev.address, runCatching { dev.name }.getOrNull())
                    if (!isSony) return@runCatching null
                    val officialEnabled = featEnabled(ctx, "feat_official_panel")
                    val selfDraw = if (isSystemUi) false else featEnabled(ctx, "feat_detail_anc_selfdraw")
                    DeviceSettingsCore.resolveMetadataField(
                        fieldKey = fieldKey,
                        isSony = true,
                        officialEnabled = officialEnabled,
                        selfDrawPanel = selfDraw,
                        isSystemUi = isSystemUi,
                    )
                }.getOrNull()
                if (resolved != null) {
                    if (!isSystemUi) nativeDeviceSettingsTargeted = true
                    if (!loggedNativeMeta) {
                        loggedNativeMeta = true
                        xlog("device settings metadata bridged (systemUi=$isSystemUi)")
                    }
                    return@intercept HookGuard.safe(chain, resolved)
                }
                chain.proceed()
            }
            xlog("hookDeviceSettingsMetadata installed (systemUi=$isSystemUi)")
        }.onFailure { xlog("hookDeviceSettingsMetadata failed (systemUi=$isSystemUi): $it") }
    }

    private fun stopActiveSliceController() {
        val prev = activeSliceController
        activeSliceController = null
        activeSliceFrag = null
        sourceSliceAttached = false
        if (prev != null) {
            runCatching { HookHelper.callMethod(prev, "onStop") }
        }
    }

    private fun hookSlicePreferenceGuard(cl: ClassLoader) {
        runCatching {
            val ctrlCls = DexKitLocator.resolveWithFallbackAndRelease(
                cl,
                DexKitLocator.BT_SLICE_CTRL,
                "com.android.settings.slices.SlicePreferenceController",
            )
            val slicePrefCls = runCatching {
                Class.forName("com.android.settings.slices.SlicePreference", true, cl)
            }.getOrNull()
            val targets = ctrlCls.declaredMethods.filter {
                it.name == "onChanged" && !it.isBridge && !it.isSynthetic && it.parameterTypes.size == 1
            }
            if (targets.isEmpty()) {
                xlog("hookSlicePreferenceGuard: no onChanged target found")
                return
            }
            for (m in targets) runCatching {
                m.isAccessible = true
                hook(m).intercept { chain ->
                    val ctrl = chain.thisObject
                    if (ctrl != null && SliceControllerBridge.findBoundSlicePreference(ctrl, slicePrefCls) == null) {
                        xlog("SlicePreferenceController.onChanged skipped: missing bound SlicePreference/SliceView")
                        return@intercept HookGuard.nullSafe(chain)
                    }
                    chain.proceed()
                }
            }
            xlog("hookSlicePreferenceGuard installed (${targets.size})")
        }.onFailure { xlog("hookSlicePreferenceGuard failed: $it") }
    }

    /**
     * Single DashboardFragment hook handling both Connected Devices entry injection
     * and Bluetooth Device Details Sony panel injection.
     */
    private fun hookSettingsDashboard(cl: ClassLoader) {
        runCatching {
            val fragCls = Class.forName("com.android.settings.dashboard.DashboardFragment", true, cl)
            val prefCls = Class.forName("androidx.preference.Preference", true, cl)
            val connPrefsCls = runCatching { Class.forName(CLS_CONN_PREFS, true, cl) }.getOrNull()
            val devDetailsCls = runCatching { Class.forName(CLS_BT_DEVICE_DETAILS, true, cl) }.getOrNull()

            val onCreateM = fragCls.getDeclaredMethod("onCreatePreferences", Bundle::class.java, String::class.java)
            hook(onCreateM).intercept { chain ->
                chain.proceed()
                runCatching {
                    val frag = chain.thisObject ?: return@runCatching
                    val ctx = HookHelper.callMethod(frag, "getContext") as? Context ?: return@runCatching
                    val screen = HookHelper.callMethod(frag, "getPreferenceScreen") ?: return@runCatching

                    if (connPrefsCls?.isInstance(frag) == true || frag.javaClass.name == CLS_CONN_PREFS) {
                        injectConnectedDevicesEntry(prefCls, ctx, screen)
                        return@runCatching
                    }

                    if (devDetailsCls?.isInstance(frag) == true || frag.javaClass.name == CLS_BT_DEVICE_DETAILS) {
                        injectDetailsPreference(cl, prefCls, ctx, frag, screen)
                    }
                }.onFailure { xlog("DashboardFragment.onCreatePreferences hook err: $it") }
                HookGuard.nullSafe(chain)
            }

            for (methodName in listOf("onStart", "onResume")) {
                runCatching {
                    val m = fragCls.getDeclaredMethod(methodName)
                    hook(m).intercept { chain ->
                        chain.proceed()
                        runCatching {
                            val frag = chain.thisObject ?: return@runCatching
                            if (isSonyDetailsFragment(devDetailsCls, frag)) {
                                showOfficialExtras(cl, frag)
                            }
                        }.onFailure { xlog("detail extras $methodName err: $it") }
                        HookGuard.nullSafe(chain)
                    }
                }
            }

            runCatching {
                val stopM = runCatching { fragCls.getDeclaredMethod("onStop") }
                    .getOrElse { fragCls.getMethod("onStop") }
                hook(stopM).intercept { chain ->
                    chain.proceed()
                    runCatching {
                        if (chain.thisObject === lastDetailFrag) {
                            cancelPendingDetailRunnables()
                            clearDetailWatch()
                        }
                    }
                    HookGuard.nullSafe(chain)
                }
            }

            runCatching {
                val destroyM = runCatching { fragCls.getDeclaredMethod("onDestroy") }
                    .getOrElse { fragCls.getMethod("onDestroy") }
                hook(destroyM).intercept { chain ->
                    chain.proceed()
                    runCatching {
                        if (chain.thisObject === lastDetailFrag || chain.thisObject === activeSliceFrag) {
                            cancelPendingDetailRunnables()
                            stopActiveSliceController()
                            clearDetailWatch()
                            activeAdvHeaderCtrl = null
                            lastHeaderRefreshSig = null
                            nativeDeviceSettingsTargeted = false
                            loggedNativeMeta = false
                            lastDetailFrag = null
                            settingsCtx = null
                        }
                    }
                    HookGuard.nullSafe(chain)
                }
            }
            xlog("hookSettingsDashboard installed")
        }.onFailure { xlog("hookSettingsDashboard failed: $it") }
    }

    private fun injectConnectedDevicesEntry(prefCls: Class<*>, ctx: Context, screen: Any) {
        if (HookHelper.callMethod(screen, "findPreference", KEY_ENTRY) != null) return
        val pref = prefCls.getConstructor(Context::class.java).newInstance(ctx)
        HookHelper.callMethod(pref, "setKey", KEY_ENTRY)
        val zh = langZh(ctx)
        HookHelper.callMethod(pref, "setTitle", if (zh) "Sony 耳机控制" else "Sony Headset Control")
        HookHelper.callMethod(
            pref,
            "setSummary",
            if (zh) "SonyEar：降噪 / 环境声 / EQ / DSEE / 弹窗" else "SonyEar: ANC / Ambient / EQ / DSEE / popup",
        )
        HookHelper.callMethod(pref, "setIntent", Intent().setClassName(HookIpc.APP, "${HookIpc.APP}.MainActivity"))
        HookHelper.callMethod(screen, "addPreference", pref)
        xlog("entry injected into Connected Devices")
    }

    private fun injectDetailsPreference(cl: ClassLoader, prefCls: Class<*>, ctx: Context, frag: Any, screen: Any) {
        if (!featEnabled(ctx, "feat_detail_panel")) return
        val devName = detailDeviceName(frag)
        val devAddr = detailDeviceAddress(frag)
        if (!isSonyDevice(devAddr, devName)) return

        settingsCtx = ctx.applicationContext ?: ctx
        lastDetailFrag = frag
        sourceSliceAttached = false
        if (HookHelper.callMethod(screen, "findPreference", DeviceDetailsPanel.KEY) != null) return

        val pref = prefCls.getConstructor(Context::class.java).newInstance(ctx)
        HookHelper.callMethod(pref, "setKey", DeviceDetailsPanel.KEY)
        deviceInfoByPref[pref] = devAddr to devName
        HookHelper.callMethod(pref, "setTitle", "")
        HookHelper.callMethod(pref, "setSummary", "")
        HookHelper.callMethod(pref, "setIconSpaceReserved", false)
        HookHelper.callMethod(pref, "setSelectable", false)
        val selfDraw = featEnabled(ctx, "feat_detail_anc_selfdraw")
        val hideDelegated = !selfDraw && hasNativeDeviceSettings(cl)
        DeviceDetailsPanel.showAncRow = selfDraw
        DeviceDetailsPanel.hideNativeDelegatedRows = hideDelegated
        if (hideDelegated) {
            HookHelper.callMethod(pref, "setVisible", false)
        }
        HookHelper.callMethod(screen, "addPreference", pref)
        xlog("Sony details preference injected for $devName ($devAddr)")
    }

    private fun restoreOriginalChildVisibilities(itemView: ViewGroup) {
        val saved = origChildVisByRow.remove(itemView) ?: return
        for ((child, vis) in saved) {
            if (child.parent === itemView) {
                child.visibility = vis
            }
        }
    }

    /**
     * Bind our panel AFTER Preference.onBindViewHolder and restore original child visibilities
     * BEFORE chain.proceed() when a ViewHolder is recycled onto native Settings rows.
     */
    private fun hookDevicePanelBind(cl: ClassLoader) {
        runCatching {
            val prefCls = Class.forName("androidx.preference.Preference", true, cl)
            val holderCls = Class.forName("androidx.preference.PreferenceViewHolder", true, cl)
            val bindM = prefCls.getDeclaredMethod("onBindViewHolder", holderCls)
            hook(bindM).intercept { chain ->
                val pref = chain.thisObject
                val holder = chain.args.getOrNull(0)
                val key = pref?.let { runCatching { HookHelper.callMethod(it, "getKey") as? String }.getOrNull() }
                val itemView = holder?.let { runCatching { HookHelper.getObjectField(it, "itemView") as? ViewGroup }.getOrNull() }

                if (key != DeviceDetailsPanel.KEY && itemView != null) {
                    runCatching {
                        itemView.findViewWithTag<View>(DeviceDetailsPanel.KEY)?.let { stale ->
                            itemView.removeView(stale)
                            restoreOriginalChildVisibilities(itemView)
                        }
                    }.onFailure { xlog("device panel stale cleanup error: $it") }
                }

                val result = chain.proceed()

                if (key == DeviceDetailsPanel.KEY && itemView != null) {
                    runCatching {
                        if (!origChildVisByRow.containsKey(itemView)) {
                            val snapshot = ArrayList<Pair<View, Int>>(itemView.childCount)
                            for (ci in 0 until itemView.childCount) {
                                val child = itemView.getChildAt(ci)
                                if (child.tag != DeviceDetailsPanel.KEY) {
                                    snapshot.add(child to child.visibility)
                                }
                            }
                            origChildVisByRow[itemView] = snapshot
                        }
                        for (ci in 0 until itemView.childCount) {
                            val child = itemView.getChildAt(ci)
                            if (child.tag != DeviceDetailsPanel.KEY) child.visibility = View.GONE
                        }
                        val existing = itemView.findViewWithTag<View>(DeviceDetailsPanel.KEY)
                        if (existing == null) {
                            val ctx = itemView.context
                            lateinit var panel: View
                            panel = DeviceDetailsPanel.buildView(ctx) { cmd ->
                                sendDeviceCommand(ctx, cmd)
                                fetchDcState(ctx)?.let { DeviceDetailsPanel.refresh(panel, it) }
                            }
                            itemView.addView(
                                panel,
                                ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                ),
                            )
                            panel.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                                override fun onViewAttachedToWindow(v: View) {
                                    DeviceDetailsPanel.refreshFromLatest(v)
                                }
                                override fun onViewDetachedFromWindow(v: View) {}
                            })
                            fetchDcState(ctx)?.let { DeviceDetailsPanel.refresh(panel, it) }
                        } else {
                            DeviceDetailsPanel.refreshFromLatest(existing)
                        }
                        itemView.isClickable = false
                        itemView.isFocusable = false
                        itemView.setOnClickListener(null)
                    }.onFailure { xlog("device panel bind error: $it") }
                }

                result
            }
            xlog("hookDevicePanelBind installed")
        }.onFailure { xlog("hookDevicePanelBind failed: $it") }
    }

    private fun hookUpdatePreferenceOrder(cl: ClassLoader) {
        runCatching {
            val cfgCls = DexKitLocator.resolveWithFallbackAndRelease(
                cl,
                DexKitLocator.BT_CONFIG_FRAG,
                "com.android.settings.bluetooth.BluetoothDetailsConfigurableFragment",
            )
            val devDetailsCls = runCatching { Class.forName(CLS_BT_DEVICE_DETAILS, true, cl) }.getOrNull()
            val targets = cfgCls.declaredMethods.filter {
                it.name == "updatePreferenceOrder" || it.name == "constructLayout"
            }
            if (targets.isEmpty()) {
                xlog("hookUpdatePreferenceOrder: no target methods found")
                return
            }
            for (m in targets) runCatching {
                m.isAccessible = true
                hook(m).intercept { chain ->
                    chain.proceed()
                    runCatching {
                        val frag = chain.thisObject ?: return@runCatching
                        if (isSonyDetailsFragment(devDetailsCls, frag)) {
                            pendingExtrasRunnable?.let { mainHandler.removeCallbacks(it) }
                            val task = Runnable {
                                pendingExtrasRunnable = null
                                if (!isFragmentActive(frag)) return@Runnable
                                runCatching { showOfficialExtras(cl, frag) }
                                    .onFailure { xlog("${m.name} extras err: $it") }
                            }
                            pendingExtrasRunnable = task
                            mainHandler.post(task)
                        }
                    }
                    HookGuard.nullSafe(chain)
                }
            }
            xlog("hookUpdatePreferenceOrder installed (${targets.joinToString { it.name }})")
        }.onFailure { xlog("hookUpdatePreferenceOrder failed: $it") }
    }

    private fun findDirectChild(group: Any, key: String): Any? {
        val n = (HookHelper.callMethod(group, "getPreferenceCount") as? Int) ?: return null
        for (i in 0 until n) {
            val child = HookHelper.callMethod(group, "getPreference", i) ?: continue
            if ((HookHelper.callMethod(child, "getKey") as? String) == key) return child
        }
        return null
    }

    private fun findPrefOutsideInvisible(cl: ClassLoader, group: Any, invisibleCat: Any?, key: String): Any? {
        val groupCls = runCatching { Class.forName("androidx.preference.PreferenceGroup", true, cl) }.getOrNull()
        fun search(cur: Any): Any? {
            val n = (HookHelper.callMethod(cur, "getPreferenceCount") as? Int) ?: return null
            for (i in 0 until n) {
                val child = HookHelper.callMethod(cur, "getPreference", i) ?: continue
                if (child === invisibleCat) continue
                val childKey = HookHelper.callMethod(child, "getKey") as? String
                if (childKey == "invisible_category") continue
                if (childKey == key) return child
                if (groupCls?.isInstance(child) == true) {
                    search(child)?.let { return it }
                }
            }
            return null
        }
        return search(group)
    }

    private fun isLoadingLayout(screen: Any): Boolean {
        val lp = findDirectChild(screen, KEY_LOADING) ?: return false
        return HookHelper.callMethod(lp, "isVisible") == true
    }

    private fun isNativeAncMounted(cl: ClassLoader, screen: Any, cat: Any?): Boolean =
        findPrefOutsideInvisible(cl, screen, cat, DeviceSettingsCore.PREF_KEY_NATIVE_ANC) != null ||
            findPrefOutsideInvisible(cl, screen, cat, DeviceSettingsCore.PREF_KEY_NATIVE_ANC_WRAPPER) != null

    private fun isNativeLayoutMounted(cl: ClassLoader, screen: Any, cat: Any?): Boolean =
        findPrefOutsideInvisible(cl, screen, cat, DeviceSettingsCore.PREF_KEY_SONY_GROUP) != null ||
            findPrefOutsideInvisible(cl, screen, cat, DeviceSettingsCore.PREF_KEY_NATIVE_ANC_WRAPPER) != null ||
            findPrefOutsideInvisible(cl, screen, cat, DeviceSettingsCore.PREF_KEY_NATIVE_ANC) != null ||
            findPrefOutsideInvisible(cl, screen, cat, DeviceSettingsCore.PREF_KEY_NATIVE_OPEN_APP_WRAPPER) != null ||
            findPrefOutsideInvisible(cl, screen, cat, DeviceSettingsCore.PREF_KEY_NATIVE_OPEN_APP) != null

    private fun setVisibleIfChanged(pref: Any, visible: Boolean) {
        if (HookHelper.callMethod(pref, "isVisible") != visible) {
            HookHelper.callMethod(pref, "setVisible", visible)
        }
    }

    private fun refreshNativeFallback(cl: ClassLoader, ctx: Context, frag: Any) {
        runCatching {
            pendingFallbackRunnable = null
            if (lastDetailFrag !== frag || !isFragmentActive(frag)) return
            val selfDrawPanel = featEnabled(ctx, "feat_detail_anc_selfdraw")
            if (selfDrawPanel || !hasNativeDeviceSettings(cl)) return
            val screen = HookHelper.callMethod(frag, "getPreferenceScreen") ?: return
            if (isLoadingLayout(screen)) return
            val cat = HookHelper.callMethod(frag, "getInvisiblePrefCategory")
            val mountedNow = isNativeLayoutMounted(cl, screen, cat)
            val ancMountedNow = isNativeAncMounted(cl, screen, cat)
            if (mountedNow || ancMountedNow) return

            val st = fetchDcState(ctx)
            DeviceDetailsPanel.showAncRow = true
            DeviceDetailsPanel.hideNativeDelegatedRows = false
            xlog("native DeviceSettings not mounted after 1200ms -> fallback selfDraw=true (targeted=$nativeDeviceSettingsTargeted)")
            if (st != null) {
                val hostView = HookHelper.callMethod(frag, "getView") as? View
                if (hostView != null) DeviceDetailsPanel.refreshAll(hostView.rootView, st)
            }
            applyControlSliceState(cl, ctx, frag, preFetchedState = st)
        }
    }

    private fun showOfficialExtras(cl: ClassLoader, frag: Any) {
        if (!isFragmentActive(frag)) return
        val cat = HookHelper.callMethod(frag, "getInvisiblePrefCategory")
        lastDetailFrag = frag
        val ctx = HookHelper.callMethod(frag, "getContext") as? Context ?: return
        settingsCtx = ctx.applicationContext ?: ctx
        val screen = HookHelper.callMethod(frag, "getPreferenceScreen") ?: return
        val devAddr = detailDeviceAddress(frag)
        val devName = detailDeviceName(frag)
        val selfDrawPanel = featEnabled(ctx, "feat_detail_anc_selfdraw")
        val nativeSupported = hasNativeDeviceSettings(cl)

        watchDetailState(cl, ctx, frag)

        // Do not touch the preference tree while AOSP is displaying generatePreferenceKeysForLoading().
        if (isLoadingLayout(screen)) return

        if (selfDrawPanel) {
            pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingFallbackRunnable = null
            stopActiveSliceController()
            DeviceDetailsPanel.showAncRow = true
            DeviceDetailsPanel.hideNativeDelegatedRows = false
        } else if (nativeSupported) {
            stopActiveSliceController()
            val mounted = isNativeLayoutMounted(cl, screen, cat)
            DeviceDetailsPanel.showAncRow = false
            DeviceDetailsPanel.hideNativeDelegatedRows = true
            if (mounted) {
                pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingFallbackRunnable = null
            } else {
                pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
                val fallbackTask = Runnable {
                    refreshNativeFallback(cl, ctx, frag)
                }
                pendingFallbackRunnable = fallbackTask
                mainHandler.postDelayed(fallbackTask, 1200L)
            }
        } else {
            pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingFallbackRunnable = null
            DeviceDetailsPanel.hideNativeDelegatedRows = false
            if (activeSliceFrag !== frag || !sourceSliceAttached) {
                val dev = detailDevice(frag)
                val synthGms = if (!devAddr.isNullOrEmpty()) {
                    Uri.parse(
                        "content://com.google.android.gms.nearby.fastpair/hearable_control?address=" +
                            devAddr + "&view_width=" + ctx.resources.displayMetrics.widthPixels,
                    )
                } else null
                val gmsUri = controlSliceUri(cl, ctx, dev) ?: synthGms
                val useGms = gmsUri != null && sliceHasContent(ctx, gmsUri)
                val targetUri = if (useGms) gmsUri else {
                    devAddr?.let {
                        Uri.parse("${HearableSliceProvider.uriFor(it, devName)}&v=${System.currentTimeMillis()}")
                    }
                }
                if (targetUri != null) {
                    attachControlSlice(cl, ctx, frag, screen, cat, targetUri)
                } else {
                    stopActiveSliceController()
                }
            }
            DeviceDetailsPanel.showAncRow = !sourceSliceAttached
        }

        val st = fetchDcState(ctx)
        applyControlSliceState(cl, ctx, frag, preFetchedState = st)

        // Never unhide invisible_category on Android 16/17 native DeviceSettings screens (it contains loading_pref).
        if (!nativeSupported && !selfDrawPanel && sourceSliceAttached && cat != null && hasVisibleChild(cat)) {
            HookHelper.callMethod(cat, "setVisible", true)
            showGroupsWithVisibleChild(cl, cat)
        }
        val hostView = HookHelper.callMethod(frag, "getView") as? View
        if (hostView != null && st != null) {
            DeviceDetailsPanel.refreshAll(hostView.rootView, st)
        }
    }

    private fun findPref(screen: Any, cat: Any?, key: String): Any? =
        HookHelper.callMethod(screen, "findPreference", key)
            ?: cat?.let { HookHelper.callMethod(it, "findPreference", key) }

    private fun isInvisibleParent(parent: Any?, invisibleCat: Any?): Boolean =
        parent != null && (parent === invisibleCat || (HookHelper.callMethod(parent, "getKey") as? String) == "invisible_category")

    private fun applyControlSliceState(
        cl: ClassLoader,
        ctx: Context,
        frag: Any,
        preFetchedState: ControlPanel.State? = null,
    ) {
        runCatching {
            if (!isFragmentActive(frag)) return
            val screen = HookHelper.callMethod(frag, "getPreferenceScreen") ?: return
            if (isLoadingLayout(screen)) return
            val cat = HookHelper.callMethod(frag, "getInvisiblePrefCategory")
            val selfDrawPanel = featEnabled(ctx, "feat_detail_anc_selfdraw")
            val nativeSupported = hasNativeDeviceSettings(cl)
            val st = preFetchedState ?: fetchDcState(ctx)
            val featPanel = featEnabled(ctx, "feat_detail_panel")
            val panelPref = findPref(screen, cat, DeviceDetailsPanel.KEY)

            if (!selfDrawPanel && nativeSupported) {
                val nativeMounted = isNativeLayoutMounted(cl, screen, cat)
                if (nativeMounted) {
                    DeviceDetailsPanel.showAncRow = false
                    DeviceDetailsPanel.hideNativeDelegatedRows = true
                    pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
                    pendingFallbackRunnable = null
                }
                val showPanel = DeviceSettingsCore.shouldShowPanel(
                    featDetailPanel = featPanel,
                    state = st,
                    showAncRow = DeviceDetailsPanel.showAncRow,
                    hideNativeDelegatedRows = DeviceDetailsPanel.hideNativeDelegatedRows,
                )
                if (nativeMounted) {
                    if (panelPref != null) {
                        setVisibleIfChanged(panelPref, showPanel)
                        if (showPanel) {
                            val parent = HookHelper.callMethod(panelPref, "getParent")
                            if (parent != null && parent !== screen && !isInvisibleParent(parent, cat)) {
                                setVisibleIfChanged(parent, true)
                            }
                        }
                    }
                } else if (DeviceDetailsPanel.showAncRow) {
                    if (panelPref != null) {
                        if (showPanel) {
                            val parent = HookHelper.callMethod(panelPref, "getParent")
                            if (isInvisibleParent(parent, cat)) {
                                HookHelper.callMethod(parent, "removePreference", panelPref)
                                HookHelper.callMethod(screen, "addPreference", panelPref)
                            }
                        }
                        setVisibleIfChanged(panelPref, showPanel)
                    }
                    placeOurRows(screen, cat, nativeSupported = true)
                }
                return
            }

            DeviceDetailsPanel.hideNativeDelegatedRows = false
            val showPanel = DeviceSettingsCore.shouldShowPanel(
                featDetailPanel = featPanel,
                state = st,
                showAncRow = DeviceDetailsPanel.showAncRow,
                hideNativeDelegatedRows = false,
            )

            if (nativeSupported) {
                if (panelPref != null) {
                    if (showPanel) {
                        val parent = HookHelper.callMethod(panelPref, "getParent")
                        if (isInvisibleParent(parent, cat)) {
                            HookHelper.callMethod(parent, "removePreference", panelPref)
                            HookHelper.callMethod(screen, "addPreference", panelPref)
                        } else if (parent != null && parent !== screen) {
                            setVisibleIfChanged(parent, true)
                        }
                    }
                    setVisibleIfChanged(panelPref, showPanel)
                }
                placeOurRows(screen, cat, nativeSupported = true)
                return
            }

            val connected = st?.connected == true
            val ready = st?.ready == true
            val slicePref = findPref(screen, cat, KEY_SLICE_CONTROL)
            val loadingPref = findPref(screen, cat, KEY_LOADING)
            val hasSlice = !selfDrawPanel && slicePref != null &&
                (sourceSliceAttached || controlSliceUri(cl, ctx, detailDevice(frag)) != null)

            val showSlice = hasSlice && connected && ready
            val showLoading = hasSlice && (!connected || !ready)

            for ((pref, visible) in listOf(
                slicePref to showSlice,
                loadingPref to showLoading,
                panelPref to showPanel,
            )) {
                if (pref == null) continue
                if (visible) {
                    val parent = HookHelper.callMethod(pref, "getParent")
                    if (isInvisibleParent(parent, cat)) {
                        HookHelper.callMethod(parent, "removePreference", pref)
                        HookHelper.callMethod(screen, "addPreference", pref)
                    } else if (parent != null && parent !== screen) {
                        setVisibleIfChanged(parent, true)
                    }
                }
                setVisibleIfChanged(pref, visible)
            }

            runCatching {
                val sliceCat = HookHelper.callMethod(screen, "findPreference", "bt_device_slice_category")
                if (sliceCat != null) {
                    setVisibleIfChanged(sliceCat, hasSlice)
                }
            }
            placeOurRows(screen, cat, nativeSupported = false)
        }.onFailure { xlog("applyControlSliceState failed: $it") }
    }

    private fun watchDetailState(cl: ClassLoader, ctx: Context, frag: Any) {
        if (detailObserver != null && detailWatchedFrag?.get() === frag) return
        clearDetailWatch()
        val appCtx = ctx.applicationContext ?: ctx
        detailWatchedFrag = WeakReference(frag)
        val obs = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                if (lastDetailFrag !== frag || !isFragmentActive(frag)) return
                runCatching {
                    val st = fetchDcState(appCtx)
                    if (st != null) {
                        val pageRoot = (HookHelper.callMethod(frag, "getView") as? View)?.rootView
                        if (pageRoot != null) DeviceDetailsPanel.refreshAll(pageRoot, st)
                    }
                    applyControlSliceState(cl, appCtx, frag, preFetchedState = st)
                }
            }
        }
        runCatching {
            appCtx.contentResolver.registerContentObserver(Uri.parse(PrefsProvider.DC_CMD_URI), false, obs)
            detailObserver = obs
            detailObserverCtx = appCtx
        }
        val rcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (lastDetailFrag !== frag || !isFragmentActive(frag)) return
                runCatching {
                    val st = fetchDcState(appCtx)
                    if (st != null) {
                        val pageRoot = (HookHelper.callMethod(frag, "getView") as? View)?.rootView
                        if (pageRoot != null) DeviceDetailsPanel.refreshAll(pageRoot, st)
                    }
                    applyControlSliceState(cl, appCtx, frag, preFetchedState = st)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                appCtx.registerReceiver(rcv, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appCtx.registerReceiver(rcv, filter)
            }
            detailBtReceiver = rcv
            detailBtReceiverCtx = appCtx
        }
    }

    private fun clearDetailWatch() {
        detailBtReceiver?.let { r ->
            runCatching { detailBtReceiverCtx?.unregisterReceiver(r) }
        }
        detailBtReceiver = null
        detailBtReceiverCtx = null
        detailObserver?.let { ob ->
            runCatching { detailObserverCtx?.contentResolver?.unregisterContentObserver(ob) }
        }
        detailObserver = null
        detailObserverCtx = null
        detailWatchedFrag = null
    }

    private fun placeOurRows(screen: Any, invisibleCat: Any? = null, nativeSupported: Boolean = true) {
        runCatching {
            val panelPref = findPref(screen, invisibleCat, DeviceDetailsPanel.KEY)
            if (panelPref != null) {
                val panelParent = HookHelper.callMethod(panelPref, "getParent")
                // Keep native DeviceSettingGroup (GENERATED_CATEGORY_10000) placement intact.
                if (panelParent != null && panelParent !== screen && !isInvisibleParent(panelParent, invisibleCat)) {
                    return
                }
            }
            val anchor = findDirectChild(screen, KEY_ANCHOR_ROWS) ?: return
            val base = (HookHelper.callMethod(anchor, "getOrder") as? Int) ?: return
            val targetOrder = base + 1
            val keysToPlace = if (nativeSupported) {
                listOf(DeviceDetailsPanel.KEY)
            } else {
                listOf(KEY_SLICE_CONTROL, KEY_LOADING, DeviceDetailsPanel.KEY)
            }
            val targetPrefs = keysToPlace.mapNotNull { findPref(screen, invisibleCat, it) }
            if (targetPrefs.isEmpty()) return

            val targetSet = Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
            targetPrefs.forEach { targetSet.add(it) }
            val desiredOrders = java.util.IdentityHashMap<Any, Int>()
            targetPrefs.forEachIndexed { idx, p -> desiredOrders[p] = targetOrder + idx }
            val orderEnd = targetOrder + targetPrefs.size

            val count = (HookHelper.callMethod(screen, "getPreferenceCount") as? Int) ?: return
            var hasOrderCollision = false
            var allPlacedCorrectly = true
            val bumpCandidates = ArrayList<Pair<Any, Int>>()
            for (i in 0 until count) {
                val child = HookHelper.callMethod(screen, "getPreference", i) ?: continue
                if (child === anchor || isInvisibleParent(child, invisibleCat) || child in targetSet) continue
                val childOrder = (HookHelper.callMethod(child, "getOrder") as? Int) ?: continue
                if (childOrder in targetOrder until orderEnd) {
                    hasOrderCollision = true
                }
                if (childOrder >= targetOrder) {
                    bumpCandidates.add(child to childOrder)
                }
            }
            for ((pref, desiredOrder) in desiredOrders) {
                val parent = HookHelper.callMethod(pref, "getParent")
                val curOrder = HookHelper.callMethod(pref, "getOrder") as? Int
                if (parent !== screen || curOrder != desiredOrder) {
                    allPlacedCorrectly = false
                }
            }
            if (allPlacedCorrectly && !hasOrderCollision) return

            if (hasOrderCollision) {
                for ((child, childOrder) in bumpCandidates) {
                    HookHelper.callMethod(child, "setOrder", childOrder + targetPrefs.size)
                }
            }
            for (pref in targetPrefs) {
                val desiredOrder = desiredOrders[pref] ?: continue
                val parent = HookHelper.callMethod(pref, "getParent")
                if (parent !== screen) {
                    if (parent != null) {
                        HookHelper.callMethod(parent, "removePreference", pref)
                    }
                    HookHelper.callMethod(pref, "setOrder", desiredOrder)
                    HookHelper.callMethod(screen, "addPreference", pref)
                } else {
                    HookHelper.callMethod(pref, "setOrder", desiredOrder)
                }
            }
        }
    }

    private fun showGroupsWithVisibleChild(cl: ClassLoader, group: Any) {
        val groupCls = runCatching { Class.forName("androidx.preference.PreferenceGroup", true, cl) }.getOrNull() ?: return
        val n = (HookHelper.callMethod(group, "getPreferenceCount") as? Int) ?: return
        for (i in 0 until n) {
            val child = HookHelper.callMethod(group, "getPreference", i) ?: continue
            if (!groupCls.isInstance(child)) continue
            if (!hasVisibleChild(child)) continue
            HookHelper.callMethod(child, "setVisible", true)
            showGroupsWithVisibleChild(cl, child)
        }
    }

    private fun findRecyclerById(root: View?): ViewGroup? {
        val v = root ?: return null
        if (v is ViewGroup) {
            if (v.id != -1) {
                val entry = runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull()
                if (entry == "recycler_view") return v
            }
            for (i in 0 until v.childCount) {
                findRecyclerById(v.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun hasVisibleChild(group: Any): Boolean {
        val n = (HookHelper.callMethod(group, "getPreferenceCount") as? Int) ?: return false
        for (i in 0 until n) {
            val c = HookHelper.callMethod(group, "getPreference", i) ?: continue
            if (HookHelper.callMethod(c, "isVisible") == true) return true
        }
        return false
    }

    private fun controlSliceUri(cl: ClassLoader, ctx: Context, device: Any?): Uri? {
        if (device == null) return null
        return runCatching {
            val bt = DexKitLocator.resolveWithFallbackAndRelease(
                cl,
                DexKitLocator.BT_UTILS,
                "com.android.settingslib.bluetooth.BluetoothUtils",
            )
            val raw = HookHelper.callStaticMethod(
                bt,
                "getFastPairCustomizedField",
                device,
                "HEARABLE_CONTROL_SLICE_WITH_WIDTH",
            ) as? String
            if (raw.isNullOrEmpty()) return null
            val w = ctx.resources.displayMetrics.widthPixels
            Uri.parse(raw.replace("view_width=", "view_width=$w"))
        }.getOrNull()
    }

    private fun sliceHasContent(ctx: Context, uri: Uri): Boolean = runCatching {
        val smCls = Class.forName("android.app.slice.SliceManager")
        val sm = ctx.getSystemService("slice") ?: return@runCatching false
        val bind = smCls.declaredMethods.firstOrNull {
            it.name == "bindSlice" && it.parameterTypes.size == 2
        }?.apply { isAccessible = true } ?: return@runCatching false
        val slice = bind.invoke(sm, uri, Collections.emptySet<Any>()) ?: return@runCatching false
        val items = slice.javaClass.getMethod("getItems").invoke(slice) as? List<*>
        (items?.size ?: 0) > 0
    }.getOrDefault(false)

    private fun attachControlSlice(cl: ClassLoader, ctx: Context, frag: Any, screen: Any, cat: Any?, uri: Uri) {
        runCatching {
            stopActiveSliceController()
            val ctrlCls = DexKitLocator.resolveWithFallbackAndRelease(
                cl,
                DexKitLocator.BT_SLICE_CTRL,
                "com.android.settings.slices.SlicePreferenceController",
            )
            val slicePrefCls = Class.forName("com.android.settings.slices.SlicePreference", true, cl)
            val ctrl = SliceControllerBridge.attachAndStart(
                ctrlCls = ctrlCls,
                slicePrefCls = slicePrefCls,
                fallbackCtx = ctx,
                screen = screen,
                invisibleCat = cat,
                key = KEY_SLICE_CONTROL,
                uri = uri,
            )
            if (ctrl != null) {
                activeSliceController = ctrl
                activeSliceFrag = frag
                sourceSliceAttached = true
                xlog("control slice attached: $uri")
            } else {
                sourceSliceAttached = false
                xlog("control slice skipped: unable to bind valid SlicePreference for $uri")
            }
        }.onFailure {
            sourceSliceAttached = false
            xlog("attachControlSlice failed: $it")
        }
    }

    /**
     * Prevent ROMs from hiding Call Audio / Media Audio / HD Audio profile rows on Sony headsets.
     */
    private fun hookDetailProfileVisibility(cl: ClassLoader) {
        runCatching {
            val implCls = Class.forName("com.android.settings.bluetooth.BluetoothFeatureProviderImpl", true, cl)
            val m = implCls.getDeclaredMethod("getInvisibleProfilePreferenceKeys", Context::class.java, BluetoothDevice::class.java)
            hook(m).intercept { chain ->
                val isSony = runCatching {
                    val dev = chain.args.getOrNull(1) as? BluetoothDevice
                    dev != null && SonyDeviceMatcher.isSony(address = dev.address, name = runCatching { dev.name }.getOrNull())
                }.getOrDefault(false)
                if (isSony) return@intercept HookGuard.safe(chain, Collections.emptySet<String>())
                chain.proceed()
            }
            xlog("hookDetailProfileVisibility provider installed")
        }
        runCatching {
            val ctrlCls = Class.forName("com.android.settings.bluetooth.BluetoothDetailsProfilesController", true, cl)
            val m = ctrlCls.getDeclaredMethod("setInvisibleProfiles", List::class.java)
            hook(m).intercept { chain ->
                val isSony = runCatching {
                    val cached = cachedDeviceOf(chain.thisObject) ?: return@runCatching false
                    val name = HookHelper.callMethod(cached, "getName") as? String
                    val addr = HookHelper.callMethod(cached, "getAddress") as? String
                    SonyDeviceMatcher.isSony(address = addr, name = name)
                }.getOrDefault(false)
                if (isSony) return@intercept HookGuard.safe(chain, null)
                chain.proceed()
            }
            xlog("hookDetailProfileVisibility controller installed")
        }
    }

    private fun hookSliceManager() {
        runCatching {
            val smCls = Class.forName("android.app.slice.SliceManager")
            val targets = smCls.declaredMethods.filter { it.name == "bindSlice" }
            for (m in targets) runCatching {
                m.isAccessible = true
                hook(m).intercept { chain ->
                    val uri = chain.args.getOrNull(0) as? Uri
                    val ctx = settingsCtx ?: runCatching {
                        val f = chain.thisObject!!.javaClass.getDeclaredField("mContext")
                        f.isAccessible = true
                        f.get(chain.thisObject) as? Context
                    }.getOrNull()
                    val eligible = ctx != null && uri != null &&
                        HearableSliceProvider.isHostUri(uri.scheme, uri.authority, uri.path)
                    val res = chain.proceed()
                    if (!eligible) return@intercept res
                    val hasContent = res != null && runCatching {
                        (res.javaClass.getMethod("getItems").invoke(res) as? List<*>)?.isNotEmpty() == true
                    }.getOrDefault(false)
                    if (hasContent) return@intercept res
                    runCatching { HearableSliceProvider.buildFor(ctx, uri) }.getOrNull() ?: res
                }
            }
            xlog("hookSliceManager installed (${targets.size})")
        }.onFailure { xlog("hookSliceManager failed: $it") }
    }

    private fun isSonyDetailsFragment(devDetailsCls: Class<*>?, frag: Any): Boolean {
        val match = devDetailsCls?.isInstance(frag) == true || frag.javaClass.name == CLS_BT_DEVICE_DETAILS
        if (!match) return false
        return isSonyDevice(detailDeviceAddress(frag), detailDeviceName(frag))
    }

    private fun cachedDeviceOf(target: Any?): Any? {
        if (target == null) return null
        return HookHelper.getObjectField(target, "cachedDevice")
            ?: HookHelper.getObjectField(target, "mCachedDevice")
    }

    private fun detailDevice(frag: Any?): Any? =
        HookHelper.callMethod(cachedDeviceOf(frag), "getDevice")

    private fun detailDeviceName(frag: Any?): String? {
        val direct = runCatching { HookHelper.callMethod(frag, "getDeviceName") as? String }.getOrNull()
        if (!direct.isNullOrEmpty()) return direct
        return HookHelper.callMethod(cachedDeviceOf(frag), "getName") as? String
    }

    private fun detailDeviceAddress(frag: Any?): String? =
        HookHelper.callMethod(cachedDeviceOf(frag), "getAddress") as? String

    private fun sendDeviceCommand(ctx: Context, cmd: DeviceDetailsPanel.Command) {
        runCatching {
            val b = Uri.parse(PrefsProvider.DC_CMD_URI).buildUpon()
            when (cmd) {
                is DeviceDetailsPanel.Command.SetAncMode -> {
                    b.appendQueryParameter("action", "set_anc")
                    b.appendQueryParameter("mode", cmd.mode.toString())
                }
                is DeviceDetailsPanel.Command.SetAmbientLevel -> {
                    b.appendQueryParameter("action", "set_ambient_level")
                    b.appendQueryParameter("level", cmd.level.toString())
                }
                is DeviceDetailsPanel.Command.SetAmbientVoiceMode -> {
                    b.appendQueryParameter("action", "set_ambient_voice")
                    b.appendQueryParameter("enabled", cmd.enabled.toString())
                }
                is DeviceDetailsPanel.Command.SetWindNoiseReduction -> {
                    b.appendQueryParameter("action", "set_wind")
                    b.appendQueryParameter("enabled", cmd.enabled.toString())
                }
                is DeviceDetailsPanel.Command.SetDseeEnabled -> {
                    b.appendQueryParameter("action", "set_dsee")
                    b.appendQueryParameter("enabled", cmd.enabled.toString())
                }
                is DeviceDetailsPanel.Command.SetConnectionQuality -> {
                    b.appendQueryParameter("action", "set_conn_quality")
                    b.appendQueryParameter("mode", cmd.mode.name)
                }
            }
            ctx.contentResolver.query(b.build(), null, null, null, null)?.close()
        }.onFailure { xlog("sendDeviceCommand error: $it") }
    }

    private fun fetchDcStateMap(ctx: Context): Map<String, String>? = runCatching {
        val uri = Uri.parse(PrefsProvider.DC_CMD_URI).buildUpon()
            .appendQueryParameter("action", "fetch").build()
        val cur = ctx.contentResolver.query(uri, null, null, null, null) ?: return@runCatching null
        val map = HashMap<String, String>()
        cur.use {
            while (it.moveToNext()) map[it.getString(0)] = it.getString(1) ?: ""
        }
        cachedMetaSnapshot = mapToMetaSnapshot(map)
        cachedMetaAtMs = android.os.SystemClock.elapsedRealtime()
        map
    }.getOrNull()

    private fun mapToMetaSnapshot(map: Map<String, String>): BluetoothMetadataBridge.DeviceMetaSnapshot =
        BluetoothMetadataBridge.DeviceMetaSnapshot(
            connected = map["connected"] == "1",
            ready = map["ready"] == "1",
            connectedAddress = map["connectedAddr"]?.takeIf { it.isNotBlank() },
            officialEnabled = map["officialEnabled"] != "0",
            selfDrawPanel = map["selfDrawPanel"] == "1",
            hasIcon = map["hasIcon"] == "1",
            iconVer = map["iconVer"]?.toIntOrNull() ?: 0,
            formFactor = map["formFactor"].orEmpty().ifEmpty { BatteryStore.FORM_UNKNOWN },
            battSingle = map["battSingle"]?.toIntOrNull() ?: -1,
            battLeft = map["battLeft"]?.toIntOrNull() ?: -1,
            battRight = map["battRight"]?.toIntOrNull() ?: -1,
            battCase = map["battCase"]?.toIntOrNull() ?: -1,
            battSystem = map["battSystem"]?.toIntOrNull() ?: -1,
        )

    private fun fetchMetaSnapshot(ctx: Context): BluetoothMetadataBridge.DeviceMetaSnapshot? {
        val map = fetchDcStateMap(ctx) ?: return null
        return mapToMetaSnapshot(map)
    }

    private fun fetchDcState(ctx: Context): ControlPanel.State? {
        val map = fetchDcStateMap(ctx) ?: return null
        return ControlPanel.State(
            connected = map["connected"] == "1",
            ready = map["ready"] == "1",
            ancSupported = map["ancSupported"] == "1",
            ancMode = map["anc"]?.toIntOrNull() ?: -1,
            ambientLevel = map["ambientLevel"]?.toIntOrNull() ?: 10,
            ambientVoice = map["ambientVoice"] == "1",
            supportsAmbient = map["supportsAmbient"] == "1",
            windSupported = map["windSupported"] == "1",
            windOn = map["windOn"] == "1",
            dseeSupported = map["dseeSupported"] == "1",
            dseeOn = map["dseeOn"] == "1",
            dseeGen = map["dseeGen"].orEmpty(),
            connQualitySupported = map["connQualitySupported"] == "1",
            connQualityMode = map["connQualityMode"].orEmpty(),
            connQualityEnabled = map["connQualityEnabled"] != "0",
            connQualitySwitching = map["connQualitySwitching"] == "1",
            leaEnabled = map["leaEnabled"] == "1",
        )
    }

    private fun featEnabled(ctx: Context, key: String): Boolean = runCatching {
        val cur = ctx.contentResolver.query(
            Uri.parse("content://${PrefsProvider.AUTHORITY}/$key"),
            null, null, null, null,
        ) ?: return@runCatching true
        cur.use { if (it.moveToFirst()) it.getInt(it.getColumnIndexOrThrow("_value")) == 1 else true }
    }.getOrDefault(true)

    private fun langZh(ctx: Context): Boolean = runCatching {
        val cur = ctx.contentResolver.query(
            Uri.parse("content://${PrefsProvider.AUTHORITY}/lang"),
            null, null, null, null,
        ) ?: return@runCatching Lang.isZh(ctx)
        cur.use {
            if (!it.moveToFirst()) Lang.isZh(ctx)
            else when (it.getInt(it.getColumnIndexOrThrow("_value"))) {
                1, 3 -> true
                2 -> false
                else -> Lang.isZh(ctx)
            }
        }
    }.getOrDefault(true)

    companion object {
        private const val TAG = "SonyEar"
        private const val KEY_ENTRY = "sonyear_entry"
        private const val KEY_SLICE_CONTROL = "bt_extra_control"
        private const val KEY_LOADING = "loading_pref"
        private const val KEY_ANCHOR_ROWS = "action_buttons"
        private const val META_CACHE_TTL_MS = 1500L
        private const val CLS_CONN_PREFS = "com.android.settings.connecteddevice.AdvancedConnectedDeviceDashboardFragment"
        private const val CLS_BT_DEVICE_DETAILS = "com.android.settings.bluetooth.BluetoothDeviceDetailsFragment"
    }
}
