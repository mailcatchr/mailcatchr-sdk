<?php

declare(strict_types=1);

namespace Mailcatchr;

final class Mailboxes
{
    public function __construct(private readonly Transport $t) {}

    /** @return Mailbox[] Every mailbox the key can read. */
    public function list(): array
    {
        return array_map(fn (array $m) => Mailbox::fromArray($m), $this->t->request('GET', '/v1/mailboxes'));
    }

    public function create(string $workspaceId, string $name, ?int $retentionDays = null, ?string $groupId = null): Mailbox
    {
        $body = ['name' => $name, 'retentionDays' => $retentionDays, 'groupId' => $groupId];
        return Mailbox::fromArray($this->t->request('POST', "/v1/workspaces/{$workspaceId}/mailboxes/", $body));
    }
}
