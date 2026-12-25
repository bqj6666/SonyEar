package io.github.bqj6666.sonyear

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Multi-page ViewPager2 onboarding tailored strictly to SonyEar (Sony Tandem v1/v2) + AOSP.
 *
 * Pages:
 *   1. Welcome / Intro     — SonyEar standalone Tandem control + optional AOSP hooks.
 *   2. Permissions         — Live async PermissionChecker list with one-tap fixes.
 *   3. Connection & Bg     — Background monitor, battery exemption, hide from recents.
 *   4. AOSP Integration    — Fast Pair / Bluetooth details / Popup / Sound Connect handover.
 *   5. Updates             — Optional GitHub update check + animated channel dropdown.
 *   6. Sony Features       — ANC/Ambient, EQ/DSEE, Multipoint/Gestures, Battery/Quick Access.
 *   7. Ready               — Live readiness summary.
 */
class OnboardingActivity : BaseActivity() {

    private lateinit var pal: ThemeUtil.Palette
    private lateinit var pager: ViewPager2
    private lateinit var dots: DotIndicator
    private lateinit var backBtn: TextView
    private lateinit var nextBtn: TextView
    private lateinit var permBox: LinearLayout
    private lateinit var welcomeBox: LinearLayout
    private var curPage = 0
    private var permLoading = false
    private var welcomeLoading = false
    private var permScroll: ScrollView? = null
    private var welcomeScroll: ScrollView? = null

    private var battOptSubTv: TextView? = null
    private var hookHintView: TextView? = null
    private var hookGatedRows: List<View> = emptyList()
    private var hookGatedSwitches: List<Pair<String, MaterialSwitch>> = emptyList()
    private var syncingIntegration = false
    private var backCallback: Any? = null

    private fun sp() = getSharedPreferences("cfg", Context.MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        pal = ThemeUtil.Palette(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(M3Ui.pageBackgroundColor(this, pal))

        root.addView(buildTopRow(), LinearLayout.LayoutParams(-1, -2))

        pager = ViewPager2(this)
        pager.orientation = ViewPager2.ORIENTATION_HORIZONTAL
        pager.adapter = PagesAdapter(buildPages())
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                curPage = position
                syncChrome()
                if (isPermPage(position)) refreshPerms()
                if (position == PAGE_CONNECTION) refreshBattOptSub()
                if (position == PAGE_INTEGRATION) syncIntegrationState()
                if (position == PAGE_COUNT - 1) refreshWelcome()
            }
        })
        root.addView(pager, LinearLayout.LayoutParams(-1, 0, 1f))

        dots = DotIndicator(this)
        val dotsWrap = LinearLayout(this)
        dotsWrap.orientation = LinearLayout.VERTICAL
        dotsWrap.setPadding(0, dp(22), 0, dp(14))
        dotsWrap.addView(dots, LinearLayout.LayoutParams(-1, dp(24)))
        root.addView(dotsWrap, LinearLayout.LayoutParams(-1, -2))

        root.addView(buildBottomBar(), LinearLayout.LayoutParams(-1, -2))
        M3Ui.applyEdgeToEdgePadding(root, dp(24), 0, dp(24), dp(16))
        setContentView(root)
        M3Ui.fitSystemBars(this, pal)
        registerBackHandler()
        syncChrome()
        Log.d(TAG, "onboarding shown")
    }

    override fun onDestroy() {
        unregisterBackHandler()
        super.onDestroy()
        if (isFinishing) sp().edit().putBoolean(KEY_DONE, true).apply()
    }

    @Deprecated("Handled by page-aware back navigation")
    override fun onBackPressed() {
        handleBack()
    }

    private fun registerBackHandler() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val cb = OnBackInvokedCallback { handleBack() }
            backCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                cb,
            )
        }
    }

    private fun unregisterBackHandler() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val cb = backCallback as? OnBackInvokedCallback ?: return
            backCallback = null
            runCatching { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb) }
        }
    }

    private fun handleBack() {
        if (curPage > 0) goTo(curPage - 1) else done()
    }

    override fun onResume() {
        super.onResume()
        refreshBattOptSub()
        syncIntegrationState()
        if (isPermPage(curPage)) refreshPerms()
        if (curPage == PAGE_COUNT - 1) refreshWelcome()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (isPermPage(curPage)) refreshPerms()
    }

    private fun done() {
        Log.d(TAG, "onboarding done")
        sp().edit().putBoolean(KEY_DONE, true).apply()
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK
                            or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
            )
        } catch (_: Exception) { }
        finish()
    }

    private fun isPermPage(p: Int) = p == PAGE_PERMS

    private fun goTo(p: Int) {
        if (p in 0 until PAGE_COUNT) pager.setCurrentItem(p, true)
    }

    private fun onNext() {
        if (curPage >= PAGE_COUNT - 1) done() else goTo(curPage + 1)
    }

    /**
     * Keep page indicator and navigation buttons synchronized without mutating view trees
     * during ViewPager2 layout callbacks.
     */
    private fun syncChrome() {
        dots.pages = PAGE_COUNT
        dots.current = curPage
        dots.invalidate()
        backBtn.visibility = if (curPage > 0) View.VISIBLE else View.INVISIBLE
        nextBtn.text = if (curPage >= PAGE_COUNT - 1) {
            Lang.t(this, "开始使用", "開始使用", "Get started")
        } else {
            Lang.t(this, "下一步", "下一步", "Next")
        }
    }

    // ── Page skeleton ──────────────────────────────────────────

    private fun buildTopRow(): View {
        val row = FrameLayout(this)
        val back = M3Ui.backButton(this, pal) { done() }
        back.contentDescription = Lang.t(this, "返回", "返回", "Back")
        row.addView(back, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START or Gravity.CENTER_VERTICAL))

        val skip = M3Ui.textButton(this, pal, Lang.t(this, "跳过", "跳過", "Skip")) { done() }
        skip.contentDescription = Lang.t(this, "跳过使用引导", "跳過使用引導", "Skip onboarding")
        row.addView(skip, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
        return row
    }

    private fun buildBottomBar(): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(0, dp(4), 0, 0)
        backBtn = M3Ui.textButton(this, pal, Lang.t(this, "返回", "返回", "Back")) {
            if (curPage > 0) goTo(curPage - 1)
        }
        bar.addView(backBtn, LinearLayout.LayoutParams(-2, -2))
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        nextBtn = M3Ui.filledButton(this, pal, Lang.t(this, "下一步", "下一步", "Next")) { onNext() }
        bar.addView(nextBtn, LinearLayout.LayoutParams(-2, -2))
        return bar
    }

    private fun buildPage(
        title: String,
        sub: String,
        iconRes: Int,
        body: View?,
        appIcon: Boolean = false,
    ): View {
        val sv = ScrollView(this)
        sv.isFillViewport = true
        sv.overScrollMode = View.OVER_SCROLL_NEVER
        sv.layoutParams = ViewGroup.LayoutParams(-1, -1)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(0, dp(28), 0, dp(20))

        if (appIcon) {
            val logo = ImageView(this)
            logo.setImageResource(iconRes)
            logo.scaleType = ImageView.ScaleType.FIT_CENTER
            col.addView(logo, LinearLayout.LayoutParams(dp(104), dp(104)))
        } else {
            val circle = FrameLayout(this)
            val cd = GradientDrawable()
            cd.shape = GradientDrawable.OVAL
            cd.setColor(pal.container)
            circle.background = cd
            val ic = ImageView(this)
            ic.setImageResource(iconRes)
            ic.imageTintList = ColorStateList.valueOf(pal.onContainer)
            circle.addView(ic, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
            col.addView(circle, LinearLayout.LayoutParams(dp(112), dp(112)))
        }

        col.addView(spacer(dp(26)))

        val t = TextView(this)
        t.text = title
        t.textSize = 28f
        t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        t.setTextColor(pal.onSurface)
        t.gravity = Gravity.CENTER
        col.addView(t, LinearLayout.LayoutParams(-1, -2))

        col.addView(spacer(dp(10)))

        val s = TextView(this)
        s.text = sub
        s.textSize = 16f
        s.setTextColor(pal.onVariant)
        s.gravity = Gravity.CENTER
        s.setLineSpacing(0f, 1.5f)
        col.addView(s, LinearLayout.LayoutParams(-1, -2))

        if (body != null) {
            col.addView(spacer(dp(26)))
            col.addView(body, LinearLayout.LayoutParams(-1, -2))
        }
        sv.addView(col, FrameLayout.LayoutParams(-1, -2))
        return sv
    }

    private fun buildPages(): List<View> {
        val pages = ArrayList<View>(PAGE_COUNT)
        pages.add(pageAbout())
        pages.add(pagePerms())
        pages.add(pageConnection())
        pages.add(pageIntegration())
        pages.add(pageUpdate())
        pages.add(pageFeatures())
        pages.add(pageWelcome())
        if (pages.size != PAGE_COUNT) Log.w(TAG, "page count mismatch: ${pages.size}")
        return pages
    }

    // ── 1. Welcome / Intro ─────────────────────────────────────

    private fun pageAbout(): View {
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL

        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(18), dp(16), dp(18), dp(16))
        card.addView(
            this.body(
                Lang.t(
                    this,
                    "通过 Sony Tandem v1/v2 协议（SPP / BLE GATT）免 Root 直接查看电量并控制降噪、环境声、均衡器与更多功能。",
                    "透過 Sony Tandem v1/v2 協定（SPP / BLE GATT）免 Root 直接檢視電量並控制降噪、環境聲、等化器與更多功能。",
                    "Direct no-root Sony Tandem v1/v2 control (SPP / BLE GATT) for battery, ANC, Ambient Sound, EQ, and more.",
                )
            )
        )
        card.addView(spacer(dp(12)))
        card.addView(
            this.body(
                Lang.t(
                    this,
                    "面向 AOSP：可选在 LSPosed 中启用模块以接入 Google Fast Pair 弹窗、系统蓝牙详情页及 Sound Connect 让权；未启用时独立 App 仍可完整使用。",
                    "面向 AOSP：可選在 LSPosed 中啟用模組以接入 Google Fast Pair 彈窗、系統藍牙詳情頁及 Sound Connect 讓權；未啟用時獨立 App 仍可完整使用。",
                    "Built for AOSP: optionally enable the LSPosed module for Google Fast Pair popup, Bluetooth details panel, and Sound Connect handover. Standalone control works without it.",
                )
            )
        )
        body.addView(M3Ui.wrapInCard(this, pal, card), LinearLayout.LayoutParams(-1, -2))

        val ver = versionName().let { if (it.isNotEmpty()) " · V$it" else "" }
        return buildPage(
            "SonyEar",
            Lang.t(
                this,
                "Sony 耳机 AOSP 助手$ver",
                "Sony 耳機 AOSP 助手$ver",
                "Sony headphones assistant for AOSP$ver",
            ),
            R.mipmap.ic_launcher,
            body,
            appIcon = true,
        )
    }

    // ── 2. Permissions ─────────────────────────────────────────

    private fun pagePerms(): View {
        permBox = LinearLayout(this)
        permBox.orientation = LinearLayout.VERTICAL
        val page = buildPage(
            Lang.t(this, "权限申请", "權限申請", "Permissions"),
            Lang.t(this, "点击未授权项可直接开启", "點擊未授權項可直接開啟", "Tap any pending item to grant"),
            R.drawable.ic_shield,
            permBox,
        )
        permScroll = page as? ScrollView
        return page
    }

    private fun refreshPerms() {
        if (!::permBox.isInitialized || permLoading) return
        permLoading = true
        val keepY = permScroll?.scrollY ?: 0
        permBox.removeAllViews()
        permBox.addView(M3Ui.loadingRow(this, pal, Lang.t(this, "正在检查…", "正在檢查…", "Checking…")))
        val act = this
        Thread {
            val items = try {
                PermissionChecker.checkAll(act)
            } catch (_: Throwable) {
                emptyList()
            }
            act.runOnUiThread {
                permLoading = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                permBox.removeAllViews()
                addPermGroup(
                    act,
                    Lang.t(act, "必要权限", "必要權限", "Required"),
                    items.filter { it.required },
                )
                addPermGroup(
                    act,
                    Lang.t(act, "可选权限", "可選權限", "Optional"),
                    items.filter { !it.required },
                )
                val missReq = PermissionChecker.countMissingRequired(items)
                if (missReq > 0) {
                    permBox.addView(
                        hint(
                            Lang.tf(
                                "还有 %d 项必要权限未开启",
                                "%d required item(s) pending",
                                missReq,
                            )
                        )
                    )
                }
                restorePageScroll(permScroll, keepY)
            }
        }.start()
    }

    private fun addPermGroup(act: Activity, title: String, items: List<PermissionChecker.Item>) {
        if (items.isEmpty()) return
        permBox.addView(groupLabel(title))
        val rows = ArrayList<View>(items.size)
        for (it in items) rows.add(permRow(it))
        permBox.addView(M3Ui.groupCard(act, pal, *rows.toTypedArray()))
    }

    private fun groupLabel(text: String): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = 14f
        t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        t.setTextColor(pal.primary)
        t.setPadding(dp(6), dp(10), dp(6), dp(4))
        return t
    }

    private fun permRow(it: PermissionChecker.Item): View {
        val trailing: View = if (it.ok) {
            readyBadge()
        } else {
            val status = TextView(this)
            status.text = Lang.t(this, "待处理", "待處理", "Pending")
            status.textSize = 14f
            status.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            status.setTextColor(pal.red)
            status
        }
        return M3Ui.listRow(this, pal, 0, it.name, it.detail, trailing, Runnable { fixPerm(it) })
    }

    /**
     * Size must sit on the inner circle because M3Ui.listRow assigns LayoutParams to the outer view.
     */
    private fun readyBadge(): View {
        val outer = LinearLayout(this)
        val circle = FrameLayout(this)
        val bg = GradientDrawable()
        bg.shape = GradientDrawable.OVAL
        bg.setColor(pal.green)
        circle.background = bg
        val ic = ImageView(this)
        ic.setImageResource(R.drawable.ic_check)
        ic.imageTintList = ColorStateList.valueOf(
            if (pal.dark) 0xFF1C1B1F.toInt() else 0xFFFFFFFF.toInt()
        )
        circle.addView(ic, FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER))
        outer.addView(circle, LinearLayout.LayoutParams(dp(30), dp(30)))
        return outer
    }

    private fun fixPerm(it: PermissionChecker.Item) {
        try {
            when (it.action) {
                PermissionChecker.ACTION_RUNTIME -> {
                    if (it.requestCode == 1) {
                        requestPermissions(
                            arrayOf(
                                Manifest.permission.BLUETOOTH_CONNECT,
                                Manifest.permission.BLUETOOTH_SCAN,
                            ),
                            1,
                        )
                    } else if (it.requestCode == 2 && Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
                    }
                }
                PermissionChecker.ACTION_BATTERY -> KeepAlive.requestWhitelist(this)
                PermissionChecker.ACTION_ROOT_RECHECK -> {
                    RootShell.retryNow()
                    EnvProbe.retryHookProbe()
                    permLoading = false
                    refreshPerms()
                }
                else -> toast(it.detail)
            }
        } catch (e: Exception) {
            toast(
                Lang.t(
                    this,
                    "无法打开授权页面：",
                    "無法開啟授權頁面：",
                    "Cannot open the permission page: ",
                ) + e.message
            )
        }
    }

    // ── 3. Connection & Background ─────────────────────────────

    private fun pageConnection(): View {
        val rows = ArrayList<View>(3)

        val swAuto = m3Switch()
        swAuto.isChecked = KeepAlive.enabled(this)
        rows.add(
            M3Ui.listRow(
                this, pal, R.drawable.ic_sensors,
                Lang.t(this, "后台监听", "背景監聽", "Background monitor"),
                Lang.t(
                    this,
                    "自动发现并连接 Sony 耳机",
                    "自動發現並連線 Sony 耳機",
                    "Auto-detect and connect Sony headphones",
                ),
                swAuto,
                null,
            )
        )
        swAuto.setOnCheckedChangeListener { _, checked ->
            KeepAlive.setEnabled(this, checked)
        }

        val rowBatt = M3Ui.listRow(
            this, pal, R.drawable.ic_bolt,
            Lang.t(this, "电池优化白名单", "電池最佳化白名單", "Battery exemption"),
            battOptSubText(),
            M3Ui.chevron(this, pal.onVariant),
            Runnable { KeepAlive.requestWhitelist(this) },
        )
        battOptSubTv = (rowBatt.getChildAt(1) as? LinearLayout)?.getChildAt(1) as? TextView
        rows.add(rowBatt)

        val swHide = m3Switch()
        swHide.isChecked = sp().getBoolean("hide_recents", false)
        rows.add(
            M3Ui.listRow(
                this, pal, R.drawable.ic_visibility_off,
                Lang.t(this, "后台隐藏", "背景隱藏", "Hide in recents"),
                Lang.t(
                    this,
                    "在最近任务中隐藏卡片",
                    "在最近任務中隱藏卡片",
                    "Exclude task from Recents",
                ),
                swHide,
                null,
            )
        )
        swHide.setOnCheckedChangeListener { _, checked ->
            sp().edit().putBoolean("hide_recents", checked).apply()
            runCatching {
                val am = getSystemService(ActivityManager::class.java)
                am?.appTasks?.firstOrNull()?.setExcludeFromRecents(checked)
            }
        }

        return buildPage(
            Lang.t(this, "连接与后台", "連線與背景", "Connection & background"),
            Lang.t(
                this,
                "后台监听、省电白名单与任务卡片",
                "背景監聽、省電白名單與任務卡片",
                "Auto-connect, battery exemption, and recents",
            ),
            R.drawable.ic_sensors,
            M3Ui.groupCard(this, pal, *rows.toTypedArray()),
        )
    }

    private fun battOptSubText(): String = if (KeepAlive.isWhitelisted(this)) {
        Lang.t(this, "已加入白名单", "已加入白名單", "Exempted from battery optimization")
    } else {
        Lang.t(
            this,
            "未加入，点按申请以降低后台被杀风险",
            "未加入，點按申請以降低背景被殺風險",
            "Not exempted — tap to request",
        )
    }

    private fun refreshBattOptSub() {
        battOptSubTv?.text = battOptSubText()
    }

    // ── 4. AOSP Integration ────────────────────────────────────

    private fun pageIntegration(): View {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL

        val scopeCard = LinearLayout(this)
        scopeCard.orientation = LinearLayout.VERTICAL
        scopeCard.setPadding(dp(18), dp(14), dp(18), dp(14))
        scopeCard.addView(
            body(
                Lang.t(
                    this,
                    "可选 LSPosed 作用域：\n• com.google.android.gms（Fast Pair 弹窗与官方面板桥接）\n• com.android.settings（系统蓝牙详情页面板）\n• com.sony.songpal.mdr（打开 Sound Connect 时自动让权）",
                    "可選 LSPosed 作用域：\n• com.google.android.gms（Fast Pair 彈窗與官方面板橋接）\n• com.android.settings（系統藍牙詳情頁面板）\n• com.sony.songpal.mdr（開啟 Sound Connect 時自動讓權）",
                    "Optional LSPosed scopes:\n• com.google.android.gms (Fast Pair popup & Hearable Controls)\n• com.android.settings (Bluetooth details panel)\n• com.sony.songpal.mdr (Sound Connect auto-handover)",
                )
            )
        )
        wrap.addView(M3Ui.wrapInCard(this, pal, scopeCard), LinearLayout.LayoutParams(-1, -2))
        wrap.addView(spacer(dp(10)))

        val hintTv = hint(
            Lang.t(
                this,
                "FastPairHook 未激活，GMS / 详情页与弹窗集成暂不可用。",
                "FastPairHook 未啟用，GMS / 詳情頁與彈窗整合暫不可用。",
                "FastPairHook is inactive; GMS, Bluetooth details, and popup hooks are disabled.",
            )
        )
        hookHintView = hintTv
        wrap.addView(hintTv)

        val rows = ArrayList<View>(4)
        val gatedRows = ArrayList<View>(3)
        val gatedSwitches = ArrayList<Pair<String, MaterialSwitch>>(3)

        val swOfficial = m3Switch()
        val rowOfficial = M3Ui.listRow(
            this, pal, R.drawable.ic_headphones,
            Lang.t(this, "官方降噪面板", "官方降噪面板", "Official noise-control panel"),
            Lang.t(
                this,
                "桥接 Google Fast Pair Hearable Controls",
                "橋接 Google Fast Pair Hearable Controls",
                "Bridge Google Hearable Controls",
            ),
            swOfficial,
            null,
        )
        swOfficial.setOnCheckedChangeListener { _, checked ->
            if (syncingIntegration || !EnvProbe.hookUsable()) return@setOnCheckedChangeListener
            sp().edit().putBoolean("feat_official_panel", checked).apply()
        }
        rows.add(rowOfficial)
        gatedRows.add(rowOfficial)
        gatedSwitches.add("feat_official_panel" to swOfficial)

        val swDetail = m3Switch()
        val rowDetail = M3Ui.listRow(
            this, pal, R.drawable.ic_tune,
            Lang.t(this, "蓝牙详情页面板", "藍牙詳情頁面板", "Bluetooth details panel"),
            Lang.t(
                this,
                "在系统蓝牙详情页注入 Sony 控制项",
                "在系統藍牙詳情頁注入 Sony 控制項",
                "Inject Sony controls in Bluetooth details",
            ),
            swDetail,
            null,
        )
        swDetail.setOnCheckedChangeListener { _, checked ->
            if (syncingIntegration || !EnvProbe.hookUsable()) return@setOnCheckedChangeListener
            sp().edit().putBoolean("feat_detail_panel", checked).apply()
        }
        rows.add(rowDetail)
        gatedRows.add(rowDetail)
        gatedSwitches.add("feat_detail_panel" to swDetail)

        val swPopup = m3Switch()
        val rowPopup = M3Ui.listRow(
            this, pal, R.drawable.ic_devices,
            Lang.t(this, "连接弹窗", "連線彈窗", "Connection popup"),
            Lang.t(
                this,
                "连接时弹出 Fast Pair 卡片",
                "連線時彈出 Fast Pair 卡片",
                "Show Fast Pair card on connect",
            ),
            swPopup,
            null,
        )
        swPopup.setOnCheckedChangeListener { _, checked ->
            if (syncingIntegration || !EnvProbe.hookUsable()) return@setOnCheckedChangeListener
            sp().edit().putBoolean("feat_popup", checked).apply()
        }
        rows.add(rowPopup)
        gatedRows.add(rowPopup)
        gatedSwitches.add("feat_popup" to swPopup)

        val swHandover = m3Switch()
        swHandover.isChecked = sp().getBoolean("feat_sc_handover", true)
        val rowHandover = M3Ui.listRow(
            this, pal, R.drawable.ic_refresh,
            Lang.t(this, "Sound Connect 自动让权", "Sound Connect 自動讓權", "Sound Connect auto-handover"),
            Lang.t(
                this,
                "打开官方 App 时自动断开并让出连接",
                "開啟官方 App 時自動中斷並讓出連線",
                "Yield link while Sony Sound Connect is active",
            ),
            swHandover,
            null,
        )
        swHandover.setOnCheckedChangeListener { _, checked ->
            sp().edit().putBoolean("feat_sc_handover", checked).apply()
        }
        rows.add(rowHandover)

        hookGatedRows = gatedRows
        hookGatedSwitches = gatedSwitches
        wrap.addView(M3Ui.groupCard(this, pal, *rows.toTypedArray()))
        syncIntegrationState()

        return buildPage(
            Lang.t(this, "AOSP 系统集成", "AOSP 系統整合", "AOSP integration"),
            Lang.t(
                this,
                "Fast Pair、蓝牙详情页与官方 App 协同",
                "Fast Pair、藍牙詳情頁與官方 App 協同",
                "Fast Pair, Bluetooth details, and handover",
            ),
            R.drawable.ic_tune,
            wrap,
        )
    }

    private fun syncIntegrationState() {
        if (hookGatedSwitches.isEmpty()) return
        val hookOff = !EnvProbe.hookUsable()
        hookHintView?.visibility = if (hookOff) View.VISIBLE else View.GONE
        syncingIntegration = true
        try {
            for (r in hookGatedRows) {
                r.alpha = if (hookOff) 0.45f else 1f
                r.isEnabled = !hookOff
                r.isClickable = !hookOff
            }
            for ((key, sw) in hookGatedSwitches) {
                sw.isEnabled = !hookOff
                sw.isClickable = !hookOff
                sw.isChecked = !hookOff && sp().getBoolean(key, true)
            }
        } finally {
            syncingIntegration = false
        }
    }

    // ── 5. Updates ─────────────────────────────────────────────

    private fun pageUpdate(): View {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL

        val swNet = m3Switch()
        swNet.isChecked = UpdateChecker.isEnabled(this)
        val rowNet = M3Ui.listRow(
            this, pal, R.drawable.ic_settings_ethernet,
            Lang.t(this, "检查更新", "檢查更新", "Check for updates"),
            Lang.t(this, "从 GitHub 获取新版本", "從 GitHub 取得新版本", "Check GitHub releases"),
            swNet,
            null,
        )
        wrap.addView(M3Ui.groupCard(this, pal, rowNet))

        val chIdx = if (UpdateChecker.channel(this) == UpdateChecker.Channel.PRERELEASE) 1 else 0
        val rowChannel = M3Ui.dropdownRow(
            this, pal,
            Lang.t(this, "更新通道", "更新通道", "Update channel"),
            null,
            arrayOf(
                Lang.t(this, "正式版", "正式版", "Stable"),
                Lang.t(this, "预发布", "預發布", "Pre-release"),
            ),
            chIdx,
        ) { mi ->
            UpdateChecker.setChannel(
                this,
                if (mi == 1) UpdateChecker.Channel.PRERELEASE else UpdateChecker.Channel.STABLE,
            )
        }
        val chanHolder = LinearLayout(this)
        chanHolder.orientation = LinearLayout.VERTICAL
        chanHolder.visibility = if (swNet.isChecked) View.VISIBLE else View.GONE
        chanHolder.addView(M3Ui.groupCard(this, pal, rowChannel), LinearLayout.LayoutParams(-1, -2))

        swNet.setOnCheckedChangeListener { _, checked ->
            UpdateChecker.setEnabled(this, checked)
            M3Ui.reveal(chanHolder, checked)
        }

        wrap.addView(spacer(dp(12)))
        wrap.addView(chanHolder, LinearLayout.LayoutParams(-1, -2))
        wrap.addView(spacer(dp(12)))
        wrap.addView(
            hint(
                Lang.t(
                    this,
                    "仅查询 GitHub 公开接口，不上传任何设备数据。",
                    "僅查詢 GitHub 公開介面，不上傳任何裝置資料。",
                    "Queries GitHub's public API only; no device data is sent.",
                )
            )
        )
        return buildPage(
            Lang.t(this, "更新", "更新", "Updates"),
            Lang.t(
                this,
                "新版本检查与更新通道",
                "新版本檢查與更新通道",
                "Update checks and release channel",
            ),
            R.drawable.ic_refresh,
            wrap,
        )
    }

    // ── 6. Sony Features overview ──────────────────────────────

    private fun pageFeatures(): View {
        val rows = arrayOf(
            M3Ui.listRow(
                this, pal, R.drawable.ic_anc_on,
                Lang.t(this, "降噪与环境声", "降噪與環境聲", "ANC & Ambient Sound"),
                Lang.t(
                    this,
                    "关闭 / 降噪 / 环境声切换与环境声等级调节",
                    "關閉 / 降噪 / 環境聲切換與環境聲等級調節",
                    "Switch Off / ANC / Ambient and adjust ambient level",
                ),
                null,
                null,
            ),
            M3Ui.listRow(
                this, pal, R.drawable.ic_eq,
                Lang.t(this, "均衡器与 DSEE", "等化器與 DSEE", "EQ & DSEE"),
                Lang.t(
                    this,
                    "预设切换、Clear Bass、频段曲线编辑与音质还原",
                    "預設切換、Clear Bass、頻段曲線編輯與音質還原",
                    "Presets, Clear Bass, band curve editor, and DSEE",
                ),
                null,
                null,
            ),
            M3Ui.listRow(
                this, pal, R.drawable.ic_touch_app,
                Lang.t(this, "多点连接与手势", "多點連線與手勢", "Multipoint & Gestures"),
                Lang.t(
                    this,
                    "双设备切换、触控按键功能与连接质量控制",
                    "雙裝置切換、觸控按鍵功能與連線品質控制",
                    "Dual-device switching, touch controls, and link quality",
                ),
                null,
                null,
            ),
            M3Ui.listRow(
                this, pal, R.drawable.ic_battery_full,
                Lang.t(this, "电量与快捷访问", "電量與快捷存取", "Battery & Quick Access"),
                Lang.t(
                    this,
                    "自适应左/右/盒或头戴电量、常驻通知与快捷磁贴",
                    "自適應左/右/盒或頭戴電量、常駐通知與快捷磁貼",
                    "Adaptive L/R/Case or over-ear battery, notification, and QS tile",
                ),
                null,
                null,
            ),
        )
        return buildPage(
            Lang.t(this, "Sony 功能概览", "Sony 功能概覽", "Sony features"),
            Lang.t(
                this,
                "概览页集中管理耳机核心能力",
                "概覽頁集中管理耳機核心能力",
                "Core controls available on the Overview page",
            ),
            R.drawable.ic_headphones,
            M3Ui.groupCard(this, pal, *rows),
        )
    }

    // ── 7. Ready summary ───────────────────────────────────────

    private fun pageWelcome(): View {
        welcomeBox = LinearLayout(this)
        welcomeBox.orientation = LinearLayout.VERTICAL
        val page = buildPage(
            Lang.t(this, "准备就绪", "準備就緒", "Ready"),
            Lang.t(this, "当前环境状态", "目前環境狀態", "Current status"),
            R.drawable.ic_check,
            welcomeBox,
        )
        welcomeScroll = page as? ScrollView
        return page
    }

    private fun refreshWelcome() {
        if (!::welcomeBox.isInitialized || welcomeLoading) return
        welcomeLoading = true
        val keepY = welcomeScroll?.scrollY ?: 0
        welcomeBox.removeAllViews()
        welcomeBox.addView(M3Ui.loadingRow(this, pal, Lang.t(this, "正在检查…", "正在檢查…", "Checking…")))
        val act = this
        Thread {
            val items = try {
                PermissionChecker.checkAll(act)
            } catch (_: Throwable) {
                emptyList()
            }
            val hookOk = try {
                EnvProbe.isFastPairHookActive(act)
            } catch (_: Throwable) {
                false
            }
            act.runOnUiThread {
                welcomeLoading = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                welcomeBox.removeAllViews()
                val missReq = PermissionChecker.countMissingRequired(items)
                val missOpt = PermissionChecker.countMissing(items) - missReq
                val reqTotal = items.count { it.required }
                val optTotal = items.size - reqTotal
                val rows = arrayOf(
                    summaryRow(
                        Lang.t(act, "必要权限", "必要權限", "Required permissions"),
                        missReq == 0,
                        if (missReq == 0) {
                            Lang.tf("已就绪（%d 项）", "All %d granted", reqTotal)
                        } else {
                            Lang.tf("%d 项未开启", "%d pending", missReq)
                        },
                    ),
                    summaryRow(
                        Lang.t(act, "可选权限", "可選權限", "Optional permissions"),
                        missOpt == 0,
                        if (missOpt == 0) {
                            Lang.tf("已就绪（%d 项）", "All %d granted", optTotal)
                        } else {
                            Lang.tf("%d 项未开启", "%d pending", missOpt)
                        },
                    ),
                    summaryRow(
                        Lang.t(act, "LSPosed 模块", "LSPosed 模組", "LSPosed module"),
                        hookOk,
                        if (hookOk) {
                            Lang.t(act, "已激活", "已啟用", "Active")
                        } else {
                            Lang.t(
                                act,
                                "未激活（可在 LSPosed 中启用）",
                                "未啟用（可在 LSPosed 中啟用）",
                                "Inactive (enable in LSPosed)",
                            )
                        },
                    ),
                )
                welcomeBox.addView(M3Ui.groupCard(act, pal, *rows))
                restorePageScroll(welcomeScroll, keepY)
            }
        }.start()
    }

    /**
     * Restore scroll offset on the next frame after dynamic content rebuilds
     * temporarily collapse ScrollView height to zero.
     */
    private fun restorePageScroll(sv: ScrollView?, y: Int) {
        if (sv == null || y <= 0) return
        sv.post { if (sv.scrollY != y) sv.scrollTo(0, y) }
    }

    private fun summaryRow(title: String, ok: Boolean, detail: String): View =
        M3Ui.listRow(this, pal, 0, title, detail, if (ok) readyBadge() else null, null)

    // ── Custom page indicator ──────────────────────────────────

    /**
     * Self-drawn capsule/dots indicator: avoids mutating child views during ViewPager2
     * layout callbacks.
     */
    private inner class DotIndicator(ctx: Context) : View(ctx) {

        var pages = 0
        var current = 0

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(24))
        }

        override fun onDraw(canvas: Canvas) {
            if (pages <= 0) return
            val dot = dp(8).toFloat()
            val active = dp(28).toFloat()
            val gap = dp(10).toFloat()
            val r = dot / 2f
            var x = (width - (active + (pages - 1) * (dot + gap))) / 2f
            val cy = height / 2f
            for (i in 0 until pages) {
                val w = if (i == current) active else dot
                paint.color = if (i == current) pal.primary else pal.onVariant
                paint.alpha = if (i == current) 255 else 102
                canvas.drawRoundRect(x, cy - r, x + w, cy + r, r, r, paint)
                x += w + gap
            }
        }
    }

    // ── Pager adapter ──────────────────────────────────────────

    private inner class PagesAdapter(private val pages: List<View>) :
        RecyclerView.Adapter<PagesAdapter.VH>() {

        inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = pages[viewType]
            v.layoutParams = ViewGroup.LayoutParams(-1, -1)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) = Unit

        override fun getItemCount(): Int = pages.size

        override fun getItemViewType(position: Int): Int = position
    }

    // ── UI helpers ─────────────────────────────────────────────

    private fun versionName(): String = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Throwable) {
        ""
    }

    private fun m3Switch(): MaterialSwitch {
        val sw = MaterialSwitch(this)
        M3Ui.standardSwitch(sw, pal)
        return sw
    }

    private fun body(text: String): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = 14f
        t.setTextColor(pal.onVariant)
        t.setLineSpacing(dp(5).toFloat(), 1f)
        return t
    }

    private fun hint(text: String): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = 14f
        t.setTextColor(pal.onVariant)
        t.setLineSpacing(dp(4).toFloat(), 1f)
        t.setPadding(dp(4), dp(4), dp(4), dp(10))
        return t
    }

    private fun spacer(h: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, h)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val TAG = "Onboarding"

        private const val PAGE_ABOUT = 0
        private const val PAGE_PERMS = 1
        private const val PAGE_CONNECTION = 2
        private const val PAGE_INTEGRATION = 3
        private const val PAGE_UPDATE = 4
        private const val PAGE_FEATURES = 5
        private const val PAGE_WELCOME = 6
        private const val PAGE_COUNT = 7

        const val KEY_DONE = "onboarding_done"
    }
}
