package org.schabi.newpipe.player.datasource;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.App;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrInfo;
import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrSession;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.player.sabr.YoutubeSabrPoTokens;
import org.schabi.newpipe.util.ListHelper;
import org.schabi.newpipe.youtube.SabrPlayerReloader;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Selects SABR formats and creates protocol sessions.
 *
 * <p>Adapted from PipePipeClient so format selection works with TeamNewPipe streams, which do not
 * expose {@code DeliveryMethod.SABR}.</p>
 */
public final class SabrSessionHelper {
    private SabrSessionHelper() {
    }

    @NonNull
    public static SabrSourceSpec createSourceSpec(@NonNull final String videoId,
                                                  final int preferredVideoItag,
                                                  @NonNull final List<AudioStream> audioStreams,
                                                  @Nullable final YoutubeSabrInfo extractorInfo)
            throws IOException, ExtractionException {
        if (!isUsableExtractorInfo(extractorInfo, videoId)) {
            throw new IOException("SABR extractor info is missing for " + videoId);
        }
        final YoutubeSabrInfo info = Objects.requireNonNull(extractorInfo);
        final AudioSelection audio = selectAudioGroup(App.getApp(), info, audioStreams);
        final YoutubeSabrInfo.Format preferredVideo = pickVideoFormat(info, preferredVideoItag);
        if (audio == null || preferredVideo == null) {
            throw new IOException("Could not select SABR formats for " + videoId);
        }
        final List<YoutubeSabrInfo.Format> videoFormats =
                Collections.singletonList(preferredVideo);
        return new SabrSourceSpec(videoId, info,
                audio.bootstrapFormat, audio.formats, videoFormats, preferredVideo,
                null, null, null, null, Collections.emptyList());
    }

    @NonNull
    static YoutubeSabrSession getOrCreateSession(@NonNull final Context context,
                                                 @NonNull final SabrSourceSpec spec)
            throws IOException, ExtractionException {
        final File spool = new File(context.getCacheDir(),
                "sabr-segments/" + spec.getVideoId() + '-' + System.nanoTime());
        final YoutubeSabrSession created = new YoutubeSabrSession(spec.getInfo(), spool);
        byte[] resolvedToken = spec.getInfo().getPoToken();
        if (resolvedToken == null || resolvedToken.length == 0) {
            final var minted = YoutubeSabrPoTokens.mint(
                    spec.getVideoId(), spec.getInfo().getVisitorData());
            if (minted == null) {
                throw new SabrLogicException("SABR PO token provider returned no token for video="
                        + spec.getVideoId());
            }
            final String binding = spec.getInfo().getGvsBinding() == null
                    ? org.schabi.newpipe.player.sabr.YoutubeSabrGvsBinding.SESSION
                    : spec.getInfo().getGvsBinding();
            resolvedToken = YoutubeSabrPoTokens.decodePlayerToken(
                    org.schabi.newpipe.player.sabr.YoutubeSabrGvsBinding.selectGvsToken(
                            minted, spec.getVideoId(), binding));
        }
        created.setPoToken(resolvedToken);
        created.setInfoReloader(SabrPlayerReloader.INSTANCE);
        return created;
    }

    private static boolean isUsableExtractorInfo(@Nullable final YoutubeSabrInfo info,
                                                 @NonNull final String videoId) {
        return info != null && videoId.equals(info.getVideoId())
                && info.getServerAbrStreamingUrl() != null
                && !info.getServerAbrStreamingUrl().isEmpty() && !info.getFormats().isEmpty();
    }

    @Nullable
    private static AudioSelection selectAudioGroup(@NonNull final Context context,
                                                    @NonNull final YoutubeSabrInfo info,
                                                    @NonNull final List<AudioStream> streams) {
        final List<YoutubeSabrInfo.Format> audioFormats = new ArrayList<>();
        for (final YoutubeSabrInfo.Format format : info.getFormats()) {
            if (format.isAudio() && !format.isDrc()) {
                audioFormats.add(format);
            }
        }
        if (audioFormats.isEmpty()) {
            for (final YoutubeSabrInfo.Format format : info.getFormats()) {
                if (format.isAudio()) {
                    audioFormats.add(format);
                }
            }
        }
        if (audioFormats.isEmpty()) {
            return null;
        }

        YoutubeSabrInfo.Format bootstrap = null;
        if (!streams.isEmpty()) {
            final int selectedIndex = ListHelper.getDefaultAudioFormat(context, streams);
            if (selectedIndex >= 0 && selectedIndex < streams.size()) {
                bootstrap = findAudioFormat(info, streams.get(selectedIndex));
            }
        }
        if (bootstrap == null) {
            bootstrap = audioFormats.get(0);
            for (final YoutubeSabrInfo.Format format : audioFormats) {
                if (format.getBitrate() > bootstrap.getBitrate()) {
                    bootstrap = format;
                }
            }
        }

        final String selectedCodec = codecGroup(bootstrap);
        final List<YoutubeSabrInfo.Format> formats = new ArrayList<>();
        for (final YoutubeSabrInfo.Format format : audioFormats) {
            if (selectedCodec.equals(codecGroup(format))) {
                formats.add(format);
            }
        }
        if (formats.isEmpty()) {
            formats.add(bootstrap);
        }
        final YoutubeSabrInfo.Format selectedBootstrap = bootstrap;
        formats.sort(Comparator
                .comparingInt((YoutubeSabrInfo.Format format) ->
                        Objects.equals(format.getAudioTrackId(), selectedBootstrap.getAudioTrackId())
                                ? 0 : 1)
                .thenComparing(format ->
                        Objects.toString(format.getAudioTrackDisplayName(), ""))
                .thenComparingInt(YoutubeSabrInfo.Format::getBitrate));
        return new AudioSelection(bootstrap, formats);
    }

    @Nullable
    private static YoutubeSabrInfo.Format findAudioFormat(
            @NonNull final YoutubeSabrInfo info, @NonNull final AudioStream stream) {
        YoutubeSabrInfo.Format fallback = null;
        for (final YoutubeSabrInfo.Format format : info.getFormats()) {
            if (!format.isAudio() || format.getItag() != stream.getItag()) {
                continue;
            }
            if (Objects.equals(format.getAudioTrackId(), stream.getAudioTrackId())) {
                return format;
            }
            if (fallback == null) {
                fallback = format;
            }
        }
        return fallback;
    }

    @NonNull
    private static String codecGroup(@NonNull final YoutubeSabrInfo.Format format) {
        final String mimeType = format.getMimeType();
        if (mimeType == null || mimeType.isEmpty()) {
            return "unknown";
        }
        return mimeType.toLowerCase(java.util.Locale.ROOT);
    }

    private static final class AudioSelection {
        @NonNull private final YoutubeSabrInfo.Format bootstrapFormat;
        @NonNull private final List<YoutubeSabrInfo.Format> formats;

        AudioSelection(@NonNull final YoutubeSabrInfo.Format bootstrapFormat,
                       @NonNull final List<YoutubeSabrInfo.Format> formats) {
            this.bootstrapFormat = bootstrapFormat;
            this.formats = formats;
        }
    }

    private static YoutubeSabrInfo.Format pickVideoFormat(@NonNull final YoutubeSabrInfo info,
                                                           final int preferredItag) {
        for (final YoutubeSabrInfo.Format format : info.getFormats()) {
            if (format.isVideo() && format.getItag() == preferredItag) {
                return format;
            }
        }
        YoutubeSabrInfo.Format lowest = null;
        for (final YoutubeSabrInfo.Format format : info.getFormats()) {
            if (!format.isVideo()) {
                continue;
            }
            if (lowest == null || format.getHeight() < lowest.getHeight()
                    || format.getHeight() == lowest.getHeight()
                    && format.getBitrate() < lowest.getBitrate()) {
                lowest = format;
            }
        }
        return lowest;
    }
}
