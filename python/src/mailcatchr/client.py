"""Hand-written client over the mailcatchr v1 public API.

Mirrors the TypeScript SDK surface: mailboxes (list, create), messages
(list, get, wait_for), send, and TOTP codes. Standard library only so it
drops into any test suite without a dependency to negotiate.
"""

from __future__ import annotations

import json
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from typing import Any, Callable, Dict, List, Optional, Tuple

__all__ = [
    "Client",
    "CreateMailboxRequest",
    "Mailbox",
    "MailcatchrApiError",
    "MessageAttachment",
    "MessageDetail",
    "MessageSummary",
    "SendRequest",
    "SendResult",
    "TotpCode",
]

DEFAULT_BASE_URL = "https://api.mailcatchr.com"
USER_AGENT = "mailcatchr-sdk-python/1.1.0"


class MailcatchrApiError(Exception):
    """A non-2xx answer from the API. `status` is the HTTP code; `body` is the parsed JSON, raw text, or None."""

    def __init__(self, status: int, body: Any) -> None:
        super().__init__(f"mailcatchr API {status}")
        self.status = status
        self.body = body


@dataclass(frozen=True)
class Mailbox:
    id: str
    workspace_id: str
    group_id: Optional[str]
    name: str
    subdomain: str
    retention_days: int
    outbound_enabled: bool
    daily_inbound_used: int
    created_at: str

    @classmethod
    def from_dict(cls, d: Dict[str, Any]) -> "Mailbox":
        return cls(
            id=d["id"],
            workspace_id=d["workspaceId"],
            group_id=d.get("groupId"),
            name=d["name"],
            subdomain=d["subdomain"],
            retention_days=d["retentionDays"],
            outbound_enabled=d["outboundEnabled"],
            daily_inbound_used=d["dailyInboundUsed"],
            created_at=d["createdAt"],
        )


@dataclass(frozen=True)
class MessageSummary:
    id: str
    from_: str
    to: str
    subject: str
    received_at: str
    size_bytes: int
    attachment_count: int

    @classmethod
    def from_dict(cls, d: Dict[str, Any]) -> "MessageSummary":
        return cls(
            id=d["id"],
            from_=d["from"],
            to=d["to"],
            subject=d["subject"],
            received_at=d["receivedAt"],
            size_bytes=d["sizeBytes"],
            attachment_count=d["attachmentCount"],
        )


@dataclass(frozen=True)
class MessageAttachment:
    id: str
    filename: str
    content_type: str
    content_id: Optional[str]
    is_inline: bool
    size_bytes: int
    virus_scan_status: str

    @classmethod
    def from_dict(cls, d: Dict[str, Any]) -> "MessageAttachment":
        return cls(
            id=d["id"],
            filename=d["filename"],
            content_type=d["contentType"],
            content_id=d.get("contentId"),
            is_inline=d["isInline"],
            size_bytes=d["sizeBytes"],
            virus_scan_status=str(d["virusScanStatus"]),
        )


@dataclass(frozen=True)
class MessageDetail:
    id: str
    from_: str
    to: str
    cc: Optional[str]
    bcc: Optional[str]
    reply_to: Optional[str]
    subject: str
    text_body: Optional[str]
    html_body: Optional[str]
    headers_json: Optional[str]
    spf_result: Optional[str]
    envelope_from: Optional[str]
    remote_ip: Optional[str]
    received_at: str
    size_bytes: int
    attachments: List[MessageAttachment] = field(default_factory=list)

    @classmethod
    def from_dict(cls, d: Dict[str, Any]) -> "MessageDetail":
        return cls(
            id=d["id"],
            from_=d["from"],
            to=d["to"],
            cc=d.get("cc"),
            bcc=d.get("bcc"),
            reply_to=d.get("replyTo"),
            subject=d["subject"],
            text_body=d.get("textBody"),
            html_body=d.get("htmlBody"),
            headers_json=d.get("headersJson"),
            spf_result=d.get("spfResult"),
            envelope_from=d.get("envelopeFrom"),
            remote_ip=d.get("remoteIp"),
            received_at=d["receivedAt"],
            size_bytes=d["sizeBytes"],
            attachments=[MessageAttachment.from_dict(a) for a in d.get("attachments") or []],
        )


@dataclass(frozen=True)
class CreateMailboxRequest:
    name: str
    retention_days: Optional[int] = None
    group_id: Optional[str] = None

    def to_dict(self) -> Dict[str, Any]:
        return {
            "name": self.name,
            "retentionDays": self.retention_days,
            "groupId": self.group_id,
        }


@dataclass(frozen=True)
class SendRequest:
    from_: str
    to: str
    subject: str
    text_body: Optional[str] = None
    html_body: Optional[str] = None
    cc: Optional[str] = None
    bcc: Optional[str] = None
    reply_to: Optional[str] = None

    def to_dict(self) -> Dict[str, Any]:
        return {
            "from": self.from_,
            "to": self.to,
            "cc": self.cc,
            "bcc": self.bcc,
            "replyTo": self.reply_to,
            "subject": self.subject,
            "textBody": self.text_body,
            "htmlBody": self.html_body,
        }


@dataclass(frozen=True)
class SendResult:
    outbound_send_id: str
    message_id: str
    status: str

    @classmethod
    def from_dict(cls, d: Dict[str, Any]) -> "SendResult":
        return cls(outbound_send_id=d["outboundSendId"], message_id=d["messageId"], status=d["status"])


@dataclass(frozen=True)
class TotpCode:
    code: str
    expires_at: str
    expires_in_seconds: int

    @classmethod
    def from_dict(cls, d: Dict[str, Any]) -> "TotpCode":
        return cls(code=d["code"], expires_at=d["expiresAt"], expires_in_seconds=d["expiresInSeconds"])


Opener = Callable[[urllib.request.Request, float], Any]


def _default_opener(request: urllib.request.Request, timeout: float) -> Any:
    return urllib.request.urlopen(request, timeout=timeout)


def build_query(params: Dict[str, Any]) -> str:
    """Query string for the given params, dropping None and empty values. Returns "" when nothing remains."""
    kept = {k: v for k, v in params.items() if v is not None and v != ""}
    return f"?{urllib.parse.urlencode(kept)}" if kept else ""


def parse_error_body(raw: bytes) -> Any:
    """JSON when it parses, the text otherwise, None when empty."""
    if not raw:
        return None
    text = raw.decode("utf-8", errors="replace")
    try:
        return json.loads(text)
    except ValueError:
        return text


class _Transport:
    def __init__(self, api_key: str, base_url: str, timeout: float, opener: Opener) -> None:
        self._api_key = api_key
        self._base_url = base_url.rstrip("/")
        self._timeout = timeout
        self._opener = opener

    def request(self, method: str, path: str, body: Optional[Dict[str, Any]] = None, timeout: Optional[float] = None) -> Any:
        status, raw = self._send(method, path, body, timeout, "application/json")

        if status == 204 or not raw:
            return None
        return json.loads(raw.decode("utf-8"))

    def download(self, path: str) -> bytes:
        """The response body as it was sent, for a file."""
        _, raw = self._send("GET", path, None, None, "*/*")
        return raw

    def _send(self, method: str, path: str, body: Optional[Dict[str, Any]], timeout: Optional[float], accept: str) -> Tuple[int, bytes]:
        data = json.dumps(body).encode("utf-8") if body is not None else None
        request = urllib.request.Request(
            f"{self._base_url}{path}",
            data=data,
            method=method,
            headers={
                "Authorization": f"Bearer {self._api_key}",
                "Content-Type": "application/json",
                "Accept": accept,
                "User-Agent": USER_AGENT,
            },
        )
        try:
            with self._opener(request, timeout or self._timeout) as response:
                return response.status, response.read()
        except urllib.error.HTTPError as err:
            raise MailcatchrApiError(err.code, parse_error_body(err.read())) from None


class MailboxesApi:
    def __init__(self, transport: _Transport) -> None:
        self._t = transport

    def list(self) -> List[Mailbox]:
        """Every mailbox the key can read."""
        return [Mailbox.from_dict(m) for m in self._t.request("GET", "/v1/mailboxes")]

    def create(self, workspace_id: str, request: CreateMailboxRequest) -> Mailbox:
        return Mailbox.from_dict(self._t.request("POST", f"/v1/workspaces/{workspace_id}/mailboxes/", request.to_dict()))


class MessagesApi:
    def __init__(self, transport: _Transport) -> None:
        self._t = transport

    def list(self, mailbox_id: str, limit: Optional[int] = None, before: Optional[str] = None) -> List[MessageSummary]:
        qs = build_query({"limit": limit, "before": before})
        return [MessageSummary.from_dict(m) for m in self._t.request("GET", f"/v1/mailboxes/{mailbox_id}/messages{qs}")]

    def get(self, mailbox_id: str, message_id: str) -> MessageDetail:
        return MessageDetail.from_dict(self._t.request("GET", f"/v1/mailboxes/{mailbox_id}/messages/{message_id}"))

    def download_attachment(self, mailbox_id: str, message_id: str, attachment_id: str) -> bytes:
        """One attachment's bytes. The id comes from the message's ``attachments``.

        An attachment the virus scan flagged is refused with a 403.
        """
        return self._t.download(f"/v1/mailboxes/{mailbox_id}/messages/{message_id}/attachments/{attachment_id}")

    def wait_for(
        self,
        mailbox_id: str,
        *,
        to: Optional[str] = None,
        subject: Optional[str] = None,
        from_: Optional[str] = None,
        since: Optional[str] = None,
        timeout_seconds: int = 30,
    ) -> Optional[MessageSummary]:
        """Long-polls until a message matching every filter arrives. Returns None when the server's timeout fires first."""
        qs = build_query({"subject": subject, "from": from_, "to": to, "since": since, "timeout": timeout_seconds})
        # The server holds the connection for up to timeout_seconds; leave headroom for the round trip.
        body = self._t.request("GET", f"/v1/mailboxes/{mailbox_id}/messages/await{qs}", timeout=timeout_seconds + 15)
        return MessageSummary.from_dict(body) if body is not None else None


class TotpsApi:
    def __init__(self, transport: _Transport) -> None:
        self._t = transport

    def code(self, totp_id: str) -> TotpCode:
        """The current code for a stored authenticator."""
        return TotpCode.from_dict(self._t.request("GET", f"/v1/totp/{totp_id}/code"))


class Client:
    """Entry point. `opener` replaces urllib's opener in tests."""

    def __init__(
        self,
        api_key: str,
        base_url: str = DEFAULT_BASE_URL,
        timeout: float = 30.0,
        opener: Optional[Opener] = None,
    ) -> None:
        if not api_key:
            raise ValueError("api_key is required")
        transport = _Transport(api_key, base_url, timeout, opener or _default_opener)
        self._t = transport
        self.mailboxes = MailboxesApi(transport)
        self.messages = MessagesApi(transport)
        self.totps = TotpsApi(transport)

    def send(self, mailbox_id: str, request: SendRequest) -> SendResult:
        """Queues an outbound email from the mailbox."""
        return SendResult.from_dict(self._t.request("POST", f"/v1/mailboxes/{mailbox_id}/send", request.to_dict()))
