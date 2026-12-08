<?php

declare(strict_types=1);

namespace Mailcatchr;

final class Messages
{
    public function __construct(private readonly Transport $t) {}

    /** @return MessageSummary[] */
    public function list(string $mailboxId, ?int $limit = null, ?string $before = null): array
    {
        $qs = Client::buildQuery(['limit' => $limit, 'before' => $before]);
        return array_map(fn (array $m) => MessageSummary::fromArray($m), $this->t->request('GET', "/v1/mailboxes/{$mailboxId}/messages{$qs}"));
    }

    public function get(string $mailboxId, string $messageId): MessageDetail
    {
        return MessageDetail::fromArray($this->t->request('GET', "/v1/mailboxes/{$mailboxId}/messages/{$messageId}"));
    }

    /**
     * One attachment's bytes. The id comes from the message's attachments. An attachment the virus scan flagged is
     * refused with a 403.
     */
    public function downloadAttachment(string $mailboxId, string $messageId, string $attachmentId): string
    {
        return $this->t->download("/v1/mailboxes/{$mailboxId}/messages/{$messageId}/attachments/{$attachmentId}");
    }

    /** Long-polls until a message matching every filter arrives. Returns null when the server's timeout fires first. */
    public function waitFor(
        string $mailboxId,
        ?string $to = null,
        ?string $subject = null,
        ?string $from = null,
        ?string $since = null,
        int $timeoutSeconds = 30,
    ): ?MessageSummary {
        $qs = Client::buildQuery(['subject' => $subject, 'from' => $from, 'to' => $to, 'since' => $since, 'timeout' => $timeoutSeconds]);
        // The server holds the connection for up to timeoutSeconds; leave headroom for the round trip.
        $body = $this->t->request('GET', "/v1/mailboxes/{$mailboxId}/messages/await{$qs}", null, $timeoutSeconds + 15);
        return $body === null ? null : MessageSummary::fromArray($body);
    }
}
