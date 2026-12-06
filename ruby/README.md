# mailcatchr (Ruby)

Client for the [mailcatchr](https://mailcatchr.com/) API. Standard library only; Ruby 3.0+.

```ruby
gem "mailcatchr"
```

```ruby
mc = Mailcatchr::Client.new(api_key: ENV.fetch("MAILCATCHR_API_KEY"))

summary = mc.messages.wait_for(mailbox_id, to: address, subject: "Reset your password", timeout_seconds: 30)
raise "the reset email did not arrive" if summary.nil?
message = mc.messages.get(mailbox_id, summary.id)
```

Errors raise `Mailcatchr::ApiError` with `status` and `body`. `wait_for` returns `nil` on timeout. See https://docs.mailcatchr.com/reference/sdks/.

Tests: `ruby -Ilib -Itest test/client_test.rb`.
