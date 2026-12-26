package io.github.bqj6666.sonyear

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import dev.sonypods.protocol.ConnectionQualityMode
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import java.util.WeakHashMap

/**
 * Injected Sony control panel inside AOSP Settings Bluetooth Device Details.
 * Aligns visually and structurally with Material 3 Expressive Settings panels
 * while hosting strictly Sony controls and preserving safe cross-process contexts.
 */
object DeviceDetailsPanel {
    private const val TAG = "SonyEarPanel"
    const val KEY = "sonyear_device_panel"
    private const val TRANSPARENT_BG = 0x00000000

    /** Whether to render the self-drawn 3-mode Sony ANC icon toggle row. */
    @Volatile
    var showAncRow: Boolean = true

    /** Whether Wind / DSEE are delegated to native AOSP ActionSwitchPreference rows. */
    @Volatile
    var hideNativeDelegatedRows: Boolean = false

    /** Latest known state used as fallback when a recycled/re-created panel attaches. */
    @Volatile
    private var latestState: ControlPanel.State? = null

    // Per-root click guard: double safety alongside isEnabled so disconnected taps never leak.
    private val enabledByRoot = IdentityHashMap<View, Boolean>()
    private val stateByRoot = WeakHashMap<View, ControlPanel.State>()
    private val callbacksByRoot = WeakHashMap<View, ControlPanel.Callbacks>()
    private val paletteByRoot = WeakHashMap<View, ThemeUtil.Palette>()
    private val hostCtxByRoot = WeakHashMap<View, WeakReference<Context>>()
    private val cqDialogs = WeakHashMap<View, AlertDialog>()

    fun buildView(
        ctx: Context,
        onCommand: (Command) -> Unit,
    ): LinearLayout {
        val themed = themedAppCtx(ctx)
        val pal = ThemeUtil.Palette(themed)
        val root = LinearLayout(themed).apply {
            orientation = LinearLayout.VERTICAL
            tag = KEY
            setPadding(0, 0, 0, 0)
        }
        hostCtxByRoot[root] = WeakReference(ctx)

        val safeCommand: (Command) -> Unit = { cmd ->
            if (enabledByRoot[root] == true) onCommand(cmd)
        }
        val callbacks = object : ControlPanel.Callbacks {
            override fun setAncMode(mode: Int) = safeCommand(Command.SetAncMode(mode))
            override fun setAmbientLevel(level: Int) = safeCommand(Command.SetAmbientLevel(level))
            override fun setAmbientVoiceMode(enabled: Boolean) = safeCommand(Command.SetAmbientVoiceMode(enabled))
            override fun setWindNoiseReduction(enabled: Boolean) = safeCommand(Command.SetWindNoiseReduction(enabled))
            override fun setDseeEnabled(enabled: Boolean) = safeCommand(Command.SetDseeEnabled(enabled))
            override fun setConnectionQuality(mode: ConnectionQualityMode) = safeCommand(Command.SetConnectionQuality(mode))
        }

        // Guard ANC row construction so unexpected cross-process resource issues never collapse the panel.
        try {
            root.addView(
                ControlPanel.buildAncRow(themed, pal) { mode -> safeCommand(Command.SetAncMode(mode)) },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "anc row build fail", t)
        }

        val sonyCard = ControlPanel.buildSonyCard(
            ctx = themed,
            pal = pal,
            callbacks = callbacks,
            cardBg = TRANSPARENT_BG,
            onPickConnQuality = { showConnectionQualityDialog(root, safeCommand) },
        )
        root.addView(
            sonyCard,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        callbacksByRoot[root] = callbacks
        paletteByRoot[root] = pal
        refresh(root, latestState ?: ControlPanel.State())

        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                cqDialogs.remove(v)?.dismiss()
            }
        })
        return root
    }

    /** Create an app-themed context safely when running inside com.android.settings. */
    private fun themedAppCtx(ctx: Context): Context {
        val modCtx = runCatching {
            if (ctx.packageName == HookIpc.APP) ctx
            else ctx.createPackageContext(HookIpc.APP, Context.CONTEXT_IGNORE_SECURITY)
        }.getOrDefault(ctx)
        return ContextThemeWrapper(modCtx, R.style.Theme_SonyEar)
    }

    private fun findActivity(ctx: Context?): Activity? {
        var host = ctx ?: return null
        while (host is ContextWrapper && host !is Activity) {
            val base = host.baseContext
            if (base === host) return null
            host = base
        }
        return host as? Activity
    }

    private fun showConnectionQualityDialog(root: View, onCommand: (Command) -> Unit) {
        val state = stateByRoot[root] ?: return
        refresh(root, state)
        if (!root.isAttachedToWindow || !state.connected || !state.ready ||
            !state.connQualitySupported || !state.connQualityEnabled ||
            state.connQualitySwitching || cqDialogs[root] != null
        ) {
            return
        }
        // Always host dialogs on the Settings Activity context (createPackageContext has no window token).
        val activity = findActivity(hostCtxByRoot[root]?.get()) ?: findActivity(root.context) ?: return
        if (activity.isFinishing || activity.isDestroyed) return

        val options = arrayOf(
            ConnectionQualityMode.SOUND_QUALITY_PRIOR,
            ConnectionQualityMode.CONNECTION_QUALITY_PRIOR,
        )
        val labels = Array(options.size) { i ->
            ControlPanel.connectionQualityLabel(root.context, options[i].name)
        }
        val checkedIdx = options.indexOfFirst { it.name == state.connQualityMode }

        val dialog = AlertDialog.Builder(activity)
            .setTitle(Lang.t(root.context, "连接质量", "連線品質", "Connection quality"))
            .setSingleChoiceItems(labels, checkedIdx) { d, which ->
                val selected = options.getOrNull(which)
                val current = stateByRoot[root]
                d.dismiss()
                if (selected != null && root.isAttachedToWindow &&
                    current?.connected == true && current.ready &&
                    current.connQualitySupported && current.connQualityEnabled &&
                    !current.connQualitySwitching &&
                    current.connQualityMode != selected.name
                ) {
                    showConnectionQualityConfirmDialog(root, activity, selected, current.leaEnabled, onCommand)
                }
            }
            .setNegativeButton(Lang.t(root.context, "取消", "取消", "Cancel"), null)
            .create()

        dialog.setOnDismissListener {
            if (cqDialogs[root] === dialog) cqDialogs.remove(root)
            stateByRoot[root]?.let { refresh(root, it) }
        }
        cqDialogs[root] = dialog
        try {
            dialog.show()
        } catch (t: WindowManager.BadTokenException) {
            if (cqDialogs[root] === dialog) cqDialogs.remove(root)
            Log.w(TAG, "connection quality dialog host closed", t)
        }
    }

    private fun showConnectionQualityConfirmDialog(
        root: View,
        activity: Activity,
        selected: ConnectionQualityMode,
        leAudioEnabled: Boolean,
        onCommand: (Command) -> Unit,
    ) {
        if (!root.isAttachedToWindow || activity.isFinishing || activity.isDestroyed) return
        val label = ControlPanel.connectionQualityLabel(root.context, selected.name)
        val msg = DeviceSettingsCore.connectionQualityConfirmMessage(root.context, label, leAudioEnabled)
        val confirmDialog = AlertDialog.Builder(activity)
            .setTitle(Lang.t(root.context, "确认切换连接质量？", "確認切換連線品質？", "Switch connection quality?"))
            .setMessage(msg)
            .setNegativeButton(Lang.t(root.context, "取消", "取消", "Cancel"), null)
            .setPositiveButton(Lang.t(root.context, "确定", "確定", "Confirm")) { _, _ ->
                val current = stateByRoot[root]
                if (root.isAttachedToWindow &&
                    current?.connected == true && current.ready &&
                    current.connQualitySupported && current.connQualityEnabled &&
                    !current.connQualitySwitching &&
                    current.connQualityMode != selected.name
                ) {
                    onCommand(Command.SetConnectionQuality(selected))
                }
            }
            .create()

        confirmDialog.setOnDismissListener {
            if (cqDialogs[root] === confirmDialog) cqDialogs.remove(root)
            stateByRoot[root]?.let { refresh(root, it) }
        }
        cqDialogs[root] = confirmDialog
        try {
            confirmDialog.show()
        } catch (t: WindowManager.BadTokenException) {
            if (cqDialogs[root] === confirmDialog) cqDialogs.remove(root)
            Log.w(TAG, "connection quality confirm dialog host closed", t)
        }
    }

    fun refresh(root: View, state: ControlPanel.State) {
        latestState = state
        stateByRoot[root] = state
        val enabled = state.connected && state.ready
        enabledByRoot[root] = enabled

        val activeDialog = cqDialogs[root]
        if (activeDialog != null && (!enabled || !state.connQualitySupported ||
                !state.connQualityEnabled || state.connQualitySwitching)
        ) {
            cqDialogs.remove(root)?.dismiss()
        }

        val cb = callbacksByRoot[root] ?: return
        val pal = paletteByRoot[root] ?: ThemeUtil.Palette(root.context).also { paletteByRoot[root] = it }
        ControlPanel.refresh(
            root,
            pal,
            state,
            cb,
            showAncRow = showAncRow,
            hideNativeDelegatedRows = hideNativeDelegatedRows,
        )
    }

    fun refreshFromLatest(root: View) {
        val st = latestState ?: return
        refresh(root, st)
    }

    /**
     * Refresh all live panel instances both under [rootView] and tracked in [callbacksByRoot],
     * cleaning up detached dead references after AOSP Settings preference reordering.
     */
    fun refreshAll(rootView: View?, state: ControlPanel.State) {
        latestState = state
        val roots = IdentityHashMap<View, Boolean>()
        fun walk(v: View) {
            if (v.tag == KEY) {
                roots[v] = true
                return
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    walk(v.getChildAt(i))
                }
            }
        }
        if (rootView != null) walk(rootView)
        val tracked = ArrayList<View>(callbacksByRoot.keys)
        for (v in tracked) roots[v] = true

        for (v in tracked) {
            if (!v.isAttachedToWindow && v.parent == null && v.windowToken == null) {
                callbacksByRoot.remove(v)
                paletteByRoot.remove(v)
                enabledByRoot.remove(v)
                stateByRoot.remove(v)
                hostCtxByRoot.remove(v)
                cqDialogs.remove(v)?.dismiss()
                roots.remove(v)
            }
        }
        for (r in roots.keys) refresh(r, state)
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
