package org.schabi.newpipe.player.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.player.mediaitem.StreamInfoTag
import org.schabi.newpipe.player.sabr.YoutubeSabrPlayback

class YoutubeVodHlsPlaybackTest {
    @Test
    fun youtubeVodWithHlsUrlUsesHlsAndKeepsStreamInfoTag() {
        val info = youtubeInfo(StreamType.VIDEO_STREAM, HLS_URL_WITH_TRAILING_QUERY)
        info.setHlsUrl(HLS_URL_WITH_TRAILING_QUERY)

        assertTrue(YoutubeVodHlsPlayback.shouldUseHls(info))
        assertEquals(
            HLS_URL,
            YoutubeVodHlsPlayback.normalizeHlsUrl(info.hlsUrl)
        )
        assertTrue(YoutubeVodHlsPlayback.isYoutubeHlsUrl(info.hlsUrl))

        val tag = StreamInfoTag.of(info)
        assertEquals(info, tag.maybeStreamInfo.get())
        assertEquals("qg1FpKYTYtU", tag.maybeStreamInfo.get().id)
        assertTrue(tag.maybeQuality.isEmpty)
    }

    @Test
    fun youtubeVodWithoutHlsUrlFallsBackToDirectOrSabr() {
        val missing = youtubeInfo(StreamType.VIDEO_STREAM, "")
        val blank = youtubeInfo(StreamType.VIDEO_STREAM, "   ")
        val trailingOnly = youtubeInfo(StreamType.VIDEO_STREAM, "?")

        assertFalse(YoutubeVodHlsPlayback.shouldUseHls(missing))
        assertFalse(YoutubeVodHlsPlayback.shouldUseHls(blank))
        assertFalse(YoutubeVodHlsPlayback.shouldUseHls(trailingOnly))
        assertTrue(YoutubeSabrPlayback.shouldFallbackToSabr(missing, false))
        assertFalse(YoutubeSabrPlayback.shouldFallbackToSabr(missing, true))
    }

    @Test
    fun nonYoutubeAndNonVodStreamsDoNotUseYoutubeHls() {
        val soundcloud = StreamInfo(
            ServiceList.SoundCloud.serviceId,
            "https://soundcloud.com/example/track",
            "https://soundcloud.com/example/track",
            StreamType.AUDIO_STREAM,
            "track",
            "track",
            0
        )
        soundcloud.hlsUrl = HLS_URL

        val live = youtubeInfo(StreamType.LIVE_STREAM, HLS_URL)
        val postLive = youtubeInfo(StreamType.POST_LIVE_STREAM, HLS_URL)
        val audio = youtubeInfo(StreamType.AUDIO_STREAM, HLS_URL)

        assertFalse(YoutubeVodHlsPlayback.shouldUseHls(soundcloud))
        assertFalse(YoutubeVodHlsPlayback.shouldUseHls(live))
        assertFalse(YoutubeVodHlsPlayback.shouldUseHls(postLive))
        assertFalse(YoutubeVodHlsPlayback.shouldUseHls(audio))
        assertFalse(
            YoutubeVodHlsPlayback.isYoutubeHlsUrl(
                "https://rr1---sn.googlevideo.com/videoplayback?expire=1&c=VISIONOS&itag=18"
            )
        )
    }

    @Test
    fun extractorTrailingQuestionMarkIsAcceptedOnManifestAndPlaylistUrls() {
        assertEquals(
            HLS_URL,
            YoutubeVodHlsPlayback.normalizeHlsUrl("$HLS_URL?")
        )
        assertEquals(
            HLS_URL,
            YoutubeVodHlsPlayback.normalizeHlsUrl("$HLS_URL??")
        )
        assertTrue(YoutubeVodHlsPlayback.isYoutubeHlsUrl("$HLS_URL?"))
        assertTrue(
            YoutubeVodHlsPlayback.isYoutubeHlsUrl(
                "https://manifest.googlevideo.com/api/manifest/hls_variant/expire/1/file/index.m3u8"
            )
        )
        assertEquals(
            ServiceList.YouTube.serviceId.toString() + " qg1FpKYTYtU hls",
            YoutubeVodHlsPlayback.cacheKeyOf(youtubeInfo(StreamType.VIDEO_STREAM, HLS_URL))
        )
    }

    private fun youtubeInfo(streamType: StreamType, hlsUrl: String): StreamInfo {
        val info = StreamInfo(
            ServiceList.YouTube.serviceId,
            "https://www.youtube.com/watch?v=qg1FpKYTYtU",
            "https://www.youtube.com/watch?v=qg1FpKYTYtU",
            streamType,
            "qg1FpKYTYtU",
            "video",
            0
        )
        info.hlsUrl = hlsUrl
        return info
    }

    companion object {
        private const val HLS_URL =
            "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1/file/index.m3u8"
        private const val HLS_URL_WITH_TRAILING_QUERY = "$HLS_URL?"
    }
}
