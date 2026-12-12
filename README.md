# SendDart SDKs

Official client libraries and tools for the [SendDart](https://www.senddart.com) email API — one package per ecosystem, all mirroring the same resource surface (emails, receiving, domains, contacts, segments, topics, campaigns, templates, automations, webhooks, events, API keys, logs, polls) with the platform's domain-first model and Svix-style webhook signature verification.

**SDK release: v1.3.0.** Grab your API key from the [SendDart dashboard](https://www.senddart.com) → API Keys, and you're one snippet away from the inbox.

| Package | Language | Install | Registry |
|---|---|---|---|
| [`senddart-npm`](./senddart-npm) | Node.js ≥ 18 | `npm install senddart` | [npm](https://www.npmjs.com/package/senddart) |
| [`senddart-python`](./senddart-python) | Python ≥ 3.8 | `pip install senddart` | [PyPI](https://pypi.org/project/senddart/) |
| [`senddart-go`](./senddart-go) | Go ≥ 1.22 | `go get github.com/shekhu10/senddart-sdks/senddart-go` | Go modules |
| [`senddart-ruby`](./senddart-ruby) | Ruby ≥ 2.7 | `gem install senddart` | [RubyGems](https://rubygems.org/gems/senddart) |
| [`senddart-php`](./senddart-php) | PHP ≥ 8.1 | `composer require senddart/senddart` | Packagist |
| [`senddart-java`](./senddart-java) | Java ≥ 11 | `com.senddart:senddart:1.3.0` | Maven Central |
| [`senddart-dotnet`](./senddart-dotnet) | .NET 8 | `dotnet add package SendDart` | [NuGet](https://www.nuget.org/packages/SendDart) |
| [`senddart-rust`](./senddart-rust) | Rust ≥ 1.75 | `cargo add senddart` | [crates.io](https://crates.io/crates/senddart) |
| [`senddart-cli`](./senddart-cli) | Node CLI | `npm i -g senddart-cli` | [npm](https://www.npmjs.com/package/senddart-cli) |

Every package: base URL `https://www.senddart.com/api`, Bearer `mb_…` keys, the API's `{statusCode, name, message}` error shape, percent-encoded path ids (an empty, `.` or `..` id is refused before any request), and `domain`-scoped contacts/segments/topics/campaigns per the [docs](https://www.senddart.com/docs/api/introduction).

Every package also shares one timeout and retry policy: a 30-second default timeout, which the long-running routes raise to their own budget (batch send, contacts batch, sheet import and AI automation creation 120 s; contact import, import preview and segment move 300 s); automatic retries only for `rate_limit_exceeded` (or a retryable `reputation_limit_exceeded`) and the documented 503s — never a quota error, never a network failure — and a `Retry-After` longer than 30 seconds is handed back on the error instead of being slept on. Each package README has the details.

## Quickstart — send your first email

Use a sender on your verified domain. The examples use `delivered@test.senddart.com`, SendDart’s delivery simulator; replace it with your own real recipient when ready. `example.com` recipients are blocked.

### Node.js

```bash
npm install senddart
```

```ts
import { SendDart } from 'senddart';

const mb = new SendDart('mb_xxxxxxxxx');

const { data, error } = await mb.emails.send({
  from: 'Acme <hello@yourdomain.com>',
  to: ['delivered@test.senddart.com'],
  subject: 'Hello from SendDart',
  html: '<p>Your first email 🎉</p>',
});
if (error) console.error(error.name, error.message);
else console.log('sent', data.id);
```

### Python

```bash
pip install senddart
```

```python
import senddart

senddart.api_key = "mb_xxxxxxxxx"

email = senddart.Emails.send({
    "from": "Acme <hello@yourdomain.com>",
    "to": ["delivered@test.senddart.com"],
    "subject": "Hello from SendDart",
    "html": "<p>Your first email 🎉</p>",
})
print(email["id"])
```

### Go

```bash
go get github.com/shekhu10/senddart-sdks/senddart-go
```

```go
client := senddart.NewClient("mb_xxxxxxxxx")

sent, err := client.Emails.Send(&senddart.SendEmailRequest{
    From:    "Acme <hello@yourdomain.com>",
    To:      []string{"delivered@test.senddart.com"},
    Subject: "Hello from SendDart",
    Html:    "<p>Your first email 🎉</p>",
})
```

### Ruby

```bash
gem install senddart
```

```ruby
require "senddart"

SendDart.api_key = "mb_xxxxxxxxx"

sent = SendDart::Emails.send({
  from: "Acme <hello@yourdomain.com>",
  to: ["delivered@test.senddart.com"],
  subject: "Hello from SendDart",
  html: "<p>Your first email 🎉</p>"
})
puts sent["id"]
```

### PHP

```bash
composer require senddart/senddart
```

```php
use SendDart\SendDart;

$senddart = SendDart::client('mb_xxxxxxxxx');

$sent = $senddart->emails->send([
    'from' => 'Acme <hello@yourdomain.com>',
    'to' => ['delivered@test.senddart.com'],
    'subject' => 'Hello from SendDart',
    'html' => '<p>Your first email 🎉</p>',
]);
echo 'sent ' . $sent['id'];
```

### Java

```xml
<dependency>
  <groupId>com.senddart</groupId>
  <artifactId>senddart</artifactId>
  <version>1.3.0</version>
</dependency>
```

```java
SendDart senddart = new SendDart("mb_xxxxxxxxx");

SendEmailRequest request = SendEmailRequest.builder()
        .from("Acme <hello@yourdomain.com>")
        .to("delivered@test.senddart.com")
        .subject("Hello from SendDart")
        .html("<p>Your first email 🎉</p>")
        .build();

SendDartResponse sent = senddart.emails().send(request);
System.out.println("sent " + sent.getString("id"));
```

### .NET

```bash
dotnet add package SendDart
```

```csharp
using SendDart;

ISendDart senddart = SendDartClient.Create("mb_xxxxxxxxx");

var sent = await senddart.EmailSendAsync(new EmailMessage
{
    From = "Acme <hello@yourdomain.com>",
    To = "delivered@test.senddart.com",
    Subject = "Hello from SendDart",
    HtmlBody = "<p>Your first email 🎉</p>",
});
Console.WriteLine($"sent {sent.Id}");
```

### Rust

```bash
cargo add senddart
cargo add tokio -F macros,rt-multi-thread
```

```rust
use senddart::{SendEmailOptions, SendDart, Result};

#[tokio::main]
async fn main() -> Result<()> {
    let senddart = SendDart::new("mb_xxxxxxxxx");

    let email = SendEmailOptions::new(
        "Acme <hello@yourdomain.com>", ["delivered@test.senddart.com"], "Hello from SendDart",
    ).with_html("<p>Your first email 🎉</p>");

    let sent = senddart.emails.send(email).await?;
    println!("sent {}", sent.id);
    Ok(())
}
```

### CLI

```bash
npm i -g senddart-cli
export SENDDART_API_KEY=mb_xxxxxxxxx

senddart emails send \
  --from 'Acme <hello@yourdomain.com>' --to 'delivered@test.senddart.com' \
  --subject 'Hello from SendDart' --html '<p>Your first email 🎉</p>'
```

The CLI covers the full surface — `senddart <resource> <action>` for emails, batches, receiving, domains, contacts, segments, topics, campaigns, templates, automations, webhooks, events, keys, logs, polls, and account. `senddart --help` lists everything. Since 1.2.0 the destructive commands (`domains delete`, `inboxes delete`, `audiences delete`, `api-keys delete`, `suppressions delete`, `segments move --all`, `campaigns remove-bounced-contacts`) change nothing without `--yes`.

## Response language

Set a preferred language tag, such as `fr-CA`, to send `Accept-Language` on API requests. Regional translations inherit their language catalog and fall back to English. Use the machine-readable error name and HTTP status for retry and recovery decisions.

| Client | Setting |
| --- | --- |
| TypeScript | `new SendDart(apiKey, { locale: 'fr-CA' })` |
| Python | `senddart.locale = "fr-CA"` or the request option `locale` |
| Go | `client.Locale = "fr-CA"` |
| Java | `new SendDart(apiKey, baseUrl, transport, "fr-CA")` |
| PHP | Pass `['locale' => 'fr-CA']` in client options |
| Ruby | `SendDart.locale = "fr-CA"` or the request option `:locale` |
| Rust | Call `.locale("fr-CA")` on the client builder |
| .NET | `new SendDartClientOptions { Locale = "fr-CA" }` |
| CLI | `SENDDART_LOCALE=fr-CA` |

## Beyond sending

Each package README documents its full surface: batch sends, scheduling (`scheduled_at`), template sends with variables, inbound email, domain management with DNS records, audiences (contacts/segments/topics), campaigns, automations, API keys, logs, polls — and **webhook signature verification** (Svix-compatible `svix-id`/`svix-timestamp`/`svix-signature` headers with `whsec_…` secrets) so your webhook handlers can trust what they receive.

Every SDK also covers campaign tooling (test sends, duplicate, save as template, continue a paused send, bounced-contact cleanup, daily batches, follow-ups), segment moves, CSV import previews, inbound read/unread and the account endpoint (`GET /user`). Each one exposes the response's rate-limit headers (`RateLimit-Limit` / `-Remaining` / `-Reset`, `Retry-After`) and, where the language makes it natural, an auto-paginating helper for list endpoints — see the package README for its exact shape. The four automatic-DNS-setup methods are deprecated: the API answers `410 dns_setup_disabled`, and they will be removed in 2.0.

## Repository layout & contributing

This is the development monorepo for all SDKs — issues and PRs for every language belong here.

- [`shekhu10/senddart-php`](https://github.com/shekhu10/senddart-php) is a **read-only subtree split** of [`senddart-php/`](./senddart-php), regenerated by CI on every release, because Packagist requires `composer.json` at the repository root. Never edit it directly.
- Go consumes this monorepo directly via the `senddart-go/vX.Y.Z` tags.

All eight clients get their keyed POST routes, pre-application error codes, maximum retry wait and route timeout floors from `contracts/http-retry.json`. The wire-level recovery cases live in `scripts/http-recovery-corpus.json`. After editing either file, run `node scripts/generate-http-policy.mjs` and commit the generated native files alongside the change. CI and release jobs check them with `--check`. Installed clients read their local policy without a network request.

Releases: tag `vX.Y.Z` here and CI publishes every package (`.github/workflows/release.yml`).

## License

MIT — see the `LICENSE` file in each package.
