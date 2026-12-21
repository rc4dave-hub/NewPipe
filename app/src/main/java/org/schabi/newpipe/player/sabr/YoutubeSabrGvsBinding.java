package org.schabi.newpipe.player.sabr;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.services.youtube.PoTokenResult;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Selects the GVS/SABR PO token YouTube expects for the current MWEB session.
 *
 * <p>Player requests bind a PO token to the video ID. Logged-out GVS requests bind to
 * {@code visitorData} unless the {@code html5_generate_content_po_token} experiment is on, in
 * which case GVS also binds to the video ID. Sending the player token into a session-bound SABR
 * request makes YouTube return {@code StreamProtectionStatus = 3}.</p>
 */
public final class YoutubeSabrGvsBinding {
    public static final String CONTENT = "content";
    public static final String SESSION = "session";

    private static final Pattern CONTENT_FLAG = Pattern.compile(
            "html5_generate_content_po_token(?:=|%3D)(true|false)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SESSION_FLAG = Pattern.compile(
            "html5_generate_session_po_token(?:=|%3D)(true|false)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VISITOR_DATA = Pattern.compile(
            "\"(?:EOM_)?VISITOR_DATA\":\"([^\"]+)\"");
    /** Minimum BotGuard wrapper around the content-binding identifier. */
    static final int TOKEN_OVERHEAD_BYTES = 14;
    /** Integrity-token size varies by BotGuard version; keep only a generous upper bound. */
    static final int MAX_WEB_PO_TOKEN_BYTES = 2048;

    private YoutubeSabrGvsBinding() {
    }

    /**
     * Content binding wins when both experiment flags are present, matching yt-dlp and PipePipe.
     * When neither flag is present, logged-out GVS defaults to content/video ID.
     *
     * @param html MWEB homepage HTML, or {@code null}
     * @return {@link #CONTENT} or {@link #SESSION}
     */
    @NonNull
    public static String fromHtml(@Nullable final String html) {
        if (html == null || html.isEmpty()) {
            return CONTENT;
        }
        final String normalized = unescapeYtcfg(html);
        if (flagEnabled(CONTENT_FLAG, normalized)) {
            return CONTENT;
        }
        if (flagEnabled(SESSION_FLAG, normalized)) {
            return SESSION;
        }
        return CONTENT;
    }

    /**
     * Returns the token SABR must send for {@code binding}. Content binding uses the video-ID
     * player token; session binding uses the visitorData streaming token.
     *
     * @param minted  freshly minted player and streaming tokens
     * @param videoId the video whose SABR session is being attested
     * @param binding {@link #CONTENT} or {@link #SESSION}
     * @return the Base64 PO token to decode into the SABR request
     */
    @NonNull
    public static String selectGvsToken(
            @NonNull final PoTokenResult minted,
            @NonNull final String videoId,
            @NonNull final String binding) {
        if (CONTENT.equals(binding)) {
            return requireToken(minted.playerRequestPoToken,
                    "content-bound player PO token for " + videoId);
        }
        return requireToken(minted.streamingDataPoToken,
                "session-bound streaming PO token for " + videoId);
    }

    /**
     * Returns whether the minted token visitorData is the same value sent to the player.
     *
     * @param mintedVisitorData  visitorData used to mint the token
     * @param sessionVisitorData visitorData stored on the SABR session
     * @return {@code true} when both values are present and equal
     */
    public static boolean visitorDataMatches(
            @Nullable final String mintedVisitorData,
            @Nullable final String sessionVisitorData) {
        return mintedVisitorData != null && mintedVisitorData.equals(sessionVisitorData);
    }

    /**
     * Extracts the MWEB homepage visitorData, unescaping {@code %3D} padding.
     *
     * @param html MWEB homepage HTML, or {@code null}
     * @return the visitorData string, or {@code null} when the page has none
     */
    @Nullable
    public static String extractVisitorData(@Nullable final String html) {
        if (html == null || html.isEmpty()) {
            return null;
        }
        final Matcher matcher = VISITOR_DATA.matcher(html);
        String visitorData = null;
        while (matcher.find()) {
            visitorData = matcher.group(1);
        }
        if (visitorData == null || visitorData.isEmpty()) {
            return null;
        }
        return unescapeYtcfg(visitorData).replace("%3D", "=").replace("%3d", "=");
    }

    /**
     * Returns whether {@code tokenBytes} can be a WebPO minted for {@code identifier}.
     *
     * @param tokenBytes decoded PO token length
     * @param identifier video ID or visitorData used as the content binding
     * @return {@code true} when the token is long enough to wrap the identifier and is not
     *     larger than a reasonable BotGuard WebPO
     */
    public static boolean isPlausibleWebPoToken(final int tokenBytes,
                                               @Nullable final String identifier) {
        if (identifier == null || identifier.isEmpty() || tokenBytes <= 0) {
            return false;
        }
        return tokenBytes >= identifier.length() + TOKEN_OVERHEAD_BYTES
                && tokenBytes <= MAX_WEB_PO_TOKEN_BYTES;
    }

    /**
     * YouTube embeds ytcfg JSON with {@code \\u003d} / {@code \\u0026} escapes. Flag parsing
     * has to undo those before looking for {@code html5_generate_content_po_token=true}.
     *
     * @param value raw homepage HTML or a visitorData field
     * @return the same text with ytcfg unicode escapes expanded
     */
    @NonNull
    public static String unescapeYtcfg(@NonNull final String value) {
        return value.replace("\\u003d", "=")
                .replace("\\u003D", "=")
                .replace("\\u0026", "&")
                .replace("\\u002F", "/")
                .replace("\\u002f", "/");
    }

    /**
     * Non-secret attestation metadata for error reports.
     *
     * @param binding            content or session binding used for the SABR token
     * @param tokenBytes         decoded token length, or {@code -1} when absent
     * @param visitorDataMatched whether mint and session visitorData aligned
     * @param freshMint          whether a new token was minted for this attempt
     * @param clientVersion      MWEB client version sent in SABR ClientInfo
     * @return a compact diagnostic string that does not include the token itself
     */
    @NonNull
    public static String describe(
            @NonNull final String binding,
            final int tokenBytes,
            final boolean visitorDataMatched,
            final boolean freshMint,
            @Nullable final String clientVersion) {
        return "binding=" + binding
                + ", tokenBytes=" + tokenBytes
                + ", visitorDataMatched=" + visitorDataMatched
                + ", freshMint=" + freshMint
                + ", clientName=MWEB"
                + ", clientVersion=" + (clientVersion == null ? "" : clientVersion);
    }

    private static boolean flagEnabled(
            @NonNull final Pattern pattern,
            @NonNull final String html) {
        final Matcher matcher = pattern.matcher(html);
        boolean enabled = false;
        while (matcher.find()) {
            enabled = "true".equalsIgnoreCase(matcher.group(1));
        }
        return enabled;
    }

    @NonNull
    private static String requireToken(@Nullable final String token, @NonNull final String label) {
        if (token == null || token.isEmpty()) {
            throw new IllegalArgumentException("Missing " + label);
        }
        return token;
    }
}
