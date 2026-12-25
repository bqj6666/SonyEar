package io.github.bqj6666.sonyear

import android.graphics.Typeface
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView

class ConnectLogActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        val pal = ThemeUtil.Palette(this)
        val page = M3Ui.largeHeaderPageWithBack(
            this,
            pal,
            Lang.t(this, "连接日志", "連線日誌", "Connection Logs"),
        ) { finish() }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        val lines = AppLog.snapshot()
            .lineSequence()
            .filter {
                it.contains("connect", ignoreCase = true) ||
                    it.contains("Tandem", ignoreCase = true) ||
                    it.contains("GATT", ignoreCase = true) ||
                    it.contains("SPP", ignoreCase = true) ||
                    it.contains("disconnect", ignoreCase = true)
            }
            .joinToString("\n")
        val tv = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(pal.onSurface)
            setTextIsSelectable(true)
            text = lines.ifBlank { Lang.t(this@ConnectLogActivity, "暂无连接记录", "暫無連線記錄", "No connection logs yet") }
        }
        body.addView(M3Ui.wrapInCard(this, pal, tv))
        page.sv.addView(body)
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)
}
