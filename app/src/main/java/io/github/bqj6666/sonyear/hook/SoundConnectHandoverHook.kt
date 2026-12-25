package io.github.bqj6666.sonyear.hook

import android.app.Activity
import android.app.Application
import android.app.Service
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log
import io.github.bqj6666.sonyear.HeadsetReceiver
import io.github.bqj6666.sonyear.HookIpc
import io.github.libxposed.api.XposedModule
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID

/**
 * Optional handover hook inside `com.sony.songpal.mdr` (Sony Sound Connect).
 * Yields the Tandem Bluetooth session while Sound Connect UI or its
 * KeepConnectionForegroundService is active, carrying a live Binder token so
 * SonyEar releases the lease automatically if Sound Connect crashes or is killed.
 */
object SoundConnectHandoverHook {
    private const val TAG = "SonyEar/SCHandover"
    private const val KEEP_CONN_SERVICE = "com.sony.songpal.mdr.service.KeepConnectionForegroundService"

    @Volatile private var installed = false
    private val activeActivities = Collections.newSetFromMap(IdentityHashMap<Activity, Boolean>())
    private val activeServices = Collections.newSetFromMap(IdentityHashMap<Service, Boolean>())
    private var leaseId: String? = null
    private var leaseToken: Binder? = null
    private var appCtx: Application? = null

    fun onSoundConnectLoaded(module: XposedModule, cl: ClassLoader) {
        if (installed) return
        installed = true
        runCatching {
            val actCls = Activity::class.java
            for (methodName in listOf("onStart", "onResume")) {
                module.hook(actCls.getDeclaredMethod(methodName)).intercept { chain ->
                    val res = chain.proceed()
                    val act = chain.thisObject as? Activity ?: return@intercept res
                    if (isMainProcess()) {
                        appCtx = act.application
                        synchronized(this) {
                            val wasEmpty = activeActivities.isEmpty() && activeServices.isEmpty()
                            activeActivities.add(act)
                            if (wasEmpty) acquire(act.application)
                        }
                    }
                    res
                }
            }
            module.hook(actCls.getDeclaredMethod("onStop")).intercept { chain ->
                val res = chain.proceed()
                val act = chain.thisObject as? Activity ?: return@intercept res
                if (isMainProcess()) {
                    synchronized(this) {
                        activeActivities.remove(act)
                        if (activeActivities.isEmpty() && activeServices.isEmpty()) release(act.application)
                    }
                }
                res
            }
            val svcCls = Service::class.java
            module.hook(svcCls.getDeclaredMethod("onCreate")).intercept { chain ->
                val res = chain.proceed()
                val svc = chain.thisObject as? Service ?: return@intercept res
                if (isMainProcess() && svc.javaClass.name == KEEP_CONN_SERVICE) {
                    appCtx = svc.application
                    synchronized(this) {
                        val wasEmpty = activeActivities.isEmpty() && activeServices.isEmpty()
                        activeServices.add(svc)
                        if (wasEmpty) acquire(svc.application)
                    }
                }
                res
            }
            module.hook(svcCls.getDeclaredMethod("onDestroy")).intercept { chain ->
                val res = chain.proceed()
                val svc = chain.thisObject as? Service ?: return@intercept res
                if (isMainProcess() && svc.javaClass.name == KEEP_CONN_SERVICE) {
                    synchronized(this) {
                        activeServices.remove(svc)
                        if (activeActivities.isEmpty() && activeServices.isEmpty()) release(svc.application)
                    }
                }
                res
            }
            Log.i(TAG, "Sound Connect handover hooks installed")
        }.onFailure {
            installed = false
            Log.w(TAG, "failed to install Sound Connect handover hooks", it)
        }
    }

    fun onHotReloading() {
        val ctx = appCtx
        synchronized(this) {
            if (ctx != null && leaseId != null) release(ctx)
            activeActivities.clear()
            activeServices.clear()
            installed = false
        }
    }

    private fun isMainProcess(): Boolean =
        runCatching { Application.getProcessName() == HookIpc.SOUND_CONNECT }.getOrDefault(false)

    private fun acquire(ctx: Application) {
        val id = UUID.randomUUID().toString()
        val token = Binder()
        leaseId = id
        leaseToken = token
        val extras = Bundle().apply {
            putString("lease_id", id)
            putBinder("lease_token", token)
        }
        runCatching {
            ctx.contentResolver.call(
                Uri.parse("content://${HookIpc.APP}.prefs"),
                HookIpc.EVENT,
                HeadsetReceiver.ACTION_OFFICIAL_LEASE_ACQUIRE,
                extras,
            )
            Log.i(TAG, "lease acquired id=$id")
        }.onFailure { Log.w(TAG, "acquire failed: $it") }
    }

    private fun release(ctx: Application) {
        val id = leaseId ?: return
        leaseId = null
        leaseToken = null
        val extras = Bundle().apply {
            putString("lease_id", id)
        }
        runCatching {
            ctx.contentResolver.call(
                Uri.parse("content://${HookIpc.APP}.prefs"),
                HookIpc.EVENT,
                HeadsetReceiver.ACTION_OFFICIAL_LEASE_RELEASE,
                extras,
            )
            Log.i(TAG, "lease released id=$id")
        }.onFailure { Log.w(TAG, "release failed: $it") }
    }
}
