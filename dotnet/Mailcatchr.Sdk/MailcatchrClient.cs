using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace Mailcatchr.Sdk;

public sealed class MailcatchrClientOptions
{
    public required string ApiKey { get; init; }
    public Uri BaseUrl { get; init; } = new("https://api.mailcatchr.com");
}

public sealed class MailcatchrClient : IDisposable
{
    private static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web)
    {
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    };

    private readonly HttpClient _http;
    private readonly bool _ownsHttp;

    public MailcatchrClient(MailcatchrClientOptions options, HttpClient? http = null)
    {
        _http = http ?? new HttpClient();
        _ownsHttp = http is null;
        _http.BaseAddress = options.BaseUrl;
        _http.DefaultRequestHeaders.Authorization = new AuthenticationHeaderValue("Bearer", options.ApiKey);
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("mailcatchr-sdk-dotnet/1.1.0");
    }

    public async Task<IReadOnlyList<Mailbox>> ListMailboxesAsync(CancellationToken ct = default)
    {
        var res = await _http.GetAsync("/v1/mailboxes", ct);
        await EnsureSuccess(res, ct);
        return (await res.Content.ReadFromJsonAsync<List<Mailbox>>(Json, ct)) ?? [];
    }

    public async Task<Mailbox> CreateMailboxAsync(string workspaceId, string name,
        int? retentionDays = null, string? groupId = null,
        CancellationToken ct = default)
    {
        var res = await _http.PostAsJsonAsync(
            $"/v1/workspaces/{workspaceId}/mailboxes/",
            new { name, retentionDays, groupId }, Json, ct);
        await EnsureSuccess(res, ct);
        return (await res.Content.ReadFromJsonAsync<Mailbox>(Json, ct))!;
    }

    public async Task<IReadOnlyList<MessageSummary>> ListMessagesAsync(
        string mailboxId, int? limit = null, string? before = null,
        CancellationToken ct = default)
    {
        var qs = BuildQuery(("limit", limit?.ToString()), ("before", before));
        var res = await _http.GetAsync($"/v1/mailboxes/{mailboxId}/messages{qs}", ct);
        await EnsureSuccess(res, ct);
        return (await res.Content.ReadFromJsonAsync<List<MessageSummary>>(Json, ct)) ?? [];
    }

    public async Task<MessageDetail> GetMessageAsync(string mailboxId, string messageId,
        CancellationToken ct = default)
    {
        var res = await _http.GetAsync($"/v1/mailboxes/{mailboxId}/messages/{messageId}", ct);
        await EnsureSuccess(res, ct);
        return (await res.Content.ReadFromJsonAsync<MessageDetail>(Json, ct))!;
    }

    /// <summary>
    /// Downloads one attachment's bytes. The attachment id comes from
    /// <see cref="MessageDetail.Attachments"/>. An attachment the virus scan
    /// flagged is refused with a 403.
    /// </summary>
    public async Task<byte[]> DownloadAttachmentAsync(string mailboxId, string messageId, string attachmentId,
        CancellationToken ct = default)
    {
        var res = await _http.GetAsync($"/v1/mailboxes/{mailboxId}/messages/{messageId}/attachments/{attachmentId}", ct);
        await EnsureSuccess(res, ct);

        return await res.Content.ReadAsByteArrayAsync(ct);
    }

    /// <summary>
    /// Long-polls the mailbox until a message matching the filters arrives
    /// or the server's timeout fires. Returns <c>null</c> on timeout. The
    /// server caps timeout at 60s regardless of what you pass.
    /// </summary>
    public async Task<MessageSummary?> AwaitMessageAsync(string mailboxId,
        string? subject = null, string? from = null, string? to = null,
        DateTimeOffset? since = null, TimeSpan? timeout = null,
        CancellationToken ct = default)
    {
        var qs = BuildQuery(
            ("subject", subject),
            ("from", from),
            ("to", to),
            ("since", since?.ToString("o")),
            ("timeout", timeout is { } t ? ((int)t.TotalSeconds).ToString() : null));
        var res = await _http.GetAsync($"/v1/mailboxes/{mailboxId}/messages/await{qs}", ct);
        if (res.StatusCode == System.Net.HttpStatusCode.NoContent)
        {
            return null;
        }
        await EnsureSuccess(res, ct);
        return await res.Content.ReadFromJsonAsync<MessageSummary>(Json, ct);
    }

    public async Task<SendResult> SendAsync(string mailboxId, SendRequest req, CancellationToken ct = default)
    {
        var res = await _http.PostAsJsonAsync($"/v1/mailboxes/{mailboxId}/send", req, Json, ct);
        await EnsureSuccess(res, ct);
        return (await res.Content.ReadFromJsonAsync<SendResult>(Json, ct))!;
    }

    /// <summary>The current code for a stored TOTP authenticator the key has in scope.</summary>
    public async Task<TotpCode> GetTotpCodeAsync(string totpId, CancellationToken ct = default)
    {
        var res = await _http.GetAsync($"/v1/totp/{totpId}/code", ct);
        await EnsureSuccess(res, ct);

        return (await res.Content.ReadFromJsonAsync<TotpCode>(Json, ct))!;
    }

    private static string BuildQuery(params (string Key, string? Value)[] parts)
    {
        var list = new List<string>(parts.Length);
        foreach (var (k, v) in parts)
        {
            if (string.IsNullOrEmpty(v))
            {
                continue;
            }
            list.Add($"{Uri.EscapeDataString(k)}={Uri.EscapeDataString(v)}");
        }
        return list.Count == 0 ? string.Empty : "?" + string.Join('&', list);
    }

    private static async Task EnsureSuccess(HttpResponseMessage res, CancellationToken ct)
    {
        if (res.IsSuccessStatusCode)
        {
            return;
        }
        string body = await res.Content.ReadAsStringAsync(ct);
        throw new MailcatchrApiException((int)res.StatusCode, body);
    }

    public void Dispose()
    {
        if (_ownsHttp)
        {
            _http.Dispose();
        }
    }
}

public sealed class MailcatchrApiException(int statusCode, string body)
    : Exception($"mailcatchr API {statusCode}: {body}")
{
    public int StatusCode { get; } = statusCode;
    public string Body { get; } = body;
}

public sealed record Mailbox(
    string Id, string WorkspaceId, string? GroupId, string Name, string Subdomain,
    int RetentionDays, bool OutboundEnabled, int DailyInboundUsed, DateTimeOffset CreatedAt);

public sealed record MessageSummary(
    string Id, string From, string To, string Subject,
    DateTimeOffset ReceivedAt, long SizeBytes, int AttachmentCount);

public sealed record MessageDetail(
    string Id, string From, string To, string? Cc, string? Bcc,
    string? ReplyTo, string Subject, string? TextBody, string? HtmlBody,
    string? HeadersJson, string? SpfResult, string? EnvelopeFrom, string? RemoteIp,
    DateTimeOffset ReceivedAt, long SizeBytes,
    IReadOnlyList<MessageAttachment> Attachments);

public sealed record MessageAttachment(
    string Id, string Filename, string ContentType, string? ContentId,
    bool IsInline, long SizeBytes, string VirusScanStatus);

public sealed record SendRequest(
    string From, string To, string? Cc, string? Bcc, string? ReplyTo,
    string Subject, string? TextBody, string? HtmlBody);

public sealed record SendResult(string OutboundSendId, string MessageId, string Status);

public sealed record TotpCode(string Code, DateTimeOffset ExpiresAt, int ExpiresInSeconds);
