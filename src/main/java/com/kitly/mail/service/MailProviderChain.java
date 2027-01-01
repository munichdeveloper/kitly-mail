package com.kitly.mail.service;

import java.util.Optional;

/**
 * The configured primary provider and an optional fallback provider.
 */
public record MailProviderChain(MailProvider primary, MailProvider fallback) {

    public MailProviderChain {
        if (primary == null) {
            throw new IllegalArgumentException("A primary mail provider is required");
        }
    }

    public static MailProviderChain of(MailProvider primary) {
        return new MailProviderChain(primary, null);
    }

    public Optional<MailProvider> fallbackProvider() {
        return Optional.ofNullable(fallback);
    }
}
