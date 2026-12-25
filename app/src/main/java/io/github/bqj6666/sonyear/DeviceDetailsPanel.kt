package io.github.bqj6666.sonyear

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import dev.sonypods.protocol.ConnectionQualityMode
import java.util.WeakHashMap

/**
 * Injected Sony control panel inside AOSP Settings Bluetooth Device Details.
 */
object DeviceDetailsPanel {
    const val KEY = "sonyear_device_panel"

    @Volatile
    var showAncRow: Boolean = true

    @Volatile
    private var latestState: ControlPanel.State? = null

    private val callbacksByRoot = WeakHashMap<View, ControlPanel.Callbacks>()
    private val paletteByRoot = WeakHashMap<View, ThemeUtil.Palette>()

    fun buildView(
        ctx: Context,
        onCommand: (Command) -> Unit,
    ): LinearLayout {
        val modCtx = runCatching {
            if (ctx.packageName == HookIpc.APP) ctx
            else ctx.createPackageContext(HookIpc.APP, Context.CONTEXT_IGNORE_SECURITY)
        }.getOrDefault(ctx)
        val themed = android.view.ContextThemeWrapper(modCtx, R.style.Theme_SonyEar)
        val pal = ThemeUtil.Palette(themed)
        val callbacks = object : ControlPanel.Callbacks {
            override fun setAncMode(mode: Int) = onCommand(Command.SetAncMode(mode))
            override fun setAmbientLevel(level: Int) = onCommand(Command.SetAmbientLevel(level))
            override fun setAmbientVoiceMode(enabled: Boolean) = onCommand(Command.SetAmbientVoiceMode(enabled))
            override fun setWindNoiseReduction(enabled: Boolean) = onCommand(Command.SetWindNoiseReduction(enabled))
            override fun setDseeEnabled(enabled: Boolean) = onCommand(Command.SetDseeEnabled(enabled))
            override fun setConnectionQuality(mode: ConnectionQualityMode) = onCommand(Command.SetConnectionQuality(mode))
        }

        val root = LinearLayout(themed).apply {
            orientation = LinearLayout.VERTICAL
            tag = KEY
            val p = Math.round(8 * themed.resources.displayMetrics.density)
            setPadding(0, p, 0, p)
        }
        if (showAncRow) {
            root.addView(ControlPanel.buildAncRow(themed, pal) { callbacks.setAncMode(it) })
        }
        root.addView(ControlPanel.buildSonyCard(themed, pal, callbacks))
        callbacksByRoot[root] = callbacks
        paletteByRoot[root] = pal
        ControlPanel.refresh(root, pal, latestState ?: ControlPanel.State(), callbacks)
        return root
    }

    fun refresh(root: View, state: ControlPanel.State) {
        latestState = state
        val cb = callbacksByRoot[root] ?: return
        val pal = paletteByRoot[root] ?: return
        ControlPanel.refresh(root, pal, state, cb)
    }

    fun refreshFromLatest(root: View) {
        val st = latestState ?: return
        refresh(root, st)
    }

    fun refreshAll(rootView: View?, state: ControlPanel.State) {
        latestState = state
        val root = rootView ?: return
        fun walk(v: View) {
            if (v.tag == KEY) {
                refresh(v, state)
            }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) {
                    walk(v.getChildAt(i))
                }
            }
        }
        walk(root)
    }

    sealed class Command {
        data class SetAncMode(val mode: Int) : Command()
        data class SetAmbientLevel(val level: Int) : Command()
        data class SetAmbientVoiceMode(val enabled: Boolean) : Command()
        data class SetWindNoiseReduction(val enabled: Boolean) : Command()
        data class SetDseeEnabled(val enabled: Boolean) : Command()
        data class SetConnectionQuality(val mode: ConnectionQualityMode) : Command()
    }
}
