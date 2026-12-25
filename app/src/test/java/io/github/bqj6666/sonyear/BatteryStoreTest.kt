package io.github.bqj6666.sonyear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryStoreTest {
    @Test
    fun twsBatteryAndSideConnected() {
        val addr = "11:22:33:44:55:66"
        BatteryStore.clearDevice(addr)
        BatteryStore.updateFromSony(addr, BatteryStore.FORM_TRUE_WIRELESS, null, 85, null, 60)

        assertTrue(BatteryStore.isSideConnected(addr, 1))
        assertFalse(BatteryStore.isSideConnected(addr, 2))
        val r = BatteryStore.resolve(addr)
        assertTrue(r.hasTws)
        assertFalse(r.isHeadset)
        assertEquals(85, r.left)
        assertEquals(60, r.cradle)
        BatteryStore.clearDevice(addr)
    }

    @Test
    fun zeroPercentIsValidAndConnected() {
        val addr = "DE:AD:BE:EF:00:01"
        BatteryStore.clearDevice(addr)
        BatteryStore.updateFromSony(addr, BatteryStore.FORM_TRUE_WIRELESS, null, 0, null, null)

        assertTrue(BatteryStore.isSideConnected(addr, 1))
        assertFalse(BatteryStore.isSideConnected(addr, 2))
        val tws = BatteryStore.resolve(addr)
        assertTrue(tws.hasTws)
        assertTrue(tws.hasAny)
        assertFalse(tws.isHeadset)
        assertEquals(0, tws.left)
        val twsSummary = BatteryStore.formatSummary(null, tws)
        assertTrue("Expected 0% summary, got: $twsSummary", twsSummary == "左 0%" || twsSummary == "L 0%")

        BatteryStore.clearDevice(addr)
        BatteryStore.updateFromSony(addr, BatteryStore.FORM_HEADSET, 0, null, null, null)
        val headset = BatteryStore.resolve(addr)
        assertTrue(headset.hasAny)
        assertTrue(headset.isHeadset)
        assertEquals("0%", BatteryStore.formatSummary(null, headset))
        BatteryStore.clearDevice(addr)
    }

    @Test
    fun overEarSingleBattery() {
        val addr = "AA:BB:CC:11:22:33"
        BatteryStore.clearDevice(addr)
        BatteryStore.updateFromSony(addr, BatteryStore.FORM_HEADSET, 72, null, null, null)

        val r = BatteryStore.resolve(addr)
        assertFalse(r.hasTws)
        assertTrue(r.isHeadset)
        assertEquals(72, r.single)
        assertEquals("72%", BatteryStore.formatSummary(null, r))
        BatteryStore.clearDevice(addr)
    }
}
