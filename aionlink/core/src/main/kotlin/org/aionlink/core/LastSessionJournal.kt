package org.aionlink.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executor

/** One bounded, anonymized attempt. Disk writes are serialized and coalesced off the caller thread. */
class LastSessionJournal(private val file: File, private val writer: Executor) {
    private val entries = ArrayDeque<String>()
    private var dropped = 0
    private var header: String? = null
    private var accepting = false
    private var revision = 0L
    private var scheduled = false

    @Synchronized fun begin(description: String) {
        header = description.take(MAX_LINE)
        entries.clear()
        dropped = 0
        accepting = true
        changed()
    }

    @Synchronized fun record(line: String) {
        if (!accepting) return
        if (entries.size == MAX_EVENTS) {
            entries.removeFirst()
            dropped++
        }
        entries.addLast(line.take(MAX_LINE))
        changed()
    }

    @Synchronized fun finish() { accepting = false }

    /** Current attempt if started, otherwise the last checkpoint from an earlier process. */
    @Synchronized fun previousAttempt(): String? {
        if (header != null) return null
        return try {
            if (file.length() in 1..MAX_BYTES) file.readText() else null
        } catch (_: IOException) { null }
    }

    @Synchronized fun currentAttempt(): String? = header?.let { description ->
        buildString {
            appendLine(description)
            if (dropped > 0) appendLine("Earlier events omitted / Eventos anteriores omitidos: $dropped")
            entries.forEach { appendLine(it) }
        }
    }

    private fun changed() {
        revision++
        if (!scheduled) {
            scheduled = true
            writer.execute(::writePending)
        }
    }

    private fun writePending() {
        while (true) {
            val (version, snapshot) = synchronized(this) { revision to checkNotNull(currentAttempt()) }
            val temp = File(file.parentFile, "${file.name}.tmp")
            try {
                temp.outputStream().use { output ->
                    output.write(snapshot.toByteArray(Charsets.UTF_8))
                    output.fd.sync()
                }
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: IOException) {
                // The previous checkpoint stays readable. Retry on the next event.
            }
            synchronized(this) {
                if (version == revision) {
                    scheduled = false
                    return
                }
            }
        }
    }

    private companion object {
        const val MAX_EVENTS = 500
        const val MAX_LINE = 1024
        const val MAX_BYTES = 2_100_000L
    }
}
