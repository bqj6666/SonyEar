package io.github.bqj6666.sonyear

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Unified battery store supporting both Sony TWS (left / right / case)
 * and over-ear headsets (single battery), plus system broadcast fallback.
 */
object BatteryStore {
    const val FORM_UNKNOWN = "UNKNOWN"
    const val FORM_HEADSET = "HEADSET"
    const val FORM_TRUE_WIRELESS = "TRUE_WIRELESS"

    private val systemLevels = ConcurrentHashMap<String, Int>()
    private val sonySingle = ConcurrentHashMap<String, Int>()
    private val sonyLeft = ConcurrentHashMap<String, Int>()
    private val sonyRight = ConcurrentHashMap<String, Int>()
    private val sonyCase = ConcurrentHashMap<String, Int>()
    private val formFactors = ConcurrentHashMap<String, String>()

    private fun norm(address: String?): String? =
        address?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

    @JvmStatic
    fun setSystem(address: String?, level: Int) {
        val k = norm(address) ?: return
        if (level in 0..100) systemLevels[k] = level else systemLevels.remove(k)
    }

    @JvmStatic
    fun getSystem(address: String?): Int {
        val k = norm(address) ?: return -1
        return systemLevels[k] ?: -1
    }

    @JvmStatic
    fun updateFromSony(
        address: String?,
        formFactor: String?,
        single: Int?,
        left: Int?,
        right: Int?,
        cradle: Int?,
    ) {
        val k = norm(address) ?: return
        formFactors[k] = formFactor ?: FORM_UNKNOWN
        putOrRemove(sonySingle, k, single)
        putOrRemove(sonyLeft, k, left)
        putOrRemove(sonyRight, k, right)
        putOrRemove(sonyCase, k, cradle)
    }

    private fun putOrRemove(map: ConcurrentHashMap<String, Int>, key: String, value: Int?) {
        if (value != null && value in 0..100) map[key] = value else map.remove(key)
    }

    @JvmStatic
    fun clearDevice(address: String?) {
        val k = norm(address) ?: return
        sonySingle.remove(k)
        sonyLeft.remove(k)
        sonyRight.remove(k)
        sonyCase.remove(k)
        formFactors.remove(k)
    }

    @JvmStatic
    fun getFormFactor(address: String?): String {
        val k = norm(address) ?: return FORM_UNKNOWN
        return formFactors[k] ?: FORM_UNKNOWN
    }

    @JvmStatic
    fun getSingle(address: String?): Int = norm(address)?.let { sonySingle[it] } ?: -1

    @JvmStatic
    fun getLeft(address: String?): Int = norm(address)?.let { sonyLeft[it] } ?: -1

    @JvmStatic
    fun getRight(address: String?): Int = norm(address)?.let { sonyRight[it] } ?: -1

    @JvmStatic
    fun getCase(address: String?): Int = norm(address)?.let { sonyCase[it] } ?: -1

    @JvmStatic
    fun isSideConnected(address: String?, side: Int): Boolean = when (side) {
        1 -> getLeft(address) >= 0
        2 -> getRight(address) >= 0
        else -> false
    }

    data class ResolvedBattery(
        val formFactor: String,
        val single: Int,
        val left: Int,
        val right: Int,
        val cradle: Int,
        val system: Int,
    ) {
        val hasTws: Boolean get() = left >= 0 || right >= 0 || cradle >= 0
        val hasAny: Boolean get() = hasTws || single >= 0 || system >= 0
        val isHeadset: Boolean get() = formFactor == FORM_HEADSET || (!hasTws && single >= 0)
    }

    @JvmStatic
    fun resolve(primaryAddr: String?, secondaryAddr: String? = null): ResolvedBattery {
        val k1 = norm(primaryAddr)
        val k2 = norm(secondaryAddr)?.takeIf { it != k1 }
        fun pick(map: ConcurrentHashMap<String, Int>): Int =
            k1?.let { map[it] } ?: k2?.let { map[it] } ?: -1
        val form = k1?.let { formFactors[it] } ?: k2?.let { formFactors[it] } ?: FORM_UNKNOWN
        return ResolvedBattery(
            formFactor = form,
            single = pick(sonySingle),
            left = pick(sonyLeft),
            right = pick(sonyRight),
            cradle = pick(sonyCase),
            system = pick(systemLevels),
        )
    }

    @JvmStatic
    fun formatSummary(ctx: Context?, primaryAddr: String?, secondaryAddr: String? = null): String {
        val r = resolve(primaryAddr, secondaryAddr)
        return formatSummary(ctx, r)
    }

    @JvmStatic
    fun formatSummary(ctx: Context?, r: ResolvedBattery): String {
        if (r.hasTws) {
            val parts = ArrayList<String>(3)
            if (r.left >= 0) parts.add("${Lang.t(ctx, "左", "左", "L")} ${r.left}%")
            if (r.right >= 0) parts.add("${Lang.t(ctx, "右", "右", "R")} ${r.right}%")
            if (r.cradle >= 0) parts.add("${Lang.t(ctx, "盒", "盒", "C")} ${r.cradle}%")
            if (parts.isNotEmpty()) return parts.joinToString(" · ")
        }
        val main = when {
            r.single >= 0 -> r.single
            r.system >= 0 -> r.system
            else -> -1
        }
        return if (main >= 0) "$main%" else Lang.t(ctx, "电量未知", "電量未知", "Battery unknown")
    }
}
