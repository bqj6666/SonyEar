package io.github.bqj6666.sonyear

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager

/**
 * Checks required runtime permissions and optional LSPosed enhancement status.
 */
object PermissionChecker {
    const val ACTION_NONE = 0
    const val ACTION_RUNTIME = 1
    const val ACTION_BATTERY = 3
    const val ACTION_ROOT_RECHECK = 4

    @JvmStatic
    fun checkAll(ctx: Context): List<Item> {
        val list = ArrayList<Item>()

        val btOk = Build.VERSION.SDK_INT < 31 || (
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
            )
        list.add(
            Item(
                Lang.t(ctx, "蓝牙权限", "藍牙權限", "Bluetooth permission"),
                btOk,
                if (btOk) Lang.t(ctx, "已授予", "已授予", "Granted")
                else Lang.t(ctx, "未授予，无法扫描或连接耳机", "未授予，無法掃描或連線耳機", "Required to scan and connect headphones"),
                ACTION_RUNTIME, 1, true,
            )
        )

        val notifOk = Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        list.add(
            Item(
                Lang.t(ctx, "通知权限", "通知權限", "Notification permission"),
                notifOk,
                if (notifOk) Lang.t(ctx, "已授予", "已授予", "Granted")
                else Lang.t(ctx, "未授予，无法显示电量与控制通知", "未授予，無法顯示電量與控制通知", "Required for battery and ANC notifications"),
                ACTION_RUNTIME, 2, true,
            )
        )

        val battOk = try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm != null && pm.isIgnoringBatteryOptimizations(ctx.packageName)
        } catch (_: Exception) {
            true
        }
        list.add(
            Item(
                Lang.t(ctx, "电池优化白名单", "電池最佳化白名單", "Battery exemption"),
                battOk,
                if (battOk) Lang.t(ctx, "已加入", "已加入", "Exempted")
                else Lang.t(ctx, "未加入，点按申请以降低后台被杀风险", "未加入，點按申請以降低背景被殺風險", "Not exempted — tap to request"),
                ACTION_BATTERY, 0, false,
            )
        )

        val hookActive = EnvProbe.isFastPairHookActive(ctx)
        list.add(
            Item(
                Lang.t(ctx, "LSPosed 模块集成", "LSPosed 模組整合", "LSPosed module"),
                hookActive,
                if (hookActive) Lang.t(ctx, "已激活（Fast Pair 与详情页可用）", "已啟用（Fast Pair 與詳情頁可用）", "Active (popup & details panel ready)")
                else Lang.t(ctx, "未激活（独立 App 控制不受影响）", "未啟用（獨立 App 控制不受影響）", "Inactive (standalone app control still works)"),
                ACTION_ROOT_RECHECK, 0, false,
            )
        )

        val tandemOk = btOk
        list.add(
            Item(
                Lang.t(ctx, "Sony Tandem 直连", "Sony Tandem 直連", "Sony Tandem link"),
                tandemOk,
                if (tandemOk) Lang.t(ctx, "应用进程直连可用（免 Root）", "應用行程直連可用（免 Root）", "Ready in app process (no root required)")
                else Lang.t(ctx, "请先授予蓝牙权限", "請先授予藍牙權限", "Grant Bluetooth permission first"),
                ACTION_NONE, 0, true,
            )
        )

        val rootOk = RootShell.isAvailable()
        list.add(
            Item(
                Lang.t(ctx, "Root 增强（可选）", "Root 增強（可選）", "Root access (optional)"),
                rootOk,
                when {
                    rootOk -> Lang.t(
                        ctx,
                        "已授权（系统壁纸同步、调试日志）",
                        "已授權（系統桌布同步、除錯日誌）",
                        "Granted (system wallpaper sync, debug logs)",
                    )
                    RootShell.sawBinaryLastProbe() || EnvProbe.isRooted() -> Lang.t(
                        ctx,
                        "未获授权，请在 Root 管理器授权后点击重测",
                        "未獲授權，請在 Root 管理器授權後點擊重測",
                        "Not authorized — grant in root manager, then tap to recheck",
                    )
                    else -> Lang.t(
                        ctx,
                        "未检测到（可选，用于系统壁纸同步与调试日志）",
                        "未偵測到（可選，用於系統桌布同步與除錯日誌）",
                        "Not detected (optional: system wallpaper sync & debug logs)",
                    )
                },
                ACTION_ROOT_RECHECK, 0, false,
            )
        )

        return list
    }

    @JvmStatic
    fun countMissing(items: List<Item>): Int = items.count { !it.ok }

    @JvmStatic
    fun countMissingRequired(items: List<Item>): Int = items.count { it.required && !it.ok }

    class Item(
        @JvmField val name: String,
        @JvmField val ok: Boolean,
        @JvmField val detail: String,
        @JvmField val action: Int,
        @JvmField val requestCode: Int,
        @JvmField val required: Boolean,
    )
}
