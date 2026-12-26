package io.github.bqj6666.sonyear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Process
import android.content.IntentFilter

/** Authentication uses the host's Binder UID, never a module Context's package name. */
internal object HookIpc {
    const val APP = "io.github.bqj6666.sonyear"
    const val GMS = "com.google.android.gms"
    const val SETTINGS = "com.android.settings"
    const val SYSTEM_UI = "com.android.systemui"
    const val SOUND_CONNECT = "com.sony.songpal.mdr"
    const val PERMISSION = "$APP.permission.HOOK_IPC"
    const val EVENT = "hook_event"

    fun enforceCaller(
        context: Context,
        allowSettings: Boolean = true,
        allowSoundConnect: Boolean = false,
        allowSystemUi: Boolean = false,
    ) {
        val callerUid = Binder.getCallingUid()
        if (!allows(callerUid, Process.myUid(), allowSettings, allowSoundConnect, allowSystemUi) { pkg ->
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationInfo(pkg, 0).uid
            }
        ) {
            android.util.Log.w("SonyEar/HookIpc", "Rejected IPC caller uid=$callerUid (settings=$allowSettings, sysUi=$allowSystemUi, sc=$allowSoundConnect)")
            throw SecurityException("Untrusted hook IPC caller: uid=$callerUid")
        }
    }

    fun isPackageUid(context: Context, uid: Int, pkg: String): Boolean =
        matchesPackageUid(uid, pkg) { p ->
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(p, 0).uid
        }

    internal fun matchesPackageUid(
        uid: Int,
        pkg: String,
        installedUid: (String) -> Int,
    ): Boolean {
        if (uid < 0) return false
        return try {
            val targetUid = installedUid(pkg)
            targetUid >= 0 && (uid % 100000) == (targetUid % 100000)
        } catch (_: Exception) {
            false
        }
    }

    internal fun allows(
        uid: Int,
        ownUid: Int,
        allowSettings: Boolean,
        allowSoundConnect: Boolean = false,
        allowSystemUi: Boolean = false,
        installedUid: (String) -> Int,
    ): Boolean {
        if (uid == ownUid) return true
        if (uid < 0) return false
        val callerAppId = uid % 100000
        val allowed = buildList {
            add(GMS)
            if (allowSettings) add(SETTINGS)
            if (allowSoundConnect) add(SOUND_CONNECT)
            if (allowSystemUi) add(SYSTEM_UI)
        }
        return allowed.any { pkg ->
            try {
                val targetUid = installedUid(pkg)
                targetUid >= 0 && callerAppId == (targetUid % 100000)
            } catch (_: Exception) {
                false
            }
        }
    }

    fun sendToApp(context: Context, intent: Intent) {
        context.contentResolver.call(Uri.parse("content://$APP.prefs"), EVENT, intent.action, intent.extras)
    }

    fun registerInternal(context: Context, receiver: BroadcastReceiver?, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, PERMISSION, null, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter, PERMISSION, null)
        }
    }
}
