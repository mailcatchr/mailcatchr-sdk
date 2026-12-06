<?php

declare(strict_types=1);

namespace Mailcatchr;

final class MessageSummary
{
    public function __construct(
        public readonly string $id,
        public readonly string $from,
        public readonly string $to,
        public readonly string $subject,
        public readonly string $receivedAt,
        public readonly int $sizeBytes,
        public readonly int $attachmentCount,
    ) {}

    public static function fromArray(array $d): self
    {
        return new self($d['id'], $d['from'], $d['to'], $d['subject'], $d['receivedAt'], $d['sizeBytes'], $d['attachmentCount']);
    }
}
