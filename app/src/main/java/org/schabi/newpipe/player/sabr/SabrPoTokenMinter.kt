package org.schabi.newpipe.player.sabr

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.schabi.newpipe.App
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult
import org.schabi.newpipe.util.potoken.PoTokenGenerator
import org.schabi.newpipe.util.potoken.PoTokenWebView

/**
 * Mints MWEB/SABR PO tokens in a WebView whose origin is {@code m.youtube.com}.
 *
 * <p>The WEB extractor generator stays on {@code www.youtube.com}. SABR needs the mobile origin
 * and a streaming token bound to the same {@code visitorData} that the MWEB player request
 * sends.</p>
 */
object SabrPoTokenMinter {
    private const val TAG = "SabrPoTokenMinter"
    private val lock = Any()
    private var generator: PoTokenGenerator? = null
    private var visitorData: String? = null
    private var streamingPot: String? = null

    fun mint(videoId: String, sessionVisitorData: String): PoTokenResult {
        val (activeGenerator, activeVisitorData, activeStreamingPot) = synchronized(lock) {
            val shouldRecreate = generator == null ||
                generator!!.isExpired() ||
                visitorData != sessionVisitorData
            if (shouldRecreate) {
                generator?.let { Handler(Looper.getMainLooper()).post { it.close() } }
                generator = PoTokenWebView
                    .newPoTokenGenerator(App.instance, PoTokenWebView.MWEB_ORIGIN)
                    .blockingGet()
                visitorData = sessionVisitorData
                streamingPot = generator!!.generatePoToken(sessionVisitorData).blockingGet()
            }
            Triple(generator!!, visitorData!!, streamingPot!!)
        }

        val playerPot = activeGenerator.generatePoToken(videoId).blockingGet()
        Log.d(
            TAG,
            "minted SABR tokens videoId=$videoId visitorDataLen=${activeVisitorData.length} " +
                "playerLen=${playerPot.length} streamingLen=${activeStreamingPot.length}"
        )
        return PoTokenResult(activeVisitorData, playerPot, activeStreamingPot)
    }

    fun invalidate() {
        synchronized(lock) {
            generator?.let { Handler(Looper.getMainLooper()).post { it.close() } }
            generator = null
            visitorData = null
            streamingPot = null
        }
    }
}
