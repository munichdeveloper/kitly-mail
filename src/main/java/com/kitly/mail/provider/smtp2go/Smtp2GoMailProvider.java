package com.kitly.mail.provider.smtp2go;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public class Smtp2GoMailProvider implements MailProvider {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private final WebClient webClient;
    private final Duration timeout;

    public Smtp2GoMailProvider(String apiKey, String apiUrl) {
        this(apiKey, apiUrl, Duration.ofSeconds(30));
    }

    public Smtp2GoMailProvider(String apiKey, String apiUrl, Duration timeout) {
        this.timeout = timeout;
        this.webClient = WebClient.builder()
                .baseUrl(apiUrl)
                .clientConnector(ProviderHttp.connector(timeout))
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader("X-Smtp2go-Api-Key", apiKey)
                .build();
    }

    @Override
    public String sendEmail(Email email) throws MailProviderException {
        // Validate that at least one content type is provided
        if ((email.getHtmlContent() == null || email.getHtmlContent().isEmpty()) &&
            (email.getTextContent() == null || email.getTextContent().isEmpty())) {
            throw new MailProviderException("Email must have either HTML or text content", Reason.INVALID_REQUEST);
        }

        Smtp2GoResponse response;
        try {
            log.info("Sending email via SMTP2GO to: {}", MailFailureClassifier.maskEmails(email.getToEmail()));
            response = webClient.post()
                    .uri("/email/send")
                    .bodyValue(buildSmtp2GoRequest(email))
                    .retrieve()
                    .bodyToMono(Smtp2GoResponse.class)
                    .block(timeout);
        } catch (WebClientResponseException e) {
            throw httpError(e);
        } catch (Exception e) {
            Reason reason = MailFailureClassifier.classifyException(e);
            String message = (reason == Reason.OUTCOME_UNCLEAR
                    ? "SMTP2GO gave no usable answer, the email may have been accepted: "
                    : "SMTP2GO not reachable: ") + MailFailureClassifier.maskEmails(e.getMessage());
            log.error("Error sending email via SMTP2GO [{}]: {}", reason, message);
            throw new MailProviderException(message, reason, e);
        }
        return evaluate(response);
    }

    /** Decides whether SMTP2GO accepted the email, based on an HTTP 200 answer. */
    String evaluate(Smtp2GoResponse response) throws MailProviderException {
        if (response == null) {
            throw failure("SMTP2GO returned an empty answer (missing: request_id, data)", null, Reason.OUTCOME_UNCLEAR);
        }
        String requestId = response.getRequestId();
        Smtp2GoResponse.ResponseData data = response.getData();
        if (data == null) {
            throw failure("SMTP2GO answer without data (missing: data)", requestId, Reason.OUTCOME_UNCLEAR);
        }

        boolean hasCounts = present(data.getSucceeded()) || present(data.getFailed()) || present(data.getFailures());
        String id = firstNonBlank(data.getEmailId(), data.getMessageId(), requestId);

        if (!hasCounts) {
            if (data.getEmailId() != null && !data.getEmailId().isBlank()) {
                // fastaccept answer: accepted, delivered in the background
                log.info("Email accepted by SMTP2GO (fastaccept). Email ID: {}", data.getEmailId());
                return data.getEmailId();
            }
            throw failure("SMTP2GO send failed: answer without result (missing: succeeded, failed, failures, email_id)",
                    requestId, Reason.OUTCOME_UNCLEAR);
        }

        if (isPositive(data.getSucceeded())) {
            String messageId = id != null ? id : "UNKNOWN";
            log.info("Email sent successfully via SMTP2GO. Message ID: {}", messageId);
            return messageId;
        }

        List<String> reasons = failureTexts(data.getFailures());
        String joined = String.join("; ", reasons);
        Reason reason = MailFailureClassifier.classifyText(joined);
        String text = "SMTP2GO rejected the email (send failed)"
                + (reasons.isEmpty() ? ", no reason given" : ": " + joined);
        throw failure(text, requestId, reason != null ? reason : Reason.UNKNOWN);
    }

    private MailProviderException httpError(WebClientResponseException e) {
        int status = e.getStatusCode().value();
        String requestId = null;
        String detail = null;
        try {
            Smtp2GoResponse body = MAPPER.readValue(e.getResponseBodyAsString(), Smtp2GoResponse.class);
            requestId = body.getRequestId();
            if (body.getData() != null) {
                List<String> parts = new ArrayList<>();
                if (body.getData().getErrorCode() != null) parts.add(body.getData().getErrorCode());
                if (body.getData().getError() != null) parts.add(body.getData().getError());
                parts.addAll(failureTexts(body.getData().getFailures()));
                detail = String.join(": ", parts);
            }
        } catch (Exception ignored) {
            // body is not SMTP2GO JSON, fall back to the raw text
        }
        if (detail == null || detail.isBlank()) {
            String raw = e.getResponseBodyAsString();
            detail = raw.length() > 300 ? raw.substring(0, 300) : raw;
        }
        Reason reason = MailFailureClassifier.classifyText(detail);
        if (reason == null || status == 429 || status >= 500) {
            reason = MailFailureClassifier.classifyStatus(status);
        }
        return failure("SMTP2GO API error: HTTP " + status + (detail.isBlank() ? "" : ", " + detail), requestId, reason);
    }

    private MailProviderException failure(String text, String requestId, Reason reason) {
        String message = MailFailureClassifier.maskEmails(text)
                + (requestId != null ? " (request_id=" + requestId + ")" : "");
        log.error("Failed to send email via SMTP2GO [{}]: {}", reason, message);
        return new MailProviderException(message, reason);
    }

    private static List<String> failureTexts(JsonNode failures) {
        List<String> out = new ArrayList<>();
        if (failures == null || failures.isNull()) {
            return out;
        }
        if (failures.isArray()) {
            failures.forEach(f -> out.add(f.isString() ? f.asString() : f.toString()));
        } else {
            out.add(failures.isString() ? failures.asString() : failures.toString());
        }
        return out;
    }

    private static boolean present(JsonNode node) {
        return node != null && !node.isNull() && !node.isMissingNode();
    }

    private static boolean isPositive(JsonNode node) {
        if (!present(node)) return false;
        if (node.isBoolean()) return node.asBoolean();
        if (node.isNumber()) return node.asInt() > 0;
        return false;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }

    private Map<String, Object> buildSmtp2GoRequest(Email email) {
        Map<String, Object> request = new HashMap<>();

        // Sender with name and email in format "Name <email>"
        request.put("sender", formatEmailAddress(email.getFromName(), email.getFromEmail()));

        // Recipient with name and email in format "Name <email>"
        request.put("to", List.of(formatEmailAddress(email.getToName(), email.getToEmail())));

        request.put("subject", email.getSubject());

        if (email.getHtmlContent() != null && !email.getHtmlContent().isEmpty()) {
            request.put("html_body", email.getHtmlContent());
        }
        if (email.getTextContent() != null && !email.getTextContent().isEmpty()) {
            request.put("text_body", email.getTextContent());
        }
        return request;
    }

    private String formatEmailAddress(String name, String email) {
        if (name != null && !name.isEmpty()) {
            return name + " <" + email + ">";
        }
        return email;
    }

    @Override
    public String getProviderName() {
        return "SMTP2GO";
    }
}
