# mailcatchr SDK (Java)

Client for the [mailcatchr](https://mailcatchr.com/) API. Java 17+, one dependency (Jackson).

```xml
<dependency>
  <groupId>com.mailcatchr</groupId>
  <artifactId>mailcatchr-sdk</artifactId>
  <version>1.1.1</version>
</dependency>
```

```java
var mc = MailcatchrClient.builder(System.getenv("MAILCATCHR_API_KEY")).build();

var summary = mc.awaitMessage(mailboxId, AwaitMessageOptions.builder()
    .to(address).subject("Reset your password").timeoutSeconds(30).build());
assertTrue(summary.isPresent(), "the reset email did not arrive");
var message = mc.getMessage(mailboxId, summary.get().id());
```

Errors throw `MailcatchrApiException` with `status()` and `body()`. `awaitMessage` returns `Optional.empty()` on timeout. See https://docs.mailcatchr.com/reference/sdks/.

Tests: `mvn test` from this directory.
