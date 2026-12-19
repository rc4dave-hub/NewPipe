package org.schabi.newpipe.player;

import android.content.Context;

import androidx.annotation.NonNull;

/**
 * No-op SABR backoff publisher.
 *
 * <p>PipePipe shows a dedicated wait notification while YouTube asks the SABR session to pause.
 * NewPipe keeps the existing buffering UI, so these callbacks only preserve the vendored media
 * bridge call sites.</p>
 */
public final class SabrBackoffCoordinator {
    private static final SabrBackoffCoordinator INSTANCE = new SabrBackoffCoordinator();

    private SabrBackoffCoordinator() {
    }

    @NonNull
    public static SabrBackoffCoordinator getInstance() {
        return INSTANCE;
    }

    public void begin(@NonNull final Context context,
                      @NonNull final Object sourceOwner,
                      final long remainingMs) {
        // Intentionally empty: NewPipe already surfaces buffering through the player UI.
    }

    public void clear(@NonNull final Context context, @NonNull final Object sourceOwner) {
        // Intentionally empty.
    }
}
