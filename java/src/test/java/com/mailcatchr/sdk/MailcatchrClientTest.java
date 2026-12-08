package com.mailcatchr.sdk;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mailcatchr.sdk.Models.AwaitMessageOptions;
import com.mailcatchr.sdk.Models.CreateMailboxRequest;
import com.mailcatchr.sdk.Models.ListMessagesOptions;
import com.mailcatchr.sdk.Models.SendRequest;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MailcatchrClientTest {
    private record Seen(String method, String path, Map<String, String> headers, String body) {}

    private HttpServer server;
    private final Map<String, int[]> statuses = new HashMap<>();
    private final Map<String, String> payloads = new HashMap<>();
    private final Map<String, byte[]> files = new HashMap<>();
    private final List<Seen> seen = new ArrayList<>();
    private MailcatchrClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            var path = exchange.getRequestURI().getPath();
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            var headers = new HashMap<String, String>();
            exchange.getRequestHeaders().forEach((k, v) -> headers.put(k, v.get(0)));
            seen.add(new Seen(exchange.getRequestMethod(), exchange.getRequestURI().toString(), headers, body));
            var key = exchange.getRequestMethod() + " " + path;
            int status = statuses.containsKey(key) ? statuses.get(key)[0] : 404;
            var payload = payloads.getOrDefault(key, "");
            var bytes = files.containsKey(key) ? files.get(key) : payload.getBytes(StandardCharsets.UTF_8);
            if (bytes.length == 0) {
                exchange.sendResponseHeaders(status, -1);
            } else {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        client = MailcatchrClient.builder("mc_live_test").baseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/").build();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void route(String method, String path, int status, String json) {
        statuses.put(method + " " + path, new int[] {status});
        payloads.put(method + " " + path, json);
    }

    private Seen last() {
        return seen.get(seen.size() - 1);
    }

    @Test
    void requiresAnApiKey() {
        assertThrows(IllegalArgumentException.class, () -> MailcatchrClient.builder(" "));
    }

    @Test
    void listsMailboxesWithBearerAndUserAgent() {
        route("GET", "/v1/mailboxes", 200, """
            [{"id":"m1","workspaceId":"w1","groupId":null,"name":"ci","subdomain":"k7m2x9qd","retentionDays":3,
              "outboundEnabled":false,"dailyInboundUsed":2,"createdAt":"2026-09-20T00:00:00+00:00","futureField":1}]""");

        var boxes = client.listMailboxes();

        assertEquals("k7m2x9qd", boxes.get(0).subdomain());
        assertEquals("Bearer mc_live_test", last().headers().get("Authorization"));
        assertTrue(last().headers().get("User-agent").startsWith("mailcatchr-sdk-java/"));
    }

    @Test
    void createsAMailboxWithCamelCaseBody() {
        route("POST", "/v1/workspaces/w1/mailboxes/", 201, """
            {"id":"m2","workspaceId":"w1","groupId":null,"name":"pr-1842","subdomain":"pr-1842","retentionDays":7,
             "outboundEnabled":false,"dailyInboundUsed":0,"createdAt":"2026-09-20T00:00:00+00:00"}""");

        var box = client.createMailbox("w1", new CreateMailboxRequest("pr-1842", 7, null));

        assertEquals("m2", box.id());
        assertEquals("{\"name\":\"pr-1842\",\"retentionDays\":7,\"groupId\":null}", last().body());
    }

    @Test
    void awaitMessageReturnsSummaryAndSendsFilters() {
        route("GET", "/v1/mailboxes/m1/messages/await", 200, """
            {"id":"x1","from":"noreply@acme.dev","to":"alice@k7m2x9qd.mailcatchr.com","subject":"Reset your password",
             "receivedAt":"2026-09-20T00:00:01+00:00","sizeBytes":812,"attachmentCount":0}""");

        var summary = client.awaitMessage("m1", AwaitMessageOptions.builder()
                .to("alice@k7m2x9qd.mailcatchr.com").subject("Reset").timeoutSeconds(5).build());

        assertTrue(summary.isPresent());
        assertEquals("Reset your password", summary.get().subject());
        var path = last().path();
        assertTrue(path.startsWith("/v1/mailboxes/m1/messages/await?"));
        assertTrue(path.contains("to=alice%40k7m2x9qd.mailcatchr.com") && path.contains("subject=Reset") && path.contains("timeout=5"));
        assertFalse(path.contains("from=") || path.contains("since="));
    }

    @Test
    void awaitMessageIsEmptyOn204() {
        route("GET", "/v1/mailboxes/m1/messages/await", 204, "");

        assertTrue(client.awaitMessage("m1", AwaitMessageOptions.builder().timeoutSeconds(1).build()).isEmpty());
    }

    @Test
    void getMessageMapsDetailAndAttachments() {
        route("GET", "/v1/mailboxes/m1/messages/x1", 200, """
            {"id":"x1","from":"a@b","to":"c@d","cc":null,"bcc":null,"replyTo":null,"subject":"s","textBody":"hello",
             "htmlBody":null,"headersJson":"{}","spfResult":"pass","envelopeFrom":"a@b","remoteIp":"10.0.0.1",
             "receivedAt":"2026-09-20T00:00:00+00:00","sizeBytes":10,
             "attachments":[{"id":"att","filename":"f.pdf","contentType":"application/pdf","contentId":null,
                             "isInline":false,"sizeBytes":5,"virusScanStatus":"Clean"}]}""");

        var message = client.getMessage("m1", "x1");

        assertEquals("hello", message.textBody());
        assertEquals("f.pdf", message.attachments().get(0).filename());
    }

    @Test
    void listMessagesPassesPaging() {
        route("GET", "/v1/mailboxes/m1/messages", 200, "[]");

        client.listMessages("m1", new ListMessagesOptions(20, "x9"));

        assertEquals("/v1/mailboxes/m1/messages?limit=20&before=x9", last().path());
    }

    @Test
    void sendPostsTheExpectedBody() {
        route("POST", "/v1/mailboxes/m1/send", 202, "{\"outboundSendId\":\"o1\",\"messageId\":\"x2\",\"status\":\"queued\"}");

        var result = client.send("m1", SendRequest.text("noreply@k7m2x9qd.send.mailcatchr.com", "qa@k7m2x9qd.mailcatchr.com", "Hi", "Hello"));

        assertEquals("queued", result.status());
        assertTrue(last().body().contains("\"from\":\"noreply@k7m2x9qd.send.mailcatchr.com\"") && last().body().contains("\"htmlBody\":null"));
    }

    @Test
    void totpCode() {
        route("GET", "/v1/totp/t1/code", 200, "{\"code\":\"482910\",\"expiresAt\":\"2026-09-20T00:00:30+00:00\",\"expiresInSeconds\":18}");

        assertEquals("482910", client.totpCode("t1").code());
    }

    @Test
    void downloadAttachmentReturnsTheBytesUntouched() {
        var data = new byte[] {0x25, 0x50, 0x44, 0x46, 0x00, (byte) 0xFF, (byte) 0xFE, 0x0A};
        statuses.put("GET /v1/mailboxes/m1/messages/msg1/attachments/a1", new int[] {200});
        files.put("GET /v1/mailboxes/m1/messages/msg1/attachments/a1", data);

        assertArrayEquals(data, client.downloadAttachment("m1", "msg1", "a1"));
        assertEquals("Bearer mc_live_test", last().headers().get("Authorization"));
    }

    @Test
    void downloadOfAnInfectedAttachmentIsA403WithTheError() {
        route("GET", "/v1/mailboxes/m1/messages/msg1/attachments/a1", 403, "{\"error\":\"attachment_infected\"}");

        var err = assertThrows(MailcatchrApiException.class, () -> client.downloadAttachment("m1", "msg1", "a1"));

        assertEquals(403, err.status());
        assertEquals(Map.of("error", "attachment_infected"), err.body());
    }

    @Test
    void downloadOfAMissingAttachmentIsA404() {
        var err = assertThrows(MailcatchrApiException.class, () -> client.downloadAttachment("m1", "msg1", "nope"));

        assertEquals(404, err.status());
    }

    @Test
    void errorsCarryStatusAndParsedBody() {
        route("POST", "/v1/workspaces/w1/mailboxes/", 409, "{\"error\":\"plan_max_mailboxes_reached\",\"limit\":1}");

        var err = assertThrows(MailcatchrApiException.class, () -> client.createMailbox("w1", CreateMailboxRequest.named("second")));

        assertEquals(409, err.status());
        assertEquals(Map.of("error", "plan_max_mailboxes_reached", "limit", 1), err.body());
    }

    @Test
    void aBare404IsAnApiErrorWithNoBody() {
        var err = assertThrows(MailcatchrApiException.class, () -> client.totpCode("nope"));

        assertEquals(404, err.status());
        assertNull(err.body());
    }

    @Test
    void queryDropsEmptyValues() {
        var params = new LinkedHashMap<String, Object>();
        params.put("a", "x y");
        params.put("b", null);
        params.put("c", "");
        params.put("d", 0);
        assertEquals("?a=x+y&d=0", MailcatchrClient.query(params));
        assertEquals("", MailcatchrClient.query(Map.of()));
    }

    @Test
    void parseErrorBody() {
        assertNull(MailcatchrClient.parseErrorBody(""));
        assertEquals(Map.of("error", "x"), MailcatchrClient.parseErrorBody("{\"error\":\"x\"}"));
        assertEquals("Bad gateway", MailcatchrClient.parseErrorBody("Bad gateway"));
    }
}
