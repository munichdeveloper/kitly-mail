package com.kitly.mail.service;

/**
 * Thrown when a provider could not send an email.
 * <p>
 * The {@link Reason} tells the caller whether another provider could deliver the same email:
 * only {@link Reason#PROVIDER_UNAVAILABLE} and {@link Reason#QUOTA_EXCEEDED} trigger the fallback provider.
 * Both mean that the provider certainly did not accept the email.
 */
public class MailProviderException extends Exception {

    public enum Reason {
        /** No connection to the provider, or it refused the request (429, our account or key). */
        PROVIDER_UNAVAILABLE,
        /** Sending allowance or credits of the provider are used up. */
        QUOTA_EXCEEDED,
        /** The recipient was rejected (invalid address, unroutable domain, allow list ...). */
        RECIPIENT_REJECTED,
        /** The request itself is invalid (missing content, bad parameters). */
        INVALID_REQUEST,
        /** The provider may have accepted the email (timeout, lost or unreadable answer, 5xx). Never send again blindly. */
        OUTCOME_UNCLEAR,
        /** The provider rejected the email but did not say why, or the reason could not be interpreted. */
        UNKNOWN;

        public boolean allowsFallback() {
            return this == PROVIDER_UNAVAILABLE || this == QUOTA_EXCEEDED;
        }
    }

    private final Reason reason;

    public MailProviderException(String message) {
        this(message, Reason.UNKNOWN);
    }

    public MailProviderException(String message, Throwable cause) {
        this(message, Reason.UNKNOWN, cause);
    }

    public MailProviderException(String message, Reason reason) {
        super(message);
        this.reason = reason;
    }

    public MailProviderException(String message, Reason reason, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
