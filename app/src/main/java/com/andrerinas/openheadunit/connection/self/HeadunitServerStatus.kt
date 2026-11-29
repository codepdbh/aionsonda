package com.andrerinas.openheadunit.connection.self

import android.os.SystemClock

/**
 * What the last Self Mode attempt learned about Android Auto's head unit server (127.0.0.1:5277). The server is a
 * developer option that Android Auto turns off after a phone reboot or an update, and nothing else reveals it:
 * this is recorded where the launcher connects, so a status screen can say so instead of showing a black display.
 */
object HeadunitServerStatus {
    /** elapsedRealtime of the last refused connection, 0 if none since this process started. */
    @Volatile var refusedAt = 0L
        private set
    /** elapsedRealtime of the last successful connection, 0 if none since this process started. */
    @Volatile var reachedAt = 0L
        private set

    /** True when the last failure was a server that accepted and then stayed silent (stuck, needs stop + start). */
    @Volatile var stuck = false
        private set

    fun refused() { refusedAt = SystemClock.elapsedRealtime(); stuck = false }
    fun reached() { reachedAt = SystemClock.elapsedRealtime() }
    /** Accepted the connection, then never answered the version request: Android Auto's server is stuck. */
    fun silent() { refusedAt = SystemClock.elapsedRealtime(); stuck = true }

    /** True when the most recent attempt found the server off. */
    val off: Boolean get() = refusedAt > reachedAt
}
