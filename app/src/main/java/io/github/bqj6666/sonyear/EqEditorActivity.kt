package io.github.bqj6666.sonyear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.slider.Slider
import dev.sonypods.data.SonyHeadphoneUiState
import dev.sonypods.protocol.EqPresetId

/**
 * Material 3 Expressive Sony EQ editor:
 * - Official presets chip strip
 * - Clear Bass slider (when device supports it)
 * - Dynamic frequency band sliders (5-band or 10-band) + real-time curve preview
 */
class EqEditorActivity : BaseActivity() {
    private lateinit var pal: ThemeUtil.Palette
    private lateinit var statusTv: TextView
    private lateinit var presetRow: LinearLayout
    private lateinit var curveView: EqCurveView
    private lateinit var clearBassCard: LinearLayout
    private lateinit var clearBassCardWrap: View
    private lateinit var clearBassSlider: Slider
    private lateinit var clearBassVal: TextView
    private lateinit var bandsCard: LinearLayout
    private lateinit var bandsCardWrap: View
    private lateinit var bandsSectionTitle: View
    private lateinit var bandsBox: LinearLayout

    private var syncing = false
    private var lastBandSignature = ""
    private var lastPresetSignature = ""
    private val bandSliders = ArrayList<Slider>()
    private val bandValueTvs = ArrayList<TextView>()

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            render(SonyEngineManager.state.value)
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

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(28))
        }

        statusTv = TextView(this).apply {
            textSize = 13f
            setTextColor(pal.onVariant)
            setPadding(dp(4), 0, dp(4), dp(10))
        }
        box.addView(statusTv)

        curveView = EqCurveView(this, pal)
        box.addView(
            M3Ui.wrapInCard(this, pal, curveView),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) },
        )

        box.addView(M3Ui.sectionTitle(this, pal, Lang.t(this, "预设", "預設", "Presets")))
        val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
        }
        hScroll.addView(presetRow)
        box.addView(hScroll)

        // Clear Bass card
        clearBassCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
        }
        val cbHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        cbHead.addView(TextView(this).apply {
            text = "CLEAR BASS"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.onSurface)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        clearBassVal = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(pal.primary)
        }
        cbHead.addView(clearBassVal)
        clearBassCard.addView(cbHead)
        clearBassSlider = Slider(this).apply {
            valueFrom = -10f
            valueTo = 10f
            stepSize = 1f
            addOnChangeListener { _, v, _ ->
                clearBassVal.text = formatSigned(v.toInt())
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {}
                override fun onStopTrackingTouch(slider: Slider) {
                    if (!syncing) SonyControlBridge.setClearBass(slider.value.toInt())
                }
            })
        }
        clearBassCard.addView(clearBassSlider)
        clearBassCardWrap = M3Ui.wrapInCard(this, pal, clearBassCard)
        box.addView(
            clearBassCardWrap,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(12) },
        )

        // Dynamic EQ bands card
        bandsSectionTitle = M3Ui.sectionTitle(this, pal, Lang.t(this, "频段调节", "頻段調整", "Frequency Bands"))
        box.addView(bandsSectionTitle)
        bandsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        bandsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        bandsCard.addView(bandsBox)
        bandsCardWrap = M3Ui.wrapInCard(this, pal, bandsCard)
        box.addView(bandsCardWrap)

        page.sv.addView(box)
        setContentView(page.container)
        M3Ui.fitSystemBars(this, pal)
        render(SonyEngineManager.state.value)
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
        render(SonyEngineManager.state.value)
    }

    override fun onPause() {
        runCatching { unregisterReceiver(stateReceiver) }
        super.onPause()
    }

    private fun Slider.applyRangeAndValue(min: Float, max: Float, target: Float) {
        val safeMax = if (max > min) max else min + 1f
        val clamped = target.coerceIn(min, safeMax)
        if (valueFrom != min || valueTo != safeMax) {
            // Avoid IllegalStateException when current value falls outside the new [min, safeMax]
            value = clamped.coerceIn(valueFrom, valueTo)
            if (min <= valueTo) {
                valueFrom = min
                valueTo = safeMax
            } else {
                valueTo = safeMax
                valueFrom = min
            }
        }
        if (value != clamped) value = clamped
    }

    private fun render(s: SonyHeadphoneUiState) {
        val dev = s.connectedDevice
        val cap = s.eqUiCapability
        if (dev == null) {
            statusTv.text = Lang.t(this, "请先连接 Sony 耳机", "請先連線 Sony 耳機", "Connect Sony headphones first")
            clearBassCardWrap.visibility = View.GONE
            bandsSectionTitle.visibility = View.GONE
            bandsCardWrap.visibility = View.GONE
            return
        }
        val activePreset = s.eqState.preset
        statusTv.text = "${dev.name} · ${EqPresetNames.label(this, activePreset)}"

        val presets = cap?.availablePresets?.takeIf { it.isNotEmpty() }
            ?: s.connectedProfile?.capabilities?.eqConfig?.availablePresets
            ?: listOf(EqPresetId.OFF)
        val pSig = "${presets.joinToString(",")}|${activePreset?.name}"
        if (pSig != lastPresetSignature) {
            lastPresetSignature = pSig
            presetRow.removeAllViews()
            presets.forEach { preset ->
                val selected = preset == activePreset
                val chip = TextView(this).apply {
                    text = EqPresetNames.label(this@EqEditorActivity, preset)
                    textSize = 13f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    setTextColor(if (selected) pal.onPrimary else pal.onContainer)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(18).toFloat()
                        setColor(if (selected) pal.primary else pal.container)
                    }
                    setOnClickListener { SonyControlBridge.setEqPreset(preset) }
                }
                presetRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            }
        }

        syncing = true
        try {
            val hasCb = cap?.hasClearBass == true
            clearBassCardWrap.visibility = if (hasCb) View.VISIBLE else View.GONE
            if (hasCb) {
                val range = cap.clearBassDisplayRange
                val cb = (s.eqState.clearBass ?: 0).coerceIn(range.first, range.last)
                clearBassSlider.applyRangeAndValue(range.first.toFloat(), range.last.toFloat(), cb.toFloat())
                clearBassVal.text = formatSigned(cb)
            }

            val bands = s.eqState.bandSteps
            val labels = cap?.bandLabels.orEmpty()
            val bandRange = cap?.bandDisplayRange ?: (-10..10)
            val count = maxOf(labels.size, bands.size)
            val bSig = "$count|${labels.joinToString(",")}|${bandRange.first}..${bandRange.last}"
            if (count > 0) {
                bandsSectionTitle.visibility = View.VISIBLE
                bandsCardWrap.visibility = View.VISIBLE
                if (bSig != lastBandSignature) {
                    lastBandSignature = bSig
                    bandsBox.removeAllViews()
                    bandSliders.clear()
                    bandValueTvs.clear()
                    for (idx in 0 until count) {
                        val label = labels.getOrElse(idx) { "B${idx + 1}" }
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(0, dp(2), 0, dp(2))
                        }
                        row.addView(TextView(this).apply {
                            text = label
                            textSize = 12f
                            setTextColor(pal.onVariant)
                        }, LinearLayout.LayoutParams(dp(56), -2))
                        val valTv = TextView(this).apply {
                            textSize = 12f
                            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                            setTextColor(pal.primary)
                            gravity = Gravity.END
                        }
                        val slider = Slider(this).apply {
                            stepSize = 1f
                            applyRangeAndValue(
                                bandRange.first.toFloat(),
                                bandRange.last.toFloat(),
                                (bands.getOrNull(idx) ?: 0).toFloat(),
                            )
                            addOnChangeListener { _, v, _ ->
                                valTv.text = formatSigned(v.toInt())
                                if (!syncing) {
                                    curveView.updateBands(
                                        bandSliders.map { it.value },
                                        bandRange.first.toFloat(),
                                        bandRange.last.toFloat(),
                                    )
                                }
                            }
                            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                                override fun onStartTrackingTouch(slider: Slider) {}
                                override fun onStopTrackingTouch(slider: Slider) {
                                    if (!syncing) {
                                        SonyControlBridge.setCustomEqBand(idx, slider.value.toInt())
                                    }
                                }
                            })
                        }
                        row.addView(slider, LinearLayout.LayoutParams(0, -2, 1f))
                        row.addView(valTv, LinearLayout.LayoutParams(dp(36), -2))
                        bandSliders.add(slider)
                        bandValueTvs.add(valTv)
                        bandsBox.addView(row)
                    }
                }
                for (i in bandSliders.indices) {
                    val v = (bands.getOrNull(i) ?: 0).coerceIn(bandRange.first, bandRange.last)
                    bandSliders[i].applyRangeAndValue(bandRange.first.toFloat(), bandRange.last.toFloat(), v.toFloat())
                    bandValueTvs[i].text = formatSigned(v)
                }
                curveView.updateBands(
                    bandSliders.map { it.value },
                    bandRange.first.toFloat(),
                    bandRange.last.toFloat(),
                )
            } else {
                bandsSectionTitle.visibility = View.GONE
                bandsCardWrap.visibility = View.GONE
            }
        } finally {
            syncing = false
        }
    }

    private fun formatSigned(v: Int): String = if (v > 0) "+$v" else "$v"

    private fun dp(v: Int): Int = Math.round(resources.displayMetrics.density * v)

    private class EqCurveView(ctx: Context, private val pal: ThemeUtil.Palette) : View(ctx) {
        private var values: List<Float> = listOf(0f, 0f, 0f, 0f, 0f)
        private var minVal = -10f
        private var maxVal = 10f

        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.divider
            strokeWidth = ctx.resources.displayMetrics.density
            style = Paint.Style.STROKE
        }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.primary
            strokeWidth = ctx.resources.displayMetrics.density * 2.5f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.primary
            style = Paint.Style.FILL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = Math.round(132 * resources.displayMetrics.density)
            setMeasuredDimension(w, h)
        }

        fun updateBands(newValues: List<Float>, min: Float, max: Float) {
            values = newValues.ifEmpty { listOf(0f) }
            minVal = min
            maxVal = if (max > min) max else min + 1f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val padH = 20f * resources.displayMetrics.density
            val padV = 18f * resources.displayMetrics.density
            val w = width - padH * 2
            val h = height - padV * 2
            if (w <= 0 || h <= 0) return

            val midY = padV + h / 2f
            canvas.drawLine(padH, midY, padH + w, midY, gridPaint)
            canvas.drawLine(padH, padV, padH + w, padV, gridPaint)
            canvas.drawLine(padH, padV + h, padH + w, padV + h, gridPaint)

            val n = values.size
            val pts = values.mapIndexed { i, v ->
                val x = if (n == 1) padH + w / 2f else padH + w * i / (n - 1).toFloat()
                val frac = ((v - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
                val y = padV + h * (1f - frac)
                x to y
            }
            val path = Path()
            pts.forEachIndexed { idx, (x, y) ->
                if (idx == 0) path.moveTo(x, y) else {
                    val (px, py) = pts[idx - 1]
                    val cx = (px + x) / 2f
                    path.cubicTo(cx, py, cx, y, x, y)
                }
            }
            canvas.drawPath(path, linePaint)
            val r = 4f * resources.displayMetrics.density
            pts.forEach { (x, y) -> canvas.drawCircle(x, y, r, dotPaint) }
        }
    }
}
