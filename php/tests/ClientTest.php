<?php

declare(strict_types=1);

namespace Mailcatchr\Tests;

use Mailcatchr\ApiException;
use Mailcatchr\Client;
use PHPUnit\Framework\TestCase;

final class ClientTest extends TestCase
{
    /** @var array<string, array{int, string}> */
    private array $routes = [];

    /** @var list<array{method: string, url: string, headers: array<int,string>, body: ?string, timeout: int}> */
    private array $seen = [];

    private Client $mc;

    protected function setUp(): void
    {
        $this->routes = [];
        $this->seen = [];
        $this->mc = new Client('mc_live_test', 'http://api.test/', 30, function (string $method, string $url, array $headers, ?string $body, int $timeout): array {
            $this->seen[] = ['method' => $method, 'url' => $url, 'headers' => $headers, 'body' => $body, 'timeout' => $timeout];
            $path = parse_url($url, PHP_URL_PATH);
            return $this->routes["{$method} {$path}"] ?? [404, ''];
        });
    }

    private function route(string $method, string $path, int $status, mixed $payload = null): void
    {
        $this->routes["{$method} {$path}"] = [$status, $payload === null ? '' : json_encode($payload, JSON_THROW_ON_ERROR)];
    }

    private function last(): array
    {
        return $this->seen[count($this->seen) - 1];
    }

    public function testRequiresAnApiKey(): void
    {
        $this->expectException(\InvalidArgumentException::class);
        new Client(' ');
    }

    public function testListsMailboxesWithBearerAndUserAgent(): void
    {
        $this->route('GET', '/v1/mailboxes', 200, [['id' => 'm1', 'workspaceId' => 'w1', 'groupId' => null, 'name' => 'ci', 'subdomain' => 'k7m2x9qd',
            'retentionDays' => 3, 'outboundEnabled' => false, 'dailyInboundUsed' => 2, 'createdAt' => 't']]);

        $boxes = $this->mc->mailboxes->list();

        self::assertSame('k7m2x9qd', $boxes[0]->subdomain);
        self::assertContains('Authorization: Bearer mc_live_test', $this->last()['headers']);
        self::assertContains('User-Agent: ' . Client::USER_AGENT, $this->last()['headers']);
    }

    public function testCreatesAMailboxWithCamelCaseBody(): void
    {
        $this->route('POST', '/v1/workspaces/w1/mailboxes/', 201, ['id' => 'm2', 'workspaceId' => 'w1', 'name' => 'pr', 'subdomain' => 'pr',
            'retentionDays' => 7, 'outboundEnabled' => false, 'dailyInboundUsed' => 0, 'createdAt' => 't']);

        $box = $this->mc->mailboxes->create('w1', 'pr', retentionDays: 7);

        self::assertSame('m2', $box->id);
        self::assertSame(['name' => 'pr', 'retentionDays' => 7, 'groupId' => null], json_decode((string) $this->last()['body'], true));
    }

    public function testWaitForReturnsSummaryAndSendsFilters(): void
    {
        $this->route('GET', '/v1/mailboxes/m1/messages/await', 200, ['id' => 'x1', 'from' => 'noreply@acme.dev', 'to' => 'alice@k7m2x9qd.mailcatchr.com',
            'subject' => 'Reset your password', 'receivedAt' => 't', 'sizeBytes' => 812, 'attachmentCount' => 0]);

        $summary = $this->mc->messages->waitFor('m1', to: 'alice@k7m2x9qd.mailcatchr.com', subject: 'Reset', timeoutSeconds: 5);

        self::assertNotNull($summary);
        self::assertSame('Reset your password', $summary->subject);
        $url = $this->last()['url'];
        self::assertStringContainsString('to=alice%40k7m2x9qd.mailcatchr.com', $url);
        self::assertStringContainsString('subject=Reset', $url);
        self::assertStringContainsString('timeout=5', $url);
        self::assertStringNotContainsString('from=', $url);
        self::assertSame(20, $this->last()['timeout']);
    }

    public function testWaitForReturnsNullOn204(): void
    {
        $this->route('GET', '/v1/mailboxes/m1/messages/await', 204);

        self::assertNull($this->mc->messages->waitFor('m1', to: 'nobody@k7m2x9qd.mailcatchr.com', timeoutSeconds: 1));
    }

    public function testGetMessageMapsDetailAndAttachments(): void
    {
        $this->route('GET', '/v1/mailboxes/m1/messages/x1', 200, ['id' => 'x1', 'from' => 'a', 'to' => 'b', 'subject' => 's', 'textBody' => 'hello',
            'receivedAt' => 't', 'sizeBytes' => 10, 'attachments' => [['id' => 'att', 'filename' => 'f.pdf', 'contentType' => 'application/pdf',
            'contentId' => null, 'isInline' => false, 'sizeBytes' => 5, 'virusScanStatus' => 'Clean']]]);

        $message = $this->mc->messages->get('m1', 'x1');

        self::assertSame('hello', $message->textBody);
        self::assertSame('f.pdf', $message->attachments[0]->filename);
    }

    public function testSendPostsTheExpectedBody(): void
    {
        $this->route('POST', '/v1/mailboxes/m1/send', 202, ['outboundSendId' => 'o1', 'messageId' => 'x2', 'status' => 'queued']);

        $result = $this->mc->send('m1', 'noreply@k7m2x9qd.send.mailcatchr.com', 'qa@k7m2x9qd.mailcatchr.com', 'Hi', textBody: 'Hello');

        self::assertSame('queued', $result->status);
        $sent = json_decode((string) $this->last()['body'], true);
        self::assertSame('noreply@k7m2x9qd.send.mailcatchr.com', $sent['from']);
        self::assertNull($sent['htmlBody']);
    }

    public function testTotpCode(): void
    {
        $this->route('GET', '/v1/totp/t1/code', 200, ['code' => '482910', 'expiresAt' => 't', 'expiresInSeconds' => 18]);

        self::assertSame('482910', $this->mc->totps->code('t1')->code);
    }

    public function testDownloadAttachmentReturnsTheBytesUntouched(): void
    {
        $data = "%PDF\x00\xFF\xFE\n";
        $this->routes['GET /v1/mailboxes/m1/messages/msg1/attachments/a1'] = [200, $data];

        self::assertSame($data, $this->mc->messages->downloadAttachment('m1', 'msg1', 'a1'));
        self::assertContains('Authorization: Bearer mc_live_test', $this->last()['headers']);
        self::assertNull($this->last()['body']);
    }

    public function testDownloadOfAnInfectedAttachmentIsA403WithTheError(): void
    {
        $this->route('GET', '/v1/mailboxes/m1/messages/msg1/attachments/a1', 403, ['error' => 'attachment_infected']);

        try {
            $this->mc->messages->downloadAttachment('m1', 'msg1', 'a1');
            self::fail('expected ApiException');
        } catch (ApiException $e) {
            self::assertSame(403, $e->status);
            self::assertSame(['error' => 'attachment_infected'], $e->body);
        }
    }

    public function testDownloadOfAMissingAttachmentIsA404(): void
    {
        try {
            $this->mc->messages->downloadAttachment('m1', 'msg1', 'nope');
            self::fail('expected ApiException');
        } catch (ApiException $e) {
            self::assertSame(404, $e->status);
        }
    }

    public function testErrorsCarryStatusAndParsedBody(): void
    {
        $this->route('POST', '/v1/workspaces/w1/mailboxes/', 409, ['error' => 'plan_max_mailboxes_reached', 'limit' => 1]);

        try {
            $this->mc->mailboxes->create('w1', 'second');
            self::fail('expected ApiException');
        } catch (ApiException $e) {
            self::assertSame(409, $e->status);
            self::assertSame(['error' => 'plan_max_mailboxes_reached', 'limit' => 1], $e->body);
        }
    }

    public function testABare404IsAnApiExceptionWithNoBody(): void
    {
        try {
            $this->mc->totps->code('nope');
            self::fail('expected ApiException');
        } catch (ApiException $e) {
            self::assertSame(404, $e->status);
            self::assertNull($e->body);
        }
    }

    public function testBuildQueryDropsEmptyValues(): void
    {
        self::assertSame('?a=x+y&d=0', Client::buildQuery(['a' => 'x y', 'b' => null, 'c' => '', 'd' => 0]));
        self::assertSame('', Client::buildQuery(['a' => null]));
    }

    public function testParseErrorBody(): void
    {
        self::assertNull(Client::parseErrorBody(''));
        self::assertSame(['error' => 'x'], Client::parseErrorBody('{"error":"x"}'));
        self::assertSame('Bad gateway', Client::parseErrorBody('Bad gateway'));
    }
}
