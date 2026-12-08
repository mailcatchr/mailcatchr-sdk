<?php

declare(strict_types=1);

namespace Mailcatchr;

/**
 * Hand-written client over the mailcatchr v1 public API, mirroring the
 * TypeScript SDK: mailboxes (list, create), messages (list, get, waitFor),
 * send, and TOTP codes. Uses ext-curl; a transport callable can replace it.
 */
final class Client
{
    public const DEFAULT_BASE_URL = 'https://api.mailcatchr.com';
    public const USER_AGENT = 'mailcatchr-sdk-php/1.1.0';

    public readonly Mailboxes $mailboxes;
    public readonly Messages $messages;
    public readonly Totps $totps;
    private readonly Transport $transport;

    /**
     * @param callable(string $method, string $url, array<int,string> $headers, ?string $body, int $timeoutSeconds): array{int, string}|null $transport
     */
    public function __construct(string $apiKey, string $baseUrl = self::DEFAULT_BASE_URL, int $timeoutSeconds = 30, ?callable $transport = null)
    {
        if (trim($apiKey) === '') {
            throw new \InvalidArgumentException('apiKey is required');
        }
        $this->transport = new Transport($apiKey, $baseUrl, $timeoutSeconds, $transport ?? Transport::curl(...));
        $this->mailboxes = new Mailboxes($this->transport);
        $this->messages = new Messages($this->transport);
        $this->totps = new Totps($this->transport);
    }

    /** Queues an outbound email from the mailbox. */
    public function send(
        string $mailboxId,
        string $from,
        string $to,
        string $subject,
        ?string $textBody = null,
        ?string $htmlBody = null,
        ?string $cc = null,
        ?string $bcc = null,
        ?string $replyTo = null,
    ): SendResult {
        $body = ['from' => $from, 'to' => $to, 'cc' => $cc, 'bcc' => $bcc, 'replyTo' => $replyTo, 'subject' => $subject,
            'textBody' => $textBody, 'htmlBody' => $htmlBody];
        return SendResult::fromArray($this->transport->request('POST', "/v1/mailboxes/{$mailboxId}/send", $body));
    }

    /** Query string for the params, dropping null and empty values; "" when nothing remains. */
    public static function buildQuery(array $params): string
    {
        $kept = array_filter($params, fn ($v) => $v !== null && $v !== '');
        return $kept === [] ? '' : '?' . http_build_query($kept);
    }

    /** JSON when it parses, the text otherwise, null when empty. */
    public static function parseErrorBody(string $raw): mixed
    {
        if ($raw === '') {
            return null;
        }
        $decoded = json_decode($raw, true);
        return json_last_error() === JSON_ERROR_NONE ? $decoded : $raw;
    }
}
