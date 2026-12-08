package com.mailcatchr.sdk;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailcatchr.sdk.Models.AwaitMessageOptions;
import com.mailcatchr.sdk.Models.CreateMailboxRequest;
import com.mailcatchr.sdk.Models.ListMessagesOptions;
import com.mailcatchr.sdk.Models.Mailbox;
import com.mailcatchr.sdk.Models.MessageDetail;
import com.mailcatchr.sdk.Models.MessageSummary;
import com.mailcatchr.sdk.Models.SendRequest;
import com.mailcatchr.sdk.Models.SendResult;
import com.mailcatchr.sdk.Models.TotpCode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;

/**
 * Hand-written client over the mailcatchr v1 public API, mirroring the
 * TypeScript SDK: mailboxes (list, create), messages (list, get, await),
 * send, and TOTP codes. Built on the JDK's {@link HttpClient}.
 */
public final class MailcatchrClient {
    public static final String DEFAULT_BASE_URL = "https://api.mailcatchr.com";
    static final String USER_AGENT = "mailcatchr-sdk-java/1.1.0";

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final String apiKey;
    private final String baseUrl;
    private final HttpClient http;
    private final Duration timeout;

    private MailcatchrClient(Builder b) {
        this.apiKey = b.apiKey;
        this.baseUrl = b.baseUrl.replaceAll("/+$", "");
        this.http = b.httpClient != null ? b.httpClient : HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.timeout = b.timeout;
    }

    public static Builder builder(String apiKey) {
        return new Builder(apiKey);
    }

    public static final class Builder {
        private final String apiKey;
        private String baseUrl = DEFAULT_BASE_URL;
        private HttpClient httpClient;
        private Duration timeout = Duration.ofSeconds(30);

        private Builder(String apiKey) {
            if (apiKey == null || apiKey.isBlank()) {
                throw new IllegalArgumentException("apiKey is required");
            }
            this.apiKey = apiKey;
        }

        public Builder baseUrl(String v) { this.baseUrl = Objects.requireNonNull(v); return this; }
        public Builder httpClient(HttpClient v) { this.httpClient = v; return this; }
        /** Per-request timeout for everything except {@code awaitMessage}, which derives its own. */
        public Builder timeout(Duration v) { this.timeout = Objects.requireNonNull(v); return this; }

        public MailcatchrClient build() {
            return new MailcatchrClient(this);
        }
    }

    // ---- Mailboxes ---------------------------------------------------------

    /** Every mailbox the key can read. */
    public List<Mailbox> listMailboxes() {
        return request("GET", "/v1/mailboxes", null, timeout, new TypeReference<List<Mailbox>>() {});
    }

    public Mailbox createMailbox(String workspaceId, CreateMailboxRequest req) {
        return request("POST", "/v1/workspaces/" + workspaceId + "/mailboxes/", req, timeout, new TypeReference<Mailbox>() {});
    }

    // ---- Messages ----------------------------------------------------------

    public List<MessageSummary> listMessages(String mailboxId, ListMessagesOptions opts) {
        var q = new LinkedHashMap<String, Object>();
        q.put("limit", opts.limit());
        q.put("before", opts.before());
        return request("GET", "/v1/mailboxes/" + mailboxId + "/messages" + query(q), null, timeout, new TypeReference<List<MessageSummary>>() {});
    }

    public MessageDetail getMessage(String mailboxId, String messageId) {
        return request("GET", "/v1/mailboxes/" + mailboxId + "/messages/" + messageId, null, timeout, new TypeReference<MessageDetail>() {});
    }

    /**
     * Downloads one attachment's bytes. The attachment id comes from the message's attachments. An attachment the
     * virus scan flagged is refused with a 403.
     */
    public byte[] downloadAttachment(String mailboxId, String messageId, String attachmentId) {
        var path = "/v1/mailboxes/" + mailboxId + "/messages/" + messageId + "/attachments/" + attachmentId;
        try {
            var request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                throw new MailcatchrApiException(status, parseErrorBody(new String(response.body(), StandardCharsets.UTF_8)));
            }
            return response.body();
        } catch (IOException e) {
            throw new MailcatchrIoException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MailcatchrIoException(e);
        }
    }

    /** Long-polls until a message matching every filter arrives. Empty when the server's timeout fires first. */
    public Optional<MessageSummary> awaitMessage(String mailboxId, AwaitMessageOptions opts) {
        var q = new LinkedHashMap<String, Object>();
        q.put("subject", opts.subject());
        q.put("from", opts.from());
        q.put("to", opts.to());
        q.put("since", opts.since());
        q.put("timeout", opts.timeoutSeconds());
        // The server holds the connection for up to timeoutSeconds; leave headroom for the round trip.
        var perCall = Duration.ofSeconds(opts.timeoutSeconds() + 15L);
        var summary = request("GET", "/v1/mailboxes/" + mailboxId + "/messages/await" + query(q), null, perCall, new TypeReference<MessageSummary>() {});
        return Optional.ofNullable(summary);
    }

    // ---- Outbound ----------------------------------------------------------

    /** Queues an outbound email from the mailbox. */
    public SendResult send(String mailboxId, SendRequest req) {
        return request("POST", "/v1/mailboxes/" + mailboxId + "/send", req, timeout, new TypeReference<SendResult>() {});
    }

    // ---- TOTP --------------------------------------------------------------

    /** The current code for a stored authenticator. */
    public TotpCode totpCode(String totpId) {
        return request("GET", "/v1/totp/" + totpId + "/code", null, timeout, new TypeReference<TotpCode>() {});
    }

    // ---- Transport ---------------------------------------------------------

    private <T> T request(String method, String path, Object body, Duration perCall, TypeReference<T> type) {
        try {
            var builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(perCall)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", USER_AGENT);
            var publisher = body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body), StandardCharsets.UTF_8);
            var response = http.send(builder.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status == 204) {
                return null;
            }
            if (status < 200 || status >= 300) {
                throw new MailcatchrApiException(status, parseErrorBody(response.body()));
            }
            if (response.body() == null || response.body().isEmpty()) {
                return null;
            }
            return JSON.readValue(response.body(), type);
        } catch (IOException e) {
            throw new MailcatchrIoException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MailcatchrIoException(e);
        }
    }

    /** JSON when it parses, the text otherwise, null when empty. */
    static Object parseErrorBody(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return JSON.readValue(raw, Object.class);
        } catch (IOException e) {
            return raw;
        }
    }

    /** Query string for the params, dropping null and empty values; "" when nothing remains. */
    static String query(Map<String, Object> params) {
        var joiner = new StringJoiner("&");
        params.forEach((k, v) -> {
            if (v != null && !v.toString().isEmpty()) {
                joiner.add(encode(k) + "=" + encode(v.toString()));
            }
        });
        var qs = joiner.toString();
        return qs.isEmpty() ? "" : "?" + qs;
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    /** A transport failure: connection refused, timeout, interrupted. */
    public static final class MailcatchrIoException extends RuntimeException {
        MailcatchrIoException(Exception cause) {
            super(cause.getMessage(), cause);
        }
    }
}
