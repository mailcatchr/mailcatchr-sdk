# mailcatchr (Python)

Client for the [mailcatchr](https://mailcatchr.com/) API. Standard library only; Python 3.9+.

```bash
pip install mailcatchr
```

```python
from mailcatchr import Client

mc = Client(api_key=os.environ["MAILCATCHR_API_KEY"])

summary = mc.messages.wait_for(mailbox_id, to=address, subject="Reset your password", timeout_seconds=30)
assert summary is not None, "the reset email did not arrive"
message = mc.messages.get(mailbox_id, summary.id)
print(message.text_body)
```

Errors raise `MailcatchrApiError` with `.status` and `.body`. `wait_for` returns `None` on timeout. See https://docs.mailcatchr.com/reference/sdks/.

Tests: `pip install pytest && pytest` from this directory.
