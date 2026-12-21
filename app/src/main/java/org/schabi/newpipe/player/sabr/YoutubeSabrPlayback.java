package org.schabi.newpipe.player.sabr;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.source.MediaSource;

import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.Stream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.VideoStream;
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrInfo;
import org.schabi.newpipe.player.datasource.SabrDashMediaSource;
import org.schabi.newpipe.player.datasource.SabrSessionHelper;
import org.schabi.newpipe.player.datasource.SabrSourceSpec;
import org.schabi.newpipe.player.helper.PlayerDataSource;
import org.schabi.newpipe.player.mediaitem.MediaItemTag;

import java.util.List;

/**
 * Builds a SABR ExoPlayer source for YouTube VOD/post-live playback.
 *
 * <p>Direct VISIONOS/progressive streams are preferred. Callers should invoke {@link #tryCreate}
 * only when those streams are unavailable. Returns {@code null} when SABR cannot be prepared.
 * The setup failure is retained so a later playback error can still show why SABR was not used.</p>
 */
public final class YoutubeSabrPlayback {
    private static final String TAG = "YoutubeSabrPlayback";

    private YoutubeSabrPlayback() {
    }

    public static boolean isSabrCandidate(@NonNull final StreamInfo info) {
        if (info.getServiceId() != ServiceList.YouTube.getServiceId()) {
            return false;
        }
        final StreamType streamType = info.getStreamType();
        return streamType == StreamType.VIDEO_STREAM
                || streamType == StreamType.AUDIO_STREAM
                || streamType == StreamType.POST_LIVE_STREAM;
    }

    /**
     * Returns whether {@code stream} has a URL that the direct playback path can open.
     *
     * @param stream selected extractor stream, or {@code null}
     * @return {@code true} when the stream is a non-empty URL
     */
    public static boolean isDirectPlayable(@Nullable final Stream stream) {
        if (stream == null || !stream.isUrl()) {
            return false;
        }
        final String content = stream.getContent();
        return content != null && !content.isEmpty();
    }

    /**
     * SABR is used only when direct streams are missing and the item is a YouTube VOD/post-live
     * candidate. Direct VISIONOS streams must not mint PO tokens or open a WebView.
     *
     * @param info                    extracted stream metadata
     * @param directStreamsAvailable  whether the resolver already has playable direct streams
     * @return {@code true} when SABR should be attempted
     */
    public static boolean shouldFallbackToSabr(
            @NonNull final StreamInfo info,
            final boolean directStreamsAvailable) {
        return !directStreamsAvailable && isSabrCandidate(info);
    }

    @Nullable
    public static MediaSource tryCreate(
            @NonNull final Context context,
            @NonNull final PlayerDataSource dataSource,
            @NonNull final StreamInfo info,
            @Nullable final VideoStream preferredVideo,
            @Nullable final List<AudioStream> audioStreams,
            @Nullable final MediaItemTag tag) {
        if (!isSabrCandidate(info)) {
            return null;
        }
        try {
            final YoutubeSabrInfo sabrInfo = YoutubeSabrInfoFetcher.fetch(info.getId());
            final int preferredVideoItag = preferredVideo != null
                    && preferredVideo.getItagItem() != null
                    ? preferredVideo.getItagItem().id : 0;
            final List<AudioStream> streams = audioStreams == null
                    ? info.getAudioStreams() : audioStreams;
            final SabrSourceSpec spec = SabrSessionHelper.createSourceSpec(
                    info.getId(), preferredVideoItag, streams, sabrInfo);
            final MediaItem mediaItem = new MediaItem.Builder()
                    .setTag(tag)
                    .setUri("sabr://" + info.getId())
                    .setMediaId(info.getId())
                    .build();
            final MediaSource source = new SabrDashMediaSource(
                    context, mediaItem, spec, dataSource, 0);
            YoutubeSabrFailures.clear(info.getId());
            Log.i(TAG, "Using SABR playback for " + info.getId());
            return source;
        } catch (final Exception e) {
            YoutubeSabrFailures.record(info.getId(), e);
            Log.w(TAG, "SABR playback unavailable for " + info.getId(), e);
            return null;
        }
    }
}
