package org.schabi.newpipe.player.sabr;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.utils.JavaScript;
import org.schabi.newpipe.extractor.utils.Parser;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deobfuscates YouTube throttling {@code n} parameters on SABR streaming URLs.
 *
 * <p>The published NewPipeExtractor helper currently interpolates the extracted player
 * function body into {@code deobfuscate_n_param} instead of the function name. Rhino then
 * evaluates {@code url.set("n", n)} against that function object and throws
 * {@code TypeError: Cannot find function set in object function(a,b,c)}. This class calls
 * the player function by name, matching the helper used by yt-dlp/ejs.</p>
 *
 * <p>SABR and googlevideo endpoints require a transformed {@code n} value. Continuing with
 * the original scrambled parameter is not a usable fallback.</p>
 */
final class YoutubeSabrThrottlingParameterUtils {
    static final String DEOBFUSCATION_FUNCTION_NAME = "deobfuscate_n_param";

    private static final Pattern N_QUERY = Pattern.compile("([?&])n=([^&]+)");
    private static final Pattern N_PATH = Pattern.compile("/n/([^/?#]+)");
    private static final Pattern FUNCTION_NAME = Pattern.compile(
            "(\\w*)=function\\(.*\\)\\{.*set\\(\\\"alr\\\",\\\"yes\\\"\\);\\w&&");
    private static final Pattern IFRAME_PLAYER_HASH = Pattern.compile(
            "player\\\\/([a-z0-9]{8})\\\\/");
    private static final Pattern EMBED_PLAYER_URL = Pattern.compile(
            "\"jsUrl\":\"(/s/player/[A-Za-z0-9]+/player_ias\\.vflset/[A-Za-z_-]+/base\\.js)\"");
    private static final String BASE_JS_PLAYER_URL_FORMAT =
            "https://www.youtube.com/s/player/%s/player_ias.vflset/en_GB/base.js";

    private static final Map<String, String> CACHED_THROTTLING_PARAMETERS = new HashMap<>();
    @Nullable
    private static String cachedJavaScriptPlayerCode;
    @Nullable
    private static String cachedThrottlingDeobfuscationFunction;

    private YoutubeSabrThrottlingParameterUtils() {
    }

    @NonNull
    static String getUrlWithThrottlingParameterDeobfuscated(
            @NonNull final String videoId,
            @NonNull final String streamingUrl) throws ParsingException {
        final String obfuscated = extractRawNParameter(streamingUrl);
        if (obfuscated == null) {
            return streamingUrl;
        }

        synchronized (YoutubeSabrThrottlingParameterUtils.class) {
            final String cached = CACHED_THROTTLING_PARAMETERS.get(obfuscated);
            if (cached != null) {
                return streamingUrl.replace(obfuscated, cached);
            }

            final String helper = getThrottlingDeobfuscationFunction(videoId);
            try {
                final String deobfuscated = JavaScript.run(
                        helper, DEOBFUSCATION_FUNCTION_NAME, obfuscated);
                if (deobfuscated == null || deobfuscated.isEmpty()) {
                    throw new ParsingException("Extracted n-parameter is empty");
                }
                CACHED_THROTTLING_PARAMETERS.put(obfuscated, deobfuscated);
                return streamingUrl.replace(obfuscated, deobfuscated);
            } catch (final ParsingException e) {
                throw e;
            } catch (final Exception e) {
                throw new ParsingException(
                        "Could not run throttling parameter deobfuscation JavaScript function",
                        e);
            }
        }
    }

    @Nullable
    static String extractRawNParameter(@Nullable final String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        final Matcher queryMatcher = N_QUERY.matcher(url);
        if (queryMatcher.find()) {
            return queryMatcher.group(2);
        }
        final Matcher pathMatcher = N_PATH.matcher(url);
        return pathMatcher.find() ? pathMatcher.group(1) : null;
    }

    @NonNull
    static String extractDeobfuscationFunctionName(@NonNull final String javaScriptPlayerCode)
            throws ParsingException {
        try {
            return Parser.matchGroup1(FUNCTION_NAME, javaScriptPlayerCode);
        } catch (final Parser.RegexException e) {
            throw new ParsingException(
                    "Could not find throttling parameter deobfuscation function name", e);
        }
    }

    @NonNull
    static String buildHelperFunction(
            @NonNull final String javaScriptPlayerCode,
            @NonNull final String deobfuscationFunctionName) {
        final String strippedJavaScriptPlayerCode = javaScriptPlayerCode
                .replace("var _yt_player={};(function(g){var window=this;", "")
                .replace("})(_yt_player);", "");
        return """
                var g = {};
                if (typeof globalThis.XMLHttpRequest === "undefined") {
                    globalThis.XMLHttpRequest = { prototype: {} };
                }
                if (typeof URL === "undefined") {
                    globalThis.location = {
                        hash: "",
                        host: "www.youtube.com",
                        hostname: "www.youtube.com",
                        href: "https://www.youtube.com/",
                        origin: "https://www.youtube.com",
                        password: "",
                        pathname: "/",
                        port: "",
                        protocol: "https:",
                        search: "",
                        username: "",
                    };
                } else {
                    globalThis.location = new URL("https://www.youtube.com");
                }
                if (typeof globalThis.document === "undefined") {
                    globalThis.document = Object.create(null);
                }
                if (typeof globalThis.navigator === "undefined") {
                    globalThis.navigator = Object.create(null);
                }
                if (typeof globalThis.self === "undefined") {
                    globalThis.self = globalThis;
                }
                if (typeof globalThis.window === "undefined") {
                    globalThis.window = globalThis;
                }
                """
                + strippedJavaScriptPlayerCode
                + String.format("""
                    function %s(n){
                      const url = %s("https://www.youtube.com/", "s", undefined);
                      url.set("n", n);
                      const proto = Object.getPrototypeOf(url);
                      const keys = Object.keys(proto).concat(Object.getOwnPropertyNames(proto));
                      for (let i = 0; i < keys.length; i++) {
                        const key = keys[i];
                        if (!["constructor", "set", "get", "clone"].includes(key)) {
                          url[key]();
                          break;
                        }
                      }
                      return url.get("n");
                    }""", DEOBFUSCATION_FUNCTION_NAME, deobfuscationFunctionName);
    }

    @NonNull
    private static String getThrottlingDeobfuscationFunction(@NonNull final String videoId)
            throws ParsingException {
        if (cachedThrottlingDeobfuscationFunction != null) {
            return cachedThrottlingDeobfuscationFunction;
        }
        final String playerCode = getJavaScriptPlayerCode(videoId);
        final String functionName = extractDeobfuscationFunctionName(playerCode);
        cachedThrottlingDeobfuscationFunction = buildHelperFunction(playerCode, functionName);
        return cachedThrottlingDeobfuscationFunction;
    }

    @NonNull
    private static String getJavaScriptPlayerCode(@NonNull final String videoId)
            throws ParsingException {
        if (cachedJavaScriptPlayerCode != null) {
            return cachedJavaScriptPlayerCode;
        }
        cachedJavaScriptPlayerCode = downloadJavaScriptPlayerCode(videoId);
        return cachedJavaScriptPlayerCode;
    }

    @NonNull
    private static String downloadJavaScriptPlayerCode(@NonNull final String videoId)
            throws ParsingException {
        try {
            return downloadJavaScriptCode(resolvePlayerJsUrl(videoId));
        } catch (final ParsingException e) {
            throw e;
        } catch (final Exception e) {
            throw new ParsingException("Could not get JavaScript base player's code", e);
        }
    }

    @NonNull
    private static String resolvePlayerJsUrl(@NonNull final String videoId)
            throws ParsingException {
        try {
            final String iframe = download("https://www.youtube.com/iframe_api");
            final String hash = Parser.matchGroup1(IFRAME_PLAYER_HASH, iframe);
            return String.format(BASE_JS_PLAYER_URL_FORMAT, hash);
        } catch (final Exception ignored) {
            try {
                final String embed = download("https://www.youtube.com/embed/" + videoId);
                final Matcher matcher = EMBED_PLAYER_URL.matcher(embed);
                if (matcher.find()) {
                    return "https://www.youtube.com" + matcher.group(1);
                }
            } catch (final Exception embedException) {
                throw new ParsingException(
                        "Could not resolve YouTube base JavaScript player URL",
                        embedException);
            }
            throw new ParsingException("Could not resolve YouTube base JavaScript player URL");
        }
    }

    @NonNull
    private static String downloadJavaScriptCode(@NonNull final String playerJsUrl)
            throws IOException, ParsingException, ReCaptchaException {
        final String code = download(playerJsUrl);
        if (code == null || code.isEmpty()) {
            throw new ParsingException("YouTube base JavaScript player code is empty");
        }
        return code;
    }

    @NonNull
    private static String download(@NonNull final String url)
            throws IOException, ReCaptchaException {
        final Response response = NewPipe.getDownloader().get(url, Localization.DEFAULT);
        return response.responseBody();
    }
}
