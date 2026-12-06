<?php

declare(strict_types=1);

namespace Mailcatchr;

final class SendResult
{
    public function __construct(public readonly string $outboundSendId, public readonly string $messageId, public readonly string $status) {}

    public static function fromArray(array $d): self
    {
        return new self($d['outboundSendId'], $d['messageId'], $d['status']);
    }
}
