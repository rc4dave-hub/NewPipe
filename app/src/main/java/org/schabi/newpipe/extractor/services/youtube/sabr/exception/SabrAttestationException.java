package org.schabi.newpipe.extractor.services.youtube.sabr.exception;

/** Indicates that YouTube rejected or could not complete the current attestation identity. */
public final class SabrAttestationException extends SabrProtocolException {
    public SabrAttestationException(final String message) {
        super(message);
    }

    public SabrAttestationException(final String message, final Throwable cause) {
        super(message, cause);
    }

    /**
     * Builds a rejection error that includes non-secret attestation metadata so a later
     * on-device failure can be diagnosed without logging the token itself.
     */
    public static SabrAttestationException withDiagnostics(
            final String message,
            final Throwable cause,
            final String diagnostics) {
        final String combined = diagnostics == null || diagnostics.isEmpty()
                ? message : message + " [" + diagnostics + "]";
        return cause == null
                ? new SabrAttestationException(combined)
                : new SabrAttestationException(combined, cause);
    }
}
