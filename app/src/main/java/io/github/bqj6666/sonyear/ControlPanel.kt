package io.github.bqj6666.sonyear

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import dev.sonypods.protocol.ConnectionQualityMode

/**
 * Shared Sony-only control panel used inside AOSP Bluetooth Device Details.
 * Strictly excludes Moondrop/GAIA controls (Gain, LED, Spatial, Head Tracking, LHDC/LDAC/LC3).
 */
object ControlPanel {
    interface Callbacks {
        fun setAncMode(mode: Int)
        fun setAmbientLevel(level: Int)
        fun setAmbientVoiceMode(enabled: Boolean)
        fun setWindNoiseReduction(enabled: Boolean)
        fun setDseeEnabled(enabled: Boolean)
        fun setConnectionQuality(mode: ConnectionQualityMode)
    }

    data class State(
        val connected: Boolean = false,
        val ready: Boolean = false,
        val ancSupported: Boolean = false,
        val ancMode: Int = -1,
        val ambientLevel: Int = 10,
        val ambientVoice: Boolean = false,
        val supportsAmbient: Boolean = false,
        val windSupported: Boolean = false,
        val windOn: Boolean = false,
        val dseeSupported: Boolean = false,
        val dseeOn: Boolean = false,
        val dseeGen: String = "",
        val connQualitySupported: Boolean = false,
        val connQualityMode: String = "",
        val connQualityEnabled: Boolean = true,
        val connQualitySwitching: Boolean = false,
    )

    fun buildAncRow(ctx: Context, pal: ThemeUtil.Palette, onPick: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            tag = "sonyear_anc_row"
            setPadding(dp(ctx, 16), dp(ctx, 6), dp(ctx, 16), dp(ctx, 8))
        }
        val labels = SonyAncModel.modeNames(ctx)
        for (i in SonyAncModel.SUPPORTED_MODES.indices) {
            val mode = SonyAncModel.SUPPORTED_MODES[i]
            val btn = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                tag = "sonyear_anc_btn_$mode"
                setPadding(dp(ctx, 6), dp(ctx, 10), dp(ctx, 6), dp(ctx, 10))
                setOnClickListener { onPick(mode) }
                addView(ImageView(ctx).apply {
                    tag = "m_icon"
                    setImageResource(SonyAncModel.modeIconRes(mode))
                }, LinearLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22)).apply { bottomMargin = dp(ctx, 4) })
                addView(TextView(ctx).apply {
                    tag = "m_text"
                    text = labels[mode]
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                })
            }
            row.addView(btn, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (i < 2) marginEnd = dp(ctx, 8)
            })
        }
        return row
    }

    fun buildSonyCard(
        ctx: Context,
        pal: ThemeUtil.Palette,
        callbacks: Callbacks,
    ): LinearLayout {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            tag = "sonyear_sony_card"
            setPadding(dp(ctx, 16), dp(ctx, 4), dp(ctx, 16), dp(ctx, 4))
        }

        // Ambient sound slider + voice focus
        val ambBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            tag = "sonyear_amb_box"
            visibility = View.GONE
            setPadding(0, dp(ctx, 6), 0, dp(ctx, 4))
        }
        val ambHead = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        ambHead.addView(TextView(ctx).apply {
            text = Lang.t(ctx, "环境声等级", "環境聲等級", "Ambient sound level")
            textSize = 14f
            setTextColor(pal.onSurface)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val ambVal = TextView(ctx).apply {
            tag = "sonyear_amb_val"
            textSize = 14f
            setTextColor(pal.primary)
        }
        ambHead.addView(ambVal)
        ambBox.addView(ambHead)
        val ambSlider = Slider(ctx).apply {
            tag = "sonyear_amb_slider"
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
                    if (slider.tag == "sonyear_amb_slider_live") {
                        callbacks.setAmbientLevel(slider.value.toInt())
                    }
                }
            })
        }
        ambBox.addView(ambSlider)
        val (voiceRow, _) = buildSwitchRow(ctx, pal, "sonyear_voice_row", "sonyear_voice_sw",
            Lang.t(ctx, "关注人声", "關注人聲", "Focus on voice")) { on ->
            callbacks.setAmbientVoiceMode(on)
        }
        ambBox.addView(voiceRow)
        card.addView(ambBox)

        // Wind noise reduction
        val (windRow, _) = buildSwitchRow(ctx, pal, "sonyear_wind_row", "sonyear_wind_sw",
            Lang.t(ctx, "抗风噪", "抗風噪", "Wind noise reduction")) { on ->
            callbacks.setWindNoiseReduction(on)
        }
        card.addView(windRow)

        // DSEE
        val (dseeRow, _) = buildSwitchRow(ctx, pal, "sonyear_dsee_row", "sonyear_dsee_sw", "DSEE") { on ->
            callbacks.setDseeEnabled(on)
        }
        card.addView(dseeRow)

        // Connection quality toggle row
        val cqRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 50)
            tag = "sonyear_cq_row"
            visibility = View.GONE
            addView(TextView(ctx).apply {
                text = Lang.t(ctx, "连接质量", "連線品質", "Connection quality")
                textSize = 14f
                setTextColor(pal.onSurface)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(ctx).apply {
                tag = "sonyear_cq_val"
                textSize = 13f
                setTextColor(pal.primary)
            })
        }
        card.addView(cqRow)

        return card
    }

    private fun buildSwitchRow(
        ctx: Context,
        pal: ThemeUtil.Palette,
        rowTag: String,
        swTag: String,
        label: String,
        onToggle: (Boolean) -> Unit,
    ): Pair<LinearLayout, MaterialSwitch> {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 50)
            tag = rowTag
            visibility = View.GONE
        }
        row.addView(TextView(ctx).apply {
            tag = "${rowTag}_label"
            text = label
            textSize = 14f
            setTextColor(pal.onSurface)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = MaterialSwitch(ctx).apply {
            tag = swTag
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { buttonView, isChecked ->
                if (buttonView.getTag(R.id.m3_selectable_row) != true) {
                    onToggle(isChecked)
                }
            }
        }
        row.setOnClickListener { if (sw.isEnabled) sw.toggle() }
        row.addView(sw)
        return row to sw
    }

    fun refresh(root: View, pal: ThemeUtil.Palette, st: State, callbacks: Callbacks) {
        val enabled = st.connected && st.ready
        root.alpha = if (enabled) 1f else 0.55f

        val ancRow = root.findViewWithTag<View>("sonyear_anc_row")
        if (ancRow != null) {
            ancRow.visibility = if (st.ancSupported) View.VISIBLE else View.GONE
            for (mode in SonyAncModel.SUPPORTED_MODES) {
                val btn = ancRow.findViewWithTag<LinearLayout>("sonyear_anc_btn_$mode") ?: continue
                val active = mode == st.ancMode
                btn.isEnabled = enabled
                btn.background = GradientDrawable().apply {
                    cornerRadius = dp(root.context, if (active) 22 else 14).toFloat()
                    setColor(if (active) pal.primary else pal.container)
                }
                val fg = if (active) pal.onPrimary else pal.onContainer
                btn.findViewWithTag<ImageView>("m_icon")?.imageTintList = ColorStateList.valueOf(fg)
                btn.findViewWithTag<TextView>("m_text")?.setTextColor(fg)
            }
        }

        val ambBox = root.findViewWithTag<View>("sonyear_amb_box")
        if (ambBox != null) {
            val showAmb = st.supportsAmbient && st.ancMode == SonyAncModel.UI_MODE_AMBIENT
            ambBox.visibility = if (showAmb) View.VISIBLE else View.GONE
            val slider = ambBox.findViewWithTag<Slider>("sonyear_amb_slider")
                ?: ambBox.findViewWithTag<Slider>("sonyear_amb_slider_live")
            if (slider != null) {
                slider.tag = "sonyear_amb_slider"
                slider.isEnabled = enabled
                slider.value = st.ambientLevel.coerceIn(1, 20).toFloat()
                ambBox.findViewWithTag<TextView>("sonyear_amb_val")?.text = st.ambientLevel.coerceIn(1, 20).toString()
                slider.tag = "sonyear_amb_slider_live"
            }
            setSwitch(ambBox.findViewWithTag("sonyear_voice_sw"), st.ambientVoice, enabled)
        }

        root.findViewWithTag<View>("sonyear_wind_row")?.let { row ->
            row.visibility = if (st.windSupported) View.VISIBLE else View.GONE
            setSwitch(row.findViewWithTag("sonyear_wind_sw"), st.windOn, enabled)
        }

        root.findViewWithTag<View>("sonyear_dsee_row")?.let { row ->
            row.visibility = if (st.dseeSupported) View.VISIBLE else View.GONE
            val title = when (st.dseeGen) {
                "DSEE_HX" -> "DSEE HX"
                "DSEE_HX_AI" -> "DSEE Extreme"
                "DSEE_ULTIMATE" -> "DSEE Ultimate"
                else -> "DSEE"
            }
            row.findViewWithTag<TextView>("sonyear_dsee_row_label")?.text = title
            setSwitch(row.findViewWithTag("sonyear_dsee_sw"), st.dseeOn, enabled)
        }

        root.findViewWithTag<View>("sonyear_cq_row")?.let { row ->
            row.visibility = if (st.connQualitySupported) View.VISIBLE else View.GONE
            val cqEnabled = enabled && st.connQualityEnabled && !st.connQualitySwitching
            row.isEnabled = cqEnabled
            val valTv = row.findViewWithTag<TextView>("sonyear_cq_val")
            valTv?.text = when (st.connQualityMode) {
                "SOUND_QUALITY_PRIOR" -> Lang.t(root.context, "声音质量优先", "聲音品質優先", "Sound quality")
                "CONNECTION_QUALITY_PRIOR" -> Lang.t(root.context, "稳定连接优先", "穩定連線優先", "Stable connection")
                else -> "--"
            }
            row.setOnClickListener {
                if (!cqEnabled) return@setOnClickListener
                val next = if (st.connQualityMode == "SOUND_QUALITY_PRIOR") {
                    ConnectionQualityMode.CONNECTION_QUALITY_PRIOR
                } else {
                    ConnectionQualityMode.SOUND_QUALITY_PRIOR
                }
                callbacks.setConnectionQuality(next)
            }
        }
    }

    private fun setSwitch(sw: MaterialSwitch?, checked: Boolean, enabled: Boolean) {
        sw ?: return
        sw.isEnabled = enabled
        sw.setTag(R.id.m3_selectable_row, true)
        sw.isChecked = checked
        sw.setTag(R.id.m3_selectable_row, false)
    }

    private fun dp(ctx: Context, v: Int): Int = Math.round(ctx.resources.displayMetrics.density * v)
}
