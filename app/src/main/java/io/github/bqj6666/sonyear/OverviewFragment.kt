package io.github.bqj6666.sonyear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import dev.sonypods.data.SafeListeningStatus
import dev.sonypods.data.SonyHeadphoneUiState
import dev.sonypods.headphones.HeadphoneFeature
import dev.sonypods.protocol.AssignableSettingsKey
import dev.sonypods.protocol.AssignableSettingsPreset
import dev.sonypods.protocol.ConnectionQualityMode
import dev.sonypods.protocol.DseeGeneration
import dev.sonypods.protocol.NoiseAdaptiveSensitivity
import dev.sonypods.protocol.QuickAccessServiceCatalog
import dev.sonypods.protocol.SmartTalkingDetectionSensitivity
import dev.sonypods.protocol.SmartTalkingModeOutTime

/**
 * SonyEar Overview tab:
 * - Hero status card with live Sony codec/DSEE badge, cached official model render, and refresh button
 * - Connect guide when disconnected
 * - 7 reorderable, hideable cards (OverviewLayoutPrefs), strictly capability-gated on Sony state
 */
class OverviewFragment : Fragment() {
    private lateinit var pal: ThemeUtil.Palette
    private lateinit var cardsRoot: LinearLayout
    private lateinit var connectGuide: View

    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var heroBadge: TextView
    private lateinit var heroIcon: ImageView
    private lateinit var heroIconChip: FrameLayout
    private var lastIconVer = -1
    private var lastLayoutSig = ""
    private var syncing = false
    private var isResumedVisible = false
    private var safeListeningPolling = false

    private val slotViews = HashMap<String, LinearLayout>()
    private var statusTransportTv: TextView? = null
    private var statusConnTv: TextView? = null
    private var statusBattTv: TextView? = null
    private var infoModelTv: TextView? = null
    private var infoFwTv: TextView? = null
    private var infoAddrTv: TextView? = null
    private var infoWearRow: View? = null
    private var infoWearTv: TextView? = null

    private val ancBtns = arrayOfNulls<LinearLayout>(3)
    private var ambientBox: LinearLayout? = null
    private var ambientSlider: Slider? = null
    private var ambientValTv: TextView? = null
    private var ambientVoiceRow: View? = null
    private var ambientVoiceSw: MaterialSwitch? = null
    private var windRow: View? = null
    private var windSw: MaterialSwitch? = null
    private var stcRow: View? = null
    private var stcSw: MaterialSwitch? = null
    private var stcSensRow: View? = null
    private var stcOutRow: View? = null
    private var adaptiveRow: View? = null
    private var adaptiveSw: MaterialSwitch? = null
    private var adaptiveSensRow: View? = null

    private var eqRow: View? = null
    private var eqSubTv: TextView? = null
    private var dseeRow: View? = null
    private var dseeTitleTv: TextView? = null
    private var dseeSw: MaterialSwitch? = null
    private var cqRow: View? = null
    private var cqSubTv: TextView? = null
    private var leaRow: View? = null
    private var leaSw: MaterialSwitch? = null
    private var leaAlertShowing = false

    private var multipointSw: MaterialSwitch? = null
    private var multipointPeersBox: LinearLayout? = null
    private var multipointPairRow: View? = null
    private var multipointPairSw: MaterialSwitch? = null
    private var multipointAlertShowing = false

    private var gestureBox: LinearLayout? = null
    private var lastGestureSig = ""

    private var powerOffRow: View? = null
    private var safeListenRow: View? = null
    private var safeListenTv: TextView? = null
    private var playbackRow: View? = null
    private var playbackTrackTv: TextView? = null
    private var lastPeersSig = ""

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            render(SonyEngineManager.state.value)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val act = requireActivity()
        Lang.refresh(act)
        pal = ThemeUtil.Palette(act)
        SonyEngineManager.ensureStarted(act)

        val page = M3Ui.largeHeaderPage(act, pal, "SonyEar")
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(104))
        }

        // Hero status card
        box.addView(buildHeroCard(act), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Connect guide card
        connectGuide = buildConnectGuide(act)
        box.addView(connectGuide, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Dynamic card slots container
        cardsRoot = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        box.addView(cardsRoot)

        buildCardSlots(act)
        applyLayoutOrder()

        page.sv.addView(box)
        render(SonyEngineManager.state.value)
        return page.container
    }

    override fun onResume() {
        super.onResume()
        val act = activity ?: return
        isResumedVisible = !isHidden
        val filter = IntentFilter(SonyEngineManager.ACTION_STATE_UPDATED)
        if (Build.VERSION.SDK_INT >= 33) {
            act.registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            act.registerReceiver(stateReceiver, filter)
        }
        applyLayoutOrder()
        val st = SonyEngineManager.state.value
        syncSafeListeningPoll(st)
        render(st)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        isResumedVisible = isResumed && !hidden
        syncSafeListeningPoll(SonyEngineManager.state.value)
    }

    override fun onPause() {
        isResumedVisible = false
        activity?.let { runCatching { it.unregisterReceiver(stateReceiver) } }
        syncSafeListeningPoll(SonyEngineManager.state.value)
        super.onPause()
    }

    private fun syncSafeListeningPoll(s: SonyHeadphoneUiState) {
        val want = isResumedVisible && s.connectedDevice != null &&
            SonyEngineManager.supportsFeature(s, HeadphoneFeature.SAFE_LISTENING)
        if (want && !safeListeningPolling) {
            safeListeningPolling = true
            SonyControlBridge.startSafeListeningPoll()
        } else if (!want && safeListeningPolling) {
            safeListeningPolling = false
            SonyControlBridge.stopSafeListeningPoll()
        }
    }

    private fun buildHeroCard(act: Context): View {
        val card = MaterialCardView(act).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(pal.primary)
            strokeWidth = 0
        }
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(14))
        }
        val topRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heroIconChip = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(0x33FFFFFF)
            }
            heroIcon = ImageView(act).apply {
                setImageResource(R.drawable.ic_headphones)
                setColorFilter(pal.onPrimary)
            }
            addView(heroIcon, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        }
        topRow.addView(heroIconChip, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(14) })

        val labels = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        heroTitle = TextView(act).apply {
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onPrimary)
            maxLines = 1
        }
        heroSub = TextView(act).apply {
            textSize = 13f
            setTextColor(pal.onPrimary)
            alpha = 0.85f
        }
        labels.addView(heroTitle)
        labels.addView(heroSub)
        topRow.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))

        heroBadge = TextView(act).apply {
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.primary)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(pal.onPrimary)
            }
            setPadding(dp(9), dp(4), dp(9), dp(4))
            visibility = View.GONE
        }
        topRow.addView(heroBadge)
        root.addView(topRow)

        val btnRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }
        val menuBtn = TextView(act).apply {
            text = Lang.t(act, "管理卡片", "管理卡片", "Manage cards")
            textSize = 12f
            setTextColor(pal.onPrimary)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { startActivity(Intent(act, OverviewCardsActivity::class.java)) }
        }
        val refreshBtn = TextView(act).apply {
            text = Lang.t(act, "刷新状态", "重新整理", "Refresh")
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.primary)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(pal.onPrimary)
            }
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnClickListener {
                SonyEngineManager.refreshBasics(force = true)
                Toast.makeText(act, Lang.t(act, "正在刷新…", "正在重新整理…", "Refreshing…"), Toast.LENGTH_SHORT).show()
            }
        }
        btnRow.addView(menuBtn)
        btnRow.addView(refreshBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        root.addView(btnRow)
        card.addView(root)
        return card
    }

    private fun buildConnectGuide(act: Context): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        box.addView(TextView(act).apply {
            text = Lang.t(act, "尚未连接 Sony 耳机", "尚未連線 Sony 耳機", "No Sony headphones connected")
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
        })
        box.addView(TextView(act).apply {
            text = Lang.t(
                act,
                "请连接已配对的 Sony 耳机，或点按下方按钮手动扫描连接。",
                "請連線已配對的 Sony 耳機，或點按下方按鈕手動掃描連線。",
                "Connect a paired Sony headset in Bluetooth settings or scan manually.",
            )
            textSize = 13f
            setTextColor(pal.onVariant)
            setPadding(0, dp(4), 0, dp(12))
        })
        val actions = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(
            M3Ui.filledButton(requireActivity(), pal, Lang.t(act, "蓝牙设置", "藍牙設定", "Bluetooth")) {
                runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) },
        )
        actions.addView(
            M3Ui.tonalButton(requireActivity(), pal, Lang.t(act, "手动连接", "手動連線", "Manual")) {
                startActivity(Intent(act, ManualConnectActivity::class.java))
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        box.addView(actions)
        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun buildCardSlots(act: androidx.fragment.app.FragmentActivity) {
        slotViews[OverviewLayoutPrefs.CARD_STATUS_PANEL] = wrapSlot(buildStatusCard(act))
        slotViews[OverviewLayoutPrefs.CARD_DEVICE_INFO] = wrapSlot(buildDeviceInfoCard(act))
        slotViews[OverviewLayoutPrefs.CARD_ANC_CONTROL] = wrapSlot(buildAncCard(act))
        slotViews[OverviewLayoutPrefs.CARD_SOUND_AUDIO] = wrapSlot(buildSoundAudioCard(act))
        slotViews[OverviewLayoutPrefs.CARD_MULTIPOINT] = wrapSlot(buildMultipointCard(act))
        slotViews[OverviewLayoutPrefs.CARD_TOUCH_GESTURE] = wrapSlot(buildGestureCard(act))
        slotViews[OverviewLayoutPrefs.CARD_EXTRA_FEATURES] = wrapSlot(buildExtraCard(act))
    }

    private fun wrapSlot(view: View): LinearLayout = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }

    private fun applyLayoutOrder() {
        val ctx = context ?: return
        val order = OverviewLayoutPrefs.loadOrder(ctx)
        val hidden = OverviewLayoutPrefs.loadHidden(ctx)
        val sig = OverviewLayoutPrefs.layoutSignature(order, hidden)
        if (sig == lastLayoutSig) return
        lastLayoutSig = sig
        cardsRoot.removeAllViews()
        order.forEach { id ->
            val v = slotViews[id] ?: return@forEach
            if (id !in hidden) cardsRoot.addView(v)
        }
    }

    private fun buildStatusCard(act: androidx.fragment.app.FragmentActivity): View {
        val (r1, v1) = kvRow(act, Lang.t(act, "Tandem 链路", "Tandem 鏈路", "Tandem transport"))
        statusTransportTv = v1
        val (r2, v2) = kvRow(act, Lang.t(act, "耳机连接", "耳機連線", "Connection"))
        statusConnTv = v2
        val (r3, v3) = kvRow(act, Lang.t(act, "电量", "電量", "Battery"))
        statusBattTv = v3
        return M3Ui.groupCard(act, pal, r1, r2, r3)
    }

    private fun buildDeviceInfoCard(act: androidx.fragment.app.FragmentActivity): View {
        val (r1, v1) = kvRow(act, Lang.t(act, "型号", "型號", "Model"))
        infoModelTv = v1
        val (r2, v2) = kvRow(act, Lang.t(act, "固件版本", "韌體版本", "Firmware"))
        infoFwTv = v2
        val (r3, v3) = kvRow(act, Lang.t(act, "地址", "位址", "Address"))
        infoAddrTv = v3
        val (r4, v4) = kvRow(act, Lang.t(act, "佩戴状态", "配戴狀態", "Wearing status"))
        infoWearRow = r4
        infoWearTv = v4
        return M3Ui.groupCard(act, pal, r1, r2, r3, r4)
    }

    private fun buildAncCard(act: androidx.fragment.app.FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
        }
        box.addView(TextView(act).apply {
            text = Lang.t(act, "降噪与环境声", "降噪與環境聲", "Noise Control & Ambient")
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
            setPadding(0, 0, 0, dp(12))
        })

        // 3 M3 Expressive mode buttons: Off / ANC / Ambient
        val btnRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val labels = SonyAncModel.modeNames(act)
        for (i in SonyAncModel.SUPPORTED_MODES.indices) {
            val mode = SonyAncModel.SUPPORTED_MODES[i]
            val btn = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(10), dp(6), dp(10))
                setOnClickListener { AncBridge.setAncMode(mode, "overview") }
                val iv = ImageView(act).apply {
                    tag = "m_icon"
                    setImageResource(SonyAncModel.modeIconRes(mode))
                }
                addView(iv, LinearLayout.LayoutParams(dp(24), dp(24)).apply { bottomMargin = dp(4) })
                addView(TextView(act).apply {
                    tag = "m_text"
                    text = labels[mode]
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                })
            }
            ancBtns[i] = btn
            btnRow.addView(btn, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (i < 2) marginEnd = dp(8)
            })
        }
        box.addView(btnRow)

        // Ambient sound slider (1..20) + focus on voice
        val amb = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, 0)
            visibility = View.GONE
        }
        val ambHead = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        ambHead.addView(TextView(act).apply {
            text = Lang.t(act, "环境声等级", "環境聲等級", "Ambient sound level")
            textSize = 13f
            setTextColor(pal.onSurface)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val ambVal = TextView(act).apply {
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.primary)
        }
        ambientValTv = ambVal
        ambHead.addView(ambVal)
        amb.addView(ambHead)
        val ambSlider = Slider(act).apply {
            valueFrom = 1f
            valueTo = 20f
            stepSize = 1f
            value = 10f
            addOnChangeListener { _, v, _ ->
                ambVal.text = v.toInt().toString()
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {}
                override fun onStopTrackingTouch(slider: Slider) {
                    if (!syncing) SonyControlBridge.setAmbientLevel(slider.value.toInt())
                }
            })
        }
        ambientSlider = ambSlider
        amb.addView(ambSlider)
        val (vRow, vSw) = switchRowInline(act, Lang.t(act, "关注人声", "關注人聲", "Focus on voice")) { on ->
            SonyControlBridge.setAmbientVoiceMode(on)
        }
        ambientVoiceRow = vRow
        ambientVoiceSw = vSw
        amb.addView(vRow)
        ambientBox = amb
        box.addView(amb)

        // Wind noise reduction
        val (wRow, wSw) = switchRowInline(act, Lang.t(act, "抗风噪", "抗風噪", "Wind noise reduction")) { on ->
            SonyControlBridge.setWindNoiseReduction(on)
        }
        windRow = wRow
        windSw = wSw
        box.addView(wRow)

        // Speak-to-Chat
        val (sRow, sSw) = switchRowInline(act, Lang.t(act, "智能免摘 (Speak-to-Chat)", "智慧免摘 (Speak-to-Chat)", "Speak-to-Chat")) { on ->
            SonyControlBridge.setSpeakToChatEnabled(on)
        }
        stcRow = sRow
        stcSw = sSw
        box.addView(sRow)

        val sSens = actionSubRow(act, Lang.t(act, "免摘灵敏度", "免摘靈敏度", "Detection sensitivity")) {
            val opts = SmartTalkingDetectionSensitivity.entries.filter { it != SmartTalkingDetectionSensitivity.OUT_OF_RANGE }
            showChoiceDialog(
                Lang.t(act, "免摘灵敏度", "免摘靈敏度", "Detection sensitivity"),
                opts.map { stcSensitivityLabel(act, it) }.toTypedArray(),
            ) { SonyControlBridge.setSpeakToChatSensitivity(opts[it]) }
        }
        stcSensRow = sSens
        box.addView(sSens)

        val sOut = actionSubRow(act, Lang.t(act, "恢复播放时间", "恢復播放時間", "Time to close mode")) {
            val opts = SmartTalkingModeOutTime.entries.filter { it != SmartTalkingModeOutTime.OUT_OF_RANGE }
            showChoiceDialog(
                Lang.t(act, "恢复播放时间", "恢復播放時間", "Time to close mode"),
                opts.map { stcOutTimeLabel(act, it) }.toTypedArray(),
            ) { SonyControlBridge.setSpeakToChatModeOutTime(opts[it]) }
        }
        stcOutRow = sOut
        box.addView(sOut)

        // Adaptive noise control
        val (aRow, aSw) = switchRowInline(act, Lang.t(act, "自适应降噪", "自適應降噪", "Adaptive NC")) { on ->
            SonyControlBridge.setNoiseAdaptive(on)
        }
        adaptiveRow = aRow
        adaptiveSw = aSw
        box.addView(aRow)

        val aSens = actionSubRow(act, Lang.t(act, "自适应灵敏度", "自適應靈敏度", "Adaptive sensitivity")) {
            val opts = NoiseAdaptiveSensitivity.entries.toList()
            showChoiceDialog(
                Lang.t(act, "自适应灵敏度", "自適應靈敏度", "Adaptive sensitivity"),
                opts.map { adaptiveSensitivityLabel(act, it) }.toTypedArray(),
            ) { SonyControlBridge.setNoiseAdaptiveSensitivity(opts[it]) }
        }
        adaptiveSensRow = aSens
        box.addView(aSens)

        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun buildSoundAudioCard(act: androidx.fragment.app.FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        box.addView(TextView(act).apply {
            text = Lang.t(act, "音质与连接", "音質與連線", "Sound & Connection")
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
            setPadding(0, 0, 0, dp(6))
        })

        val eq = M3Ui.listRow(
            act, pal, R.drawable.ic_eq,
            Lang.t(act, "均衡器", "等化器", "Equalizer"),
            "",
            null,
        ) { startActivity(Intent(act, EqEditorActivity::class.java)) }
        eqRow = eq
        eqSubTv = findRowSecondText(eq)
        box.addView(eq)

        val (dRow, dSw, dTitle) = switchRowWithTitle(act, "DSEE") { on ->
            SonyControlBridge.setUpscalingEnabled(on)
        }
        dseeRow = dRow
        dseeSw = dSw
        dseeTitleTv = dTitle
        box.addView(dRow)

        val cq = M3Ui.listRow(
            act, pal, R.drawable.ic_speed,
            Lang.t(act, "连接质量", "連線品質", "Connection quality"),
            "",
            null,
        ) {
            val opts = listOf(ConnectionQualityMode.SOUND_QUALITY_PRIOR, ConnectionQualityMode.CONNECTION_QUALITY_PRIOR)
            val labels = arrayOf(
                Lang.t(act, "声音质量优先", "聲音品質優先", "Priority on Sound Quality"),
                Lang.t(act, "稳定连接优先", "穩定連線優先", "Priority on Stable Connection"),
            )
            showChoiceDialog(Lang.t(act, "连接质量", "連線品質", "Connection quality"), labels) {
                SonyControlBridge.setConnectionQuality(opts[it])
            }
        }
        cqRow = cq
        cqSubTv = findRowSecondText(cq)
        box.addView(cq)

        val (lRow, lSw) = switchRowInline(act, "LE Audio (LC3)") { on ->
            SonyControlBridge.setLeAudioEnabled(on)
        }
        leaRow = lRow
        leaSw = lSw
        box.addView(lRow)

        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun buildMultipointCard(act: androidx.fragment.app.FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        box.addView(TextView(act).apply {
            text = Lang.t(act, "双设备管理", "雙裝置管理", "Multipoint")
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
            setPadding(0, 0, 0, dp(4))
        })
        val (mRow, mSw) = switchRowInline(act, Lang.t(act, "同时连接 2 台设备", "同時連線 2 台裝置", "Connect to 2 devices")) { on ->
            SonyControlBridge.setMultipointEnabled(on)
        }
        multipointSw = mSw
        box.addView(mRow)

        val (pRow, pSw) = switchRowInline(act, Lang.t(act, "配对模式", "配對模式", "Pairing mode")) { on ->
            SonyControlBridge.setMultipointPairingMode(on)
        }
        multipointPairRow = pRow
        multipointPairSw = pSw
        box.addView(pRow)

        multipointPeersBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        box.addView(multipointPeersBox)
        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun buildGestureCard(act: androidx.fragment.app.FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        box.addView(TextView(act).apply {
            text = Lang.t(act, "手势与快捷操作", "手勢與快捷操作", "Gestures & Quick Access")
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
            setPadding(0, 0, 0, dp(6))
        })
        gestureBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        box.addView(gestureBox)
        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun buildExtraCard(act: androidx.fragment.app.FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        box.addView(TextView(act).apply {
            text = Lang.t(act, "更多功能", "更多功能", "More Controls")
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
            setPadding(0, 0, 0, dp(6))
        })

        val sl = M3Ui.listRow(act, pal, R.drawable.ic_volume_up, Lang.t(act, "安全聆听", "安全聆聽", "Safe Listening"), "--", null, null)
        safeListenRow = sl
        safeListenTv = findRowSecondText(sl)
        box.addView(sl)

        val pb = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val track = TextView(act).apply {
            textSize = 13f
            setTextColor(pal.onVariant)
            maxLines = 1
        }
        playbackTrackTv = track
        pb.addView(track)
        val pBtns = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        }
        listOf(
            R.drawable.ic_skip_previous to { SonyControlBridge.playbackPrevious() },
            R.drawable.ic_play_arrow to { SonyControlBridge.playbackPlayPause() },
            R.drawable.ic_skip_next to { SonyControlBridge.playbackNext() },
        ).forEach { (icon, action) ->
            val iv = ImageView(act).apply {
                setImageResource(icon)
                setColorFilter(pal.primary)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener { action() }
            }
            pBtns.addView(iv, LinearLayout.LayoutParams(dp(48), dp(40)).apply { marginEnd = dp(8) })
        }
        pb.addView(pBtns)
        playbackRow = pb
        box.addView(pb)

        val off = M3Ui.listRow(
            act, pal, R.drawable.ic_power_off,
            Lang.t(act, "耳机关机", "耳機關機", "Power off headset"),
            Lang.t(act, "向耳机发送 USER_POWER_OFF 指令", "向耳機傳送 USER_POWER_OFF 指令", "Send USER_POWER_OFF command"),
            null,
        ) {
            M3Blur.showAlertDialog(
                MaterialAlertDialogBuilder(act)
                    .setTitle(Lang.t(act, "确认关机？", "確認關機？", "Power off headset?"))
                    .setMessage(Lang.t(act, "耳机将立即关闭电源。", "耳機將立即關閉電源。", "The headset will power off immediately."))
                    .setNegativeButton(Lang.t(act, "取消", "取消", "Cancel"), null)
                    .setPositiveButton(Lang.t(act, "关机", "關機", "Power off")) { _, _ ->
                        SonyControlBridge.powerOff()
                    },
                pal,
            )
        }
        powerOffRow = off
        box.addView(off)

        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun render(s: SonyHeadphoneUiState) {
        val ctx = context ?: return
        val dev = s.connectedDevice
        val connected = dev != null
        val capsKnown = s.capabilitiesKnown

        // Hero card
        if (connected) {
            heroTitle.text = dev.name.ifBlank { s.deviceInfo.modelName ?: "Sony Headphones" }
            heroSub.text = BatteryStore.formatSummary(ctx, dev.address)
            val codec = s.soundQualityState.codec?.name?.takeIf { it != "OTHER" && it != "UNSETTLED" }
            val dseeTag = if (s.soundQualityState.dseeActive) " · DSEE" else ""
            if (codec != null) {
                heroBadge.text = codec + dseeTag
                heroBadge.visibility = View.VISIBLE
            } else if (s.soundQualityState.dseeActive) {
                heroBadge.text = "DSEE"
                heroBadge.visibility = View.VISIBLE
            } else {
                heroBadge.visibility = View.GONE
            }
            val iconVer = IconStore.version(ctx)
            if (iconVer != lastIconVer) {
                lastIconVer = iconVer
                val f = IconStore.effectiveFile(ctx)
                val bmp = f?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
                if (bmp != null) {
                    heroIcon.setImageBitmap(bmp)
                    heroIcon.clearColorFilter()
                } else {
                    heroIcon.setImageResource(R.drawable.ic_headphones)
                    heroIcon.setColorFilter(pal.onPrimary)
                }
            }
        } else {
            heroTitle.text = Lang.t(ctx, "耳机未连接", "耳機未連線", "Disconnected")
            heroSub.text = if (KeepAlive.enabled(ctx)) {
                Lang.t(ctx, "等待 Sony 耳机连接…", "等待 Sony 耳機連線…", "Waiting for Sony headphones…")
            } else {
                Lang.t(ctx, "后台监听已关闭", "背景監聽已關閉", "Background monitor off")
            }
            heroBadge.visibility = View.GONE
            heroIcon.setImageResource(R.drawable.ic_headphones)
            heroIcon.setColorFilter(pal.onPrimary)
            lastIconVer = -1
        }

        connectGuide.visibility = if (connected) View.GONE else View.VISIBLE

        // Status card
        statusTransportTv?.text = s.connectionInfo?.transport ?: "--"
        statusConnTv?.text = if (connected) {
            if (capsKnown) Lang.t(ctx, "已就绪", "已就緒", "Ready")
            else Lang.t(ctx, "探测能力中…", "探測能力中…", "Probing…")
        } else Lang.t(ctx, "未连接", "未連線", "Disconnected")
        statusBattTv?.text = if (connected) BatteryStore.formatSummary(ctx, dev.address) else "--"

        // Device info card
        val hidden = OverviewLayoutPrefs.loadHidden(ctx)
        slotViews[OverviewLayoutPrefs.CARD_DEVICE_INFO]?.visibility =
            if (connected && OverviewLayoutPrefs.CARD_DEVICE_INFO !in hidden) View.VISIBLE else View.GONE
        infoModelTv?.text = s.deviceInfo.modelName ?: dev?.name ?: "--"
        infoFwTv?.text = s.deviceInfo.firmwareVersion ?: "--"
        infoAddrTv?.text = dev?.address ?: "--"
        val wear = s.wearingState.status?.takeIf { it.isNotBlank() }
        infoWearRow?.visibility = if (wear != null) View.VISIBLE else View.GONE
        infoWearTv?.text = wear ?: ""

        syncing = true
        try {
            // ANC card
            val hasAnc = connected && capsKnown && SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_CONTROL)
            slotViews[OverviewLayoutPrefs.CARD_ANC_CONTROL]?.visibility =
                if (hasAnc && OverviewLayoutPrefs.CARD_ANC_CONTROL !in hidden) View.VISIBLE else View.GONE
            if (hasAnc) {
                val curMode = SonyAncModel.toUiMode(s.noiseControlState.controlMode)
                for (i in SonyAncModel.SUPPORTED_MODES.indices) {
                    val mode = SonyAncModel.SUPPORTED_MODES[i]
                    val active = mode == curMode
                    val btn = ancBtns[i] ?: continue
                    btn.background = GradientDrawable().apply {
                        cornerRadius = dp(if (active) 24 else 14).toFloat()
                        setColor(if (active) pal.primary else pal.container)
                    }
                    val fg = if (active) pal.onPrimary else pal.onContainer
                    btn.findViewWithTag<ImageView>("m_icon")?.imageTintList = ColorStateList.valueOf(fg)
                    btn.findViewWithTag<TextView>("m_text")?.setTextColor(fg)
                }
                val isAmb = curMode == SonyAncModel.UI_MODE_AMBIENT
                ambientBox?.visibility = if (isAmb) View.VISIBLE else View.GONE
                val lvl = (s.noiseControlState.ambientLevel ?: 10).coerceIn(1, 20)
                ambientSlider?.value = lvl.toFloat()
                ambientValTv?.text = lvl.toString()
                ambientVoiceRow?.visibility =
                    if (SonyEngineManager.supportsFeature(s, HeadphoneFeature.AMBIENT_VOICE_MODE)) View.VISIBLE else View.GONE
                ambientVoiceSw?.isChecked = s.noiseControlState.ambientVoiceMode

                val windSup = s.connectedProfile?.capabilities?.supportsWindNoiseReduction == true
                windRow?.visibility = if (windSup) View.VISIBLE else View.GONE
                windSw?.isChecked = s.noiseControlState.windNoiseReduction

                val stcSup = SonyEngineManager.supportsFeature(s, HeadphoneFeature.SPEAK_TO_CHAT)
                stcRow?.visibility = if (stcSup) View.VISIBLE else View.GONE
                stcSw?.isChecked = s.speakToChatState.enabled
                stcSensRow?.visibility = if (stcSup && s.speakToChatState.enabled) View.VISIBLE else View.GONE
                stcOutRow?.visibility = if (stcSup && s.speakToChatState.enabled) View.VISIBLE else View.GONE

                val adpSup = SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_ADAPTIVE)
                adaptiveRow?.visibility = if (adpSup) View.VISIBLE else View.GONE
                adaptiveSw?.isChecked = s.noiseControlState.noiseAdaptiveEnabled
                adaptiveSensRow?.visibility = if (adpSup && s.noiseControlState.noiseAdaptiveEnabled) View.VISIBLE else View.GONE
            }

            // Sound & Audio card
            val hasEq = SonyEngineManager.supportsFeature(s, HeadphoneFeature.EQ)
            val hasDsee = SonyEngineManager.supportsFeature(s, HeadphoneFeature.UPSCALING)
            val hasCq = SonyEngineManager.supportsFeature(s, HeadphoneFeature.CONNECTION_QUALITY)
            val hasLea = SonyEngineManager.supportsFeature(s, HeadphoneFeature.LEA_STATUS) &&
                s.connectedProfile?.capabilities?.lea?.controlSupported == true
            val showAudio = connected && capsKnown && (hasEq || hasDsee || hasCq || hasLea)
            slotViews[OverviewLayoutPrefs.CARD_SOUND_AUDIO]?.visibility =
                if (showAudio && OverviewLayoutPrefs.CARD_SOUND_AUDIO !in hidden) View.VISIBLE else View.GONE
            eqRow?.visibility = if (hasEq) View.VISIBLE else View.GONE
            eqSubTv?.text = EqPresetNames.label(ctx, s.eqState.preset)
            dseeRow?.visibility = if (hasDsee) View.VISIBLE else View.GONE
            dseeTitleTv?.text = when (s.soundQualityState.dseeGeneration) {
                DseeGeneration.DSEE_HX -> "DSEE HX"
                DseeGeneration.DSEE_HX_AI -> "DSEE Extreme"
                DseeGeneration.DSEE_ULTIMATE -> "DSEE Ultimate"
                DseeGeneration.DSEE, null -> "DSEE"
            }
            dseeSw?.isChecked = s.upscalingEnabled == true
            cqRow?.visibility = if (hasCq) View.VISIBLE else View.GONE
            cqRow?.isEnabled = !s.connectionQualitySwitching && s.connectionQualityEnabled != false
            cqRow?.alpha = if (s.connectionQualitySwitching || s.connectionQualityEnabled == false) 0.5f else 1f
            cqSubTv?.text = when (s.connectionQualityMode) {
                ConnectionQualityMode.SOUND_QUALITY_PRIOR -> Lang.t(ctx, "声音质量优先", "聲音品質優先", "Sound quality")
                ConnectionQualityMode.CONNECTION_QUALITY_PRIOR -> Lang.t(ctx, "稳定连接优先", "穩定連線優先", "Stable connection")
                ConnectionQualityMode.LOW_LATENCY_PRIOR_BETA -> Lang.t(ctx, "低延迟", "低延遲", "Low latency")
                null -> "--"
            }
            leaRow?.visibility = if (hasLea) View.VISIBLE else View.GONE
            leaSw?.isChecked = s.leaState.enabled?.contains("ENABLE", ignoreCase = true) == true
            if (s.leAudioPendingAlert != null && !leaAlertShowing) {
                leaAlertShowing = true
                showConfirmDialog(
                    Lang.t(ctx, "切换 LE Audio？", "切換 LE Audio？", "Switch LE Audio?"),
                    Lang.t(ctx, "切换连接模式可能会导致耳机短暂断开重连。", "切換連線模式可能會導致耳機短暫中斷重連。", "Changing LE Audio mode may temporarily reconnect your headset."),
                    onConfirm = { SonyControlBridge.replyLeAudioAlert(true) },
                    onCancel = { SonyControlBridge.replyLeAudioAlert(false) },
                    onDismiss = { leaAlertShowing = false },
                )
            }

            // Multipoint card
            val hasMp = connected && capsKnown &&
                (SonyEngineManager.supportsFeature(s, HeadphoneFeature.MULTIPOINT) || s.multipointState.supported)
            slotViews[OverviewLayoutPrefs.CARD_MULTIPOINT]?.visibility =
                if (hasMp && OverviewLayoutPrefs.CARD_MULTIPOINT !in hidden) View.VISIBLE else View.GONE
            if (hasMp) {
                val mp = s.multipointState
                val mpOn = mp.pendingMultipointToggle ?: mp.multipointEnabled ?: mp.enabled ?: false
                multipointSw?.isChecked = mpOn
                multipointPairRow?.visibility = if (mp.supported) View.VISIBLE else View.GONE
                multipointPairSw?.isChecked = mp.pairingMode
                if (mp.pendingAlertMessageType != null && !multipointAlertShowing) {
                    multipointAlertShowing = true
                    showConfirmDialog(
                        Lang.t(ctx, "确认双设备变更？", "確認雙裝置變更？", "Confirm multipoint change?"),
                        Lang.t(ctx, "耳机需要确认此多点连接设置变更。", "耳機需要確認此多點連線設定變更。", "Your headset requires confirmation for this multipoint change."),
                        onConfirm = { SonyControlBridge.replyMultipointAlert(true) },
                        onCancel = { SonyControlBridge.replyMultipointAlert(false) },
                        onDismiss = { multipointAlertShowing = false },
                    )
                }
                val peerSig = mp.connectedDevices.joinToString("|") { "${it.address}:${it.name}:${it.connectedStatus}" }
                if (peerSig != lastPeersSig) {
                    lastPeersSig = peerSig
                    multipointPeersBox?.removeAllViews()
                    mp.connectedDevices.forEach { peer ->
                        val row = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(0, dp(6), 0, dp(6))
                        }
                        row.addView(TextView(ctx).apply {
                            text = peer.name.ifBlank { peer.address }
                            textSize = 13f
                            setTextColor(pal.onSurface)
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                        row.addView(
                            M3Ui.textActionButton(ctx, pal, Lang.t(ctx, "断开", "中斷", "Disconnect")) {
                                SonyControlBridge.disconnectMultipointDevice(peer.address)
                            }
                        )
                        multipointPeersBox?.addView(row)
                    }
                }
            }

            // Gestures & Quick Access card
            val keys = s.gestureOperationsState.uiKeys()
            val qa = s.quickAccessState.actions
            val hasGesture = connected && capsKnown && (keys.isNotEmpty() || qa.isNotEmpty())
            slotViews[OverviewLayoutPrefs.CARD_TOUCH_GESTURE]?.visibility =
                if (hasGesture && OverviewLayoutPrefs.CARD_TOUCH_GESTURE !in hidden) View.VISIBLE else View.GONE
            if (hasGesture) {
                val gSig = keys.joinToString("|") { "${it.key.name}:${it.currentPreset.name}" } +
                    "#" + qa.joinToString("|") { "${it.action.name}:${it.currentFunctionCode}" }
                if (gSig != lastGestureSig) {
                    lastGestureSig = gSig
                    gestureBox?.removeAllViews()
                    keys.forEach { k ->
                        val keyTitle = gestureKeyLabel(ctx, k.key)
                        val presetTitle = gesturePresetLabel(ctx, k.currentPreset)
                        val row = actionSubRow(
                            requireActivity(),
                            "$keyTitle · $presetTitle",
                        ) {
                            val opts = k.availablePresets
                            showChoiceDialog(
                                keyTitle,
                                opts.map { gesturePresetLabel(ctx, it) }.toTypedArray(),
                            ) { SonyControlBridge.setGesturePreset(k.key.code.toInt(), opts[it].code.toInt()) }
                        }
                        gestureBox?.addView(row)
                    }
                    qa.forEachIndexed { idx, a ->
                        val curCode = a.currentFunctionCode ?: a.defaultFunctionCode
                        val row = actionSubRow(
                            requireActivity(),
                            "${Lang.t(ctx, "快捷访问", "快速存取", "Quick Access")} (${a.action.name}) · ${quickAccessLabel(ctx, curCode)}",
                        ) {
                            val codes = QuickAccessServiceCatalog.candidates(
                                a.availableFunctionCodes,
                                a.currentFunctionCode,
                                a.defaultFunctionCode,
                            )
                            if (codes.isNotEmpty()) {
                                showChoiceDialog(
                                    Lang.t(ctx, "快捷访问", "快速存取", "Quick Access"),
                                    codes.map { quickAccessLabel(ctx, it) }.toTypedArray(),
                                ) { SonyControlBridge.setQuickAccessFunction(idx, codes[it]) }
                            }
                        }
                        gestureBox?.addView(row)
                    }
                }
            }

            // Extra features card
            val hasPowerOff = SonyEngineManager.supportsFeature(s, HeadphoneFeature.POWER_OFF)
            val hasSl = SonyEngineManager.supportsFeature(s, HeadphoneFeature.SAFE_LISTENING)
            val hasPb = SonyEngineManager.supportsFeature(s, HeadphoneFeature.PLAYBACK_CONTROL)
            val showExtra = connected && capsKnown && (hasPowerOff || hasSl || hasPb)
            slotViews[OverviewLayoutPrefs.CARD_EXTRA_FEATURES]?.visibility =
                if (showExtra && OverviewLayoutPrefs.CARD_EXTRA_FEATURES !in hidden) View.VISIBLE else View.GONE
            powerOffRow?.visibility = if (hasPowerOff) View.VISIBLE else View.GONE
            safeListenRow?.visibility = if (hasSl) View.VISIBLE else View.GONE
            safeListenTv?.text = s.safeListeningState.levelDb?.let { "$it dB" }
                ?: safeListeningStatusLabel(ctx, s.safeListeningState.status)
            playbackRow?.visibility = if (hasPb) View.VISIBLE else View.GONE
            playbackTrackTv?.text = s.playbackState.track?.takeIf { it.isNotBlank() } ?: Lang.t(ctx, "媒体控制", "媒體控制", "Media control")
            syncSafeListeningPoll(s)
        } finally {
            syncing = false
        }
    }

    private fun kvRow(act: Context, label: String): Pair<LinearLayout, TextView> {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        row.addView(TextView(act).apply {
            text = label
            textSize = 14f
            setTextColor(pal.onVariant)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val value = TextView(act).apply {
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
            gravity = Gravity.END
        }
        row.addView(value)
        return row to value
    }

    private fun switchRowInline(
        act: Context,
        title: String,
        onToggle: (Boolean) -> Unit,
    ): Pair<LinearLayout, MaterialSwitch> {
        val (r, sw, _) = switchRowWithTitle(act, title, onToggle)
        return r to sw
    }

    private fun switchRowWithTitle(
        act: Context,
        title: String,
        onToggle: (Boolean) -> Unit,
    ): Triple<LinearLayout, MaterialSwitch, TextView> {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50)
            setPadding(0, dp(2), 0, dp(2))
        }
        val tv = TextView(act).apply {
            text = title
            textSize = 14f
            setTextColor(pal.onSurface)
        }
        row.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = MaterialSwitch(act).apply {
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { _, checked ->
                if (!syncing) onToggle(checked)
            }
        }
        row.setOnClickListener { if (sw.isEnabled) sw.toggle() }
        row.addView(sw)
        return Triple(row, sw, tv)
    }

    private fun actionSubRow(act: Context, label: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            setOnClickListener { onClick() }
            addView(TextView(act).apply {
                text = label
                textSize = 13f
                setTextColor(pal.primary)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun showChoiceDialog(title: String, items: Array<String>, onPick: (Int) -> Unit) {
        val act = activity ?: return
        M3Blur.showAlertDialog(
            MaterialAlertDialogBuilder(act)
                .setTitle(title)
                .setItems(items) { _, idx -> onPick(idx) },
            pal,
        )
    }

    private fun showConfirmDialog(
        title: String,
        msg: String,
        onConfirm: () -> Unit,
        onCancel: () -> Unit,
        onDismiss: () -> Unit = {},
    ) {
        val act = activity ?: return
        var decided = false
        val dlg = M3Blur.showAlertDialog(
            MaterialAlertDialogBuilder(act)
                .setTitle(title)
                .setMessage(msg)
                .setNegativeButton(Lang.t(act, "取消", "取消", "Cancel")) { _, _ ->
                    decided = true
                    onCancel()
                }
                .setPositiveButton(Lang.t(act, "确认", "確認", "Confirm")) { _, _ ->
                    decided = true
                    onConfirm()
                },
            pal,
        )
        dlg.setOnDismissListener {
            if (!decided) onCancel()
            onDismiss()
        }
    }

    private fun stcSensitivityLabel(ctx: Context, s: SmartTalkingDetectionSensitivity): String = when (s) {
        SmartTalkingDetectionSensitivity.AUTO -> Lang.t(ctx, "自动", "自動", "Auto")
        SmartTalkingDetectionSensitivity.HIGH -> Lang.t(ctx, "高灵敏度", "高靈敏度", "High")
        SmartTalkingDetectionSensitivity.LOW -> Lang.t(ctx, "低灵敏度", "低靈敏度", "Low")
        SmartTalkingDetectionSensitivity.OUT_OF_RANGE -> "--"
    }

    private fun stcOutTimeLabel(ctx: Context, t: SmartTalkingModeOutTime): String = when (t) {
        SmartTalkingModeOutTime.FAST -> Lang.t(ctx, "短（约 5 秒）", "短（約 5 秒）", "Short (~5s)")
        SmartTalkingModeOutTime.MID -> Lang.t(ctx, "中（约 15 秒）", "中（約 15 秒）", "Standard (~15s)")
        SmartTalkingModeOutTime.SLOW -> Lang.t(ctx, "长（约 30 秒）", "長（約 30 秒）", "Long (~30s)")
        SmartTalkingModeOutTime.NONE -> Lang.t(ctx, "不自动关闭", "不自動關閉", "Do not close automatically")
        SmartTalkingModeOutTime.OUT_OF_RANGE -> "--"
    }

    private fun adaptiveSensitivityLabel(ctx: Context, s: NoiseAdaptiveSensitivity): String = when (s) {
        NoiseAdaptiveSensitivity.STANDARD -> Lang.t(ctx, "标准", "標準", "Standard")
        NoiseAdaptiveSensitivity.HIGH -> Lang.t(ctx, "高", "高", "High")
        NoiseAdaptiveSensitivity.LOW -> Lang.t(ctx, "低", "低", "Low")
    }

    private fun gestureKeyLabel(ctx: Context, key: AssignableSettingsKey): String = when (key) {
        AssignableSettingsKey.LEFT_SIDE -> Lang.t(ctx, "左耳", "左耳", "Left")
        AssignableSettingsKey.RIGHT_SIDE -> Lang.t(ctx, "右耳", "右耳", "Right")
        AssignableSettingsKey.CUSTOM -> Lang.t(ctx, "自定义键", "自訂鍵", "Custom")
        AssignableSettingsKey.C -> "C"
        AssignableSettingsKey.NC_AMB_KEY,
        AssignableSettingsKey.NC_AMBIENT_KEY,
        -> Lang.t(ctx, "NC/AMB 键", "NC/AMB 鍵", "NC/AMB")
        AssignableSettingsKey.OUT_OF_RANGE -> key.name
    }

    private fun gesturePresetLabel(ctx: Context, preset: AssignableSettingsPreset): String = when (preset) {
        AssignableSettingsPreset.AMBIENT_SOUND_CONTROL -> Lang.t(ctx, "环境声控制", "環境聲控制", "Ambient Sound Control")
        AssignableSettingsPreset.AMBIENT_SOUND_CONTROL_MIC -> Lang.t(ctx, "环境声 / 麦克风", "環境聲 / 麥克風", "Ambient / Mic")
        AssignableSettingsPreset.AMBIENT_SOUND_CONTROL_LISTENING_MODE -> Lang.t(ctx, "环境声 / 聆听模式", "環境聲 / 聆聽模式", "Ambient / Listening Mode")
        AssignableSettingsPreset.AMBIENT_SOUND_CONTROL_QUICK_ACCESS,
        AssignableSettingsPreset.AMBIENT_SOUND_CONTROL_QUICK_ACCESS_BT_CLASSIC_ONLY,
        -> Lang.t(ctx, "环境声 / 快捷访问", "環境聲 / 快速存取", "Ambient / Quick Access")
        AssignableSettingsPreset.VOLUME_CONTROL -> Lang.t(ctx, "音量控制", "音量控制", "Volume Control")
        AssignableSettingsPreset.PLAYBACK_CONTROL,
        AssignableSettingsPreset.PLAYBACK_CONTROL_VOICE_ASSISTANT_LIMITATION,
        -> Lang.t(ctx, "播放控制", "播放控制", "Playback Control")
        AssignableSettingsPreset.TRACK_CONTROL -> Lang.t(ctx, "切歌控制", "切歌控制", "Track Control")
        AssignableSettingsPreset.VOICE_RECOGNITION -> Lang.t(ctx, "语音助手", "語音助理", "Voice Assistant")
        AssignableSettingsPreset.GOOGLE_ASSIST,
        AssignableSettingsPreset.GOOGLE_ASSISTANT_BT_CLASSIC_ONLY,
        -> "Google Assistant"
        AssignableSettingsPreset.AMAZON_ALEXA,
        AssignableSettingsPreset.AMAZON_ALEXA_BT_CLASSIC_ONLY,
        -> "Amazon Alexa"
        AssignableSettingsPreset.TENCENT_XIAOWEI,
        AssignableSettingsPreset.TENCENT_XIAOWEI_Q_MSC,
        AssignableSettingsPreset.TENCENT_XIAOWEI_BT_CLASSIC_ONLY,
        AssignableSettingsPreset.TENCENT_XIAOWEI_Q_MSC_BT_CLASSIC_ONLY,
        -> Lang.t(ctx, "腾讯小微", "騰訊小微", "Tencent Xiaowei")
        AssignableSettingsPreset.QUICK_ACCESS,
        AssignableSettingsPreset.QUICK_ACCESS_BT_CLASSIC_ONLY,
        -> Lang.t(ctx, "快捷访问", "快速存取", "Quick Access")
        AssignableSettingsPreset.LISTENING_MODE_QUICK_ACCESS -> Lang.t(ctx, "聆听模式 / 快捷访问", "聆聽模式 / 快速存取", "Listening Mode / Quick Access")
        AssignableSettingsPreset.TEAMS -> "Microsoft Teams"
        AssignableSettingsPreset.CHAT_MIX -> "Chat Mix"
        AssignableSettingsPreset.NO_FUNCTION -> Lang.t(ctx, "未分配", "未分配", "Not assigned")
        else -> preset.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    private fun quickAccessLabel(ctx: Context, code: Int): String {
        val resId = QuickAccessServiceCatalog.nameRes(code)
        return if (resId != null) ctx.getString(resId) else ctx.getString(R.string.qa_service_unknown_fmt, code)
    }

    private fun safeListeningStatusLabel(ctx: Context, status: SafeListeningStatus): String = when (status) {
        SafeListeningStatus.VALID -> Lang.t(ctx, "测量中", "測量中", "Measuring")
        SafeListeningStatus.NOT_PLAYING -> Lang.t(ctx, "未播放", "未播放", "Not playing")
        SafeListeningStatus.IN_CALL -> Lang.t(ctx, "通话中", "通話中", "In call")
        SafeListeningStatus.DETACHED -> Lang.t(ctx, "未佩戴", "未配戴", "Not worn")
        SafeListeningStatus.ROOT_REQUIRED -> Lang.t(ctx, "需要权限", "需要權限", "Unavailable")
        SafeListeningStatus.UNKNOWN -> "--"
    }

    private fun findRowSecondText(row: View): TextView? {
        if (row !is ViewGroup) return null
        val tvs = ArrayList<TextView>()
        fun walk(v: View) {
            if (v is TextView) tvs.add(v)
            else if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(row)
        return tvs.getOrNull(1)
    }

    private fun dp(v: Int): Int = Math.round(requireContext().resources.displayMetrics.density * v)
}
