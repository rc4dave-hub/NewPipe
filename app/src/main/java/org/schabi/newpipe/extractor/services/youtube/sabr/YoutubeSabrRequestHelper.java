package org.schabi.newpipe.extractor.services.youtube.sabr;

import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.downloader.StreamingResponse;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.services.youtube.sabr.exception.SabrProtocolException;
import org.schabi.newpipe.extractor.services.youtube.sabr.protocol.SabrProto;
import org.schabi.newpipe.extractor.services.youtube.sabr.protocol.SabrStreamingResponseReader;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.schabi.newpipe.player.sabr.YoutubeSabrConstants.MWEB_USER_AGENT;

public final class YoutubeSabrRequestHelper {
    private static final int MWEB_CLIENT_ID = 2;
    private static final int MAX_INITIALIZATION_BYTES = 4 * 1024 * 1024;
    static final Localization MWEB_LOCALIZATION = new Localization("en", "US");

    private YoutubeSabrRequestHelper() {
    }

    @NonNull
    public static byte[] fetchInitializationData(
            @NonNull final YoutubeSabrInfo.Format format,
            @NonNull final byte[] poToken,
            final long timeoutMs) throws IOException {
        final String initializationUrl = format.getInitializationUrl();
        final long start = format.getInitRangeStart();
        final long end = format.getInitRangeEnd();
        if (initializationUrl == null || initializationUrl.isEmpty() || start < 0 || end < start
                || end - start >= MAX_INITIALIZATION_BYTES) {
            throw new IOException("Invalid SABR initialization range: itag="
                    + format.getItag() + ", start=" + start + ", end=" + end);
        }
        if (poToken.length == 0) {
            throw new IOException("Missing PO token for SABR initialization range: itag="
                    + format.getItag());
        }
        final String url = appendQueryParameterIfMissing(initializationUrl, "pot",
                Base64.getUrlEncoder().withoutPadding().encodeToString(poToken));
        final int length = (int) (end - start + 1);
        final Map<String, List<String>> headers = Collections.singletonMap(
                "Range", Collections.singletonList("bytes=" + start + '-' + end));
        try (StreamingResponse response = org.schabi.newpipe.player.sabr.YoutubeSabrHttp
                .getStreaming(url, headers, timeoutMs > 0 ? timeoutMs : 0)) {
            if (response.responseCode() != 206
                    && !(response.responseCode() == 200 && start == 0)) {
                throw new IOException("SABR initialization range failed: itag="
                        + format.getItag() + ", status=" + response.responseCode());
            }
            return readExactly(response.body(), length);
        }
    }

    @NonNull
    static YoutubeSabrResponse post(@NonNull final YoutubeSabrInfo info,
                                    @NonNull final YoutubeSabrRequest request,
                                    @NonNull final YoutubeSabrSession session,
                                    @NonNull final String serverAbrStreamingUrl,
                                    final int requestNumber,
                                    @Nullable final SabrStreamingResponseReader
                                            .SegmentConsumer segmentConsumer,
                                    @Nullable final SabrStreamingResponseReader
                                            .SegmentConsumer segmentStartConsumer,
                                    @Nullable final File segmentSpoolDirectory)
            throws IOException, ExtractionException {
        final byte[] requestBody = buildMediaRequest(info, request, session, requestNumber > 0);
        final long requestStartNs = System.nanoTime();
        final long[] firstSegmentElapsedMs = {-1};
        final SabrStreamingResponseReader.SegmentConsumer timedConsumer =
                segmentConsumer == null ? null : segment -> {
                    if (firstSegmentElapsedMs[0] < 0) {
                        firstSegmentElapsedMs[0] = elapsedMs(requestStartNs);
                    }
                    segmentConsumer.accept(segment);
                };
        final SabrStreamingResponseReader.SegmentConsumer timedStartConsumer =
                segmentStartConsumer == null ? null : segment -> {
                    if (firstSegmentElapsedMs[0] < 0) {
                        firstSegmentElapsedMs[0] = elapsedMs(requestStartNs);
                    }
                    segmentStartConsumer.accept(segment);
                };
        try (StreamingResponse response = org.schabi.newpipe.player.sabr.YoutubeSabrHttp
                .postStreaming(
                        withSessionParameters(serverAbrStreamingUrl, info.getCpn(), requestNumber),
                        buildRequestHeaders(info), requestBody)) {
            final String contentType = response.getHeader("Content-Type");
            if (contentType == null
                    || !contentType.toLowerCase().contains("application/vnd.yt-ump")) {
                throw new SabrProtocolException("Expected UMP response, got content type: "
                        + contentType + ", status=" + response.responseCode());
            }
            final CountingInputStream body = new CountingInputStream(response.body());
            final SabrStreamingResponseReader.Result streamed =
                    SabrStreamingResponseReader.read(body, timedConsumer,
                            timedStartConsumer, segmentSpoolDirectory);
            final YoutubeSabrResponse result = streamed.getProbeResult();
            result.complete(info, streamed.getSegments(), streamed.getSegmentCount(),
                    response.responseCode(), contentType, body.getCount(),
                    streamed.getMediaPayloadBytes(), streamed.getMediaPartPayloadBytes(),
                    streamed.getControlPayloadBytes(), streamed.getTotalPayloadBytes(),
                    streamed.getMaxPartBytes(), streamed.getMaxMediaPartPayloadBytes(),
                    streamed.getMaxSegmentBytes(), elapsedMs(requestStartNs),
                    firstSegmentElapsedMs[0]);
            return result;
        }
    }

    @NonNull
    private static byte[] buildMediaRequest(@NonNull final YoutubeSabrInfo info,
                                            @NonNull final YoutubeSabrRequest sabrRequest,
                                            @NonNull final YoutubeSabrSession session,
                                            final boolean followUp)
            throws SabrProtocolException {
        final String ustreamerConfig = info.getVideoPlaybackUstreamerConfig();
        if (ustreamerConfig == null || ustreamerConfig.isEmpty()) {
            throw new SabrProtocolException("Missing video playback ustreamer config");
        }

        final YoutubeSabrRequest.PlaybackState playbackState =
                sabrRequest.getPlaybackState();
        final YoutubeSabrRequest.Track audioTrack = sabrRequest.getAudioTrack();
        final YoutubeSabrRequest.Track videoTrack = sabrRequest.getVideoTrack();
        final YoutubeSabrInfo.Format audioFormat =
                audioTrack == null ? null : audioTrack.getFormat();
        final YoutubeSabrInfo.Format videoFormat =
                videoTrack == null ? null : videoTrack.getFormat();
        // A zero player time makes a live/DVR playback request look like the initial preparation
        // request, which does not select tracks. Use 1 ms so the selected formats are sent.
        final long playerTimeMs = session.isLive() && sabrRequest.hasSelectedTracks()
                ? Math.max(1, playbackState.getPlayerTimeMs())
                : playbackState.getPlayerTimeMs();
        final float playbackRate = playbackState.getPlaybackRate();
        final List<byte[]> bufferedRanges = new ArrayList<>();
        if (sabrRequest.hasSelectedTracks()) {
            for (final YoutubeSabrRequest.Track track : sabrRequest.getTracks()) {
                addBufferedRange(bufferedRanges, track);
            }
        }
        final boolean includePlaybackState = followUp
                || playerTimeMs > 0 || !bufferedRanges.isEmpty();
        final boolean includeSelectedTracks = includePlaybackState
                && sabrRequest.hasSelectedTracks();
        final int trackMode = audioTrack != null && videoTrack == null ? 1
                : videoTrack != null && audioTrack == null ? 2 : 0;
        final SabrProto.Writer request = new SabrProto.Writer();
        request.writeMessage(1, buildClientAbrState(audioFormat, videoFormat, playerTimeMs,
                followUp || includePlaybackState, trackMode,
                session.getBandwidthEstimate(), playbackRate, sabrRequest.getBufferByteBudget()));
        if (includePlaybackState) {
            if (includeSelectedTracks) {
                for (final YoutubeSabrRequest.Track track : sabrRequest.getTracks()) {
                    request.writeMessage(2, SabrProto.formatId(track.getFormat()));
                }
            }
            for (final byte[] range : bufferedRanges) {
                request.writeMessage(3, range);
            }
            request.writeUInt64(4, playerTimeMs);
        }
        request.writeBytes(5, decodeBase64(ustreamerConfig));
        writePreferredFormats(request, audioFormat, videoFormat);
        request.writeMessage(19, buildStreamerContext(info, session));
        return request.toByteArray();
    }

    @NonNull
    private static byte[] buildClientAbrState(@Nullable final YoutubeSabrInfo.Format audioFormat,
                                               @Nullable final YoutubeSabrInfo.Format videoFormat,
                                               final long playerTimeMs,
                                               final boolean includeFollowUpState,
                                               final int enabledTrackTypesBitfield,
                                               final long requestedBandwidthEstimate,
                                               final float playbackRate,
                                               final long bufferByteBudget) {
        final SabrProto.Writer state = new SabrProto.Writer();
        if (includeFollowUpState && videoFormat != null) {
            state.writeInt32(18, Math.max(videoFormat.getWidth(), 640));
            state.writeInt32(19, Math.max(videoFormat.getHeight(), 360));
        }
        if (videoFormat != null) {
            state.writeInt32(21, Math.max(videoFormat.getHeight(), 360));
        }
        if (includeFollowUpState) {
            final long bandwidthEstimate = requestedBandwidthEstimate > 0
                    ? requestedBandwidthEstimate
                    : activeBitrateEstimate(audioFormat, videoFormat);
            if (bandwidthEstimate > 0) {
                state.writeUInt64(23, bandwidthEstimate);
            }
        }
        state.writeInt32(34, 1);
        state.writeFloat(35, playbackRate > 0 ? playbackRate : 1.0f);
        if (enabledTrackTypesBitfield != 0) {
            state.writeInt32(40, enabledTrackTypesBitfield);
        }
        if (audioFormat != null && audioFormat.isDrc()) {
            state.writeBool(46, true);
        }
        state.writeUInt64(28, playerTimeMs);
        if (audioFormat != null) {
            state.writeStringIfNotEmpty(69, audioFormat.getAudioTrackId());
        }
        if (bufferByteBudget > 0) {
            // Server read-ahead hints, not hard response byte limits.
            if (audioFormat != null) {
                state.writeUInt64(74, bufferByteBudget);
            }
            if (videoFormat != null) {
                state.writeUInt64(75, bufferByteBudget);
            }
        }
        return state.toByteArray();
    }

    private static long activeBitrateEstimate(
            @Nullable final YoutubeSabrInfo.Format audioFormat,
            @Nullable final YoutubeSabrInfo.Format videoFormat) {
        long bitrate = 0;
        if (audioFormat != null) {
            if (audioFormat.getBitrate() <= 0) return -1;
            bitrate += audioFormat.getBitrate();
        }
        if (videoFormat != null) {
            if (videoFormat.getBitrate() <= 0) return -1;
            bitrate += videoFormat.getBitrate();
        }
        return bitrate > 0 ? bitrate * 2L : -1;
    }

    private static void writePreferredFormats(@NonNull final SabrProto.Writer request,
                                              @Nullable final YoutubeSabrInfo.Format audioFormat,
                                              @Nullable final YoutubeSabrInfo.Format videoFormat) {
        if (audioFormat != null) {
            request.writeMessage(16, SabrProto.formatId(audioFormat));
        }
        if (videoFormat != null) {
            request.writeMessage(17, SabrProto.formatId(videoFormat));
        }
    }

    @NonNull
    private static byte[] buildStreamerContext(@NonNull final YoutubeSabrInfo info,
                                               @NonNull final YoutubeSabrSession session) {
        final SabrProto.Writer context = new SabrProto.Writer();
        context.writeMessage(1, buildClientInfo(info));
        final byte[] poToken = session.getRawPoToken();
        if (poToken != null && poToken.length > 0) {
            context.writeBytes(2, poToken);
        }
        final byte[] playbackCookie = session.getRawPlaybackCookie();
        if (playbackCookie != null && playbackCookie.length > 0) {
            context.writeBytes(3, playbackCookie);
        }
        for (final Map.Entry<Integer, byte[]> entry
                : session.getActiveSabrContexts().entrySet()) {
            final SabrProto.Writer sabrContext = new SabrProto.Writer();
            sabrContext.writeInt32(1, entry.getKey());
            sabrContext.writeBytes(2, entry.getValue());
            context.writeMessage(5, sabrContext.toByteArray());
        }
        for (final Integer type : session.getUnsentSabrContextTypes()) {
            context.writeInt32(6, type);
        }
        return context.toByteArray();
    }

    private static void addBufferedRange(@NonNull final List<byte[]> ranges,
                                         @NonNull final YoutubeSabrRequest.Track track) {
        final YoutubeSabrFormatTimeline timeline = track.getTimeline();
        final int bufferedThrough = track.getBufferedThrough();
        if (timeline == null) {
            return;
        }
        final int startSequence = timeline.getStartSequence();
        final int endSequence = Math.min(bufferedThrough, timeline.getEndSequence());
        if (endSequence < startSequence) {
            return;
        }
        final YoutubeSabrInfo.Format format = track.getFormat();
        final long startMs = Math.max(0, timeline.getStartMs(startSequence));
        ranges.add(buildBufferedRange(format.getItag(), format.getLastModified(),
                format.getXtags(), startMs,
                Math.max(0, timeline.getEndMs(endSequence) - startMs),
                startSequence, endSequence, 1000));
    }

    @NonNull
    private static byte[] buildClientInfo(@NonNull final YoutubeSabrInfo info) {
        final SabrProto.Writer client = new SabrProto.Writer();
        client.writeStringIfNotEmpty(1, "en-US");
        client.writeInt32(16, MWEB_CLIENT_ID);
        client.writeStringIfNotEmpty(17, info.getClientVersion());
        client.writeStringIfNotEmpty(18, "iOS");
        client.writeStringIfNotEmpty(19, "16.7.10");
        return client.toByteArray();
    }

    /** Visible for unit tests that assert MWEB ClientInfo alignment. */
    @NonNull
    public static byte[] buildClientInfoForTest(@NonNull final YoutubeSabrInfo info) {
        return buildClientInfo(info);
    }

    @NonNull
    private static byte[] buildBufferedRange(final int itag,
                                             final long lastModified,
                                             @Nullable final String xtags,
                                             final long startTimeMs,
                                             final long durationMs,
                                             final int startSegmentIndex,
                                             final int endSegmentIndex,
                                             final int timescale) {
        final SabrProto.Writer format = new SabrProto.Writer();
        format.writeInt32(1, itag);
        if (lastModified > 0) {
            format.writeUInt64(2, lastModified);
        }
        format.writeStringIfNotEmpty(3, xtags);

        final SabrProto.Writer timeRange = new SabrProto.Writer();
        timeRange.writeUInt64(1, startTimeMs);
        timeRange.writeUInt64(2, durationMs);
        timeRange.writeInt32(3, timescale);

        final SabrProto.Writer range = new SabrProto.Writer();
        range.writeMessage(1, format.toByteArray());
        range.writeUInt64(2, startTimeMs);
        range.writeUInt64(3, durationMs);
        range.writeInt32(4, startSegmentIndex);
        range.writeInt32(5, endSegmentIndex);
        range.writeMessage(6, timeRange.toByteArray());
        return range.toByteArray();
    }

    @NonNull
    private static Map<String, List<String>> buildRequestHeaders() {
        final Map<String, List<String>> headers = new HashMap<>();
        headers.put("Content-Type", Collections.singletonList("application/x-protobuf"));
        headers.put("Accept", Collections.singletonList("application/vnd.yt-ump"));
        headers.put("Accept-Encoding", Collections.singletonList("identity"));
        headers.put("User-Agent", Collections.singletonList(MWEB_USER_AGENT));
        return headers;
    }

    @NonNull
    static Map<String, List<String>> buildRequestHeaders(@NonNull final YoutubeSabrInfo info) {
        final Map<String, List<String>> headers = buildRequestHeaders();
        if (info.getVisitorData() != null && !info.getVisitorData().isEmpty()) {
            headers.put("X-Goog-Visitor-Id",
                    Collections.singletonList(info.getVisitorData()));
        }
        return headers;
    }

    @NonNull
    private static String withSessionParameters(@NonNull final String url,
                                                @NonNull final String cpn,
                                                final int requestNumber) {
        String result = appendQueryParameterIfMissing(url, "alr", "yes");
        result = appendQueryParameterIfMissing(result, "cpn", cpn);
        return setQueryParameter(result, "rn", String.valueOf(requestNumber));
    }

    @NonNull
    private static String appendQueryParameterIfMissing(@NonNull final String url,
                                                        @NonNull final String name,
                                                        @NonNull final String value) {
        if (url.matches(".*(?:[?&])" + name + "=[^&]*.*")) {
            return url;
        }
        return url + (url.contains("?") ? '&' : '?') + name + '=' + value;
    }

    @NonNull
    private static String setQueryParameter(@NonNull final String url,
                                            @NonNull final String name,
                                            @NonNull final String value) {
        final int fragmentIndex = url.indexOf('#');
        final String baseUrl = fragmentIndex < 0 ? url : url.substring(0, fragmentIndex);
        final String fragment = fragmentIndex < 0 ? "" : url.substring(fragmentIndex);
        final int queryIndex = baseUrl.indexOf('?');
        final String path = queryIndex < 0 ? baseUrl : baseUrl.substring(0, queryIndex);
        final String query = queryIndex < 0 ? "" : baseUrl.substring(queryIndex + 1);
        final StringBuilder result = new StringBuilder(path).append('?');
        boolean wroteParameter = false;
        for (final String parameter : query.split("&", -1)) {
            if (parameter.isEmpty()) {
                continue;
            }
            final int equalsIndex = parameter.indexOf('=');
            final String parameterName = equalsIndex < 0
                    ? parameter : parameter.substring(0, equalsIndex);
            if (parameterName.equals(name)) {
                continue;
            }
            if (wroteParameter) {
                result.append('&');
            }
            result.append(parameter);
            wroteParameter = true;
        }
        if (wroteParameter) {
            result.append('&');
        }
        return result.append(name).append('=').append(value).append(fragment).toString();
    }

    @NonNull
    private static byte[] decodeBase64(@NonNull final String value) throws SabrProtocolException {
        try {
            return Base64.getDecoder().decode(padBase64(value));
        } catch (final IllegalArgumentException first) {
            try {
                return Base64.getUrlDecoder().decode(padBase64(value));
            } catch (final IllegalArgumentException second) {
                throw new SabrProtocolException("Could not decode base64 ustreamer config", second);
            }
        }
    }

    @NonNull
    private static String padBase64(@NonNull final String value) {
        final int padding = (4 - value.length() % 4) % 4;
        final StringBuilder builder = new StringBuilder(value);
        for (int i = 0; i < padding; i++) {
            builder.append('=');
        }
        return builder.toString();
    }

    private static long elapsedMs(final long startNs) {
        return Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs));
    }

    @NonNull
    private static byte[] readExactly(@NonNull final InputStream input,
                                      final int length) throws IOException {
        final byte[] data = new byte[length];
        int offset = 0;
        while (offset < length) {
            final int read = input.read(data, offset, length - offset);
            if (read < 0) {
                throw new IOException("Truncated SABR initialization range: expected="
                        + length + ", actual=" + offset);
            }
            offset += read;
        }
        return data;
    }

    private static final class CountingInputStream extends FilterInputStream {
        private long count;

        private CountingInputStream(@NonNull final InputStream input) {
            super(input);
        }

        @Override
        public int read() throws IOException {
            final int value = super.read();
            if (value >= 0) {
                count++;
            }
            return value;
        }

        @Override
        public int read(@NonNull final byte[] buffer, final int offset, final int length)
                throws IOException {
            final int read = super.read(buffer, offset, length);
            if (read > 0) {
                count += read;
            }
            return read;
        }

        private long getCount() {
            return count;
        }
    }
}
