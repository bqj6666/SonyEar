package io.github.bqj6666.sonyear

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * First-launch onboarding introducing SonyEar's AOSP dual-mode operation
 * (standalone no-root control + optional LSPosed GMS/Settings/Sound Connect hooks).
 */
class OnboardingActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        val pal = ThemeUtil.Palette(this)
        val page = M3Ui.largeHeaderPageWithBack(
            this,
            pal,
            Lang.t(this, "欢迎使用 SonyEar", "歡迎使用 SonyEar", "Welcome to SonyEar"),
        ) { finish() }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(28))
        }

        val sections = listOf(
            Triple(
                R.drawable.ic_headphones,
                Lang.t(this, "免 Root 完整控制", "免 Root 完整控制", "Full Control Without Root"),
                Lang.t(
                    this,
                    "通过 Sony Tandem 协议（SPP / BLE GATT）直接控制降噪、环境声、均衡器、DSEE、连接质量、双设备与手势。",
                    "透過 Sony Tandem 協定（SPP / BLE GATT）直接控制降噪、環境聲、等化器、DSEE、連線品質、雙裝置與手勢。",
                    "Direct Sony Tandem control (SPP / BLE GATT) for ANC, Ambient Sound, EQ, DSEE, connection quality, multipoint, and gestures.",
                ),
            ),
            Triple(
                R.drawable.ic_tune,
                Lang.t(this, "AOSP 系统集成（可选 LSPosed）", "AOSP 系統整合（可選 LSPosed）", "AOSP Integration (Optional LSPosed)"),
                Lang.t(
                    this,
                    "在 LSPosed 中启用模块并勾选：\n• com.google.android.gms（Fast Pair 弹窗与官方面板桥接）\n• com.android.settings（蓝牙详情页注入）\n• com.sony.songpal.mdr（可选：打开官方 App 时自动让权）",
                    "在 LSPosed 中啟用模組並勾選：\n• com.google.android.gms（Fast Pair 彈窗與官方面板橋接）\n• com.android.settings（藍牙詳情頁注入）\n• com.sony.songpal.mdr（可選：開啟官方 App 時自動讓權）",
                    "Optional LSPosed scopes:\n• com.google.android.gms (Fast Pair popup & Hearable Controls)\n• com.android.settings (Bluetooth details panel)\n• com.sony.songpal.mdr (optional Sound Connect handover)",
                ),
            ),
            Triple(
                R.drawable.ic_shield,
                Lang.t(this, "权限与后台", "權限與背景", "Permissions & Background"),
                Lang.t(
                    this,
                    "请授予蓝牙权限与通知权限；如希望后台自动连接和常驻电量通知，可将其加入电池优化白名单。",
                    "請授予藍牙權限與通知權限；如希望背景自動連線與常駐電量通知，可將其加入電池最佳化白名單。",
                    "Grant Bluetooth and notification permissions. Exempt SonyEar from battery optimization for reliable auto-connect.",
                ),
            ),
        )

        val rows = sections.map { (icon, title, body) ->
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                val head = LinearLayout(this@OnboardingActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val iv = ImageView(this@OnboardingActivity).apply {
                    setImageResource(icon)
                    setColorFilter(pal.primary)
                }
                head.addView(iv, LinearLayout.LayoutParams(dp(22), dp(22)))
                val tvTitle = TextView(this@OnboardingActivity).apply {
                    text = title
                    textSize = 15f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(pal.onSurface)
                    setPadding(dp(12), 0, 0, 0)
                }
                head.addView(tvTitle)
                addView(head)
                val tvBody = TextView(this@OnboardingActivity).apply {
                    text = body
                    textSize = 13f
                    setTextColor(pal.onVariant)
                    setPadding(0, dp(8), 0, 0)
                    setLineSpacing(dp(2).toFloat(), 1.15f)
                }
                addView(tvBody)
            }
        }
        box.addView(M3Ui.groupCard(this, pal, *rows.toTypedArray()))

        val permBtn = M3Ui.tonalButton(this, pal, Lang.t(this, "检查权限", "檢查權限", "Check permissions")) {
            startActivity(Intent(this, PermissionActivity::class.java))
        }
        box.addView(permBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        val doneBtn = M3Ui.filledButton(this, pal, Lang.t(this, "开始使用", "開始使用", "Get started")) {
            getSharedPreferences("cfg", MODE_PRIVATE).edit().putBoolean("onboarding_done", true).apply()
            finish()
        }
        box.addView(doneBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        page.sv.addView(box)
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)
}
