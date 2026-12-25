package io.github.bqj6666.sonyear

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Merged M3 Expressive notification showing adaptive Sony battery
 * (TWS L/R/Case or Over-Ear single via [BatteryStore.formatSummary])
 * and 3-mode Sony noise control buttons (Off / ANC / Ambient).
 *
 * Uses custom [RemoteViews] ([R.layout.notif_device]) when ANC controls are active:
 * - Collapsed view hides the header/labels and trims vertical padding so the 40dp
 *   buttons fit without clipping inside SystemUI's compact slot; battery stays
 *   visible via `subText`.
 * - Expanded view shows headset title, battery summary, and labeled buttons.
 *
 * Deduplicates identical content + theme signatures in [lastSig] so redundant
 * updates never collapse an expanded notification.
 */
object DeviceNotif {
    private const val TAG = "SonyEar/Notif"
    private const val CH = "sonyear_device"
    private const val ID = 0x5301
    private const val REQ_ANC_BASE = 0x5300
    private const val REQ_OPEN = 0x530F

    /** Bump when [R.layout.notif_device] or RemoteViews styling changes to force a repost. */
    private const val NOTIF_LAYOUT_V = 2

    const val ACTION_ANC = "io.github.bqj6666.sonyear.NOTIF_ANC"
    const val EXTRA_MODE = "anc_mode"

    @Volatile private var lastSig: String? = null

    private val BTN_IDS = intArrayOf(R.id.notif_btn0, R.id.notif_btn1, R.id.notif_btn2)
    private val ICON_IDS = intArrayOf(R.id.notif_btn0_icon, R.id.notif_btn1_icon, R.id.notif_btn2_icon)
    private val TEXT_IDS = intArrayOf(R.id.notif_btn0_text, R.id.notif_btn1_text, R.id.notif_btn2_text)

    private data class NotifColors(
        val appDark: Boolean,
        val sysDark: Boolean,
        val primary: Int,
        val onPrimary: Int,
        val container: Int,
        val onContainer: Int,
        val titleFg: Int,
        val textFg: Int,
        val labelActive: Int,
        val labelInactive: Int,
    )

    @JvmStatic
    fun update(ctx: Context) {
        val appCtx = ctx.applicationContext ?: ctx
        try {
            val sp = appCtx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            val showBatt = sp.getBoolean("feat_notif_battery", true)
            val showAnc = sp.getBoolean("feat_notif_anc", true)
            if (!showBatt && !showAnc) {
                cancelAll(appCtx)
                return
            }

            val state = SonyEngineManager.state.value
            val dev = state.connectedDevice
            if (dev == null) {
                cancelAll(appCtx)
                return
            }

            if (!canNotify(appCtx)) {
                lastSig = null
                return
            }

            val name = dev.name.ifBlank {
                state.deviceInfo.modelName?.takeIf { it.isNotBlank() }
                    ?: Lang.t(appCtx, "Sony 耳机", "Sony 耳機", "Sony Headphones")
            }
            val battText = if (showBatt) BatteryStore.formatSummary(appCtx, dev.address) else ""
            val ancSupported = showAnc && AncBridge.getAncStatus() == AncBridge.STATUS_SUPPORTED
            val curMode = AncBridge.getCurrentMode()

            if (battText.isEmpty() && !ancSupported) {
                cancelAll(appCtx)
                return
            }

            val colors = resolveColors(appCtx)
            val dynEnabled = ThemeUtil.dynColor(appCtx)
            val langMode = Lang.mode(appCtx)
            val sig = "v$NOTIF_LAYOUT_V|$name|$battText|$ancSupported|$curMode|$langMode|" +
                "${colors.appDark}|${colors.sysDark}|$dynEnabled|${colors.primary}|${colors.container}|" +
                "${colors.onPrimary}|${colors.onContainer}|${colors.titleFg}|${colors.textFg}|" +
                "${colors.labelActive}|${colors.labelInactive}"
            if (sig == lastSig) return

            ensureChannel(appCtx)

            val subText = battText.ifEmpty {
                if (ancSupported && SonyAncModel.isValidMode(curMode)) {
                    SonyAncModel.modeLabel(curMode, appCtx)
                } else {
                    ""
                }
            }

            val b = NotificationCompat.Builder(appCtx, CH)
                .setSmallIcon(R.drawable.ic_headphones)
                .setContentTitle(name)
                .setContentText(subText.ifEmpty { null })
                .setContentIntent(openApp(appCtx))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setShowWhen(false)

            if (ancSupported) {
                val labels = SonyAncModel.modeNames(appCtx)
                b.setSubText(subText.ifEmpty { null })
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(
                        buildContent(appCtx, name, battText, labels, curMode, colors, showHeader = false),
                    )
                    .setCustomBigContentView(
                        buildContent(appCtx, name, battText, labels, curMode, colors, showHeader = true),
                    )
            }

            if (notify(appCtx, ID, b.build())) {
                lastSig = sig
            }
        } catch (t: Throwable) {
            Log.w(TAG, "update fail", t)
        }
    }

    private fun buildContent(
        ctx: Context,
        title: String,
        line: String,
        labels: Array<String>,
        curMode: Int,
        colors: NotifColors,
        showHeader: Boolean,
    ): RemoteViews {
        val rv = RemoteViews(ctx.packageName, R.layout.notif_device)

        if (!showHeader) {
            // Collapsed DecoratedCustomViewStyle height is tight (~48-64dp): hide header
            // and labels and compress vertical padding so 40dp buttons are never clipped.
            rv.setViewVisibility(R.id.notif_title, View.GONE)
            rv.setViewVisibility(R.id.notif_text, View.GONE)
            for (tid in TEXT_IDS) rv.setViewVisibility(tid, View.GONE)
            val p4 = (4 * ctx.resources.displayMetrics.density).toInt()
            rv.setViewPadding(R.id.notif_btns, 0, p4, 0, p4)
        } else {
            rv.setViewVisibility(R.id.notif_title, View.VISIBLE)
            rv.setTextViewText(R.id.notif_title, title)
            if (line.isEmpty()) {
                rv.setViewVisibility(R.id.notif_text, View.GONE)
            } else {
                rv.setViewVisibility(R.id.notif_text, View.VISIBLE)
                rv.setTextViewText(R.id.notif_text, line)
            }
            for (tid in TEXT_IDS) rv.setViewVisibility(tid, View.VISIBLE)
        }

        rv.setTextColor(R.id.notif_title, colors.titleFg)
        rv.setTextColor(R.id.notif_text, colors.textFg)
        rv.setViewVisibility(R.id.notif_btns, View.VISIBLE)

        for (i in BTN_IDS.indices) {
            val mode = SonyAncModel.SUPPORTED_MODES.getOrNull(i)
            if (mode == null) {
                rv.setViewVisibility(BTN_IDS[i], View.GONE)
                continue
            }
            rv.setViewVisibility(BTN_IDS[i], View.VISIBLE)
            val selected = mode == curMode
            val label = labels.getOrElse(mode) { SonyAncModel.modeLabel(mode, ctx) }
            val iconTint = if (selected) colors.onPrimary else colors.onContainer
            val bgTint = if (selected) colors.primary else colors.container
            val bgRes = if (selected) R.drawable.notif_btn_square else R.drawable.notif_btn_circle

            rv.setTextViewText(TEXT_IDS[i], label)
            rv.setTextColor(TEXT_IDS[i], if (selected) colors.labelActive else colors.labelInactive)
            rv.setContentDescription(BTN_IDS[i], label)
            rv.setImageViewResource(ICON_IDS[i], SonyAncModel.modeIconRes(mode))
            rv.setInt(ICON_IDS[i], "setColorFilter", iconTint)
            // Assign shape first, then tint it via RemoteViews ColorStateList (API 31+, minSdk = 32).
            rv.setInt(ICON_IDS[i], "setBackgroundResource", bgRes)
            rv.setColorStateList(ICON_IDS[i], "setBackgroundTintList", ColorStateList.valueOf(bgTint))
            rv.setOnClickPendingIntent(BTN_IDS[i], actionPi(ctx, mode))
        }
        return rv
    }

    @JvmStatic
    fun cancelAll(ctx: Context) {
        lastSig = null
        try {
            NotificationManagerCompat.from(ctx).cancel(ID)
        } catch (_: Throwable) {
        }
    }

    private fun actionPi(ctx: Context, mode: Int): PendingIntent {
        val i = Intent(ctx, NotifActionReceiver::class.java).apply {
            action = ACTION_ANC
            putExtra(EXTRA_MODE, mode)
        }
        return PendingIntent.getBroadcast(
            ctx,
            REQ_ANC_BASE + mode,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openApp(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }
        return PendingIntent.getActivity(
            ctx,
            REQ_OPEN,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun canNotify(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    private fun notify(ctx: Context, id: Int, n: Notification): Boolean = try {
        NotificationManagerCompat.from(ctx).notify(id, n)
        true
    } catch (t: Throwable) {
        Log.w(TAG, "notify $id fail", t)
        false
    }

    private fun ensureChannel(ctx: Context) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CH) != null) return
            val ch = NotificationChannel(
                CH,
                Lang.t(ctx, "Sony 耳机状态与降噪", "Sony 耳機狀態與降噪", "Sony Headset Status & ANC"),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = Lang.t(
                    ctx,
                    "显示耳机电量，并可直接切换降噪模式",
                    "顯示耳機電量，並可直接切換降噪模式",
                    "Shows headset battery and lets you switch noise control",
                )
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        } catch (t: Throwable) {
            Log.w(TAG, "ensureChannel fail", t)
        }
    }

    private fun resolveColors(ctx: Context): NotifColors {
        val sysDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val themed = NightMode.wrap(ctx)
        val appDark: Boolean
        val primary: Int
        val onPrimary: Int
        val container: Int
        val onContainer: Int

        val pal = runCatching { ThemeUtil.Palette(themed) }.getOrNull()
        if (pal != null) {
            appDark = pal.dark
            primary = pal.primary
            onPrimary = pal.onPrimary
            // Avoid near-black AMOLED container blending into SystemUI's dark notification shade.
            container = if (pal.amoledOn) pal.secondaryContainer else pal.container
            onContainer = if (pal.amoledOn) pal.onSecondaryContainer else pal.onContainer
        } else {
            appDark = ThemeUtil.isDark(themed)
            primary = ThemeUtil.dyn(
                themed,
                if (appDark) "system_accent1_200" else "system_accent1_600",
                if (appDark) 0xFFD0BCFF.toInt() else 0xFF6750A4.toInt(),
            )
            onPrimary = ThemeUtil.dyn(
                themed,
                if (appDark) "system_accent1_800" else "system_accent1_0",
                if (appDark) 0xFF381E72.toInt() else 0xFFFFFFFF.toInt(),
            )
            container = ThemeUtil.dyn(
                themed,
                if (appDark) "system_accent1_700" else "system_accent1_100",
                if (appDark) 0xFF4F378B.toInt() else 0xFFEADDFF.toInt(),
            )
            onContainer = ThemeUtil.dyn(
                themed,
                if (appDark) "system_accent1_100" else "system_accent1_900",
                if (appDark) 0xFFEADDFF.toInt() else 0xFF21005D.toInt(),
            )
        }

        // Title, battery text, and mode labels sit directly on SystemUI's card surface,
        // which follows the system night mode rather than the app's theme override.
        val titleFg = if (sysDark) {
            ThemeUtil.dyn(ctx, "system_neutral1_100", 0xFFE6E0E9.toInt())
        } else {
            ThemeUtil.dyn(ctx, "system_neutral1_900", 0xFF1C1B1F.toInt())
        }
        val textFg = if (sysDark) {
            ThemeUtil.dyn(ctx, "system_neutral1_200", 0xFFCAC4D0.toInt())
        } else {
            ThemeUtil.dyn(ctx, "system_neutral1_700", 0xFF49454F.toInt())
        }
        val labelActive = if (appDark == sysDark) primary else titleFg

        return NotifColors(
            appDark = appDark,
            sysDark = sysDark,
            primary = primary,
            onPrimary = onPrimary,
            container = container,
            onContainer = onContainer,
            titleFg = titleFg,
            textFg = textFg,
            labelActive = labelActive,
            labelInactive = textFg,
        )
    }
}
