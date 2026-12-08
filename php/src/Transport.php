<?php

declare(strict_types=1);

namespace Mailcatchr;

/** @internal */
final class Transport
{
    private readonly string $baseUrl;

    /** @var callable */
    private $send;

    public function __construct(private readonly string $apiKey, string $baseUrl, private readonly int $timeoutSeconds, callable $send)
    {
        $this->baseUrl = rtrim($baseUrl, '/');
        $this->send = $send;
    }

    public function request(string $method, string $path, ?array $body = null, ?int $timeoutSeconds = null): mixed
    {
        $headers = [
            'Authorization: Bearer ' . $this->apiKey,
            'Accept: application/json',
            'Content-Type: application/json',
            'User-Agent: ' . Client::USER_AGENT,
        ];
        $payload = $body === null ? null : json_encode($body, JSON_THROW_ON_ERROR);
        [$status, $raw] = ($this->send)($method, $this->baseUrl . $path, $headers, $payload, $timeoutSeconds ?? $this->timeoutSeconds);

        if ($status === 204) {
            return null;
        }
        if ($status < 200 || $status >= 300) {
            throw new ApiException($status, Client::parseErrorBody($raw));
        }
        if ($raw === '') {
            return null;
        }
        return json_decode($raw, true, 512, JSON_THROW_ON_ERROR);
    }

    /** The response body as it was sent, for a file. */
    public function download(string $path): string
    {
        $headers = [
            'Authorization: Bearer ' . $this->apiKey,
            'Accept: */*',
            'User-Agent: ' . Client::USER_AGENT,
        ];
        [$status, $raw] = ($this->send)('GET', $this->baseUrl . $path, $headers, null, $this->timeoutSeconds);

        if ($status < 200 || $status >= 300) {
            throw new ApiException($status, Client::parseErrorBody($raw));
        }
        return $raw;
    }

    /** The default transport over ext-curl. @return array{int, string} */
    public static function curl(string $method, string $url, array $headers, ?string $body, int $timeoutSeconds): array
    {
        $ch = curl_init($url);
        curl_setopt_array($ch, [
            CURLOPT_CUSTOMREQUEST => $method,
            CURLOPT_HTTPHEADER => $headers,
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_CONNECTTIMEOUT => 10,
            CURLOPT_TIMEOUT => $timeoutSeconds,
        ]);
        if ($body !== null) {
            curl_setopt($ch, CURLOPT_POSTFIELDS, $body);
        }
        $raw = curl_exec($ch);
        if ($raw === false) {
            $error = curl_error($ch);
            curl_close($ch);
            throw new \RuntimeException("mailcatchr transport: {$error}");
        }
        $status = (int) curl_getinfo($ch, CURLINFO_RESPONSE_CODE);
        curl_close($ch);
        return [$status, (string) $raw];
    }
}
