package org.schabi.newpipe.player.sabr

import java.io.ByteArrayInputStream
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.services.youtube.sabr.protocol.UmpReader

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
        val raw = byteArrayOf(1, 2, 3, 4, 5)
        val urlSafe = Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        val standard = Base64.getEncoder().encodeToString(raw)
        assertArrayEquals(raw, YoutubeSabrPoTokens.decodePlayerToken(urlSafe))
        assertArrayEquals(raw, YoutubeSabrPoTokens.decodePlayerToken(standard))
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
    fun streamingResponseLooksUpHeadersCaseInsensitively() {
        val response = StreamingResponse(
            200,
            mapOf("Content-Type" to listOf("application/vnd.yt-ump")),
            ByteArrayInputStream(byteArrayOf())
        )
        assertEquals("application/vnd.yt-ump", response.getHeader("content-type"))
        assertEquals(200, response.responseCode())
    }
}
