package io.github.bqj6666.sonyear

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Merged M3 notification showing adaptive Sony battery (TWS L/R/Case or Over-Ear single)
 * and 3-mode Sony noise control buttons (Off / ANC / Ambient).
 */
object DeviceNotif {
    private const val CH = "sonyear_device"
    private const val ID = 0x5301

    const val ACTION_ANC = "io.github.bqj6666.sonyear.NOTIF_ANC"
    const val EXTRA_MODE = "anc_mode"

    @Volatile private var lastSig: String? = null

    private val BTN_IDS = intArrayOf(R.id.notif_btn0, R.id.notif_btn1, R.id.notif_btn2)
    private val ICON_IDS = intArrayOf(R.id.notif_btn0_icon, R.id.notif_btn1_icon, R.id.notif_btn2_icon)
    private val TEXT_IDS = intArrayOf(R.id.notif_btn0_text, R.id.notif_btn1_text, R.id.notif_btn2_text)

    @JvmStatic
    fun update(ctx: Context) {
        val sp = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val showBatt = sp.getBoolean("feat_notif_battery", true)
        val showAnc = sp.getBoolean("feat_notif_anc", true)
        if (!showBatt && !showAnc) {
            cancelAll(ctx)
            return
        }
        val state = SonyEngineManager.state.value
        val dev = state.connectedDevice
        if (dev == null) {
            cancelAll(ctx)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val name = dev.name.ifBlank { state.deviceInfo.modelName ?: "Sony Headphones" }
        val battText = if (showBatt) BatteryStore.formatSummary(ctx, dev.address) else ""
        val ancSupported = showAnc && AncBridge.getAncStatus() == AncBridge.STATUS_SUPPORTED
        val curMode = AncBridge.getCurrentMode()

        val sig = "$name|$battText|$ancSupported|$curMode|${Lang.mode(ctx)}"
        if (sig == lastSig) return
        lastSig = sig

        ensureChannel(ctx)

        val primary = resolveDynamicPrimary(ctx)
        val onPrimary = resolveOnPrimary(ctx)
        val container = resolveContainer(ctx)
        val onContainer = resolveOnContainer(ctx)
        val labels = SonyAncModel.modeNames(ctx)

        val expanded = RemoteViews(ctx.packageName, R.layout.notif_device)
        expanded.setTextViewText(R.id.notif_title, name)
        if (battText.isNotEmpty()) {
            expanded.setViewVisibility(R.id.notif_text, View.VISIBLE)
            expanded.setTextViewText(R.id.notif_text, battText)
        } else {
            expanded.setViewVisibility(R.id.notif_text, View.GONE)
        }
        expanded.setViewVisibility(R.id.notif_btns, if (ancSupported) View.VISIBLE else View.GONE)

        val collapsed = RemoteViews(ctx.packageName, R.layout.notif_device)
        if (ancSupported) {
            collapsed.setViewVisibility(R.id.notif_title, View.GONE)
            collapsed.setViewVisibility(R.id.notif_text, View.GONE)
            collapsed.setViewVisibility(R.id.notif_btns, View.VISIBLE)
        } else {
            collapsed.setViewVisibility(R.id.notif_title, View.VISIBLE)
            collapsed.setTextViewText(R.id.notif_title, name)
            collapsed.setViewVisibility(R.id.notif_text, if (battText.isNotEmpty()) View.VISIBLE else View.GONE)
            collapsed.setTextViewText(R.id.notif_text, battText)
            collapsed.setViewVisibility(R.id.notif_btns, View.GONE)
        }

        if (ancSupported) {
            for (i in SonyAncModel.SUPPORTED_MODES.indices) {
                val mode = SonyAncModel.SUPPORTED_MODES[i]
                val active = mode == curMode
                val bg = if (active) R.drawable.notif_btn_circle_on else R.drawable.notif_btn_circle
                val iconTint = if (active) onPrimary else onContainer
                val bgTint = if (active) primary else container
                val pi = PendingIntent.getBroadcast(
                    ctx,
                    100 + mode,
                    Intent(ctx, NotifActionReceiver::class.java).apply {
                        action = ACTION_ANC
                        putExtra(EXTRA_MODE, mode)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                for (rv in listOf(expanded, collapsed)) {
                    rv.setTextViewText(TEXT_IDS[i], labels[mode])
                    rv.setTextColor(TEXT_IDS[i], if (active) primary else onContainer)
                    rv.setImageViewResource(ICON_IDS[i], SonyAncModel.modeIconRes(mode))
                    rv.setInt(ICON_IDS[i], "setBackgroundResource", bg)
                    rv.setInt(ICON_IDS[i], "setColorFilter", iconTint)
                    rv.setColorStateList(ICON_IDS[i], "setBackgroundTintList", android.content.res.ColorStateList.valueOf(bgTint))
                    rv.setOnClickPendingIntent(BTN_IDS[i], pi)
                }
            }
        }

        val openIntent = PendingIntent.getActivity(
            ctx,
            0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif = NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_headphones)
            .setContentTitle(name)
            .setContentText(battText.ifEmpty { if (ancSupported) SonyAncModel.modeLabel(curMode, ctx) else "" })
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        runCatching { NotificationManagerCompat.from(ctx).notify(ID, notif) }
    }

    @JvmStatic
    fun cancelAll(ctx: Context) {
        lastSig = null
        runCatching { NotificationManagerCompat.from(ctx).cancel(ID) }
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CH) != null) return
        val ch = NotificationChannel(
            CH,
            Lang.t(ctx, "Sony 耳机状态与降噪", "Sony 耳機狀態與降噪", "Sony Headset Status & ANC"),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(ch)
    }

    private fun resolveDynamicPrimary(ctx: Context): Int =
        runCatching { ContextCompat.getColor(ctx, android.R.color.system_accent1_600) }.getOrDefault(0xFF1B6EF3.toInt())

    private fun resolveOnPrimary(ctx: Context): Int = 0xFFFFFFFF.toInt()

    private fun resolveContainer(ctx: Context): Int =
        runCatching {
            val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            ContextCompat.getColor(
                ctx,
                if (night) android.R.color.system_neutral1_800 else android.R.color.system_neutral1_100,
            )
        }.getOrDefault(0xFFE3E8F0.toInt())

    private fun resolveOnContainer(ctx: Context): Int =
        runCatching {
            val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            ContextCompat.getColor(
                ctx,
                if (night) android.R.color.system_neutral1_100 else android.R.color.system_neutral1_900,
            )
        }.getOrDefault(0xFF1F242D.toInt())
}
