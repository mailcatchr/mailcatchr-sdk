<?php

declare(strict_types=1);

namespace Mailcatchr;

final class Mailbox
{
    public function __construct(
        public readonly string $id,
        public readonly string $workspaceId,
        public readonly ?string $groupId,
        public readonly string $name,
        public readonly string $subdomain,
        public readonly int $retentionDays,
        public readonly bool $outboundEnabled,
        public readonly int $dailyInboundUsed,
        public readonly string $createdAt,
    ) {}

    public static function fromArray(array $d): self
    {
        return new self($d['id'], $d['workspaceId'], $d['groupId'] ?? null, $d['name'], $d['subdomain'], $d['retentionDays'],
            $d['outboundEnabled'], $d['dailyInboundUsed'], $d['createdAt']);
    }
}
