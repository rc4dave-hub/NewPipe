package org.schabi.newpipe.player.sabr;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.services.youtube.PoTokenResult;
import org.schabi.newpipe.util.potoken.PoTokenProviderImpl;

import java.util.Base64;

/**
 * Adapts NewPipe's existing WEB poToken generator for MWEB/SABR playback.
 */
public final class YoutubeSabrPoTokens {
    private YoutubeSabrPoTokens() {
    }

    @Nullable
    public static PoTokenResult mint(@NonNull final String videoId) {
        return PoTokenProviderImpl.INSTANCE.getWebClientPoToken(videoId);
    }

    public static void invalidate() {
        PoTokenProviderImpl.INSTANCE.invalidate();
    }

    @NonNull
    public static byte[] decodePlayerToken(@NonNull final String playerRequestPoToken) {
        try {
            return Base64.getUrlDecoder().decode(playerRequestPoToken);
        } catch (final IllegalArgumentException ignored) {
            return Base64.getDecoder().decode(playerRequestPoToken);
        }
    }
}
