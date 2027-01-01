package com.kitly.mail.provider.brevo;

import com.kitly.mail.model.Email;
import com.kitly.mail.provider.ProviderHttp;
import com.kitly.mail.service.MailFailureClassifier;
import com.kitly.mail.service.MailProvider;
import com.kitly.mail.service.MailProviderException;
import com.kitly.mail.service.MailProviderException.Reason;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public class BrevoMailProvider implements MailProvider {

    private final WebClient webClient;
    private final Duration timeout;

    public BrevoMailProvider(String apiKey, String apiUrl) {
        this(apiKey, apiUrl, Duration.ofSeconds(30));
    }

    public BrevoMailProvider(String apiKey, String apiUrl, Duration timeout) {
        this.timeout = timeout;
        this.webClient = WebClient.builder()
                .baseUrl(apiUrl)
                .clientConnector(ProviderHttp.connector(timeout))
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader("api-key", apiKey)
                .build();
    }

    @Override
    public String sendEmail(Email email) throws MailProviderException {
        try {
            log.info("Sending email via BREVO to: {}", MailFailureClassifier.maskEmails(email.getToEmail()));

            Map<String, Object> request = buildBrevoRequest(email);

            BrevoResponse response = webClient.post()
                    .uri("/smtp/email")
                    .bodyValue(request)
                    .retrieve()
                    .bodyToMono(BrevoResponse.class)
                    .block(timeout);

            if (response != null && response.getMessageId() != null) {
                log.info("Email sent successfully via BREVO. Message ID: {}", response.getMessageId());
                return response.getMessageId();
            } else {
                throw new MailProviderException("No message ID received from BREVO", Reason.OUTCOME_UNCLEAR);
            }
        } catch (MailProviderException e) {
            throw e;
        } catch (WebClientResponseException e) {
            int status = e.getStatusCode().value();
            String body = MailFailureClassifier.maskEmails(e.getResponseBodyAsString());
            Reason reason = MailFailureClassifier.classifyText(body);
            if (reason == null || status == 429 || status >= 500) {
                reason = MailFailureClassifier.classifyStatus(status);
            }
            log.error("Error sending email via BREVO [{}]: HTTP {} {}", reason, status, body);
            throw new MailProviderException("BREVO API error: HTTP " + status + ", " + body, reason, e);
        } catch (Exception e) {
            Reason reason = MailFailureClassifier.classifyException(e);
            String message = (reason == Reason.OUTCOME_UNCLEAR
                    ? "BREVO gave no usable answer, the email may have been accepted: "
                    : "BREVO not reachable: ") + MailFailureClassifier.maskEmails(e.getMessage());
            log.error("Error sending email via BREVO [{}]: {}", reason, message);
            throw new MailProviderException(message, reason, e);
        }
    }

    private Map<String, Object> buildBrevoRequest(Email email) {
        Map<String, Object> request = new HashMap<>();

        Map<String, String> sender = new HashMap<>();
        sender.put("email", email.getFromEmail());
        sender.put("name", email.getFromName());
        request.put("sender", sender);

        Map<String, String> recipient = new HashMap<>();
        recipient.put("email", email.getToEmail());
        recipient.put("name", email.getToName());
        request.put("to", List.of(recipient));

        request.put("subject", email.getSubject());

        if (email.getHtmlContent() != null && !email.getHtmlContent().isEmpty()) {
            request.put("htmlContent", email.getHtmlContent());
        }

        if (email.getTextContent() != null && !email.getTextContent().isEmpty()) {
            request.put("textContent", email.getTextContent());
        }

        return request;
    }

    @Override
    public String getProviderName() {
        return "BREVO";
    }
}
