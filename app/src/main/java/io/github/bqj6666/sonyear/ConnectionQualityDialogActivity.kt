package io.github.bqj6666.sonyear

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.sonypods.protocol.ConnectionQualityMode

/**
 * Translucent dialog host launched from the native Android 17 Bluetooth Device Details
 * Connection quality row via [DeviceSettingPendingIntentAction].
 * Presents a mode picker followed by a confirmation dialog warning about headset reboot
 * and automatic LE Audio (LC3) deactivation when active.
 */
class ConnectionQualityDialogActivity : AppCompatActivity() {

    private var pal: ThemeUtil.Palette? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SonyEngineManager.ensureStarted(this)
        val state = SonyEngineManager.state.value
        if (state.connectedDevice == null || !state.capabilitiesKnown ||
            state.connectionQualityEnabled == false || state.connectionQualitySwitching
        ) {
            finish()
            return
        }
        val palette = ThemeUtil.Palette(this)
        pal = palette
        showSelectionDialog(palette)
    }

    private fun showSelectionDialog(palette: ThemeUtil.Palette) {
        val state = SonyEngineManager.state.value
        val options = arrayOf(
            ConnectionQualityMode.SOUND_QUALITY_PRIOR,
            ConnectionQualityMode.CONNECTION_QUALITY_PRIOR,
        )
        val labels = Array(options.size) { i ->
            ControlPanel.connectionQualityLabel(this, options[i].name)
        }
        val checkedIdx = options.indexOfFirst { it == state.connectionQualityMode }
        var movingToConfirm = false

        val dialog = M3Blur.showAlertDialog(
            MaterialAlertDialogBuilder(this)
                .setTitle(Lang.t(this, "连接质量", "連線品質", "Connection quality"))
                .setSingleChoiceItems(labels, checkedIdx) { d, which ->
                    val selected = options.getOrNull(which)
                    val cur = SonyEngineManager.state.value
                    if (selected == null || cur.connectedDevice == null || !cur.capabilitiesKnown ||
                        cur.connectionQualityEnabled == false || cur.connectionQualitySwitching ||
                        cur.connectionQualityMode == selected
                    ) {
                        d.dismiss()
                        return@setSingleChoiceItems
                    }
                    movingToConfirm = true
                    d.dismiss()
                    showConfirmDialog(palette, selected)
                }
                .setNegativeButton(Lang.t(this, "取消", "取消", "Cancel"), null),
            palette,
        )
        dialog.setOnDismissListener {
            if (!movingToConfirm && !isFinishing) {
                finish()
            }
        }
    }

    private fun showConfirmDialog(
        palette: ThemeUtil.Palette,
        selected: ConnectionQualityMode,
    ) {
        if (isFinishing || isDestroyed) return
        val cur = SonyEngineManager.state.value
        val leAudioOn = DeviceSettingsCore.isLeAudioEnabled(cur.leaState.enabled)
        val label = ControlPanel.connectionQualityLabel(this, selected.name)
        val msg = DeviceSettingsCore.connectionQualityConfirmMessage(this, label, leAudioOn)

        val confirmDialog = M3Blur.showAlertDialog(
            MaterialAlertDialogBuilder(this)
                .setTitle(Lang.t(this, "确认切换连接质量？", "確認切換連線品質？", "Switch connection quality?"))
                .setMessage(msg)
                .setNegativeButton(Lang.t(this, "取消", "取消", "Cancel"), null)
                .setPositiveButton(Lang.t(this, "确定", "確定", "Confirm")) { _, _ ->
                    val latest = SonyEngineManager.state.value
                    if (latest.connectedDevice != null && latest.capabilitiesKnown &&
                        latest.connectionQualityEnabled != false && !latest.connectionQualitySwitching &&
                        latest.connectionQualityMode != selected
                    ) {
                        SonyControlBridge.setConnectionQuality(selected)
                    }
                },
            palette,
        )
        confirmDialog.setOnDismissListener {
            if (!isFinishing) {
                finish()
            }
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
