package org.schabi.newpipe.youtube;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrInfo;
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrSession;
import org.schabi.newpipe.extractor.services.youtube.sabr.exception.SabrAttestationException;
import org.schabi.newpipe.player.sabr.YoutubeSabrGvsBinding;
import org.schabi.newpipe.player.sabr.YoutubeSabrInfoFetcher;
import org.schabi.newpipe.player.sabr.YoutubeSabrPoTokens;

/** Maintains the PO-token recovery budget for one SABR media acquisition. */
public final class SabrAttestationRetryHandler {
    static final int MAX_RETRIES = 3;

    /** Reloads a player response and remints tokens after YouTube rejects attestation. */
    public interface RecoverySource {
        void invalidate();

        @Nullable
        YoutubeSabrInfo reload(@NonNull String videoId) throws Exception;
    }

    @NonNull private final String videoId;
    @NonNull private final RecoverySource recoverySource;
    private int retriesRemaining = MAX_RETRIES;
    private boolean lastRecoveryMintedFreshToken;

    public SabrAttestationRetryHandler(@NonNull final String videoId,
                                       @Nullable final byte[] initialPoToken) {
        this(videoId, new DefaultRecoverySource());
    }

    SabrAttestationRetryHandler(@NonNull final String videoId,
                                @NonNull final RecoverySource recoverySource) {
        this.videoId = videoId;
        this.recoverySource = recoverySource;
    }

    public synchronized void prepareRetry(
            @NonNull final YoutubeSabrSession session,
            @NonNull final SabrAttestationException rejectedTokenError)
            throws SabrAttestationException {
        if (retriesRemaining == 0) {
            recoverySource.invalidate();
            throw SabrAttestationException.withDiagnostics(
                    "SABR PO token was rejected after " + MAX_RETRIES
                            + " attestation recovery retries for video=" + videoId,
                    rejectedTokenError,
                    diagnostics(session, lastRecoveryMintedFreshToken));
        }

        final int retryNumber = MAX_RETRIES - retriesRemaining + 1;
        retriesRemaining--;
        recoverySource.invalidate();
        session.resetProtocolState();
        try {
            final YoutubeSabrInfo fresh = recoverySource.reload(videoId);
            if (fresh == null) {
                throw new IllegalArgumentException("reloaded SABR info is empty");
            }
            final byte[] token = fresh.getPoToken();
            if (token == null || token.length == 0) {
                throw new IllegalArgumentException("minted token is empty");
            }
            session.applyFreshInfo(fresh);
            session.setPoToken(token);
            lastRecoveryMintedFreshToken = true;
            session.addDiagnosticEvent("attestation_retry n=" + retryNumber
                    + " " + diagnostics(session, true));
        } catch (final Exception error) {
            throw SabrAttestationException.withDiagnostics(
                    "SABR PO token recovery failed on retry " + retryNumber + " of "
                            + MAX_RETRIES + " for video=" + videoId + ": "
                            + error.getMessage(),
                    error,
                    diagnostics(session, true));
        }
    }

    public synchronized void onMediaReceived() {
        retriesRemaining = MAX_RETRIES;
        lastRecoveryMintedFreshToken = false;
    }

    synchronized int remainingRetries() {
        return retriesRemaining;
    }

    @NonNull
    private String diagnostics(@NonNull final YoutubeSabrSession session,
                               final boolean freshMint) {
        final byte[] token = session.getRawPoToken();
        return YoutubeSabrGvsBinding.describe(
                session.getGvsBinding() == null
                        ? YoutubeSabrInfoFetcher.resolveGvsBinding()
                        : session.getGvsBinding(),
                token == null ? -1 : token.length,
                session.getVisitorData() != null && !session.getVisitorData().isEmpty(),
                freshMint,
                session.getClientVersion());
    }

    private static final class DefaultRecoverySource implements RecoverySource {
        @Override
        public void invalidate() {
            YoutubeSabrPoTokens.invalidate();
        }

        @Nullable
        @Override
        public YoutubeSabrInfo reload(@NonNull final String videoId) throws Exception {
            return YoutubeSabrInfoFetcher.fetch(videoId);
        }
    }
}
