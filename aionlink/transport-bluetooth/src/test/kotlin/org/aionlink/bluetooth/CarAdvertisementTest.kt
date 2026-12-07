package org.aionlink.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarAdvertisementTest {
    private fun data(size: Int) = ByteArray(size).also { it[0] = 1; it[1] = 2; it[15] = (-70).toByte() }

    @Test fun openAdvertisement() {
        val ad = CarAdvertisement.parse(data(16))!!
        assertEquals("1.2", ad.protocol)
        assertEquals(-70, ad.rssiThreshold)
        assertFalse(ad.directed)
    }

    @Test fun directedAdvertisementHasTwoMoreBytes() {
        assertTrue(CarAdvertisement.parse(data(18))!!.directed)
    }

    @Test fun otherSizesAreIgnored() {
        assertNull(CarAdvertisement.parse(null))
        assertNull(CarAdvertisement.parse(ByteArray(17)))
    }
}
