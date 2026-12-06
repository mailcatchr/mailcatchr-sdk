# Mailcatchr.Sdk

.NET client for the [mailcatchr](https://mailcatchr.com/) API. No dependencies beyond the framework; .NET 8 or newer.

```bash
dotnet add package Mailcatchr.Sdk
```

```csharp
using Mailcatchr.Sdk;

using var mc = new MailcatchrClient(new MailcatchrClientOptions
{
    ApiKey = Environment.GetEnvironmentVariable("MAILCATCHR_API_KEY")!,
});

var summary = await mc.AwaitMessageAsync(mailboxId, to: address, subject: "Reset your password", timeout: TimeSpan.FromSeconds(30));
if (summary is null) throw new Exception("the reset email did not arrive");
var message = await mc.GetMessageAsync(mailboxId, summary.Id);
Console.WriteLine(message.TextBody);
```

Errors throw `MailcatchrApiException` with `StatusCode` and `Body`. `AwaitMessageAsync` returns `null` on timeout. A resource outside the key's scope answers 404, the same as one that does not exist. See https://docs.mailcatchr.com/reference/sdks/.

Build: `dotnet build`.
