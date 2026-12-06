# @mailcatchr/sdk

TypeScript client for the [mailcatchr](https://mailcatchr.com/) API. ESM only, no runtime dependencies; Node 18+, Bun, Deno and modern browsers.

```bash
npm install @mailcatchr/sdk
```

```ts
import { createClient } from "@mailcatchr/sdk";

const mc = createClient({ apiKey: process.env.MAILCATCHR_API_KEY! });

const summary = await mc.messages.await(mailboxId, { to: address, subject: "Reset your password", timeoutSeconds: 30 });
if (!summary) throw new Error("the reset email did not arrive");
const message = await mc.messages.get(mailboxId, summary.id);
console.log(message.textBody);
```

Errors throw `MailcatchrApiError` with `status` and `body`. `messages.await` resolves to `null` on timeout. A resource outside the key's scope answers 404, the same as one that does not exist. Pass `fetch` in the options to supply your own implementation. See https://docs.mailcatchr.com/reference/sdks/.

Build: `npm install && npm run build`.
