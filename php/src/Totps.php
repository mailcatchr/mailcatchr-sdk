<?php

declare(strict_types=1);

namespace Mailcatchr;

final class Totps
{
    public function __construct(private readonly Transport $t) {}

    /** The current code for a stored authenticator. */
    public function code(string $totpId): TotpCode
    {
        return TotpCode::fromArray($this->t->request('GET', "/v1/totp/{$totpId}/code"));
    }
}
