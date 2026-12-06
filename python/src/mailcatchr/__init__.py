"""Client for the mailcatchr API."""

from .client import (
    Client,
    CreateMailboxRequest,
    Mailbox,
    MailcatchrApiError,
    MessageAttachment,
    MessageDetail,
    MessageSummary,
    SendRequest,
    SendResult,
    TotpCode,
)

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

__version__ = "1.0.1"
