package org.schabi.newpipe.player.resolver;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.source.MediaSource;

import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.player.helper.PlayerDataSource;
import org.schabi.newpipe.player.mediaitem.MediaItemTag;

/**
 * Selects YouTube VOD HLS playback from the VISIONOS {@code hlsManifestUrl}.
 *
 * <p>NewPipeExtractor appends a trailing {@code ?} to that manifest URL. The URL is normalized
 * before ExoPlayer opens it. Direct progressive/DASH streams and SABR stay available when the
 * extractor returns no HLS URL.</p>
 */
public final class YoutubeVodHlsPlayback {
    private YoutubeVodHlsPlayback() {
    }

    /**
     * Returns whether this item should play through the YouTube VOD HLS manifest.
     *
     * @param info extracted stream metadata
     * @return {@code true} for a YouTube {@link StreamType#VIDEO_STREAM} with a non-empty HLS URL
     */
    public static boolean shouldUseHls(@NonNull final StreamInfo info) {
        return info.getServiceId() == ServiceList.YouTube.getServiceId()
                && info.getStreamType() == StreamType.VIDEO_STREAM
                && !normalizeHlsUrl(info.getHlsUrl()).isEmpty();
    }

    /**
     * Strips the trailing {@code ?} that NewPipeExtractor appends to {@code hlsManifestUrl}.
     *
     * @param hlsUrl raw extractor HLS URL, or {@code null}
     * @return a playable manifest URL, or an empty string when none is present
     */
    @NonNull
    public static String normalizeHlsUrl(@Nullable final String hlsUrl) {
        if (hlsUrl == null) {
            return "";
        }
        String normalized = hlsUrl.trim();
        while (normalized.endsWith("?")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    /**
     * Returns whether {@code url} is a YouTube HLS manifest or media playlist request.
     *
     * @param url request URL
     * @return {@code true} when the URL is a googlevideo HLS manifest
     */
    public static boolean isYoutubeHlsUrl(@Nullable final String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        return url.contains("/api/manifest/hls_playlist")
                || url.contains("/api/manifest/hls_variant")
                || url.contains("manifest.googlevideo.com/api/manifest/hls");
    }

    /**
     * Builds a VOD {@link MediaSource} for the normalized HLS manifest.
     *
     * <p>Uses {@link PlayerDataSource#getYoutubeHlsMediaSourceFactory()}, which already talks to
     * YouTube through {@code YoutubeHttpDataSource} with HLS-safe {@code rn}/range settings.
     * No live configuration is attached, so ExoPlayer treats the playlist as VOD and can seek
     * through the full duration.</p>
     *
     * @param dataSource player data sources
     * @param info       extracted stream metadata
     * @param tag        {@link MediaItemTag} carrying {@link StreamInfo} and selected streams
     * @return the HLS media source
     */
    @NonNull
    public static MediaSource createMediaSource(
            @NonNull final PlayerDataSource dataSource,
            @NonNull final StreamInfo info,
            @NonNull final MediaItemTag tag) {
        final String hlsUrl = normalizeHlsUrl(info.getHlsUrl());
        return dataSource.getYoutubeHlsMediaSourceFactory().createMediaSource(
                new MediaItem.Builder()
                        .setTag(tag)
                        .setUri(Uri.parse(hlsUrl))
                        .setMediaId(info.getId())
                        .setCustomCacheKey(cacheKeyOf(info))
                        .build());
    }

    /**
     * Cache key for a YouTube VOD HLS manifest. The manifest URL itself is transient.
     *
     * @param info extracted stream metadata
     * @return a cache key that stays stable across HLS URL refreshes
     */
    @NonNull
    public static String cacheKeyOf(@NonNull final StreamInfo info) {
        return info.getServiceId() + " " + info.getId() + " hls";
    }
}
