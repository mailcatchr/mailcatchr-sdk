# mailcatchr (PHP)

Client for the [mailcatchr](https://mailcatchr.com/) API. PHP 8.1+, ext-curl, no other dependencies.

```bash
composer require --dev mailcatchr/mailcatchr
```

```php
$mc = new \Mailcatchr\Client(getenv('MAILCATCHR_API_KEY'));

$summary = $mc->messages->waitFor($mailboxId, to: $address, subject: 'Reset your password', timeoutSeconds: 30);
if ($summary === null) { throw new RuntimeException('the reset email did not arrive'); }
$message = $mc->messages->get($mailboxId, $summary->id);
```

Errors throw `Mailcatchr\ApiException` with `$status` and `$body`. `waitFor` returns `null` on timeout. See https://docs.mailcatchr.com/reference/sdks/.

Tests: `composer install && composer test`.
