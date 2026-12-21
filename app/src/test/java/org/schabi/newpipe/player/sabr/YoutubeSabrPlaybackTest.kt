package org.schabi.newpipe.player.sabr

import java.io.ByteArrayInputStream
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.sabr.protocol.UmpReader
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

class YoutubeSabrPlaybackTest {
    @Test
    fun extractNParameterReadsQueryAndPathForms() {
        assertEquals(
            "abc123",
            YoutubeSabrInfoFetcher.extractNParameter(
                "https://example.googlevideo.com/videoplayback?n=abc123&itag=140"
            )
        )
        assertEquals(
            "pathN",
            YoutubeSabrInfoFetcher.extractNParameter(
                "https://example.googlevideo.com/videoplayback/n/pathN/itag/140"
            )
        )
        assertNull(YoutubeSabrInfoFetcher.extractNParameter("https://example.googlevideo.com/x"))
        assertEquals(
            "abc123",
            YoutubeSabrThrottlingParameterUtils.extractRawNParameter(
                "https://example.googlevideo.com/videoplayback?n=abc123&itag=140"
            )
        )
    }

    @Test
    fun nsigHelperCallsPlayerFunctionByName() {
        val playerJs = "JP=function(a,b,c){a=new g.qL(a,!0);a.set(\"alr\",\"yes\");c&&1;return a};"
        assertEquals(
            "JP",
            YoutubeSabrThrottlingParameterUtils.extractDeobfuscationFunctionName(playerJs)
        )
        val helper = YoutubeSabrThrottlingParameterUtils.buildHelperFunction(playerJs, "JP")
        assertTrue(helper.contains("const url = JP(\"https://www.youtube.com/\""))
        assertFalse(helper.contains("const url = JP=function"))
    }

    @Test
    fun extractClientVersionReadsInnertubeConfig() {
        assertEquals(
            "2.20261218.00.00",
            YoutubeSabrInfoFetcher.extractClientVersion(
                "ytcfg.set({\"INNERTUBE_CLIENT_VERSION\":\"2.20261218.00.00\"});"
            )
        )
        assertNull(YoutubeSabrInfoFetcher.extractClientVersion("<html></html>"))
    }

    @Test
    fun attachLastFailureKeepsSabrCauseOnFallbackError() {
        val fallback = Exception("Response code: 403")
        val attached = YoutubeSabrFailures.attachLastFailure(fallback, "missing-video")
        assertEquals(fallback, attached)
        assertEquals(0, attached.suppressed.size)

        val sabrFailure = Exception("MWEB playability status: LOGIN_REQUIRED")
        YoutubeSabrFailures.record("pdzOv-UZ3dE", sabrFailure)
        YoutubeSabrFailures.attachLastFailure(fallback, "pdzOv-UZ3dE")
        assertEquals(1, fallback.suppressed.size)
        assertEquals(sabrFailure, fallback.suppressed[0].cause)
        YoutubeSabrFailures.clear("pdzOv-UZ3dE")

        assertEquals(
            "pdzOv-UZ3dE",
            YoutubeSabrFailures.videoIdFromWatchUrl(
                "https://www.youtube.com/watch?v=pdzOv-UZ3dE"
            )
        )
    }

    @Test
    fun decodePlayerTokenAcceptsUrlSafeAndStandardBase64() {
        val raw = byteArrayOf(1, 2, 3, 4, 5, 0xfb.toByte(), 0xff.toByte())
        val urlSafe = Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        val urlSafePadded = Base64.getUrlEncoder().encodeToString(raw)
        val standard = Base64.getEncoder().encodeToString(raw)
        val youtubePadding = urlSafePadded.replace('=', '.')
        assertArrayEquals(raw, YoutubeSabrPoTokens.decodePlayerToken(urlSafe))
        assertArrayEquals(raw, YoutubeSabrPoTokens.decodePlayerToken(urlSafePadded))
        assertArrayEquals(raw, YoutubeSabrPoTokens.decodePlayerToken(standard))
        assertArrayEquals(raw, YoutubeSabrPoTokens.decodePlayerToken(youtubePadding))
    }

    @Test
    fun gvsBindingPrefersContentTokenWhenExperimentIsOn() {
        val html = "serializedExperimentFlags\":\"html5_generate_content_po_token=true" +
            "&html5_generate_session_po_token=true\""
        assertEquals(YoutubeSabrGvsBinding.CONTENT, YoutubeSabrGvsBinding.fromHtml(html))
        val escaped = "serializedExperimentFlags\":\"html5_generate_content_po_token\\u003dtrue" +
            "\\u0026html5_generate_session_po_token\\u003dtrue\""
        assertEquals(YoutubeSabrGvsBinding.CONTENT, YoutubeSabrGvsBinding.fromHtml(escaped))
        val minted = org.schabi.newpipe.extractor.services.youtube.PoTokenResult(
            "visitor-1",
            "player-token",
            "streaming-token"
        )
        assertEquals(
            "player-token",
            YoutubeSabrGvsBinding.selectGvsToken(minted, "VCc0MMd1SWw", YoutubeSabrGvsBinding.CONTENT)
        )
        assertEquals(
            "streaming-token",
            YoutubeSabrGvsBinding.selectGvsToken(minted, "VCc0MMd1SWw", YoutubeSabrGvsBinding.SESSION)
        )
    }

    @Test
    fun webPoLengthCheckAcceptsCurrentAndOlderIntegrityTokenSizes() {
        val videoId = "miXwsi2vcMQ"
        val visitorData = "C".repeat(176)
        assertTrue(YoutubeSabrGvsBinding.isPlausibleWebPoToken(89, videoId))
        assertTrue(YoutubeSabrGvsBinding.isPlausibleWebPoToken(369, videoId))
        assertTrue(YoutubeSabrGvsBinding.isPlausibleWebPoToken(534, visitorData))
        assertFalse(YoutubeSabrGvsBinding.isPlausibleWebPoToken(0, videoId))
        assertFalse(YoutubeSabrGvsBinding.isPlausibleWebPoToken(20, videoId))
        assertFalse(YoutubeSabrGvsBinding.isPlausibleWebPoToken(2049, videoId))
    }

    @Test
    fun gvsBindingDefaultsToContentVideoId() {
        assertEquals(YoutubeSabrGvsBinding.CONTENT, YoutubeSabrGvsBinding.fromHtml("<html></html>"))
        assertEquals(
            "CgtVisitor%3D%3D".let {
                YoutubeSabrGvsBinding.extractVisitorData("\"VISITOR_DATA\":\"CgtVisitor%3D%3D\"")
            },
            "CgtVisitor=="
        )
        assertTrue(YoutubeSabrGvsBinding.visitorDataMatches("abc", "abc"))
        assertFalse(YoutubeSabrGvsBinding.visitorDataMatches("abc", "xyz"))
    }

    @Test
    fun clientInfoUsesMwebNameVersionAndOs() {
        val info = org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrInfo(
            "VCc0MMd1SWw",
            "cpn",
            "2.20261218.00.00",
            "visitor-1",
            "https://example.googlevideo.com/videoplayback",
            "config",
            emptyList()
        )
        val fields = org.schabi.newpipe.extractor.services.youtube.sabr.protocol.SabrProto.readFields(
            org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrRequestHelper
                .buildClientInfoForTest(info)
        )
        val byNumber = fields.associateBy { it.number }
        assertEquals("en-US", byNumber.getValue(1).string)
        assertEquals(2, byNumber.getValue(16).varint.toInt())
        assertEquals("2.20261218.00.00", byNumber.getValue(17).string)
        assertEquals("iOS", byNumber.getValue(18).string)
        assertEquals("16.7.10", byNumber.getValue(19).string)
        assertTrue(fields.none { it.number == 21 || it.number == 22 })
    }

    @Test
    fun umpReaderParsesSinglePartEnvelope() {
        // type=20, size=3, payload=1,2,3 using UMP compact integers < 128
        val envelope = byteArrayOf(20, 3, 1, 2, 3)
        val parts = mutableListOf<Pair<Int, ByteArray>>()
        UmpReader.readStreaming(ByteArrayInputStream(envelope)) { type, payload ->
            parts.add(type to payload)
        }
        assertEquals(1, parts.size)
        assertEquals(20, parts[0].first)
        assertArrayEquals(byteArrayOf(1, 2, 3), parts[0].second)
    }

    @Test
    fun directVisionOsStreamsArePreferredOverSabr() {
        val videoId = "miXwsi2vcMQ"
        val info = youtubeVod(videoId)
        val visionOsUrl =
            "https://rr1---sn.googlevideo.com/videoplayback?expire=1&c=VISIONOS&itag=18&id=$videoId"
        val video = VideoStream.Builder()
            .setId("18")
            .setContent(visionOsUrl, true)
            .setMediaFormat(MediaFormat.MPEG_4)
            .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
            .setResolution("360p")
            .setIsVideoOnly(false)
            .build()
        val audio = AudioStream.Builder()
            .setId("140")
            .setContent(
                "https://rr1---sn.googlevideo.com/videoplayback?expire=1&c=VISIONOS&itag=140",
                true
            )
            .setMediaFormat(MediaFormat.M4A)
            .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
            .build()

        assertTrue(YoutubeSabrPlayback.isDirectPlayable(video))
        assertTrue(YoutubeSabrPlayback.isDirectPlayable(audio))
        assertFalse(YoutubeSabrPlayback.shouldFallbackToSabr(info, true))
        assertTrue(YoutubeParsingHelper.isVisionOsStreamingUrl(visionOsUrl))
        assertTrue(
            YoutubeParsingHelper.getVisionOsUserAgent(null)
                .startsWith("com.google.visionos.youtube/")
        )
    }

    @Test
    fun sabrIsFallbackOnlyWhenDirectStreamsAreUnavailable() {
        val info = youtubeVod("miXwsi2vcMQ")
        val missingUrl = VideoStream.Builder()
            .setId("18")
            .setContent("", true)
            .setMediaFormat(MediaFormat.MPEG_4)
            .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
            .setResolution("360p")
            .setIsVideoOnly(false)
            .build()
        val manifestOnly = AudioStream.Builder()
            .setId("140")
            .setContent("manifest-body", false)
            .setMediaFormat(MediaFormat.M4A)
            .setDeliveryMethod(DeliveryMethod.DASH)
            .build()

        assertFalse(YoutubeSabrPlayback.isDirectPlayable(null))
        assertFalse(YoutubeSabrPlayback.isDirectPlayable(missingUrl))
        assertFalse(YoutubeSabrPlayback.isDirectPlayable(manifestOnly))
        assertTrue(YoutubeSabrPlayback.shouldFallbackToSabr(info, false))
        assertFalse(
            YoutubeParsingHelper.isVisionOsStreamingUrl(
                "https://rr1---sn.googlevideo.com/videoplayback?expire=1&c=ANDROID&itag=18"
            )
        )

        val live = StreamInfo(
            ServiceList.YouTube.serviceId,
            "https://www.youtube.com/watch?v=miXwsi2vcMQ",
            "https://www.youtube.com/watch?v=miXwsi2vcMQ",
            StreamType.LIVE_STREAM,
            "miXwsi2vcMQ",
            "live",
            0
        )
        assertFalse(YoutubeSabrPlayback.shouldFallbackToSabr(live, false))
    }

    @Test
    fun streamingResponseLooksUpHeadersCaseInsensitively() {
        val response = StreamingResponse(
            200,
            mapOf("Content-Type" to listOf("application/vnd.yt-ump")),
            ByteArrayInputStream(byteArrayOf())
        )
        assertEquals("application/vnd.yt-ump", response.getHeader("content-type"))
        assertEquals(200, response.responseCode())
    }

    private fun youtubeVod(videoId: String): StreamInfo {
        return StreamInfo(
            ServiceList.YouTube.serviceId,
            "https://www.youtube.com/watch?v=$videoId",
            "https://www.youtube.com/watch?v=$videoId",
            StreamType.VIDEO_STREAM,
            videoId,
            "video",
            0
        )
    }
}
