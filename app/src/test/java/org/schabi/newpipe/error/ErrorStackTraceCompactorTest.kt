package org.schabi.newpipe.error

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorStackTraceCompactorTest {
    @Test
    fun `identical traces are grouped with a repeat count`() {
        val compacted = ErrorStackTraceCompactor.compact(
            arrayOf("same-trace", "same-trace", "same-trace", "other-trace")
        )

        assertEquals(2, compacted.size)
        assertTrue(compacted[0].startsWith("same-trace"))
        assertTrue(compacted[0].contains("(repeated 3 times)"))
        assertEquals("other-trace", compacted[1])
    }

    @Test
    fun `unique traces keep first-seen order`() {
        val compacted = ErrorStackTraceCompactor.compact(arrayOf("first", "second", "first"))

        assertEquals(2, compacted.size)
        assertTrue(compacted[0].startsWith("first"))
        assertEquals("second", compacted[1])
    }

    @Test
    fun `oversized traces are truncated`() {
        val huge = "x".repeat(ErrorStackTraceCompactor.MAX_TRACE_CHARS + 50)
        val compacted = ErrorStackTraceCompactor.compact(arrayOf(huge))

        assertEquals(1, compacted.size)
        assertTrue(compacted[0].length < huge.length)
        assertTrue(compacted[0].endsWith("...[truncated]"))
    }

    @Test
    fun `hard cap omits later traces and notes the omission`() {
        val traces = Array(ErrorStackTraceCompactor.MAX_STORED_TRACES + 10) { index ->
            "unique-trace-$index"
        }

        val compacted = ErrorStackTraceCompactor.compact(traces)

        assertEquals(ErrorStackTraceCompactor.MAX_STORED_TRACES + 1, compacted.size)
        assertTrue(compacted.last().contains("additional exceptions omitted"))
        assertTrue(compacted.last().contains("${traces.size} total"))
        assertTrue(
            compacted.dropLast(1).sumOf { it.length } <= ErrorStackTraceCompactor.MAX_TOTAL_CHARS
        )
    }

    @Test
    fun `total character cap omits remaining grouped traces`() {
        val traces = Array(20) { index ->
            "trace-$index-" + "y".repeat(ErrorStackTraceCompactor.MAX_TRACE_CHARS)
        }

        val compacted = ErrorStackTraceCompactor.compact(traces)
        val storedChars = compacted.dropLast(1).sumOf { it.length }

        assertTrue(storedChars <= ErrorStackTraceCompactor.MAX_TOTAL_CHARS)
        assertTrue(compacted.last().contains("additional exceptions omitted"))
    }
}
