package com.kitly.mail.provider.smtp2go;

import com.kitly.mail.model.Email;
import com.kitly.mail.service.MailProviderException;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import com.kitly.mail.service.MailProviderException.Reason;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Smtp2GoMailProviderTest {

    private MockWebServer mockWebServer;
    private Smtp2GoMailProvider smtp2GoMailProvider;

    @BeforeEach
    void setUp() throws IOException {
        mockWebServer = new MockWebServer();
        mockWebServer.start();

        String baseUrl = mockWebServer.url("/").toString();
        smtp2GoMailProvider = new Smtp2GoMailProvider("test-api-key", baseUrl);
    }

    @AfterEach
    void tearDown() throws IOException {
        mockWebServer.shutdown();
    }

    @Test
    void testSendEmailSuccess() throws Exception {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"e8ba23d0-e21e-11ed-8b17-d692668ad678\"," +
                        "\"data\":{\"succeeded\":true,\"message_id\":\"msg-123\"}}")
                .addHeader("Content-Type", "application/json"));

        Email email = createTestEmail();
        String messageId = smtp2GoMailProvider.sendEmail(email);

        assertThat(messageId).isEqualTo("msg-123");

        RecordedRequest request = mockWebServer.takeRequest();
        assertThat(request.getPath()).isEqualTo("/email/send");
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getHeader("X-Smtp2go-Api-Key")).isEqualTo("test-api-key");
    }

    @Test
    void testSendEmailApiError() {
        mockWebServer.enqueue(new MockResponse()
                .setResponseCode(400)
                .setBody("{\"error\":\"invalid_parameter\",\"message\":\"Invalid email\"}")
                .addHeader("Content-Type", "application/json"));

        Email email = createTestEmail();

        assertThatThrownBy(() -> smtp2GoMailProvider.sendEmail(email))
                .isInstanceOf(MailProviderException.class)
                .hasMessageContaining("SMTP2GO API error");
    }

    @Test
    void testSendEmailNoMessageId() throws MailProviderException {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"test-id\",\"data\":{\"succeeded\":true}}")
                .addHeader("Content-Type", "application/json"));

        Email email = createTestEmail();

        String messageId = smtp2GoMailProvider.sendEmail(email);
        assertThat(messageId).isEqualTo("test-id");
    }

    @Test
    void testSendEmailFailedSend() {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"test-id\",\"data\":{\"succeeded\":false,\"message_id\":\"msg-123\"}}")
                .addHeader("Content-Type", "application/json"));

        Email email = createTestEmail();

        assertThatThrownBy(() -> smtp2GoMailProvider.sendEmail(email))
                .isInstanceOf(MailProviderException.class)
                .hasMessageContaining("send failed");
    }

    @Test
    void testSendEmailWithHtmlAndTextContent() throws Exception {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"test-id\"," +
                        "\"data\":{\"succeeded\":true,\"message_id\":\"msg-456\"}}")
                .addHeader("Content-Type", "application/json"));

        Email email = Email.builder()
                .fromEmail("sender@example.com")
                .fromName("Sender Name")
                .toEmail("recipient@example.com")
                .toName("Recipient Name")
                .subject("Test Subject")
                .htmlContent("<h1>Test Email</h1>")
                .textContent("Test Email")
                .build();

        String messageId = smtp2GoMailProvider.sendEmail(email);

        assertThat(messageId).isEqualTo("msg-456");

        RecordedRequest request = mockWebServer.takeRequest();
        String requestBody = request.getBody().readUtf8();
        assertThat(requestBody).contains("html_body");
        assertThat(requestBody).contains("text_body");
    }

    @Test
    void testSendEmailWithHtmlContentOnly() throws Exception {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"test-id\"," +
                        "\"data\":{\"succeeded\":true,\"message_id\":\"msg-789\"}}")
                .addHeader("Content-Type", "application/json"));

        Email email = Email.builder()
                .fromEmail("sender@example.com")
                .fromName("Sender Name")
                .toEmail("recipient@example.com")
                .toName("Recipient Name")
                .subject("Test Subject")
                .htmlContent("<h1>Test Email</h1>")
                .build();

        String messageId = smtp2GoMailProvider.sendEmail(email);

        assertThat(messageId).isEqualTo("msg-789");

        RecordedRequest request = mockWebServer.takeRequest();
        String requestBody = request.getBody().readUtf8();
        assertThat(requestBody).contains("html_body");
        assertThat(requestBody).doesNotContain("text_body");
    }

    @Test
    void testGetProviderName() {
        assertThat(smtp2GoMailProvider.getProviderName()).isEqualTo("SMTP2GO");
    }

    @Test
    void testSendEmailWithNoContent() {
        Email email = Email.builder()
                .fromEmail("sender@example.com")
                .fromName("Sender Name")
                .toEmail("recipient@example.com")
                .toName("Recipient Name")
                .subject("Test Subject")
                .build();

        assertThatThrownBy(() -> smtp2GoMailProvider.sendEmail(email))
                .isInstanceOf(MailProviderException.class)
                .hasMessageContaining("Email must have either HTML or text content");
    }

    @Test
    void testSendEmailIncludesNamesInRequest() throws Exception {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"test-id\"," +
                        "\"data\":{\"succeeded\":true,\"message_id\":\"msg-with-names\"}}")
                .addHeader("Content-Type", "application/json"));

        Email email = createTestEmail();
        String messageId = smtp2GoMailProvider.sendEmail(email);

        assertThat(messageId).isEqualTo("msg-with-names");

        RecordedRequest request = mockWebServer.takeRequest();
        String requestBody = request.getBody().readUtf8();
        // Verify sender includes name and email in "Name <email>" format
        assertThat(requestBody).contains("Sender Name <sender@example.com>");
        // Verify recipient includes name and email in "Name <email>" format
        assertThat(requestBody).contains("Recipient Name <recipient@example.com>");
    }

    @Test
    void rejectedEmailReportsRequestIdAndMaskedReasons() {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"req-42\",\"data\":{\"succeeded\":0,\"failed\":1," +
                        "\"failures\":[\"552 Your monthly email allowance is exhausted (max.mustermann@beispiel.de)\"]}}")
                .addHeader("Content-Type", "application/json"));

        assertThatThrownBy(() -> smtp2GoMailProvider.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class)
                .hasMessageContaining("req-42")
                .hasMessageContaining("monthly email allowance is exhausted")
                .hasMessageContaining("***@beispiel.de")
                .satisfies(e -> {
                    assertThat(e.getMessage()).doesNotContain("max.mustermann");
                    assertThat(e.getMessage()).doesNotContain("<h1>");
                    assertThat(((MailProviderException) e).getReason()).isEqualTo(Reason.QUOTA_EXCEEDED);
                });
    }

    @Test
    void rejectedRecipientIsNotAFallbackCase() {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"req-43\",\"data\":{\"succeeded\":0,\"failed\":1," +
                        "\"failures\":[\"550 unroutable domain: beispiel.invalid\"]}}")
                .addHeader("Content-Type", "application/json"));

        assertThatThrownBy(() -> smtp2GoMailProvider.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class)
                .hasMessageContaining("unroutable domain")
                .satisfies(e -> assertThat(((MailProviderException) e).getReason())
                        .isEqualTo(Reason.RECIPIENT_REJECTED));
    }

    @Test
    void fastAcceptAnswerWithOnlyEmailIdCountsAsAccepted() throws Exception {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"req-44\",\"data\":{\"email_id\":\"1qXyZ-abc\"}}")
                .addHeader("Content-Type", "application/json"));

        assertThat(smtp2GoMailProvider.sendEmail(createTestEmail())).isEqualTo("1qXyZ-abc");
    }

    @Test
    void answerWithoutResultAndIdNamesMissingFields() {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"req-45\",\"data\":{}}")
                .addHeader("Content-Type", "application/json"));

        assertThatThrownBy(() -> smtp2GoMailProvider.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class)
                .hasMessageContaining("missing: succeeded, failed, failures, email_id")
                .hasMessageContaining("req-45");
    }

    @Test
    void emailIdIsPreferredOverMessageIdAndRequestId() throws Exception {
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"req-46\",\"data\":{\"succeeded\":1,\"failed\":0," +
                        "\"failures\":[],\"email_id\":\"eid-1\",\"message_id\":\"mid-1\"}}")
                .addHeader("Content-Type", "application/json"));

        assertThat(smtp2GoMailProvider.sendEmail(createTestEmail())).isEqualTo("eid-1");
    }

    @Test
    void serverErrorIsUnclear() {
        mockWebServer.enqueue(new MockResponse().setResponseCode(503).setBody("Service Unavailable"));

        assertThatThrownBy(() -> smtp2GoMailProvider.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class)
                .hasMessageContaining("HTTP 503")
                .satisfies(e -> assertThat(((MailProviderException) e).getReason())
                        .isEqualTo(Reason.OUTCOME_UNCLEAR));
    }

    @Test
    void tooManyRequestsMeansProviderUnavailable() {
        mockWebServer.enqueue(new MockResponse().setResponseCode(429)
                .setBody("{\"request_id\":\"req-47\",\"data\":{\"error\":\"Rate limit exceeded\"}}")
                .addHeader("Content-Type", "application/json"));

        assertThatThrownBy(() -> smtp2GoMailProvider.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class)
                .hasMessageContaining("req-47")
                .satisfies(e -> assertThat(((MailProviderException) e).getReason())
                        .isEqualTo(Reason.PROVIDER_UNAVAILABLE));
    }

    @Test
    void badRequestIsInvalidRequest() {
        mockWebServer.enqueue(new MockResponse().setResponseCode(400)
                .setBody("{\"request_id\":\"req-48\",\"data\":{\"error_code\":\"E_ApiResponseCodes.NON_VALIDATING_IN_PAYLOAD\"," +
                        "\"error\":\"payload does not match\"}}")
                .addHeader("Content-Type", "application/json"));

        assertThatThrownBy(() -> smtp2GoMailProvider.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class)
                .hasMessageContaining("NON_VALIDATING_IN_PAYLOAD")
                .satisfies(e -> assertThat(((MailProviderException) e).getReason())
                        .isEqualTo(Reason.INVALID_REQUEST));
    }

    @Test
    void timeoutIsUnclear() {
        Smtp2GoMailProvider slowProvider = new Smtp2GoMailProvider("test-api-key",
                mockWebServer.url("/").toString(), Duration.ofMillis(200));
        mockWebServer.enqueue(new MockResponse()
                .setBody("{\"request_id\":\"late\",\"data\":{\"succeeded\":1}}")
                .addHeader("Content-Type", "application/json")
                .setHeadersDelay(2, TimeUnit.SECONDS));

        assertThatThrownBy(() -> slowProvider.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class)
                .satisfies(e -> assertThat(((MailProviderException) e).getReason())
                        .isEqualTo(Reason.OUTCOME_UNCLEAR));
    }

    @Test
    void lostAnswerIsUnclearAndSentOnlyOnce() {
        mockWebServer.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
        mockWebServer.enqueue(new MockResponse().setBody("{\"data\":{\"succeeded\":1}}")
                .addHeader("Content-Type", "application/json"));

        assertReason(smtp2GoMailProvider, Reason.OUTCOME_UNCLEAR);
        assertThat(mockWebServer.getRequestCount()).isEqualTo(1);
    }

    @Test
    void unreadableAnswerIsUnclear() {
        mockWebServer.enqueue(new MockResponse().setBody("{\"request_id\":")
                .addHeader("Content-Type", "application/json"));

        assertReason(smtp2GoMailProvider, Reason.OUTCOME_UNCLEAR);
    }

    @Test
    void refusedConnectionMeansProviderUnavailable() throws IOException {
        String url = mockWebServer.url("/").toString();
        mockWebServer.shutdown();

        assertReason(new Smtp2GoMailProvider("test-api-key", url), Reason.PROVIDER_UNAVAILABLE);
    }

    private void assertReason(Smtp2GoMailProvider provider, Reason expected) {
        assertThatThrownBy(() -> provider.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class)
                .satisfies(e -> assertThat(((MailProviderException) e).getReason()).isEqualTo(expected));
    }

    private Email createTestEmail() {
        return Email.builder()
                .fromEmail("sender@example.com")
                .fromName("Sender Name")
                .toEmail("recipient@example.com")
                .toName("Recipient Name")
                .subject("Test Subject")
                .htmlContent("<h1>Test Email</h1>")
                .textContent("Test Email")
                .build();
    }
}
