package org.schabi.newpipe.player.sabr;

import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.services.youtube.PoTokenResult;
import org.schabi.newpipe.util.potoken.PoTokenProviderImpl;

import java.util.Base64;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Adapts NewPipe's existing WEB poToken generator for MWEB/SABR playback.
 *
 * <p>{@link PoTokenProviderImpl#getWebClientPoToken(String)} blocks while a WebView mints the
 * token on the main thread. Calling it from the main thread deadlocks, so minting is hopped onto
 * a background executor when needed.</p>
 */
public final class YoutubeSabrPoTokens {
    private static final ExecutorService MINT_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        final Thread thread = new Thread(r, "YoutubeSabrPoToken");
        thread.setDaemon(true);
        return thread;
    });

    private YoutubeSabrPoTokens() {
    }

    @Nullable
    public static PoTokenResult mint(@NonNull final String videoId) {
        if (Looper.getMainLooper().isCurrentThread()) {
            final Future<PoTokenResult> future = MINT_EXECUTOR.submit(
                    () -> PoTokenProviderImpl.INSTANCE.getWebClientPoToken(videoId));
            try {
                return future.get();
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while minting a YouTube PO token", e);
            } catch (final ExecutionException e) {
                final Throwable cause = e.getCause() == null ? e : e.getCause();
                if (cause instanceof RuntimeException) {
                    throw (RuntimeException) cause;
                }
                throw new IllegalStateException("Could not mint a YouTube PO token", cause);
            }
        }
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
