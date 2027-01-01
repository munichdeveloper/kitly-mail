package com.kitly.mail.config;

import com.kitly.mail.service.MailProviderChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MailProviderConfigTest {

    private final MailProviderConfig config = new MailProviderConfig();

    @Test
    void buildsPrimaryAndFallback() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("smtp2go.api.key", "k1")
                .withProperty("brevo.api.key", "k2");

        MailProviderChain chain = config.mailProviderChain(env, "smtp2go", "brevo", Duration.ofSeconds(5));

        assertThat(chain.primary().getProviderName()).isEqualTo("SMTP2GO");
        assertThat(chain.fallback().getProviderName()).isEqualTo("BREVO");
    }

    @Test
    void noFallbackWhenEmptyOrSameAsPrimary() {
        MockEnvironment env = new MockEnvironment().withProperty("smtp2go.api.key", "k1");

        assertThat(config.mailProviderChain(env, "smtp2go", "", Duration.ofSeconds(5)).fallback()).isNull();
        assertThat(config.mailProviderChain(env, "smtp2go", "SMTP2GO", Duration.ofSeconds(5)).fallback()).isNull();
    }

    @Test
    void fallbackWithoutApiKeyFailsAtStartup() {
        MockEnvironment env = new MockEnvironment().withProperty("smtp2go.api.key", "k1");

        assertThatThrownBy(() -> config.mailProviderChain(env, "smtp2go", "brevo", Duration.ofSeconds(5)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void unknownProviderFailsAtStartup() {
        assertThatThrownBy(() -> config.mailProviderChain(new MockEnvironment(), "mailgun", "", Duration.ofSeconds(5)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mailgun");
    }
}
