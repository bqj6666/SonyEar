package io.github.bqj6666.sonyear

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Collects SonyEar diagnostic logs into a ZIP archive in external files / cache dir.
 */
object LogCollector {
    private const val ZIP_PREFIX = "SonyEar_logs_"

    @JvmStatic
    fun privacyNotice(ctx: Context?): String = Lang.t(
        ctx,
        "导出的 ZIP 包含系统版本、应用日志、当前 Sony 耳机状态及协议调试日志。不包含个人账号信息。",
        "匯出的 ZIP 包含系統版本、應用日誌、目前 Sony 耳機狀態與協定除錯日誌。不包含個人帳號資訊。",
        "The exported ZIP includes Android version, app logs, current Sony headset state, and Tandem debug logs. No account info is included.",
    )

    @JvmStatic
    fun collect(ctx: Context): String {
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.cacheDir, "logs").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val zipFile = File(dir, "$ZIP_PREFIX$stamp.zip")

        ZipOutputStream(zipFile.outputStream().buffered()).use { zos ->
            fun addText(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            addText("01_device_info.txt", buildDeviceInfo(ctx))
            addText("02_app_log.txt", AppLog.snapshot())
            addText("03_tandem_debug.txt", SonyEngineManager.formatDebugLogs())
        }
        return zipFile.absolutePath
    }

    private fun buildDeviceInfo(ctx: Context): String {
        val sb = StringBuilder()
        sb.append("==== SonyEar Diagnostic Info ====\n")
        sb.append("Time: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())).append('\n')
        sb.append("App version: ").append(appVersion(ctx, ctx.packageName)).append('\n')
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("Model: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        sb.append("Hook active cached: ").append(EnvProbe.hookActiveCached()).append('\n')
        sb.append("Rooted: ").append(EnvProbe.isRooted()).append('\n')
        sb.append("Sound Connect version: ").append(appVersion(ctx, HookIpc.SOUND_CONNECT)).append('\n')

        val st = SonyEngineManager.state.value
        sb.append("\n==== Connected Sony Headset ====\n")
        sb.append("Device: ").append(st.connectedDevice?.name ?: "none").append('\n')
        sb.append("Address: ").append(st.connectedDevice?.address ?: "none").append('\n')
        sb.append("Model name: ").append(st.deviceInfo.modelName ?: "unknown").append('\n')
        sb.append("Firmware: ").append(st.deviceInfo.firmwareVersion ?: "unknown").append('\n')
        sb.append("Transport: ").append(st.connectionInfo?.transport ?: "none").append('\n')
        sb.append("Capabilities known: ").append(st.capabilitiesKnown).append('\n')
        sb.append("Form factor: ").append(st.connectedProfile?.capabilities?.formFactor?.name ?: "UNKNOWN").append('\n')
        sb.append("ANC mode: ").append(st.noiseControlState.controlMode?.name ?: "unknown").append('\n')
        sb.append("Ambient level: ").append(st.noiseControlState.ambientLevel).append('\n')
        sb.append("DSEE: ").append(st.upscalingEnabled).append('\n')
        sb.append("Codec: ").append(st.soundQualityState.codec?.name ?: "unknown").append('\n')
        sb.append("Battery: single=").append(st.batteryState.single)
            .append(" L=").append(st.batteryState.left)
            .append(" R=").append(st.batteryState.right)
            .append(" C=").append(st.batteryState.cradle).append('\n')

        runCatching {
            val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            val bonded = adapter?.bondedDevices.orEmpty()
            sb.append("\n==== Paired Sony Devices ====\n")
            bonded.filter { SonyDeviceMatcher.isSony(it) }.forEach { d ->
                sb.append(" - ").append(d.name ?: "?").append(" [").append(d.address).append("]\n")
            }
        }
        return sb.toString()
    }

    private fun appVersion(ctx: Context, pkg: String): String = try {
        val pi = if (Build.VERSION.SDK_INT >= 33) {
            ctx.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageInfo(pkg, 0)
        }
        "${pi.versionName ?: "?"} (${pi.longVersionCode})"
    } catch (_: Throwable) {
        "not installed"
    }
}
