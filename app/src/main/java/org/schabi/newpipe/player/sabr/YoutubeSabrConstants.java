package org.schabi.newpipe.player.sabr;

/**
 * Constants used by the vendored PipePipe SABR client.
 *
 * <p>Adapted from PipePipeExtractor {@code YoutubeParsingHelper.MWEB_USER_AGENT}.</p>
 */
public final class YoutubeSabrConstants {
    public static final String MWEB_USER_AGENT =
            "Mozilla/5.0 (iPad; CPU OS 16_7_10 like Mac OS X) AppleWebKit/605.1.15 "
                    + "(KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1,gzip(gfe)";
    public static final String MWEB_CLIENT_NAME = "MWEB";
    public static final String MWEB_CLIENT_ID = "2";
    public static final String MWEB_ORIGIN = "https://m.youtube.com";
    public static final String FALLBACK_CLIENT_VERSION = "2.20261218.00.00";

    private YoutubeSabrConstants() {
    }
}
