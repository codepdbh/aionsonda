package org.aionlink.open

import android.content.Context
import org.aionlink.bluetooth.BleLinkFacts

/**
 * Per-car ClientInfo variant. If a confirmed GATT write is followed by a remote disconnect before ServerInfo,
 * try the other observed band value on the next manual attempt. Keep the choice under a local hash.
 */
object ClientInfoVariant {
    private const val PREFS = "clientinfo-variant"

    fun carKey(address: String): String = BleLinkFacts.carKey(address)

    fun band24(context: Context, key: String?): Boolean =
        key != null && context.getSharedPreferences(PREFS, 0).getBoolean("band24-$key", false)

    /** Returns the variant for the next attempt (true = 2.4 GHz only). */
    fun alternateAfterRemoteClose(context: Context, key: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, 0)
        val next = !prefs.getBoolean("band24-$key", false)
        prefs.edit().putBoolean("band24-$key", next).apply()
        return next
    }
}
