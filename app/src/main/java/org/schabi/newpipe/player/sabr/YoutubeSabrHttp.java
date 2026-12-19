package org.schabi.newpipe.player.sabr;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.DownloaderImpl;
import org.schabi.newpipe.extractor.downloader.StreamingResponse;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Streaming HTTP helper for SABR requests.
 *
 * <p>TeamNewPipe's published extractor {@code Downloader} buffers whole responses. SABR media
 * batches can be large, so this helper streams the body through OkHttp, matching PipePipe's
 * {@code DownloaderImpl.postStreaming}/{@code getStreaming}.</p>
 */
public final class YoutubeSabrHttp {
    private YoutubeSabrHttp() {
    }

    @NonNull
    public static StreamingResponse getStreaming(
            @NonNull final String url,
            @Nullable final Map<String, List<String>> headers,
            final long timeoutMs) throws IOException {
        return execute("GET", url, headers, null, timeoutMs);
    }

    @NonNull
    public static StreamingResponse postStreaming(
            @NonNull final String url,
            @Nullable final Map<String, List<String>> headers,
            @Nullable final byte[] dataToSend) throws IOException {
        return execute("POST", url, headers, dataToSend, 0);
    }

    @NonNull
    private static StreamingResponse execute(
            @NonNull final String method,
            @NonNull final String url,
            @Nullable final Map<String, List<String>> headers,
            @Nullable final byte[] dataToSend,
            final long timeoutMs) throws IOException {
        final DownloaderImpl downloader = DownloaderImpl.getInstance();
        if (downloader == null) {
            throw new IOException("DownloaderImpl is not initialized");
        }

        OkHttpClient client = downloader.getClient();
        if (timeoutMs > 0) {
            final long boundedTimeoutMs = Math.max(1, timeoutMs);
            client = client.newBuilder()
                    .callTimeout(boundedTimeoutMs, TimeUnit.MILLISECONDS)
                    .connectTimeout(boundedTimeoutMs, TimeUnit.MILLISECONDS)
                    .readTimeout(boundedTimeoutMs, TimeUnit.MILLISECONDS)
                    .build();
        }

        final RequestBody requestBody;
        if ("POST".equals(method)) {
            requestBody = RequestBody.create(dataToSend == null ? new byte[0] : dataToSend);
        } else {
            requestBody = null;
        }

        final okhttp3.Request.Builder requestBuilder = new okhttp3.Request.Builder()
                .method(method, requestBody)
                .url(url)
                .addHeader("User-Agent", YoutubeSabrConstants.MWEB_USER_AGENT);

        final String cookies = downloader.getCookies(url);
        if (!cookies.isEmpty()) {
            requestBuilder.addHeader("Cookie", cookies);
        }
        if (headers != null) {
            headers.forEach((headerName, headerValueList) -> {
                requestBuilder.removeHeader(headerName);
                headerValueList.forEach(headerValue ->
                        requestBuilder.addHeader(headerName, headerValue));
            });
        }

        final Response response = client.newCall(requestBuilder.build()).execute();
        if (response.code() == 429) {
            response.close();
            throw new IOException(new ReCaptchaException("reCaptcha Challenge requested", url));
        }
        final ResponseBody body = response.body();
        if (body == null) {
            response.close();
            throw new IOException("Empty SABR HTTP response body");
        }
        return new StreamingResponse(response.code(), response.headers().toMultimap(),
                new ResponseClosingInputStream(body.byteStream(), response));
    }

    private static final class ResponseClosingInputStream extends java.io.FilterInputStream {
        private final Response response;

        private ResponseClosingInputStream(
                @NonNull final java.io.InputStream inputStream,
                @NonNull final Response response) {
            super(inputStream);
            this.response = response;
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                response.close();
            }
        }
    }
}
