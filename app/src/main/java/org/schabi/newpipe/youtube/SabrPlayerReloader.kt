package org.schabi.newpipe.youtube

import android.util.Log
import org.schabi.newpipe.extractor.services.youtube.sabr.SabrInfoReloader
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrInfo
import org.schabi.newpipe.player.sabr.YoutubeSabrInfoFetcher

/**
 * Fetches a fresh [YoutubeSabrInfo] when YouTube asks the player to reload.
 */
object SabrPlayerReloader : SabrInfoReloader {
    override fun reload(videoId: String, reloadToken: String): YoutubeSabrInfo? = try {
        YoutubeSabrInfoFetcher.fetch(videoId, reloadToken)
    } catch (error: Exception) {
        Log.w("SabrPlayerReloader", "SABR player reload failed for $videoId", error)
        null
    }
}
