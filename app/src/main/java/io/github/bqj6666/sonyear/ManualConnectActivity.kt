package io.github.bqj6666.sonyear

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.sonypods.device.SonyDeviceService

/**
 * Manual Sony device picker (paired + BLE scan) with M3 Expressive layout.
 * Tapping a disconnected device initiates a manual Tandem session and opens [ConnectLogActivity]
 * to stream live connection progress.
 */
@SuppressLint("MissingPermission")
class ManualConnectActivity : BaseActivity() {

    private companion object {
        const val REQ_BT_PERMISSIONS = 201
    }

    private data class DeviceEntry(
        val name: String,
        val address: String,
        val sourceLabel: String,
    )

    private lateinit var pal: ThemeUtil.Palette
    private lateinit var permBanner: View
    private lateinit var scanBtn: TextView
    private lateinit var scanningCard: View
    private lateinit var listBox: LinearLayout

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        pal = ThemeUtil.Palette(this)
        SonyEngineManager.ensureStarted(this)
        SonyDeviceMatcher.loadPersisted(this)

        val page = M3Ui.largeHeaderPageWithBack(
            this,
            pal,
            Lang.t(this, "手动连接设备", "手動連線裝置", "Connect a device"),
        ) { finish() }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }

        // Permission banner shown when BLUETOOTH_CONNECT or BLUETOOTH_SCAN is missing
        permBanner = buildPermissionBanner()
        body.addView(permBanner, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Action row: Scan Sony devices + Refresh
        val scanRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scanBtn = M3Ui.filledButton(
            this,
            pal,
            Lang.t(this, "扫描 Sony 设备", "掃描 Sony 裝置", "Scan Sony devices"),
        ) { onScanClicked() }
        scanRow.addView(scanBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        scanRow.addView(
            M3Ui.tonalButton(
                this,
                pal,
                Lang.t(this, "刷新列表", "重新整理", "Refresh"),
            ) { render() },
            LinearLayout.LayoutParams(-2, -2),
        )
        body.addView(scanRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val scanRowContent = M3Ui.loadingRow(
            this,
            pal,
            Lang.t(this, "正在扫描附近的 Sony 耳机…", "正在掃描附近的 Sony 耳機…", "Scanning for nearby Sony headphones…"),
        ).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        scanningCard = M3Ui.wrapInCard(this, pal, scanRowContent).apply {
            visibility = View.GONE
        }
        body.addView(scanningCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listBox, LinearLayout.LayoutParams(-1, -2))

        page.sv.addView(body)
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
        render()
    }

    private fun buildPermissionBanner(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(14), dp(14))
            setTag(R.id.m3_selectable_row, true)
            background = M3Ui.roundedPressRipple(this@ManualConnectActivity, pal, M3Ui.RADIUS_CARD, M3Ui.RADIUS_CARD)
            setOnClickListener { requestBtPermissions() }
        }
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_warning)
            imageTintList = ColorStateList.valueOf(pal.onErrorContainer)
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(
            TextView(this).apply {
                text = Lang.t(this@ManualConnectActivity, "缺少蓝牙权限", "缺少藍牙權限", "Bluetooth permission required")
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.onErrorContainer)
            },
            LinearLayout.LayoutParams(-2, -2),
        )
        col.addView(
            TextView(this).apply {
                text = Lang.t(
                    this@ManualConnectActivity,
                    "点按授予“附近的设备”权限以读取已配对耳机并扫描",
                    "點按授予「附近的裝置」權限以讀取已配對耳機並掃描",
                    "Tap to grant Nearby devices permission to list and scan",
                )
                textSize = 12f
                setTextColor(pal.onErrorContainer)
                setPadding(0, dp(2), 0, 0)
            },
            LinearLayout.LayoutParams(-2, -2),
        )
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(
            M3Ui.chevron(this, pal.onErrorContainer),
            LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(8) },
        )
        return M3Ui.wrapInTintedCard(this, pal, row, pal.errorContainer, M3Ui.RADIUS_CARD)
    }

    private fun hasBtPermissions(): Boolean =
        Build.VERSION.SDK_INT < 31 || (
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
            )

    private fun requestBtPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                ),
                REQ_BT_PERMISSIONS,
            )
        }
    }

    private fun onScanClicked() {
        if (!hasBtPermissions()) {
            requestBtPermissions()
            return
        }
        if (SonyEngineManager.state.value.isScanning) {
            SonyEngineManager.stopScan()
        } else {
            SonyEngineManager.startScan()
            Toast.makeText(
                this,
                Lang.t(this, "已开始扫描…", "已開始掃描…", "Scanning…"),
                Toast.LENGTH_SHORT,
            ).show()
        }
        render()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(SonyEngineManager.ACTION_STATE_UPDATED)
        if (Build.VERSION.SDK_INT >= 33) {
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
        val btOk = hasBtPermissions()
        permBanner.visibility = if (btOk) View.GONE else View.VISIBLE

        val st = SonyEngineManager.state.value
        scanBtn.text = if (st.isScanning) {
            Lang.t(this, "停止扫描", "停止掃描", "Stop scan")
        } else {
            Lang.t(this, "扫描 Sony 设备", "掃描 Sony 裝置", "Scan Sony devices")
        }
        scanningCard.visibility = if (btOk && st.isScanning) View.VISIBLE else View.GONE

        listBox.removeAllViews()
        listBox.addView(
            M3Ui.sectionTitle(this, pal, Lang.t(this, "Sony 设备", "Sony 裝置", "Sony devices")),
            LinearLayout.LayoutParams(-1, -2),
        )

        val curAddr = st.connectedDevice?.address?.uppercase()
        val seen = LinkedHashMap<String, DeviceEntry>()

        if (btOk) {
            val paired = runCatching {
                val bm = getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager
                bm?.adapter?.bondedDevices.orEmpty().filter { SonyDeviceMatcher.isSony(it) }
            }.getOrDefault(emptyList())

            val pairedLabel = Lang.t(this, "已配对", "已配對", "Paired")
            paired.forEach { d ->
                val name = runCatching { d.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Sony Headphones"
                seen[d.address.uppercase()] = DeviceEntry(name, d.address, pairedLabel)
            }
        }

        st.connectedDevice?.let { d ->
            val norm = d.address.uppercase()
            val label = Lang.t(this, "当前会话", "目前工作階段", "Active")
            seen.putIfAbsent(norm, DeviceEntry(d.name.ifBlank { "Sony Headphones" }, d.address, label))
        }

        st.discoveredDevices.forEach { d ->
            val norm = d.address.uppercase()
            val label = if (d.rssi != 0) "BLE · ${d.rssi} dBm" else "BLE"
            seen.putIfAbsent(norm, DeviceEntry(d.name.ifBlank { "Sony Headphones" }, d.address, label))
        }

        if (seen.isEmpty()) {
            val emptyTitle = if (btOk) {
                Lang.t(this, "未发现 Sony 耳机", "未發現 Sony 耳機", "No Sony headphones found")
            } else {
                Lang.t(this, "等待授予蓝牙权限", "等待授予藍牙權限", "Waiting for Bluetooth permission")
            }
            val emptySub = if (btOk) {
                Lang.t(
                    this,
                    "请先在系统蓝牙中配对耳机，或点击上方扫描附近的 Sony 设备",
                    "請先在系統藍牙中配對耳機，或點擊上方掃描附近的 Sony 裝置",
                    "Pair in system Bluetooth settings first, or tap Scan above",
                )
            } else {
                Lang.t(
                    this,
                    "授权后将显示已配对及广播中的 Sony 耳机",
                    "授權後將顯示已配對及廣播中的 Sony 耳機",
                    "Paired and advertising Sony headsets will appear once granted",
                )
            }
            listBox.addView(
                M3Ui.groupCard(
                    this,
                    pal,
                    M3Ui.listRow(this, pal, R.drawable.ic_bluetooth, emptyTitle, emptySub, null, null),
                ),
                LinearLayout.LayoutParams(-1, -2),
            )
            return
        }

        val rows = ArrayList<View>(seen.size)
        seen.forEach { (norm, entry) ->
            val isActiveLink = st.endpointDiagnostic == null && curAddr != null && (
                norm == curAddr || SonyDeviceService.sameHeadset(norm, curAddr)
                )
            val isReady = isActiveLink && (st.deviceInfo.protocolReady || st.capabilitiesKnown)
            val sub = if (isActiveLink) {
                "${entry.address} · ${entry.sourceLabel} · ${Lang.t(this, "点击断开", "點擊中斷", "Tap to disconnect")}"
            } else {
                "${entry.address} · ${entry.sourceLabel} · ${Lang.t(this, "点击连接", "點擊連線", "Tap to connect")}"
            }
            val trailing: View = if (isActiveLink) {
                statusChip(
                    if (isReady) Lang.t(this, "已连接", "已連線", "Connected")
                    else Lang.t(this, "连接中", "連線中", "Linking…"),
                    active = isReady,
                )
            } else {
                M3Ui.chevron(this, pal.onVariant)
            }

            rows.add(
                M3Ui.listRow(
                    this,
                    pal,
                    R.drawable.ic_headphones,
                    entry.name,
                    sub,
                    trailing,
                ) {
                    if (!hasBtPermissions()) {
                        requestBtPermissions()
                        return@listRow
                    }
                    if (isActiveLink) {
                        SonyEngineManager.disconnectManual()
                        Toast.makeText(
                            this,
                            Lang.t(this, "正在断开 ${entry.name}…", "正在中斷 ${entry.name}…", "Disconnecting ${entry.name}…"),
                            Toast.LENGTH_SHORT,
                        ).show()
                        render()
                    } else {
                        runCatching {
                            startService(
                                Intent(this, HeadsetDetectService::class.java)
                                    .setAction(HeadsetDetectService.ACTION_MANUAL_CONTROL),
                            )
                        }
                        SonyEngineManager.connectManual(entry.address, entry.name)
                        startActivity(
                            Intent(this, ConnectLogActivity::class.java)
                                .putExtra(ConnectLogActivity.EXTRA_TARGET_ADDR, entry.address)
                                .putExtra(ConnectLogActivity.EXTRA_TARGET_NAME, entry.name),
                        )
                    }
                },
            )
        }
        listBox.addView(
            M3Ui.groupCard(this, pal, *rows.toTypedArray()),
            LinearLayout.LayoutParams(-1, -2),
        )
    }

    private fun statusChip(text: String, active: Boolean): TextView = TextView(this).apply {
        this.text = text
        textSize = 11f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (active) pal.onContainer else pal.onSecondaryContainer)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (active) pal.container else pal.secondaryContainer)
        }
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)
}
