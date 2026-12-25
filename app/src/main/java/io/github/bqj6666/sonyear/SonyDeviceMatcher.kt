package io.github.bqj6666.sonyear

import android.bluetooth.BluetoothDevice
import android.content.Context
import dev.sonypods.device.SonyDeviceService
import java.util.UUID

/**
 * Sony device identity matching for the App process and hooked processes (GMS / Settings).
 * Delegates classification to [SonyDeviceService] and persists confirmed addresses/names
 * so renamed headsets and LE Audio endpoints keep working across restarts.
 */
object SonyDeviceMatcher {
    private const val PREF_NAME = "sony_known_devices"
    private const val KEY_ADDRS = "addrs"
    private const val KEY_NAMES = "names"

    @JvmStatic
    fun isSonyName(name: String?): Boolean = SonyDeviceService.isSonyName(name)

    @JvmStatic
    fun isSony(device: BluetoothDevice?): Boolean = SonyDeviceService.isSony(device)

    @JvmStatic
    fun isSony(
        address: String? = null,
        name: String? = null,
        names: Collection<String?> = emptyList(),
        serviceUuids: Collection<UUID> = emptyList(),
        hasSonyAdvertisement: Boolean = false,
    ): Boolean = SonyDeviceService.isSony(
        address = address,
        name = name,
        names = names,
        serviceUuids = serviceUuids,
        hasSonyAdvertisement = hasSonyAdvertisement,
    )

    @JvmStatic
    fun isKnownSonyAddress(address: String?): Boolean = SonyDeviceService.isKnownSonyAddress(address)

    @JvmStatic
    fun remember(context: Context?, address: String?, name: String? = null) {
        val normAddr = address?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (normAddr != null) SonyDeviceService.rememberAddress(normAddr)
        val ctx = context ?: return
        runCatching {
            val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val addrs = HashSet(sp.getStringSet(KEY_ADDRS, emptySet()).orEmpty())
            val names = HashSet(sp.getStringSet(KEY_NAMES, emptySet()).orEmpty())
            var changed = false
            if (normAddr != null && addrs.add(normAddr)) changed = true
            val cleanName = name?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanName != null && names.add(cleanName)) changed = true
            if (changed) {
                sp.edit()
                    .putStringSet(KEY_ADDRS, addrs)
                    .putStringSet(KEY_NAMES, names)
                    .apply()
            }
        }
    }

    @JvmStatic
    fun loadPersisted(context: Context?) {
        val ctx = context ?: return
        runCatching {
            val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            sp.getStringSet(KEY_ADDRS, emptySet()).orEmpty().forEach { addr ->
                SonyDeviceService.rememberAddress(addr)
            }
        }
    }

    @JvmStatic
    fun knownNames(context: Context?): Set<String> {
        val ctx = context ?: return emptySet()
        return runCatching {
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getStringSet(KEY_NAMES, emptySet())
                .orEmpty()
                .toSet()
        }.getOrDefault(emptySet())
    }
}
