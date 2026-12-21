package org.schabi.newpipe.youtube

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrInfo
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrSession
import org.schabi.newpipe.extractor.services.youtube.sabr.exception.SabrAttestationException

class SabrAttestationRetryHandlerTest {
    @Test
    fun status3RetryRemintsFreshTokenAndReloadsVisitorData() {
        val original = info("visitor-old", byteArrayOf(1, 2, 3), "session")
        val session = YoutubeSabrSession(original)
        session.setPoToken(original.poToken)
        var invalidated = 0
        var reloads = 0
        val handler = SabrAttestationRetryHandler(
            "VCc0MMd1SWw",
            object : SabrAttestationRetryHandler.RecoverySource {
                override fun invalidate() {
                    invalidated++
                }

                override fun reload(videoId: String): YoutubeSabrInfo {
                    reloads++
                    return info("visitor-new", byteArrayOf(9, 8, 7), "session")
                }
            }
        )

        handler.prepareRetry(
            session,
            SabrAttestationException("SABR attestation required: status=3")
        )

        assertEquals(1, invalidated)
        assertEquals(1, reloads)
        assertEquals("visitor-new", session.visitorData)
        assertArrayEquals(byteArrayOf(9, 8, 7), session.rawPoToken)
        assertEquals(2, handler.remainingRetries())
    }

    @Test
    fun exhaustedRetriesReportDiagnosticMetadata() {
        val session = YoutubeSabrSession(info("visitor-1", byteArrayOf(1), "content"))
        session.setPoToken(byteArrayOf(1))
        val handler = SabrAttestationRetryHandler(
            "VCc0MMd1SWw",
            object : SabrAttestationRetryHandler.RecoverySource {
                override fun invalidate() {}
                override fun reload(videoId: String): YoutubeSabrInfo {
                    return info("visitor-1", byteArrayOf(2), "content")
                }
            }
        )
        val rejected = SabrAttestationException("status=3")
        repeat(3) { handler.prepareRetry(session, rejected) }
        try {
            handler.prepareRetry(session, rejected)
            throw AssertionError("expected attestation failure")
        } catch (error: SabrAttestationException) {
            assertTrue(error.message!!.contains("tokenBytes="))
            assertTrue(error.message!!.contains("freshMint=true"))
            assertTrue(error.message!!.contains("clientName=MWEB"))
            assertTrue(error.message!!.contains("binding=content"))
        }
    }

    private fun info(visitorData: String, token: ByteArray, binding: String) = YoutubeSabrInfo(
        "VCc0MMd1SWw",
        "cpn",
        "2.20261218.00.00",
        visitorData,
        "https://example.googlevideo.com/videoplayback",
        "config",
        emptyList(),
        token,
        false,
        binding
    )
}
