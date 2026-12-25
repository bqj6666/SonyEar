package io.github.bqj6666.sonyear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import com.google.android.material.card.MaterialCardView
import java.io.File

/**
 * Single-Activity host with 3 Fragment tabs (Overview / Settings / About),
 * DrawerLayout with Sony status hero + custom banner, and floating/standard M3 navigation bar.
 */
class MainActivity : BaseFragmentActivity() {
    private var curTab = 1
    private val containerId = 0x005345
    private var drawerRef: DrawerLayout? = null
    private var palRef: ThemeUtil.Palette? = null
    private var contentRef: FrameLayout? = null
    private var menuBtnRef: android.widget.ImageButton? = null
    private var floatNavWrap: BackdropBlurFrameLayout? = null
    private var appliedNavMode = -1
    private var appliedScale = -1f
    private val floatItems = HashMap<Int, LinearLayout>()
    private val drawerRows = HashMap<Int, LinearLayout>()

    private var bannerView: ImageView? = null
    private var heroStatus: TextView? = null
    private var heroSub: TextView? = null
    private var heroBadge: TextView? = null
    private var updBadge: TextView? = null

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshStatusCard()
        }
    }

    private val bannerPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    File(filesDir, "drawer_banner").outputStream().use { out -> input.copyTo(out) }
                }
            }
            applyBanner(palRef ?: ThemeUtil.Palette(this))
        }
    }

    override fun attachBaseContext(newBase: Context) {
        val scale = runCatching {
            ThemeUtil.clampUiScale(
                newBase.getSharedPreferences("cfg", MODE_PRIVATE)
                    .getFloat("ui_scale", ThemeUtil.DEFAULT_UI_SCALE)
            )
        }.getOrDefault(ThemeUtil.DEFAULT_UI_SCALE)
        if (scale != ThemeUtil.DEFAULT_UI_SCALE) {
            val conf = Configuration(newBase.resources.configuration)
            conf.densityDpi = (conf.densityDpi * scale).toInt().coerceIn(96, 640)
            super.attachBaseContext(newBase.createConfigurationContext(conf))
        } else {
            super.attachBaseContext(newBase)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        AppLog.init(this)
        SonyEngineManager.ensureStarted(this)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        if (savedInstanceState != null) curTab = savedInstanceState.getInt(KEY_TAB, 1)

        val sp = getSharedPreferences("cfg", MODE_PRIVATE)
        appliedNavMode = navMode()
        appliedScale = ThemeUtil.clampUiScale(sp.getFloat("ui_scale", ThemeUtil.DEFAULT_UI_SCALE))
        runCatching {
            val am = getSystemService(android.app.ActivityManager::class.java)
            am?.appTasks?.firstOrNull()?.setExcludeFromRecents(sp.getBoolean("hide_recents", false))
        }

        val pal = ThemeUtil.Palette(this)
        palRef = pal

        val drawer = DrawerLayout(this)
        drawerRef = drawer

        val host = FrameLayout(this).apply {
            setBackgroundColor(M3Ui.pageBackgroundColor(this@MainActivity, pal))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(M3Ui.pageBackgroundColor(this@MainActivity, pal))
        }
        val content = FrameLayout(this).apply {
            id = containerId
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                floatNavWrap?.invalidateBackdrop()
            }
        }
        contentRef = content
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        host.addView(root, FrameLayout.LayoutParams(-1, -1))

        val floating = appliedNavMode == 1
        val menuBtn = android.widget.ImageButton(this).apply {
            setImageResource(R.drawable.ic_menu)
            imageTintList = ColorStateList.valueOf(pal.onSurface)
            background = M3Ui.pressRipple(this@MainActivity, null)
            contentDescription = Lang.t(this@MainActivity, "打开菜单", "開啟選單", "Open menu")
            setOnClickListener { openDrawer() }
            visibility = if (floating) View.GONE else View.VISIBLE
        }
        menuBtnRef = menuBtn
        val sbhPx = resources.getIdentifier("status_bar_height", "dimen", "android")
            .let { if (it > 0) resources.getDimensionPixelSize(it) else 0 }
        val mlp = FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.START).apply {
            topMargin = sbhPx + dp(8)
            leftMargin = dp(4)
        }
        host.addView(menuBtn, mlp)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(menuBtn) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout()
            )
            val lp = v.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                val wantTop = bars.top + dp(8)
                val wantLeft = bars.left + dp(4)
                if (lp.topMargin != wantTop || lp.leftMargin != wantLeft) {
                    lp.topMargin = wantTop
                    lp.leftMargin = wantLeft
                    v.layoutParams = lp
                }
            }
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(menuBtn)

        if (floating) {
            val fnav = buildFloatingNav(pal)
            val flp = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(16)
            }
            host.addView(fnav, flp)
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(fnav) { v, insets ->
                val bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                        androidx.core.view.WindowInsetsCompat.Type.displayCutout()
                )
                val navLp = v.layoutParams as? FrameLayout.LayoutParams
                if (navLp != null) {
                    val wantBottom = dp(16) + bars.bottom
                    if (navLp.bottomMargin != wantBottom) {
                        navLp.bottomMargin = wantBottom
                        v.layoutParams = navLp
                    }
                }
                insets
            }
            androidx.core.view.ViewCompat.requestApplyInsets(fnav)
        }

        drawer.addView(host, DrawerLayout.LayoutParams(-1, -1))
        drawer.addView(
            buildDrawerPanel(pal),
            DrawerLayout.LayoutParams(dp(300), -1, Gravity.START),
        )
        drawer.setDrawerLockMode(
            if (floating) DrawerLayout.LOCK_MODE_LOCKED_CLOSED else DrawerLayout.LOCK_MODE_UNLOCKED
        )
        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) {
                refreshStatusCard()
                refreshUpdateBadge()
            }
        })

        setContentView(drawer)
        M3Ui.fitSystemBars(this, pal)
        if (!floating && Build.VERSION.SDK_INT >= 29) {
            window.decorView.post {
                val excl = dp(40)
                val h = resources.displayMetrics.heightPixels
                window.decorView.systemGestureExclusionRects =
                    listOf(android.graphics.Rect(0, 0, excl, h))
            }
        }
        installBackHandler()

        if (savedInstanceState == null) {
            showTab(curTab)
        } else {
            updateDrawerSelection()
            paintFloatingSelection(pal)
        }

        KeepAlive.ensure(this)
        if (KeepAlive.enabled(this)) {
            runCatching { startService(Intent(this, HeadsetDetectService::class.java)) }
        }
        if (!sp.getBoolean("onboarding_done", false)) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
        maybeAutoCheckUpdate()
    }

    override fun onResume() {
        super.onResume()
        val sp = getSharedPreferences("cfg", MODE_PRIVATE)
        val curNav = navMode()
        val curScale = ThemeUtil.clampUiScale(sp.getFloat("ui_scale", ThemeUtil.DEFAULT_UI_SCALE))
        if ((appliedNavMode >= 0 && curNav != appliedNavMode) ||
            (appliedScale > 0f && curScale != appliedScale)
        ) {
            appliedNavMode = curNav
            appliedScale = curScale
            recreateSmooth()
            return
        }
        val filter = IntentFilter(SonyEngineManager.ACTION_STATE_UPDATED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(stateReceiver, filter)
        }
        refreshStatusCard()
        refreshUpdateBadge()
        if (KeepAlive.enabled(this)) {
            KeepAlive.wake(this)
            runCatching { startService(Intent(this, HeadsetDetectService::class.java)) }
        }
    }

    override fun onPause() {
        runCatching { unregisterReceiver(stateReceiver) }
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_TAB, curTab)
        super.onSaveInstanceState(outState)
    }

    fun openDrawer() {
        drawerRef?.openDrawer(GravityCompat.START)
    }

    private fun navMode(): Int = getSharedPreferences("cfg", MODE_PRIVATE).getInt("nav_mode", 1)

    private fun showTab(id: Int) {
        curTab = id
        val fm = supportFragmentManager
        val tag = "tab_$id"
        val tx: FragmentTransaction = fm.beginTransaction()
        tx.setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
        val existing = fm.findFragmentByTag(tag)
        val target: Fragment = existing ?: when (id) {
            1 -> OverviewFragment()
            2 -> SettingsFragment()
            else -> AboutFragment()
        }
        for (f in fm.fragments) {
            if (f !== target) tx.hide(f)
        }
        if (existing == null) {
            tx.add(containerId, target, tag)
        } else {
            tx.show(target)
        }
        tx.commitAllowingStateLoss()
        palRef?.let { paintFloatingSelection(it) }
        updateDrawerSelection()
    }

    private fun buildFloatingNav(pal: ThemeUtil.Palette): View {
        val bar = BackdropBlurFrameLayout(this).apply {
            blurRadiusDp = M3Blur.roleBlurRadiusDp(this@MainActivity, M3Blur.SurfaceRole.FLOATING_NAV)
            val base = if (pal.amoledOn) pal.card else pal.surfaceContainerHigh
            fallbackSurfaceColor = base
            opaqueColor = base
            tintColor = base
            frostedRole = M3Blur.SurfaceRole.FLOATING_NAV
            frostedBaseColor = base
            blurStrength = 1f
            elevation = dp(6).toFloat()
            val radius = dp(32).toFloat()
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, radius)
                }
            }
            clipToOutline = true
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        floatNavWrap = bar

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val items = listOf(
            Triple(1, R.drawable.ic_home, Lang.t(this, "概览", "概覽", "Overview")),
            Triple(2, R.drawable.ic_settings, Lang.t(this, "设置", "設定", "Settings")),
            Triple(3, R.drawable.ic_info, Lang.t(this, "关于", "關於", "About")),
        )
        items.forEach { (tab, iconRes, labelText) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener { showTab(tab) }
                val iv = ImageView(this@MainActivity).apply {
                    tag = "icon"
                    setImageResource(iconRes)
                }
                addView(iv, LinearLayout.LayoutParams(dp(22), dp(22)))
                val tv = TextView(this@MainActivity).apply {
                    tag = "label"
                    text = labelText
                    textSize = 13f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(dp(6), 0, 0, 0)
                }
                addView(tv)
            }
            floatItems[tab] = item
            row.addView(item, LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            })
        }
        bar.addView(row)
        paintFloatingSelection(pal)
        return bar
    }

    private fun paintFloatingSelection(pal: ThemeUtil.Palette) {
        floatItems.forEach { (tab, item) ->
            val active = tab == curTab
            val bg = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(if (active) pal.container else 0x00000000)
            }
            item.background = bg
            val fg = if (active) pal.primary else pal.onVariant
            item.findViewWithTag<ImageView>("icon")?.imageTintList = ColorStateList.valueOf(fg)
            item.findViewWithTag<TextView>("label")?.apply {
                setTextColor(fg)
                visibility = if (active) View.VISIBLE else View.GONE
            }
        }
    }

    private fun buildDrawerPanel(pal: ThemeUtil.Palette): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (pal.amoledOn) pal.card else pal.surface)
            isClickable = true
        }

        val bannerBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(156))
            setOnClickListener { bannerPicker.launch("image/*") }
        }
        val bv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        bannerView = bv
        bannerBox.addView(bv, FrameLayout.LayoutParams(-1, -1))
        val scrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x22000000, 0xAA000000.toInt()),
            )
        }
        bannerBox.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        val titleStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(16))
        }
        titleStack.addView(TextView(this).apply {
            text = "SonyEar"
            textSize = 22f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
        })
        titleStack.addView(TextView(this).apply {
            text = "AOSP · Sony Tandem"
            textSize = 12f
            setTextColor(0xDDFFFFFF.toInt())
        })
        bannerBox.addView(titleStack, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        panel.addView(bannerBox)
        applyBanner(pal)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(14), dp(12), dp(14))
        }

        val heroCard = MaterialCardView(this).apply {
            radius = dp(18).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(pal.container)
            strokeWidth = 0
            setOnClickListener {
                drawerRef?.closeDrawer(GravityCompat.START)
                showTab(1)
            }
        }
        val heroRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val heroText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heroStatus = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onContainer)
        }
        heroSub = TextView(this).apply {
            textSize = 12f
            setTextColor(pal.onContainer)
            alpha = 0.8f
        }
        heroText.addView(heroStatus)
        heroText.addView(heroSub)
        heroRow.addView(heroText, LinearLayout.LayoutParams(0, -2, 1f))
        heroBadge = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onPrimary)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(pal.primary)
            }
            setPadding(dp(8), dp(3), dp(8), dp(3))
            visibility = View.GONE
        }
        heroRow.addView(heroBadge)
        heroCard.addView(heroRow)
        body.addView(heroCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val navEntries = listOf(
            Triple(1, R.drawable.ic_home, Lang.t(this, "概览", "概覽", "Overview")),
            Triple(2, R.drawable.ic_settings, Lang.t(this, "设置", "設定", "Settings")),
            Triple(3, R.drawable.ic_info, Lang.t(this, "关于", "關於", "About")),
        )
        navEntries.forEach { (tab, iconRes, label) ->
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener {
                    drawerRef?.closeDrawer(GravityCompat.START)
                    showTab(tab)
                }
                addView(ImageView(this@MainActivity).apply {
                    tag = "d_icon"
                    setImageResource(iconRes)
                }, LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(TextView(this@MainActivity).apply {
                    tag = "d_text"
                    text = label
                    textSize = 14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(dp(14), 0, 0, 0)
                })
            }
            drawerRows[tab] = r
            body.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }

        updBadge = TextView(this).apply {
            textSize = 12f
            setTextColor(pal.onTertiaryContainer)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(pal.tertiaryContainer)
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
            setOnClickListener {
                drawerRef?.closeDrawer(GravityCompat.START)
                showTab(3)
            }
        }
        body.addView(updBadge, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        panel.addView(body)
        refreshStatusCard()
        updateDrawerSelection()
        return panel
    }

    private fun applyBanner(pal: ThemeUtil.Palette) {
        val iv = bannerView ?: return
        val f = File(filesDir, "drawer_banner")
        if (f.exists() && f.length() > 0) {
            val bmp = runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            if (bmp != null) {
                iv.setImageBitmap(bmp)
                return
            }
        }
        iv.setImageDrawable(
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(pal.primary, pal.tertiary),
            )
        )
    }

    private fun updateDrawerSelection() {
        val pal = palRef ?: return
        drawerRows.forEach { (tab, row) ->
            val active = tab == curTab
            row.background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(if (active) pal.container else 0x00000000)
            }
            val fg = if (active) pal.primary else pal.onSurface
            row.findViewWithTag<ImageView>("d_icon")?.imageTintList = ColorStateList.valueOf(fg)
            row.findViewWithTag<TextView>("d_text")?.setTextColor(fg)
        }
    }

    private fun refreshStatusCard() {
        val st = SonyEngineManager.state.value
        val dev = st.connectedDevice
        if (dev != null) {
            heroStatus?.text = dev.name.ifBlank { st.deviceInfo.modelName ?: "Sony Headphones" }
            heroSub?.text = BatteryStore.formatSummary(this, dev.address)
            val codec = st.soundQualityState.codec?.name?.takeIf { it != "OTHER" && it != "UNSETTLED" }
            if (codec != null) {
                heroBadge?.text = codec
                heroBadge?.visibility = View.VISIBLE
            } else {
                heroBadge?.visibility = View.GONE
            }
        } else {
            heroStatus?.text = Lang.t(this, "耳机未连接", "耳機未連線", "Disconnected")
            heroSub?.text = if (KeepAlive.enabled(this)) {
                Lang.t(this, "后台监听运行中", "背景監聽執行中", "Monitor running")
            } else {
                Lang.t(this, "后台监听已关闭", "背景監聽已關閉", "Monitor paused")
            }
            heroBadge?.visibility = View.GONE
        }
    }

    private fun refreshUpdateBadge() {
        val sp = getSharedPreferences("cfg", MODE_PRIVATE)
        val latest = sp.getString("update_latest_tag", null)
        if (!latest.isNullOrBlank()) {
            updBadge?.text = Lang.t(this, "发现新版本 $latest", "發現新版本 $latest", "Update available: $latest")
            updBadge?.visibility = View.VISIBLE
        } else {
            updBadge?.visibility = View.GONE
        }
    }

    private fun maybeAutoCheckUpdate() {
        val sp = getSharedPreferences("cfg", MODE_PRIVATE)
        val last = sp.getLong("update_last_check", 0L)
        if (System.currentTimeMillis() - last < 12 * 3600_000L) return
        sp.edit().putLong("update_last_check", System.currentTimeMillis()).apply()
        Thread {
            runCatching {
                when (val res = UpdateChecker.check(this, force = false)) {
                    is UpdateChecker.Result.Available -> {
                        sp.edit().putString("update_latest_tag", res.info.tag).apply()
                        runOnUiThread { refreshUpdateBadge() }
                    }
                    else -> Unit
                }
            }
        }.start()
    }

    private fun installBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val d = drawerRef
                if (d != null && d.isDrawerOpen(GravityCompat.START)) {
                    d.closeDrawer(GravityCompat.START)
                } else if (curTab != 1) {
                    showTab(1)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)

    companion object {
        private const val KEY_TAB = "cur_tab"
    }
}
