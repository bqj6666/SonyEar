package io.github.bqj6666.sonyear

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Manual Sony device list (paired + discovered via BLE scan) to connect/disconnect Tandem directly.
 */
@SuppressLint("MissingPermission")
class ManualConnectActivity : BaseActivity() {
    private lateinit var pal: ThemeUtil.Palette
    private lateinit var listBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        pal = ThemeUtil.Palette(this)
        SonyEngineManager.ensureStarted(this)

        val page = M3Ui.largeHeaderPageWithBack(
            this,
            pal,
            Lang.t(this, "手动连接", "手動連線", "Manual Connect"),
        ) { finish() }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        val scanRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scanRow.addView(
            M3Ui.filledButton(this, pal, Lang.t(this, "扫描 Sony 设备", "掃描 Sony 裝置", "Scan Sony devices")) {
                SonyEngineManager.startScan()
                Toast.makeText(this, Lang.t(this, "已开始扫描…", "已開始掃描…", "Scanning…"), Toast.LENGTH_SHORT).show()
                render()
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) },
        )
        scanRow.addView(
            M3Ui.tonalButton(this, pal, Lang.t(this, "刷新列表", "重新整理", "Refresh")) {
                render()
            },
            LinearLayout.LayoutParams(-2, -2),
        )
        body.addView(scanRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listBox)

        page.sv.addView(body)
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
        render()
    }

    private val stateReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            render()
        }
    }

    override fun onResume() {
        super.onResume()
        val filter = android.content.IntentFilter(SonyEngineManager.ACTION_STATE_UPDATED)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(stateReceiver, filter)
        }
        render()
    }

    override fun onPause() {
        runCatching { unregisterReceiver(stateReceiver) }
        super.onPause()
    }

    override fun onDestroy() {
        SonyEngineManager.stopScan()
        super.onDestroy()
    }

    private fun render() {
        listBox.removeAllViews()
        val st = SonyEngineManager.state.value
        val curAddr = st.connectedDevice?.address?.uppercase()

        val paired = runCatching {
            val bm = getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager
            bm?.adapter?.bondedDevices.orEmpty().filter { SonyDeviceMatcher.isSony(it) }
        }.getOrDefault(emptyList())

        val seen = LinkedHashMap<String, Pair<String, String>>()
        paired.forEach { d ->
            val name = runCatching { d.name }.getOrNull() ?: "Sony Headphones"
            seen[d.address.uppercase()] = name to d.address
        }
        st.discoveredDevices.forEach { d ->
            seen.putIfAbsent(d.address.uppercase(), d.name.ifBlank { "Sony Headphones" } to d.address)
        }

        if (seen.isEmpty()) {
            val empty = TextView(this).apply {
                text = Lang.t(
                    this@ManualConnectActivity,
                    "未发现已配对或广播中的 Sony 耳机。请先在系统蓝牙配对或点击上方扫描。",
                    "未發現已配對或廣播中的 Sony 耳機。請先在系統藍牙配對或點擊上方掃描。",
                    "No paired or advertising Sony headphones found. Pair in Bluetooth settings or tap Scan.",
                )
                textSize = 14f
                setTextColor(pal.onVariant)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }
            listBox.addView(M3Ui.wrapInCard(this, pal, empty))
            return
        }

        val rows = ArrayList<View>()
        seen.forEach { (norm, pair) ->
            val (name, addr) = pair
            val isConnected = norm == curAddr
            val sub = if (isConnected) {
                "$addr · ${Lang.t(this, "已连接（点击断开）", "已連線（點擊中斷）", "Connected (tap to disconnect)")}"
            } else {
                "$addr · ${Lang.t(this, "点击连接", "點擊連線", "Tap to connect")}"
            }
            rows.add(
                M3Ui.listRow(
                    this,
                    pal,
                    R.drawable.ic_headphones,
                    name,
                    sub,
                    null,
                ) {
                    if (isConnected) {
                        SonyEngineManager.disconnect()
                    } else {
                        SonyEngineManager.connect(addr, name)
                        Toast.makeText(
                            this,
                            Lang.t(this, "正在连接 $name…", "正在連線 $name…", "Connecting to $name…"),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    finish()
                }
            )
        }
        listBox.addView(M3Ui.groupCard(this, pal, *rows.toTypedArray()))
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)
}
