package org.schabi.newpipe.player.sabr;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonBuilder;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonWriter;

import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.services.youtube.ItagItem;
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult;
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager;
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper;
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrInfo;
import org.schabi.newpipe.extractor.utils.Parser;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches an MWEB player response and builds {@link YoutubeSabrInfo} for SABR playback.
 *
 * <p>Adapted from PipePipeExtractor {@code YoutubeStreamExtractor} SABR helpers so NewPipe can
 * keep using TeamNewPipe's published extractor for metadata while playing through SABR.</p>
 */
public final class YoutubeSabrInfoFetcher {
    private static final Pattern N_QUERY = Pattern.compile("([?&])n=([^&]+)");
    private static final Pattern N_PATH = Pattern.compile("/n/([^/?#]+)");
    private static final Pattern CLIENT_VERSION = Pattern.compile(
            "\"INNERTUBE_CLIENT_VERSION\":\"([^\"]+)\"");
    @Nullable
    private static volatile String cachedMwebClientVersion;
    @Nullable
    private static volatile String cachedMwebVisitorData;
    @Nullable
    private static volatile String cachedGvsBinding;
    @Nullable
    private static volatile String lastMintedVisitorData;
    @Nullable
    private static volatile String lastGvsBinding;
    private static volatile int lastGvsTokenBytes;

    private YoutubeSabrInfoFetcher() {
    }

    @NonNull
    public static YoutubeSabrInfo fetch(@NonNull final String videoId)
            throws IOException, ExtractionException {
        return fetch(videoId, null);
    }

    @NonNull
    public static YoutubeSabrInfo fetch(
            @NonNull final String videoId,
            @Nullable final String reloadToken) throws IOException, ExtractionException {
        resolveClientVersion();
        final String sessionVisitorData = resolveVisitorData();
        PoTokenResult poTokenResult = mintPoToken(videoId, sessionVisitorData);
        final Localization localization = NewPipe.getPreferredLocalization();
        final ContentCountry contentCountry = NewPipe.getPreferredContentCountry();
        final String cpn = YoutubeParsingHelper.generateContentPlaybackNonce();
        final Integer sts = YoutubeJavaScriptPlayerManager.getSignatureTimestamp(videoId);
        if (sts == null) {
            throw new ExtractionException("Could not resolve a YouTube signature timestamp");
        }
        final String clientVersion = resolveClientVersion();

        String acceptedPoToken = poTokenResult.playerRequestPoToken;
        JsonObject playerResponse = requestMwebPlayer(localization, contentCountry, videoId, sts,
                cpn, clientVersion, poTokenResult, acceptedPoToken, reloadToken);
        String status = playabilityStatus(playerResponse);
        if (isLoginRequired(status)) {
            YoutubeSabrPoTokens.invalidate();
            poTokenResult = mintPoToken(videoId, sessionVisitorData);
            acceptedPoToken = poTokenResult.playerRequestPoToken;
            playerResponse = requestMwebPlayer(localization, contentCountry, videoId, sts, cpn,
                    clientVersion, poTokenResult, acceptedPoToken, reloadToken);
            status = playabilityStatus(playerResponse);
        }
        if (isLoginRequired(status) && poTokenResult.streamingDataPoToken != null
                && !poTokenResult.streamingDataPoToken.isEmpty()) {
            // Some sessions accept the visitor-bound session token when the content-bound
            // player token is rejected.
            acceptedPoToken = poTokenResult.streamingDataPoToken;
            playerResponse = requestMwebPlayer(localization, contentCountry, videoId, sts, cpn,
                    clientVersion, poTokenResult, acceptedPoToken, reloadToken);
            status = playabilityStatus(playerResponse);
        }
        if (status != null && !"OK".equalsIgnoreCase(status)) {
            final JsonObject playability = playerResponse.getObject("playabilityStatus");
            throw new ExtractionException("MWEB playability status: " + status + " "
                    + (playability == null ? "" : playability.getString("reason", "")));
        }

        return buildSabrInfo(videoId, cpn, playerResponse, poTokenResult, clientVersion);
    }

    @NonNull
    private static PoTokenResult mintPoToken(
            @NonNull final String videoId,
            @NonNull final String sessionVisitorData) throws ExtractionException {
        final PoTokenResult poTokenResult = YoutubeSabrPoTokens.mint(videoId, sessionVisitorData);
        if (poTokenResult == null) {
            throw new ExtractionException("Could not mint a YouTube PO token for SABR playback");
        }
        if (poTokenResult.visitorData == null || poTokenResult.visitorData.isEmpty()) {
            throw new ExtractionException("YouTube PO token mint returned no visitor data");
        }
        if (poTokenResult.playerRequestPoToken == null
                || poTokenResult.playerRequestPoToken.isEmpty()) {
            throw new ExtractionException("YouTube PO token mint returned no player token");
        }
        if (!YoutubeSabrGvsBinding.visitorDataMatches(
                poTokenResult.visitorData, sessionVisitorData)) {
            throw new ExtractionException(
                    "SABR PO token visitorData does not match the MWEB player visitorData");
        }
        lastMintedVisitorData = poTokenResult.visitorData;
        return poTokenResult;
    }

    @NonNull
    private static JsonObject requestMwebPlayer(
            @NonNull final Localization localization,
            @NonNull final ContentCountry contentCountry,
            @NonNull final String videoId,
            @NonNull final Integer sts,
            @NonNull final String cpn,
            @NonNull final String clientVersion,
            @NonNull final PoTokenResult poTokenResult,
            @NonNull final String poToken,
            @Nullable final String reloadToken) throws IOException, ExtractionException {
        final byte[] body = createMwebPlayerBody(localization, contentCountry, videoId, sts, cpn,
                clientVersion, poTokenResult.visitorData, poToken, reloadToken);
        final Map<String, List<String>> headers = new HashMap<>();
        headers.put("User-Agent", List.of(YoutubeSabrConstants.MWEB_USER_AGENT));
        headers.put("X-Goog-Api-Format-Version", List.of("2"));
        headers.put("X-YouTube-Client-Name", List.of(YoutubeSabrConstants.MWEB_CLIENT_ID));
        headers.put("X-YouTube-Client-Version", List.of(clientVersion));
        headers.put("X-Goog-Visitor-Id", List.of(poTokenResult.visitorData));
        headers.put("Referer", List.of(YoutubeSabrConstants.MWEB_ORIGIN + "/watch?v=" + videoId));

        final Response response = NewPipe.getDownloader().postWithContentTypeJson(
                YoutubeParsingHelper.YOUTUBEI_V1_URL + "player?prettyPrint=false",
                headers,
                body,
                localization);
        if (response.responseCode() != 200) {
            throw new ExtractionException("MWEB player request failed: "
                    + response.responseCode());
        }
        try {
            return com.grack.nanojson.JsonParser.object().from(response.responseBody());
        } catch (final Exception e) {
            throw new ParsingException("Could not parse MWEB player response", e);
        }
    }

    @Nullable
    private static String playabilityStatus(@NonNull final JsonObject playerResponse) {
        final JsonObject playability = playerResponse.getObject("playabilityStatus");
        return playability == null ? null : playability.getString("status");
    }

    private static boolean isLoginRequired(@Nullable final String status) {
        return status != null && "LOGIN_REQUIRED".equalsIgnoreCase(status);
    }

    @NonNull
    static YoutubeSabrInfo buildSabrInfo(
            @NonNull final String videoId,
            @NonNull final String cpn,
            @NonNull final JsonObject playerResponse,
            @NonNull final PoTokenResult poTokenResult,
            @NonNull final String clientVersion) throws ParsingException {
        final JsonObject streamingData = playerResponse.getObject("streamingData");
        if (streamingData == null) {
            throw new ParsingException("MWEB player response has no streamingData");
        }
        final String unresolvedServerAbrStreamingUrl =
                streamingData.getString("serverAbrStreamingUrl");
        if (unresolvedServerAbrStreamingUrl == null || unresolvedServerAbrStreamingUrl.isEmpty()) {
            throw new ParsingException("MWEB player response has no SABR streaming URL");
        }

        final JsonArray adaptiveFormats = streamingData.getArray("adaptiveFormats");
        final Set<String> nParameters = new LinkedHashSet<>();
        collectNParameters(adaptiveFormats, nParameters);
        final String serverAbrN = extractNParameter(unresolvedServerAbrStreamingUrl);
        if (serverAbrN != null) {
            nParameters.add(serverAbrN);
        }

        String serverAbrStreamingUrl = unresolvedServerAbrStreamingUrl;
        if (!nParameters.isEmpty()) {
            serverAbrStreamingUrl = YoutubeSabrThrottlingParameterUtils
                    .getUrlWithThrottlingParameterDeobfuscated(videoId,
                            unresolvedServerAbrStreamingUrl);
        }

        final List<YoutubeSabrInfo.Format> formats =
                parseSabrFormats(videoId, adaptiveFormats);
        final JsonObject videoDetails = playerResponse.getObject("videoDetails");
        final boolean postLive = videoDetails != null
                && !videoDetails.getBoolean("isLive", false)
                && videoDetails.getBoolean("isPostLiveDvr", false);

        final String binding = resolveGvsBinding();
        final String gvsToken = YoutubeSabrGvsBinding.selectGvsToken(
                poTokenResult, videoId, binding);
        final byte[] decodedGvsToken = YoutubeSabrPoTokens.decodePlayerToken(gvsToken);
        final String bindingIdentifier = YoutubeSabrGvsBinding.CONTENT.equals(binding)
                ? videoId : poTokenResult.visitorData;
        if (!YoutubeSabrGvsBinding.isPlausibleWebPoToken(
                decodedGvsToken.length, bindingIdentifier)) {
            throw new ParsingException("SABR PO token length " + decodedGvsToken.length
                    + " is not a WebPO for binding=" + binding);
        }
        lastGvsBinding = binding;
        lastGvsTokenBytes = decodedGvsToken.length;
        return new YoutubeSabrInfo(
                videoId,
                cpn,
                clientVersion,
                poTokenResult.visitorData,
                serverAbrStreamingUrl,
                extractVideoPlaybackUstreamerConfig(playerResponse),
                formats,
                decodedGvsToken,
                postLive,
                binding);
    }

    @NonNull
    private static byte[] createMwebPlayerBody(
            @NonNull final Localization localization,
            @NonNull final ContentCountry contentCountry,
            @NonNull final String videoId,
            @NonNull final Integer sts,
            @NonNull final String cpn,
            @NonNull final String clientVersion,
            @NonNull final String visitorData,
            @NonNull final String poToken,
            @Nullable final String reloadToken) {
        JsonBuilder<JsonObject> builder = JsonObject.builder()
                .object("context")
                    .object("client")
                        .value("utcOffsetMinutes", 0)
                        .value("timeZone", "UTC")
                        .value("hl", localization.getLocalizationCode())
                        .value("gl", contentCountry.getCountryCode())
                        .value("userAgent", YoutubeSabrConstants.MWEB_USER_AGENT)
                        .value("clientName", YoutubeSabrConstants.MWEB_CLIENT_NAME)
                        .value("clientVersion", clientVersion)
                        .value("visitorData", visitorData)
                    .end()
                .end()
                .object("playbackContext")
                    .object("contentPlaybackContext")
                        .value("html5Preference", "HTML5_PREF_WANTS")
                        .value("signatureTimestamp", sts)
                    .end();
        if (reloadToken != null && !reloadToken.isEmpty()) {
            builder = builder.object("reloadPlaybackContext")
                    .object("reloadPlaybackParams")
                        .value("token", reloadToken)
                    .end()
                .end();
        }
        return JsonWriter.string(builder
                .end()
                .object("serviceIntegrityDimensions")
                    .value("poToken", poToken)
                .end()
                .value("cpn", cpn)
                .value("videoId", videoId)
                .value("contentCheckOk", true)
                .value("racyCheckOk", true)
                .done()).getBytes(StandardCharsets.UTF_8);
    }

    @NonNull
    private static List<YoutubeSabrInfo.Format> parseSabrFormats(
            @NonNull final String videoId,
            @Nullable final JsonArray formats) throws ParsingException {
        final List<YoutubeSabrInfo.Format> result = new ArrayList<>();
        if (formats == null) {
            return result;
        }
        for (int i = 0; i < formats.size(); i++) {
            final JsonObject formatData = formats.getObject(i);
            if (formatData == null || !formatData.has("itag")) {
                continue;
            }
            final ItagItem parsedFormat;
            try {
                parsedFormat = ItagItem.getItag(formatData.getInt("itag"));
            } catch (final ParsingException ignored) {
                continue;
            }
            try {
                fillSabrItagItem(parsedFormat, formatData);
                final JsonObject audioTrack = formatData.getObject("audioTrack");
                final JsonObject initRange = formatData.getObject("initRange");
                final JsonObject indexRange = formatData.getObject("indexRange");
                final long initRangeStart = initRange == null
                        ? -1 : parseLong(initRange.get("start"));
                long initRangeEnd = initRange == null
                        ? -1 : parseLong(initRange.get("end"));
                if (indexRange != null) {
                    initRangeEnd = Math.max(initRangeEnd, parseLong(indexRange.get("end")));
                }
                result.add(YoutubeSabrInfo.Format.fromParsedFormat(
                        parsedFormat,
                        parseLong(formatData.get("lastModified")),
                        formatData.getString("xtags"),
                        formatData.getString("mimeType"),
                        audioTrack == null ? null : audioTrack.getString("id"),
                        audioTrack == null ? null : audioTrack.getString("displayName"),
                        formatData.getBoolean("isDrc", false),
                        resolveStreamingUrl(videoId, formatData),
                        initRangeStart,
                        initRangeEnd));
            } catch (final RuntimeException ignored) {
                // Skip malformed formats without discarding the complete response.
            }
        }
        return result;
    }

    private static void fillSabrItagItem(
            @NonNull final ItagItem itagItem,
            @NonNull final JsonObject formatData) {
        final String mimeType = formatData.getString("mimeType", "");
        final String codec = mimeType.contains("codecs") ? mimeType.split("\"")[1] : "";
        itagItem.setBitrate(formatData.getInt("bitrate"));
        itagItem.setWidth(formatData.getInt("width"));
        itagItem.setHeight(formatData.getInt("height"));
        if (formatData.has("initRange")) {
            final JsonObject initRange = formatData.getObject("initRange");
            itagItem.setInitStart(Integer.parseInt(initRange.getString("start", "-1")));
            itagItem.setInitEnd(Integer.parseInt(initRange.getString("end", "-1")));
        }
        if (formatData.has("indexRange")) {
            final JsonObject indexRange = formatData.getObject("indexRange");
            itagItem.setIndexStart(Integer.parseInt(indexRange.getString("start", "-1")));
            itagItem.setIndexEnd(Integer.parseInt(indexRange.getString("end", "-1")));
        }
        itagItem.setQuality(formatData.getString("quality"));
        itagItem.setCodec(codec);
        final int fps = formatData.getInt("fps", -1);
        if (fps != -1) {
            itagItem.setFps(fps);
        }
        if (itagItem.itagType == ItagItem.ItagType.AUDIO) {
            if (formatData.has("audioSampleRate")) {
                itagItem.setSampleRate(Integer.parseInt(formatData.getString("audioSampleRate")));
            }
            itagItem.setAudioChannels(formatData.getInt("audioChannels", 2));
        }
        itagItem.setContentLength(Long.parseLong(formatData.getString("contentLength",
                String.valueOf(ItagItem.CONTENT_LENGTH_UNKNOWN))));
        itagItem.setApproxDurationMs(Long.parseLong(formatData.getString("approxDurationMs",
                String.valueOf(ItagItem.APPROX_DURATION_MS_UNKNOWN))));
        final int targetDurationSec = formatData.getInt("targetDurationSec", -1);
        if (targetDurationSec > 0) {
            itagItem.setTargetDurationSec(targetDurationSec);
        }
    }

    @Nullable
    private static String resolveStreamingUrl(
            @NonNull final String videoId,
            @NonNull final JsonObject format) throws ParsingException {
        String url = format.getString("url");
        String signature = null;
        String signatureParameter = null;
        final String cipher = format.has("signatureCipher")
                ? format.getString("signatureCipher") : format.getString("cipher");
        if ((url == null || url.isEmpty()) && cipher != null && !cipher.isEmpty()) {
            try {
                final Map<String, String> values = Parser.compatParseMap(cipher);
                url = values.get("url");
                signature = values.get("s");
                signatureParameter = values.getOrDefault("sp", "signature");
            } catch (final Exception e) {
                throw new ParsingException("Could not parse SABR signature cipher", e);
            }
        }
        if (url == null || url.isEmpty()) {
            return url;
        }
        if (signature != null) {
            final String deobfuscated = YoutubeJavaScriptPlayerManager
                    .deobfuscateSignature(videoId, signature);
            url += (url.contains("?") ? "&" : "?")
                    + encode(signatureParameter == null ? "signature" : signatureParameter)
                    + '=' + encode(deobfuscated);
        }
        return YoutubeSabrThrottlingParameterUtils.getUrlWithThrottlingParameterDeobfuscated(
                videoId, url);
    }

    private static void collectNParameters(
            @Nullable final JsonArray formats,
            @NonNull final Set<String> nParameters) throws ParsingException {
        if (formats == null) {
            return;
        }
        for (int i = 0; i < formats.size(); i++) {
            final JsonObject format = formats.getObject(i);
            if (format == null) {
                continue;
            }
            final String n = extractNParameter(format.getString("url"));
            if (n != null) {
                nParameters.add(n);
            }
        }
    }

    @Nullable
    static String extractNParameter(@Nullable final String url) throws ParsingException {
        if (url == null || url.isEmpty()) {
            return null;
        }
        final Matcher queryMatcher = N_QUERY.matcher(url);
        if (queryMatcher.find()) {
            return URLDecoder.decode(queryMatcher.group(2), StandardCharsets.UTF_8);
        }
        final Matcher pathMatcher = N_PATH.matcher(url);
        return pathMatcher.find() ? pathMatcher.group(1) : null;
    }

    @Nullable
    private static String extractVideoPlaybackUstreamerConfig(
            @NonNull final JsonObject response) {
        JsonObject current = response.getObject("playerConfig");
        if (current == null) {
            return null;
        }
        current = current.getObject("mediaCommonConfig");
        if (current == null) {
            return null;
        }
        current = current.getObject("mediaUstreamerRequestConfig");
        return current == null ? null : current.getString("videoPlaybackUstreamerConfig");
    }

    @NonNull
    static String resolveClientVersion() {
        refreshMwebBootstrap();
        final String cached = cachedMwebClientVersion;
        if (cached != null && !cached.isEmpty()) {
            return cached;
        }
        return YoutubeSabrConstants.FALLBACK_CLIENT_VERSION;
    }

    @NonNull
    static String resolveVisitorData() throws ExtractionException {
        refreshMwebBootstrap();
        final String cached = cachedMwebVisitorData;
        if (cached != null && !cached.isEmpty()) {
            return cached;
        }
        throw new ExtractionException("MWEB homepage returned no visitor data");
    }

    /**
     * @return {@code content} or {@code session} GVS binding advertised by the MWEB homepage
     */
    @NonNull
    public static String resolveGvsBinding() {
        refreshMwebBootstrap();
        final String cached = cachedGvsBinding;
        return cached == null || cached.isEmpty()
                ? YoutubeSabrGvsBinding.CONTENT : cached;
    }

    @NonNull
    public static String describeLastAttestation() {
        return YoutubeSabrGvsBinding.describe(
                lastGvsBinding == null ? resolveGvsBinding() : lastGvsBinding,
                lastGvsTokenBytes,
                YoutubeSabrGvsBinding.visitorDataMatches(
                        lastMintedVisitorData, cachedMwebVisitorData),
                true,
                cachedMwebClientVersion);
    }

    private static void refreshMwebBootstrap() {
        if (cachedMwebClientVersion != null && cachedMwebVisitorData != null
                && cachedGvsBinding != null) {
            return;
        }
        try {
            final Response response = NewPipe.getDownloader().get(
                    YoutubeSabrConstants.MWEB_ORIGIN + "/",
                    Map.of("User-Agent", List.of(YoutubeSabrConstants.MWEB_USER_AGENT)));
            final String html = response.responseBody();
            final String extractedVersion = extractClientVersion(html);
            if (extractedVersion != null) {
                cachedMwebClientVersion = extractedVersion;
            }
            final String extractedVisitorData = YoutubeSabrGvsBinding.extractVisitorData(html);
            if (extractedVisitorData != null) {
                cachedMwebVisitorData = extractedVisitorData;
            }
            cachedGvsBinding = YoutubeSabrGvsBinding.fromHtml(html);
        } catch (final Exception ignored) {
            // Fall through to cached or default values.
        }
    }

    @Nullable
    static String extractClientVersion(@Nullable final String html) {
        if (html == null || html.isEmpty()) {
            return null;
        }
        final Matcher matcher = CLIENT_VERSION.matcher(html);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static long parseLong(@Nullable final Object value) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value instanceof String) {
            try {
                return Long.parseLong((String) value);
            } catch (final NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    @NonNull
    private static String encode(@NonNull final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
