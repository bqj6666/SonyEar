package io.github.bqj6666.sonyear

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.loadingindicator.LoadingIndicator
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
import dev.sonypods.protocol.PlaybackStatus
import dev.sonypods.protocol.QuickAccessServiceCatalog
import dev.sonypods.protocol.SmartTalkingDetectionSensitivity
import dev.sonypods.protocol.SmartTalkingModeOutTime

/**
 * SonyEar Overview tab aligned with FxxkMoondrop's M3 Expressive frosted-glass layout,
 * while strictly exposing Sony Tandem capabilities and controls.
 */
class OverviewFragment : Fragment() {
    private lateinit var pal: ThemeUtil.Palette
    private lateinit var cardsRoot: LinearLayout
    private var statusPanelView: BackdropBlurFrameLayout? = null
    private var heroTitle: TextView? = null
    private var heroSub: TextView? = null
    private var heroBadge: TextView? = null
    private var heroIcon: ImageView? = null
    private var heroIconChip: FrameLayout? = null
    private var heroPulseAnim: ValueAnimator? = null
    private var appVersionText = ""
    private var lastIconVer = -1
    private var lastHeroIconKey = ""

    private var refreshBtn: MaterialButton? = null
    private var refreshSpin: View? = null
    private val hideRefreshBar = Runnable { stopRefreshSpinner() }

    private var connectGuideCard: View? = null
    private var connectGuideSpacer: View? = null

    private var lastLayoutSig = ""
    private var syncing = false
    private var isResumedVisible = false
    private var safeListeningPolling = false
    private var ambientSliderDragging = false

    private val slotViews = LinkedHashMap<String, LinearLayout>()
    private var statusTransportTv: TextView? = null
    private var statusConnTv: TextView? = null
    private var statusBattRow: View? = null
    private var statusBattTv: TextView? = null
    private var battRowShown = false

    private var infoModelTv: TextView? = null
    private var infoFwTv: TextView? = null
    private var infoAddrTv: TextView? = null
    private var infoWearRow: View? = null
    private var infoWearTv: TextView? = null
    private var wearRowShown = false

    private var ancSubTv: TextView? = null
    private val ancBtns = arrayOfNulls<FrameLayout>(3)
    private val ancLabels = arrayOfNulls<TextView>(3)
    private val ancIcons = arrayOfNulls<ImageView>(3)
    private var ambientBox: LinearLayout? = null
    private var ambientSlider: Slider? = null
    private var ambientValTv: TextView? = null
    private var ambientVoiceRow: View? = null
    private var ambientVoiceSw: MaterialSwitch? = null
    private var ancOptionsDivider: View? = null
    private var windRow: View? = null
    private var windSw: MaterialSwitch? = null
    private var stcRow: View? = null
    private var stcSw: MaterialSwitch? = null
    private var stcSensRow: View? = null
    private var stcSensValTv: TextView? = null
    private var stcOutRow: View? = null
    private var stcOutValTv: TextView? = null
    private var adaptiveRow: View? = null
    private var adaptiveSw: MaterialSwitch? = null
    private var adaptiveSensRow: View? = null
    private var adaptiveSensValTv: TextView? = null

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

    private var multipointSubTv: TextView? = null
    private var multipointSw: MaterialSwitch? = null
    private var multipointPairRow: View? = null
    private var multipointPairSw: MaterialSwitch? = null
    private var multipointPairDivider: View? = null
    private var multipointPeersBox: LinearLayout? = null
    private var multipointAlertShowing = false
    private var lastPeersSig = ""

    private var gestureSubTv: TextView? = null
    private var gestureBox: LinearLayout? = null
    private var lastGestureSig = ""

    private var safeListenRow: View? = null
    private var safeListenChipTv: TextView? = null
    private var playbackRow: View? = null
    private var playbackTrackTv: TextView? = null
    private var playbackArtistTv: TextView? = null
    private var playbackPlayBtn: MaterialButton? = null
    private var powerOffRow: View? = null

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            stopRefreshSpinner()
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
        appVersionText = resolveVersionText(act)
        lastLayoutSig = ""
        lastIconVer = -1
        lastHeroIconKey = ""
        lastPeersSig = ""
        lastGestureSig = ""

        val floatingNav = act.getSharedPreferences("cfg", Context.MODE_PRIVATE).getInt("nav_mode", 1) == 1
        val page = M3Ui.largeHeaderPage(act, pal, "SonyEar", expandedDp = M3Ui.HEADER_MEDIUM_DP)

        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(16))
            setBackgroundColor(M3Ui.pageBackgroundColor(act, pal))
        }

        // Hero StatusHeader card: shown only in floating bottom-pill mode; drawer mode hosts it inside MainActivity's drawer.
        val heroPanel = buildHeroCard(act)
        statusPanelView = heroPanel
        if (floatingNav) {
            root.addView(heroPanel, lpFull())
            root.addView(spacer(dp(16)))
        }

        // Connect guide card (shown when disconnected)
        val guideCard = buildConnectGuide(act)
        val guideSp = spacer(dp(16))
        connectGuideCard = guideCard
        connectGuideSpacer = guideSp
        root.addView(guideCard, lpFull())
        root.addView(guideSp)

        // Dynamic reorderable Sony cards host
        cardsRoot = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        root.addView(cardsRoot, lpFull())

        buildCardSlots(act)
        applyLayoutOrder()

        // Centered Refresh action button + LoadingIndicator (matches FxxkMoondrop, works in both floating nav and drawer modes)
        val refreshBox = FrameLayout(act)
        val rBtn = M3Ui.actionButton(
            act,
            Lang.t(act, "刷新状态", "重新整理", "Refresh"),
            R.drawable.ic_refresh,
            pal.secondaryContainer,
            pal.onSecondaryContainer,
            {
                showRefreshBar()
                SonyEngineManager.refreshBasics(force = true)
            },
            medium = false,
        ).apply {
            minWidth = dp(148)
            minimumWidth = dp(148)
        }
        val rSpin = LoadingIndicator(act).apply {
            indicatorSize = dp(20)
            setIndicatorColor(pal.onSecondaryContainer)
            visibility = View.GONE
        }
        refreshBox.addView(rBtn, FrameLayout.LayoutParams(-2, -2))
        refreshBox.addView(rSpin, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        refreshBtn = rBtn
        refreshSpin = rSpin
        root.addView(
            refreshBox,
            LinearLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(8)
            },
        )

        // Manage cards text link
        val manageCardsBtn = M3Ui.textActionButton(
            act,
            pal,
            Lang.t(act, "管理卡片", "管理卡片", "Manage cards"),
        ) {
            startActivity(Intent(act, OverviewCardsActivity::class.java))
        }.apply {
            textSize = 13f
        }
        root.addView(
            manageCardsBtn,
            LinearLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(2)
            },
        )

        root.addView(spacer(dp(16)))

        page.sv.addView(root)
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
        val st = SonyEngineManager.state.value
        if (!hidden && view != null) {
            applyLayoutOrder()
            render(st)
        } else if (hidden) {
            heroPulseAnim?.pause()
            (activity as? MainActivity)?.setSwipeSuppressed(false)
        }
        syncSafeListeningPoll(st)
    }

    override fun onPause() {
        isResumedVisible = false
        ambientSliderDragging = false
        heroPulseAnim?.pause()
        (activity as? MainActivity)?.setSwipeSuppressed(false)
        activity?.let { runCatching { it.unregisterReceiver(stateReceiver) } }
        syncSafeListeningPoll(SonyEngineManager.state.value)
        super.onPause()
    }

    override fun onDestroyView() {
        heroPulseAnim?.cancel()
        heroPulseAnim = null
        refreshBtn?.removeCallbacks(hideRefreshBar)
        refreshBtn = null
        refreshSpin = null
        statusPanelView = null
        heroTitle = null
        heroSub = null
        heroBadge = null
        heroIcon = null
        heroIconChip = null
        connectGuideCard = null
        connectGuideSpacer = null
        statusTransportTv = null
        statusConnTv = null
        statusBattRow = null
        statusBattTv = null
        infoModelTv = null
        infoFwTv = null
        infoAddrTv = null
        infoWearRow = null
        infoWearTv = null
        ancSubTv = null
        for (i in ancBtns.indices) {
            ancBtns[i] = null
            ancLabels[i] = null
            ancIcons[i] = null
        }
        ambientBox = null
        ambientSlider = null
        ambientValTv = null
        ambientVoiceRow = null
        ambientVoiceSw = null
        ancOptionsDivider = null
        windRow = null
        windSw = null
        stcRow = null
        stcSw = null
        stcSensRow = null
        stcSensValTv = null
        stcOutRow = null
        stcOutValTv = null
        adaptiveRow = null
        adaptiveSw = null
        adaptiveSensRow = null
        adaptiveSensValTv = null
        eqRow = null
        eqSubTv = null
        dseeRow = null
        dseeTitleTv = null
        dseeSw = null
        cqRow = null
        cqSubTv = null
        leaRow = null
        leaSw = null
        multipointSubTv = null
        multipointSw = null
        multipointPairRow = null
        multipointPairSw = null
        multipointPairDivider = null
        multipointPeersBox = null
        gestureSubTv = null
        gestureBox = null
        safeListenRow = null
        safeListenChipTv = null
        playbackRow = null
        playbackTrackTv = null
        playbackArtistTv = null
        playbackPlayBtn = null
        powerOffRow = null
        slotViews.clear()
        ambientSliderDragging = false
        super.onDestroyView()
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

    private fun resolveVersionText(ctx: Context): String = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val raw = (pi.versionName ?: "").removePrefix("alpha")
        if (raw.isNotEmpty()) "V$raw" else ""
    } catch (_: Throwable) {
        ""
    }

    private fun showRefreshBar() {
        val b = refreshBtn ?: return
        val spin = refreshSpin ?: return
        b.text = ""
        b.icon = null
        b.isEnabled = false
        spin.visibility = View.VISIBLE
        b.removeCallbacks(hideRefreshBar)
        b.postDelayed(hideRefreshBar, 6000L)
    }

    private fun stopRefreshSpinner() {
        val b = refreshBtn ?: return
        val ctx = context ?: return
        b.removeCallbacks(hideRefreshBar)
        if (b.text.isNullOrEmpty()) b.text = Lang.t(ctx, "刷新状态", "重新整理", "Refresh")
        if (b.icon == null) b.icon = M3Ui.moduleDrawable(ctx, R.drawable.ic_refresh)
        refreshSpin?.visibility = View.GONE
        b.isEnabled = true
    }

    private fun buildHeroCard(act: Context): BackdropBlurFrameLayout {
        val heroRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        val iconChip = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor((pal.onPrimary and 0x00FFFFFF) or 0x26000000)
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
        }
        val iv = ImageView(act).apply {
            setImageResource(R.drawable.ic_headphones)
            imageTintList = ColorStateList.valueOf(pal.onPrimary)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        iconChip.addView(iv, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        heroIconChip = iconChip
        heroIcon = iv

        if (Motion.animationsEnabled(act)) {
            heroPulseAnim = ValueAnimator.ofFloat(1f, 1.05f).apply {
                duration = 1900L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                addUpdateListener { a ->
                    val v = a.animatedValue as Float
                    heroIconChip?.scaleX = v
                    heroIconChip?.scaleY = v
                }
            }
        }

        heroRow.addView(
            iconChip,
            LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) },
        )

        val texts = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }
        val title = TextView(act).apply {
            textSize = 16f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onPrimary)
            text = Lang.t(act, "耳机未连接", "耳機未連線", "Disconnected")
        }
        val sub = TextView(act).apply {
            textSize = 14f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor((pal.onPrimary and 0x00FFFFFF) or 0xCC000000.toInt())
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.START
            text = appVersionText
        }
        texts.addView(title)
        texts.addView(spacer(dp(4)))
        texts.addView(sub, LinearLayout.LayoutParams(-1, -2))
        heroTitle = title
        heroSub = sub
        heroRow.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))

        val badge = TextView(act).apply {
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.primary)
            gravity = Gravity.CENTER
            isSingleLine = true
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(pal.onPrimary)
            }
            visibility = View.GONE
        }
        heroBadge = badge
        heroRow.addView(
            badge,
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) },
        )

        return M3Ui.wrapInTintedCard(
            act,
            pal,
            heroRow,
            pal.primary,
            M3Ui.RADIUS_CARD,
            minBlurAlpha = 145,
        )
    }

    private fun buildConnectGuide(act: FragmentActivity): View {
        val inner = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        val chip = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.secondaryContainer)
            }
            addView(
                ImageView(act).apply {
                    setImageResource(R.drawable.ic_bluetooth)
                    imageTintList = ColorStateList.valueOf(pal.onSecondaryContainer)
                },
                FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER),
            )
        }
        inner.addView(chip, LinearLayout.LayoutParams(dp(48), dp(48)))
        inner.addView(spacer(dp(12)))

        inner.addView(
            TextView(act).apply {
                text = Lang.t(act, "尚未连接 Sony 耳机", "尚未連線 Sony 耳機", "No Sony headphones connected")
                textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.onSurface)
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(-2, -2),
        )
        inner.addView(spacer(dp(6)))

        inner.addView(
            TextView(act).apply {
                text = Lang.t(
                    act,
                    "连接已配对的 Sony 耳机，或点击下方按钮手动扫描连接。",
                    "連線已配對的 Sony 耳機，或點擊下方按鈕手動掃描連線。",
                    "Connect a paired Sony headset to view battery and controls.",
                )
                textSize = 13f
                setTextColor(pal.onVariant)
                gravity = Gravity.CENTER
                setLineSpacing(dp(2).toFloat(), 1.2f)
            },
            lpFull(),
        )
        inner.addView(spacer(dp(14)))

        val actions = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(
            M3Ui.filledButton(act, pal, Lang.t(act, "蓝牙设置", "藍牙設定", "Bluetooth")) {
                runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) },
        )
        actions.addView(
            M3Ui.tonalButton(act, pal, Lang.t(act, "手动连接", "手動連線", "Manual")) {
                startActivity(Intent(act, ManualConnectActivity::class.java))
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        inner.addView(actions, lpFull())

        return M3Ui.wrapInCard(act, pal, inner)
    }

    private fun buildCardSlots(act: FragmentActivity) {
        slotViews.clear()
        slotViews[OverviewLayoutPrefs.CARD_STATUS_PANEL] = wrapSlot(buildStatusCard(act), 12)
        slotViews[OverviewLayoutPrefs.CARD_DEVICE_INFO] = wrapSlot(buildDeviceInfoCard(act), 12)
        slotViews[OverviewLayoutPrefs.CARD_ANC_CONTROL] = wrapSlot(buildAncCard(act), 12)
        slotViews[OverviewLayoutPrefs.CARD_SOUND_AUDIO] = wrapSlot(buildSoundAudioCard(act), 12)
        slotViews[OverviewLayoutPrefs.CARD_MULTIPOINT] = wrapSlot(buildMultipointCard(act), 12)
        slotViews[OverviewLayoutPrefs.CARD_TOUCH_GESTURE] = wrapSlot(buildGestureCard(act), 12)
        slotViews[OverviewLayoutPrefs.CARD_EXTRA_FEATURES] = wrapSlot(buildExtraCard(act), 12)
    }

    private fun wrapSlot(view: View, bottomDp: Int): LinearLayout = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        addView(view, lpFull())
        addView(spacer(dp(bottomDp)))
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
            val slot = slotViews[id] ?: return@forEach
            if (id !in hidden) cardsRoot.addView(slot)
        }
    }

    private fun buildStatusCard(act: FragmentActivity): View {
        val (rTransport, vTransport) = makeStatusRow(
            act,
            R.drawable.ic_bluetooth,
            Lang.t(act, "Tandem 链路", "Tandem 鏈路", "Tandem transport"),
        )
        statusTransportTv = vTransport
        val (rConn, vConn) = makeStatusRow(
            act,
            R.drawable.ic_headphones,
            Lang.t(act, "耳机连接", "耳機連線", "Connection"),
        )
        statusConnTv = vConn
        val (rBatt, vBatt) = makeStatusRow(
            act,
            R.drawable.ic_battery_full,
            Lang.t(act, "电量", "電量", "Battery"),
        )
        rBatt.visibility = View.GONE
        battRowShown = false
        statusBattRow = rBatt
        statusBattTv = vBatt
        return M3Ui.groupCard(act, pal, rTransport, rConn, rBatt)
    }

    private fun buildDeviceInfoCard(act: FragmentActivity): View {
        val (rModel, vModel) = makeStatusRow(
            act,
            R.drawable.ic_devices,
            Lang.t(act, "型号", "型號", "Model"),
        )
        infoModelTv = vModel
        val (rFw, vFw) = makeStatusRow(
            act,
            R.drawable.ic_tune,
            Lang.t(act, "固件版本", "韌體版本", "Firmware"),
        )
        infoFwTv = vFw
        val (rAddr, vAddr) = makeStatusRow(
            act,
            R.drawable.ic_settings_ethernet,
            Lang.t(act, "地址", "位址", "Address"),
        )
        infoAddrTv = vAddr
        val (rWear, vWear) = makeStatusRow(
            act,
            R.drawable.ic_sensors,
            Lang.t(act, "贴合度检测", "貼合度檢測", "Earbud tip fit"),
        )
        rWear.visibility = View.GONE
        wearRowShown = false
        infoWearRow = rWear
        infoWearTv = vWear
        return M3Ui.groupCard(act, pal, rModel, rFw, rAddr, rWear)
    }

    private fun makeStatusRow(
        ctx: Context,
        iconRes: Int,
        title: String,
    ): Pair<LinearLayout, TextView> {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            minimumHeight = dp(56)
        }
        val (chipBg, chipFg) = M3Ui.iconChipColors(pal, iconRes)
        val iconChip = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(chipBg)
            }
            addView(
                ImageView(ctx).apply {
                    setImageResource(iconRes)
                    imageTintList = ColorStateList.valueOf(chipFg)
                },
                FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER),
            )
        }
        row.addView(
            iconChip,
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) },
        )
        row.addView(
            TextView(ctx).apply {
                text = title
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.onSurface)
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        val valTv = TextView(ctx).apply {
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSecondaryContainer)
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(pal.secondaryContainer)
            }
        }
        row.addView(valTv, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        return row to valTv
    }

    private fun applyStatusChip(tv: TextView?, active: Boolean) {
        val ctx = context ?: return
        tv ?: return
        val bg = tv.background as? GradientDrawable
        if (active) {
            bg?.setColor(pal.container)
            bg?.setStroke(0, 0)
            tv.setTextColor(pal.onContainer)
        } else {
            bg?.setColor(pal.surfaceContainerHighest)
            bg?.setStroke(M3Ui.hairline(ctx), pal.cardStroke)
            tv.setTextColor(pal.onVariant)
        }
    }

    private fun buildAncCard(act: FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(16), dp(16), dp(16), dp(12))
        }

        val (header, sub) = md3eCardHeader(
            act,
            pal,
            R.drawable.ic_anc_on,
            Lang.t(act, "降噪与环境声", "降噪與環境聲", "Noise Control & Ambient"),
            Lang.t(act, "连接耳机后可切换", "連線耳機後可切換", "Connect headset to switch"),
        )
        ancSubTv = sub
        box.addView(header, lpFull())
        box.addView(md3eDivider(act, pal, topDp = 14, bottomDp = 12))

        // 3 M3 Expressive pill buttons: Off / ANC / Ambient
        val btnRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
        }
        val labels = SonyAncModel.modeNames(act)
        for (i in SonyAncModel.SUPPORTED_MODES.indices) {
            val mode = SonyAncModel.SUPPORTED_MODES[i]
            val holder = FrameLayout(act)
            val btn = MaterialButton(
                act,
                null,
                com.google.android.material.R.attr.materialIconButtonStyle,
            ).apply {
                text = ""
                isCheckable = true
                isChecked = false
                minWidth = 0
                minimumWidth = 0
                insetLeft = 0
                insetRight = 0
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                tag = "anc_btn"
                contentDescription = labels[mode]
                M3Ui.attachPressMorph(act, this, 28f, 12f, checkedDp = 16f)
                backgroundTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(pal.primary, pal.container),
                )
                setOnClickListener {
                    AncBridge.setAncMode(mode, "overview")
                    paintAncButtons(mode, ancEnabled = true)
                }
            }
            holder.addView(btn, FrameLayout.LayoutParams(-1, -1))

            val inner = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = false
            }
            val iv = ImageView(act).apply {
                isClickable = false
                setImageResource(SonyAncModel.modeIconRes(mode))
                imageTintList = ColorStateList.valueOf(pal.onContainer)
            }
            inner.addView(iv, LinearLayout.LayoutParams(dp(18), dp(18)))
            val lbl = TextView(act).apply {
                text = labels[mode]
                textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                isClickable = false
                setTextColor(pal.onContainer)
            }
            inner.addView(
                lbl,
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(5) },
            )
            holder.addView(inner, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

            ancBtns[i] = holder
            ancIcons[i] = iv
            ancLabels[i] = lbl

            btnRow.addView(
                holder,
                LinearLayout.LayoutParams(0, dp(56), 1f).apply {
                    leftMargin = if (i == 0) 0 else dp(3)
                    rightMargin = if (i == SonyAncModel.SUPPORTED_MODES.lastIndex) 0 else dp(3)
                },
            )
        }
        box.addView(btnRow, lpFull())

        // Ambient sound slider (1..20) + Focus on voice
        val amb = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        amb.addView(md3eDivider(act, pal, topDp = 12, bottomDp = 10))
        val ambHead = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        ambHead.addView(
            TextView(act).apply {
                text = Lang.t(act, "环境声等级", "環境聲等級", "Ambient sound level")
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.onSurface)
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        val ambVal = TextView(act).apply {
            text = "10"
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSecondaryContainer)
            fontFeatureSettings = "tnum"
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(pal.secondaryContainer)
            }
        }
        ambientValTv = ambVal
        ambHead.addView(ambVal, LinearLayout.LayoutParams(-2, -2))
        amb.addView(ambHead, lpFull())

        val ambSlider = Slider(act).apply {
            valueFrom = 1f
            valueTo = 20f
            stepSize = 1f
            value = 10f
            isTickVisible = false
            contentDescription = Lang.t(act, "环境声等级", "環境聲等級", "Ambient sound level")
            setLabelFormatter { v -> v.toInt().toString() }
            setOnTouchListener { v, ev ->
                val main = activity as? MainActivity
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        main?.setSwipeSuppressed(true)
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP -> {
                        main?.setSwipeSuppressed(false)
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        main?.setSwipeSuppressed(false)
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        ambientSliderDragging = false
                    }
                }
                false
            }
            addOnChangeListener { _, v, fromUser ->
                if (fromUser) ambVal.text = v.toInt().toString()
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {
                    (activity as? MainActivity)?.setSwipeSuppressed(true)
                    slider.parent?.requestDisallowInterceptTouchEvent(true)
                    ambientSliderDragging = true
                }

                override fun onStopTrackingTouch(slider: Slider) {
                    (activity as? MainActivity)?.setSwipeSuppressed(false)
                    slider.parent?.requestDisallowInterceptTouchEvent(false)
                    ambientSliderDragging = false
                    if (!syncing) SonyControlBridge.setAmbientLevel(slider.value.toInt())
                }
            })
        }
        ambientSlider = ambSlider
        amb.addView(ambSlider, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        val (vRow, vSw) = switchRowInline(act, Lang.t(act, "关注人声", "關注人聲", "Focus on voice")) { on ->
            SonyControlBridge.setAmbientVoiceMode(on)
        }
        ambientVoiceRow = vRow
        ambientVoiceSw = vSw
        amb.addView(vRow, lpFull())
        ambientBox = amb
        box.addView(amb, lpFull())

        val ancDiv = md3eDivider(act, pal, topDp = 8, bottomDp = 4)
        ancOptionsDivider = ancDiv
        box.addView(ancDiv)

        // Wind noise reduction
        val (wRow, wSw) = switchRowInline(act, Lang.t(act, "抗风噪", "抗風噪", "Wind noise reduction")) { on ->
            SonyControlBridge.setWindNoiseReduction(on)
        }
        windRow = wRow
        windSw = wSw
        box.addView(wRow, lpFull())

        // Speak-to-Chat
        val (sRow, sSw) = switchRowInline(act, Lang.t(act, "智能免摘 (Speak-to-Chat)", "智慧免摘 (Speak-to-Chat)", "Speak-to-Chat")) { on ->
            SonyControlBridge.setSpeakToChatEnabled(on)
        }
        stcRow = sRow
        stcSw = sSw
        box.addView(sRow, lpFull())

        val (sSens, sSensVal) = actionSubRow(act, Lang.t(act, "免摘灵敏度", "免摘靈敏度", "Detection sensitivity")) {
            val opts = SmartTalkingDetectionSensitivity.entries.filter { it != SmartTalkingDetectionSensitivity.OUT_OF_RANGE }
            showChoiceDialog(
                Lang.t(act, "免摘灵敏度", "免摘靈敏度", "Detection sensitivity"),
                opts.map { stcSensitivityLabel(act, it) }.toTypedArray(),
            ) { SonyControlBridge.setSpeakToChatSensitivity(opts[it]) }
        }
        stcSensRow = sSens
        stcSensValTv = sSensVal
        box.addView(sSens, lpFull())

        val (sOut, sOutVal) = actionSubRow(act, Lang.t(act, "恢复播放时间", "恢復播放時間", "Time to close mode")) {
            val opts = SmartTalkingModeOutTime.entries.filter { it != SmartTalkingModeOutTime.OUT_OF_RANGE }
            showChoiceDialog(
                Lang.t(act, "恢复播放时间", "恢復播放時間", "Time to close mode"),
                opts.map { stcOutTimeLabel(act, it) }.toTypedArray(),
            ) { SonyControlBridge.setSpeakToChatModeOutTime(opts[it]) }
        }
        stcOutRow = sOut
        stcOutValTv = sOutVal
        box.addView(sOut, lpFull())

        // Adaptive NC
        val (aRow, aSw) = switchRowInline(act, Lang.t(act, "自适应降噪", "自適應降噪", "Adaptive NC")) { on ->
            SonyControlBridge.setNoiseAdaptive(on)
        }
        adaptiveRow = aRow
        adaptiveSw = aSw
        box.addView(aRow, lpFull())

        val (aSens, aSensVal) = actionSubRow(act, Lang.t(act, "自适应灵敏度", "自適應靈敏度", "Adaptive sensitivity")) {
            val opts = NoiseAdaptiveSensitivity.entries.toList()
            showChoiceDialog(
                Lang.t(act, "自适应灵敏度", "自適應靈敏度", "Adaptive sensitivity"),
                opts.map { adaptiveSensitivityLabel(act, it) }.toTypedArray(),
            ) { SonyControlBridge.setNoiseAdaptiveSensitivity(opts[it]) }
        }
        adaptiveSensRow = aSens
        adaptiveSensValTv = aSensVal
        box.addView(aSens, lpFull())

        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun paintAncButtons(curMode: Int, ancEnabled: Boolean) {
        val disBg = (pal.onSurface and 0x00FFFFFF) or 0x1A000000
        val disFg = (pal.onSurface and 0x00FFFFFF) or 0x8A000000.toInt()
        for (i in SonyAncModel.SUPPORTED_MODES.indices) {
            val mode = SonyAncModel.SUPPORTED_MODES[i]
            val active = ancEnabled && mode == curMode
            val holder = ancBtns[i] ?: continue
            holder.isEnabled = ancEnabled
            val mb = holder.findViewWithTag<MaterialButton>("anc_btn")
            mb?.isEnabled = ancEnabled
            mb?.isChecked = active
            mb?.backgroundTintList = if (ancEnabled) {
                ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(pal.primary, pal.container),
                )
            } else {
                ColorStateList.valueOf(disBg)
            }
            val fg = if (!ancEnabled) disFg else if (active) pal.onPrimary else pal.onContainer
            ancIcons[i]?.imageTintList = ColorStateList.valueOf(fg)
            ancLabels[i]?.setTextColor(fg)
        }
    }

    private fun buildSoundAudioCard(act: FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(10))
        }

        val (header, _) = md3eCardHeader(
            act,
            pal,
            R.drawable.ic_eq,
            Lang.t(act, "音质与连接", "音質與連線", "Sound & Connection"),
            null,
        )
        box.addView(
            header,
            lpFull().apply {
                leftMargin = dp(16)
                rightMargin = dp(16)
            },
        )
        box.addView(
            md3eDivider(act, pal, topDp = 14, bottomDp = 4).apply {
                (layoutParams as LinearLayout.LayoutParams).apply {
                    leftMargin = dp(16)
                    rightMargin = dp(16)
                }
            },
        )

        val (eqR, _, eqSub) = md3eListRow(
            act,
            R.drawable.ic_eq,
            Lang.t(act, "均衡器", "等化器", "Equalizer"),
            "—",
            trailing = M3Ui.chevron(act, pal.onVariant),
        ) {
            startActivity(Intent(act, EqEditorActivity::class.java))
        }
        eqRow = eqR
        eqSubTv = eqSub
        box.addView(eqR, lpFull())

        val dSw = MaterialSwitch(act).apply {
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { _, checked ->
                if (!syncing) SonyControlBridge.setUpscalingEnabled(checked)
            }
        }
        val (dRow, dTitle, _) = md3eListRow(
            act,
            R.drawable.ic_dsee,
            "DSEE",
            null,
            trailing = dSw,
        ) {
            if (dSw.isEnabled) dSw.toggle()
        }
        dseeRow = dRow
        dseeTitleTv = dTitle
        dseeSw = dSw
        box.addView(dRow, lpFull())

        val (cqR, _, cqSub) = md3eListRow(
            act,
            R.drawable.ic_speed,
            Lang.t(act, "连接质量", "連線品質", "Connection quality"),
            "—",
            trailing = M3Ui.chevron(act, pal.onVariant),
        ) {
            val opts = listOf(ConnectionQualityMode.SOUND_QUALITY_PRIOR, ConnectionQualityMode.CONNECTION_QUALITY_PRIOR)
            val labels = arrayOf(
                Lang.t(act, "声音质量优先", "聲音品質優先", "Priority on Sound Quality"),
                Lang.t(act, "稳定连接优先", "穩定連線優先", "Priority on Stable Connection"),
            )
            showChoiceDialog(Lang.t(act, "连接质量", "連線品質", "Connection quality"), labels) {
                val selected = opts.getOrNull(it) ?: return@showChoiceDialog
                val cur = SonyEngineManager.state.value
                if (cur.connectionQualitySwitching || cur.connectionQualityEnabled == false ||
                    cur.connectionQualityMode == selected
                ) {
                    return@showChoiceDialog
                }
                val leAudioOn = DeviceSettingsCore.isLeAudioEnabled(cur.leaState.enabled)
                val msg = DeviceSettingsCore.connectionQualityConfirmMessage(act, labels[it], leAudioOn)
                showConfirmDialog(
                    Lang.t(act, "确认切换连接质量？", "確認切換連線品質？", "Switch connection quality?"),
                    msg,
                    onConfirm = { SonyControlBridge.setConnectionQuality(selected) },
                    onCancel = {},
                )
            }
        }
        cqRow = cqR
        cqSubTv = cqSub
        box.addView(cqR, lpFull())

        val lSw = MaterialSwitch(act).apply {
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { _, checked ->
                if (!syncing) SonyControlBridge.setLeAudioEnabled(checked)
            }
        }
        val (lRow, _, _) = md3eListRow(
            act,
            R.drawable.ic_bluetooth,
            "LE Audio (LC3)",
            null,
            trailing = lSw,
        ) {
            if (lSw.isEnabled) lSw.toggle()
        }
        leaRow = lRow
        leaSw = lSw
        box.addView(lRow, lpFull())

        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun buildMultipointCard(act: FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
        }

        val mpSw = MaterialSwitch(act).apply {
            contentDescription = Lang.t(act, "双设备管理", "雙裝置管理", "Multipoint")
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { _, checked ->
                if (!syncing) SonyControlBridge.setMultipointEnabled(checked)
            }
        }
        multipointSw = mpSw
        val (header, sub) = md3eCardHeader(
            act,
            pal,
            R.drawable.ic_devices,
            Lang.t(act, "双设备管理", "雙裝置管理", "Multipoint"),
            Lang.t(act, "同时连接 2 台设备", "同時連線 2 台裝置", "Connect to 2 devices"),
            mpSw,
        )
        multipointSubTv = sub
        box.addView(header, lpFull())

        box.addView(md3eDivider(act, pal, topDp = 14, bottomDp = 6))

        val (pRow, pSw) = switchRowInline(act, Lang.t(act, "配对模式", "配對模式", "Pairing mode")) { on ->
            SonyControlBridge.setMultipointPairingMode(on)
        }
        multipointPairRow = pRow
        multipointPairSw = pSw
        box.addView(pRow, lpFull())

        val mpDiv = md3eDivider(act, pal, topDp = 6, bottomDp = 10)
        multipointPairDivider = mpDiv
        box.addView(mpDiv)

        box.addView(
            TextView(act).apply {
                text = Lang.t(act, "已连接设备", "已連線裝置", "Connected devices")
                textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.primary)
                setPadding(dp(2), 0, 0, dp(2))
            },
            lpFull(),
        )

        val peersBox = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(2))
        }
        multipointPeersBox = peersBox
        box.addView(peersBox, lpFull())

        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun buildGestureCard(act: FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
        }
        val (header, sub) = md3eCardHeader(
            act,
            pal,
            R.drawable.ic_touch_app,
            Lang.t(act, "手势与快捷操作", "手勢與快捷操作", "Gestures & Quick Access"),
            null,
        )
        gestureSubTv = sub
        box.addView(header, lpFull())
        box.addView(md3eDivider(act, pal, topDp = 14, bottomDp = 4))

        val gBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        gestureBox = gBox
        box.addView(gBox, lpFull())

        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun buildExtraCard(act: FragmentActivity): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(10))
        }

        val (header, _) = md3eCardHeader(
            act,
            pal,
            R.drawable.ic_bolt,
            Lang.t(act, "更多功能", "更多功能", "More Controls"),
            null,
        )
        box.addView(
            header,
            lpFull().apply {
                leftMargin = dp(16)
                rightMargin = dp(16)
            },
        )
        box.addView(
            md3eDivider(act, pal, topDp = 14, bottomDp = 6).apply {
                (layoutParams as LinearLayout.LayoutParams).apply {
                    leftMargin = dp(16)
                    rightMargin = dp(16)
                }
            },
        )

        // Safe Listening live dB readout
        val slChip = TextView(act).apply {
            text = "--"
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            setTextColor(pal.onSecondaryContainer)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(pal.secondaryContainer)
            }
        }
        val (slRow, _, _) = md3eListRow(
            act,
            R.drawable.ic_volume_up,
            Lang.t(act, "安全聆听", "安全聆聽", "Safe Listening"),
            Lang.t(act, "实时声压级", "即時聲壓級", "Live sound pressure"),
            trailing = slChip,
            onClick = null,
        )
        safeListenRow = slRow
        safeListenChipTv = slChip
        box.addView(slRow, lpFull())

        // Playback control bar
        val pb = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        val trackTv = TextView(act).apply {
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        val artistTv = TextView(act).apply {
            textSize = 12f
            setTextColor(pal.onVariant)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
            visibility = View.GONE
        }
        playbackTrackTv = trackTv
        playbackArtistTv = artistTv
        pb.addView(trackTv, lpFull())
        pb.addView(artistTv, lpFull())

        val pBtns = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(2))
        }
        fun makeMediaBtn(iconRes: Int, desc: String, primary: Boolean, onClick: () -> Unit): MaterialButton {
            return MaterialButton(
                act,
                null,
                com.google.android.material.R.attr.materialIconButtonStyle,
            ).apply {
                text = ""
                setIconResource(iconRes)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                iconPadding = 0
                iconSize = dp(if (primary) 24 else 22)
                iconTint = ColorStateList.valueOf(if (primary) pal.onPrimary else pal.onContainer)
                backgroundTintList = ColorStateList.valueOf(if (primary) pal.primary else pal.container)
                insetLeft = 0
                insetRight = 0
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                contentDescription = desc
                M3Ui.attachPressMorph(act, this, if (primary) 24f else 22f, 12f)
                setOnClickListener { onClick() }
            }
        }
        val prevBtn = makeMediaBtn(
            R.drawable.ic_skip_previous,
            Lang.t(act, "上一曲", "上一曲", "Previous"),
            primary = false,
        ) { SonyControlBridge.playbackPrevious() }
        val playBtn = makeMediaBtn(
            R.drawable.ic_play_arrow,
            Lang.t(act, "播放/暂停", "播放/暫停", "Play / Pause"),
            primary = true,
        ) { SonyControlBridge.playbackPlayPause() }
        val nextBtn = makeMediaBtn(
            R.drawable.ic_skip_next,
            Lang.t(act, "下一曲", "下一曲", "Next"),
            primary = false,
        ) { SonyControlBridge.playbackNext() }
        playbackPlayBtn = playBtn
        pBtns.addView(prevBtn, LinearLayout.LayoutParams(dp(48), dp(44)).apply { marginEnd = dp(10) })
        pBtns.addView(playBtn, LinearLayout.LayoutParams(dp(64), dp(48)).apply { marginEnd = dp(10) })
        pBtns.addView(nextBtn, LinearLayout.LayoutParams(dp(48), dp(44)))
        pb.addView(pBtns, lpFull())
        playbackRow = pb
        box.addView(pb, lpFull())

        // Power Off row
        val off = M3Ui.listRow(
            act,
            pal,
            R.drawable.ic_power_off,
            Lang.t(act, "耳机关机", "耳機關機", "Power off headset"),
            Lang.t(act, "向耳机发送 USER_POWER_OFF 指令", "向耳機傳送 USER_POWER_OFF 指令", "Send USER_POWER_OFF command"),
            M3Ui.chevron(act, pal.onVariant),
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
        box.addView(off, lpFull())

        return M3Ui.wrapInCard(act, pal, box)
    }

    private fun render(s: SonyHeadphoneUiState) {
        val ctx = context ?: return
        val act = activity ?: return
        val dev = s.connectedDevice
        val connected = dev != null
        val capsKnown = s.capabilitiesKnown
        val hidden = OverviewLayoutPrefs.loadHidden(ctx)

        // Hero StatusHeader card
        renderHero(ctx, s, connected)

        // Connect guide card
        val guideVis = if (connected) View.GONE else View.VISIBLE
        connectGuideCard?.visibility = guideVis
        connectGuideSpacer?.visibility = guideVis

        // Status card
        val transport = s.connectionInfo?.transport?.takeIf { it.isNotBlank() }
        statusTransportTv?.text = transport ?: "—"
        applyStatusChip(statusTransportTv, connected && transport != null)
        statusConnTv?.text = if (connected) {
            if (capsKnown) Lang.t(ctx, "已就绪", "已就緒", "Ready")
            else Lang.t(ctx, "探测能力中…", "探測能力中…", "Probing…")
        } else {
            Lang.t(ctx, "未连接", "未連線", "Disconnected")
        }
        applyStatusChip(statusConnTv, connected)

        val showBatt = connected
        if (showBatt) {
            val resolved = BatteryStore.resolve(dev.address)
            statusBattTv?.text = BatteryStore.formatSummary(ctx, resolved)
            applyStatusChip(statusBattTv, resolved.hasAny)
        }
        statusBattRow?.let { row ->
            if (showBatt != battRowShown || !row.isLaidOut) {
                battRowShown = showBatt
                M3Ui.setRowVisible(row, showBatt, animate = row.isLaidOut)
            }
        }

        // Device info card
        slotViews[OverviewLayoutPrefs.CARD_DEVICE_INFO]?.visibility =
            if (connected && OverviewLayoutPrefs.CARD_DEVICE_INFO !in hidden) View.VISIBLE else View.GONE
        infoModelTv?.text = s.deviceInfo.modelName ?: dev?.name ?: "—"
        applyStatusChip(infoModelTv, connected)
        val fw = s.deviceInfo.firmwareVersion?.takeIf { it.isNotBlank() }
        infoFwTv?.text = fw ?: "—"
        applyStatusChip(infoFwTv, fw != null)
        infoAddrTv?.text = dev?.address ?: "—"
        applyStatusChip(infoAddrTv, connected)
        val wear = WearingStatusFormatter.format(ctx, s.wearingState.status, s.wearingState.result)
        if (wear != null) {
            infoWearTv?.text = wear
            applyStatusChip(infoWearTv, true)
        }
        infoWearRow?.let { row ->
            val showWear = wear != null
            if (showWear != wearRowShown || !row.isLaidOut) {
                wearRowShown = showWear
                M3Ui.setRowVisible(row, showWear, animate = row.isLaidOut)
            }
        }

        syncing = true
        try {
            // ANC card
            val hasAnc = connected && capsKnown && SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_CONTROL)
            slotViews[OverviewLayoutPrefs.CARD_ANC_CONTROL]?.visibility =
                if (hasAnc && OverviewLayoutPrefs.CARD_ANC_CONTROL !in hidden) View.VISIBLE else View.GONE
            if (hasAnc) {
                val curMode = SonyAncModel.toUiMode(s.noiseControlState.controlMode)
                ancSubTv?.text = if (SonyAncModel.isValidMode(curMode)) {
                    SonyAncModel.modeLabel(curMode, ctx)
                } else {
                    Lang.t(ctx, "读取中…", "讀取中…", "Loading…")
                }
                paintAncButtons(curMode, ancEnabled = true)

                val isAmb = curMode == SonyAncModel.UI_MODE_AMBIENT
                ambientBox?.visibility = if (isAmb) View.VISIBLE else View.GONE
                val lvl = (s.noiseControlState.ambientLevel ?: 10).coerceIn(1, 20)
                if (!ambientSliderDragging) {
                    ambientSlider?.let { sl ->
                        if (sl.value.toInt() != lvl) sl.value = lvl.toFloat()
                    }
                    ambientValTv?.text = lvl.toString()
                }
                ambientVoiceRow?.visibility =
                    if (SonyEngineManager.supportsFeature(s, HeadphoneFeature.AMBIENT_VOICE_MODE)) View.VISIBLE else View.GONE
                ambientVoiceSw?.isChecked = s.noiseControlState.ambientVoiceMode

                val windSup = s.connectedProfile?.capabilities?.supportsWindNoiseReduction == true
                windRow?.visibility = if (windSup) View.VISIBLE else View.GONE
                windSw?.isChecked = s.noiseControlState.windNoiseReduction

                val stcSup = SonyEngineManager.supportsFeature(s, HeadphoneFeature.SPEAK_TO_CHAT)
                stcRow?.visibility = if (stcSup) View.VISIBLE else View.GONE
                stcSw?.isChecked = s.speakToChatState.enabled
                val showStcSub = stcSup && s.speakToChatState.enabled
                stcSensRow?.visibility = if (showStcSub) View.VISIBLE else View.GONE
                stcSensValTv?.text = stcSensitivityLabel(ctx, s.speakToChatState.sensitivity)
                stcOutRow?.visibility = if (showStcSub) View.VISIBLE else View.GONE
                stcOutValTv?.text = stcOutTimeLabel(ctx, s.speakToChatState.modeOutTime)

                val adpSup = SonyEngineManager.supportsFeature(s, HeadphoneFeature.NOISE_ADAPTIVE)
                adaptiveRow?.visibility = if (adpSup) View.VISIBLE else View.GONE
                adaptiveSw?.isChecked = s.noiseControlState.noiseAdaptiveEnabled
                adaptiveSensRow?.visibility =
                    if (adpSup && s.noiseControlState.noiseAdaptiveEnabled) View.VISIBLE else View.GONE
                adaptiveSensValTv?.text = adaptiveSensitivityLabel(ctx, s.noiseControlState.noiseAdaptiveSensitivity)
                ancOptionsDivider?.visibility = if (windSup || stcSup || adpSup) View.VISIBLE else View.GONE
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
            val cqEnabled = !s.connectionQualitySwitching && s.connectionQualityEnabled != false
            cqRow?.isEnabled = cqEnabled
            cqRow?.alpha = if (cqEnabled) 1f else 0.5f
            cqSubTv?.text = when (s.connectionQualityMode) {
                ConnectionQualityMode.SOUND_QUALITY_PRIOR -> Lang.t(ctx, "声音质量优先", "聲音品質優先", "Sound quality")
                ConnectionQualityMode.CONNECTION_QUALITY_PRIOR -> Lang.t(ctx, "稳定连接优先", "穩定連線優先", "Stable connection")
                ConnectionQualityMode.LOW_LATENCY_PRIOR_BETA -> Lang.t(ctx, "低延迟", "低延遲", "Low latency")
                null -> "—"
            }
            leaRow?.visibility = if (hasLea) View.VISIBLE else View.GONE
            leaSw?.isChecked = s.leaState.enabled?.contains("ENABLE", ignoreCase = true) == true
            if (s.leAudioPendingAlert != null && !leaAlertShowing) {
                leaAlertShowing = true
                showConfirmDialog(
                    Lang.t(ctx, "切换 LE Audio？", "切換 LE Audio？", "Switch LE Audio?"),
                    Lang.t(
                        ctx,
                        "切换连接模式可能会导致耳机短暂断开重连。",
                        "切換連線模式可能會導致耳機短暫中斷重連。",
                        "Changing LE Audio mode may temporarily reconnect your headset.",
                    ),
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
                multipointSubTv?.text = if (mpOn) {
                    Lang.t(ctx, "已开启", "已開啟", "On")
                } else {
                    Lang.t(ctx, "已关闭", "已關閉", "Off")
                }
                multipointPairRow?.visibility = if (mp.supported) View.VISIBLE else View.GONE
                multipointPairDivider?.visibility = if (mp.supported) View.VISIBLE else View.GONE
                multipointPairSw?.isChecked = mp.pairingMode
                if (mp.pendingAlertMessageType != null && !multipointAlertShowing) {
                    multipointAlertShowing = true
                    showConfirmDialog(
                        Lang.t(ctx, "确认双设备变更？", "確認雙裝置變更？", "Confirm multipoint change?"),
                        Lang.t(
                            ctx,
                            "耳机需要确认此多点连接设置变更。",
                            "耳機需要確認此多點連線設定變更。",
                            "Your headset requires confirmation for this multipoint change.",
                        ),
                        onConfirm = { SonyControlBridge.replyMultipointAlert(true) },
                        onCancel = { SonyControlBridge.replyMultipointAlert(false) },
                        onDismiss = { multipointAlertShowing = false },
                    )
                }
                val peerSig = mp.connectedDevices.joinToString("|") { "${it.address}:${it.name}:${it.connectedStatus}" }
                if (peerSig != lastPeersSig) {
                    lastPeersSig = peerSig
                    rebuildMultipointPeers(act, mp.connectedDevices.map { it.address to it.name })
                }
            }

            // Gestures & Quick Access card
            val keys = s.gestureOperationsState.uiKeys()
            val qa = s.quickAccessState.actions
            val hasGesture = connected && capsKnown && (keys.isNotEmpty() || qa.isNotEmpty())
            slotViews[OverviewLayoutPrefs.CARD_TOUCH_GESTURE]?.visibility =
                if (hasGesture && OverviewLayoutPrefs.CARD_TOUCH_GESTURE !in hidden) View.VISIBLE else View.GONE
            if (hasGesture) {
                gestureSubTv?.text = "${keys.size + qa.size} " + Lang.t(ctx, "项可配置", "項可設定", "items")
                val gSig = keys.joinToString("|") { "${it.key.name}:${it.currentPreset.name}" } +
                    "#" + qa.joinToString("|") { "${it.action.name}:${it.currentFunctionCode}" }
                if (gSig != lastGestureSig) {
                    lastGestureSig = gSig
                    val gBox = gestureBox
                    gBox?.removeAllViews()
                    var rowIndex = 0
                    keys.forEach { k ->
                        if (rowIndex > 0) gBox?.addView(md3eDivider(ctx, pal, topDp = 2, bottomDp = 2))
                        rowIndex++
                        val keyTitle = gestureKeyLabel(ctx, k.key)
                        val presetTitle = gesturePresetLabel(ctx, k.currentPreset)
                        val (row, valTv) = actionSubRow(ctx, keyTitle) {
                            val opts = k.availablePresets
                            showChoiceDialog(
                                keyTitle,
                                opts.map { gesturePresetLabel(ctx, it) }.toTypedArray(),
                            ) { SonyControlBridge.setGesturePreset(k.key.code.toInt(), opts[it].code.toInt()) }
                        }
                        valTv.text = presetTitle
                        gBox?.addView(row, lpFull())
                    }
                    qa.forEachIndexed { idx, a ->
                        if (rowIndex > 0) gBox?.addView(md3eDivider(ctx, pal, topDp = 2, bottomDp = 2))
                        rowIndex++
                        val curCode = a.currentFunctionCode ?: a.defaultFunctionCode
                        val (row, valTv) = actionSubRow(
                            ctx,
                            "${Lang.t(ctx, "快捷访问", "快速存取", "Quick Access")} (${a.action.name})",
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
                        valTv.text = quickAccessLabel(ctx, curCode)
                        gBox?.addView(row, lpFull())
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

            safeListenRow?.visibility = if (hasSl) View.VISIBLE else View.GONE
            safeListenChipTv?.text = s.safeListeningState.levelDb?.let { "$it dB" }
                ?: safeListeningStatusLabel(ctx, s.safeListeningState.status)

            playbackRow?.visibility = if (hasPb) View.VISIBLE else View.GONE
            playbackTrackTv?.text = s.playbackState.track?.takeIf { it.isNotBlank() }
                ?: Lang.t(ctx, "媒体控制", "媒體控制", "Media control")
            val artist = s.playbackState.artist?.takeIf { it.isNotBlank() }
            playbackArtistTv?.text = artist.orEmpty()
            playbackArtistTv?.visibility = if (artist != null) View.VISIBLE else View.GONE
            val playIcon = if (s.playbackStatus == PlaybackStatus.PLAYING) {
                R.drawable.ic_pause
            } else {
                R.drawable.ic_play_arrow
            }
            playbackPlayBtn?.setIconResource(playIcon)

            powerOffRow?.visibility = if (hasPowerOff) View.VISIBLE else View.GONE
            syncSafeListeningPoll(s)
        } finally {
            syncing = false
        }
    }

    private fun renderHero(ctx: Context, s: SonyHeadphoneUiState, connected: Boolean) {
        val dev = s.connectedDevice
        val monitorOn = HeadsetDetectService.RUNNING || KeepAlive.enabled(ctx)
        val verSuffix = if (appVersionText.isNotEmpty()) " · $appVersionText" else ""

        val cardBg: Int
        val fg: Int
        val fallbackIcon: Int
        val headline: String
        val subtitle: String

        when {
            connected && dev != null -> {
                cardBg = pal.primary
                fg = pal.onPrimary
                fallbackIcon = R.drawable.ic_headphones
                headline = dev.name.ifBlank { s.deviceInfo.modelName ?: "Sony Headphones" }
                subtitle = BatteryStore.formatSummary(ctx, dev.address)
            }
            monitorOn -> {
                cardBg = pal.secondaryContainer
                fg = pal.onSecondaryContainer
                fallbackIcon = R.drawable.ic_headphones
                headline = Lang.t(ctx, "耳机未连接", "耳機未連線", "Disconnected")
                val svcText = if (HeadsetDetectService.RUNNING) {
                    Lang.t(ctx, "监听运行中", "監聽執行中", "Monitor running")
                } else {
                    Lang.t(ctx, "等待 Sony 耳机连接…", "等待 Sony 耳機連線…", "Waiting for Sony headphones…")
                }
                subtitle = "$svcText$verSuffix"
            }
            else -> {
                cardBg = pal.errorContainer
                fg = pal.onErrorContainer
                fallbackIcon = R.drawable.ic_block
                headline = Lang.t(ctx, "监听未运行", "監聽未執行", "Monitor not running")
                subtitle = "${Lang.t(ctx, "后台监听已关闭", "背景監聽已關閉", "Background monitor off")}$verSuffix"
            }
        }

        statusPanelView?.let { panel ->
            panel.frostedBaseColor = cardBg
            panel.frostedMinAlpha = if (connected) 145 else 0
            panel.refreshFrostedLook(pal)
        }
        heroIconChip?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor((fg and 0x00FFFFFF) or 0x26000000)
        }
        heroTitle?.text = headline
        heroTitle?.setTextColor(fg)
        heroSub?.text = subtitle
        heroSub?.setTextColor((fg and 0x00FFFFFF) or 0xCC000000.toInt())

        // Artwork when connected and available, otherwise vector icon tinted with fg
        val iconVer = IconStore.version(ctx)
        val iconKey = if (connected) "conn:$iconVer:$fg" else "disc:$fallbackIcon:$fg"
        if (iconKey != lastHeroIconKey || iconVer != lastIconVer) {
            lastHeroIconKey = iconKey
            lastIconVer = iconVer
            val bmp = if (connected) {
                IconStore.effectiveFile(ctx)?.let { f ->
                    runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
                }
            } else null
            heroIcon?.let { iv ->
                if (bmp != null) {
                    iv.layoutParams = FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER)
                    iv.scaleType = ImageView.ScaleType.CENTER_CROP
                    iv.imageTintList = null
                    iv.setImageBitmap(bmp)
                } else {
                    iv.layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                    iv.scaleType = ImageView.ScaleType.FIT_CENTER
                    iv.setImageResource(fallbackIcon)
                    iv.imageTintList = ColorStateList.valueOf(fg)
                }
            }
        }

        heroBadge?.let { b ->
            if (connected) {
                val codec = s.soundQualityState.codec?.name?.takeIf { it != "OTHER" && it != "UNSETTLED" }
                val dseeTag = if (s.soundQualityState.dseeActive) " · DSEE" else ""
                val text = when {
                    codec != null -> codec + dseeTag
                    s.soundQualityState.dseeActive -> "DSEE"
                    else -> null
                }
                if (text != null) {
                    b.text = text
                    b.setTextColor(cardBg)
                    (b.background as? GradientDrawable)?.setColor(fg)
                    b.visibility = View.VISIBLE
                } else {
                    b.visibility = View.GONE
                }
            } else {
                b.visibility = View.GONE
            }
        }

        heroPulseAnim?.let { anim ->
            if (connected && isResumedVisible && Motion.animationsEnabled(ctx)) {
                if (!anim.isStarted) anim.start()
                else if (anim.isPaused) anim.resume()
            } else {
                if (anim.isRunning) anim.pause()
                heroIconChip?.scaleX = 1f
                heroIconChip?.scaleY = 1f
            }
        }
    }

    private fun rebuildMultipointPeers(act: FragmentActivity, peers: List<Pair<String, String>>) {
        val box = multipointPeersBox ?: return
        box.removeAllViews()
        if (peers.isEmpty()) {
            box.addView(
                TextView(act).apply {
                    text = Lang.t(act, "暂无已连接设备", "暫無已連線裝置", "No connected devices")
                    textSize = 13f
                    setTextColor(pal.onVariant)
                    setPadding(dp(2), dp(8), 0, dp(6))
                },
                lpFull(),
            )
            return
        }
        peers.forEachIndexed { index, (address, name) ->
            if (index > 0) box.addView(md3eDivider(act, pal, topDp = 2, bottomDp = 2))
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(56)
                setPadding(dp(2), dp(6), dp(2), dp(6))
            }
            val (chipBg, chipFg) = M3Ui.iconChipColors(pal, R.drawable.ic_devices)
            val iconChip = FrameLayout(act).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(chipBg)
                }
                addView(
                    ImageView(act).apply {
                        setImageResource(R.drawable.ic_devices)
                        imageTintList = ColorStateList.valueOf(chipFg)
                    },
                    FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER),
                )
            }
            row.addView(
                iconChip,
                LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) },
            )
            val textCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            textCol.addView(
                TextView(act).apply {
                    text = name.ifBlank { address }
                    textSize = 14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(pal.onSurface)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                },
                lpFull(),
            )
            textCol.addView(
                TextView(act).apply {
                    text = address
                    textSize = 12f
                    setTextColor(pal.onVariant)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                },
                lpFull(),
            )
            row.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f))

            val discBtn = M3Ui.tonalButton(
                act,
                pal,
                Lang.t(act, "断开", "中斷", "Disconnect"),
            ) {
                SonyControlBridge.disconnectMultipointDevice(address)
            }.apply {
                textSize = 12f
                setPadding(dp(14), 0, dp(14), 0)
                minimumWidth = 0
                insetTop = dp(4)
                insetBottom = dp(4)
            }
            row.addView(
                discBtn,
                LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(8) },
            )
            box.addView(row, lpFull())
        }
    }

    private fun md3eDivider(ctx: Context, pal: ThemeUtil.Palette, topDp: Int = 0, bottomDp: Int = 0): View {
        return View(ctx).apply {
            setBackgroundColor(M3Blur.dividerColor(pal, 0.75f))
            layoutParams = LinearLayout.LayoutParams(-1, M3Ui.hairline(ctx)).apply {
                topMargin = dp(topDp)
                bottomMargin = dp(bottomDp)
            }
        }
    }

    private fun md3eCardHeader(
        ctx: Context,
        pal: ThemeUtil.Palette,
        iconRes: Int,
        titleText: String,
        subText: String?,
        trailing: View? = null,
    ): Pair<LinearLayout, TextView> {
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val (chipBg, chipFg) = M3Ui.iconChipColors(pal, iconRes)
        val iconChip = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(chipBg)
            }
            addView(
                ImageView(ctx).apply {
                    setImageResource(iconRes)
                    imageTintList = ColorStateList.valueOf(chipFg)
                },
                FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER),
            )
        }
        header.addView(
            iconChip,
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) },
        )
        val titleCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(
            TextView(ctx).apply {
                text = titleText
                textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.onSurface)
            },
            LinearLayout.LayoutParams(-2, -2),
        )
        val sub = TextView(ctx).apply {
            text = subText.orEmpty()
            textSize = 12f
            setTextColor(pal.onVariant)
            setPadding(0, dp(2), 0, 0)
            visibility = if (subText.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        titleCol.addView(sub, lpFull())
        header.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailing != null) {
            header.addView(trailing, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
        }
        return header to sub
    }

    private fun md3eChevron(ctx: Context, pal: ThemeUtil.Palette): TextView = TextView(ctx).apply {
        text = "›"
        textSize = 20f
        setTextColor(pal.onVariant)
        setPadding(dp(8), 0, 0, dp(2))
        includeFontPadding = false
    }

    private fun md3eListRow(
        ctx: Context,
        iconRes: Int,
        title: String,
        sub: String?,
        trailing: View? = null,
        onClick: (() -> Unit)? = null,
    ): Triple<LinearLayout, TextView, TextView?> {
        val hasSub = !sub.isNullOrEmpty()
        val padV = dp(if (hasSub) 8 else 4)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), padV, dp(16), padV)
            minimumHeight = dp(if (hasSub) 72 else 56)
            if (onClick != null) {
                background = M3Ui.roundedPressRipple(ctx, pal, 16, 16)
                setOnClickListener { onClick() }
            }
        }
        val (chipBg, chipFg) = M3Ui.iconChipColors(pal, iconRes)
        val chip = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(chipBg)
            }
            addView(
                ImageView(ctx).apply {
                    setImageResource(iconRes)
                    imageTintList = ColorStateList.valueOf(chipFg)
                },
                FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER),
            )
        }
        row.addView(chip, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) })

        val labels = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val titleTv = TextView(ctx).apply {
            text = title
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
        }
        labels.addView(titleTv, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(2) })
        val subTv = if (hasSub) {
            TextView(ctx).apply {
                text = sub
                textSize = 14f
                setTextColor(pal.onVariant)
            }.also { labels.addView(it, LinearLayout.LayoutParams(-2, -2)) }
        } else null
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailing != null) {
            row.addView(trailing, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(16) })
        }
        return Triple(row, titleTv, subTv)
    }

    private fun switchRowInline(
        ctx: Context,
        title: String,
        onToggle: (Boolean) -> Unit,
    ): Pair<LinearLayout, MaterialSwitch> {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(6), dp(4), dp(2), dp(4))
            background = M3Ui.roundedPressRipple(ctx, pal, 12, 12)
        }
        row.addView(
            TextView(ctx).apply {
                text = title
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.onSurface)
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        val sw = MaterialSwitch(ctx).apply {
            contentDescription = title
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { _, checked ->
                if (!syncing) onToggle(checked)
            }
        }
        row.setOnClickListener { if (sw.isEnabled) sw.toggle() }
        row.addView(sw, LinearLayout.LayoutParams(-2, -2))
        return row to sw
    }

    private fun actionSubRow(
        ctx: Context,
        label: String,
        onClick: () -> Unit,
    ): Pair<LinearLayout, TextView> {
        val valTv = TextView(ctx).apply {
            textSize = 13f
            setTextColor(pal.primary)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(160)
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(6), dp(6), dp(4), dp(6))
            background = M3Ui.roundedPressRipple(ctx, pal, 12, 12)
            setOnClickListener { onClick() }
            addView(
                TextView(ctx).apply {
                    text = label
                    textSize = 14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(pal.onSurface)
                },
                LinearLayout.LayoutParams(0, -2, 1f),
            )
            addView(valTv, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            addView(md3eChevron(ctx, pal))
        }
        return row to valTv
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
        val act = activity ?: run {
            onDismiss()
            return
        }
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
        SmartTalkingDetectionSensitivity.OUT_OF_RANGE -> "—"
    }

    private fun stcOutTimeLabel(ctx: Context, t: SmartTalkingModeOutTime): String = when (t) {
        SmartTalkingModeOutTime.FAST -> Lang.t(ctx, "短（约 5 秒）", "短（約 5 秒）", "Short (~5s)")
        SmartTalkingModeOutTime.MID -> Lang.t(ctx, "中（约 15 秒）", "中（約 15 秒）", "Standard (~15s)")
        SmartTalkingModeOutTime.SLOW -> Lang.t(ctx, "长（约 30 秒）", "長（約 30 秒）", "Long (~30s)")
        SmartTalkingModeOutTime.NONE -> Lang.t(ctx, "不自动关闭", "不自動關閉", "Do not close automatically")
        SmartTalkingModeOutTime.OUT_OF_RANGE -> "—"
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
        SafeListeningStatus.UNKNOWN -> "—"
    }

    private fun lpFull(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(-1, -2)

    private fun spacer(hPx: Int): View = View(requireContext()).apply {
        layoutParams = LinearLayout.LayoutParams(1, hPx)
    }

    private fun dp(v: Int): Int = Math.round(requireContext().resources.displayMetrics.density * v)
}
