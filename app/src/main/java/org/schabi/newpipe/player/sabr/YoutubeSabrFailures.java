package org.schabi.newpipe.player.sabr;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers the last SABR setup failure for a video so a later fallback playback error can
 * include why SABR was not used.
 */
public final class YoutubeSabrFailures {
    private static final ConcurrentHashMap<String, Exception> LAST_FAILURES =
            new ConcurrentHashMap<>();

    private YoutubeSabrFailures() {
    }

    public static void record(@NonNull final String videoId, @NonNull final Exception failure) {
        LAST_FAILURES.put(videoId, failure);
    }

    public static void clear(@NonNull final String videoId) {
        LAST_FAILURES.remove(videoId);
    }

    @Nullable
    public static Exception lastFailure(@Nullable final String videoId) {
        return videoId == null ? null : LAST_FAILURES.get(videoId);
    }

    @NonNull
    public static <T extends Throwable> T attachLastFailure(
            @NonNull final T error,
            @Nullable final String videoId) {
        final Exception sabrFailure = lastFailure(videoId);
        if (sabrFailure == null) {
            return error;
        }
        for (final Throwable suppressed : error.getSuppressed()) {
            if (suppressed == sabrFailure) {
                return error;
            }
        }
        error.addSuppressed(new YoutubeSabrFallbackException(
                "SABR setup failed for " + videoId + " and playback fell back to direct streams: "
                        + sabrFailure.getMessage(),
                sabrFailure));
        return error;
    }

    @Nullable
    public static String videoIdFromWatchUrl(@Nullable final String url) {
        if (url == null) {
            return null;
        }
        final int marker = url.indexOf("v=");
        if (marker < 0 || marker + 2 >= url.length()) {
            return null;
        }
        final int start = marker + 2;
        int end = start;
        while (end < url.length()) {
            final char c = url.charAt(end);
            if (c == '&' || c == '#' || c == '?') {
                break;
            }
            end++;
        }
        return end > start ? url.substring(start, end) : null;
    }
}
