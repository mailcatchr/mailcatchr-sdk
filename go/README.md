# mailcatchr (Go)

Client for the [mailcatchr](https://mailcatchr.com/) API. Standard library only; Go 1.22+.

```bash
go get github.com/mailcatchr/mailcatchr-sdk/go
```

```go
import mailcatchr "github.com/mailcatchr/mailcatchr-sdk/go"

mc := mailcatchr.New(os.Getenv("MAILCATCHR_API_KEY"))

summary, err := mc.AwaitMessage(ctx, mailboxID, mailcatchr.AwaitOptions{To: address, Subject: "Reset your password", TimeoutSeconds: 30})
if err != nil { t.Fatal(err) }
if summary == nil { t.Fatal("the reset email did not arrive") }
msg, err := mc.GetMessage(ctx, mailboxID, summary.ID)
```

Errors from the API are `*mailcatchr.APIError` with `Status` and `Body`. `AwaitMessage` returns `nil, nil` on timeout. See https://docs.mailcatchr.com/reference/sdks/.

Tests: `go test ./...`.
