<?php

declare(strict_types=1);

namespace Mailcatchr;

/** A non-2xx answer from the API. `$body` is the decoded JSON, the raw text, or null. */
final class ApiException extends \RuntimeException
{
    public function __construct(public readonly int $status, public readonly mixed $body)
    {
        parent::__construct("mailcatchr API {$status}", $status);
    }
}
