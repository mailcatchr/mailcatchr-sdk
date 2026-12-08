import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

import pytest

from mailcatchr import Client, CreateMailboxRequest, MailcatchrApiError, SendRequest
from mailcatchr.client import build_query, parse_error_body


class Recorder(BaseHTTPRequestHandler):
    """Serves canned responses keyed by method + path and records what it saw."""

    routes = {}
    seen = []

    def _handle(self):
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length else b""
        Recorder.seen.append({"method": self.command, "path": self.path, "headers": dict(self.headers), "body": body})
        status, payload = Recorder.routes.get((self.command, self.path.split("?")[0]), (404, b""))
        self.send_response(status)
        if payload:
            self.send_header("Content-Type", "application/json")
        self.end_headers()
        if payload:
            self.wfile.write(payload)

    do_GET = _handle
    do_POST = _handle

    def log_message(self, *_):
        pass


@pytest.fixture
def server():
    Recorder.routes = {}
    Recorder.seen = []
    httpd = HTTPServer(("127.0.0.1", 0), Recorder)
    thread = threading.Thread(target=httpd.serve_forever, daemon=True)
    thread.start()
    yield httpd
    httpd.shutdown()


@pytest.fixture
def client(server):
    return Client(api_key="mc_live_test", base_url=f"http://127.0.0.1:{server.server_port}/")


def route(method, path, status, payload=None):
    Recorder.routes[(method, path)] = (status, json.dumps(payload).encode() if payload is not None else b"")


def test_requires_an_api_key():
    with pytest.raises(ValueError):
        Client(api_key="")


def test_lists_mailboxes_with_bearer_and_user_agent(client):
    route("GET", "/v1/mailboxes", 200, [
        {"id": "m1", "workspaceId": "w1", "groupId": None, "name": "ci", "subdomain": "k7m2x9qd",
         "retentionDays": 3, "outboundEnabled": False, "dailyInboundUsed": 2, "createdAt": "2026-09-20T00:00:00+00:00"},
    ])

    boxes = client.mailboxes.list()

    assert [b.subdomain for b in boxes] == ["k7m2x9qd"]
    headers = Recorder.seen[-1]["headers"]
    assert headers["Authorization"] == "Bearer mc_live_test"
    assert headers["User-Agent"].startswith("mailcatchr-sdk-python/")


def test_creates_a_mailbox_with_camel_case_body(client):
    route("POST", "/v1/workspaces/w1/mailboxes/", 201, {
        "id": "m2", "workspaceId": "w1", "groupId": None, "name": "pr-1842", "subdomain": "pr-1842",
        "retentionDays": 7, "outboundEnabled": False, "dailyInboundUsed": 0, "createdAt": "2026-09-20T00:00:00+00:00"})

    box = client.mailboxes.create("w1", CreateMailboxRequest(name="pr-1842", retention_days=7))

    assert box.id == "m2"
    assert json.loads(Recorder.seen[-1]["body"]) == {"name": "pr-1842", "retentionDays": 7, "groupId": None}


def test_wait_for_returns_summary_and_sends_filters(client):
    route("GET", "/v1/mailboxes/m1/messages/await", 200, {
        "id": "x1", "from": "noreply@acme.dev", "to": "alice@k7m2x9qd.mailcatchr.com", "subject": "Reset your password",
        "receivedAt": "2026-09-20T00:00:01+00:00", "sizeBytes": 812, "attachmentCount": 0})

    summary = client.messages.wait_for("m1", to="alice@k7m2x9qd.mailcatchr.com", subject="Reset", timeout_seconds=5)

    assert summary is not None and summary.subject == "Reset your password"
    assert summary.from_ == "noreply@acme.dev"
    path = Recorder.seen[-1]["path"]
    assert path.startswith("/v1/mailboxes/m1/messages/await?")
    assert "to=alice%40k7m2x9qd.mailcatchr.com" in path and "subject=Reset" in path and "timeout=5" in path
    assert "from=" not in path and "since=" not in path


def test_wait_for_returns_none_on_204(client):
    route("GET", "/v1/mailboxes/m1/messages/await", 204)

    assert client.messages.wait_for("m1", to="nobody@k7m2x9qd.mailcatchr.com", timeout_seconds=1) is None


def test_get_message_maps_detail_and_attachments(client):
    route("GET", "/v1/mailboxes/m1/messages/x1", 200, {
        "id": "x1", "from": "a@b", "to": "c@d", "cc": None, "bcc": None, "replyTo": None, "subject": "s",
        "textBody": "hello", "htmlBody": None, "headersJson": "{}", "spfResult": "pass", "envelopeFrom": "a@b",
        "remoteIp": "10.0.0.1", "receivedAt": "2026-09-20T00:00:00+00:00", "sizeBytes": 10,
        "attachments": [{"id": "att", "filename": "f.pdf", "contentType": "application/pdf", "contentId": None,
                          "isInline": False, "sizeBytes": 5, "virusScanStatus": "Clean"}]})

    message = client.messages.get("m1", "x1")

    assert message.text_body == "hello"
    assert message.attachments[0].filename == "f.pdf"


def test_send_posts_the_expected_body(client):
    route("POST", "/v1/mailboxes/m1/send", 202, {"outboundSendId": "o1", "messageId": "x2", "status": "queued"})

    result = client.send("m1", SendRequest(from_="noreply@k7m2x9qd.send.mailcatchr.com", to="qa@k7m2x9qd.mailcatchr.com", subject="Hi", text_body="Hello"))

    assert result.status == "queued"
    sent = json.loads(Recorder.seen[-1]["body"])
    assert sent["from"] == "noreply@k7m2x9qd.send.mailcatchr.com" and sent["textBody"] == "Hello" and sent["htmlBody"] is None


def test_totp_code(client):
    route("GET", "/v1/totp/t1/code", 200, {"code": "482910", "expiresAt": "2026-09-20T00:00:30+00:00", "expiresInSeconds": 18})

    assert client.totps.code("t1").code == "482910"


def test_download_attachment_returns_the_bytes_untouched(client):
    data = bytes([0x25, 0x50, 0x44, 0x46, 0x00, 0xFF, 0xFE, 0x0A])
    Recorder.routes[("GET", "/v1/mailboxes/m1/messages/msg1/attachments/a1")] = (200, data)

    assert client.messages.download_attachment("m1", "msg1", "a1") == data
    assert Recorder.seen[-1]["headers"]["Authorization"] == "Bearer mc_live_test"


def test_download_of_an_infected_attachment_is_a_403_with_the_error(client):
    route("GET", "/v1/mailboxes/m1/messages/msg1/attachments/a1", 403, {"error": "attachment_infected"})

    with pytest.raises(MailcatchrApiError) as err:
        client.messages.download_attachment("m1", "msg1", "a1")

    assert err.value.status == 403
    assert err.value.body == {"error": "attachment_infected"}


def test_download_of_a_missing_attachment_is_a_404(client):
    with pytest.raises(MailcatchrApiError) as err:
        client.messages.download_attachment("m1", "msg1", "nope")

    assert err.value.status == 404


def test_errors_carry_status_and_parsed_body(client):
    route("POST", "/v1/workspaces/w1/mailboxes/", 409, {"error": "plan_max_mailboxes_reached", "limit": 1})

    with pytest.raises(MailcatchrApiError) as err:
        client.mailboxes.create("w1", CreateMailboxRequest(name="second"))

    assert err.value.status == 409
    assert err.value.body == {"error": "plan_max_mailboxes_reached", "limit": 1}


def test_a_bare_404_is_an_api_error_with_no_body(client):
    with pytest.raises(MailcatchrApiError) as err:
        client.totps.code("nope")

    assert err.value.status == 404
    assert err.value.body is None


def test_build_query_drops_empty_values():
    assert build_query({"a": "x y", "b": None, "c": "", "d": 0}) == "?a=x+y&d=0"
    assert build_query({"a": None}) == ""


def test_parse_error_body():
    assert parse_error_body(b"") is None
    assert parse_error_body(b'{"error":"x"}') == {"error": "x"}
    assert parse_error_body(b"Bad gateway") == "Bad gateway"
