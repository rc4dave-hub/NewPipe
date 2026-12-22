package org.schabi.newpipe.util

import org.schabi.newpipe.extractor.exceptions.ParsingException

/**
 * Filters item-level extractor errors that do not make a list or feed unusable.
 *
 * YouTube Shorts lockups sometimes omit a view count. The extractor still returns the Short,
 * with view count left at the unknown default of -1, and records
 * ParsingException("Could not get short view count"). That missing count is not a
 * failed channel or feed load.
 */
object ExtractorItemErrors {
    const val SHORT_VIEW_COUNT_MESSAGE = "Could not get short view count"

    /**
     * Returns whether [error] is the non-fatal missing Shorts view-count parse failure.
     */
    @JvmStatic
    fun isBenignShortViewCountError(error: Throwable?): Boolean {
        var current = error
        while (current != null) {
            if (current is ParsingException && current.message == SHORT_VIEW_COUNT_MESSAGE) {
                return true
            }
            current = current.cause
        }
        return false
    }

    /**
     * Drops benign Shorts view-count errors and keeps every other extractor error.
     */
    @JvmStatic
    fun reportable(errors: Collection<Throwable>): List<Throwable> {
        return errors.filterNot(::isBenignShortViewCountError)
    }
}
