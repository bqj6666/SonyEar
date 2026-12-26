package io.github.bqj6666.sonyear

import android.Manifest
import android.content.res.ColorStateList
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
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Permissions & environment status page (M3 Expressive top bar + tonal summary header + grouped rows).
 * Checks Bluetooth, notifications, battery optimization exemption, LSPosed module, and Sony Tandem link.
 */
class PermissionActivity : BaseActivity() {

    private lateinit var pal: ThemeUtil.Palette
    private lateinit var listBox: LinearLayout
    private lateinit var headIcon: ImageView
    private lateinit var headTitle: TextView
    private lateinit var headSub: TextView
    private lateinit var progressCard: View
    private val loading = AtomicBoolean(false)
    private var skipNextResume = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        Lang.refresh(this)
        pal = ThemeUtil.Palette(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(M3Ui.pageBackgroundColor(this@PermissionActivity, pal))
        }
        M3Ui.applyEdgeToEdgePadding(root, dp(16), dp(10), dp(16), dp(24))

        // Top bar (64dp MaterialToolbar + back arrow)
        root.addView(
            M3Ui.topBar(this, pal, Lang.t(this, "权限检测", "權限檢測", "Permission Check")) { finish() },
            LinearLayout.LayoutParams(-1, -2),
        )
        root.addView(spacer(dp(8)))

        // Tonal summary status header: 44dp rounded-square icon box + title + subtitle
        val headCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val iconBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor((pal.onContainer and 0x00FFFFFF) or 0x14000000)
            }
        }
        headIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_refresh)
            imageTintList = ColorStateList.valueOf(pal.onContainer)
        }
        iconBox.addView(
            headIcon,
            FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER),
        )
        headCard.addView(
            iconBox,
            LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) },
        )

        val hTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headTitle = TextView(this).apply {
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
        }
        hTxt.addView(headTitle, LinearLayout.LayoutParams(-2, -2))
        headSub = TextView(this).apply {
            textSize = 12f
            setTextColor((pal.onSurface and 0x00FFFFFF) or 0x99000000.toInt())
            setPadding(0, dp(2), 0, 0)
        }
        hTxt.addView(headSub, LinearLayout.LayoutParams(-2, -2))
        headCard.addView(hTxt, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(
            M3Ui.wrapInTintedCard(this, pal, headCard, pal.container, M3Ui.RADIUS_CARD),
            LinearLayout.LayoutParams(-1, -2),
        )
        root.addView(spacer(dp(8)))

        // Loading indicator row inside frosted card (hook ping can take several seconds)
        val progressRow = M3Ui.loadingRow(
            this,
            pal,
            Lang.t(this, "正在检查…", "正在檢查…", "Checking…"),
        ).apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        progressCard = M3Ui.wrapInCard(this, pal, progressRow)
        root.addView(progressCard, LinearLayout.LayoutParams(-1, -2))
        root.addView(spacer(dp(8)))

        // Grouped permission list
        val sv = ScrollView(this)
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sv.addView(listBox, FrameLayout.LayoutParams(-1, -2))
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))

        // Bottom full-width Re-check filled button (forces fresh hook/root probe)
        val btnWrap = LinearLayout(this)
        val refresh = M3Ui.filledButton(
            this,
            pal,
            Lang.t(this, "重新检查", "重新檢查", "Re-check"),
        ) { startCheck(force = true) }
        btnWrap.addView(refresh, LinearLayout.LayoutParams(-1, -2))
        root.addView(btnWrap, LinearLayout.LayoutParams(-1, -2))
        root.addView(spacer(dp(6)))

        setContentView(root)
        M3Ui.fitSystemBars(this, pal)

        startCheck(force = false)
    }

    /**
     * Checks permissions off the main thread with an [AtomicBoolean] guard.
     * Explicit re-checks clear cached negative hook/root results before probing.
     */
    private fun startCheck(force: Boolean = false) {
        if (!loading.compareAndSet(false, true)) return
        if (force) {
            RootShell.retryNow()
            EnvProbe.retryHookProbe()
        }
        headTitle.text = Lang.t(this, "正在检查…", "正在檢查…", "Checking…")
        headSub.text = Lang.t(this, "设备权限与运行环境", "裝置權限與執行環境", "Device permissions & runtime")
        headIcon.setImageResource(R.drawable.ic_refresh)
        headIcon.imageTintList = ColorStateList.valueOf(pal.onContainer)
        progressCard.visibility = View.VISIBLE
        listBox.removeAllViews()

        val act = this
        Thread {
            val items = try {
                PermissionChecker.checkAll(act)
            } finally {
                loading.set(false)
            }
            if (force && RootShell.isAvailable() && AppBackground.mode(act) == AppBackground.MODE_WALLPAPER) {
                AppBackground.invalidateWallpaperCache(act)
                AppBackground.refreshSystemWallpaperAsync(act, allowRootProbe = false) {
                    if (!isFinishing && !isDestroyed) recreateSmooth()
                }
            }
            act.runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progressCard.visibility = View.GONE
                applyResults(items)
            }
        }.start()
    }

    private fun applyResults(items: List<PermissionChecker.Item>) {
        val missingReq = PermissionChecker.countMissingRequired(items)
        val missingOpt = PermissionChecker.countMissing(items) - missingReq
        if (missingReq == 0) {
            headTitle.text = Lang.t(this, "必要权限均已就绪", "必要權限均已就緒", "Required permissions ready")
            headSub.text = if (missingOpt > 0) {
                String.format(
                    Locale.US,
                    Lang.t(
                        this,
                        "%d 项可选权限未开启，不影响核心使用",
                        "%d 項可選權限未開啟，不影響核心使用",
                        "%d optional item(s) pending",
                    ),
                    missingOpt,
                )
            } else {
                Lang.t(this, "运行环境正常", "執行環境正常", "Environment ready")
            }
            headIcon.setImageResource(R.drawable.ic_check)
            headIcon.imageTintList = ColorStateList.valueOf(pal.green)
        } else {
            headTitle.text = String.format(
                Locale.US,
                Lang.t(
                    this,
                    "发现 %d 项必要权限缺失",
                    "發現 %d 項必要權限缺失",
                    "%d required item(s) missing",
                ),
                missingReq,
            )
            headSub.text = Lang.t(this, "点击缺失项可直接修复", "點擊缺失項可直接修復", "Tap missing items to fix")
            headIcon.setImageResource(R.drawable.ic_warning)
            headIcon.imageTintList = ColorStateList.valueOf(pal.primary)
        }
        listBox.removeAllViews()

        addGroup(Lang.t(this, "必要权限", "必要權限", "Required"), items.filter { it.required })
        addGroup(Lang.t(this, "可选权限", "可選權限", "Optional"), items.filter { !it.required })
    }

    private fun addGroup(title: String, items: List<PermissionChecker.Item>) {
        if (items.isEmpty()) return
        val label = TextView(this).apply {
            text = title
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.primary)
            setPadding(dp(6), dp(14), dp(6), dp(6))
        }
        listBox.addView(label, LinearLayout.LayoutParams(-1, -2))

        val rows = items.map { makePermRow(it) }
        listBox.addView(
            M3Ui.groupCard(this, pal, *rows.toTypedArray()),
            LinearLayout.LayoutParams(-1, -2),
        )
    }

    /** 40dp circular status badge + title/detail + trailing action icon/chevron + rounded press ripple. */
    private fun makePermRow(item: PermissionChecker.Item): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(14), dp(12))
        }

        val dotBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (item.ok) 0x1422B573 else 0x14E53935)
            }
        }
        val dotIc = ImageView(this).apply {
            setImageResource(if (item.ok) R.drawable.ic_check else R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(if (item.ok) pal.green else pal.red)
        }
        dotBox.addView(dotIc, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        row.addView(dotBox, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val name = TextView(this).apply {
            text = if (item.ok || item.action != PermissionChecker.ACTION_NONE) {
                item.name
            } else {
                item.name + Lang.t(this@PermissionActivity, "（需手动处理）", "（需手動處理）", " (manual)")
            }
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
        }
        col.addView(name, LinearLayout.LayoutParams(-2, -2))
        if (item.detail.isNotEmpty()) {
            val detail = TextView(this).apply {
                text = item.detail
                textSize = 12f
                setTextColor(pal.onVariant)
                setPadding(0, dp(2), 0, 0)
            }
            col.addView(detail, LinearLayout.LayoutParams(-2, -2))
        }
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))

        if (item.action == PermissionChecker.ACTION_ROOT_RECHECK) {
            val ic = ImageView(this).apply {
                setImageResource(R.drawable.ic_refresh)
                imageTintList = ColorStateList.valueOf(if (item.ok) pal.onVariant else pal.primary)
            }
            row.addView(ic, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(10) })
            if (item.ok) {
                ic.alpha = 0.4f
            } else {
                row.setTag(R.id.m3_selectable_row, true)
                row.background = M3Ui.roundedPressRipple(this, pal, M3Ui.RADIUS_CARD, M3Ui.RADIUS_CARD)
                row.setOnClickListener { fixPermission(item) }
            }
        } else if (!item.ok && item.action != PermissionChecker.ACTION_NONE) {
            val ch = M3Ui.chevron(this, pal.onVariant)
            row.addView(ch, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(10) })
            row.setTag(R.id.m3_selectable_row, true)
            row.background = M3Ui.roundedPressRipple(this, pal, M3Ui.RADIUS_CARD, M3Ui.RADIUS_CARD)
            row.setOnClickListener { fixPermission(item) }
        }
        return row
    }

    private fun fixPermission(item: PermissionChecker.Item) {
        try {
            when (item.action) {
                PermissionChecker.ACTION_RUNTIME -> {
                    if (item.requestCode == 1 && Build.VERSION.SDK_INT >= 31) {
                        requestPermissions(
                            arrayOf(
                                Manifest.permission.BLUETOOTH_CONNECT,
                                Manifest.permission.BLUETOOTH_SCAN,
                            ),
                            101,
                        )
                    } else if (item.requestCode == 2 && Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
                    }
                }
                PermissionChecker.ACTION_BATTERY -> KeepAlive.requestWhitelist(this)
                PermissionChecker.ACTION_ROOT_RECHECK -> startCheck(force = true)
                else -> toast(item.detail)
            }
        } catch (e: Exception) {
            toast(Lang.t(this, "跳转失败: ", "跳轉失敗: ", "Open failed: ") + (e.message ?: ""))
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        startCheck(force = false)
    }

    override fun onResume() {
        super.onResume()
        if (skipNextResume) {
            skipNextResume = false
            return
        }
        if (::listBox.isInitialized) startCheck(force = false)
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)

    private fun spacer(h: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, h)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }
}
