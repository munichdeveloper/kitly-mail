package com.kitly.mail.provider.smtp2go;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;
import lombok.Data;

/**
 * Answer of SMTP2GO {@code /email/send}.
 * <p>
 * {@code succeeded} and {@code failed} are counts (older answers and our tests also use booleans),
 * {@code failures} lists the reasons. With {@code fastaccept} only {@code email_id} is returned.
 * Error answers (HTTP 4xx) carry {@code error} and {@code error_code} in {@code data}.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class Smtp2GoResponse {

    @JsonProperty("request_id")
    private String requestId;

    @JsonProperty("data")
    private ResponseData data;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ResponseData {
        private JsonNode succeeded;

        private JsonNode failed;

        private JsonNode failures;

        @JsonProperty("email_id")
        private String emailId;

        @JsonProperty("message_id")
        private String messageId;

        private String error;

        @JsonProperty("error_code")
        private String errorCode;
    }
}
