package org.aionlink.core

import java.util.concurrent.Executor
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LastSessionJournalTest {
    @Test fun `restart and passive events keep the last real attempt until another one starts`() {
        val dir = createTempDirectory().toFile()
        val pending = ArrayDeque<Runnable>()
        val executor = Executor { pending.addLast(it) }
        val file = dir.resolve("attempt.txt")
        try {
            val first = LastSessionJournal(file, executor)
            first.begin("First search")
            first.record("BLE failed")
            first.finish()
            first.record("Export opened")
            pending.removeFirst().run()

            val reopened = LastSessionJournal(file, executor)
            reopened.record("Idle on startup")
            val last = checkNotNull(reopened.previousAttempt())
            assertTrue("BLE failed" in last)
            assertFalse("Export opened" in last || "Idle on startup" in last)

            reopened.begin("Second search")
            repeat(503) { reopened.record("event $it;") }
            assertNull(reopened.previousAttempt())
            pending.removeFirst().run()
            val latest = checkNotNull(LastSessionJournal(file, executor).previousAttempt())
            assertTrue("Second search" in latest)
            assertTrue("omitidos: 3" in latest)
            assertTrue("event 502;" in latest)
            assertFalse("BLE failed" in latest || "event 0;" in latest)
        } finally { dir.deleteRecursively() }
    }
}
