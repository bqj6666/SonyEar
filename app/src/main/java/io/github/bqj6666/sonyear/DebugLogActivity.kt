package io.github.bqj6666.sonyear

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Debug runtime log page (gated behind Settings → Diagnostics → Debug mode).
 * Displays two sections inside a frosted card:
 * 1. In-app [AppLog.snapshot]
 * 2. Filtered root `logcat` via [RootShell.exec] (gracefully notes when root is unavailable)
 */
class DebugLogActivity : BaseActivity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var pal: ThemeUtil.Palette
    private lateinit var box: LinearLayout
    @Volatile private var alive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)

        val on = getSharedPreferences("cfg", Context.MODE_PRIVATE).getBoolean("debug_mode", false)
        if (!on) {
            Toast.makeText(
                this,
                Lang.t(
                    this,
                    "请先在设置 → 诊断 打开调试模式",
                    "請先在設定 → 診斷 開啟除錯模式",
                    "Enable Debug mode first in Settings → Diagnostics",
                ),
                Toast.LENGTH_SHORT,
            ).show()
            finish()
            return
        }

        pal = ThemeUtil.Palette(this)
        val page = M3Ui.largeHeaderPageWithBack(
            this,
            pal,
            Lang.t(this, "调试日志", "除錯日誌", "Debug log"),
        ) { finish() }

        val ops = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        ops.addView(btn(Lang.t(this, "刷新", "重新整理", "Refresh")) { load() }, LinearLayout.LayoutParams(0, -2, 1f))
        ops.addView(btn(Lang.t(this, "复制全部", "複製全部", "Copy all")) { copyAll() }, LinearLayout.LayoutParams(0, -2, 1f))

        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(24))
        }
        content.addView(ops, LinearLayout.LayoutParams(-1, -2))
        content.addView(M3Ui.wrapInCard(this, pal, box), LinearLayout.LayoutParams(-1, -2))

        page.sv.addView(content, LinearLayout.LayoutParams(-1, -2))
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)

        alive = true
        load()
    }

    private fun btn(text: String, onClick: () -> Unit): TextView =
        M3Ui.textActionButton(this, pal, text) { onClick() }

    /** Loads AppLog snapshot and root-filtered logcat off the main thread. */
    private fun load() {
        box.removeAllViews()
        addSection(Lang.t(this, "正在读取…", "正在讀取…", "Loading…"), empty = true)
        Thread {
            val appLog = runCatching { AppLog.snapshot() }.getOrDefault("")
            val cmd = "logcat -d -v time -t 800 | grep -E " +
                "'SonyEar|SonyPods|Tandem|FastPairHook|AndroidRuntime|sonyear' | tail -n 400"
            val lc = runCatching { RootShell.exec(cmd) }.getOrNull()
            ui.post {
                if (!alive || isFinishing || isDestroyed) return@post
                box.removeAllViews()
                addSection(
                    Lang.t(this, "应用内日志（AppLog）", "應用內日誌（AppLog）", "In-app log (AppLog)"),
                    empty = false,
                    body = appLog.ifBlank { Lang.t(this, "（暂无记录）", "（暫無記錄）", "(empty)") },
                )
                addSection(
                    Lang.t(this, "系统日志（logcat，需 Root）", "系統日誌（logcat，需 Root）", "logcat (requires root)"),
                    empty = false,
                    body = when {
                        lc == null -> Lang.t(
                            this,
                            "（未获取 Root 授权，仅显示应用内日志）",
                            "（未取得 Root 授權，僅顯示應用內日誌）",
                            "(root not available — showing in-app log only)",
                        )
                        lc.isBlank() -> Lang.t(this, "（无匹配行）", "（無符合行）", "(no matching lines)")
                        else -> lc.trimEnd()
                    },
                )
            }
        }.start()
    }

    private fun addSection(title: String, empty: Boolean, body: String = "") {
        val t = TextView(this).apply {
            text = title
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.primary)
            setPadding(0, dp(10), 0, dp(4))
        }
        box.addView(t, LinearLayout.LayoutParams(-1, -2))
        if (empty) return
        val c = TextView(this).apply {
            text = body
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(pal.onSurface)
            setTextIsSelectable(true)
        }
        box.addView(c, LinearLayout.LayoutParams(-1, -2))
    }

    private fun copyAll() {
        val sb = StringBuilder()
        for (i in 0 until box.childCount) {
            val v = box.getChildAt(i) as? TextView ?: continue
            sb.append(v.text).append('\n')
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("SonyEar Debug Log", sb.toString()))
        Toast.makeText(this, Lang.t(this, "已复制", "已複製", "Copied"), Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)

    override fun onDestroy() {
        alive = false
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
