package io.github.bqj6666.sonyear

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import dev.sonypods.device.HeadsetRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionLifecycleTest {
    @After
    fun tearDown() {
        HeadsetRegistry.resetForTesting()
    }

    @Test
    fun `acceptsConnection filters ACL and audio profile broadcasts by Sony match and connected state`() {
        assertTrue(
            BootReceiver.acceptsConnection(
                action = BluetoothDevice.ACTION_ACL_CONNECTED,
                state = -1,
                isSony = true,
            )
        )
        assertFalse(
            BootReceiver.acceptsConnection(
                action = BluetoothDevice.ACTION_ACL_CONNECTED,
                state = BluetoothProfile.STATE_CONNECTED,
                isSony = false,
            )
        )

        val profileActions = listOf(
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            HeadsetReceiver.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED,
        )
        for (action in profileActions) {
            assertTrue(BootReceiver.acceptsConnection(action, BluetoothProfile.STATE_CONNECTED, isSony = true))
            assertFalse(BootReceiver.acceptsConnection(action, BluetoothProfile.STATE_CONNECTED, isSony = false))
            assertFalse(BootReceiver.acceptsConnection(action, BluetoothProfile.STATE_DISCONNECTED, isSony = true))
            assertFalse(BootReceiver.acceptsConnection(action, BluetoothProfile.STATE_CONNECTING, isSony = true))
        }

        assertFalse(BootReceiver.acceptsConnection(BluetoothDevice.ACTION_ACL_DISCONNECTED, -1, isSony = true))
        assertFalse(BootReceiver.acceptsConnection(null, BluetoothProfile.STATE_CONNECTED, isSony = true))
    }

    @Test
    fun `isOtherAudioProfileConnected detects remaining connected profiles and handles empty addresses`() {
        val addr = "AA:BB:CC:DD:EE:01"

        assertTrue(
            HeadsetReceiver.isOtherAudioProfileConnected(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                address = addr,
                a2dpAddrs = { emptyList() },
                headsetAddrs = { listOf(addr.lowercase()) },
                leAudioAddrs = { emptyList() },
            )
        )
        assertTrue(
            HeadsetReceiver.isOtherAudioProfileConnected(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                address = addr,
                a2dpAddrs = { emptyList() },
                headsetAddrs = { emptyList() },
                leAudioAddrs = { listOf(addr) },
            )
        )
        assertTrue(
            HeadsetReceiver.isOtherAudioProfileConnected(
                action = BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                address = addr,
                a2dpAddrs = { listOf(addr) },
                headsetAddrs = { emptyList() },
                leAudioAddrs = { emptyList() },
            )
        )
        assertTrue(
            HeadsetReceiver.isOtherAudioProfileConnected(
                action = HeadsetReceiver.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED,
                address = addr,
                a2dpAddrs = { listOf(addr) },
                headsetAddrs = { emptyList() },
                leAudioAddrs = { emptyList() },
            )
        )
        assertFalse(
            HeadsetReceiver.isOtherAudioProfileConnected(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                address = addr,
                a2dpAddrs = { listOf(addr) },
                headsetAddrs = { emptyList() },
                leAudioAddrs = { emptyList() },
            )
        )
        assertFalse(
            HeadsetReceiver.isOtherAudioProfileConnected(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                address = null,
                a2dpAddrs = { listOf(addr) },
                headsetAddrs = { listOf(addr) },
                leAudioAddrs = { listOf(addr) },
            )
        )
        assertFalse(
            HeadsetReceiver.isOtherAudioProfileConnected(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                address = "   ",
                a2dpAddrs = { listOf(addr) },
                headsetAddrs = { listOf(addr) },
                leAudioAddrs = { listOf(addr) },
            )
        )
    }

    @Test
    fun `isOtherAudioProfileConnected treats paired LE identity as same headset`() {
        val classic = "AA:BB:CC:DD:EE:10"
        val le = "AA:BB:CC:DD:EE:11"
        HeadsetRegistry.rememberPair(leAddress = le, controlAddress = classic)

        assertTrue(
            HeadsetReceiver.isOtherAudioProfileConnected(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                address = classic,
                a2dpAddrs = { emptyList() },
                headsetAddrs = { emptyList() },
                leAudioAddrs = { listOf(le) },
            )
        )
    }

    @Test
    fun `shouldTriggerPollPopup fires only for newly connected audio addresses`() {
        val classic = "AA:BB:CC:DD:EE:20"
        val le = "AA:BB:CC:DD:EE:21"
        HeadsetRegistry.rememberPair(leAddress = le, controlAddress = classic)

        assertTrue(
            HeadsetDetectService.shouldTriggerPollPopup(
                addr = classic,
                audioAddrs = setOf(classic),
                prevAudioAddrs = emptySet(),
            )
        )
        assertFalse(
            HeadsetDetectService.shouldTriggerPollPopup(
                addr = classic,
                audioAddrs = setOf(classic),
                prevAudioAddrs = setOf(classic),
            )
        )
        assertFalse(
            HeadsetDetectService.shouldTriggerPollPopup(
                addr = classic,
                audioAddrs = setOf(classic),
                prevAudioAddrs = setOf(le),
            )
        )
        assertFalse(
            HeadsetDetectService.shouldTriggerPollPopup(
                addr = classic,
                audioAddrs = setOf("11:22:33:44:55:66"),
                prevAudioAddrs = emptySet(),
            )
        )
    }
}
