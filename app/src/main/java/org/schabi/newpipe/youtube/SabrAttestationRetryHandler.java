package org.schabi.newpipe.youtube;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.services.youtube.PoTokenResult;
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrSession;
import org.schabi.newpipe.extractor.services.youtube.sabr.exception.SabrAttestationException;
import org.schabi.newpipe.player.sabr.YoutubeSabrPoTokens;

/** Maintains the PO-token recovery budget for one SABR media acquisition. */
public final class SabrAttestationRetryHandler {
    private static final int MAX_RETRIES = 3;

    @NonNull private final String videoId;
    private int retriesRemaining = MAX_RETRIES;

    public SabrAttestationRetryHandler(@NonNull final String videoId,
                                       @Nullable final byte[] initialPoToken) {
        this.videoId = videoId;
    }

    public synchronized void prepareRetry(
            @NonNull final YoutubeSabrSession session,
            @NonNull final SabrAttestationException rejectedTokenError)
            throws SabrAttestationException {
        if (retriesRemaining == 0) {
            YoutubeSabrPoTokens.invalidate();
            throw new SabrAttestationException(
                    "SABR PO token was rejected after " + MAX_RETRIES
                            + " attestation recovery retries for video=" + videoId,
                    rejectedTokenError);
        }

        final int retryNumber = MAX_RETRIES - retriesRemaining + 1;
        retriesRemaining--;
        YoutubeSabrPoTokens.invalidate();
        session.resetProtocolState();
        try {
            final PoTokenResult minted = YoutubeSabrPoTokens.mint(videoId);
            if (minted == null) {
                throw new IllegalArgumentException("minted token is empty");
            }
            final byte[] token = YoutubeSabrPoTokens.decodePlayerToken(
                    minted.playerRequestPoToken);
            if (token.length == 0) {
                throw new IllegalArgumentException("minted token is empty");
            }
            session.setPoToken(token);
        } catch (final Exception error) {
            throw new SabrAttestationException(
                    "SABR PO token recovery failed on retry " + retryNumber + " of "
                            + MAX_RETRIES + " for video=" + videoId + ": "
                            + error.getMessage(), error);
        }
    }

    public synchronized void onMediaReceived() {
        retriesRemaining = MAX_RETRIES;
    }
}
