package io.github.bqj6666.sonyear

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import dev.sonypods.headphones.HeadphoneFeature
import dev.sonypods.protocol.ConnectionQualityMode

/**
 * Cross-process bridge between the App process and LSPosed hooks
 * (GMS Fast Pair, Settings Bluetooth Details, and optional Sound Connect handover).
 */
class PrefsProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        CtrlBus.bind(context)
        context?.let { SonyEngineManager.ensureStarted(it) }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? {
        val ctx = requireNotNull(context)
        val key = uri.lastPathSegment ?: return null
        if (key == "wallpaper_commit") {
            HookIpc.enforceCaller(ctx, allowSettings = true, allowSoundConnect = false, allowSystemUi = true)
            val wpId = uri.getQueryParameter("wpId")?.toIntOrNull() ?: 0
            val isLive = uri.getQueryParameter("live") == "1"
            val token = Binder.clearCallingIdentity()
            val ok = try {
                AppBackground.saveExternalWallpaperSnapshot(
                    ctx,
                    AppBackground.externalWallpaperStagingFile(ctx),
                    wpId,
                    isLive,
                )
            } finally {
                Binder.restoreCallingIdentity(token)
            }
            return MatrixCursor(arrayOf("_key", "_value")).apply {
                addRow(arrayOf<Any>(key, if (ok) 1 else 0))
            }
        }
        HookIpc.enforceCaller(ctx, allowSettings = true, allowSoundConnect = false, allowSystemUi = true)
        if (key == "dc_cmd") {
            val token = Binder.clearCallingIdentity()
            try {
                return handleDcCmd(ctx, uri)
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
        val sp = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val value: Int = when {
            key == "lang" -> sp.getInt("lang", 0)
            key == "bg_mode" -> AppBackground.mode(ctx)
            key == IconStore.KEY_VER -> sp.getInt(IconStore.KEY_VER, 0)
            key.startsWith("feat_") -> if (sp.getBoolean(key, true)) 1 else 0
            else -> return null
        }
        return MatrixCursor(arrayOf("_key", "_value")).apply {
            addRow(arrayOf<Any>(key, value))
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = requireNotNull(context)
        if (uri.lastPathSegment == "wallpaper_cache") {
            HookIpc.enforceCaller(ctx, allowSettings = true, allowSoundConnect = false, allowSystemUi = true)
            if (mode != "w" && mode != "wt") throw SecurityException("Wallpaper staging is write-only")
            val token = Binder.clearCallingIdentity()
            return try {
                val staging = AppBackground.externalWallpaperStagingFile(ctx)
                staging.parentFile?.mkdirs()
                ParcelFileDescriptor.open(
                    staging,
                    ParcelFileDescriptor.MODE_WRITE_ONLY or
                        ParcelFileDescriptor.MODE_CREATE or
                        ParcelFileDescriptor.MODE_TRUNCATE,
                )
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
        HookIpc.enforceCaller(ctx, allowSettings = true, allowSoundConnect = false, allowSystemUi = true)
        if (mode != "r") throw SecurityException("Icon is read-only")
        if (uri.lastPathSegment != "sony_icon") return super.openFile(uri, mode)
        val file = IconStore.effectiveFile(ctx) ?: return null
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (t: Throwable) {
            Log.w(TAG, "openFile sony_icon failed: $t")
            null
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = requireNotNull(context)
        val isHandover = arg == HeadsetReceiver.ACTION_OFFICIAL_LEASE_ACQUIRE ||
            arg == HeadsetReceiver.ACTION_OFFICIAL_LEASE_RELEASE
        val isSysUiPong = arg == EnvProbe.ACTION_SYSTEMUI_PONG
        HookIpc.enforceCaller(
            ctx,
            allowSettings = false,
            allowSoundConnect = isHandover,
            allowSystemUi = isSysUiPong,
        )
        require(method == HookIpc.EVENT && isAllowedHookEvent(arg)) { "Unknown hook event: $arg" }
        val action = requireNotNull(arg)
        val intent = Intent(action).setPackage(HookIpc.APP)
        if (extras != null) intent.putExtras(extras)
        Handler(Looper.getMainLooper()).post {
            when {
                action == HeadsetReceiver.ACTION_OFFICIAL_LEASE_ACQUIRE -> {
                    val leaseId = extras?.getString("lease_id") ?: "sc-default"
                    val token = extras?.getBinder("lease_token")
                    SonyEngineManager.acquireOfficialLease(ctx, leaseId, token)
                }
                action == HeadsetReceiver.ACTION_OFFICIAL_LEASE_RELEASE -> {
                    val leaseId = extras?.getString("lease_id") ?: "sc-default"
                    SonyEngineManager.releaseOfficialLease(ctx, leaseId)
                }
                isBroadcastEvent(action) -> ctx.sendBroadcast(intent)
                else -> HeadsetReceiver().onReceive(ctx, intent)
            }
        }
        return Bundle.EMPTY
    }

    private fun handleDcCmd(ctx: Context, uri: Uri): Cursor? {
        val action = uri.getQueryParameter("action") ?: return null
        SonyEngineManager.ensureStarted(ctx)
        when (action) {
            "set_anc" -> {
                val mode = uri.getQueryParameter("mode")?.toIntOrNull() ?: -1
                if (SonyAncModel.isValidMode(mode)) AncBridge.setAncMode(mode, "settings-panel")
            }
            "set_ambient_level" -> {
                val level = uri.getQueryParameter("level")?.toIntOrNull() ?: return null
                SonyControlBridge.setAmbientLevel(level)
            }
            "set_ambient_voice" -> {
                val on = uri.getQueryParameter("enabled")?.toBooleanStrictOrNull() ?: return null
                SonyControlBridge.setAmbientVoiceMode(on)
            }
            "set_wind" -> {
                val on = uri.getQueryParameter("enabled")?.toBooleanStrictOrNull() ?: return null
                SonyControlBridge.setWindNoiseReduction(on)
            }
            "set_dsee" -> {
                val on = uri.getQueryParameter("enabled")?.toBooleanStrictOrNull() ?: return null
                SonyControlBridge.setUpscalingEnabled(on)
            }
            "set_conn_quality" -> {
                val modeName = uri.getQueryParameter("mode") ?: return null
                val mode = runCatching { ConnectionQualityMode.valueOf(modeName) }.getOrNull() ?: return null
                SonyControlBridge.setConnectionQuality(mode)
            }
            "fetch" -> return buildStateCursor(ctx)
        }
        return null
    }

    private fun buildStateCursor(ctx: Context): Cursor {
        val s = SonyEngineManager.state.value
        val dev = s.connectedDevice
        val addr = dev?.address
        val bat = BatteryStore.resolve(addr)
        val sp = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val ancSupported = SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_CONTROL)
        val supportsAmbient = SonyEngineManager.supportsFeature(s, HeadphoneFeature.AMBIENT_LEVEL) || ancSupported
        val windSupported = s.connectedProfile?.capabilities?.supportsWindNoiseReduction == true
        val dseeSupported = SonyEngineManager.supportsFeature(s, HeadphoneFeature.UPSCALING)
        val cqSupported = SonyEngineManager.supportsFeature(s, HeadphoneFeature.CONNECTION_QUALITY)

        val cursor = MatrixCursor(arrayOf("k", "v"))
        fun row(k: String, v: Any?) { cursor.addRow(arrayOf(k, v?.toString() ?: "")) }
        row("connected", if (dev != null) 1 else 0)
        row("ready", if (dev != null && s.capabilitiesKnown) 1 else 0)
        row("connectedAddr", addr ?: "")
        row("anc", SonyAncModel.toUiMode(s.noiseControlState.controlMode))
        row("ancSupported", if (ancSupported) 1 else 0)
        row("ambientLevel", s.noiseControlState.ambientLevel ?: 1)
        row("ambientVoice", if (s.noiseControlState.ambientVoiceMode) 1 else 0)
        row("supportsAmbient", if (supportsAmbient) 1 else 0)
        row("windSupported", if (windSupported) 1 else 0)
        row("windOn", if (s.noiseControlState.windNoiseReduction) 1 else 0)
        row("dseeSupported", if (dseeSupported) 1 else 0)
        row("dseeOn", if (s.upscalingEnabled == true) 1 else 0)
        row("dseeGen", s.soundQualityState.dseeGeneration?.name ?: "")
        row("connQualitySupported", if (cqSupported) 1 else 0)
        row("connQualityMode", s.connectionQualityMode?.name ?: "")
        row("connQualityEnabled", if (s.connectionQualityEnabled != false) 1 else 0)
        row("connQualitySwitching", if (s.connectionQualitySwitching) 1 else 0)
        row("leaEnabled", if (DeviceSettingsCore.isLeAudioEnabled(s.leaState.enabled)) 1 else 0)
        row("formFactor", bat.formFactor)
        row("battSingle", bat.single)
        row("battLeft", bat.left)
        row("battRight", bat.right)
        row("battCase", bat.cradle)
        row("battSystem", bat.system)
        row("hasIcon", if (IconStore.effectiveFile(ctx) != null) 1 else 0)
        row("iconVer", IconStore.version(ctx))
        row("officialEnabled", if (sp.getBoolean("feat_official_panel", true)) 1 else 0)
        row("selfDrawPanel", if (sp.getBoolean("feat_detail_anc_selfdraw", true)) 1 else 0)
        return cursor
    }

    override fun getType(uri: Uri): String {
        HookIpc.enforceCaller(requireNotNull(context))
        return "vnd.android.cursor.item/vnd.sonyear.pref"
    }

    override fun getTypeAnonymous(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    companion object {
        private const val TAG = "SonyEar/PrefsProvider"
        const val AUTHORITY = "io.github.bqj6666.sonyear.prefs"
        const val DC_CMD_URI = "content://$AUTHORITY/dc_cmd"
        const val WALLPAPER_SYNC_URI = "content://$AUTHORITY/wallpaper_sync"
        const val WALLPAPER_CACHE_URI = "content://$AUTHORITY/wallpaper_cache"
        const val WALLPAPER_COMMIT_URI = "content://$AUTHORITY/wallpaper_commit"
        const val ACTION_FP_CONNECTED = "io.github.bqj6666.sonyear.FASTPAIR_CONNECTED"
        const val ACTION_LE_ADDR_FOUND = "io.github.bqj6666.sonyear.ACTION_LE_ADDR_FOUND"

        private val BROADCAST_EVENTS = setOf(
            EnvProbe.ACTION_FASTPAIR_PONG,
            EnvProbe.ACTION_SYSTEMUI_PONG,
            ACTION_FP_CONNECTED,
            ACTION_LE_ADDR_FOUND,
        )

        private val HOOK_EVENTS = setOf(
            "android.bluetooth.device.action.ACL_CONNECTED",
            "android.bluetooth.device.action.ACL_DISCONNECTED",
            AncBridge.ACTION_FP_MODE_CHANGED,
            AncBridge.ACTION_FP_MODE_REQUEST,
            HeadsetReceiver.ACTION_FP_SHEET_CLOSED,
            PopupGate.ACTION_FP_NATIVE_SHOWN,
            HeadsetReceiver.ACTION_OFFICIAL_LEASE_ACQUIRE,
            HeadsetReceiver.ACTION_OFFICIAL_LEASE_RELEASE,
        ) + BROADCAST_EVENTS

        internal fun isAllowedHookEvent(action: String?): Boolean = action != null && action in HOOK_EVENTS

        internal fun isBroadcastEvent(action: String?): Boolean = action != null && action in BROADCAST_EVENTS
    }
}
