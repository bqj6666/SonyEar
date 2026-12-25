package io.github.bqj6666.sonyear

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.sonypods.data.SonyHeadphoneUiState
import dev.sonypods.device.SonyDeviceService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Connection progress & diagnostics log page.
 * - Launched from [ManualConnectActivity] with [EXTRA_TARGET_ADDR]/[EXTRA_TARGET_NAME]: streams live
 *   connection milestones from [SonyEngineManager.ACTION_STATE_UPDATED].
 * - Launched from Settings Diagnostics without target extras: displays filtered [AppLog.snapshot] entries.
 */
class ConnectLogActivity : BaseActivity() {

    companion object {
        const val EXTRA_TARGET_ADDR = "target_addr"
        const val EXTRA_TARGET_NAME = "target_name"

        private const val HISTORY_MAX_LINES = 400
        private const val POLL_INTERVAL_MS = 500L
        private const val LIVE_TIMEOUT_S = 25L
        private val APPLOG_LINE_REGEX = Regex("""^\d{4}-\d{2}-\d{2} (\d{2}:\d{2}:\d{2}\.\d{3}) \[([DIWE])\] (.*)$""")
    }

    private lateinit var pal: ThemeUtil.Palette
    private lateinit var pageScroll: ScrollView
    private lateinit var headCardWrap: BackdropBlurFrameLayout
    private lateinit var headIconBox: FrameLayout
    private lateinit var headIcon: ImageView
    private lateinit var headTitle: TextView
    private lateinit var headSub: TextView
    private lateinit var logBox: LinearLayout

    private val ui = Handler(Looper.getMainLooper())
    private val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val plainLines = ArrayList<String>()

    private var liveMode = false
    private var targetAddr = ""
    private var targetName = ""
    private var startedAt = 0L
    private var pollingFinished = false
    private var receiverRegistered = false
    @Volatile private var alive = false

    // Dedup flags for live state transitions
    private var sawLink = false
    private var lastTransportSig = ""
    private var sawProtocolReady = false
    private var sawCapabilities = false
    private var sawSuccess = false
    private var lastPermIssue = ""
    private var lastDiagSig = ""
    private val loggedWaits = HashSet<Long>()

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (liveMode && alive && !isFinishing && !isDestroyed) {
                evaluateLiveState(SonyEngineManager.state.value)
            }
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!liveMode || !alive || pollingFinished || isFinishing || isDestroyed) return
            evaluateLiveState(SonyEngineManager.state.value)
            if (!pollingFinished) ui.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.refresh(this)
        pal = ThemeUtil.Palette(this)
        SonyEngineManager.ensureStarted(this)

        targetAddr = intent.getStringExtra(EXTRA_TARGET_ADDR)?.trim().orEmpty()
        targetName = intent.getStringExtra(EXTRA_TARGET_NAME)?.trim()?.takeIf { it.isNotEmpty() } ?: "Sony Headphones"
        liveMode = targetAddr.isNotEmpty()

        val title = if (liveMode) {
            Lang.t(this, "连接过程", "連線過程", "Connection progress")
        } else {
            Lang.t(this, "连接日志", "連線日誌", "Connection Logs")
        }
        val page = M3Ui.largeHeaderPageWithBack(this, pal, title) { finish() }
        pageScroll = page.sv

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }

        // Status header card
        val headCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        headIconBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor((pal.onContainer and 0x00FFFFFF) or 0x14000000)
            }
        }
        headIcon = ImageView(this).apply {
            setImageResource(if (liveMode) R.drawable.ic_refresh else R.drawable.ic_description)
            imageTintList = ColorStateList.valueOf(pal.onContainer)
        }
        headIconBox.addView(headIcon, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        headCard.addView(headIconBox, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) })

        val headTextCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headTitle = TextView(this).apply {
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
        }
        headTextCol.addView(headTitle, LinearLayout.LayoutParams(-2, -2))
        headSub = TextView(this).apply {
            textSize = 12f
            setTextColor((pal.onSurface and 0x00FFFFFF) or 0x99000000.toInt())
            setPadding(0, dp(2), 0, 0)
        }
        headTextCol.addView(headSub, LinearLayout.LayoutParams(-2, -2))
        headCard.addView(headTextCol, LinearLayout.LayoutParams(0, -2, 1f))
        headCardWrap = M3Ui.wrapInTintedCard(this, pal, headCard, pal.container, M3Ui.RADIUS_CARD)
        body.addView(headCardWrap, LinearLayout.LayoutParams(-1, -2))

        // Refresh / Copy actions bar
        val ops = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }
        ops.addView(
            M3Ui.textActionButton(this, pal, Lang.t(this, "刷新", "重新整理", "Refresh")) {
                if (liveMode) {
                    evaluateLiveState(SonyEngineManager.state.value)
                } else {
                    loadHistoryLogs()
                }
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        ops.addView(
            M3Ui.textActionButton(this, pal, Lang.t(this, "复制", "複製", "Copy")) { copyLogs() },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        body.addView(ops, LinearLayout.LayoutParams(-1, -2))

        // Chronological timestamped log card
        logBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        body.addView(M3Ui.wrapInCard(this, pal, logBox), LinearLayout.LayoutParams(-1, -2))

        page.sv.addView(body, LinearLayout.LayoutParams(-1, -2))
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)

        alive = true
        if (liveMode) {
            startedAt = System.currentTimeMillis()
            updateHeader(
                iconRes = R.drawable.ic_refresh,
                iconTint = pal.onContainer,
                cardTint = pal.container,
                title = Lang.t(this, "正在建立连接…", "正在建立連線…", "Connecting…"),
                sub = "$targetName  ·  $targetAddr",
            )
            appendLog("I", Lang.t(this, "开始监听 Tandem 连接：", "開始監聽 Tandem 連線：", "Monitoring Tandem connection to ") + targetAddr)
            evaluateLiveState(SonyEngineManager.state.value)
        } else {
            loadHistoryLogs()
        }
    }

    override fun onResume() {
        super.onResume()
        if (liveMode && !receiverRegistered) {
            val filter = IntentFilter(SonyEngineManager.ACTION_STATE_UPDATED)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(stateReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(stateReceiver, filter)
            }
            receiverRegistered = true
        }
        if (liveMode && !pollingFinished) {
            ui.removeCallbacks(pollRunnable)
            ui.postDelayed(pollRunnable, POLL_INTERVAL_MS)
        }
    }

    override fun onPause() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(stateReceiver) }
            receiverRegistered = false
        }
        ui.removeCallbacks(pollRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        alive = false
        pollingFinished = true
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun isTargetDevice(addr: String?): Boolean {
        val candidate = addr?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return false
        val target = targetAddr.uppercase()
        return candidate == target || SonyDeviceService.sameHeadset(candidate, target)
    }

    private fun evaluateLiveState(st: SonyHeadphoneUiState) {
        val dev = st.connectedDevice
        val matchesTarget = isTargetDevice(dev?.address)
        val resolvedName = dev?.name?.takeIf { it.isNotBlank() }
            ?: st.deviceInfo.modelName?.takeIf { it.isNotBlank() }
            ?: targetName

        val permIssue = st.permissionIssue
        if (!permIssue.isNullOrBlank() && permIssue != lastPermIssue) {
            lastPermIssue = permIssue
            appendLog("E", Lang.t(this, "权限或蓝牙异常：", "權限或藍牙異常：", "Permission/Bluetooth issue: ") + permIssue)
            updateHeader(
                iconRes = R.drawable.ic_warning,
                iconTint = pal.onErrorContainer,
                cardTint = pal.errorContainer,
                title = Lang.t(this, "连接受阻", "連線受阻", "Connection blocked"),
                sub = permIssue,
            )
            pollingFinished = true
            return
        }

        val diag = st.endpointDiagnostic
        if (diag != null && (matchesTarget || dev == null || sawLink)) {
            val diagSig = "${diag.reason}|${diag.serviceLabels.joinToString(",")}"
            if (diagSig != lastDiagSig) {
                lastDiagSig = diagSig
                appendLog("E", Lang.t(this, "端点诊断：", "端點診斷：", "Endpoint diagnostic: ") + diag.reason)
                if (diag.serviceLabels.isNotEmpty()) {
                    appendLog("W", Lang.t(this, "已发现服务：", "已發現服務：", "Services: ") + diag.serviceLabels.joinToString(", "))
                }
                updateHeader(
                    iconRes = R.drawable.ic_warning,
                    iconTint = pal.onErrorContainer,
                    cardTint = pal.errorContainer,
                    title = Lang.t(this, "不支持或异常端点", "不支援或異常端點", "Unsupported endpoint"),
                    sub = diag.reason,
                )
            }
            pollingFinished = true
            return
        }

        if (matchesTarget && !sawLink) {
            sawLink = true
            appendLog("I", Lang.t(this, "链路已建立：", "鏈路已建立：", "Link established: ") + "$resolvedName (${dev?.address ?: targetAddr})")
        }

        val info = st.connectionInfo
        if (matchesTarget && info != null) {
            val sig = "${info.transport}|${info.mtu}|${info.channels.joinToString(",")}"
            if (sig != lastTransportSig) {
                lastTransportSig = sig
                val ch = if (info.channels.isNotEmpty()) info.channels.joinToString(", ") else "-"
                appendLog("I", "Transport ${info.transport} · MTU=${info.mtu} · channels=[$ch]")
            }
        }

        if (matchesTarget && st.deviceInfo.protocolReady && !sawProtocolReady) {
            sawProtocolReady = true
            val ver = st.deviceInfo.protocolVersion?.toString() ?: "?"
            appendLog("I", Lang.t(this, "Tandem 协议已就绪（v$ver）", "Tandem 協定已就緒（v$ver）", "Tandem protocol ready (v$ver)"))
        }

        if (matchesTarget && st.capabilitiesKnown && !sawCapabilities) {
            sawCapabilities = true
            appendLog("I", Lang.t(this, "已读取设备能力表", "已讀取裝置能力表", "Device capabilities loaded"))
        }

        if (matchesTarget && st.deviceInfo.protocolReady && st.capabilitiesKnown && diag == null) {
            if (!sawSuccess) {
                sawSuccess = true
                appendLog("OK", Lang.t(this, "连接成功：", "連線成功：", "Connected: ") + resolvedName)
                updateHeader(
                    iconRes = R.drawable.ic_check,
                    iconTint = pal.green,
                    cardTint = pal.container,
                    title = Lang.t(this, "已连接", "已連線", "Connected"),
                    sub = "$resolvedName  ·  ${dev?.address ?: targetAddr}",
                )
            }
            pollingFinished = true
            return
        }

        if (pollingFinished) return

        val elapsed = (System.currentTimeMillis() - startedAt) / 1000L
        if (elapsed in listOf(3L, 8L, 15L) && loggedWaits.add(elapsed)) {
            appendLog("W", Lang.t(this, "仍在等待… ", "仍在等待… ", "Still waiting… ") + "${elapsed}s")
        }
        if (elapsed >= LIVE_TIMEOUT_S) {
            when {
                matchesTarget && st.deviceInfo.protocolReady -> {
                    appendLog(
                        "OK",
                        Lang.t(
                            this,
                            "协议已就绪（能力表仍在读取）：",
                            "協定已就緒（能力表仍在讀取）：",
                            "Protocol ready (capabilities still loading): ",
                        ) + resolvedName,
                    )
                    updateHeader(
                        iconRes = R.drawable.ic_check,
                        iconTint = pal.green,
                        cardTint = pal.container,
                        title = Lang.t(this, "协议已就绪", "協定已就緒", "Protocol ready"),
                        sub = "$resolvedName  ·  ${dev?.address ?: targetAddr}",
                    )
                }
                matchesTarget -> {
                    appendLog(
                        "W",
                        Lang.t(
                            this,
                            "链路已建立，但协议或能力表仍在等待响应",
                            "鏈路已建立，但協定或能力表仍在等待回應",
                            "Link established, still waiting for Tandem protocol / capabilities",
                        ),
                    )
                    updateHeader(
                        iconRes = R.drawable.ic_warning,
                        iconTint = pal.primary,
                        cardTint = pal.container,
                        title = Lang.t(this, "等待协议响应", "等待協定回應", "Waiting for protocol"),
                        sub = "$resolvedName  ·  ${dev?.address ?: targetAddr}",
                    )
                }
                else -> {
                    appendLog(
                        "E",
                        Lang.t(
                            this,
                            "超时未建立 Tandem 链路：请确认耳机已开机、未在充电仓内且在附近",
                            "逾時未建立 Tandem 鏈路：請確認耳機已開機、未在充電盒內且在附近",
                            "Timed out waiting for Tandem link — verify headset is awake and nearby",
                        ),
                    )
                    updateHeader(
                        iconRes = R.drawable.ic_warning,
                        iconTint = pal.onErrorContainer,
                        cardTint = pal.errorContainer,
                        title = Lang.t(this, "连接超时", "連線逾時", "Connection timed out"),
                        sub = "$targetName  ·  $targetAddr",
                    )
                }
            }
            pollingFinished = true
        }
    }

    private fun loadHistoryLogs() {
        updateHeader(
            iconRes = R.drawable.ic_description,
            iconTint = pal.onContainer,
            cardTint = pal.container,
            title = Lang.t(this, "连接事件记录", "連線事件記錄", "Connection events"),
            sub = Lang.t(this, "正在读取…", "正在讀取…", "Loading…"),
        )
        logBox.removeAllViews()
        plainLines.clear()
        Thread {
            val allMatches = runCatching {
                AppLog.snapshot()
                    .lineSequence()
                    .filter { line ->
                        line.contains("connect", ignoreCase = true) ||
                            line.contains("Tandem", ignoreCase = true) ||
                            line.contains("GATT", ignoreCase = true) ||
                            line.contains("SPP", ignoreCase = true) ||
                            line.contains("disconnect", ignoreCase = true) ||
                            line.contains("PopupGate", ignoreCase = true)
                    }
                    .toList()
            }.getOrDefault(emptyList())
            val shown = allMatches.takeLast(HISTORY_MAX_LINES)
            ui.post {
                if (!alive || isFinishing || isDestroyed) return@post
                logBox.removeAllViews()
                plainLines.clear()
                val sub = if (allMatches.size > HISTORY_MAX_LINES) {
                    String.format(
                        Locale.US,
                        Lang.t(
                            this,
                            "显示最近 %d / %d 条记录",
                            "顯示最近 %d / %d 筆記錄",
                            "Showing latest %d of %d events",
                        ),
                        shown.size,
                        allMatches.size,
                    )
                } else {
                    String.format(
                        Locale.US,
                        Lang.t(
                            this,
                            "共 %d 条匹配记录",
                            "共 %d 筆符合記錄",
                            "%d matching event(s)",
                        ),
                        shown.size,
                    )
                }
                updateHeader(
                    iconRes = R.drawable.ic_description,
                    iconTint = pal.onContainer,
                    cardTint = pal.container,
                    title = Lang.t(this, "连接事件记录", "連線事件記錄", "Connection events"),
                    sub = sub,
                )
                if (shown.isEmpty()) {
                    logBox.addView(
                        TextView(this).apply {
                            text = Lang.t(this@ConnectLogActivity, "暂无连接记录", "暫無連線記錄", "No connection logs yet")
                            textSize = 13f
                            setTextColor(pal.onVariant)
                            setPadding(dp(4), dp(8), dp(4), dp(8))
                        },
                        LinearLayout.LayoutParams(-1, -2),
                    )
                    return@post
                }
                shown.forEach { raw ->
                    val match = APPLOG_LINE_REGEX.matchEntire(raw)
                    if (match != null) {
                        addLogRow(match.groupValues[1], match.groupValues[2], match.groupValues[3], raw)
                    } else {
                        addLogRow("", "I", raw, raw)
                    }
                }
                pageScroll.post { pageScroll.fullScroll(View.FOCUS_DOWN) }
            }
        }.start()
    }

    private fun updateHeader(iconRes: Int, iconTint: Int, cardTint: Int, title: String, sub: String) {
        headIcon.setImageResource(iconRes)
        headIcon.imageTintList = ColorStateList.valueOf(iconTint)
        headIconBox.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor((iconTint and 0x00FFFFFF) or 0x1A000000)
        }
        headCardWrap.frostedBaseColor = cardTint
        headCardWrap.refreshFrostedLook(pal)
        headTitle.text = title
        headSub.text = sub
    }

    private fun appendLog(level: String, msg: String) {
        val timeText = ts.format(Date())
        addLogRow(timeText, level, msg, "$timeText $level $msg")
        pageScroll.post { pageScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun addLogRow(timeText: String, level: String, msg: String, rawLine: String) {
        plainLines.add(rawLine)
        val color = when (level) {
            "OK" -> pal.green
            "E" -> pal.red
            "W" -> 0xFFFFA000.toInt()
            else -> pal.onVariant
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, dp(3))
        }
        if (timeText.isNotEmpty()) {
            row.addView(
                TextView(this).apply {
                    text = timeText
                    textSize = 10.5f
                    typeface = Typeface.MONOSPACE
                    setTextColor(pal.outline)
                },
                LinearLayout.LayoutParams(-2, -2),
            )
        }
        row.addView(
            TextView(this).apply {
                text = level.padEnd(2)
                textSize = 10.5f
                typeface = Typeface.MONOSPACE
                setTextColor(color)
            },
            LinearLayout.LayoutParams(-2, -2).apply {
                if (timeText.isNotEmpty()) marginStart = dp(6)
            },
        )
        row.addView(
            TextView(this).apply {
                text = msg
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                setTextColor(if (level == "OK" || level == "E") color else pal.onSurface)
                setTextIsSelectable(true)
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) },
        )
        logBox.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    private fun copyLogs() {
        val text = plainLines.joinToString("\n")
        val cm = getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("SonyEar Connection Log", text))
        Toast.makeText(
            this,
            Lang.t(this, "已复制", "已複製", "Copied"),
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)
}
