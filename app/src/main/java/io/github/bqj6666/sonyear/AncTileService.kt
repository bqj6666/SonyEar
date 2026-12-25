package io.github.bqj6666.sonyear

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * AOSP Quick Settings tile cycling Sony noise control modes: Off -> ANC -> Ambient -> Off.
 */
class AncTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        SonyEngineManager.ensureStarted(applicationContext)
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        SonyEngineManager.ensureStarted(applicationContext)
        if (!SonyEngineManager.isConnected() || AncBridge.getAncStatus() != AncBridge.STATUS_SUPPORTED) {
            updateTile()
            return
        }
        val next = SonyAncModel.nextCycleMode(AncBridge.getCurrentMode())
        AncBridge.setAncMode(next, "qs-tile")
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val connected = SonyEngineManager.isConnected()
        val supported = AncBridge.getAncStatus() == AncBridge.STATUS_SUPPORTED
        if (!connected || !supported) {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.label = Lang.t(this, "降噪控制", "降噪控制", "Noise Control")
            tile.subtitle = if (!connected) {
                Lang.t(this, "未连接", "未連線", "Disconnected")
            } else {
                Lang.t(this, "不支持", "不支援", "Unsupported")
            }
            tile.icon = Icon.createWithResource(this, R.drawable.ic_anc_off)
            tile.updateTile()
            return
        }
        val cur = AncBridge.getCurrentMode()
        tile.state = if (cur == SonyAncModel.UI_MODE_OFF) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = SonyAncModel.modeLabel(cur, this)
        tile.subtitle = SonyEngineManager.connectedName()
        tile.icon = Icon.createWithResource(this, SonyAncModel.modeIconRes(cur))
        tile.updateTile()
    }

    companion object {
        @JvmStatic
        fun requestRefresh(ctx: Context) {
            runCatching {
                requestListeningState(ctx, ComponentName(ctx, AncTileService::class.java))
            }
        }
    }
}
