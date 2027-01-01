package com.kitly.mail.service;

import com.kitly.mail.model.Email;
import com.kitly.mail.provider.brevo.BrevoMailProvider;
import com.kitly.mail.provider.smtp2go.Smtp2GoMailProvider;
import com.kitly.mail.repository.EmailRepository;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Real providers against mock servers with the fallback switched on: counts what Brevo receives. */
class FallbackIntegrationTest {

    private final MockWebServer smtp2go = new MockWebServer();
    private final MockWebServer brevo = new MockWebServer();
    private final Email email = Email.builder()
            .fromEmail("sender@example.com").fromName("Sender")
            .toEmail("recipient@example.com").toName("Recipient")
            .subject("Test").textContent("Test").build();
    private EmailService service;

    @BeforeEach
    void setUp() throws IOException {
        smtp2go.start();
        brevo.start();
        brevo.enqueue(json("{\"messageId\":\"brevo-1\"}"));
        EmailRepository repository = mock(EmailRepository.class);
        when(repository.save(any(Email.class))).thenAnswer(i -> i.getArgument(0));
        service = new EmailService(repository, new MailProviderChain(
                new Smtp2GoMailProvider("key", smtp2go.url("/").toString(), Duration.ofMillis(1000)),
                new BrevoMailProvider("key", brevo.url("/").toString(), Duration.ofSeconds(5))));
    }

    @AfterEach
    void tearDown() throws IOException {
        smtp2go.shutdown();
        brevo.shutdown();
    }

    @Test
    void lateAcceptanceDoesNotReachBrevo() {
        smtp2go.enqueue(json("{\"data\":{\"succeeded\":1}}").setHeadersDelay(2, TimeUnit.SECONDS));
        assertUnclearWithoutFallback();
    }

    @Test
    void serverErrorDoesNotReachBrevo() {
        smtp2go.enqueue(new MockResponse().setResponseCode(502));
        assertUnclearWithoutFallback();
    }

    @Test
    void quotaRejectionIsSentOnceViaBrevo() throws Exception {
        smtp2go.enqueue(json("{\"request_id\":\"r1\",\"data\":{\"succeeded\":0,\"failed\":1,"
                + "\"failures\":[\"552 Your monthly email allowance is exhausted\"]}}"));

        Email sent = service.sendEmail(email);

        assertThat(sent.getStatus()).isEqualTo(Email.EmailStatus.SENT);
        assertThat(sent.getProvider()).isEqualTo("BREVO");
        assertThat(sent.getExternalId()).isEqualTo("brevo-1");
        assertThat(brevo.getRequestCount()).isEqualTo(1);
    }

    @Test
    void refusedConnectionIsSentOnceViaBrevo() throws Exception {
        smtp2go.shutdown();

        assertThat(service.sendEmail(email).getProvider()).isEqualTo("BREVO");
        assertThat(brevo.getRequestCount()).isEqualTo(1);
    }

    private void assertUnclearWithoutFallback() {
        assertThatThrownBy(() -> service.sendEmail(email)).isInstanceOf(MailProviderException.class);
        assertThat(email.getStatus()).isEqualTo(Email.EmailStatus.UNCLEAR);
        assertThat(email.getProvider()).isEqualTo("SMTP2GO");
        assertThat(smtp2go.getRequestCount()).isEqualTo(1);
        assertThat(brevo.getRequestCount()).isZero();
    }

    private static MockResponse json(String body) {
        return new MockResponse().setBody(body).addHeader("Content-Type", "application/json");
    }
}
