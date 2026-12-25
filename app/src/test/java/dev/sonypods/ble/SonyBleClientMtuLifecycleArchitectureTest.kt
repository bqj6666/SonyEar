package dev.sonypods.ble

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SonyBleClientMtuLifecycleArchitectureTest {
    private val source: String by lazy {
        val relative = Path.of("src/main/java/dev/sonypods/ble/SonyBleClient.kt")
        val candidates = sequenceOf(Path.of(""), Path.of("app"), Path.of("..", "app"))
            .map { it.resolve(relative).normalize() }
        candidates.firstOrNull { it.isRegularFile() }
            ?.let(Files::readString)
            ?: error("SonyBleClient.kt not found from ${Path.of("").toAbsolutePath()}")
    }

    private fun section(startMarker: String, endMarker: String): String {
        val startIndex = source.indexOf(startMarker)
        assertTrue("Missing section start: $startMarker", startIndex >= 0)
        val endIndex = source.indexOf(endMarker, startIndex + startMarker.length)
        assertTrue("Missing section end: $endMarker", endIndex > startIndex)
        return source.substring(startIndex, endIndex)
    }

    @Test
    fun aospGattHandshakeRequestsMtuWithBoundedFallback() {
        val handshake = section(
            "private fun beginTandemHandshake(",
            "private fun handleCharacteristicRead(",
        )
        assertTrue(handshake.contains("hasAutomaticMtuSettled(gatt)"))
        assertTrue(handshake.contains("requestMtu("))
        assertTrue(handshake.contains("HandshakeStep.RequestMtu"))
        assertTrue(handshake.contains("MTU_REQUEST_TIMEOUT_MS"))
        assertTrue(handshake.contains("scheduleHandshakeFallback("))
        assertFalse(source.contains("HandshakeStep.AwaitAutomaticMtu"))
        assertTrue(source.contains("private const val SONY_PREFERRED_MTU = 517"))
        assertTrue(source.contains("private const val MTU_REQUEST_TIMEOUT_MS = 2_000L"))

        val mtuCallback = section(
            "override fun onMtuChanged(",
            "override fun onCharacteristicRead(",
        )
        assertTrue(mtuCallback.contains("if (markAutomaticMtuSettled(gatt)) return"))
        assertTrue(mtuCallback.contains("handshakeStep == HandshakeStep.RequestMtu"))
        assertTrue(mtuCallback.contains("cancelHandshakeTimeout()"))
        assertTrue(mtuCallback.contains("enableDetermineMtuNotifications(gatt)"))
    }

    @Test
    fun gattCallbackIncludesApi32Fallbacks() {
        val callback = section(
            "private val gattCallback =",
            "fun startScan(",
        )
        assertTrue(
            "Missing API 32 3-arg onCharacteristicRead fallback",
            Regex(
                "override fun onCharacteristicRead\\(\\s*" +
                    "gatt: BluetoothGatt,\\s*" +
                    "characteristic: BluetoothGattCharacteristic,\\s*" +
                    "status: Int,?\\s*\\)"
            ).containsMatchIn(callback),
        )
        assertTrue(
            "Missing API 32 2-arg onCharacteristicChanged fallback",
            Regex(
                "override fun onCharacteristicChanged\\(\\s*" +
                    "gatt: BluetoothGatt,\\s*" +
                    "characteristic: BluetoothGattCharacteristic,?\\s*\\)"
            ).containsMatchIn(callback),
        )
        assertTrue(
            "API 32 read fallback must guard SDK_INT < TIRAMISU and delegate",
            callback.contains(
                "handleCharacteristicRead(gatt, characteristic.uuid, characteristic.value ?: ByteArray(0), status)"
            ),
        )
        assertTrue(
            "API 32 change fallback must guard SDK_INT < TIRAMISU and delegate",
            callback.contains(
                "handleCharacteristicChanged(gatt, characteristic, characteristic.value ?: ByteArray(0))"
            ),
        )
        assertTrue(callback.contains("if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return"))
    }

    @Test
    fun gattCloseIsImmediateOnDisconnectAndBoundedWhenDeferred() {
        assertTrue(source.contains("IdentityHashMap<BluetoothGatt, GattLifecycle>"))
        assertTrue(source.contains("var deferredCloseRunnable: Runnable? = null"))
        assertTrue(source.contains("private const val GATT_DEFERRED_CLOSE_TIMEOUT_MS = 500L"))
        assertTrue(source.contains("requestGattClose(gatt, disconnectedObserved = true)"))

        val requestClose = section(
            "private fun requestGattClose(",
            "private fun closeGattNow(",
        )
        assertTrue(
            requestClose.contains(
                "disconnectedObserved || lifecycle.automaticMtuSettled || !lifecycle.connectedObserved"
            )
        )
        assertTrue(requestClose.contains("GATT_DEFERRED_CLOSE_TIMEOUT_MS"))
        assertTrue(requestClose.contains("deferredCloseRunnable"))
        assertTrue(requestClose.contains("closeGattNow("))

        val closeNow = section(
            "private fun closeGattNow(",
            "private fun bindLeAudioProxy(",
        )
        assertTrue(closeNow.contains("gattLifecycles.remove(target)"))
        assertTrue(closeNow.contains("deferredCloseRunnable"))
        assertTrue(closeNow.contains("removeCallbacks"))
    }

    @Test
    fun connectSppWarmsSdpAndFallsBackAcrossTableSets() {
        val connectSpp = section(
            "private fun connectSpp(",
            "private fun openSppSocket(",
        )
        assertTrue(connectSpp.contains("fetchUuidsWithSdp()"))
        assertTrue(connectSpp.contains("SonySppTableSet.TABLE_SET_2"))
        assertTrue(connectSpp.contains("SonySppTableSet.TABLE_SET_1"))
        assertTrue(connectSpp.contains("sppUuid = matchedTableSet.normalUuid"))
        assertFalse(connectSpp.contains("illegal state. initiator not found"))

        val openSocket = section(
            "private fun openSppSocket(",
            "private fun sppFallbackToGattAllowed(",
        )
        assertTrue(openSocket.contains("candidateTableSets: List<SonySppTableSet>"))
        assertTrue(openSocket.contains("Pair<BluetoothSocket, SonySppTableSet>?"))
        assertTrue(openSocket.contains("for (candidate in candidateTableSets)"))
        assertTrue(openSocket.contains("return socket to candidate"))
        assertTrue(openSocket.contains("SC_RETRY_DELAY_MS"))
    }
}
