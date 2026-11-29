package org.aionlink.bluetooth

import org.junit.Assert.*
import org.junit.Test

/** Synthetic GATT layouts; not vehicle captures. */
class GattLayoutTest {
    private val union = "2abcc850-9935-4f8a-ba84-123456789100"

    @Test fun `i60-like layout lists the UnionShare characteristics with their properties`() {
        val text = GattLayout.summary(listOf(
            "00001800-0000-1000-8000-00805f9b34fb" to emptyList(),
            union to listOf("2abcc850-9935-4f8a-ba84-123456789101" to 0x08, "2abcc850-9935-4f8a-ba84-123456789102" to 0x12)))
        assertEquals("servicio UnionShare=sí; servicios=2 [0x1800,…100]; características=…101=WRITE, …102=READ|NOTIFY", text)
    }

    @Test fun `characteristics in another service and indicate or write-without-response are visible`() {
        val text = GattLayout.summary(listOf(
            "0000fcfb-0000-1000-8000-00805f9b34fb" to listOf(
                "2abcc850-9935-4f8a-ba84-123456789101" to 0x04, "2abcc850-9935-4f8a-ba84-123456789102" to 0x20)))
        assertEquals("servicio UnionShare=no; servicios=1 [0xfcfb]; características=…101@0xfcfb=WRITE_NR, …102@0xfcfb=INDICATE", text)
    }

    @Test fun `no UnionShare characteristics at all`() {
        assertEquals("servicio UnionShare=no; servicios=0 []; características=ninguna", GattLayout.summary(emptyList()))
        assertEquals("ninguna", GattLayout.properties(0x01))
    }
}
