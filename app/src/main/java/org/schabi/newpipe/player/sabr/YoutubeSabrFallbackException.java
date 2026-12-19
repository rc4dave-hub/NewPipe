package org.schabi.newpipe.player.sabr;

/**
 * Records why YouTube SABR setup failed when playback later errors on the fallback stream path.
 */
public final class YoutubeSabrFallbackException extends Exception {
    public YoutubeSabrFallbackException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
