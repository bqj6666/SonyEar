package io.github.bqj6666.sonyear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.annotation.SuppressLint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.loadingindicator.LoadingIndicator
import com.google.android.material.slider.Slider
import dev.sonypods.data.SonyHeadphoneUiState
import dev.sonypods.headphones.HeadphoneFeature
import dev.sonypods.protocol.EqEbbInquiredType
import dev.sonypods.protocol.EqPresetId

/**
 * Material 3 Expressive Sony EQ editor aligned with the app's card, chip, slider,
 * and action styling while driving Sony's live Tandem EQ protocol.
 */
class EqEditorActivity : BaseActivity() {
    private lateinit var pal: ThemeUtil.Palette

    private lateinit var loadingBox: LinearLayout
    private lateinit var emptyBox: LinearLayout
    private lateinit var emptyIcon: ImageView
    private lateinit var statusTv: TextView
    private lateinit var emptyRefreshBtn: MaterialButton

    private lateinit var contentBox: LinearLayout
    private lateinit var deviceMetaTv: TextView
    private lateinit var curveCardWrap: View
    private lateinit var curveView: EqCurveView

    private lateinit var clearBassSectionTitle: View
    private lateinit var clearBassCardWrap: View
    private lateinit var clearBassSlider: Slider
    private lateinit var clearBassVal: TextView

    private lateinit var bandsSectionTitle: View
    private lateinit var bandsCardWrap: View
    private lateinit var bandsBox: LinearLayout
    private var bandsFootTv: TextView? = null

    private lateinit var actionRow: LinearLayout
    private lateinit var refreshBtn: MaterialButton
    private lateinit var resetBtn: MaterialButton

    private lateinit var presetsSectionTitle: View
    private lateinit var presetScroll: HorizontalScrollView
    private lateinit var presetRow: LinearLayout
    private lateinit var hintTv: TextView

    private var syncing = false
    private var draggingSlider: Slider? = null
    private var lastBandSignature = ""
    private var lastPresetListSignature = ""
    private var currentBandRange: IntRange = -10..10
    private var currentBandLabels: List<String> = emptyList()
    private val bandSliders = ArrayList<Slider>()
    private val bandValueTvs = ArrayList<TextView>()
    private val presetButtons = LinkedHashMap<EqPresetId, MaterialButton>()

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (isFinishing || isDestroyed) return
            render(SonyEngineManager.currentState())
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
            Lang.t(this, "均衡器", "等化器", "Equalizer"),
        ) { finish() }
        page.sv.clipToPadding = false

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val basePadB = dp(24)
            setPadding(dp(12), dp(16), dp(12), basePadB)
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
                val extraBottom = (navBottom - page.sv.paddingBottom).coerceAtLeast(0)
                v.setPadding(dp(12), dp(16), dp(12), basePadB + extraBottom)
                insets
            }
        }

        // Loading state (while reading initial capabilities on a connected headset)
        loadingBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(72), dp(24), dp(72))
            visibility = View.GONE
        }
        val loader = LoadingIndicator(this).apply {
            indicatorSize = dp(48)
            setIndicatorColor(pal.primary)
        }
        loadingBox.addView(loader)
        loadingBox.addView(TextView(this).apply {
            text = Lang.t(this@EqEditorActivity, "正在读取耳机参数…", "正在讀取耳機參數…", "Reading from headset…")
            textSize = 14f
            setTextColor(pal.onVariant)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })
        body.addView(loadingBox, LinearLayout.LayoutParams(-1, -2))

        // Disconnected / diagnostic / unsupported empty state
        emptyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(56), dp(24), dp(28))
            visibility = View.GONE
        }
        val emptyChip = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.container)
            }
        }
        emptyIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_eq)
            imageTintList = ColorStateList.valueOf(pal.onContainer)
        }
        emptyChip.addView(emptyIcon, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        emptyBox.addView(emptyChip, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            bottomMargin = dp(16)
        })
        statusTv = TextView(this).apply {
            textSize = 14f
            setTextColor(pal.onVariant)
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(dp(12), dp(2), dp(12), dp(12))
        }
        emptyBox.addView(statusTv, LinearLayout.LayoutParams(-1, -2))
        emptyRefreshBtn = M3Ui.textActionButton(
            this,
            pal,
            Lang.t(this, "刷新状态", "重新整理狀態", "Refresh"),
        ) {
            SonyEngineManager.refreshBasics(force = true)
        }
        emptyBox.addView(emptyRefreshBtn, LinearLayout.LayoutParams(-2, -2).apply {
            topMargin = dp(4)
            gravity = Gravity.CENTER_HORIZONTAL
        })
        body.addView(emptyBox, LinearLayout.LayoutParams(-1, -2))

        // Active EQ content
        contentBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        deviceMetaTv = TextView(this).apply {
            textSize = 13f
            setTextColor(pal.onVariant)
            setPadding(dp(12), 0, dp(12), dp(12))
        }
        contentBox.addView(deviceMetaTv, LinearLayout.LayoutParams(-1, -2))

        // Frequency response preview card
        curveView = EqCurveView(this, pal)
        val curveHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            addView(curveView, LinearLayout.LayoutParams(-1, dp(168)))
        }
        curveCardWrap = M3Ui.groupCard(this, pal, curveHolder)
        contentBox.addView(curveCardWrap, LinearLayout.LayoutParams(-1, -2))

        // Clear Bass card
        clearBassSectionTitle = M3Ui.sectionTitle(this, pal, "Clear Bass")
        contentBox.addView(clearBassSectionTitle)
        val clearBassRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(6))
        }
        val cbHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        cbHead.addView(TextView(this).apply {
            text = Lang.t(this@EqEditorActivity, "低音增强", "低音增強", "Bass level")
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        clearBassVal = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.primary)
        }
        cbHead.addView(clearBassVal, LinearLayout.LayoutParams(-2, -2))
        clearBassRow.addView(cbHead, LinearLayout.LayoutParams(-1, -2))

        clearBassSlider = Slider(this).apply {
            valueFrom = -10f
            valueTo = 10f
            stepSize = 1f
            setLabelFormatter { v -> formatSigned(Math.round(v)) }
            addOnChangeListener { _, v, _ ->
                clearBassVal.text = formatSigned(Math.round(v))
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {
                    draggingSlider = slider
                }

                override fun onStopTrackingTouch(slider: Slider) {
                    if (draggingSlider === slider) draggingSlider = null
                    if (!syncing) {
                        SonyControlBridge.setClearBass(Math.round(slider.value))
                    }
                }
            })
            setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL && draggingSlider === this) {
                    draggingSlider = null
                }
                false
            }
        }
        clearBassRow.addView(clearBassSlider, LinearLayout.LayoutParams(-1, -2))
        clearBassCardWrap = M3Ui.groupCard(this, pal, clearBassRow)
        contentBox.addView(clearBassCardWrap, LinearLayout.LayoutParams(-1, -2))

        // Dynamic frequency band sliders card (5-band or 10-band)
        bandsSectionTitle = M3Ui.sectionTitle(
            this,
            pal,
            Lang.t(this, "频段", "頻段", "Bands"),
        )
        contentBox.addView(bandsSectionTitle)
        bandsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        bandsCardWrap = M3Ui.groupCard(this, pal, bandsBox)
        contentBox.addView(bandsCardWrap, LinearLayout.LayoutParams(-1, -2))

        // Primary & secondary actions row (matching M3E filled medium + text button rhythm)
        actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        refreshBtn = M3Ui.actionButton(
            this,
            Lang.t(this, "刷新状态", "重新整理狀態", "Refresh"),
            R.drawable.ic_refresh,
            pal.primary,
            pal.onPrimary,
            View.OnClickListener { SonyEngineManager.refreshBasics(force = true) },
            medium = true,
        )
        actionRow.addView(refreshBtn, LinearLayout.LayoutParams(-2, -2))
        resetBtn = M3Ui.textActionButton(
            this,
            pal,
            Lang.t(this, "全部归零", "全部歸零", "Reset to flat"),
        ) {
            resetToFlat()
        }
        resetBtn.isEnabled = false
        resetBtn.alpha = 0.38f
        actionRow.addView(resetBtn, LinearLayout.LayoutParams(-2, -2).apply {
            marginStart = dp(8)
        })
        contentBox.addView(actionRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(16)
            bottomMargin = dp(4)
        })

        // Presets chip strip
        presetsSectionTitle = M3Ui.sectionTitle(
            this,
            pal,
            Lang.t(this, "预设", "預設", "Presets"),
        )
        contentBox.addView(presetsSectionTitle)
        presetScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(2), dp(12), dp(6))
        }
        presetScroll.addView(presetRow, LinearLayout.LayoutParams(-2, -2))
        contentBox.addView(presetScroll, LinearLayout.LayoutParams(-1, -2))

        hintTv = TextView(this).apply {
            textSize = 12f
            setTextColor(pal.onVariant)
            setPadding(dp(16), dp(12), dp(16), dp(8))
            text = Lang.t(
                this@EqEditorActivity,
                "实时调节 Sony 耳机均衡器；松开滑块后写入耳机，切换预设会覆盖当前频段。",
                "即時調整 Sony 耳機等化器；放開滑桿後寫入耳機，切換預設會覆蓋目前頻段。",
                "Live Sony EQ tuning. Changes apply when you release a slider; switching presets overwrites current bands.",
            )
        }
        contentBox.addView(hintTv, LinearLayout.LayoutParams(-1, -2))

        body.addView(contentBox, LinearLayout.LayoutParams(-1, -2))
        page.sv.addView(body, LinearLayout.LayoutParams(-1, -2))
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
        render(SonyEngineManager.currentState())
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(SonyEngineManager.ACTION_STATE_UPDATED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(stateReceiver, filter)
        }
        render(SonyEngineManager.currentState())
    }

    override fun onPause() {
        draggingSlider = null
        runCatching { unregisterReceiver(stateReceiver) }
        super.onPause()
    }

    private fun showLoading() {
        loadingBox.visibility = View.VISIBLE
        emptyBox.visibility = View.GONE
        contentBox.visibility = View.GONE
    }

    private fun showEmpty(message: String, isError: Boolean, showRefresh: Boolean) {
        loadingBox.visibility = View.GONE
        contentBox.visibility = View.GONE
        emptyBox.visibility = View.VISIBLE
        emptyIcon.imageTintList = ColorStateList.valueOf(if (isError) pal.red else pal.onContainer)
        statusTv.text = message
        statusTv.setTextColor(if (isError) pal.red else pal.onVariant)
        emptyRefreshBtn.visibility = if (showRefresh) View.VISIBLE else View.GONE
    }

    private fun showContent() {
        loadingBox.visibility = View.GONE
        emptyBox.visibility = View.GONE
        contentBox.visibility = View.VISIBLE
    }

    private fun resetToFlat() {
        val s = SonyEngineManager.currentState()
        if (s.connectedDevice == null || !s.deviceInfo.protocolReady) return
        SonyControlBridge.resetCustomEqToFlat()
        render(SonyEngineManager.currentState())
    }

    private fun Slider.applyRangeAndValue(min: Float, max: Float, target: Float) {
        val safeMax = if (max > min) max else min + 1f
        val clamped = target.coerceIn(min, safeMax)
        if (valueFrom != min || valueTo != safeMax) {
            // Avoid IllegalStateException when current value falls outside the new [min, safeMax]
            // or when stepSize conflicts with the intermediate range during update.
            val prevStep = stepSize
            if (prevStep > 0f) stepSize = 0f
            value = clamped.coerceIn(valueFrom, valueTo)
            if (min <= valueTo) {
                valueFrom = min
                valueTo = safeMax
            } else {
                valueTo = safeMax
                valueFrom = min
            }
            if (value != clamped) value = clamped
            if (prevStep > 0f) stepSize = prevStep
        } else {
            val snapped = if (stepSize > 0f) {
                val steps = Math.round((clamped - min) / stepSize)
                (min + steps * stepSize).coerceIn(min, safeMax)
            } else {
                clamped
            }
            if (value != snapped) value = snapped
        }
    }

    private fun render(s: SonyHeadphoneUiState) {
        val dev = s.connectedDevice
        val cap = s.eqUiCapability
        if (dev == null) {
            draggingSlider = null
            clearBassSectionTitle.visibility = View.GONE
            clearBassCardWrap.visibility = View.GONE
            bandsSectionTitle.visibility = View.GONE
            bandsCardWrap.visibility = View.GONE
            curveCardWrap.visibility = View.GONE
            presetsSectionTitle.visibility = View.GONE
            presetScroll.visibility = View.GONE
            showEmpty(
                Lang.t(this, "请先连接 Sony 耳机", "請先連線 Sony 耳機", "Connect Sony headphones first"),
                isError = false,
                showRefresh = false,
            )
            return
        }
        val diag = s.endpointDiagnostic
        if (diag != null) {
            showEmpty(diag.reason, isError = true, showRefresh = true)
            return
        }
        val bands = s.eqState.bandSteps
        if (!s.capabilitiesKnown && cap == null && bands.isEmpty()) {
            showLoading()
            return
        }

        val presets = cap?.availablePresets?.takeIf { it.isNotEmpty() }
            ?: s.connectedProfile?.capabilities?.eqConfig?.availablePresets.orEmpty()
        val hasCb = cap?.hasClearBass == true
        val visibleCount = cap?.visibleBandCount ?: 0
        val count = if (bands.isNotEmpty()) maxOf(visibleCount, bands.size) else visibleCount
        val rawLabels = cap?.bandLabels.orEmpty()
        val labels = List(count) { idx -> rawLabels.getOrElse(idx) { "B${idx + 1}" } }
        val bandRange = cap?.bandDisplayRange ?: (-10..10)

        if (presets.isEmpty() && !hasCb && count == 0) {
            showEmpty(
                Lang.t(this, "当前耳机不支持均衡器调节", "目前耳機不支援等化器調整", "Equalizer is not supported on this headset"),
                isError = false,
                showRefresh = true,
            )
            return
        }

        showContent()
        val activePreset = s.eqState.preset
        val metaParts = ArrayList<String>(2)
        metaParts.add(dev.name)
        if (activePreset != null) {
            metaParts.add(EqPresetNames.label(this, activePreset))
        }
        deviceMetaTv.text = metaParts.joinToString(" · ")

        val protocolReady = s.deviceInfo.protocolReady
        val canWriteEq = protocolReady && SonyEngineManager.canWriteFeature(s, HeadphoneFeature.EQ)
        val canWriteCb = protocolReady && SonyEngineManager.canWriteFeature(s, HeadphoneFeature.CLEAR_BASS)
        val writeType = s.connectedProfile?.capabilities?.eqConfig?.writeInquiredType
        val canEditBands = canWriteEq && writeType !in setOf(
            EqEbbInquiredType.PRESET_EQ_NONCUSTOMIZABLE,
            EqEbbInquiredType.SOUND_EFFECT,
        )

        // Presets chip strip (rebuild only when list changes so press morph springs animate cleanly)
        val hasPresets = presets.isNotEmpty()
        presetsSectionTitle.visibility = if (hasPresets) View.VISIBLE else View.GONE
        presetScroll.visibility = if (hasPresets) View.VISIBLE else View.GONE
        if (hasPresets) {
            val listSig = presets.joinToString(",") { it.name }
            if (listSig != lastPresetListSignature) {
                lastPresetListSignature = listSig
                presetRow.removeAllViews()
                presetButtons.clear()
                presets.forEachIndexed { idx, preset ->
                    val btn = pill(
                        text = EqPresetNames.label(this, preset),
                        selected = preset == activePreset,
                        enabled = canWriteEq,
                        preset = preset,
                    ) {
                        val currentActive = SonyEngineManager.currentState().eqState.preset
                        if (preset != currentActive) {
                            SonyControlBridge.setEqPreset(preset)
                        }
                        render(SonyEngineManager.currentState())
                    }
                    presetButtons[preset] = btn
                    presetRow.addView(btn, LinearLayout.LayoutParams(-2, -2).apply {
                        if (idx < presets.lastIndex) marginEnd = dp(8)
                    })
                }
            } else {
                presetButtons.forEach { (preset, btn) ->
                    val wantChecked = preset == activePreset
                    if (btn.isChecked != wantChecked) btn.isChecked = wantChecked
                    btn.isEnabled = canWriteEq
                    btn.alpha = if (canWriteEq) 1f else 0.38f
                }
            }
        }

        syncing = true
        try {
            clearBassSectionTitle.visibility = if (hasCb) View.VISIBLE else View.GONE
            clearBassCardWrap.visibility = if (hasCb) View.VISIBLE else View.GONE
            if (hasCb) {
                val cbRange = cap?.clearBassDisplayRange ?: (-10..10)
                val cb = (s.eqState.clearBass ?: 0).coerceIn(cbRange.first, cbRange.last)
                clearBassSlider.isEnabled = canWriteCb
                if (draggingSlider !== clearBassSlider) {
                    clearBassSlider.applyRangeAndValue(
                        cbRange.first.toFloat(),
                        cbRange.last.toFloat(),
                        cb.toFloat(),
                    )
                    clearBassVal.text = formatSigned(cb)
                }
            }

            val hasBands = count > 0
            curveCardWrap.visibility = if (hasBands) View.VISIBLE else View.GONE
            bandsSectionTitle.visibility = if (hasBands) View.VISIBLE else View.GONE
            bandsCardWrap.visibility = if (hasBands) View.VISIBLE else View.GONE

            currentBandRange = bandRange
            currentBandLabels = labels

            if (hasBands) {
                val bSig = "$count|${labels.joinToString(",")}|${bandRange.first}..${bandRange.last}"
                if (bSig != lastBandSignature) {
                    lastBandSignature = bSig
                    bandsBox.removeAllViews()
                    bandSliders.clear()
                    bandValueTvs.clear()
                    for (idx in 0 until count) {
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(16), dp(10), dp(16), dp(2))
                        }
                        val top = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        top.addView(TextView(this).apply {
                            text = labels[idx]
                            textSize = 14f
                            setTextColor(pal.onSurface)
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                        val valTv = TextView(this).apply {
                            textSize = 14f
                            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                            setTextColor(pal.primary)
                        }
                        top.addView(valTv, LinearLayout.LayoutParams(-2, -2))
                        row.addView(top, LinearLayout.LayoutParams(-1, -2))

                        val slider = Slider(this).apply {
                            stepSize = 1f
                            setLabelFormatter { v -> formatSigned(Math.round(v)) }
                            applyRangeAndValue(
                                bandRange.first.toFloat(),
                                bandRange.last.toFloat(),
                                (bands.getOrNull(idx) ?: 0).toFloat(),
                            )
                            addOnChangeListener { _, v, _ ->
                                valTv.text = formatSigned(Math.round(v))
                                if (!syncing) {
                                    curveView.updateBands(
                                        bandSliders.map { it.value },
                                        currentBandRange.first.toFloat(),
                                        currentBandRange.last.toFloat(),
                                        currentBandLabels,
                                    )
                                }
                            }
                            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                                override fun onStartTrackingTouch(slider: Slider) {
                                    draggingSlider = slider
                                }

                                override fun onStopTrackingTouch(slider: Slider) {
                                    if (draggingSlider === slider) draggingSlider = null
                                    if (!syncing) {
                                        SonyControlBridge.setCustomEqBand(idx, Math.round(slider.value))
                                    }
                                }
                            })
                            setOnTouchListener { _, ev ->
                                if (ev.actionMasked == MotionEvent.ACTION_CANCEL && draggingSlider === this) {
                                    draggingSlider = null
                                }
                                false
                            }
                        }
                        row.addView(slider, LinearLayout.LayoutParams(-1, -2))
                        bandsBox.addView(row, LinearLayout.LayoutParams(-1, -2))
                        bandSliders.add(slider)
                        bandValueTvs.add(valTv)
                        if (idx < count - 1) {
                            bandsBox.addView(divider())
                        }
                    }
                    bandsFootTv = TextView(this).apply {
                        textSize = 12f
                        setTextColor(pal.onVariant)
                        setPadding(dp(16), dp(6), dp(16), dp(12))
                    }
                    bandsBox.addView(bandsFootTv, LinearLayout.LayoutParams(-1, -2))
                }

                for (i in bandSliders.indices) {
                    val sl = bandSliders[i]
                    sl.isEnabled = canEditBands && (i in bands.indices || (cap != null && i < cap.visibleBandCount))
                    if (draggingSlider !== sl) {
                        val v = (bands.getOrNull(i) ?: 0).coerceIn(bandRange.first, bandRange.last)
                        sl.applyRangeAndValue(
                            bandRange.first.toFloat(),
                            bandRange.last.toFloat(),
                            v.toFloat(),
                        )
                        bandValueTvs[i].text = formatSigned(v)
                    }
                }
                bandsFootTv?.text = Lang.t(
                    this,
                    "共 $count 段 · 范围 ${formatSigned(bandRange.first)} 至 ${formatSigned(bandRange.last)}",
                    "共 $count 段 · 範圍 ${formatSigned(bandRange.first)} 至 ${formatSigned(bandRange.last)}",
                    "$count bands · Range ${formatSigned(bandRange.first)} to ${formatSigned(bandRange.last)}",
                )
                curveView.updateBands(
                    bandSliders.map { it.value },
                    bandRange.first.toFloat(),
                    bandRange.last.toFloat(),
                    labels,
                )
            }
        } finally {
            syncing = false
        }

        val hasNonZeroClearBass = hasCb && canWriteCb && (s.eqState.clearBass ?: 0) != 0
        val hasNonZeroBand = canEditBands && s.eqState.bandSteps.any { it != 0 }
        val canReset = hasNonZeroClearBass || hasNonZeroBand
        resetBtn.isEnabled = canReset
        resetBtn.alpha = if (canReset) 1f else 0.38f
    }

    private fun pill(
        text: String,
        selected: Boolean,
        enabled: Boolean,
        preset: EqPresetId,
        onClick: () -> Unit,
    ): MaterialButton {
        val checkedState = intArrayOf(android.R.attr.state_checked)
        val defaultState = intArrayOf()
        return MaterialButton(this).apply {
            this.text = text
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isAllCaps = false
            isSingleLine = true
            isCheckable = true
            isChecked = selected
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.38f
            insetTop = 0
            insetBottom = 0
            insetLeft = 0
            insetRight = 0
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(40)
            minimumHeight = dp(40)
            setPadding(dp(16), 0, dp(16), 0)
            strokeWidth = dp(1)
            strokeColor = ColorStateList(
                arrayOf(checkedState, defaultState),
                intArrayOf(Color.TRANSPARENT, pal.cardStroke),
            )
            backgroundTintList = ColorStateList(
                arrayOf(checkedState, defaultState),
                intArrayOf(pal.secondaryContainer, pal.surfaceContainerHigh),
            )
            setTextColor(ColorStateList(
                arrayOf(checkedState, defaultState),
                intArrayOf(pal.onSecondaryContainer, pal.onSurface),
            ))
            M3Ui.attachPressMorph(this@EqEditorActivity, this, 20f, 10f, checkedDp = 12f)
            setOnClickListener {
                onClick()
                // Keep chip selection driven by live protocol state rather than blind toggle
                val updatedActive = SonyEngineManager.currentState().eqState.preset
                val wantChecked = preset == updatedActive
                if (isChecked != wantChecked) isChecked = wantChecked
            }
        }
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(pal.divider)
        layoutParams = LinearLayout.LayoutParams(-1, maxOf(1, M3Ui.hairline(this@EqEditorActivity))).apply {
            marginStart = dp(16)
            marginEnd = dp(16)
        }
    }

    private fun formatSigned(v: Int): String = if (v > 0) "+$v" else "$v"

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)

    /**
     * Rounded EQ response preview card: zero baseline, subtle horizontal/vertical grid,
     * smooth bezier curve with vertical gradient fill, ringed control points, and band labels.
     */
    private class EqCurveView(ctx: Context, private val pal: ThemeUtil.Palette) : View(ctx) {
        private var values: List<Float> = listOf(0f, 0f, 0f, 0f, 0f)
        private var labels: List<String> = emptyList()
        private var minVal = -10f
        private var maxVal = 10f

        private val density = ctx.resources.displayMetrics.density
        private val scaledDensity = ctx.resources.displayMetrics.scaledDensity
        private val chartRect = RectF()
        private val clipPath = Path()
        private val linePath = Path()
        private val areaPath = Path()

        private var gradientTop = Float.NaN
        private var gradientBottom = Float.NaN

        private val chartBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = ColorUtils.setAlphaComponent(pal.surfaceContainerHigh, if (pal.dark) 110 else 150)
        }
        private val chartBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1f, density * 0.75f)
            color = pal.divider
        }
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(pal.outline, 48)
            strokeWidth = maxOf(1f, density * 0.75f)
            style = Paint.Style.STROKE
        }
        private val vGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(pal.outline, 28)
            strokeWidth = maxOf(1f, density * 0.75f)
            style = Paint.Style.STROKE
        }
        private val zeroLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(pal.outline, 118)
            strokeWidth = maxOf(1f, density * 1.2f)
            style = Paint.Style.STROKE
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.primary
            strokeWidth = density * 2.5f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.card
            style = Paint.Style.FILL
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.primary
            style = Paint.Style.FILL
        }
        private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.onVariant
            textSize = 10f * scaledDensity
            textAlign = Paint.Align.RIGHT
        }
        private val freqTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.onVariant
            textSize = 10f * scaledDensity
            textAlign = Paint.Align.CENTER
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = Math.round(168 * density)
            setMeasuredDimension(w, h)
        }

        fun updateBands(
            newValues: List<Float>,
            min: Float,
            max: Float,
            newLabels: List<String> = labels,
        ) {
            values = newValues.ifEmpty { listOf(0f) }
            labels = newLabels
            minVal = min
            maxVal = if (max > min) max else min + 1f
            invalidate()
        }

        private fun compactLabel(raw: String, bandCount: Int): String {
            if (bandCount <= 6) return raw
            return raw.replace(" ", "")
                .replace("kHz", "k", ignoreCase = true)
                .replace("Hz", "", ignoreCase = true)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val padLeft = 36f * density
            val padRight = 14f * density
            val padTop = 14f * density
            val padBottom = 28f * density
            val chartLeft = padLeft
            val chartRight = width - padRight
            val chartTop = padTop
            val chartBottom = height - padBottom
            val w = chartRight - chartLeft
            val h = chartBottom - chartTop
            if (w <= 0f || h <= 0f) return

            val corner = 14f * density
            chartRect.set(chartLeft, chartTop, chartRight, chartBottom)
            canvas.drawRoundRect(chartRect, corner, corner, chartBgPaint)

            val innerPadX = 12f * density
            val plotLeft = chartLeft + innerPadX
            val plotWidth = (w - innerPadX * 2f).coerceAtLeast(1f)
            val plotPadY = 12f * density
            val plotTop = chartTop + plotPadY
            val plotHeight = (h - plotPadY * 2f).coerceAtLeast(1f)

            val span = (maxVal - minVal).coerceAtLeast(1f)
            val zeroFrac = ((0f - minVal) / span).coerceIn(0f, 1f)
            val zeroY = plotTop + plotHeight * (1f - zeroFrac)

            // Subtle quarter & three-quarter grid lines
            canvas.drawLine(chartLeft, plotTop, chartRight, plotTop, gridPaint)
            canvas.drawLine(chartLeft, plotTop + plotHeight, chartRight, plotTop + plotHeight, gridPaint)
            canvas.drawLine(chartLeft, plotTop + plotHeight * 0.25f, chartRight, plotTop + plotHeight * 0.25f, gridPaint)
            canvas.drawLine(chartLeft, plotTop + plotHeight * 0.75f, chartRight, plotTop + plotHeight * 0.75f, gridPaint)
            // Zero baseline
            canvas.drawLine(chartLeft, zeroY, chartRight, zeroY, zeroLinePaint)

            // Left scale labels (max / 0 / min)
            val fm = axisTextPaint.fontMetrics
            val halfCap = -(fm.ascent + fm.descent) / 2f
            val axisX = chartLeft - 6f * density
            canvas.drawText(formatAxis(maxVal.toInt()), axisX, plotTop + halfCap, axisTextPaint)
            canvas.drawText("0", axisX, zeroY + halfCap, axisTextPaint)
            canvas.drawText(formatAxis(minVal.toInt()), axisX, plotTop + plotHeight + halfCap, axisTextPaint)

            val n = values.size
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            for (i in 0 until n) {
                val x = if (n == 1) plotLeft + plotWidth / 2f else plotLeft + plotWidth * i / (n - 1).toFloat()
                val frac = ((values[i] - minVal) / span).coerceIn(0f, 1f)
                val y = plotTop + plotHeight * (1f - frac)
                xs[i] = x
                ys[i] = y
                canvas.drawLine(x, chartTop, x, chartBottom, vGridPaint)
            }

            linePath.reset()
            linePath.moveTo(chartLeft, ys[0])
            linePath.lineTo(xs[0], ys[0])
            for (i in 1 until n) {
                val cx = (xs[i - 1] + xs[i]) / 2f
                linePath.cubicTo(cx, ys[i - 1], cx, ys[i], xs[i], ys[i])
            }
            linePath.lineTo(chartRight, ys[n - 1])

            areaPath.reset()
            areaPath.moveTo(chartLeft, chartBottom)
            areaPath.lineTo(chartLeft, ys[0])
            areaPath.lineTo(xs[0], ys[0])
            for (i in 1 until n) {
                val cx = (xs[i - 1] + xs[i]) / 2f
                areaPath.cubicTo(cx, ys[i - 1], cx, ys[i], xs[i], ys[i])
            }
            areaPath.lineTo(chartRight, ys[n - 1])
            areaPath.lineTo(chartRight, chartBottom)
            areaPath.close()

            if (gradientTop != chartTop || gradientBottom != chartBottom) {
                gradientTop = chartTop
                gradientBottom = chartBottom
                fillPaint.shader = LinearGradient(
                    0f,
                    chartTop,
                    0f,
                    chartBottom,
                    ColorUtils.setAlphaComponent(pal.primary, if (pal.dark) 88 else 64),
                    ColorUtils.setAlphaComponent(pal.primary, 6),
                    Shader.TileMode.CLAMP,
                )
            }

            clipPath.reset()
            clipPath.addRoundRect(chartRect, corner, corner, Path.Direction.CW)
            val saveCount = canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawPath(areaPath, fillPaint)
            canvas.drawPath(linePath, linePaint)
            canvas.restoreToCount(saveCount)

            canvas.drawRoundRect(chartRect, corner, corner, chartBorderPaint)

            val haloR = if (n > 7) 4.5f * density else 5.5f * density
            val dotR = if (n > 7) 3f * density else 3.75f * density
            for (i in 0 until n) {
                canvas.drawCircle(xs[i], ys[i], haloR, haloPaint)
                canvas.drawCircle(xs[i], ys[i], dotR, dotPaint)
            }

            // Bottom frequency labels
            freqTextPaint.textSize = (if (n > 7) 9f else 10f) * scaledDensity
            val labelY = chartBottom + 16f * density
            for (i in 0 until n) {
                val raw = labels.getOrNull(i) ?: continue
                canvas.drawText(compactLabel(raw, n), xs[i], labelY, freqTextPaint)
            }
        }

        private fun formatAxis(v: Int): String = if (v > 0) "+$v" else "$v"
    }
}
