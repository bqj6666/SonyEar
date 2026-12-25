package io.github.bqj6666.sonyear

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class DebugLogActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        val pal = ThemeUtil.Palette(this)
        val page = M3Ui.largeHeaderPageWithBack(
            this,
            pal,
            Lang.t(this, "运行日志", "執行日誌", "Runtime Logs"),
        ) { finish() }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        val tv = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(pal.onSurface)
            setTextIsSelectable(true)
            text = AppLog.snapshot().ifBlank { Lang.t(this@DebugLogActivity, "暂无日志", "暫無日誌", "No logs yet") }
        }
        body.addView(M3Ui.wrapInCard(this, pal, tv))

        val copyBtn = M3Ui.tonalButton(this, pal, Lang.t(this, "复制全部", "複製全部", "Copy all")) {
            val cm = getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("SonyEar Logs", tv.text))
            Toast.makeText(this, Lang.t(this, "已复制", "已複製", "Copied"), Toast.LENGTH_SHORT).show()
        }
        body.addView(copyBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        page.sv.addView(body)
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)
}
