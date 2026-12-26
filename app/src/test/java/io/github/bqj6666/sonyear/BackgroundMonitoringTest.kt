package io.github.bqj6666.sonyear

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** JVM tests for KeepAlive, BootReceiver, and AliveReceiver policies aligned with FxxkMoondrop. */
@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundMonitoringTest {
    private val context = MonitorContext()

    @Before
    fun setUpMain() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun resetRunning() {
        HeadsetDetectService.RUNNING = false
        Dispatchers.resetMain()
    }

    @Test
    fun `both switches must be enabled`() {
        assertFalse(KeepAlive.enabled(null))
        assertTrue(KeepAlive.enabled(context))
        for (enable in listOf(false, true)) {
            for (auto in listOf(false, true)) {
                context.flags["enable"] = enable
                context.flags["auto_service"] = auto
                assertEquals(enable && auto, KeepAlive.enabled(context))
            }
        }
    }

    @Test
    fun `settings setter writes both flags and starts or stops monitoring`() {
        KeepAlive.setEnabled(context, false)
        assertEquals(mapOf("enable" to false, "auto_service" to false, "monitor_idle" to true), context.flags)
        assertEquals(1, context.stops)
        assertEquals(0, context.starts)
        KeepAlive.setEnabled(context, true)
        assertTrue(KeepAlive.enabled(context))
        assertEquals(1, context.starts)
        assertFalse(HeadsetDetectService.RUNNING)
    }

    @Test
    fun `bg_hide helper reads bg_hide migrates legacy hide_recents and clears legacy key on write`() {
        assertFalse(KeepAlive.isBgHideEnabled(null))
        assertFalse(KeepAlive.isBgHideEnabled(context))

        context.flags["hide_recents"] = true
        assertTrue(KeepAlive.isBgHideEnabled(context))

        context.flags["bg_hide"] = false
        assertFalse(KeepAlive.isBgHideEnabled(context))

        KeepAlive.setBgHideEnabled(context, true)
        assertTrue(KeepAlive.isBgHideEnabled(context))
        assertEquals(true, context.flags["bg_hide"])
        assertFalse(context.flags.containsKey("hide_recents"))
    }

    @Test
    fun `a rejected start does not claim the service is running or clear idle`() {
        KeepAlive.markIdle(context)
        context.rejectStart = true
        BootReceiver().onReceive(context, Event(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(1, context.starts)
        assertFalse(HeadsetDetectService.RUNNING)
        assertFalse(KeepAlive.shouldRecover(context))

        BootReceiver().onReceive(context, Event(BluetoothDevice.ACTION_ACL_CONNECTED))
        assertEquals(2, context.starts)
        assertFalse(KeepAlive.shouldRecover(context))
    }

    @Test
    fun `boot connection and update receivers honor either disabled flag`() {
        for (flag in listOf("enable", "auto_service")) {
            context.flags.clear()
            context.flags[flag] = false
            for (intent in backgroundIntents()) BootReceiver().onReceive(context, intent)
        }
        assertEquals(0, context.starts)
    }

    @Test
    fun `native connection broadcasts restart an idle service`() {
        KeepAlive.markIdle(context)
        for (intent in backgroundIntents()) BootReceiver().onReceive(context, intent)
        assertEquals(backgroundIntents().size, context.starts)
        assertTrue(KeepAlive.shouldRecover(context))
    }

    @Test
    fun `profile disconnects unrelated devices and unknown broadcasts do not start an idle service`() {
        KeepAlive.markIdle(context)
        for (action in listOf(
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
            HeadsetReceiver.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED,
        )) {
            BootReceiver().onReceive(context, Event(action, BluetoothProfile.STATE_DISCONNECTED))
            BootReceiver().onReceive(context, Event(action, BluetoothProfile.STATE_CONNECTING))
            BootReceiver().onReceive(context, Event(action))
        }
        for (name in listOf("Fitness Band", "Keyboard", null)) {
            BootReceiver().onReceive(context, Event(BluetoothDevice.ACTION_ACL_CONNECTED, deviceName = name))
        }
        BootReceiver().onReceive(context, null)
        BootReceiver().onReceive(context, Event("unrelated"))
        assertEquals(0, context.starts)
        assertFalse(KeepAlive.shouldRecover(context))
    }

    @Test
    fun `ACL name fallback resolves bonded name and fails closed on missing address or SecurityException`() {
        val bonded = mapOf("AA:BB:CC:DD:EE:01" to "WF-1000XM5", "11:22:33:44:55:66" to "Keyboard")
        assertEquals("WF-1000XM5", BootReceiver.resolveAclName(null, "AA:BB:CC:DD:EE:01", bonded::get))
        assertNull(BootReceiver.resolveAclName(null, "99:88:77:66:55:44", bonded::get))
        assertNull(BootReceiver.resolveAclName(null, null) { error("must not query without address") })
        assertNull(BootReceiver.resolveAclName(null, "AA:BB:CC:DD:EE:01") { throw SecurityException("denied") })
        assertEquals("WH-1000XM5", BootReceiver.resolveAclName("WH-1000XM5", null) { error("unneeded lookup") })
    }

    @Test
    fun `watchdog ignores null or wrong action and does not prod an already running service`() {
        AliveReceiver().onReceive(context, null)
        AliveReceiver().onReceive(context, Event("io.github.bqj6666.sonyear.ALIVE_TICK"))
        assertEquals(0, context.starts)

        HeadsetDetectService.RUNNING = true
        AliveReceiver().onReceive(context, Event(AliveReceiver.ACTION))
        assertEquals(0, context.starts)
    }

    @Test
    fun `watchdog recovers a missing service only when enabled and not idle`() {
        for (flag in listOf("enable", "auto_service")) {
            context.flags.clear()
            context.flags[flag] = false
            AliveReceiver().onReceive(context, Event(AliveReceiver.ACTION))
        }
        assertEquals(0, context.starts)

        context.flags.clear()
        KeepAlive.markIdle(context)
        AliveReceiver().onReceive(context, Event(AliveReceiver.ACTION))
        assertEquals(0, context.starts)

        KeepAlive.wake(context)
        AliveReceiver().onReceive(context, Event(AliveReceiver.ACTION))
        assertEquals(1, context.starts)
    }

    @Test
    fun `watchdog tolerates platform background start rejection`() {
        context.rejectStart = true
        AliveReceiver().onReceive(context, Event(AliveReceiver.ACTION))
        assertEquals(1, context.starts)
        assertFalse(HeadsetDetectService.RUNNING)
    }

    @Test
    fun `explicit enable clears the intentional idle marker`() {
        KeepAlive.markIdle(context)
        KeepAlive.setEnabled(context, true)
        assertTrue(KeepAlive.shouldRecover(context))
        assertEquals(1, context.starts)
    }

    private fun backgroundIntents() = listOf(
        Event(Intent.ACTION_BOOT_COMPLETED),
        Event(Intent.ACTION_MY_PACKAGE_REPLACED),
        Event(BluetoothDevice.ACTION_ACL_CONNECTED),
        Event(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED, BluetoothProfile.STATE_CONNECTED),
        Event(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED, BluetoothProfile.STATE_CONNECTED),
        Event(HeadsetReceiver.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED, BluetoothProfile.STATE_CONNECTED),
    )

    private class Event(
        private val name: String,
        private val state: Int = -1,
        private val deviceName: String? = "WF-1000XM5",
    ) : Intent() {
        override fun getAction() = name
        override fun getIntExtra(name: String?, defaultValue: Int) =
            if (name == BluetoothProfile.EXTRA_STATE) state else defaultValue
        override fun getStringExtra(name: String?) = when (name) {
            BluetoothDevice.EXTRA_NAME -> deviceName
            else -> null
        }
    }

    private class MonitorContext : ContextWrapper(null) {
        val flags = mutableMapOf<String, Boolean>()
        var starts = 0
        var stops = 0
        var rejectStart = false

        private val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { self, method, args ->
            when (method.name) {
                "putBoolean" -> { flags[args[0] as String] = args[1] as Boolean; self }
                "putInt", "putString", "putStringSet" -> self
                "remove" -> { flags.remove(args[0] as String); self }
                "apply" -> null
                "commit" -> true
                else -> error("Unexpected editor call: ${method.name}")
            }
        } as SharedPreferences.Editor

        private val preferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "contains" -> flags.containsKey(args[0] as String)
                "getBoolean" -> flags[args[0] as String] ?: args[1] as Boolean
                "getInt", "getLong", "getString", "getStringSet" -> args[1]
                "edit" -> editor
                else -> error("Unexpected preference call: ${method.name}")
            }
        } as SharedPreferences

        override fun getSharedPreferences(name: String?, mode: Int) = preferences
        override fun getSystemService(name: String): Any? = null
        override fun startService(service: Intent?): ComponentName? {
            starts++
            if (rejectStart) throw IllegalStateException("Background start denied")
            return ComponentName("io.github.bqj6666.sonyear", HeadsetDetectService::class.java.name)
        }
        override fun stopService(service: Intent?): Boolean {
            stops++
            return true
        }
    }
}
