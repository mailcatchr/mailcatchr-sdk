export type MailcatchrClientOptions = {
  apiKey: string;
  baseUrl?: string;
  fetch?: typeof globalThis.fetch;
};

export type Mailbox = {
  id: string;
  workspaceId: string;
  groupId: string | null;
  name: string;
  subdomain: string;
  retentionDays: number;
  outboundEnabled: boolean;
  dailyInboundUsed: number;
  createdAt: string;
};

export type MessageSummary = {
  id: string;
  from: string;
  to: string;
  subject: string;
  receivedAt: string;
  sizeBytes: number;
  attachmentCount: number;
};

export type MessageAttachment = {
  id: string;
  filename: string;
  contentType: string;
  contentId: string | null;
  isInline: boolean;
  sizeBytes: number;
  virusScanStatus: string;
};

export type MessageDetail = {
  id: string;
  from: string;
  to: string;
  cc: string | null;
  bcc: string | null;
  replyTo: string | null;
  subject: string;
  textBody: string | null;
  htmlBody: string | null;
  headersJson: string | null;
  spfResult: string | null;
  envelopeFrom: string | null;
  remoteIp: string | null;
  receivedAt: string;
  sizeBytes: number;
  attachments: MessageAttachment[];
};

export type CreateMailboxRequest = {
  name: string;
  retentionDays?: number;
  groupId?: string;
};

export type ListMessagesOptions = {
  limit?: number;
  before?: string;
};

export type AwaitMessageOptions = {
  subject?: string;
  from?: string;
  to?: string;
  /** ISO-8601 timestamp; messages received at-or-after this point are eligible. */
  since?: string;
  /** Seconds to long-poll. Server caps at 60. */
  timeoutSeconds?: number;
};

export type SendRequest = {
  from: string;
  to: string;
  cc?: string;
  bcc?: string;
  replyTo?: string;
  subject: string;
  textBody?: string;
  htmlBody?: string;
};

export type SendResult = {
  outboundSendId: string;
  messageId: string;
  status: string;
};

export type TotpCode = {
  code: string;
  expiresAt: string;
  expiresInSeconds: number;
};

export class MailcatchrApiError extends Error {
  constructor(public readonly status: number, public readonly body: unknown) {
    super(`mailcatchr API ${status}`);
  }
}

export function createClient(opts: MailcatchrClientOptions) {
  const baseUrl = (opts.baseUrl ?? "https://api.mailcatchr.com").replace(
    /\/+$/,
    "",
  );
  const doFetch = opts.fetch ?? globalThis.fetch.bind(globalThis);

  async function request<T>(
    path: string,
    init?: RequestInit & { acceptNoContent?: boolean },
  ): Promise<T> {
    const { acceptNoContent, ...rest } = init ?? {};
    const res = await doFetch(`${baseUrl}${path}`, {
      ...rest,
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${opts.apiKey}`,
        "User-Agent": "mailcatchr-sdk-ts/1.0.1",
        ...(rest.headers ?? {}),
      },
    });
    if (res.status === 204) {
      return (acceptNoContent ? null : undefined) as T;
    }
    if (!res.ok) {
      // Read the body exactly once. Calling res.json() and then res.text()
      // on the same Response throws "Body is unusable" under Node/undici
      // (the stream is already disturbed), which masked the intended
      // MailcatchrApiError on empty-body responses (e.g. a bare 404 from
      // the mailbox-scope gate). Read text, then try to parse it as JSON.
      const raw = await res.text();
      let body: unknown;
      try {
        body = raw ? JSON.parse(raw) : undefined;
      } catch {
        body = raw;
      }
      throw new MailcatchrApiError(res.status, body);
    }
    return (await res.json()) as T;
  }

  function buildQuery(params: Record<string, string | number | undefined>): string {
    const parts: string[] = [];
    for (const [k, v] of Object.entries(params)) {
      if (v === undefined || v === null || v === "") {
        continue;
      }
      parts.push(`${encodeURIComponent(k)}=${encodeURIComponent(String(v))}`);
    }
    return parts.length ? `?${parts.join("&")}` : "";
  }

  return {
    mailboxes: {
      list: () => request<Mailbox[]>("/v1/mailboxes"),
      create: (workspaceId: string, body: CreateMailboxRequest) =>
        request<Mailbox>(`/v1/workspaces/${workspaceId}/mailboxes/`, {
          method: "POST",
          body: JSON.stringify(body),
        }),
    },
    messages: {
      list: (mailboxId: string, opts: ListMessagesOptions = {}) => {
        const qs = buildQuery({ limit: opts.limit, before: opts.before });
        return request<MessageSummary[]>(`/v1/mailboxes/${mailboxId}/messages${qs}`);
      },
      get: (mailboxId: string, messageId: string) =>
        request<MessageDetail>(`/v1/mailboxes/${mailboxId}/messages/${messageId}`),
      /**
       * Long-polls the mailbox until a message matching the filters arrives
       * or the server's timeout fires. Resolves to `null` on timeout.
       */
      await: (mailboxId: string, opts: AwaitMessageOptions = {}) => {
        const qs = buildQuery({
          subject: opts.subject,
          from: opts.from,
          to: opts.to,
          since: opts.since,
          timeout: opts.timeoutSeconds,
        });
        return request<MessageSummary | null>(
          `/v1/mailboxes/${mailboxId}/messages/await${qs}`,
          { acceptNoContent: true },
        );
      },
    },
    send: (mailboxId: string, body: SendRequest) =>
      request<SendResult>(`/v1/mailboxes/${mailboxId}/send`, {
        method: "POST",
        body: JSON.stringify(body),
      }),
    totps: {
      /**
       * Returns the current code for a workspace TOTP authenticator. The API
       * key must have the authenticator in scope; an out-of-scope read
       * returns 404, the same as one that does not exist.
       */
      code: (totpId: string) =>
        request<TotpCode>(`/v1/totp/${totpId}/code`),
    },
  };
}

export type MailcatchrClient = ReturnType<typeof createClient>;
