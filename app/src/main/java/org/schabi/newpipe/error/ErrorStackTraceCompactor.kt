/*
 * SPDX-FileCopyrightText: 2026 NewPipe contributors <https://newpipe.net>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.error

/**
 * Groups repetitive stack traces and enforces a hard cap on how much text is kept in an error
 * report. Feed refreshes can collect thousands of nearly identical extractor failures; storing
 * every full trace is what previously made [ErrorInfo] too large to send through Binder.
 */
object ErrorStackTraceCompactor {
    const val MAX_STORED_TRACES = 25
    const val MAX_TRACE_CHARS = 16_000
    const val MAX_TOTAL_CHARS = 200_000

    /**
     * Deduplicates [stackTraces], preserving first-seen order, annotates repeats with a count,
     * truncates oversized traces, and appends a note when later exceptions are omitted.
     */
    @JvmStatic
    fun compact(stackTraces: Array<String>): Array<String> {
        if (stackTraces.isEmpty()) {
            return stackTraces
        }

        val grouped = LinkedHashMap<String, Int>()
        for (trace in stackTraces) {
            val clipped = clipTrace(trace)
            grouped[clipped] = (grouped[clipped] ?: 0) + 1
        }

        val compacted = ArrayList<String>(minOf(grouped.size, MAX_STORED_TRACES) + 1)
        var storedChars = 0
        var omitted = 0

        for ((trace, count) in grouped) {
            val rendered = if (count > 1) {
                "$trace\n\n(repeated $count times)"
            } else {
                trace
            }

            if (compacted.size >= MAX_STORED_TRACES ||
                storedChars + rendered.length > MAX_TOTAL_CHARS
            ) {
                omitted += count
                continue
            }

            compacted.add(rendered)
            storedChars += rendered.length
        }

        if (omitted > 0) {
            compacted.add(
                "$omitted additional exceptions omitted (${stackTraces.size} total)."
            )
        }

        return compacted.toTypedArray()
    }

    private fun clipTrace(trace: String): String {
        if (trace.length <= MAX_TRACE_CHARS) {
            return trace
        }
        return trace.take(MAX_TRACE_CHARS) + "\n...[truncated]"
    }
}
