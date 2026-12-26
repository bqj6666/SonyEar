package io.github.bqj6666.sonyear

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Clean AOSP + Sony settings screen aligned with FxxkMoondrop's M3 Expressive layout.
 * Strictly excludes Xiaomi/HyperOS integration, Custom Mapping, and Moondrop-only tools.
 */
class SettingsFragment : Fragment() {
    private data class HookSwitchEntry(
        val key: String,
        val defaultValue: Boolean,
        val row: LinearLayout,
        val sw: MaterialSwitch,
    )

    private lateinit var pal: ThemeUtil.Palette

    private val rebuildHandler = Handler(Looper.getMainLooper())
    private val rebuildRunnable: Runnable = object : Runnable {
        override fun run() {
            rebuildHandler.removeCallbacks(this)
            val act = activity
            if (isAdded && act != null && !act.isFinishing) act.recreate()
        }
    }

    private var runModeNameTv: TextView? = null
    private var runModeDetailTv: TextView? = null
    private var iconRowSubTv: TextView? = null
    private var iconStateTv: TextView? = null
    private var iconSpinView: View? = null
    private var restoreIconBtn: MaterialButton? = null
    private var battOptSubTv: TextView? = null

    private var hookHintLabel: TextView? = null
    private var syncingHooks = false
    private val hookSwitchEntries = ArrayList<HookSwitchEntry>()
    private var hookStyleRow: View? = null
    private var hookHeaderStyleRow: View? = null
    private var hookTimingRow: View? = null
    private var hookDelayRow: View? = null

    private var tandemDebugRow: View? = null
    private var debugLogRow: View? = null

    private var updPendingRow: View? = null
    private var updPendingTitleTv: TextView? = null
    private val updSubRows = ArrayList<View>()
    private var checkingUpdate = false

    private val iconPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) saveIconFromUri(uri)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val act = requireActivity()
        Lang.refresh(act)
        pal = ThemeUtil.Palette(act)
        val sp = act.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val hookOff = !EnvProbe.hookUsable()
        hookSwitchEntries.clear()
        updSubRows.clear()

        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(M3Ui.pageBackgroundColor(act, pal))
        }

        val page = M3Ui.largeHeaderPage(act, pal, Lang.t(act, "设置", "設定", "Settings"))
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(16))
        }

        // 1. Run mode
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "运行模式", "執行模式", "Run mode")))
        val rowRunMode = M3Ui.listRow(
            act, pal, R.drawable.ic_info,
            EnvProbe.runModeName(act),
            EnvProbe.runModeDetail(act),
            null,
        ) { recheckRunMode() }
        findRowLabels(rowRunMode)?.let { (t, s) ->
            runModeNameTv = t
            runModeDetailTv = s
        }
        box.addView(M3Ui.groupCard(act, pal, rowRunMode))

        // 2. Appearance
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "外观", "外觀", "Appearance")))
        val rowTheme = M3Ui.listRow(
            act, pal, R.drawable.ic_settings,
            Lang.t(act, "主题设置", "主題設定", "Theme settings"),
            Lang.t(act, "动态取色、AMOLED、模糊与缩放", "動態取色、AMOLED、模糊與縮放", "Colors, AMOLED, blur & UI scale"),
            M3Ui.chevron(act, pal.onVariant),
        ) { startActivity(Intent(act, ThemeSettingsActivity::class.java)) }

        val rowCards = M3Ui.listRow(
            act, pal, R.drawable.ic_tune,
            Lang.t(act, "管理卡片", "管理卡片", "Manage cards"),
            Lang.t(act, "调整概览页卡片顺序与显隐", "調整概覽頁卡片順序與顯示", "Reorder and hide overview cards"),
            M3Ui.chevron(act, pal.onVariant),
        ) { startActivity(Intent(act, OverviewCardsActivity::class.java)) }

        val langItems = arrayOf(
            Lang.t(act, "跟随系统", "跟隨系統", "System"),
            "简体中文",
            "繁體中文",
            "English",
        )
        val rowLang = M3Ui.dropdownRow(
            act, pal,
            Lang.t(act, "语言 / Language", "語言 / Language", "Language"),
            null,
            langItems,
            Lang.dropdownIndexForMode(Lang.mode(act)),
        ) { idx ->
            val newMode = Lang.modeForDropdownIndex(idx)
            sp.edit().putInt("lang", newMode).commit()
            Lang.refresh(act)
            scheduleRebuild(0L)
        }
        box.addView(M3Ui.groupCard(act, pal, rowTheme, rowCards, rowLang))

        // 3. Permissions, Logs & Popup Icon
        box.addView(
            M3Ui.sectionTitle(
                act, pal,
                Lang.t(act, "权限、日志与图标", "權限、日誌與圖示", "Permissions, Logs & Icon"),
            ),
        )
        val rowPerm = M3Ui.listRow(
            act, pal, R.drawable.ic_shield,
            Lang.t(act, "检查权限", "檢查權限", "Check permissions"),
            Lang.t(act, "蓝牙、通知、后台与模块状态", "藍牙、通知、背景與模組狀態", "Bluetooth, notification & module status"),
            M3Ui.chevron(act, pal.onVariant),
        ) { startActivity(Intent(act, PermissionActivity::class.java)) }

        val rowExport = M3Ui.listRow(
            act, pal, R.drawable.ic_description,
            Lang.t(act, "导出日志", "匯出日誌", "Export logs"),
            Lang.t(act, "打包诊断日志为 ZIP", "打包診斷日誌為 ZIP", "Save diagnostics as ZIP"),
            M3Ui.chevron(act, pal.onVariant),
        ) { showExportDialog() }

        val iconState = TextView(act).apply {
            textSize = 14f
            setTextColor(pal.primary)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val iconSpin = M3Ui.circularLoader(act, 18, pal.primary).apply {
            visibility = View.GONE
        }
        val restoreBtn = M3Ui.textActionButton(
            act, pal,
            Lang.t(act, "恢复自动", "恢復自動", "Auto"),
        ) {
            resetCustomIcon()
        }
        val iconTrail = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconState, LinearLayout.LayoutParams(-2, -2))
            addView(restoreBtn, LinearLayout.LayoutParams(-2, -2))
        }
        val iconSlot = FrameLayout(act).apply {
            addView(iconTrail, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(iconSpin, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        iconStateTv = iconState
        iconSpinView = iconSpin
        restoreIconBtn = restoreBtn
        val rowIcon = M3Ui.listRow(
            act, pal, R.drawable.ic_image,
            Lang.t(act, "弹窗图标", "彈窗圖示", "Popup icon"),
            iconSubText(act),
            iconSlot,
        ) { pickIcon() }
        iconRowSubTv = findRowLabels(rowIcon)?.second
        refreshIconState(act)
        box.addView(M3Ui.groupCard(act, pal, rowPerm, rowExport, rowIcon))

        // 4. AOSP Integration (GMS / Settings rows hook-gated; Sound Connect handover stays unlocked)
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "AOSP 系统集成", "AOSP 系統整合", "AOSP Integration")))
        val hintTv = TextView(act).apply {
            text = Lang.t(
                act,
                "FastPairHook 未激活，GMS / 详情页集成不可用",
                "FastPairHook 未啟用，GMS / 詳情頁整合不可用",
                "FastPairHook inactive; GMS / Bluetooth details hooks disabled",
            )
            textSize = 13f
            setTextColor(pal.onVariant)
            setPadding(dp(24), dp(2), dp(24), dp(8))
            visibility = if (hookOff) View.VISIBLE else View.GONE
        }
        hookHintLabel = hintTv
        box.addView(hintTv, LinearLayout.LayoutParams(-1, -2))

        val rowOfficial = makeHookSwitchRow(
            "feat_official_panel",
            R.drawable.ic_headphones,
            Lang.t(act, "官方降噪面板", "官方降噪面板", "Official noise-control panel"),
            Lang.t(act, "桥接 Google Fast Pair Hearable Controls", "橋接 Google Fast Pair Hearable Controls", "Bridge Google Hearable Controls"),
            true,
            !hookOff,
        )

        val rowDetail = makeHookSwitchRow(
            "feat_detail_panel",
            R.drawable.ic_tune,
            Lang.t(act, "蓝牙详情页面板", "藍牙詳情頁面板", "Bluetooth details panel"),
            Lang.t(act, "在系统蓝牙详情页注入 Sony 控制项", "在系統藍牙詳情頁注入 Sony 控制項", "Inject Sony controls in Bluetooth details"),
            true,
            !hookOff,
        )

        val styleItems = arrayOf(
            Lang.t(act, "自绘面板", "自繪面板", "Custom panel"),
            Lang.t(act, "官方面板", "官方面板", "Official panel"),
        )
        val rowStyle = M3Ui.dropdownRow(
            act, pal,
            Lang.t(act, "降噪面板样式", "降噪面板樣式", "Noise-control panel style"),
            null,
            styleItems,
            if (sp.getBoolean("feat_detail_anc_selfdraw", true)) 0 else 1,
        ) { idx ->
            if (!EnvProbe.hookUsable()) return@dropdownRow
            sp.edit().putBoolean("feat_detail_anc_selfdraw", idx == 0).commit()
            Toast.makeText(
                act,
                Lang.t(act, "重开蓝牙设置页生效", "重開藍牙設定頁生效", "Reopen Bluetooth settings to apply"),
                Toast.LENGTH_SHORT,
            ).show()
        }
        hookStyleRow = rowStyle

        val headerStyleItems = arrayOf(
            Lang.t(act, "单图标", "單圖示", "Single icon"),
            Lang.t(act, "三图标（左/盒/右）", "三圖示（左/盒/右）", "Three icons (L/Case/R)"),
        )
        val rowHeaderStyle = M3Ui.dropdownRow(
            act, pal,
            Lang.t(act, "详情页图标样式", "詳情頁圖示樣式", "Details header style"),
            null,
            headerStyleItems,
            if (sp.getBoolean(BluetoothMetadataBridge.PREF_UNTETHERED_HEADER, true)) 1 else 0,
        ) { idx ->
            if (!EnvProbe.hookUsable()) return@dropdownRow
            sp.edit().putBoolean(BluetoothMetadataBridge.PREF_UNTETHERED_HEADER, idx == 1).commit()
            CtrlBus.postDcChanged()
            Toast.makeText(
                act,
                Lang.t(act, "重开蓝牙设置页生效", "重開藍牙設定頁生效", "Reopen Bluetooth settings to apply"),
                Toast.LENGTH_SHORT,
            ).show()
        }
        hookHeaderStyleRow = rowHeaderStyle

        val rowHandover = makeSwitchRow(
            R.drawable.ic_refresh,
            Lang.t(act, "Sound Connect 自动让权", "Sound Connect 自動讓權", "Sound Connect auto-handover"),
            Lang.t(act, "打开官方 App 时自动断开并让出连接（需勾选作用域）", "開啟官方 App 時自動中斷並讓出連線（需勾選作用域）", "Yield link while Sony Sound Connect is active"),
            sp.getBoolean("feat_sc_handover", true),
            true,
        ) { on -> sp.edit().putBoolean("feat_sc_handover", on).commit() }

        box.addView(M3Ui.groupCard(act, pal, rowOfficial, rowDetail, rowStyle, rowHeaderStyle, rowHandover))

        // 5. Connection popup (hook-gated)
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "连接弹窗", "連線彈窗", "Connection popup")))
        val rowPopup = makeHookSwitchRow(
            "feat_popup",
            R.drawable.ic_devices,
            Lang.t(act, "启用弹窗", "啟用彈窗", "Enable popup"),
            Lang.t(act, "连接时弹出 Fast Pair 卡片", "連線時彈出 Fast Pair 卡片", "Show Fast Pair card on connect"),
            true,
            !hookOff,
        )

        val rowDedup = makeHookSwitchRow(
            "feat_popup_dedup_native",
            R.drawable.ic_check,
            Lang.t(act, "原生 Fast Pair 防重", "原生 Fast Pair 防重", "Native Fast Pair dedup"),
            Lang.t(act, "检测到系统原生弹窗时跳过模块弹窗", "偵測到系統原生彈窗時跳過模組彈窗", "Skip duplicate popup when native Fast Pair appears"),
            true,
            !hookOff,
        )

        val rowTiming = M3Ui.dropdownRow(
            act, pal,
            Lang.t(act, "弹出时机", "彈出時機", "Show when"),
            null,
            arrayOf(
                Lang.t(act, "耳机就绪后", "耳機就緒後", "When ready"),
                Lang.t(act, "连接后立即", "連線後立即", "Immediately"),
            ),
            sp.getInt("popup_timing", 0).coerceIn(0, 1),
        ) { idx ->
            if (!EnvProbe.hookUsable()) return@dropdownRow
            sp.edit().putInt("popup_timing", idx).commit()
        }
        hookTimingRow = rowTiming

        val delays = intArrayOf(0, 1, 2, 5)
        val curDelayIdx = delays.indexOf(sp.getInt("popup_delay", 0)).coerceAtLeast(0)
        val rowDelay = M3Ui.dropdownRow(
            act, pal,
            Lang.t(act, "延迟弹出", "延遲彈出", "Delay"),
            null,
            arrayOf(Lang.t(act, "不延迟", "不延遲", "No delay"), "1 s", "2 s", "5 s"),
            curDelayIdx,
        ) { idx ->
            if (!EnvProbe.hookUsable()) return@dropdownRow
            sp.edit().putInt("popup_delay", delays[idx]).commit()
        }
        hookDelayRow = rowDelay

        val rowSkipLock = makeHookSwitchRow(
            "popup_skip_lock",
            R.drawable.ic_shield,
            Lang.t(act, "锁屏时不弹出", "鎖屏時不彈出", "Skip on lock screen"),
            null,
            false,
            !hookOff,
        )

        val rowSkipLand = makeHookSwitchRow(
            "popup_skip_land",
            R.drawable.ic_devices,
            Lang.t(act, "横屏时不弹出", "橫屏時不彈出", "Skip in landscape"),
            null,
            false,
            !hookOff,
        )

        box.addView(M3Ui.groupCard(act, pal, rowPopup, rowDedup, rowTiming, rowDelay, rowSkipLock, rowSkipLand))

        // 6. Notifications
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "通知", "通知", "Notifications")))
        val rowNotifBatt = makeSwitchRow(
            R.drawable.ic_battery_full,
            Lang.t(act, "电量通知", "電量通知", "Battery notification"),
            Lang.t(act, "常驻显示耳机电量", "常駐顯示耳機電量", "Show ongoing headset battery"),
            sp.getBoolean("feat_notif_battery", true),
            true,
        ) { on ->
            sp.edit().putBoolean("feat_notif_battery", on).commit()
            DeviceNotif.update(act)
        }

        val rowNotifAnc = makeSwitchRow(
            R.drawable.ic_anc_on,
            Lang.t(act, "通知栏降噪控制", "通知欄降噪控制", "Notification ANC controls"),
            Lang.t(act, "关闭 / 降噪 / 环境声快捷按钮", "關閉 / 降噪 / 環境聲快捷按鈕", "Off / ANC / Ambient action buttons"),
            sp.getBoolean("feat_notif_anc", true),
            true,
        ) { on ->
            sp.edit().putBoolean("feat_notif_anc", on).commit()
            DeviceNotif.update(act)
        }
        box.addView(M3Ui.groupCard(act, pal, rowNotifBatt, rowNotifAnc))

        // 7. Background
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "后台", "背景", "Background")))
        val rowMonitor = makeSwitchRow(
            R.drawable.ic_sensors,
            Lang.t(act, "后台监听", "背景監聽", "Background monitor"),
            Lang.t(act, "自动发现并连接 Sony 耳机", "自動發現並連線 Sony 耳機", "Auto-detect and connect Sony headphones"),
            KeepAlive.enabled(act),
            true,
        ) { on -> KeepAlive.setEnabled(act, on) }

        val rowHideRecents = makeSwitchRow(
            R.drawable.ic_visibility_off,
            Lang.t(act, "后台隐藏", "背景隱藏", "Hide in recents"),
            Lang.t(act, "切到后台时隐藏任务卡片", "切到背景時隱藏任務卡片", "Hide from recents when leaving"),
            KeepAlive.isBgHideEnabled(act),
            true,
        ) { on ->
            KeepAlive.setBgHideEnabled(act, on)
        }

        val rowBattOpt = M3Ui.listRow(
            act, pal, R.drawable.ic_bolt,
            Lang.t(act, "电池优化白名单", "電池最佳化白名單", "Battery optimization"),
            battOptSubText(act),
            M3Ui.chevron(act, pal.onVariant),
        ) { KeepAlive.requestWhitelist(act) }
        battOptSubTv = findRowLabels(rowBattOpt)?.second
        box.addView(M3Ui.groupCard(act, pal, rowMonitor, rowHideRecents, rowBattOpt))

        // 8. Diagnostics
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "诊断", "診斷", "Diagnostics")))
        val debugOn = sp.getBoolean("debug_mode", false)
        val rowDebugMode = makeSwitchRow(
            R.drawable.ic_bug_report,
            Lang.t(act, "调试模式", "除錯模式", "Debug mode"),
            Lang.t(act, "显示运行日志与 Tandem 调试工具", "顯示執行日誌與 Tandem 除錯工具", "Show runtime logs & Tandem debug tools"),
            debugOn,
            true,
        ) { on ->
            sp.edit().putBoolean("debug_mode", on).commit()
            tandemDebugRow?.let { M3Ui.setRowVisible(it, on, true) }
            debugLogRow?.let { M3Ui.setRowVisible(it, on, true) }
        }

        val rowManual = M3Ui.listRow(
            act, pal, R.drawable.ic_bluetooth,
            Lang.t(act, "手动连接", "手動連線", "Manual connect"),
            Lang.t(act, "扫描或手动选择已配对 Sony 耳机", "掃描或手動選擇已配對 Sony 耳機", "Scan or pick a paired Sony headset"),
            M3Ui.chevron(act, pal.onVariant),
        ) { startActivity(Intent(act, ManualConnectActivity::class.java)) }

        val rowConnLog = M3Ui.listRow(
            act, pal, R.drawable.ic_description,
            Lang.t(act, "连接日志", "連線日誌", "Connection logs"),
            null,
            M3Ui.chevron(act, pal.onVariant),
        ) { startActivity(Intent(act, ConnectLogActivity::class.java)) }

        val rowTandemDebug = M3Ui.listRow(
            act, pal, R.drawable.ic_tune,
            Lang.t(act, "Tandem 原始调试", "Tandem 原始除錯", "Tandem raw debug"),
            Lang.t(act, "查看 TX/RX 帧并发送 HEX", "檢視 TX/RX 影格並傳送 HEX", "Inspect TX/RX frames & send raw HEX"),
            M3Ui.chevron(act, pal.onVariant),
        ) { startActivity(Intent(act, TandemDebugActivity::class.java)) }
        rowTandemDebug.visibility = if (debugOn) View.VISIBLE else View.GONE
        tandemDebugRow = rowTandemDebug

        val rowRunLog = M3Ui.listRow(
            act, pal, R.drawable.ic_code,
            Lang.t(act, "运行日志", "執行日誌", "Runtime logs"),
            Lang.t(act, "应用日志与协议记录", "應用日誌與協定紀錄", "App logs & protocol events"),
            M3Ui.chevron(act, pal.onVariant),
        ) { startActivity(Intent(act, DebugLogActivity::class.java)) }
        rowRunLog.visibility = if (debugOn) View.VISIBLE else View.GONE
        debugLogRow = rowRunLog

        box.addView(M3Ui.groupCard(act, pal, rowDebugMode, rowManual, rowConnLog, rowTandemDebug, rowRunLog))

        // 9. Updates
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "更新", "更新", "Updates")))
        val rowNetUpdate = makeSwitchRow(
            R.drawable.ic_settings_ethernet,
            Lang.t(act, "联网检查更新", "聯網檢查更新", "Network update check"),
            Lang.t(act, "从 GitHub 获取新版本", "從 GitHub 取得新版本", "Check GitHub Releases"),
            UpdateChecker.isEnabled(act),
            true,
        ) { on ->
            UpdateChecker.setEnabled(act, on)
            applyUpdateVisibility(act, animate = true, enabled = on)
        }

        val pending = UpdateChecker.pendingUpdate(act)
        val rowUpdateAvail = M3Ui.listRow(
            act, pal, R.drawable.ic_refresh,
            if (pending != null) pendingTitle(act, pending.second) else "",
            Lang.t(act, "点击下载", "點擊下載", "Tap to download"),
            M3Ui.chevron(act, pal.onVariant),
        ) {
            val cur = UpdateChecker.pendingUpdate(act) ?: return@listRow
            openUrl(UpdateChecker.downloadUrl(cur.first))
        }
        updPendingRow = rowUpdateAvail
        updPendingTitleTv = findRowLabels(rowUpdateAvail)?.first

        val chIdx = if (UpdateChecker.channel(act) == UpdateChecker.Channel.PRERELEASE) 1 else 0
        val rowChannel = M3Ui.dropdownRow(
            act, pal,
            Lang.t(act, "更新通道", "更新通道", "Update channel"),
            null,
            arrayOf(Lang.t(act, "正式版", "正式版", "Stable"), Lang.t(act, "预发布", "預發布", "Pre-release")),
            chIdx,
        ) { mi ->
            UpdateChecker.setChannel(
                act,
                if (mi == 1) UpdateChecker.Channel.PRERELEASE else UpdateChecker.Channel.STABLE,
            )
            applyUpdateVisibility(act, animate = true)
        }

        val rowAutoUpdate = makeSwitchRow(
            R.drawable.ic_refresh,
            Lang.t(act, "启动时自动检查", "啟動時自動檢查", "Auto-check on launch"),
            Lang.t(act, "启动时在后台检查新版本", "啟動時在背景檢查新版本", "On app launch"),
            sp.getBoolean("update_auto", true),
            true,
        ) { on -> sp.edit().putBoolean("update_auto", on).apply() }

        val days = sp.getInt("update_interval_days", 1)
        val freqIdx = when (days) {
            3 -> 1
            7 -> 2
            else -> 0
        }
        val rowFreq = M3Ui.dropdownRow(
            act, pal,
            Lang.t(act, "检查频率", "檢查頻率", "Check frequency"),
            null,
            arrayOf(
                Lang.t(act, "每天", "每天", "Daily"),
                Lang.t(act, "每 3 天", "每 3 天", "Every 3 days"),
                Lang.t(act, "每周", "每週", "Weekly"),
            ),
            freqIdx,
        ) { mi ->
            val d = when (mi) {
                1 -> 3
                2 -> 7
                else -> 1
            }
            sp.edit().putInt("update_interval_days", d).apply()
        }

        val rowCheckNow = M3Ui.listRow(
            act, pal, R.drawable.ic_refresh,
            Lang.t(act, "立即检查更新", "立即檢查更新", "Check now"),
            Lang.t(act, "手动检查始终可用", "手動檢查始終可用", "Manual check always works"),
            M3Ui.chevron(act, pal.onVariant),
        ) { checkUpdateNow() }

        updSubRows.add(rowChannel)
        updSubRows.add(rowAutoUpdate)
        updSubRows.add(rowFreq)

        val updCard = M3Ui.groupCard(
            act, pal,
            rowNetUpdate,
            rowUpdateAvail,
            rowChannel,
            rowAutoUpdate,
            rowFreq,
            rowCheckNow,
        )
        applyUpdateVisibility(act, animate = false)
        box.addView(updCard, LinearLayout.LayoutParams(-1, -2))

        // 10. Help
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "帮助", "說明", "Help")))
        val rowOnboard = M3Ui.navRow(
            act, pal, R.drawable.ic_info,
            Lang.t(act, "查看引导", "檢視引導", "View onboarding"),
            null,
        ) { startActivity(Intent(act, OnboardingActivity::class.java)) }
        box.addView(M3Ui.groupCard(act, pal, rowOnboard))

        refreshHookSection(act, animate = false)
        page.sv.addView(box, FrameLayout.LayoutParams(-1, -2))
        root.addView(page.container, LinearLayout.LayoutParams(-1, 0, 1f))
        probeHookAsync()
        return root
    }

    override fun onResume() {
        super.onResume()
        val ctx = context ?: return
        battOptSubTv?.text = battOptSubText(ctx)
        refreshIconState(ctx)
        applyUpdateVisibility(ctx, animate = false)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        rebuildHandler.removeCallbacks(rebuildRunnable)
        runModeNameTv = null
        runModeDetailTv = null
        iconRowSubTv = null
        iconStateTv = null
        iconSpinView = null
        restoreIconBtn = null
        battOptSubTv = null
        hookHintLabel = null
        hookStyleRow = null
        hookHeaderStyleRow = null
        hookTimingRow = null
        hookDelayRow = null
        tandemDebugRow = null
        debugLogRow = null
        updPendingRow = null
        updPendingTitleTv = null
        updSubRows.clear()
        hookSwitchEntries.clear()
    }

    private fun scheduleRebuild(delayMs: Long) {
        rebuildHandler.removeCallbacks(rebuildRunnable)
        rebuildHandler.postDelayed(rebuildRunnable, delayMs)
    }

    private fun postToView(owner: LifecycleOwner, action: () -> Unit) {
        rebuildHandler.post {
            owner.lifecycle.runWhenResumed {
                if (viewLifecycleOwnerLiveData.value === owner) action()
            }
        }
    }

    private fun makeHookSwitchRow(
        key: String,
        iconRes: Int,
        title: String,
        sub: String?,
        defaultValue: Boolean,
        enabled: Boolean,
    ): LinearLayout {
        val act = requireActivity()
        val sp = act.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val saved = sp.getBoolean(key, defaultValue)
        val sw = MaterialSwitch(act).apply {
            isChecked = if (enabled) saved else false
            isEnabled = enabled
            isClickable = enabled
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { _, isChecked ->
                if (!syncingHooks && EnvProbe.hookUsable()) {
                    sp.edit().putBoolean(key, isChecked).commit()
                }
            }
        }
        val row = M3Ui.listRow(act, pal, iconRes, title, sub, sw, null).also {
            it.isEnabled = enabled
            it.isClickable = enabled
            it.alpha = if (enabled) 1f else 0.4f
        }
        hookSwitchEntries.add(HookSwitchEntry(key, defaultValue, row, sw))
        return row
    }

    private fun refreshHookSection(act: Context, animate: Boolean) {
        val hookOn = EnvProbe.hookUsable()
        val sp = act.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        hookHintLabel?.let { M3Ui.setRowVisible(it, !hookOn, animate) }
        syncingHooks = true
        try {
            for (entry in hookSwitchEntries) {
                entry.sw.isEnabled = hookOn
                entry.sw.isClickable = hookOn
                entry.sw.isChecked = if (hookOn) sp.getBoolean(entry.key, entry.defaultValue) else false
                entry.row.isEnabled = hookOn
                entry.row.isClickable = hookOn
                entry.row.alpha = if (hookOn) 1f else 0.4f
            }
            for (r in listOf(hookStyleRow, hookHeaderStyleRow, hookTimingRow, hookDelayRow)) {
                r?.isEnabled = hookOn
                r?.isClickable = hookOn
                r?.alpha = if (hookOn) 1f else 0.4f
            }
        } finally {
            syncingHooks = false
        }
    }

    private fun makeSwitchRow(
        iconRes: Int,
        title: String,
        sub: String?,
        checked: Boolean,
        enabled: Boolean,
        onToggle: (Boolean) -> Unit,
    ): LinearLayout {
        val act = requireActivity()
        val sw = MaterialSwitch(act).apply {
            isChecked = checked
            isEnabled = enabled
            isClickable = enabled
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
        return M3Ui.listRow(act, pal, iconRes, title, sub, sw, null).also {
            if (!enabled) it.alpha = 0.4f
        }
    }

    private fun recheckRunMode() {
        val act = activity ?: return
        val appCtx = act.applicationContext
        runModeNameTv?.text = Lang.t(appCtx, "检测中…", "檢測中…", "Detecting…")
        runModeDetailTv?.text = Lang.t(
            appCtx,
            "正在探测 LSPosed 模块状态…",
            "正在探測 LSPosed 模組狀態…",
            "Probing LSPosed module status…",
        )
        RootShell.retryNow()
        EnvProbe.retryHookProbe()
        probeHookAsync(checkRoot = true)
    }

    private fun probeHookAsync(checkRoot: Boolean = false) {
        val act = activity ?: return
        val appCtx = act.applicationContext
        Thread {
            if (checkRoot && RootShell.isAvailable() && AppBackground.mode(appCtx) == AppBackground.MODE_WALLPAPER) {
                AppBackground.invalidateWallpaperCache(appCtx)
                AppBackground.refreshSystemWallpaperAsync(appCtx, allowRootProbe = false) {
                    if (isAdded) {
                        activity?.let { if (!it.isFinishing && !it.isDestroyed) it.recreate() }
                    }
                }
            }
            EnvProbe.isFastPairHookActive(appCtx)
            act.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                runModeNameTv?.text = EnvProbe.runModeName(appCtx)
                runModeDetailTv?.text = EnvProbe.runModeDetail(appCtx)
                refreshHookSection(appCtx, animate = true)
            }
        }.start()
    }

    private fun applyUpdateVisibility(
        ctx: Context,
        animate: Boolean,
        enabled: Boolean = UpdateChecker.isEnabled(ctx),
    ) {
        val pending = UpdateChecker.pendingUpdate(ctx)
        updPendingTitleTv?.text = if (pending != null) pendingTitle(ctx, pending.second) else ""
        updPendingRow?.let { M3Ui.setRowVisible(it, enabled && pending != null, animate) }
        for (v in updSubRows) {
            M3Ui.setRowVisible(v, enabled, animate)
        }
    }

    private fun pendingTitle(ctx: Context, versionLabel: String): String =
        Lang.t(ctx, "发现新版本 ", "發現新版本 ", "New version ") + versionLabel

    private fun checkUpdateNow() {
        val act = activity ?: return
        if (checkingUpdate) return
        checkingUpdate = true
        val appCtx = act.applicationContext
        Toast.makeText(
            act,
            Lang.t(act, "正在检查更新…", "正在檢查更新…", "Checking for updates…"),
            Toast.LENGTH_SHORT,
        ).show()
        Thread {
            val res = runCatching { UpdateChecker.check(appCtx, force = true) }.getOrNull()
            act.runOnUiThread {
                checkingUpdate = false
                if (!isAdded || act.isFinishing) return@runOnUiThread
                val sp = appCtx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
                when (res) {
                    is UpdateChecker.Result.Available -> {
                        val tag = res.info.tag
                        val label = res.info.versionName ?: tag
                        sp.edit().putString("update_latest_tag", tag).apply()
                        applyUpdateVisibility(appCtx, animate = true)
                        val msg = res.info.notes?.takeIf { it.isNotBlank() }?.let { prettyNotes(it) }
                            ?: Lang.t(
                                act,
                                "发现新版本，点击前往下载 APK。",
                                "發現新版本，點擊前往下載 APK。",
                                "A new release is available. Tap Download to open the APK link.",
                            )
                        val dlUrl = res.info.downloadUrl.ifBlank { "$REPO_URL/releases/latest" }
                        M3Blur.showAlertDialog(
                            MaterialAlertDialogBuilder(act)
                                .setTitle(pendingTitle(act, label))
                                .setMessage(msg)
                                .setNegativeButton(Lang.t(act, "稍后", "稍後", "Later"), null)
                                .setPositiveButton(Lang.t(act, "前往下载", "前往下載", "Download")) { _, _ ->
                                    openUrl(dlUrl)
                                },
                            pal,
                        )
                    }
                    is UpdateChecker.Result.UpToDate -> {
                        sp.edit().remove("update_latest_tag").apply()
                        applyUpdateVisibility(appCtx, animate = true)
                        M3Blur.showAlertDialog(
                            MaterialAlertDialogBuilder(act)
                                .setTitle(Lang.t(act, "已是最新版本", "已是最新版本", "Up to date"))
                                .setMessage(
                                    Lang.t(
                                        act,
                                        "当前版本：${res.currentLabel}",
                                        "目前版本：${res.currentLabel}",
                                        "Current release: ${res.currentLabel}",
                                    ),
                                )
                                .setPositiveButton(Lang.t(act, "知道了", "知道了", "OK"), null),
                            pal,
                        )
                    }
                    is UpdateChecker.Result.Disabled -> {
                        openUrl("$REPO_URL/releases/latest")
                    }
                    is UpdateChecker.Result.Failed, null -> {
                        M3Blur.showAlertDialog(
                            MaterialAlertDialogBuilder(act)
                                .setTitle(Lang.t(act, "检查失败", "檢查失敗", "Check failed"))
                                .setMessage(
                                    Lang.t(
                                        act,
                                        "无法获取最新版本信息，请检查网络或稍后重试。",
                                        "無法取得最新版本資訊，請檢查網路或稍後重試。",
                                        "Unable to reach GitHub Releases. Please try again later.",
                                    ),
                                )
                                .setPositiveButton(Lang.t(act, "知道了", "知道了", "OK"), null),
                            pal,
                        )
                    }
                }
            }
        }.start()
    }

    private fun prettyNotes(raw: String): String {
        val out = ArrayList<String>()
        for (line in raw.split("\n")) {
            val t = line.trim()
            when {
                t.isEmpty() -> if (out.isNotEmpty() && out.last().isNotEmpty()) out.add("")
                t.startsWith("> [!") -> Unit
                t == ">" -> Unit
                t.startsWith(">") -> out.add(t.removePrefix(">").trim())
                t.startsWith("####") -> out.add(t.removePrefix("####").trim())
                t.startsWith("###") -> out.add(t.removePrefix("###").trim())
                t.startsWith("##") -> out.add(t.removePrefix("##").trim())
                t.startsWith("#") -> out.add(t.removePrefix("#").trim())
                t.startsWith("- ") || t.startsWith("* ") -> out.add("· " + t.substring(2))
                else -> out.add(t)
            }
        }
        return out.joinToString("\n").trim()
    }

    private fun battOptSubText(ctx: Context): String = if (KeepAlive.isWhitelisted(ctx)) {
        Lang.t(ctx, "已加入白名单", "已加入白名單", "Exempted")
    } else {
        Lang.t(ctx, "点击申请免杀后台", "點擊申請免殺背景", "Tap to request exemption")
    }

    private fun iconSubText(ctx: Context): String = when {
        IconStore.hasCustom(ctx) -> Lang.t(ctx, "已自定义（点击更换）", "已自訂（點擊更換）", "Custom image (tap to change)")
        IconStore.hasCloud(ctx) -> Lang.t(ctx, "已自动匹配官方型号图", "已自動配對官方型號圖", "Official Sony model artwork")
        else -> Lang.t(ctx, "默认图标（连接后自动获取官方图）", "預設圖示（連線後自動取得官方圖）", "Default (auto-fetches Sony artwork on connect)")
    }

    private fun refreshIconState(ctx: Context) {
        val hasCustom = IconStore.hasCustom(ctx)
        iconRowSubTv?.text = iconSubText(ctx)
        iconSpinView?.visibility = View.GONE
        if (hasCustom) {
            iconStateTv?.visibility = View.GONE
            restoreIconBtn?.visibility = View.VISIBLE
        } else {
            restoreIconBtn?.visibility = View.GONE
            iconStateTv?.text = if (IconStore.hasCloud(ctx)) {
                Lang.t(ctx, "官方图", "官方圖", "Official")
            } else {
                Lang.t(ctx, "自动", "自動", "Auto")
            }
            iconStateTv?.visibility = View.VISIBLE
        }
    }

    private fun pickIcon() {
        runCatching { iconPicker.launch("image/*") }.onFailure { t ->
            Toast.makeText(
                requireContext(),
                Lang.t(requireContext(), "无法打开选择器：${t.message}", "無法開啟選擇器：${t.message}", "Cannot open picker: ${t.message}"),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun resetCustomIcon() {
        val ctx = requireContext()
        val ok = IconStore.clearCustom(ctx.applicationContext)
        refreshIconState(ctx)
        Toast.makeText(
            ctx,
            if (ok) {
                Lang.t(ctx, "已恢复自动匹配官方型号图", "已恢復自動配對官方型號圖", "Restored automatic Sony artwork")
            } else {
                Lang.t(ctx, "恢复失败", "恢復失敗", "Restore failed")
            },
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun saveIconFromUri(uri: Uri) {
        val appCtx = context?.applicationContext ?: return
        val owner = viewLifecycleOwnerLiveData.value ?: return
        iconSpinView?.visibility = View.VISIBLE
        iconStateTv?.visibility = View.GONE
        restoreIconBtn?.visibility = View.GONE
        Thread {
            val ok = runCatching {
                val png = IconStore.readPng(appCtx, uri)
                IconStore.saveCustom(appCtx, png)
            }.getOrDefault(false)
            postToView(owner) {
                refreshIconState(appCtx)
                Toast.makeText(
                    appCtx,
                    if (ok) {
                        Lang.t(appCtx, "弹窗图标已更新", "彈窗圖示已更新", "Popup icon updated")
                    } else {
                        Lang.t(appCtx, "图标处理失败", "圖示處理失敗", "Failed to save icon")
                    },
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }.start()
    }

    private fun showExportDialog() {
        val act = activity ?: return
        val owner = viewLifecycleOwnerLiveData.value ?: return
        M3Blur.showAlertDialog(
            MaterialAlertDialogBuilder(act)
                .setTitle(Lang.t(act, "导出日志", "匯出日誌", "Export logs"))
                .setMessage(LogCollector.privacyNotice(act))
                .setNegativeButton(Lang.t(act, "取消", "取消", "Cancel"), null)
                .setPositiveButton(Lang.t(act, "导出", "匯出", "Export")) { _, _ ->
                    Toast.makeText(
                        act,
                        Lang.t(act, "正在收集日志…", "正在收集日誌…", "Collecting logs…"),
                        Toast.LENGTH_SHORT,
                    ).show()
                    val appCtx = act.applicationContext
                    Thread {
                        val path = runCatching { LogCollector.collect(appCtx) }
                        postToView(owner) {
                            val curAct = activity ?: return@postToView
                            path.onSuccess { p ->
                                M3Blur.showAlertDialog(
                                    MaterialAlertDialogBuilder(curAct)
                                        .setTitle(Lang.t(curAct, "日志已保存", "日誌已儲存", "Logs saved"))
                                        .setMessage(Lang.t(curAct, "保存路径：\n", "儲存路徑：\n", "Saved to:\n") + p)
                                        .setPositiveButton(Lang.t(curAct, "知道了", "知道了", "OK"), null),
                                    pal,
                                )
                            }.onFailure { e ->
                                Toast.makeText(
                                    curAct,
                                    Lang.t(curAct, "导出失败：${e.message}", "匯出失敗：${e.message}", "Export failed: ${e.message}"),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    }.start()
                },
            pal,
        )
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun findRowLabels(row: View): Pair<TextView, TextView?>? {
        if (row !is LinearLayout) return null
        for (i in 0 until row.childCount) {
            val child = row.getChildAt(i)
            val lp = child.layoutParams as? LinearLayout.LayoutParams
            if (child is LinearLayout && lp != null && lp.weight > 0f) {
                val t0 = child.getChildAt(0) as? TextView ?: return null
                val t1 = if (child.childCount > 1) child.getChildAt(1) as? TextView else null
                return t0 to t1
            }
        }
        return null
    }

    private fun dp(v: Int): Int = Math.round(requireContext().resources.displayMetrics.density * v)

    companion object {
        private const val REPO_URL = "https://github.com/bqj6666/SonyEar"
    }
}
