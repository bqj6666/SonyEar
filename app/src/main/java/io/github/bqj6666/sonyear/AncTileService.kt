package io.github.bqj6666.sonyear

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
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
            openApp()
            return
        }
        val next = SonyAncModel.nextCycleMode(AncBridge.getCurrentMode())
        AncBridge.setAncMode(next, "qs-tile")
        updateTile()
    }

    private fun openApp() {
        runCatching {
            val i = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(
                        this,
                        0,
                        i,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(i)
            }
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val connected = SonyEngineManager.isConnected()
        val supported = AncBridge.getAncStatus() == AncBridge.STATUS_SUPPORTED
        if (!connected || !supported) {
            tile.state = Tile.STATE_INACTIVE
            tile.label = Lang.t(this, "降噪控制", "降噪控制", "Noise Control")
            tile.subtitle = if (!connected) {
                Lang.t(this, "未连接 · 点按打开应用", "未連線 · 點按開啟應用", "Not connected · Tap to open")
            } else {
                Lang.t(this, "不支持 · 点按打开", "不支援 · 點按開啟", "Unsupported · Tap to open")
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
