<?php

declare(strict_types=1);

namespace Mailcatchr;

final class MessageAttachment
{
    public function __construct(
        public readonly string $id,
        public readonly string $filename,
        public readonly string $contentType,
        public readonly ?string $contentId,
        public readonly bool $isInline,
        public readonly int $sizeBytes,
        public readonly string $virusScanStatus,
    ) {}

    public static function fromArray(array $d): self
    {
        return new self($d['id'], $d['filename'], $d['contentType'], $d['contentId'] ?? null, $d['isInline'], $d['sizeBytes'],
            (string) $d['virusScanStatus']);
    }
}
