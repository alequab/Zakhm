package app.zakhm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DebugTextTest {
    @Test
    fun shortensVins() {
        val line = DebugText.clean("car said 1HGCM82633A004352 over OBD")
        assertEquals("car said VIN-*004352 over OBD", line)
        assertFalse(line.contains("1HGCM"))
    }

    @Test
    fun shortensVinsInAnyCase() {
        assertEquals("VIN-*a00435", DebugText.clean("1hgcm82633aa00435"))
    }

    @Test
    fun shortensBluetoothAddresses() {
        assertEquals("connect **:**:**:**:**:03", DebugText.clean("connect 00:10:CC:4F:36:03"))
    }

    @Test
    fun leavesOrdinaryTextAlone() {
        val line = "010D -> 410D3C speed=60 status=133 at 22:35:40.220 hex=0123456789ABCDEF"
        assertEquals(line, DebugText.clean(line))
    }

    @Test
    fun leavesLongDecimalReadingsAlone() {
        val line = "left=0.39184027012764524 g=4.21014896012314896E-4 peak=0.6141004002245292"
        assertEquals(line, DebugText.clean(line))
    }

    @Test
    fun cleansSeveralInOneLine() {
        val line = DebugText.clean("1HGCM82633A004352 2T1BURHE0JC123456 AA:BB:CC:DD:EE:FF")
        assertEquals("VIN-*004352 VIN-*123456 **:**:**:**:**:FF", line)
    }
}
