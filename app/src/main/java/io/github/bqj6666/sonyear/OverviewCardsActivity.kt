package io.github.bqj6666.sonyear

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Reorder and toggle visibility of Sony overview cards.
 */
class OverviewCardsActivity : BaseActivity() {
    private lateinit var pal: ThemeUtil.Palette
    private lateinit var listBox: LinearLayout
    private var order: MutableList<String> = mutableListOf()
    private var hidden: MutableSet<String> = mutableSetOf()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        pal = ThemeUtil.Palette(this)
        order = OverviewLayoutPrefs.loadOrder(this).toMutableList()
        hidden = OverviewLayoutPrefs.loadHidden(this).toMutableSet()

        val page = M3Ui.largeHeaderPageWithBack(this, pal, Lang.t(this, "管理卡片", "管理卡片", "Manage cards")) {
            finish()
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        val hint = TextView(this).apply {
            text = Lang.t(
                this@OverviewCardsActivity,
                "调整概览页卡片的显示顺序与可见性；当前耳机不支持的功能会自动隐藏。",
                "調整概覽頁卡片的顯示順序與可見性；目前耳機不支援的功能會自動隱藏。",
                "Reorder or hide overview cards. Features unsupported by the connected headset stay hidden automatically.",
            )
            textSize = 13f
            setTextColor(pal.onVariant)
            setPadding(dp(4), 0, dp(4), dp(12))
        }
        box.addView(hint)

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(listBox)

        val resetBtn = M3Ui.tonalButton(this, pal, Lang.t(this, "恢复默认布局", "恢復預設版面", "Reset layout")) {
            OverviewLayoutPrefs.reset(this)
            order = OverviewLayoutPrefs.DEFAULT_ORDER.toMutableList()
            hidden.clear()
            renderList()
        }
        box.addView(resetBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        page.sv.addView(box)
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
        renderList()
    }

    private fun renderList() {
        listBox.removeAllViews()
        val rows = ArrayList<View>(order.size)
        order.forEachIndexed { idx, id ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(58)
                setPadding(dp(14), dp(8), dp(8), dp(8))
            }
            val title = TextView(this).apply {
                text = OverviewLayoutPrefs.titleFor(this@OverviewCardsActivity, id)
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.onSurface)
            }
            row.addView(title, LinearLayout.LayoutParams(0, -2, 1f))

            val upBtn = TextView(this).apply {
                text = "↑"
                textSize = 18f
                gravity = Gravity.CENTER
                minWidth = dp(40)
                minHeight = dp(40)
                isEnabled = idx > 0
                alpha = if (idx > 0) 1f else 0.3f
                setTextColor(pal.onSurface)
                setOnClickListener {
                    order = OverviewLayoutPrefs.moveItem(order, idx, idx - 1).toMutableList()
                    OverviewLayoutPrefs.saveOrder(this@OverviewCardsActivity, order)
                    renderList()
                }
            }
            val downBtn = TextView(this).apply {
                text = "↓"
                textSize = 18f
                gravity = Gravity.CENTER
                minWidth = dp(40)
                minHeight = dp(40)
                isEnabled = idx < order.lastIndex
                alpha = if (idx < order.lastIndex) 1f else 0.3f
                setTextColor(pal.onSurface)
                setOnClickListener {
                    order = OverviewLayoutPrefs.moveItem(order, idx, idx + 1).toMutableList()
                    OverviewLayoutPrefs.saveOrder(this@OverviewCardsActivity, order)
                    renderList()
                }
            }
            row.addView(upBtn)
            row.addView(downBtn)

            val sw = MaterialSwitch(this).apply {
                isChecked = id !in hidden
                M3Ui.standardSwitch(this, pal)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) hidden.remove(id) else hidden.add(id)
                    OverviewLayoutPrefs.saveHidden(this@OverviewCardsActivity, hidden)
                }
            }
            row.addView(sw)
            rows.add(row)
        }
        listBox.addView(M3Ui.groupCard(this, pal, *rows.toTypedArray()))
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)
}
