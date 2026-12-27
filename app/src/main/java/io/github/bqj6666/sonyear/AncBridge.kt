package io.github.bqj6666.sonyear

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log

/**
 * Bridges Sony 3-mode noise control state between [SonyEngineManager],
 * the App UI, notifications, QS tile, and GMS Fast Pair / Hearable Controls.
 */
object AncBridge {
    private const val TAG = "SonyEar/AncBridge"

    const val ACTION_FP_MODE_STATE = "io.github.bqj6666.sonyear.FASTPAIR_MODE_STATE"
    const val ACTION_FP_MODE_REQUEST = "io.github.bqj6666.sonyear.FASTPAIR_MODE_REQUEST"
    const val ACTION_FP_ANC_STATUS = "io.github.bqj6666.sonyear.FASTPAIR_ANC_STATUS"
    const val ACTION_FP_MODE_CHANGED = "io.github.bqj6666.sonyear.FASTPAIR_MODE_CHANGED"

    const val STATUS_PROBING = 0
    const val STATUS_SUPPORTED = 1
    const val STATUS_UNSUPPORTED = 2

    private val IPC_SOURCES = setOf("device-settings", "settings-panel", "fp-popup", "bridge")

    @Volatile private var sCtx: Context? = null
    @Volatile private var currentMode: Int = -1
    @Volatile private var ancStatus: Int = STATUS_PROBING
    @Volatile private var lastBlockedLogMs: Long = 0L
    private val ipcGuard = DeviceSettingsCore.AncIpcGuard()

    @JvmStatic
    fun bind(ctx: Context?) {
        if (ctx != null) sCtx = ctx.applicationContext
        CtrlBus.bind(ctx)
    }

    @JvmStatic
    fun getCurrentMode(): Int = currentMode

    @JvmStatic
    fun getAncStatus(): Int = ancStatus

    @JvmStatic
    fun updateFromSonyState(mode: Int, status: Int) {
        val modeChanged = currentMode != mode
        val statusChanged = ancStatus != status
        currentMode = mode
        ancStatus = status
        if (mode < 0) {
            ipcGuard.reset()
        }
        if (modeChanged || statusChanged) {
            sendModeState()
            sendAncStatus(status)
            CtrlBus.postDcChanged()
        }
    }

    @JvmStatic
    fun setAncMode(uiMode: Int, source: String = "ui") {
        val sonyMode = SonyAncModel.toSonyMode(uiMode) ?: return
        val liveUiMode = SonyAncModel.toUiMode(SonyEngineManager.state.value.noiseControlState.controlMode)
        if (uiMode == currentMode && uiMode == liveUiMode) {
            return
        }
        val nowMs = SystemClock.elapsedRealtime()
        if (source in IPC_SOURCES) {
            val decision = ipcGuard.evaluateExternalTransition(uiMode, nowMs)
            if (!decision.accepted) {
                if (nowMs - lastBlockedLogMs >= 500L) {
                    lastBlockedLogMs = nowMs
                    AppLog.w("AncBridge", "blocked uiMode=$uiMode cur=$currentMode source=$source reason=${decision.reason}")
                }
                return
            }
        } else {
            ipcGuard.reset()
        }
        Log.i(TAG, "setAncMode uiMode=$uiMode sonyMode=$sonyMode source=$source")
        AppLog.i("AncBridge", "setAncMode uiMode=$uiMode prev=$currentMode source=$source")
        currentMode = uiMode
        SonyEngineManager.setNoiseControlMode(sonyMode)
        sendModeState()
        CtrlBus.postDcChanged()
        sCtx?.let {
            DeviceNotif.update(it)
            AncTileService.requestRefresh(it)
        }
    }

    @JvmStatic
    fun sendModeState() {
        val mode = currentMode
        if (mode < 0) return
        val c = sCtx ?: return
        runCatching {
            c.sendBroadcast(
                Intent(ACTION_FP_MODE_STATE)
                    .setPackage(PopupGate.PKG_GMS)
                    .putExtra("mode", mode)
            )
        }.onFailure { Log.w(TAG, "sendModeState fail: $it") }
    }

    @JvmStatic
    fun sendAncStatus(status: Int = ancStatus) {
        val c = sCtx ?: return
        val modes = if (status == STATUS_SUPPORTED) SonyAncModel.SUPPORTED_MODES else IntArray(0)
        runCatching {
            c.sendBroadcast(
                Intent(ACTION_FP_ANC_STATUS)
                    .setPackage(PopupGate.PKG_GMS)
                    .putExtra("status", status)
                    .putExtra("ui_modes", modes)
            )
        }.onFailure { Log.w(TAG, "sendAncStatus fail: $it") }
    }
}
