package org.schabi.newpipe.player.sabr;

import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.services.youtube.PoTokenResult;

import java.util.Base64;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Mints and decodes MWEB/SABR PO tokens.
 *
 * <p>{@link SabrPoTokenMinter#mint(String, String)} blocks while a WebView mints the token on the
 * main thread. Calling it from the main thread deadlocks, so minting is hopped onto a background
 * executor when needed.</p>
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
        return mint(videoId, null);
    }

    @Nullable
    public static PoTokenResult mint(
            @NonNull final String videoId,
            @Nullable final String sessionVisitorData) {
        if (sessionVisitorData == null || sessionVisitorData.isEmpty()) {
            throw new IllegalArgumentException("SABR PO token mint requires visitorData");
        }
        if (Looper.getMainLooper().isCurrentThread()) {
            final Future<PoTokenResult> future = MINT_EXECUTOR.submit(
                    () -> SabrPoTokenMinter.INSTANCE.mint(videoId, sessionVisitorData));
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
        return SabrPoTokenMinter.INSTANCE.mint(videoId, sessionVisitorData);
    }

    public static void invalidate() {
        SabrPoTokenMinter.INSTANCE.invalidate();
    }

    /**
     * Decodes a YouTube PO token that may be URL-safe Base64, standard Base64, padded or
     * unpadded, and may use {@code .} as a padding character.
     *
     * @param playerRequestPoToken the Base64 PO token string
     * @return the decoded token bytes written into the SABR protobuf
     */
    @NonNull
    public static byte[] decodePlayerToken(@NonNull final String playerRequestPoToken) {
        final String normalized = padBase64(playerRequestPoToken
                .replace('-', '+')
                .replace('_', '/')
                .replace('.', '='));
        return Base64.getDecoder().decode(normalized);
    }

    @NonNull
    static String padBase64(@NonNull final String value) {
        final int padding = (4 - value.length() % 4) % 4;
        if (padding == 0) {
            return value;
        }
        final StringBuilder builder = new StringBuilder(value);
        for (int i = 0; i < padding; i++) {
            builder.append('=');
        }
        return builder.toString();
    }
}
