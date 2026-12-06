<?php

declare(strict_types=1);

namespace Mailcatchr;

final class TotpCode
{
    public function __construct(public readonly string $code, public readonly string $expiresAt, public readonly int $expiresInSeconds) {}

    public static function fromArray(array $d): self
    {
        return new self($d['code'], $d['expiresAt'], $d['expiresInSeconds']);
    }
}
