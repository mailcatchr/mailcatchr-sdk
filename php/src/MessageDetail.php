<?php

declare(strict_types=1);

namespace Mailcatchr;

final class MessageDetail
{
    /** @param MessageAttachment[] $attachments */
    public function __construct(
        public readonly string $id,
        public readonly string $from,
        public readonly string $to,
        public readonly ?string $cc,
        public readonly ?string $bcc,
        public readonly ?string $replyTo,
        public readonly string $subject,
        public readonly ?string $textBody,
        public readonly ?string $htmlBody,
        public readonly ?string $headersJson,
        public readonly ?string $spfResult,
        public readonly ?string $envelopeFrom,
        public readonly ?string $remoteIp,
        public readonly string $receivedAt,
        public readonly int $sizeBytes,
        public readonly array $attachments,
    ) {}

    public static function fromArray(array $d): self
    {
        return new self($d['id'], $d['from'], $d['to'], $d['cc'] ?? null, $d['bcc'] ?? null, $d['replyTo'] ?? null, $d['subject'],
            $d['textBody'] ?? null, $d['htmlBody'] ?? null, $d['headersJson'] ?? null, $d['spfResult'] ?? null,
            $d['envelopeFrom'] ?? null, $d['remoteIp'] ?? null, $d['receivedAt'], $d['sizeBytes'],
            array_map(fn (array $a) => MessageAttachment::fromArray($a), $d['attachments'] ?? []));
    }
}
