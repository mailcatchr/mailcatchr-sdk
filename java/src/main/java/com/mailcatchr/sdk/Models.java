package com.mailcatchr.sdk;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** Wire types for the v1 API. Unknown fields are ignored so additive API changes never break an older client. */
public final class Models {
    private Models() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Mailbox(
            String id,
            String workspaceId,
            String groupId,
            String name,
            String subdomain,
            int retentionDays,
            boolean outboundEnabled,
            int dailyInboundUsed,
            String createdAt) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageSummary(
            String id,
            String from,
            String to,
            String subject,
            String receivedAt,
            long sizeBytes,
            int attachmentCount) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageAttachment(
            String id,
            String filename,
            String contentType,
            String contentId,
            boolean isInline,
            long sizeBytes,
            String virusScanStatus) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageDetail(
            String id,
            String from,
            String to,
            String cc,
            String bcc,
            String replyTo,
            String subject,
            String textBody,
            String htmlBody,
            String headersJson,
            String spfResult,
            String envelopeFrom,
            String remoteIp,
            String receivedAt,
            long sizeBytes,
            List<MessageAttachment> attachments) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record CreateMailboxRequest(String name, Integer retentionDays, String groupId) {
        public static CreateMailboxRequest named(String name) {
            return new CreateMailboxRequest(name, null, null);
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record SendRequest(
            String from,
            String to,
            String cc,
            String bcc,
            String replyTo,
            String subject,
            String textBody,
            String htmlBody) {
        public static SendRequest text(String from, String to, String subject, String textBody) {
            return new SendRequest(from, to, null, null, null, subject, textBody, null);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SendResult(String outboundSendId, String messageId, String status) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TotpCode(String code, String expiresAt, int expiresInSeconds) {}

    /** Filters for {@link MailcatchrClient#awaitMessage}. All optional, case-insensitive substring matches. */
    public record AwaitMessageOptions(String to, String subject, String from, String since, int timeoutSeconds) {
        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private String to;
            private String subject;
            private String from;
            private String since;
            private int timeoutSeconds = 30;

            public Builder to(String v) { this.to = v; return this; }
            public Builder subject(String v) { this.subject = v; return this; }
            public Builder from(String v) { this.from = v; return this; }
            /** ISO 8601; messages received at or after this point are eligible. */
            public Builder since(String v) { this.since = v; return this; }
            /** Seconds to long-poll, 1 to 60. */
            public Builder timeoutSeconds(int v) { this.timeoutSeconds = v; return this; }

            public AwaitMessageOptions build() {
                return new AwaitMessageOptions(to, subject, from, since, timeoutSeconds);
            }
        }
    }

    /** Paging for {@link MailcatchrClient#listMessages}. */
    public record ListMessagesOptions(@JsonProperty("limit") Integer limit, @JsonProperty("before") String before) {
        public static ListMessagesOptions none() {
            return new ListMessagesOptions(null, null);
        }
    }
}
