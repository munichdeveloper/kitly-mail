package com.kitly.mail.config;

import com.kitly.mail.provider.brevo.BrevoMailProvider;
import com.kitly.mail.provider.smtp2go.Smtp2GoMailProvider;
import com.kitly.mail.service.MailProvider;
import com.kitly.mail.service.MailProviderChain;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.time.Duration;
import java.util.Locale;

/**
 * Builds the primary provider ({@code mail.provider}) and, if set, the fallback provider
 * ({@code mail.fallback-provider}). Only the providers in use need an API key.
 */
@Configuration
@Slf4j
public class MailProviderConfig {

    @Bean
    public MailProviderChain mailProviderChain(Environment env,
                                               @Value("${mail.provider:smtp2go}") String primaryName,
                                               @Value("${mail.fallback-provider:}") String fallbackName,
                                               @Value("${mail.timeout:30s}") Duration timeout) {
        MailProvider primary = create(normalize(primaryName), env, timeout);
        String fallback = normalize(fallbackName);
        if (fallback.isEmpty() || fallback.equals("none")) {
            log.info("Mail provider: {} (no fallback)", primary.getProviderName());
            return MailProviderChain.of(primary);
        }
        if (fallback.equals(normalize(primaryName))) {
            log.warn("mail.fallback-provider equals mail.provider ({}), fallback disabled", fallback);
            return MailProviderChain.of(primary);
        }
        MailProvider secondary = create(fallback, env, timeout);
        log.info("Mail provider: {} (fallback: {})", primary.getProviderName(), secondary.getProviderName());
        return new MailProviderChain(primary, secondary);
    }

    private static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    private static MailProvider create(String name, Environment env, Duration timeout) {
        return switch (name) {
            case "smtp2go" -> new Smtp2GoMailProvider(
                    env.getRequiredProperty("smtp2go.api.key"),
                    env.getProperty("smtp2go.api.url", "https://api.smtp2go.com/v3"),
                    timeout);
            case "brevo" -> new BrevoMailProvider(
                    env.getRequiredProperty("brevo.api.key"),
                    env.getProperty("brevo.api.url", "https://api.brevo.com/v3"),
                    timeout);
            default -> throw new IllegalStateException("Unknown mail provider: '" + name + "' (use smtp2go or brevo)");
        };
    }
}
