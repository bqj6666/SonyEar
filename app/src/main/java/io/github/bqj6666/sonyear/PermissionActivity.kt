package io.github.bqj6666.sonyear

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class PermissionActivity : BaseActivity() {
    private lateinit var pal: ThemeUtil.Palette
    private lateinit var listContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        pal = ThemeUtil.Palette(this)
        val page = M3Ui.largeHeaderPageWithBack(
            this,
            pal,
            Lang.t(this, "检查权限", "檢查權限", "Permissions"),
        ) { finish() }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listContainer)

        val recheck = M3Ui.tonalButton(this, pal, Lang.t(this, "重新检查", "重新檢查", "Recheck")) {
            EnvProbe.retryHookProbe()
            reload()
        }
        body.addView(recheck, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })

        page.sv.addView(body)
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
    }

    private val loading = java.util.concurrent.atomic.AtomicBoolean(false)

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun reload() {
        if (!loading.compareAndSet(false, true)) return
        listContainer.removeAllViews()
        listContainer.addView(M3Ui.loadingRow(this, pal, Lang.t(this, "检查中…", "檢查中…", "Checking…")))
        Thread {
            val items = try {
                PermissionChecker.checkAll(this)
            } finally {
                loading.set(false)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                listContainer.removeAllViews()
                val reqRows = items.filter { it.required }.map { buildRow(it) }
                val optRows = items.filter { !it.required }.map { buildRow(it) }
                listContainer.addView(M3Ui.sectionTitle(this, pal, Lang.t(this, "必要", "必要", "Required")))
                listContainer.addView(M3Ui.groupCard(this, pal, *reqRows.toTypedArray()))
                listContainer.addView(M3Ui.sectionTitle(this, pal, Lang.t(this, "可选增强", "可選增強", "Optional")))
                listContainer.addView(M3Ui.groupCard(this, pal, *optRows.toTypedArray()))
            }
        }.start()
    }

    private fun buildRow(item: PermissionChecker.Item): View {
        val statusIcon = ImageView(this).apply {
            setImageResource(if (item.ok) R.drawable.ic_check else R.drawable.ic_warning)
            setColorFilter(if (item.ok) pal.primary else pal.error)
        }
        val click = when (item.action) {
            PermissionChecker.ACTION_RUNTIME -> Runnable { requestRuntime(item.requestCode) }
            PermissionChecker.ACTION_BATTERY -> Runnable { KeepAlive.requestWhitelist(this) }
            PermissionChecker.ACTION_ROOT_RECHECK -> Runnable {
                EnvProbe.retryHookProbe()
                reload()
            }
            else -> null
        }
        return M3Ui.listRow(this, pal, 0, item.name, item.detail, statusIcon, click).also {
            it.layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
    }

    private fun requestRuntime(code: Int) {
        if (code == 1 && Build.VERSION.SDK_INT >= 31) {
            requestPermissions(
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                101,
            )
        } else if (code == 2 && Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        reload()
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)
}
