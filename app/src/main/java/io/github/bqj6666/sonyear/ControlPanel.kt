package io.github.bqj6666.sonyear

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import dev.sonypods.protocol.ConnectionQualityMode
import java.util.WeakHashMap

/**
 * Shared Sony-only control panel used inside AOSP Bluetooth Device Details.
 * Aligns visually and structurally with Material 3 Expressive Settings panels
 * while strictly exposing only Sony controls (ANC 3-mode, Ambient level/voice,
 * Wind noise reduction, DSEE, and Connection quality).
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
        val leaEnabled: Boolean = false,
    )

    const val ROW_ANC = "sonyear_anc_row"
    const val CARD_SONY = "sonyear_sony_card"
    const val BOX_AMBIENT = "sonyear_amb_box"
    const val TXT_AMBIENT_VAL = "sonyear_amb_val"
    const val SLIDER_AMBIENT = "sonyear_amb_slider"
    const val ROW_VOICE = "sonyear_voice_row"
    const val SWITCH_VOICE = "sonyear_voice_sw"
    const val DIV_AMBIENT = "sonyear_amb_divider"
    const val DIV_WIND_DSEE = "sonyear_wind_dsee_divider"
    const val DIV_DSEE_CQ = "sonyear_dsee_cq_divider"
    const val ROW_WIND = "sonyear_wind_row"
    const val SWITCH_WIND = "sonyear_wind_sw"
    const val ROW_DSEE = "sonyear_dsee_row"
    const val SWITCH_DSEE = "sonyear_dsee_sw"
    const val ROW_CQ = "sonyear_cq_row"
    const val CHIP_CQ = "sonyear_cq_chip"
    const val TXT_CQ_VAL = "sonyear_cq_val"

    fun hasVisibleContent(
        st: State,
        showAncRow: Boolean,
        hideNativeDelegatedRows: Boolean,
    ): Boolean {
        val showAnc = showAncRow && st.ancSupported
        val showAmb = st.supportsAmbient && st.ancMode == SonyAncModel.UI_MODE_AMBIENT
        val showWind = !hideNativeDelegatedRows && st.windSupported
        val showDsee = !hideNativeDelegatedRows && st.dseeSupported
        val showCq = !hideNativeDelegatedRows && st.connQualitySupported
        return showAnc || showAmb || showWind || showDsee || showCq
    }

    private const val ANC_BTN_SIZE_DP = 48
    private const val ANC_ICON_SIZE_DP = 26
    private const val DISABLED_ALPHA = 0.38f
    private const val DISABLED_SWITCH_ALPHA = 0.4f
    private const val DISABLED_LABEL_ALPHA = 0.45f

    /** Guards programmatic switch updates so refresh never echoes back as user toggles. */
    private val syncing = WeakHashMap<CompoundButton, Boolean>()

    /** Guards programmatic slider updates so refresh never updates the label spuriously or fires writes. */
    private val syncingSliders = WeakHashMap<Slider, Boolean>()

    /** Tracks active drag gestures so incoming state snapshots don't fight the user's thumb. */
    private val draggingSliders = WeakHashMap<Slider, Boolean>()

    /** Tracks whether the caller supplied a custom connection-quality picker callback. */
    private val customCqPicker = WeakHashMap<View, Boolean>()

    /**
     * Sony 3-mode ANC icon toggle row (Off / ANC / Ambient), aligned with M3Ui.iconToggle
     * (48dp press-morphing rounded button, 26dp icon, ripple, dynamic tint).
     */
    fun buildAncRow(ctx: Context, pal: ThemeUtil.Palette, onPick: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            tag = ROW_ANC
            setPadding(dp(ctx, 4), dp(ctx, 8), dp(ctx, 4), dp(ctx, 4))
        }
        val labels = SonyAncModel.modeNames(ctx)
        for (mode in SonyAncModel.SUPPORTED_MODES) {
            val label = labels.getOrNull(mode) ?: ""
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            val icon = M3Ui.moduleDrawable(ctx, SonyAncModel.modeIconRes(mode))?.mutate()
            val holder = M3Ui.iconToggle(ctx, pal, icon, ANC_BTN_SIZE_DP, ANC_ICON_SIZE_DP).apply {
                tag = "sonyear_anc_btn_$mode"
            }
            holder.findViewWithTag<MaterialButton>("it_btn")?.let { btn ->
                btn.contentDescription = label
                btn.setOnClickListener {
                    if (btn.isEnabled) onPick(mode)
                }
            }
            val btnPx = dp(ctx, ANC_BTN_SIZE_DP)
            col.addView(holder, LinearLayout.LayoutParams(btnPx, btnPx))
            col.addView(
                TextView(ctx).apply {
                    tag = "sonyear_anc_label_$mode"
                    text = label
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(pal.onContainer)
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(ctx, 6) },
            )
            row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        return row
    }

    /**
     * Sony-only settings card hosting Ambient level + Focus on voice, Wind noise reduction,
     * DSEE, and Connection quality. Pass [cardBg] = 0x00000000 inside Settings list to blend
     * cleanly without an opaque block.
     */
    fun buildSonyCard(
        ctx: Context,
        pal: ThemeUtil.Palette,
        callbacks: Callbacks,
        cardBg: Int? = null,
        onPickConnQuality: (() -> Unit)? = null,
    ): LinearLayout {
        val inSettings = cardBg == 0x00000000
        val rowPadH = if (inSettings) 0 else dp(ctx, 8)
        val rowPadV = if (inSettings) dp(ctx, 4) else dp(ctx, 6)
        val iconSize = if (inSettings) dp(ctx, 24) else dp(ctx, 20)
        val iconMarginEnd = if (inSettings) dp(ctx, 16) else dp(ctx, 12)
        val labelSp = if (inSettings) 16f else 14f
        val rowMinH = if (inSettings) dp(ctx, 52) else dp(ctx, 48)
        val divMarginH = if (inSettings) 0 else dp(ctx, 8)

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            tag = CARD_SONY
            if (inSettings) {
                setPadding(0, 0, 0, 0)
            } else {
                setPadding(dp(ctx, 8), dp(ctx, 10), dp(ctx, 8), dp(ctx, 10))
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, M3Ui.RADIUS_CARD).toFloat()
                setColor(cardBg ?: pal.card)
                if (cardBg == null && pal.amoledOn) {
                    setStroke(M3Ui.hairline(ctx), pal.cardStroke)
                }
            }
        }

        // Ambient sound level slider (1..20) + Focus on voice switch
        val ambBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            tag = BOX_AMBIENT
            visibility = View.GONE
            val ambPadV = if (inSettings) dp(ctx, 6) else dp(ctx, 2)
            setPadding(0, ambPadV, 0, ambPadV)
        }
        val ambHead = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(rowPadH, dp(ctx, 4), rowPadH, 0)
        }
        M3Ui.moduleDrawable(ctx, R.drawable.ic_volume_up)?.mutate()?.let { d ->
            ambHead.addView(
                ImageView(ctx).apply {
                    tag = "${BOX_AMBIENT}_icon"
                    setImageDrawable(d)
                    imageTintList = ColorStateList.valueOf(pal.onVariant)
                },
                LinearLayout.LayoutParams(iconSize, iconSize).apply {
                    marginEnd = iconMarginEnd
                },
            )
        }
        ambHead.addView(
            TextView(ctx).apply {
                tag = "${BOX_AMBIENT}_label"
                text = Lang.t(ctx, "环境声等级", "環境聲等級", "Ambient sound level")
                textSize = labelSp
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(pal.onSurface)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(ctx, 8)
            },
        )
        val ambVal = TextView(ctx).apply {
            tag = TXT_AMBIENT_VAL
            text = "10"
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minWidth = dp(ctx, 34)
            setPadding(dp(ctx, 10), dp(ctx, 3), dp(ctx, 10), dp(ctx, 3))
            setTextColor(pal.onSecondaryContainer)
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 12).toFloat()
                setColor(pal.secondaryContainer)
            }
        }
        ambHead.addView(ambVal, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))
        ambBox.addView(ambHead, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        val ambSlider = Slider(ctx).apply {
            tag = SLIDER_AMBIENT
            valueFrom = 1f
            valueTo = 20f
            stepSize = 1f
            value = 10f
            isTickVisible = false
            contentDescription = Lang.t(ctx, "环境声等级", "環境聲等級", "Ambient sound level")
            setLabelFormatter { v -> v.toInt().toString() }
            trackActiveTintList = ColorStateList.valueOf(pal.primary)
            trackInactiveTintList = ColorStateList.valueOf(pal.surfaceContainerHighest)
            thumbTintList = ColorStateList.valueOf(pal.primary)
            setOnTouchListener { v, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    draggingSliders.remove(this)
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
            addOnChangeListener { slider, v, fromUser ->
                if (!syncingSliders.containsKey(slider) && fromUser) {
                    ambVal.text = v.toInt().coerceIn(1, 20).toString()
                }
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) {
                    draggingSliders[slider] = true
                    slider.parent?.requestDisallowInterceptTouchEvent(true)
                }

                override fun onStopTrackingTouch(slider: Slider) {
                    val wasDragging = draggingSliders.remove(slider) == true
                    slider.parent?.requestDisallowInterceptTouchEvent(false)
                    // Commit Bluetooth write strictly when the user releases the thumb.
                    if (wasDragging && !syncingSliders.containsKey(slider) && slider.isEnabled) {
                        val level = slider.value.toInt().coerceIn(1, 20)
                        ambVal.text = level.toString()
                        callbacks.setAmbientLevel(level)
                    }
                }
            })
        }
        ambBox.addView(
            ambSlider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(ctx, 2)
                marginEnd = dp(ctx, 2)
            },
        )

        val voiceRow = buildSwitchRow(
            ctx = ctx,
            pal = pal,
            rowTag = ROW_VOICE,
            switchTag = SWITCH_VOICE,
            label = Lang.t(ctx, "关注人声", "關注人聲", "Focus on voice"),
            iconRes = R.drawable.ic_voice,
            inSettings = inSettings,
        ) { on ->
            callbacks.setAmbientVoiceMode(on)
        }
        ambBox.addView(voiceRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))
        card.addView(ambBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        fun addDivider(divTag: String) {
            card.addView(
                View(ctx).apply {
                    tag = divTag
                    visibility = View.GONE
                    setBackgroundColor(pal.divider)
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, M3Ui.hairline(ctx)).apply {
                    marginStart = divMarginH
                    marginEnd = divMarginH
                    topMargin = dp(ctx, 4)
                    bottomMargin = dp(ctx, 4)
                },
            )
        }

        addDivider(DIV_AMBIENT)

        // Wind noise reduction
        val windRow = buildSwitchRow(
            ctx = ctx,
            pal = pal,
            rowTag = ROW_WIND,
            switchTag = SWITCH_WIND,
            label = Lang.t(ctx, "抗风噪", "抗風噪", "Wind noise reduction"),
            iconRes = R.drawable.ic_air,
            inSettings = inSettings,
        ) { on ->
            callbacks.setWindNoiseReduction(on)
        }
        card.addView(windRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        addDivider(DIV_WIND_DSEE)

        // DSEE
        val dseeRow = buildSwitchRow(
            ctx = ctx,
            pal = pal,
            rowTag = ROW_DSEE,
            switchTag = SWITCH_DSEE,
            label = "DSEE",
            iconRes = R.drawable.ic_dsee,
            inSettings = inSettings,
        ) { on ->
            callbacks.setDseeEnabled(on)
        }
        card.addView(dseeRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        addDivider(DIV_DSEE_CQ)

        // Connection quality selector with tonal pill chip + press ripple + picker dialog
        val cqRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = rowMinH
            tag = ROW_CQ
            visibility = View.GONE
            setPadding(rowPadH, rowPadV, rowPadH, rowPadV)
            background = M3Ui.roundedPressRipple(ctx, pal, 16, 16)
        }
        customCqPicker[cqRow] = onPickConnQuality != null
        M3Ui.moduleDrawable(ctx, R.drawable.ic_speed)?.mutate()?.let { d ->
            cqRow.addView(
                ImageView(ctx).apply {
                    tag = "${ROW_CQ}_icon"
                    setImageDrawable(d)
                    imageTintList = ColorStateList.valueOf(pal.onVariant)
                },
                LinearLayout.LayoutParams(iconSize, iconSize).apply {
                    marginEnd = iconMarginEnd
                },
            )
        }
        cqRow.addView(
            TextView(ctx).apply {
                tag = "${ROW_CQ}_label"
                text = Lang.t(ctx, "连接质量", "連線品質", "Connection quality")
                textSize = labelSp
                typeface = if (inSettings) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
                setTextColor(pal.onSurface)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(ctx, 12)
            },
        )
        val cqChip = FrameLayout(ctx).apply {
            tag = CHIP_CQ
            minimumHeight = dp(ctx, 32)
            val pill = GradientDrawable().apply {
                cornerRadius = dp(ctx, 16).toFloat()
                setColor(pal.secondaryContainer)
            }
            background = M3Ui.pressRipple(ctx, pill)
            setPadding(dp(ctx, 14), dp(ctx, 6), dp(ctx, 14), dp(ctx, 6))
            addView(
                TextView(ctx).apply {
                    tag = TXT_CQ_VAL
                    text = "--"
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(pal.onSecondaryContainer)
                },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                ),
            )
        }
        if (onPickConnQuality != null) {
            val openPicker = View.OnClickListener {
                if (cqRow.isEnabled) onPickConnQuality()
            }
            cqRow.setOnClickListener(openPicker)
            cqChip.setOnClickListener(openPicker)
        }
        cqRow.addView(cqChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))
        card.addView(cqRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        return card
    }

    /**
     * Settings-native M3 switch row: optional icon, label, MaterialSwitch styled with
     * M3Ui.standardSwitch, bounded rounded press ripple, and silent-sync guard.
     */
    private fun buildSwitchRow(
        ctx: Context,
        pal: ThemeUtil.Palette,
        rowTag: String,
        switchTag: String,
        label: String,
        iconRes: Int = 0,
        inSettings: Boolean = false,
        onToggle: (Boolean) -> Unit,
    ): LinearLayout {
        val rowPadH = if (inSettings) 0 else dp(ctx, 8)
        val rowPadV = if (inSettings) dp(ctx, 4) else dp(ctx, 6)
        val iconSize = if (inSettings) dp(ctx, 24) else dp(ctx, 20)
        val iconMarginEnd = if (inSettings) dp(ctx, 16) else dp(ctx, 12)
        val labelSp = if (inSettings) 16f else 14f
        val rowMinH = if (inSettings) dp(ctx, 52) else dp(ctx, 48)

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = rowMinH
            tag = rowTag
            visibility = View.GONE
            setPadding(rowPadH, rowPadV, rowPadH, rowPadV)
            background = M3Ui.roundedPressRipple(ctx, pal, 16, 16)
        }
        if (iconRes != 0) {
            M3Ui.moduleDrawable(ctx, iconRes)?.mutate()?.let { d ->
                row.addView(
                    ImageView(ctx).apply {
                        tag = "${rowTag}_icon"
                        setImageDrawable(d)
                        imageTintList = ColorStateList.valueOf(pal.onVariant)
                    },
                    LinearLayout.LayoutParams(iconSize, iconSize).apply {
                        marginEnd = iconMarginEnd
                    },
                )
            }
        }
        row.addView(
            TextView(ctx).apply {
                tag = "${rowTag}_label"
                text = label
                textSize = labelSp
                typeface = if (inSettings) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
                setTextColor(pal.onSurface)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(ctx, 12)
            },
        )
        val sw = MaterialSwitch(ctx).apply {
            tag = switchTag
            M3Ui.standardSwitch(this, pal)
            setOnCheckedChangeListener { buttonView, isChecked ->
                if (syncing.containsKey(buttonView)) return@setOnCheckedChangeListener
                onToggle(isChecked)
            }
        }
        row.setOnClickListener { if (sw.isEnabled) sw.toggle() }
        row.addView(sw, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ))
        return row
    }

    fun connectionQualityLabel(ctx: Context, modeName: String): String = when (modeName) {
        "SOUND_QUALITY_PRIOR" -> Lang.t(ctx, "声音质量优先", "聲音品質優先", "Sound quality")
        "CONNECTION_QUALITY_PRIOR" -> Lang.t(ctx, "稳定连接优先", "穩定連線優先", "Stable connection")
        "LOW_LATENCY_PRIOR_BETA" -> Lang.t(ctx, "低延迟", "低延遲", "Low latency")
        else -> "--"
    }

    fun refresh(
        root: View,
        pal: ThemeUtil.Palette,
        st: State,
        callbacks: Callbacks,
        showAncRow: Boolean = true,
        hideNativeDelegatedRows: Boolean = false,
    ) {
        val ctx = root.context
        val enabled = st.connected && st.ready
        // Dim controls individually at M3 disabled opacity instead of multiplying alpha across the root.
        root.alpha = 1f

        val ancRow = root.findViewWithTag<View>(ROW_ANC)
        if (ancRow != null) {
            ancRow.visibility = if (showAncRow && st.ancSupported) View.VISIBLE else View.GONE
            val ancEnabled = enabled && st.ancSupported
            for (mode in SonyAncModel.SUPPORTED_MODES) {
                val holder = ancRow.findViewWithTag<View>("sonyear_anc_btn_$mode") ?: continue
                val btn = holder.findViewWithTag<MaterialButton>("it_btn")
                val active = mode == st.ancMode
                btn?.isEnabled = ancEnabled
                btn?.isClickable = ancEnabled
                btn?.isFocusable = ancEnabled
                btn?.isChecked = active
                val fg = if (active) pal.onPrimary else pal.onContainer
                holder.findViewWithTag<ImageView>("it_img")?.let { iv ->
                    iv.imageTintList = ColorStateList.valueOf(fg)
                    iv.alpha = if (ancEnabled) 1f else DISABLED_ALPHA
                }
                ancRow.findViewWithTag<TextView>("sonyear_anc_label_$mode")?.let { lbl ->
                    lbl.setTextColor(if (active) pal.onSurface else pal.onContainer)
                    lbl.alpha = if (ancEnabled) 1f else DISABLED_ALPHA
                }
            }
        }

        val showAmb = st.supportsAmbient && st.ancMode == SonyAncModel.UI_MODE_AMBIENT
        val ambBox = root.findViewWithTag<View>(BOX_AMBIENT)
        if (ambBox != null) {
            ambBox.visibility = if (showAmb) View.VISIBLE else View.GONE
            val slider = ambBox.findViewWithTag<Slider>(SLIDER_AMBIENT)
            val valTv = ambBox.findViewWithTag<TextView>(TXT_AMBIENT_VAL)
            val level = st.ambientLevel.coerceIn(1, 20)
            ambBox.findViewWithTag<View>("${BOX_AMBIENT}_icon")?.alpha = if (enabled) 1f else DISABLED_LABEL_ALPHA
            ambBox.findViewWithTag<View>("${BOX_AMBIENT}_label")?.alpha = if (enabled) 1f else DISABLED_LABEL_ALPHA
            valTv?.let { tv ->
                tv.alpha = if (enabled) 1f else DISABLED_LABEL_ALPHA
                tv.setTextColor(if (enabled) pal.onSecondaryContainer else pal.onVariant)
                tv.background = GradientDrawable().apply {
                    cornerRadius = dp(ctx, 12).toFloat()
                    setColor(if (enabled) pal.secondaryContainer else pal.surfaceContainerHighest)
                }
            }
            if (slider != null) {
                if (!enabled || !showAmb) draggingSliders.remove(slider)
                slider.isEnabled = enabled
                slider.alpha = if (enabled) 1f else DISABLED_SWITCH_ALPHA
                if (!draggingSliders.containsKey(slider)) {
                    setSliderValueSilently(slider, level.toFloat())
                    valTv?.text = level.toString()
                }
            }
            ambBox.findViewWithTag<View>(ROW_VOICE)?.let { row ->
                row.visibility = if (hideNativeDelegatedRows) View.GONE else View.VISIBLE
                setSwitchRowState(row, SWITCH_VOICE, st.ambientVoice, enabled)
            }
        }

        val showWind = !hideNativeDelegatedRows && st.windSupported
        val showDsee = !hideNativeDelegatedRows && st.dseeSupported
        val showCq = !hideNativeDelegatedRows && st.connQualitySupported
        val hasLowerRows = showWind || showDsee || showCq

        root.findViewWithTag<View>(DIV_AMBIENT)?.visibility =
            if (showAmb && hasLowerRows) View.VISIBLE else View.GONE

        root.findViewWithTag<View>(ROW_WIND)?.let { row ->
            row.visibility = if (showWind) View.VISIBLE else View.GONE
            setSwitchRowState(row, SWITCH_WIND, st.windOn, enabled && st.windSupported)
        }

        root.findViewWithTag<View>(DIV_WIND_DSEE)?.visibility =
            if (showWind && showDsee) View.VISIBLE else View.GONE

        root.findViewWithTag<View>(ROW_DSEE)?.let { row ->
            row.visibility = if (showDsee) View.VISIBLE else View.GONE
            val title = DeviceSettingsCore.dseeTitle(st.dseeGen)
            row.findViewWithTag<TextView>("${ROW_DSEE}_label")?.text = title
            setSwitchRowState(row, SWITCH_DSEE, st.dseeOn, enabled && st.dseeSupported)
        }

        root.findViewWithTag<View>(DIV_DSEE_CQ)?.visibility =
            if ((showWind || showDsee) && showCq) View.VISIBLE else View.GONE

        root.findViewWithTag<View>(ROW_CQ)?.let { row ->
            row.visibility = if (showCq) View.VISIBLE else View.GONE
            val cqEnabled = enabled && st.connQualitySupported && st.connQualityEnabled && !st.connQualitySwitching
            row.isEnabled = cqEnabled
            row.isClickable = cqEnabled
            row.isFocusable = cqEnabled
            row.findViewWithTag<View>("${ROW_CQ}_icon")?.alpha = if (cqEnabled) 1f else DISABLED_LABEL_ALPHA
            row.findViewWithTag<View>("${ROW_CQ}_label")?.alpha = if (cqEnabled) 1f else DISABLED_LABEL_ALPHA

            val chip = row.findViewWithTag<FrameLayout>(CHIP_CQ)
            chip?.isEnabled = cqEnabled
            chip?.isClickable = cqEnabled
            chip?.alpha = if (cqEnabled) 1f else DISABLED_LABEL_ALPHA
            chip?.background = M3Ui.pressRipple(
                ctx,
                GradientDrawable().apply {
                    cornerRadius = dp(ctx, 16).toFloat()
                    setColor(if (cqEnabled) pal.secondaryContainer else pal.surfaceContainerHighest)
                },
            )
            row.findViewWithTag<TextView>(TXT_CQ_VAL)?.let { valTv ->
                valTv.setTextColor(if (cqEnabled) pal.onSecondaryContainer else pal.onVariant)
                valTv.text = if (st.connQualitySwitching) {
                    Lang.t(ctx, "切换中…", "切換中…", "Switching…")
                } else {
                    connectionQualityLabel(ctx, st.connQualityMode)
                }
            }
            if (customCqPicker[row] != true) {
                val toggleListener = View.OnClickListener {
                    if (!cqEnabled) return@OnClickListener
                    val next = if (st.connQualityMode == "SOUND_QUALITY_PRIOR") {
                        ConnectionQualityMode.CONNECTION_QUALITY_PRIOR
                    } else {
                        ConnectionQualityMode.SOUND_QUALITY_PRIOR
                    }
                    callbacks.setConnectionQuality(next)
                }
                row.setOnClickListener(toggleListener)
                chip?.setOnClickListener(toggleListener)
            }
        }

        root.findViewWithTag<View>(CARD_SONY)?.visibility =
            if (showAmb || hasLowerRows) View.VISIBLE else View.GONE
    }

    private fun setSwitchRowState(row: View, swTag: String, checked: Boolean, enabled: Boolean) {
        row.isEnabled = enabled
        row.isClickable = enabled
        row.isFocusable = enabled
        row.findViewWithTag<View>("${row.tag}_icon")?.alpha = if (enabled) 1f else DISABLED_LABEL_ALPHA
        row.findViewWithTag<View>("${row.tag}_label")?.alpha = if (enabled) 1f else DISABLED_LABEL_ALPHA
        val sw = row.findViewWithTag<MaterialSwitch>(swTag) ?: return
        sw.isEnabled = enabled
        sw.isClickable = enabled
        sw.isFocusable = enabled
        sw.alpha = if (enabled) 1f else DISABLED_SWITCH_ALPHA
        setCheckedSilently(sw, checked)
    }

    /** Programmatic toggle guard: no-op if already matching, suppresses listener during change. */
    private fun setCheckedSilently(sw: CompoundButton, checked: Boolean) {
        if (sw.isChecked == checked) return
        syncing[sw] = true
        try {
            sw.isChecked = checked
        } finally {
            syncing.remove(sw)
        }
    }

    private fun setSliderValueSilently(slider: Slider, target: Float) {
        val clamped = target.coerceIn(slider.valueFrom, slider.valueTo)
        if (slider.value == clamped) return
        syncingSliders[slider] = true
        try {
            slider.value = clamped
        } finally {
            syncingSliders.remove(slider)
        }
    }

    private fun dp(ctx: Context, v: Int): Int = M3Ui.dp(ctx, v)
}
