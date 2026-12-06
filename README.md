# mailcatchr SDKs

Client libraries for the [mailcatchr](https://mailcatchr.com/) API: catchall test inboxes for automated email testing. Each library covers the same surface: mailboxes, messages (list, get, wait for one to arrive), outbound send and TOTP codes.

| Language | Package | Install | Requires |
|---|---|---|---|
| [TypeScript](typescript/) | `@mailcatchr/sdk` | `npm install @mailcatchr/sdk` | Node 18+, Bun, Deno, browsers |
| [C#](dotnet/Mailcatchr.Sdk/) | `Mailcatchr.Sdk` | `dotnet add package Mailcatchr.Sdk` | .NET 10 |
| [Python](python/) | `mailcatchr` | `pip install mailcatchr` | Python 3.9+ |
| [Java](java/) | `com.mailcatchr:mailcatchr-sdk` | Maven Central | Java 17+ |
| [Go](go/) | `github.com/mailcatchr/mailcatchr-sdk/go` | `go get github.com/mailcatchr/mailcatchr-sdk/go` | Go 1.22+ |
| [Ruby](ruby/) | `mailcatchr` | `gem install mailcatchr` | Ruby 3.0+ |
| [PHP](php/) | `mailcatchr/mailcatchr` | `composer require mailcatchr/mailcatchr` | PHP 8.1+, ext-curl |

## Documentation

- Guides and quickstart: https://docs.mailcatchr.com/
- Method reference for every library: https://docs.mailcatchr.com/reference/sdks/
- API reference: https://docs.mailcatchr.com/api/

Each directory has a README with a short example.

## Versions

All libraries are released together under one version number. Releases are tagged `v<version>`; the Go module is also tagged `go/v<version>`.

## Issues

Report problems with any of the libraries in this repository's [issue tracker](https://github.com/mailcatchr/mailcatchr-sdk/issues). For account or service questions, use the help menu in the dashboard.

## License

MIT. See [LICENSE](LICENSE).
