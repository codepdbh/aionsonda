package org.aionlink.open

import android.content.Context
import org.aionlink.bluetooth.BleLinkFacts

/**
 * Per-car ClientInfo variant. A car that hangs up right after receiving ClientInfo (seen on an AION UT) gets the next
 * attempt with band=0 ("2.4 GHz only"), a value of the observed field, never an invented field or identity. Another
 * rejection switches back. Cars that accept ClientInfo (the i60) are never touched. Stored under a hash of the car's
 * Bluetooth address, only on this phone and never exported.
 */
object ClientInfoVariant {
    private const val PREFS = "clientinfo-variant"

    fun carKey(address: String): String = BleLinkFacts.carKey(address)

    fun band24(context: Context, key: String?): Boolean =
        key != null && context.getSharedPreferences(PREFS, 0).getBoolean("band24-$key", false)

    /** Records a rejection and returns the variant for the next attempt (true = 2.4 GHz only). */
    fun rejected(context: Context, key: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, 0)
        val next = !prefs.getBoolean("band24-$key", false)
        prefs.edit().putBoolean("band24-$key", next).apply()
        return next
    }
}
