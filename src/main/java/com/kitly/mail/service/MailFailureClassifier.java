package com.kitly.mail.service;

import javax.net.ssl.SSLHandshakeException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Shared helpers for turning provider answers into a {@link MailProviderException.Reason}
 * and for removing email addresses before anything is logged or stored.
 */
public final class MailFailureClassifier {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+\\-]+@([A-Za-z0-9.\\-]+\\.[A-Za-z]{2,})");

    private MailFailureClassifier() {
    }

    /** Replaces the local part of every email address with "***", keeping the domain. */
    public static String maskEmails(String text) {
        if (text == null) {
            return null;
        }
        return EMAIL.matcher(text).replaceAll("***@$1");
    }

    /**
     * Classifies a failure text from a provider. Returns {@code null} when the text gives no clear hint.
     * Recipient problems are checked first so that an invalid address never triggers a fallback.
     */
    public static MailProviderException.Reason classifyText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.toLowerCase(Locale.ROOT);
        if (containsAny(t, "unroutable", "recipient", "mailbox", "invalid email", "invalid address",
                "allow list", "allowlist", "does not exist", "user unknown", "5.1.1", "bounced", "blacklisted",
                "unsubscribed", "suppress")) {
            return MailProviderException.Reason.RECIPIENT_REJECTED;
        }
        if (containsAny(t, "allowance", "quota", "limit", "credits", "exhausted", "exceeded")) {
            return MailProviderException.Reason.QUOTA_EXCEEDED;
        }
        if (containsAny(t, "not allowed to send", "suspended", "disabled", "blocked", "unauthori", "permission")) {
            return MailProviderException.Reason.PROVIDER_UNAVAILABLE;
        }
        return null;
    }

    /** Classifies an HTTP error status of a provider API. */
    public static MailProviderException.Reason classifyStatus(int status) {
        if (status >= 500) {
            // the provider may have queued the email before it failed
            return MailProviderException.Reason.OUTCOME_UNCLEAR;
        }
        if (status == 429 || status == 401 || status == 403) {
            return MailProviderException.Reason.PROVIDER_UNAVAILABLE;
        }
        if (status == 402) {
            return MailProviderException.Reason.QUOTA_EXCEEDED;
        }
        if (status == 400 || status == 404 || status == 422) {
            return MailProviderException.Reason.INVALID_REQUEST;
        }
        return MailProviderException.Reason.UNKNOWN;
    }

    /**
     * Classifies an exception without an HTTP error status. Only a connection that was never established proves
     * that the provider did not get the email; anything else (timeout, lost or unreadable answer) is unclear.
     */
    public static MailProviderException.Reason classifyException(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof UnknownHostException
                    || t instanceof SSLHandshakeException) {
                return MailProviderException.Reason.PROVIDER_UNAVAILABLE;
            }
        }
        return MailProviderException.Reason.OUTCOME_UNCLEAR;
    }

    private static boolean containsAny(String text, String... needles) {
        for (String n : needles) {
            if (text.contains(n)) {
                return true;
            }
        }
        return false;
    }
}
