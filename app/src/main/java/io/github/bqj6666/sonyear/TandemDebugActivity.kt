package io.github.bqj6666.sonyear

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Raw Sony Tandem TX/RX debug log viewer and HEX sender (shown when Debug mode is enabled).
 */
class TandemDebugActivity : BaseActivity() {
    private lateinit var pal: ThemeUtil.Palette
    private lateinit var logTv: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val refreshTick = object : Runnable {
        override fun run() {
            renderLogs()
            ui.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        pal = ThemeUtil.Palette(this)
        SonyEngineManager.ensureStarted(this)

        val page = M3Ui.largeHeaderPageWithBack(
            this,
            pal,
            Lang.t(this, "Tandem 原始调试", "Tandem 原始除錯", "Tandem Debug"),
        ) { finish() }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }

        val input = EditText(this).apply {
            hint = "RAW HEX (e.g. 3E 00 00 ...)"
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(pal.onSurface)
            setHintTextColor(pal.onVariant)
            setSingleLine(true)
        }
        body.addView(M3Ui.wrapInCard(this, pal, input), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(
            M3Ui.filledButton(this, pal, Lang.t(this, "发送 HEX", "傳送 HEX", "Send HEX")) {
                val hex = input.text?.toString()?.trim().orEmpty()
                if (hex.isNotEmpty()) {
                    SonyControlBridge.sendRawDebugHex(hex)
                    Toast.makeText(this, Lang.t(this, "已发送", "已傳送", "Sent"), Toast.LENGTH_SHORT).show()
                }
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) },
        )
        btnRow.addView(
            M3Ui.tonalButton(this, pal, Lang.t(this, "复制日志", "複製日誌", "Copy")) {
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Tandem Debug", logTv.text))
                Toast.makeText(this, Lang.t(this, "已复制", "已複製", "Copied"), Toast.LENGTH_SHORT).show()
            },
            LinearLayout.LayoutParams(-2, -2),
        )
        body.addView(btnRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        logTv = TextView(this).apply {
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(pal.onSurface)
            setTextIsSelectable(true)
        }
        body.addView(M3Ui.wrapInCard(this, pal, logTv))

        page.sv.addView(body)
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
        renderLogs()
    }

    override fun onResume() {
        super.onResume()
        ui.post(refreshTick)
    }

    override fun onPause() {
        ui.removeCallbacks(refreshTick)
        super.onPause()
    }

    private fun renderLogs() {
        val text = SonyEngineManager.formatDebugLogs()
        logTv.text = text.ifBlank { Lang.t(this, "暂无 Tandem TX/RX 记录", "暫無 Tandem TX/RX 記錄", "No Tandem TX/RX frames yet") }
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)
}
