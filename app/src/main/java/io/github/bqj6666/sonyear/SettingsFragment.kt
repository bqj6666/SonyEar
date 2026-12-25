package io.github.bqj6666.sonyear

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Clean AOSP + Sony settings screen.
 * Strictly excludes Xiaomi/HyperOS integration, Custom Mapping, and Moondrop-only tools.
 */
class SettingsFragment : Fragment() {
    private lateinit var pal: ThemeUtil.Palette
    private var runModeTitleTv: TextView? = null
    private var runModeSubTv: TextView? = null
    private var iconRowSubTv: TextView? = null
    private var tandemDebugRow: View? = null
    private var syncingHooks = false
    private val hookSwitchEntries = ArrayList<Triple<String, LinearLayout, MaterialSwitch>>()
    private var hookStyleRow: View? = null
    private var hookTimingRow: View? = null
    private var hookDelayRow: View? = null

    private val iconPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        val ctx = context?.applicationContext ?: return@registerForActivityResult
        Thread {
            val ok = runCatching {
                val png = IconStore.readPng(ctx, uri)
                IconStore.saveCustom(ctx, png)
            }.getOrDefault(false)
            activity?.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                Toast.makeText(
                    ctx,
                    if (ok) Lang.t(ctx, "弹窗图标已更新", "彈窗圖示已更新", "Popup icon updated")
                    else Lang.t(ctx, "图标处理失败", "圖示處理失敗", "Failed to save icon"),
                    Toast.LENGTH_SHORT,
                ).show()
                refreshIconSub(ctx)
            }
        }.start()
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

        val page = M3Ui.largeHeaderPage(act, pal, Lang.t(act, "设置", "設定", "Settings"))
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(96))
        }

        // 1. Run mode
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "运行模式", "執行模式", "Run mode")))
        val rowRunMode = M3Ui.listRow(
            act, pal, R.drawable.ic_info,
            EnvProbe.runModeName(act),
            EnvProbe.runModeDetail(act),
            null,
        ) {
            EnvProbe.retryHookProbe()
            probeHookAsync()
        }
        findRowLabels(rowRunMode)?.let { (t, s) ->
            runModeTitleTv = t
            runModeSubTv = s
        }
        box.addView(M3Ui.groupCard(act, pal, rowRunMode))

        // 2. Appearance
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "外观", "外觀", "Appearance")))
        val rowTheme = M3Ui.listRow(
            act, pal, R.drawable.ic_tune,
            Lang.t(act, "主题设置", "主題設定", "Theme settings"),
            Lang.t(act, "动态取色、AMOLED、模糊与缩放", "動態取色、AMOLED、模糊與縮放", "Colors, AMOLED, blur & UI scale"),
            null,
        ) { startActivity(Intent(act, ThemeSettingsActivity::class.java)) }

        val rowCards = M3Ui.listRow(
            act, pal, R.drawable.ic_drag_handle,
            Lang.t(act, "管理卡片", "管理卡片", "Manage cards"),
            Lang.t(act, "调整概览页卡片顺序与显隐", "調整概覽頁卡片順序與顯示", "Reorder and hide overview cards"),
            null,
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
            act.recreate()
        }
        box.addView(M3Ui.groupCard(act, pal, rowTheme, rowCards, rowLang))

        // 3. Permissions & Icon
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "权限与图标", "權限與圖示", "Permissions & Icon")))
        val rowPerm = M3Ui.listRow(
            act, pal, R.drawable.ic_shield,
            Lang.t(act, "检查权限", "檢查權限", "Check permissions"),
            Lang.t(act, "蓝牙、通知、后台与模块状态", "藍牙、通知、背景與模組狀態", "Bluetooth, notification & module status"),
            null,
        ) { startActivity(Intent(act, PermissionActivity::class.java)) }

        val restoreBtn = M3Ui.textActionButton(act, pal, Lang.t(act, "恢复自动", "恢復自動", "Auto")) {
            IconStore.clearCustom(act)
            refreshIconSub(act)
            Toast.makeText(
                act,
                Lang.t(act, "已恢复自动匹配官方型号图", "已恢復自動配對官方型號圖", "Restored automatic Sony artwork"),
                Toast.LENGTH_SHORT,
            ).show()
        }
        val rowIcon = M3Ui.listRow(
            act, pal, R.drawable.ic_image,
            Lang.t(act, "弹窗图标", "彈窗圖示", "Popup icon"),
            iconSubText(act),
            restoreBtn,
        ) {
            runCatching { iconPicker.launch("image/*") }
        }
        iconRowSubTv = findRowLabels(rowIcon)?.second
        box.addView(M3Ui.groupCard(act, pal, rowPerm, rowIcon))

        // 4. Official integration & Bluetooth Details (hook-gated)
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "AOSP 系统集成", "AOSP 系統整合", "AOSP Integration")))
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
            Lang.t(act, "官方面板", "官方面板", "Official slice"),
        )
        val rowStyle = M3Ui.dropdownRow(
            act, pal,
            Lang.t(act, "降噪面板样式", "降噪面板樣式", "Noise-control panel style"),
            null,
            styleItems,
            if (sp.getBoolean("feat_detail_anc_selfdraw", true)) 0 else 1,
        ) { idx ->
            sp.edit().putBoolean("feat_detail_anc_selfdraw", idx == 0).commit()
            Toast.makeText(
                act,
                Lang.t(act, "重开蓝牙设置页生效", "重開藍牙設定頁生效", "Reopen Bluetooth settings to apply"),
                Toast.LENGTH_SHORT,
            ).show()
        }
        hookStyleRow = rowStyle

        val rowHandover = makeSwitchRow(
            R.drawable.ic_refresh,
            Lang.t(act, "Sound Connect 自动让权", "Sound Connect 自動讓權", "Sound Connect handover"),
            Lang.t(act, "打开官方 App 时自动断开并让出连接（需勾选作用域）", "開啟官方 App 時自動中斷並讓出連線（需勾選作用域）", "Yield link while Sony Sound Connect is active"),
            sp.getBoolean("feat_sc_handover", true),
            true,
        ) { on -> sp.edit().putBoolean("feat_sc_handover", on).commit() }

        box.addView(M3Ui.groupCard(act, pal, rowOfficial, rowDetail, rowStyle, rowHandover))

        // 5. Connection popup
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "连接弹窗", "連線彈窗", "Connection popup")))
        val rowPopup = makeHookSwitchRow(
            "feat_popup",
            R.drawable.ic_devices,
            Lang.t(act, "启用弹窗", "啟用彈窗", "Show popup"),
            Lang.t(act, "连接时弹出 Fast Pair 卡片", "連線時彈出 Fast Pair 卡片", "Show Fast Pair card on connect"),
            true,
            !hookOff,
        )

        val rowDedup = makeHookSwitchRow(
            "feat_popup_dedup_native",
            R.drawable.ic_check,
            Lang.t(act, "原生 Fast Pair 防重", "原生 Fast Pair 防重", "Deduplicate native Fast Pair"),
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
        ) { idx -> sp.edit().putInt("popup_timing", idx).commit() }
        hookTimingRow = rowTiming

        val delays = intArrayOf(0, 1, 2, 5)
        val curDelayIdx = delays.indexOf(sp.getInt("popup_delay", 0)).coerceAtLeast(0)
        val rowDelay = M3Ui.dropdownRow(
            act, pal,
            Lang.t(act, "延迟弹出", "延遲彈出", "Delay"),
            null,
            arrayOf(Lang.t(act, "不延迟", "不延遲", "No delay"), "1 s", "2 s", "5 s"),
            curDelayIdx,
        ) { idx -> sp.edit().putInt("popup_delay", delays[idx]).commit() }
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

        // 6. Notifications & Background
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "通知与后台", "通知與背景", "Notifications & Background")))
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
            Lang.t(act, "在最近任务中隐藏卡片", "在最近任務中隱藏卡片", "Exclude task from Recents"),
            sp.getBoolean("hide_recents", false),
            true,
        ) { on ->
            sp.edit().putBoolean("hide_recents", on).commit()
            runCatching {
                val am = act.getSystemService(ActivityManager::class.java)
                am?.appTasks?.firstOrNull()?.setExcludeFromRecents(on)
            }
        }

        val rowBattOpt = M3Ui.listRow(
            act, pal, R.drawable.ic_bolt,
            Lang.t(act, "电池优化白名单", "電池最佳化白名單", "Battery optimization"),
            if (KeepAlive.isWhitelisted(act)) {
                Lang.t(act, "已加入白名单", "已加入白名單", "Exempted")
            } else {
                Lang.t(act, "点击申请免杀后台", "點擊申請免殺背景", "Tap to request exemption")
            },
            null,
        ) { KeepAlive.requestWhitelist(act) }

        box.addView(M3Ui.groupCard(act, pal, rowNotifBatt, rowNotifAnc, rowMonitor, rowHideRecents, rowBattOpt))

        // 7. Diagnostics
        box.addView(M3Ui.sectionTitle(act, pal, Lang.t(act, "诊断", "診斷", "Diagnostics")))
        val rowDebugMode = makeSwitchRow(
            R.drawable.ic_bug_report,
            Lang.t(act, "调试模式", "除錯模式", "Debug mode"),
            Lang.t(act, "开启 Tandem 原始 HEX 调试入口", "開啟 Tandem 原始 HEX 除錯入口", "Enable raw Tandem HEX debug page"),
            sp.getBoolean("debug_mode", false),
            true,
        ) { on ->
            sp.edit().putBoolean("debug_mode", on).commit()
            tandemDebugRow?.let { M3Ui.setRowVisible(it, on, true) }
        }

        val rowManual = M3Ui.listRow(
            act, pal, R.drawable.ic_bluetooth,
            Lang.t(act, "手动连接", "手動連線", "Manual connect"),
            Lang.t(act, "扫描或手动选择已配对 Sony 耳机", "掃描或手動選擇已配對 Sony 耳機", "Scan or pick a paired Sony headset"),
            null,
        ) { startActivity(Intent(act, ManualConnectActivity::class.java)) }

        val rowConnLog = M3Ui.listRow(
            act, pal, R.drawable.ic_description,
            Lang.t(act, "连接日志", "連線日誌", "Connection logs"),
            null,
            null,
        ) { startActivity(Intent(act, ConnectLogActivity::class.java)) }

        val rowRunLog = M3Ui.listRow(
            act, pal, R.drawable.ic_code,
            Lang.t(act, "运行日志", "執行日誌", "Runtime logs"),
            null,
            null,
        ) { startActivity(Intent(act, DebugLogActivity::class.java)) }

        val rowTandemDebug = M3Ui.listRow(
            act, pal, R.drawable.ic_tune,
            Lang.t(act, "Tandem 原始调试", "Tandem 原始除錯", "Tandem raw debug"),
            Lang.t(act, "查看 TX/RX 帧并发送 HEX", "檢視 TX/RX 影格並傳送 HEX", "Inspect TX/RX frames & send raw HEX"),
            null,
        ) { startActivity(Intent(act, TandemDebugActivity::class.java)) }
        rowTandemDebug.visibility = if (sp.getBoolean("debug_mode", false)) View.VISIBLE else View.GONE
        tandemDebugRow = rowTandemDebug

        val rowExport = M3Ui.listRow(
            act, pal, R.drawable.ic_description,
            Lang.t(act, "导出日志", "匯出日誌", "Export logs"),
            Lang.t(act, "打包诊断日志为 ZIP", "打包診斷日誌為 ZIP", "Save diagnostics as ZIP"),
            null,
        ) { showExportDialog() }

        val rowAutoUpdate = makeSwitchRow(
            R.drawable.ic_refresh,
            Lang.t(act, "自动检查更新", "自動檢查更新", "Auto-check updates"),
            Lang.t(act, "启动时在后台检查 GitHub Releases（手动检查始终可用）", "啟動時在背景檢查 GitHub Releases（手動檢查始終可用）", "Check GitHub Releases on launch (manual check always works)"),
            UpdateChecker.isEnabled(act),
            true,
        ) { on -> UpdateChecker.setEnabled(act, on) }

        val rowGuide = M3Ui.listRow(
            act, pal, R.drawable.ic_info,
            Lang.t(act, "重新查看引导", "重新檢視引導", "View onboarding"),
            null,
            null,
        ) { startActivity(Intent(act, OnboardingActivity::class.java)) }

        box.addView(M3Ui.groupCard(act, pal, rowDebugMode, rowManual, rowConnLog, rowRunLog, rowTandemDebug, rowExport, rowAutoUpdate, rowGuide))

        refreshHookSection(act)
        page.sv.addView(box)
        probeHookAsync()
        return page.container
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
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { _, isChecked ->
                if (!syncingHooks) sp.edit().putBoolean(key, isChecked).commit()
            }
        }
        val row = M3Ui.listRow(act, pal, iconRes, title, sub, sw, null).also {
            it.isEnabled = enabled
            if (!enabled) it.alpha = 0.55f
        }
        hookSwitchEntries.add(Triple(key, row, sw))
        return row
    }

    private fun refreshHookSection(act: Context) {
        val hookOn = EnvProbe.hookUsable()
        val sp = act.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        syncingHooks = true
        try {
            for ((key, row, sw) in hookSwitchEntries) {
                val def = key.startsWith("feat_")
                sw.isEnabled = hookOn
                sw.isChecked = if (hookOn) sp.getBoolean(key, def) else false
                row.isEnabled = hookOn
                row.alpha = if (hookOn) 1f else 0.55f
            }
            for (r in listOf(hookStyleRow, hookTimingRow, hookDelayRow)) {
                r?.isEnabled = hookOn
                r?.alpha = if (hookOn) 1f else 0.55f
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
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
        return M3Ui.listRow(act, pal, iconRes, title, sub, sw, null).also {
            if (!enabled) it.alpha = 0.55f
        }
    }

    private fun probeHookAsync() {
        val act = activity ?: return
        Thread {
            EnvProbe.isFastPairHookActive(act)
            act.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                runModeTitleTv?.text = EnvProbe.runModeName(act)
                runModeSubTv?.text = EnvProbe.runModeDetail(act)
                refreshHookSection(act)
            }
        }.start()
    }

    private fun iconSubText(ctx: Context): String = when {
        IconStore.hasCustom(ctx) -> Lang.t(ctx, "已自定义（点击更换）", "已自訂（點擊更換）", "Custom image (tap to change)")
        IconStore.hasCloud(ctx) -> Lang.t(ctx, "已自动匹配官方型号图", "已自動配對官方型號圖", "Official Sony model artwork")
        else -> Lang.t(ctx, "默认图标（连接后自动获取官方图）", "預設圖示（連線後自動取得官方圖）", "Default (auto-fetches Sony artwork on connect)")
    }

    private fun refreshIconSub(ctx: Context) {
        iconRowSubTv?.text = iconSubText(ctx)
    }

    private fun showExportDialog() {
        val act = activity ?: return
        M3Blur.showAlertDialog(
            MaterialAlertDialogBuilder(act)
                .setTitle(Lang.t(act, "导出日志", "匯出日誌", "Export logs"))
                .setMessage(LogCollector.privacyNotice(act))
                .setNegativeButton(Lang.t(act, "取消", "取消", "Cancel"), null)
                .setPositiveButton(Lang.t(act, "导出", "匯出", "Export")) { _, _ ->
                    val appCtx = act.applicationContext
                    Thread {
                        val path = runCatching { LogCollector.collect(appCtx) }
                        act.runOnUiThread {
                            if (!isAdded) return@runOnUiThread
                            path.onSuccess { p ->
                                M3Blur.showAlertDialog(
                                    MaterialAlertDialogBuilder(act)
                                        .setTitle(Lang.t(act, "日志已保存", "日誌已儲存", "Logs saved"))
                                        .setMessage(p)
                                        .setPositiveButton(Lang.t(act, "知道了", "知道了", "OK"), null),
                                    pal,
                                )
                            }.onFailure { e ->
                                Toast.makeText(act, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }.start()
                },
            pal,
        )
    }

    private fun findRowLabels(row: View): Pair<TextView, TextView?>? {
        if (row !is ViewGroup) return null
        val tvs = ArrayList<TextView>()
        fun walk(v: View) {
            if (v is TextView && v !is com.google.android.material.button.MaterialButton) tvs.add(v)
            else if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(row)
        return if (tvs.isEmpty()) null else tvs[0] to tvs.getOrNull(1)
    }

    private fun dp(v: Int): Int = Math.round(requireContext().resources.displayMetrics.density * v)
}
