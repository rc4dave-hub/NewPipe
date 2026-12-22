package org.schabi.newpipe.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.database.subscription.SubscriptionEntity
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.local.feed.service.FeedLoadService
import org.schabi.newpipe.local.feed.service.FeedUpdateInfo

class ExtractorItemErrorsTest {
    @Test
    fun missingShortViewCountDoesNotBecomeAFeedErrorOrOutdatedChannel() {
        val shortError = ParsingException(ExtractorItemErrors.SHORT_VIEW_COUNT_MESSAGE)
        val update = feedUpdate(listOf(shortError))

        assertTrue(ExtractorItemErrors.isBenignShortViewCountError(shortError))
        assertTrue(update.errors.isEmpty())
        assertFalse(shouldMarkChannelOutdated(update.errors))
        assertTrue(feedRequestExceptions(update).isEmpty())
    }

    @Test
    fun realParsingAndFeedErrorsStillSurface() {
        val realParseError = ParsingException("Could not get channel tab")
        val ioError = IllegalStateException("network failed")
        val shortError = ParsingException(ExtractorItemErrors.SHORT_VIEW_COUNT_MESSAGE)
        val update = feedUpdate(listOf(shortError, realParseError, ioError))

        assertFalse(ExtractorItemErrors.isBenignShortViewCountError(realParseError))
        assertEquals(listOf(realParseError, ioError), update.errors)
        assertTrue(shouldMarkChannelOutdated(update.errors))

        val reported = feedRequestExceptions(update)
        assertEquals(2, reported.size)
        assertEquals(realParseError, reported[0].cause)
        assertEquals(ioError, reported[1].cause)
    }

    @Test
    fun wrappedShortViewCountErrorIsStillTreatedAsBenign() {
        val wrapped = RuntimeException(
            "item parse",
            ParsingException(ExtractorItemErrors.SHORT_VIEW_COUNT_MESSAGE)
        )
        assertTrue(ExtractorItemErrors.isBenignShortViewCountError(wrapped))
        assertTrue(ExtractorItemErrors.reportable(listOf(wrapped)).isEmpty())
    }

    private fun feedUpdate(errors: List<Throwable>): FeedUpdateInfo {
        val subscription = SubscriptionEntity(
            uid = 7,
            serviceId = 0,
            url = "https://www.youtube.com/channel/UCgdTVe88YVSrOZ9qKumhULQ",
            name = "channel"
        )
        val info = ChannelInfo(
            0,
            "https://www.youtube.com/channel/UCgdTVe88YVSrOZ9qKumhULQ",
            "https://www.youtube.com/channel/UCgdTVe88YVSrOZ9qKumhULQ",
            "channel",
            "channel"
        )
        return FeedUpdateInfo(subscription, info, emptyList(), errors)
    }

    private fun shouldMarkChannelOutdated(errors: List<Throwable>): Boolean {
        return ExtractorItemErrors.reportable(errors).isNotEmpty()
    }

    private fun feedRequestExceptions(update: FeedUpdateInfo): List<FeedLoadService.RequestException> {
        return ExtractorItemErrors.reportable(update.errors).map {
            FeedLoadService.RequestException(
                update.uid,
                "${update.serviceId}:${update.url}",
                it
            )
        }
    }
}
