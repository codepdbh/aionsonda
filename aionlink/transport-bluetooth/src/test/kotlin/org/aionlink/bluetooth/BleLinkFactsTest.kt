package org.aionlink.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleLinkFactsTest {
    @Test fun remoteCloseBeforeWriteConfirmationDoesNotTriggerBandChange() {
        assertEquals(ClientInfoFailure.WRITE_UNCONFIRMED, BleLinkFacts.clientInfoDisconnect(0x13, writeConfirmed = false))
        assertEquals(ClientInfoFailure.WRITE_UNCONFIRMED, BleLinkFacts.clientInfoDisconnect(133, writeConfirmed = false))
    }

    @Test fun onlyRemoteCloseAfterConfirmedWriteTriggersBandChange() {
        assertEquals(ClientInfoFailure.REMOTE_CLOSED_AFTER_WRITE, BleLinkFacts.clientInfoDisconnect(0x13, writeConfirmed = true))
        listOf(0, 8, 0x16, 133).forEach { status ->
            assertEquals(ClientInfoFailure.LINK_LOST_AFTER_WRITE, BleLinkFacts.clientInfoDisconnect(status, writeConfirmed = true))
        }
    }

    @Test fun bondMismatchCodes() {
        listOf(5, 6, 34, 61).forEach { assertTrue(BleLinkFacts.bondMismatch(it)) }
        listOf(0, 8, 19, 22, 133).forEach { assertFalse(BleLinkFacts.bondMismatch(it)) }
    }

    @Test fun reasonsNameTheCode() {
        assertTrue(BleLinkFacts.disconnectReason(61).contains("0x3D"))
        assertEquals("código 77", BleLinkFacts.disconnectReason(77))
    }

    @Test fun cacheThreshold() {
        assertTrue(BleLinkFacts.fromCache(8))
        assertFalse(BleLinkFacts.fromCache(120))
    }

    @Test fun deviceTypes() {
        assertTrue(BleLinkFacts.deviceType(3).startsWith("dual"))
        assertEquals("tipo desconocido", BleLinkFacts.deviceType(0))
    }

    @Test fun oemAdviceOnlyWhenInstalled() {
        assertEquals("", BleLinkFacts.oemAdvice(emptyList()))
        assertTrue(BleLinkFacts.oemAdvice(listOf("com.miui.carlink")).contains("com.miui.carlink"))
    }

    @Test fun carKeyIsStableShortAndHidesTheAddress() {
        val key = BleLinkFacts.carKey("aa:bb:cc:dd:ee:ff")
        assertEquals(key, BleLinkFacts.carKey("AA:BB:CC:DD:EE:FF"))
        assertEquals(16, key.length)
        assertFalse(key.contains("aa:bb", ignoreCase = true))
        assertTrue(key != BleLinkFacts.carKey("AA:BB:CC:DD:EE:00"))
    }
}
