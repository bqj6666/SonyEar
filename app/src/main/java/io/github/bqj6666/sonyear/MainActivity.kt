package io.github.bqj6666.sonyear

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.AbsSeekBar
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import com.google.android.material.slider.Slider
import dev.sonypods.protocol.SoundQualityCodec
import java.io.File

/**
 * Single-Activity host with 3 Fragment tabs (Overview / Settings / About),
 * frosted M3 Expressive modal DrawerLayout, and floating pill navigation bar.
 */
class MainActivity : BaseFragmentActivity() {

    private var curTab = 1 // 1=Overview 2=Settings 3=About
    // Fixed container id so FragmentManager restores fragments reliably across recreate().
    private val containerId = 0x005345
    private var drawerRef: DrawerLayout? = null
    private var panelRef: View? = null
    private var palRef: ThemeUtil.Palette? = null
    private val drawerRows = HashMap<Int, LinearLayout>()
    private var bannerView: ImageView? = null
    private var bannerScrim: View? = null
    private var bannerTitle: TextView? = null
    private var bannerSub: TextView? = null
    private var statusRow: LinearLayout? = null
    private var heroIconChip: FrameLayout? = null
    private var heroIcon: ImageView? = null
    private var heroStatus: TextView? = null
    private var heroSub: TextView? = null
    private var heroBadge: TextView? = null
    private var updBadge: TextView? = null

    private var contentHost: FrameLayout? = null
    private var contentViewRef: FrameLayout? = null
    private var mainRootRef: View? = null
    private var menuButton: View? = null
    private var floatNav: View? = null
    private var floatNavBlur: BackdropBlurFrameLayout? = null
    private var drawerBlurRef: BackdropBlurFrameLayout? = null
    private var floatNavRow: LinearLayout? = null
    private var floatNavCells: MutableList<NavCell>? = null

    private var appliedNavMode = -1
    private var appliedScale = -1f

    private var lastScrollY = 0
    private var navHidden = false
    private val navAutoShowHandler = Handler(Looper.getMainLooper())
    private val navAutoShowRunnable = Runnable {
        if (navHidden) {
            navHidden = false
            hideShowNav(true)
        }
    }

    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var swipeArmed = false
    private var swipeSuppressed = false
    private val swipeHitLoc = IntArray(2)

    private var userLeftHint = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshStatusCard()
            refreshUpdateBadge()
        }
    }

    private val bannerPicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    File(filesDir, "drawer_banner").outputStream().use { out ->
                        input.copyTo(out)
                    }
                }
            }
            bannerView?.let { applyBanner(palRef ?: ThemeUtil.Palette(this)) }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        val scale = try {
            ThemeUtil.clampUiScale(
                newBase.getSharedPreferences("cfg", MODE_PRIVATE)
                    .getFloat("ui_scale", ThemeUtil.DEFAULT_UI_SCALE)
            )
        } catch (_: Throwable) {
            ThemeUtil.DEFAULT_UI_SCALE
        }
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
        installVisibilityTracking(application)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        curTab = savedInstanceState?.getInt(KEY_TAB, 1) ?: intent?.getIntExtra(KEY_TAB, 1) ?: 1

        val sp = getSharedPreferences("cfg", MODE_PRIVATE)
        appliedScale = ThemeUtil.clampUiScale(sp.getFloat("ui_scale", ThemeUtil.DEFAULT_UI_SCALE))
        applyHideRecents(sp.getBoolean("hide_recents", false))

        val pal = ThemeUtil.Palette(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(M3Ui.pageBackgroundColor(this, pal))
        mainRootRef = root

        val content = FrameLayout(this)
        content.id = containerId
        contentViewRef = content
        content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            floatNavBlur?.invalidateBackdrop()
        }

        val contentWrap = FrameLayout(this)
        contentWrap.addView(content, FrameLayout.LayoutParams(-1, -1))
        val menuBtn = ImageButton(this)
        menuBtn.setImageResource(R.drawable.ic_menu)
        menuBtn.imageTintList = ColorStateList.valueOf(pal.onSurface)
        menuBtn.background = M3Ui.pressRipple(this, null)
        menuBtn.contentDescription = Lang.t("打开菜单", "Open menu")
        menuBtn.setOnClickListener { openDrawer() }
        val d = resources.displayMetrics.density
        val sbhPx = resources.getIdentifier("status_bar_height", "dimen", "android")
            .let { if (it > 0) resources.getDimensionPixelSize(it) else 0 }
        val mlp = FrameLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt())
        mlp.gravity = Gravity.TOP or Gravity.START
        mlp.topMargin = sbhPx + (8 * d).toInt()
        mlp.leftMargin = (4 * d).toInt()
        contentWrap.addView(menuBtn, mlp)
        ViewCompat.setOnApplyWindowInsetsListener(menuBtn) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            val lp = v.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                val wantTop = bars.top + (8 * d).toInt()
                val wantLeft = bars.left + (4 * d).toInt()
                if (lp.topMargin != wantTop || lp.leftMargin != wantLeft) {
                    lp.topMargin = wantTop
                    lp.leftMargin = wantLeft
                    v.layoutParams = lp
                }
            }
            insets
        }
        ViewCompat.requestApplyInsets(menuBtn)
        contentHost = contentWrap
        menuButton = menuBtn
        root.addView(contentWrap, LinearLayout.LayoutParams(-1, 0, 1f))

        val drawer = DrawerLayout(this)
        drawer.addView(root, DrawerLayout.LayoutParams(-1, -1))
        val dm = resources.displayMetrics
        val panelW = minOf((360 * dm.density).toInt(), (dm.widthPixels * 0.85f).toInt())
        val panelParams = DrawerLayout.LayoutParams(panelW, -1)
        panelParams.gravity = Gravity.START
        val drawerPanel = buildDrawer(pal, drawer)
        drawer.addView(drawerPanel, panelParams)
        setContentView(drawer)
        M3Ui.fitSystemBars(this, pal)
        drawerRef = drawer
        panelRef = drawerPanel
        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) {
                drawerBlurRef?.invalidateBackdrop()
            }

            override fun onDrawerOpened(drawerView: View) {
                drawerBlurRef?.invalidateBackdrop()
                refreshStatusCard()
                refreshUpdateBadge()
            }
        })
        palRef = pal
        installBackHandler()
        maybeAutoCheckUpdate()
        appliedNavMode = navMode()
        applyNavMode(pal)

        window.decorView.post { applyGestureExclusion() }

        if (intent?.getBooleanExtra("open_drawer", false) == true) {
            intent?.removeExtra("open_drawer")
            drawer.postDelayed({
                if (!isDestroyed && !isFinishing) drawer.openDrawer(drawerPanel)
            }, 400)
        }

        recoverMonitoring()

        if (savedInstanceState == null) showTab(curTab)

        if (savedInstanceState == null && !sp.getBoolean("onboarding_done", false)) {
            try { startActivity(Intent(this, OnboardingActivity::class.java)) } catch (_: Exception) { }
        }

        try { KeepAlive.ensure(this) } catch (_: Throwable) { }
        try { KeepAlive.requestWhitelistOnce(this) } catch (_: Throwable) { }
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
        applyHideRecents(sp.getBoolean("hide_recents", false))
        val filter = IntentFilter(SonyEngineManager.ACTION_STATE_UPDATED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(stateReceiver, filter)
        }
        refreshStatusCard()
        refreshUpdateBadge()
        recoverMonitoring()
    }

    override fun onPause() {
        runCatching { unregisterReceiver(stateReceiver) }
        super.onPause()
    }

    private fun applyHideRecents(hide: Boolean) {
        runCatching {
            val am = getSystemService(ActivityManager::class.java)
            am?.appTasks?.firstOrNull()?.setExcludeFromRecents(hide)
        }
    }

    private fun recoverMonitoring() {
        if (KeepAlive.enabled(this) && !HeadsetDetectService.RUNNING) {
            KeepAlive.wake(this)
            try { startService(Intent(this, HeadsetDetectService::class.java)) } catch (_: Exception) { }
        }
    }

    private fun buildStatusCard(pal: ThemeUtil.Palette): LinearLayout {
        val d = resources.displayMetrics.density
        fun p(v: Int) = (v * d).toInt()

        val card = LinearLayout(this)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        val bg = GradientDrawable()
        bg.cornerRadius = p(24).toFloat()
        bg.setColor(pal.secondaryContainer)
        card.background = bg
        card.setPadding(p(16), p(14), p(16), p(14))

        val chip = FrameLayout(this)
        val chipBg = GradientDrawable()
        chipBg.shape = GradientDrawable.OVAL
        chipBg.setColor((pal.onSecondaryContainer and 0x00FFFFFF) or 0x26000000)
        chip.background = chipBg
        heroIconChip = chip
        val icon = ImageView(this)
        icon.setImageResource(R.drawable.ic_headphones)
        icon.imageTintList = ColorStateList.valueOf(pal.onSecondaryContainer)
        heroIcon = icon
        val ilp = FrameLayout.LayoutParams(p(20), p(20))
        ilp.gravity = Gravity.CENTER
        chip.addView(icon, ilp)
        val clp = LinearLayout.LayoutParams(p(44), p(44))
        clp.marginEnd = p(14)
        card.addView(chip, clp)

        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        heroStatus = TextView(this)
        heroStatus!!.textSize = 16f
        heroStatus!!.isSingleLine = true
        heroStatus!!.ellipsize = TextUtils.TruncateAt.END
        heroStatus!!.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        heroStatus!!.setTextColor(pal.onSecondaryContainer)
        texts.addView(heroStatus, LinearLayout.LayoutParams(-2, -2))
        heroSub = TextView(this)
        heroSub!!.textSize = 14f
        heroSub!!.isSingleLine = true
        heroSub!!.ellipsize = TextUtils.TruncateAt.END
        heroSub!!.setTextColor((pal.onSecondaryContainer and 0x00FFFFFF) or 0xCC000000.toInt())
        texts.addView(heroSub, LinearLayout.LayoutParams(-2, -2))
        card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))

        heroBadge = TextView(this)
        heroBadge!!.textSize = 12f
        heroBadge!!.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        heroBadge!!.setTextColor(pal.primary)
        heroBadge!!.gravity = Gravity.CENTER
        heroBadge!!.setPadding(p(10), p(5), p(10), p(5))
        val bdg = GradientDrawable()
        bdg.cornerRadius = p(20).toFloat()
        bdg.setColor(pal.onPrimary)
        heroBadge!!.background = bdg
        val badgeLp = LinearLayout.LayoutParams(-2, -2)
        badgeLp.marginStart = p(8)
        card.addView(heroBadge, badgeLp)

        card.setOnClickListener {
            drawerRef?.closeDrawers()
            showTab(1)
        }
        return card
    }

    private fun refreshStatusCard() {
        val pal = palRef ?: ThemeUtil.Palette(this)
        val conn = runCatching { SonyEngineManager.isConnected() }.getOrDefault(false)
        val cardBg = if (conn) pal.primary else pal.secondaryContainer
        val fg = if (conn) pal.onPrimary else pal.onSecondaryContainer
        val minAlpha = if (conn) 155 else 0
        val blurOn = M3Blur.isEnabled(this)
        val contrast = ThemeUtil.contrastLevel(this)
        val fillCol = if (blurOn) {
            M3Blur.resolveTintColorWithMinAlpha(
                baseColor = cardBg,
                role = M3Blur.SurfaceRole.CARD,
                dark = pal.dark,
                amoledOn = pal.amoledOn,
                contrastLevel = contrast,
                blurred = true,
                transparencyPercent = M3Blur.transparencyPercent(this),
                minAlpha = minAlpha
            )
        } else {
            cardBg
        }
        (statusRow?.background as? GradientDrawable)?.let { gd ->
            gd.setColor(fillCol)
            if (blurOn || pal.amoledOn) {
                gd.setStroke(
                    M3Ui.hairline(this),
                    if (blurOn) M3Blur.borderColor(pal, true) else pal.cardStroke
                )
            } else {
                gd.setStroke(0, 0)
            }
        }
        heroIcon?.let {
            it.setImageResource(R.drawable.ic_headphones)
            it.imageTintList = ColorStateList.valueOf(fg)
        }
        (heroIconChip?.background as? GradientDrawable)
            ?.setColor((fg and 0x00FFFFFF) or 0x26000000)

        heroStatus?.text = if (conn) Lang.t("已连接", "Connected") else Lang.t("未连接", "Disconnected")
        heroStatus?.setTextColor(fg)
        heroSub?.text = runCatching {
            "V" + (packageManager.getPackageInfo(packageName, 0).versionName ?: "").removePrefix("alpha")
        }.getOrDefault("")
        heroSub?.setTextColor((fg and 0x00FFFFFF) or 0xCC000000.toInt())

        val codec = if (conn) codecBadgeLabel() else null
        if (codec == null) {
            heroBadge?.visibility = View.GONE
        } else {
            heroBadge?.visibility = View.VISIBLE
            heroBadge?.text = codec
            heroBadge?.setTextColor(cardBg)
            (heroBadge?.background as? GradientDrawable)?.setColor(fg)
        }
    }

    private fun codecBadgeLabel(): String? {
        val codec = SonyEngineManager.state.value.soundQualityState.codec ?: return null
        return when (codec) {
            SoundQualityCodec.UNSETTLED,
            SoundQualityCodec.OTHER -> null
            SoundQualityCodec.APT_X -> "aptX"
            SoundQualityCodec.APT_X_HD -> "aptX HD"
            else -> codec.name
        }
    }

    private fun applyBanner(pal: ThemeUtil.Palette) {
        val v = bannerView ?: return
        val f = File(filesDir, "drawer_banner")
        val bmp = if (f.exists() && f.length() > 0L) {
            runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
        } else {
            null
        }
        if (bmp != null) {
            v.colorFilter = null
            v.alpha = 1f
            if (Build.VERSION.SDK_INT >= 31) v.setRenderEffect(null)
            v.scaleType = ImageView.ScaleType.CENTER_CROP
            v.setImageBitmap(bmp)
            bannerScrim?.visibility = View.VISIBLE
            val lum = averageLuminance(bmp)
            val fg = if (lum < 140) Color.WHITE else 0xFF1B1B1F.toInt()
            bannerTitle?.setTextColor(fg)
            bannerSub?.setTextColor((fg and 0x00FFFFFF) or 0xCC000000.toInt())
        } else {
            v.colorFilter = null
            v.alpha = 1f
            if (Build.VERSION.SDK_INT >= 31) v.setRenderEffect(null)
            v.setImageDrawable(null)
            bannerScrim?.visibility = View.GONE
            bannerTitle?.setTextColor(pal.onSurface)
            bannerSub?.setTextColor(pal.onVariant)
        }
    }

    private fun averageLuminance(bmp: Bitmap): Double {
        var sum = 0.0
        var n = 0
        for (i in 1..5) for (j in 1..5) {
            val x = ((bmp.width - 1) * i / 6f).toInt().coerceIn(0, bmp.width - 1)
            val y = ((bmp.height - 1) * j / 6f).toInt().coerceIn(0, bmp.height - 1)
            val c = bmp.getPixel(x, y)
            sum += 0.299 * Color.red(c) +
                0.587 * Color.green(c) +
                0.114 * Color.blue(c)
            n++
        }
        return if (n == 0) 128.0 else sum / n
    }

    private fun showBannerDialog() {
        val pal = palRef ?: ThemeUtil.Palette(this)
        val (dlg, body) = M3Ui.materialDialog(this, pal.primary, pal.card)
        val title = TextView(this)
        title.text = Lang.t("抽屉背景", "Drawer banner")
        title.textSize = 20f
        title.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        title.setTextColor(pal.onSurface)
        body.addView(title, LinearLayout.LayoutParams(-1, -2))
        val hint = TextView(this)
        hint.text = Lang.t("选择抽屉顶部背景图", "Choose drawer header image")
        hint.textSize = 13f
        hint.setTextColor(pal.onVariant)
        val hlp = LinearLayout.LayoutParams(-1, -2)
        hlp.topMargin = (4 * resources.displayMetrics.density).toInt()
        hlp.bottomMargin = (12 * resources.displayMetrics.density).toInt()
        body.addView(hint, hlp)

        fun action(label: String, onClick: () -> Unit) {
            val tv = TextView(this)
            tv.text = label
            tv.textSize = 16f
            tv.setTextColor(pal.primary)
            val d = resources.displayMetrics.density
            tv.setPadding((12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
            tv.background = M3Ui.pressRipple(this, null)
            tv.setOnClickListener { dlg.dismiss(); onClick() }
            body.addView(tv, LinearLayout.LayoutParams(-1, -2))
        }
        action(Lang.t("选择图片", "Choose image")) {
            runCatching { bannerPicker.launch("image/*") }
        }
        action(Lang.t("恢复默认", "Use default")) {
            runCatching { File(filesDir, "drawer_banner").delete() }
            bannerView?.let { applyBanner(palRef ?: ThemeUtil.Palette(this)) }
        }
        dlg.show()
    }

    private fun updPrefs() = getSharedPreferences("cfg", MODE_PRIVATE)

    private fun refreshUpdateBadge() {
        val b = updBadge ?: return
        val tag = UpdateChecker.pendingUpdate(this)?.first?.takeIf { it.isNotBlank() }
            ?: updPrefs().getString("update_latest_tag", "")?.takeIf { it.isNotBlank() }
            ?: ""
        if (tag.isNotEmpty() && UpdateChecker.isEnabled(this)) {
            b.text = Lang.t("发现新版本 ", "New version ") + tag
            b.visibility = View.VISIBLE
        } else {
            b.visibility = View.GONE
        }
    }

    private fun maybeAutoCheckUpdate() {
        if (!UpdateChecker.isEnabled(this)) return
        val sp = updPrefs()
        if (!sp.getBoolean("update_auto", true)) return
        val days = sp.getInt("update_interval_days", 1).coerceAtLeast(1)
        val last = sp.getLong("update_last_at", 0L)
        val now = System.currentTimeMillis()
        if (now - last < days * 24L * 60L * 60L * 1000L) {
            refreshUpdateBadge()
            return
        }
        sp.edit().putLong("update_last_at", now).apply()
        Thread {
            val res = runCatching { UpdateChecker.check(applicationContext, false) }.getOrNull()
            when (res) {
                is UpdateChecker.Result.Available -> {
                    updPrefs().edit().putString("update_latest_tag", res.info.tag).apply()
                }
                is UpdateChecker.Result.UpToDate -> {
                    updPrefs().edit().remove("update_latest_tag").apply()
                }
                else -> Unit
            }
            runOnUiThread {
                if (!isDestroyed && !isFinishing) refreshUpdateBadge()
            }
        }.start()
    }

    // nav_mode: 1 = Floating pill (default), 0 = Navigation drawer
    private fun navMode(): Int = getSharedPreferences("cfg", MODE_PRIVATE).getInt("nav_mode", 1)

    private fun applyNavMode(pal: ThemeUtil.Palette) {
        val floating = navMode() == 1
        menuButton?.visibility = if (floating) View.GONE else View.VISIBLE
        drawerRef?.setDrawerLockMode(
            if (floating) DrawerLayout.LOCK_MODE_LOCKED_CLOSED
            else DrawerLayout.LOCK_MODE_UNLOCKED
        )
        floatNav?.let { contentHost?.removeView(it) }
        floatNav = null
        if (!floating) {
            floatNavBlur = null
            M3Ui.pageScrollHook = null
            return
        }
        val bar = buildFloatingNav(pal)
        floatNav = bar
        val d = resources.displayMetrics.density
        val lp = FrameLayout.LayoutParams(-2, -2)
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.bottomMargin = (24 * d).toInt()
        contentHost?.addView(bar, lp)
        ViewCompat.setOnApplyWindowInsetsListener(bar) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            val navLp = v.layoutParams as? FrameLayout.LayoutParams
            if (navLp != null) {
                val wantBottom = (16 * d).toInt() + bars.bottom
                if (navLp.bottomMargin != wantBottom) {
                    navLp.bottomMargin = wantBottom
                    v.layoutParams = navLp
                }
            }
            insets
        }
        ViewCompat.requestApplyInsets(bar)
        navHidden = false
        bindScrollToNav()
        floatNavBlur?.post { floatNavBlur?.pulseRefresh(500L) }
    }

    private class NavCell(
        val tab: Int,
        val cell: LinearLayout,
        val icon: ImageView,
        val label: TextView
    )

    private fun buildFloatingNav(pal: ThemeUtil.Palette): View {
        val d = resources.displayMetrics.density
        fun p2(v: Int) = (v * d).toInt()
        val blurOn = M3Blur.isEnabled(this)
        val baseColor = if (pal.amoledOn) pal.card else pal.surfaceContainerHigh

        val pill = BackdropBlurFrameLayout(this)
        pill.setCornerRadiusPx(p2(32).toFloat())
        pill.blurEnabled = blurOn
        pill.blurRadiusDp = M3Blur.roleBlurRadiusDp(this, M3Blur.SurfaceRole.FLOATING_NAV)
        pill.frostedRole = M3Blur.SurfaceRole.FLOATING_NAV
        pill.frostedBaseColor = baseColor
        pill.fallbackSurfaceColor = if (AppBackground.usesLiveWallpaperWindow(this)) Color.TRANSPARENT else pal.surface
        pill.opaqueColor = baseColor
        pill.tintColor = M3Blur.resolveTintColor(
            this, baseColor, M3Blur.SurfaceRole.FLOATING_NAV, pal, blurred = true
        )
        pill.strokeColor = M3Blur.borderColor(pal, blurOn)
        pill.strokeWidthPx = M3Ui.hairline(this).toFloat()
        pill.elevation = p2(6).toFloat()
        contentViewRef?.let { pill.attachBackdrop(it) }

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER
        row.setPadding(p2(8), p2(8), p2(8), p2(8))
        pill.addView(row, FrameLayout.LayoutParams(-2, -2))

        val cells = ArrayList<NavCell>()
        floatNavBlur = pill
        floatNavRow = row
        floatNavCells = cells

        fun addItem(tab: Int, iconRes: Int, labelText: String) {
            val cell = LinearLayout(this)
            cell.orientation = LinearLayout.HORIZONTAL
            cell.gravity = Gravity.CENTER
            cell.setPadding(p2(14), 0, p2(14), 0)
            val cellBg = GradientDrawable()
            cellBg.cornerRadius = p2(24).toFloat()
            val mask = GradientDrawable()
            mask.cornerRadius = p2(24).toFloat()
            mask.setColor(Color.WHITE)
            cell.background = RippleDrawable(
                ColorStateList.valueOf((pal.onSurface and 0x00FFFFFF) or 0x1F000000),
                cellBg, mask
            )
            val ic = ImageView(this)
            ic.setImageResource(iconRes)
            cell.addView(ic, LinearLayout.LayoutParams(p2(24), p2(24)))
            val tv = TextView(this)
            tv.text = labelText
            tv.textSize = 14f
            tv.isSingleLine = true
            tv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val tlp = LinearLayout.LayoutParams(-2, -2)
            tlp.marginStart = p2(6)
            cell.addView(tv, tlp)
            cell.contentDescription = labelText
            cell.setOnClickListener {
                if (navMode() == 1 && curTab != tab) {
                    showTab(tab)
                    animateFloatingSelection(pal)
                }
            }
            val clp = LinearLayout.LayoutParams(-2, p2(48))
            clp.leftMargin = p2(2)
            clp.rightMargin = p2(2)
            row.addView(cell, clp)
            cells.add(NavCell(tab, cell, ic, tv))
        }

        addItem(1, R.drawable.ic_home, Lang.t("概览", "Overview"))
        addItem(2, R.drawable.ic_settings, Lang.t("设置", "Settings"))
        addItem(3, R.drawable.ic_info, Lang.t("关于", "About"))

        paintFloatingSelection(pal)
        return pill
    }

    private fun animateFloatingSelection(pal: ThemeUtil.Palette) {
        val row = floatNavRow ?: return
        val host = floatNavBlur ?: row
        TransitionManager.beginDelayedTransition(
            host,
            TransitionSet().apply {
                addTransition(ChangeBounds())
                addTransition(Fade())
                duration = Motion.MEDIUM1
                interpolator = Motion.enter()
            }
        )
        paintFloatingSelection(pal)
        floatNavBlur?.pulseRefresh(Motion.MEDIUM1 + 100L)
    }

    private fun paintFloatingSelection(pal: ThemeUtil.Palette) {
        val cells = floatNavCells ?: return
        for (c in cells) {
            val sel = c.tab == curTab
            ((c.cell.background as? RippleDrawable)
                ?.getDrawable(0) as? GradientDrawable)
                ?.setColor(if (sel) pal.secondaryContainer else Color.TRANSPARENT)
            c.icon.imageTintList = ColorStateList.valueOf(
                if (sel) pal.onSecondaryContainer else pal.onVariant
            )
            c.label.visibility = if (sel) View.VISIBLE else View.GONE
            c.label.setTextColor(pal.onSecondaryContainer)
        }
    }

    private fun bindScrollToNav() {
        navAutoShowHandler.removeCallbacks(navAutoShowRunnable)
        if (navMode() != 1) {
            M3Ui.pageScrollHook = null
            return
        }
        lastScrollY = -1
        M3Ui.pageScrollHook = { sv, sy ->
            floatNavBlur?.invalidateBackdrop()
            navAutoShowHandler.removeCallbacks(navAutoShowRunnable)
            val canScrollDown = sv.canScrollVertically(1)
            val canScrollUp = sv.canScrollVertically(-1)
            if ((!canScrollDown && !canScrollUp) || sy <= 0 || !canScrollDown) {
                lastScrollY = sy
                if (navHidden) {
                    navHidden = false
                    hideShowNav(true)
                }
            } else {
                if (lastScrollY < 0) lastScrollY = sy
                val dy = sy - lastScrollY
                if (dy > 6 && !navHidden) {
                    navHidden = true
                    hideShowNav(false)
                } else if (dy < -6 && navHidden) {
                    navHidden = false
                    hideShowNav(true)
                }
                lastScrollY = sy
                if (navHidden) {
                    navAutoShowHandler.postDelayed(navAutoShowRunnable, 1200L)
                }
            }
        }
    }

    private fun hideShowNav(show: Boolean) {
        val v = floatNav ?: return
        floatNavBlur?.pulseRefresh(450L)
        val d = resources.displayMetrics.density
        val bottomM = (v.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin
            ?: (24 * d).toInt()
        val dy = if (show) 0f else v.height.toFloat() + bottomM + 16f * d
        Motion.springTo(
            v, DynamicAnimation.TRANSLATION_Y,
            dy, Motion.defaultSpatialForce(this)
        )
        Motion.springTo(
            v, DynamicAnimation.ALPHA,
            if (show) 1f else 0f, Motion.fastEffectsForce(this)
        )
    }

    private fun applyGestureExclusion() {
        if (Build.VERSION.SDK_INT < 29) return
        val dv = window?.decorView ?: return
        val d = resources.displayMetrics.density
        val excl = (40 * d).toInt()
        val h = resources.displayMetrics.heightPixels
        // System caps gesture exclusion at 200dp per edge.
        val half = (100 * d).toInt()
        val top = (h / 2 - half).coerceAtLeast(0)
        val bottom = (h / 2 + half).coerceAtMost(h)
        dv.systemGestureExclusionRects = listOf(Rect(0, top, excl, bottom))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyGestureExclusion()
    }

    fun setSwipeSuppressed(suppressed: Boolean) {
        swipeSuppressed = suppressed
        if (suppressed) swipeArmed = false
    }

    private fun isTouchOnHorizontalControl(root: View?, rawX: Float, rawY: Float, slopPx: Float): Boolean {
        if (root == null || root.visibility != View.VISIBLE || !root.isShown) return false
        root.getLocationOnScreen(swipeHitLoc)
        val l = swipeHitLoc[0].toFloat()
        val t = swipeHitLoc[1].toFloat()
        val r = l + root.width
        val b = t + root.height
        val hitControl = root is Slider ||
            root is AbsSeekBar ||
            root is HorizontalScrollView
        if (hitControl) {
            return rawX >= l - slopPx && rawX <= r + slopPx &&
                rawY >= t - slopPx && rawY <= b + slopPx
        }
        if (rawX < l - slopPx || rawX > r + slopPx || rawY < t - slopPx || rawY > b + slopPx) {
            return false
        }
        if (root is ViewGroup) {
            for (i in root.childCount - 1 downTo 0) {
                if (isTouchOnHorizontalControl(root.getChildAt(i), rawX, rawY, slopPx)) {
                    return true
                }
            }
        }
        return false
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val d = drawerRef
        val pn = panelRef
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeDownX = ev.rawX
                swipeDownY = ev.rawY
                val slop = 12f * resources.displayMetrics.density
                val onSlider = isTouchOnHorizontalControl(window.decorView, ev.rawX, ev.rawY, slop)
                swipeSuppressed = onSlider
                swipeArmed = !onSlider
            }
            MotionEvent.ACTION_MOVE -> {
                if (!swipeArmed || swipeSuppressed) return super.dispatchTouchEvent(ev)
                val dx = ev.rawX - swipeDownX
                val dy = ev.rawY - swipeDownY
                if (Math.abs(dy) > Math.abs(dx)) return super.dispatchTouchEvent(ev)
                val threshold = 72 * resources.displayMetrics.density
                if (navMode() == 1) {
                    if (Math.abs(dx) > threshold) {
                        swipeArmed = false
                        val order = intArrayOf(1, 2, 3)
                        val idx = order.indexOf(curTab).coerceAtLeast(0)
                        val next = if (dx < 0) (idx + 1).coerceAtMost(order.size - 1)
                        else (idx - 1).coerceAtLeast(0)
                        if (next != idx) {
                            showTab(order[next])
                            animateFloatingSelection(palRef ?: ThemeUtil.Palette(this))
                            if (navHidden) {
                                navHidden = false
                                hideShowNav(true)
                            }
                        }
                    }
                } else if (d != null && pn != null && !d.isDrawerOpen(pn)) {
                    if (dx > threshold && dx > 2 * Math.abs(dy)) {
                        swipeArmed = false
                        openDrawer()
                    }
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                swipeArmed = false
                swipeSuppressed = false
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun installBackHandler() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val d = drawerRef
                    val pn = panelRef
                    if (d != null && pn != null && d.isDrawerOpen(pn)) {
                        d.closeDrawer(pn)
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )
    }

    private fun showTab(id: Int) {
        curTab = id
        runCatching { refreshDrawerSelection() }
        val f: Fragment = when (id) {
            2 -> SettingsFragment()
            3 -> AboutFragment()
            else -> OverviewFragment()
        }
        val ft: FragmentTransaction = supportFragmentManager.beginTransaction()
        ft.setCustomAnimations(R.anim.m3_page_in, R.anim.m3_page_out)
        ft.replace(containerId, f)
        ft.commitAllowingStateLoss()
        navAutoShowHandler.removeCallbacks(navAutoShowRunnable)
        lastScrollY = -1
        if (navHidden) {
            navHidden = false
            hideShowNav(true)
        }
        contentHost?.postDelayed({
            if (!isDestroyed && !isFinishing && navMode() == 1) bindScrollToNav()
        }, 350)
        floatNavBlur?.pulseRefresh(550L)
    }

    override fun buildRelaunchIntent(): Intent =
        super.buildRelaunchIntent().apply {
            removeExtra("open_drawer")
            putExtra(KEY_TAB, curTab)
        }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, curTab)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        userLeftHint = true
    }

    override fun onRestart() {
        super.onRestart()
        userLeftHint = false
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) {
            userLeftHint = false
            return
        }
        if (!userLeftHint) return
        userLeftHint = false
        if (visibleActivityCount > 1) return
        if (!getSharedPreferences("cfg", Context.MODE_PRIVATE).getBoolean("hide_recents", false)) return
        window.decorView.postDelayed({
            if (visibleActivityCount == 0 && !isFinishing && !isChangingConfigurations) {
                applyHideRecents(true)
            }
        }, HIDE_RECENTS_RECHECK_MS)
    }

    override fun onDestroy() {
        navAutoShowHandler.removeCallbacks(navAutoShowRunnable)
        super.onDestroy()
    }

    private fun buildDrawer(pal: ThemeUtil.Palette, drawer: DrawerLayout): View {
        fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

        drawerRows.clear()
        val blurOn = M3Blur.isEnabled(this)
        val cr = px(16).toFloat()
        val drawerWrap = BackdropBlurFrameLayout(this)
        drawerWrap.setCornerRadiiPx(floatArrayOf(0f, 0f, cr, cr, cr, cr, 0f, 0f))
        drawerWrap.blurEnabled = blurOn
        drawerWrap.blurRadiusDp = M3Blur.roleBlurRadiusDp(this, M3Blur.SurfaceRole.DRAWER)
        drawerWrap.frostedRole = M3Blur.SurfaceRole.DRAWER
        drawerWrap.frostedBaseColor = pal.surface
        drawerWrap.fallbackSurfaceColor = if (AppBackground.usesLiveWallpaperWindow(this)) Color.TRANSPARENT else pal.surface
        drawerWrap.opaqueColor = pal.surface
        drawerWrap.tintColor = M3Blur.resolveTintColor(
            this, pal.surface, M3Blur.SurfaceRole.DRAWER, pal, blurred = true
        )
        drawerWrap.rightDividerColor = if (blurOn) M3Blur.dividerColor(pal, 1f) else 0
        drawerWrap.rightDividerPx = if (blurOn) M3Ui.hairline(this).toFloat() else 0f
        mainRootRef?.let { drawerWrap.attachBackdrop(it) }
        drawerBlurRef = drawerWrap

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        val sbhDrawer = resources.getIdentifier("status_bar_height", "dimen", "android")
            .let { if (it > 0) resources.getDimensionPixelSize(it) else 0 }
        panel.setPadding(0, sbhDrawer + px(8), 0, px(12))
        ViewCompat.setOnApplyWindowInsetsListener(panel) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, bars.top + px(8), 0, bars.bottom + px(12))
            insets
        }
        ViewCompat.requestApplyInsets(panel)

        val bannerH = px(120)
        val header = FrameLayout(this)
        val round = GradientDrawable()
        round.cornerRadius = px(28).toFloat()
        round.setColor(Color.TRANSPARENT)
        header.background = round
        header.clipToOutline = true

        val bannerImg = ImageView(this)
        bannerImg.scaleType = ImageView.ScaleType.CENTER_CROP
        header.addView(bannerImg, FrameLayout.LayoutParams(-1, -1))
        bannerView = bannerImg

        val scrim = View(this)
        scrim.background = GradientDrawable(
            GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(0xB3000000.toInt(), 0x00000000)
        )
        scrim.visibility = View.GONE
        header.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        bannerScrim = scrim

        val titleBox = LinearLayout(this)
        titleBox.orientation = LinearLayout.VERTICAL
        titleBox.gravity = Gravity.BOTTOM
        titleBox.setPadding(px(20), 0, px(20), px(16))
        val name = TextView(this)
        name.text = "SonyEar"
        name.textSize = 22f
        name.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        titleBox.addView(name, LinearLayout.LayoutParams(-2, -2))
        val sub = TextView(this)
        sub.text = Lang.t("Sony 耳机助手", "Sony headphones assistant")
        sub.textSize = 12f
        titleBox.addView(sub, LinearLayout.LayoutParams(-2, -2))
        header.addView(titleBox, FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM))
        bannerTitle = name
        bannerSub = sub

        header.setOnClickListener { showBannerDialog() }
        applyBanner(pal)
        val hLp = LinearLayout.LayoutParams(-1, bannerH)
        hLp.leftMargin = px(12)
        hLp.rightMargin = px(12)
        panel.addView(header, hLp)

        statusRow = buildStatusCard(pal)
        val scLp = LinearLayout.LayoutParams(-1, -2)
        scLp.leftMargin = px(12)
        scLp.rightMargin = px(12)
        scLp.topMargin = px(8)
        scLp.bottomMargin = px(4)
        panel.addView(statusRow, scLp)
        refreshStatusCard()

        panel.addView(drawerSection(pal, Lang.t("导航", "Navigation")))

        fun addItem(tab: Int, icon: Int, label: String, selected: Boolean, onClick: () -> Unit) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.minimumHeight = px(56)
            row.setPadding(px(16), 0, px(16), 0)
            row.background = drawerRowBg(pal, selected)
            val ic = ImageView(this)
            ic.setImageResource(icon)
            ic.imageTintList = ColorStateList.valueOf(
                if (selected) pal.onSecondaryContainer else pal.onVariant
            )
            row.addView(ic, LinearLayout.LayoutParams(px(24), px(24)))
            val tv = TextView(this)
            tv.text = label
            tv.textSize = 14f
            tv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            tv.setTextColor(if (selected) pal.onSecondaryContainer else pal.onSurface)
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.marginStart = px(12)
            row.addView(tv, lp)
            row.setOnClickListener { onClick() }
            val rlp = LinearLayout.LayoutParams(-1, -2)
            rlp.leftMargin = px(12)
            rlp.rightMargin = px(12)
            rlp.bottomMargin = px(2)
            panel.addView(row, rlp)
            drawerRows[tab] = row
        }

        addItem(1, R.drawable.ic_home, Lang.t("概览", "Overview"), curTab == 1) {
            drawer.closeDrawers()
            showTab(1)
        }
        addItem(2, R.drawable.ic_settings, Lang.t("设置", "Settings"), curTab == 2) {
            drawer.closeDrawers()
            showTab(2)
        }
        addItem(3, R.drawable.ic_info, Lang.t("关于", "About"), curTab == 3) {
            drawer.closeDrawers()
            showTab(3)
        }

        panel.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))

        updBadge = TextView(this)
        updBadge!!.textSize = 13f
        updBadge!!.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        updBadge!!.setTextColor(pal.onSecondaryContainer)
        updBadge!!.gravity = Gravity.CENTER
        updBadge!!.setPadding(px(14), px(8), px(14), px(8))
        val ubg = GradientDrawable()
        ubg.cornerRadius = px(18).toFloat()
        ubg.setColor(pal.secondaryContainer)
        updBadge!!.background = ubg
        updBadge!!.visibility = View.GONE
        updBadge!!.setOnClickListener {
            drawer.closeDrawers()
            showTab(3)
        }
        val ubLp = LinearLayout.LayoutParams(-2, -2)
        ubLp.leftMargin = px(28)
        ubLp.rightMargin = px(28)
        ubLp.bottomMargin = px(8)
        ubLp.gravity = Gravity.START
        panel.addView(updBadge, ubLp)

        refreshUpdateBadge()
        drawerWrap.addView(panel, FrameLayout.LayoutParams(-1, -1))
        return drawerWrap
    }

    private fun drawerSection(pal: ThemeUtil.Palette, text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 14f
        tv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        tv.setTextColor(pal.onVariant)
        val d = resources.displayMetrics.density
        tv.setPadding((28 * d).toInt(), (14 * d).toInt(), (28 * d).toInt(), (6 * d).toInt())
        return tv
    }

    private fun drawerRowBg(pal: ThemeUtil.Palette, selected: Boolean): Drawable {
        val d = resources.displayMetrics.density
        val r = 28 * d
        val shape = GradientDrawable()
        shape.cornerRadius = r
        shape.setColor(if (selected) pal.secondaryContainer else Color.TRANSPARENT)
        val mask = GradientDrawable()
        mask.cornerRadius = r
        mask.setColor(Color.WHITE)
        return RippleDrawable(
            ColorStateList.valueOf((pal.onSurface and 0x00FFFFFF) or 0x1F000000),
            shape, mask
        )
    }

    private fun refreshDrawerSelection() {
        val p = palRef ?: return
        for ((tab, row) in drawerRows) {
            val sel = tab == curTab
            row.background = drawerRowBg(p, sel)
            (row.getChildAt(0) as? ImageView)?.imageTintList = ColorStateList.valueOf(
                if (sel) p.onSecondaryContainer else p.onVariant
            )
            (row.getChildAt(1) as? TextView)?.setTextColor(
                if (sel) p.onSecondaryContainer else p.onSurface
            )
        }
    }

    fun openDrawer() {
        val d = drawerRef ?: return
        val p = panelRef ?: return
        d.openDrawer(p)
    }

    companion object {
        private const val KEY_TAB = "cur_tab"
        private const val HIDE_RECENTS_RECHECK_MS = 500L

        @Volatile private var visibleActivityCount = 0
        @Volatile private var visibilityTrackingInstalled = false

        private fun installVisibilityTracking(app: Application) {
            if (visibilityTrackingInstalled) return
            visibilityTrackingInstalled = true
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    visibleActivityCount++
                }

                override fun onActivityStopped(activity: Activity) {
                    if (visibleActivityCount > 0) visibleActivityCount--
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
        }
    }
}
