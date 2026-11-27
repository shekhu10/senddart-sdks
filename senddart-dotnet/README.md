# SendDart .NET SDK

Official .NET SDK for the [SendDart](https://www.senddart.com) email API — send transactional and marketing email from your own verified domain.

## Install

```bash
dotnet add package SendDart
```

Targets **.NET 8.0+**. No dependencies beyond the BCL (`HttpClient` + `System.Text.Json`).

## Usage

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

Non-2xx API responses throw `SendDartException` carrying the API's
`{ statusCode, name, message }` error envelope:

```csharp
try
{
    await senddart.EmailSendAsync(message);
}
catch (SendDartException ex)
{
    Console.Error.WriteLine($"{ex.StatusCode} {ex.Name}: {ex.Message}");
}
```

Branch on `ex.Name` (e.g. `validation_error`, `not_found`,
`daily_quota_exceeded`), and read the real HTTP status from `ex.StatusCode` —
a handler may return a name with a status other than its usual one. Never
pattern-match `ex.Message`: the API scrubs provider identifiers out of it.

Some errors carry more than the envelope. Those extras are typed on the
exception and are `null` on an ordinary error:

```csharp
catch (SendDartException ex)
{
    // WHICH quota ran out, and what would clear it.
    if (ex.Limit is { } limit)
    {
        Console.Error.WriteLine($"{limit.Kind}: {limit.Used}/{limit.Limit} used" +
                                $" over {limit.Period}, upgrade to {limit.NextPlan?.Name}");
    }

    // Reputation gates: whether waiting helps, and until when.
    if (ex.Reputation is { } rep && rep.Retryable)
    {
        Console.Error.WriteLine($"paused on {rep.Scope} until {rep.RetryAt}");
    }
    // Why (Reason: warming_up, complaint_throttle, …), which window ran out
    // (LimitWindow: hourly / daily) and what lifts it (LiftedBy, LiftsWhen,
    // NextStage — the same shapes as ReputationRetrieveAsync).
    if (ex.Reputation is { } why)
    {
        Console.Error.WriteLine($"{why.Reason} ({why.LimitWindow}): {why.LiftsWhen}");
    }

    // A batch that failed part way through — do NOT resend these.
    if (ex.Sent is { } sent)
    {
        Console.Error.WriteLine($"{ex.SentCount} already went out: {string.Join(", ", sent.Select(e => e.Id))}");
    }
}
```

`ex.Extra` holds every additive field unparsed, so a field newer than this SDK
version is still reachable.

Three names are raised by the client itself: `network_error` (`StatusCode` 0 —
a timeout, DNS failure, refused or reset connection; see below),
`validation_error` (`StatusCode` 0) when an id is empty, `"."` or `".."` — it
could not be put in the URL without landing on a different endpoint, so nothing
is sent — and `invalid_response` (with the real 2xx status) when a **successful**
answer could not be read. The request went through in that last case — a send
went out — so read `ex.RawBody` (it usually still names the id) instead of
repeating the call.

Every request carries `Authorization: Bearer <your key>` and a non-empty
`User-Agent` (`senddart-dotnet/<version>`). The API rejects a request with a
missing User-Agent with HTTP 403 `validation_error`, so the header is not
configurable.

### Attachments

Attach files by hosted URL (`Path`, fetched at send time) or inline base64 (`Content`):

```csharp
await senddart.EmailSendAsync(new EmailMessage
{
    From = "Acme <hello@yourdomain.com>",
    To = "delivered@test.senddart.com",
    Subject = "Your invoice",
    HtmlBody = "<p>Invoice attached.</p>",
    Attachments = new List<EmailAttachment>
    {
        new() { Filename = "invoice.pdf", Path = "https://yourdomain.com/invoices/invoice.pdf" },
        new() { Filename = "report.csv", Content = base64Content, ContentType = "text/csv" },
    },
});
```

### Options

```csharp
ISendDart senddart = SendDartClient.Create("mb_xxxxxxxxx", new SendDartClientOptions
{
    BaseUrl = "https://www.senddart.com/api",   // override your API host
    HttpClient = myPooledHttpClient,              // e.g. from IHttpClientFactory
    Timeout = TimeSpan.FromSeconds(30),           // per attempt; Zero disables
    MaxRetries = 2,                               // rate-limit 429s and 503s only; 0 disables
});
```

`SendDartClient` is thread-safe and meant to be created once and reused for the
process lifetime. It implements `IDisposable`, but disposes the `HttpClient` only
when it created it — a client you supply via `HttpClient` stays yours.

### Timeouts, retries & rate limits

`Timeout` (default 30s) applies to **each attempt**, so a retry gets a fresh
budget. A few requests keep the server busy for longer than 30 seconds, so they
run with a **floor** — the larger of `Timeout` and the value below — instead of
being abandoned half way (and then repeated by your code while the first one is
still running):

| Request | Floor |
|---|---|
| `EmailBatchAsync` / `EmailBatchSendAsync` | 120 s |
| `ContactBatchAsync` / `ContactBatchInDomainAsync` | 120 s |
| `ContactImportAsync`, `ContactImportStorageKeyAsync`, `ContactImportPreviewAsync` | 300 s |
| `AudienceImportSheetAsync` | 120 s |
| `AutomationCreateWithAiAsync` | 120 s |
| `SegmentMoveAsync` | 300 s |

A `Timeout` longer than the floor wins, and `TimeSpan.Zero` stays off. If you
pass your own `HttpClient`, its own `Timeout` (100 s by default) still applies —
set it to `Timeout.InfiniteTimeSpan` so the floors can take effect.

A timeout or a connection failure throws a `SendDartException` with
`Name == "network_error"` and `StatusCode == 0`, like every other SendDart SDK.
`ex.IsTimeout` is `true` for a timeout (its `InnerException` is a
`TimeoutException`; a connection failure carries the `HttpRequestException`).
Neither is retried — the request may already have been applied; repeat a send
with the **same** idempotency key. **Changed in 1.2.0:** a timeout used to carry
`Name == "timeout"`; code that matched that name should test `ex.IsTimeout`.

The client retries **only HTTP 429 and 503**, up to `MaxRetries` times (default
2, so 3 attempts total), and a 429 only when it is a rate limit:
`rate_limit_exceeded`, or `reputation_limit_exceeded` when the response marks it
retryable (`ex.Reputation.Retryable`). The quota and cap errors that share the
status — `daily_quota_exceeded`, `monthly_quota_exceeded`,
`contact_limit_reached`, `automation_quota_exceeded`, `ai_credits_exceeded`,
`max_active_keys` — are thrown at once: waiting cannot clear them. It honours
the response's `Retry-After` header when present — delta-seconds or an
HTTP-date — and otherwise backs off exponentially (`0.5s * 2^attempt`, at most
30s). A `Retry-After` longer than 30s is not waited out and not retried early:
the exception is thrown straight away with the full wait on
`ex.RateLimit.RetryAfter`. Every other status, including 5xx other than 503, is
surfaced immediately.

The `/emails` **send** routes are capped at 30 requests per 60 seconds per client
IP, returning 429 `rate_limit_exceeded`. Reads are not subject to that
per-request cap, so paging a large list will not trip it. Responses on the capped
mount carry `RateLimit-Limit` / `RateLimit-Remaining` / `RateLimit-Reset`, plus
`Retry-After` on the 429 itself — read them to throttle ahead of time instead of
discovering the cap through rejections. Sustained volume is governed separately
by your plan's send quota, which arrives as a limit error (see `ex.Limit`) rather
than a 429 rate-limit rejection.

### Response headers

Every method still returns just its model, so nothing changes for existing
code. The headers of the response are available two ways:

```csharp
await senddart.EmailSendAsync(message);
SendDartResponseInfo? last = senddart.LastResponse;      // status + all headers
if (last?.RateLimit is { Remaining: 0 } rl)
{
    await Task.Delay(TimeSpan.FromSeconds(rl.Reset ?? 1)); // RateLimit-Reset is in seconds
}

try { await senddart.EmailSendAsync(message); }
catch (SendDartException ex) when (ex.StatusCode == 429)
{
    TimeSpan? wait = ex.RateLimit?.RetryAfter;             // parsed Retry-After
    string? requestId = ex.Headers.GetValueOrDefault("X-Request-Id");
}
```

- `LastResponse` is the final answer of the most recent call on this client
  (success or error; a retried 429/503 attempt is not recorded), or `null`
  before the first one. `Headers` is case-insensitive; `RateLimit` parses
  `RateLimit-Limit` / `RateLimit-Remaining` / `RateLimit-Reset` / `Retry-After`
  and is `null` when the response had none of them.
- The client is shared, so with concurrent calls `LastResponse` belongs to
  whichever finished last. `SendDartException.Headers` / `.RateLimit` always
  belong to the request that failed. A `network_error` has no response, so its
  `Headers` is empty.

## Resources

One flat async method per operation, following a consistent
`<Resource><Verb>Async` naming (`Create` / `Retrieve` / `List` / `Update` /
`Delete`, plus resource-specific verbs):

emails (incl. batch, attachments and inbound `ReceivedEmail*`), domains
(incl. claim), audiences, contacts (domain-first flat + nested + batch +
CSV/Sheet import + import preview + segment membership + topics), contact
properties, campaigns (incl. test sends, duplicate, follow-ups, batches),
segments (incl. move), topics, templates, automations, webhooks (incl. event
history and replay), events, account, api keys, usage, reputation, suppressions, inboxes
(labels, threads, thread emails, drafts, agent), logs, polls.

```csharp
// Emails
await senddart.EmailSendAsync(message);
await senddart.EmailBatchAsync(messages);                    // List<BatchEmailMessage>, max 100
await senddart.EmailBatchSendAsync(messages);                // same call, full response (Queued)
await senddart.EmailListAsync(new PaginationOptions { Limit = 20 });
await senddart.EmailListAsync(new EmailListOptions            // server-side filters
{
    Status = "bounced", Search = "invoice", DomainId = domainId,
});
await senddart.EmailListAsync(new EmailListOptions            // mailbox folder: one of the
{                                                               // EmailFolders constants (Outbox /
    Folder = EmailFolders.Scheduled,                            // Sent / Scheduled / Failed);
});                                                             // any other value is rejected
await senddart.EmailListAsync(new EmailListOptions            // engagement / date range
{
    Engagement = "opened",                                      // delivered|opened|clicked|replied|bounced|complained
    CampaignScope = "direct",                                   // one-off sends only, no campaign mail
    CreatedAfter = "2026-01-01T00:00:00Z", CreatedBefore = "2026-01-31T00:00:00Z",
});
await senddart.EmailListAsync(new EmailListOptions            // Resend-style filters
{
    Statuses = new[] { "bounced", "complained" }, ApiKeyId = "42", Query = "acme.com",
});
await senddart.EmailRetrieveMetricsAsync(new EmailRetrieveMetricsOptions
{
    StartDate = "2026-11-01", EndDate = "2026-11-07",           // UTC days (default: last 7)
    Dimensions = new[] { "period", "domain" },                  // period | domain | campaign
});
EmailShare share = await senddart.EmailShareAsync(id);        // public link, 48 h; replaces the last
await senddart.EmailListSourcesAsync();                       // per-origin send counters
await senddart.EmailRetrieveAsync(id);
await senddart.EmailListAttachmentsAsync(id);
await senddart.EmailUpdateAsync(id, "2026-08-01T09:00:00Z"); // reschedule a queued send
await senddart.EmailCancelAsync(id);

// Inbound email
await senddart.ReceivedEmailListAsync();
await senddart.ReceivedEmailListAsync(new ReceivedEmailListOptions
{
    Search = "invoice", CreatedAfter = "2026-11-01T00:00:00Z",  // `Query` is an alias of Search
});
await senddart.ReceivedEmailListAddressesAsync();             // per-address inbound stats
await senddart.ReceivedEmailRetrieveAsync(id);
await senddart.ReceivedEmailUpdateAsync(id, read: true);      // or false; see Read / ReadAt
byte[] file = await senddart.ReceivedEmailGetAttachmentAsync(id, attachmentId);
var forwarded = await senddart.ReceivedEmailForwardAsync(id, new ReceivedEmailForwardOptions
{
    From = "you@yourdomain.com", To = "delivered@test.senddart.com",
}); // received reply / forward need a full-access key
// forwarded.SkippedAttachments names any original files that could not be attached (else null)

// Domains (incl. claiming a domain verified elsewhere)
var domain = await senddart.DomainCreateAsync(new DomainCreateOptions { Name = "example.com" });
await senddart.DomainVerifyAsync(domain.Id);
await senddart.DomainClaimAsync(new DomainClaimOptions { Name = "example.com" });
await senddart.DomainVerifyClaimAsync(domain.Id);
await senddart.DomainMxCheckAsync("example.com");            // MX preflight for inbound
string csv = await senddart.DomainRetrieveRecordsCsvAsync(domain.Id);
// TrackingActive: true only when open/click tracking is on AND the tracking subdomain is verified
bool? tracked = (await senddart.DomainRetrieveAsync(domain.Id)).TrackingActive;
```

Automatic DNS setup was retired on 2026-10-15: `DomainDetectDnsAsync`,
`DomainApplyCloudflareDnsAsync`, `DomainApplyGoDaddyDnsAsync` and
`DomainApplyNamecheapDnsAsync` are `[Obsolete]` (a compiler warning, not an
error) because the API now answers them with 410 `dns_setup_disabled`. Add the
records from `DomainRetrieveAsync` / `DomainRetrieveRecordsCsvAsync` at your DNS
provider instead. The methods will be removed in 2.0.

Pass `BatchEmailMessage` items to `EmailBatchAsync` — the batch endpoint rejects
`Attachments` and `ScheduledAt` per item, and that type simply omits them so the
rule holds at compile time. The older `IEnumerable<EmailMessage>` overload is
`[Obsolete]` for exactly that reason; send attachments or scheduled messages one
at a time through `EmailSendAsync`.

A batch is served one of two ways, chosen by SIZE alone, and both are success —
so if you need to know whether the mail is actually out, call
`EmailBatchSendAsync` and read `Queued`:

```csharp
BatchSendResponse batch = await senddart.EmailBatchSendAsync(messages, idempotencyKey: "nightly-2026-08-19");

if (batch.Queued)
{
    // 41-100 emails: accepted (HTTP 202) and delivered in the BACKGROUND. The
    // ids are real — EmailRetrieveAsync(id) works — but they start at
    // `scheduled` and nothing has been transmitted yet.
    Console.WriteLine($"{batch.QueuedCount} emails queued");
}
else
{
    // 1-40 emails: already handed to the mail service before the call returned.
    Console.WriteLine($"{batch.Data.Count} emails sent");
}
// An inline batch can leave out emails that cannot be mailed at all and still
// answer 200: batch.Errors lists them ({ Index, Name, Message }), else null.
// A batch that fails part way throws a SendDartException with Sent, SentCount,
// FailedIndex (the email that stopped it) and Errors.
```

`EmailBatchAsync` returns `batch.Data` and nothing else, so it cannot report the
queued case. An inline batch near the 40 boundary can also take ~100s
server-side, past the 30s default `SendDartClientOptions.Timeout` — raise it
for batches that large, and always pass an idempotency key so a client that
gives up mid-request can replay the recorded answer instead of re-sending.

### Contacts are DOMAIN-FIRST

Each sending domain has its own contact pool — the same address on two
domains is two records with separate consent. `Domain` is required on the
flat contacts API (and on segments, topics, campaigns, automations and
`EventSendAsync`):

```csharp
await senddart.ContactCreateAsync(new ContactCreateOptions
{
    Domain = "example.com",              // the pool the contact lands in
    Email = "user@example.com",
    FirstName = "Ada",
});
await senddart.ContactListAsync(new ContactListOptions { Domain = "example.com" });
await senddart.ContactRetrieveAsync(contactId);                        // by id (exact) …
await senddart.ContactRetrieveAsync("user@example.com", "example.com"); // … or by email + domain
await senddart.ContactUpdateAsync(new ContactUpdateOptions { Id = contactId, Unsubscribed = true });
await senddart.ContactDeleteAsync(contactId);

// Bulk import (array or CSV), segment membership and per-topic subscriptions
await senddart.ContactBatchAsync(audienceId, contacts, onConflict: "skip");
// Domain-first: import straight into a domain's pool, no audience id needed.
await senddart.ContactBatchInDomainAsync("yourdomain.com", contacts);
await senddart.ContactImportAsync(audienceId, csvText);
// Large CSV: upload, dry-run, then import the same storage key.
var upload = await senddart.ContactImportCreateUploadAsync(audienceId, "leads.csv", sizeBytes);
// … PUT the file to upload.UploadUrl …
var preview = await senddart.ContactImportPreviewAsync(audienceId, upload.StorageKey); // writes nothing
Console.WriteLine($"{preview.NewContacts} new, {preview.ExistingContacts} existing, {preview.InvalidRows} invalid");
await senddart.ContactImportStorageKeyAsync(audienceId, upload.StorageKey);
// Say what each CSV header is (email / first_name / last_name / unsubscribed /
// ignore / a property key); the preview echoes HeaderRow, HeaderIsData, Mapping.
var mapping = new Dictionary<string, string> { ["E-mail"] = "email", ["Notes"] = "ignore" };
await senddart.ContactImportPreviewAsync(audienceId, upload.StorageKey, mapping);
var imported = await senddart.ContactImportAsync(audienceId, new ContactImportOptions { StorageKey = upload.StorageKey, Mapping = mapping });
// imported.BadRows: the first skipped rows ({ Row, Reason }); imported.DuplicateRows: repeated emails
await senddart.ContactAddToSegmentAsync(contactId, segmentId);
await senddart.ContactUpdateTopicsAsync(contactId, new ContactTopicsUpdateOptions
{
    Topics = { new ContactTopicSetting { Id = topicId, Subscription = "opt_in" } },
});
// Addressing the contact by EMAIL? Say which domain's contact you mean:
await senddart.ContactAddToSegmentInDomainAsync("ada@example.com", segmentId, "yourdomain.com");
await senddart.ContactRetrieveTopicsInDomainAsync("ada@example.com", "yourdomain.com");
await senddart.ContactUpdateTopicsAsync("ada@example.com", new ContactTopicsUpdateOptions
{
    Domain = "yourdomain.com",
    Topics = { new ContactTopicSetting { Id = topicId, Subscription = "opt_out" } },
});

// Contact properties (custom fields / merge tags)
await senddart.ContactPropertyCreateAsync(new ContactPropertyCreateOptions { Key = "plan", Type = "string" });
```

### Campaigns, segments, topics (domain-required)

```csharp
var campaign = await senddart.CampaignCreateWithIdempotencyKeyAsync(new CampaignCreateOptions
{
    Domain = "example.com",              // REQUIRED: the contact pool it targets
    From = "Acme <hello@example.com>",
    Subject = "Product news",
    HtmlBody = "<p>…</p>",
    SegmentId = segmentId,               // optional subset
}, "spring-launch-1"); // optional key: a retried create cannot create or send a second campaign (CampaignCreateAsync has none)
await senddart.CampaignSendAsync(campaign.Id);                  // or scheduledAt: "2026-08-01T09:00:00Z"
// A manual batch: only the next 500 recipients not mailed yet (1–100000; repeat for the next batch).
// The key is optional: with it, a retry replays the first answer instead of sending the NEXT batch.
CampaignSendResult batch = await senddart.CampaignSendWithIdempotencyKeyAsync(campaign.Id,
    new CampaignSendOptions { RecipientLimit = 500 }, "spring-launch-batch-3");
// batch.Status ("queued" | "scheduled"), batch.ScheduledAt, batch.Recipients, batch.BatchId, batch.SelectedCount
await senddart.CampaignRetrieveStatsAsync(campaign.Id);
await senddart.CampaignRetrieveEngagementAsync(campaign.Id);    // who opened/clicked/replied
await senddart.CampaignTestAsync(campaign.Id, "me@example.com"); // "[Test] " subject, 1–5 recipients
await senddart.CampaignDuplicateAsync(campaign.Id);             // new draft copy
await senddart.CampaignSaveAsTemplateAsync(campaign.Id);        // new draft template
await senddart.CampaignUpdateAsync(campaign.Id, new CampaignUpdateOptions { Name = "Renamed" }); // rename: any status
await senddart.CampaignContinueSendingWithIdempotencyKeyAsync(campaign.Id, "spring-continue-1"); // resume a system-paused send (key optional)
await senddart.CampaignRetrieveBatchesAsync(campaign.Id);       // batches + remaining recipients

// Remove hard-bounced contacts: review, then confirm with the version you saw
var bounced = await senddart.CampaignRetrieveBouncedContactsAsync(campaign.Id);
await senddart.CampaignRemoveBouncedContactsAsync(campaign.Id, bounced.Version); // 409 if the list changed

// Follow-ups (campaign must be sending or sent; at most 5 active)
var followup = await senddart.CampaignCreateFollowupWithIdempotencyKeyAsync(campaign.Id, new CampaignFollowupCreateOptions
{
    Condition = "opened", DelayDays = 2, DelayHours = 0, HtmlBody = "<p>One more thing…</p>",
}, "spring-launch-followup-1"); // optional key, as on campaign create (CampaignCreateFollowupAsync has none)
await senddart.CampaignRetrieveFollowupAsync(campaign.Id, followup.Id);   // incl. DeliveryCounts
await senddart.CampaignUpdateFollowupAsync(campaign.Id, followup.Id, new CampaignFollowupUpdateOptions
{
    Condition = "opened", DelayDays = 3, DelayHours = 0, HtmlBody = "<p>v2</p>", // the full definition again
    ResendPreviouslySent = false,
});
await senddart.CampaignDeleteFollowupAsync(campaign.Id, followup.Id);     // cancels: { Canceled = true }
// CampaignRetrieveAsync(id).Followups lists every follow-up with its Mode. Only "manual" / "auto"
// ones (added with CampaignCreateFollowupAsync) are addressable above; one created INLINE through
// CampaignCreateOptions.Followups / CampaignUpdateOptions.Followups has Mode "legacy" and answers
// 404 there — replace those with CampaignUpdateAsync.

var recipients = await senddart.CampaignListRecipientsAsync(campaign.Id, new CampaignListRecipientsOptions
{
    Type = "clicked", Limit = 50,                                // page on with After = last row's Id
});
await senddart.CampaignListClickedLinksAsync(campaign.Id);       // [{ Url, Clicks }], most-clicked first

var segment = await senddart.SegmentCreateAsync(new SegmentCreateOptions
{
    Domain = "example.com",
    Name = "Subscribed",
    Filter = new SegmentFilterOptions { Status = "subscribed" },
});
await senddart.SegmentListAsync("example.com");
await senddart.SegmentListContactsAsync(segment.Id);            // preview who matches
var move = await senddart.SegmentMoveAsync(segment.Id, new SegmentMoveOptions
{
    DestinationId = otherSegmentId, All = true, Preview = true,  // count only
});
await senddart.SegmentMoveAsync(segment.Id, new SegmentMoveOptions
{
    DestinationId = otherSegmentId, All = true, ExpectedCount = move.Count, // 409 if it changed
});

await senddart.TopicCreateAsync(new TopicCreateOptions
{
    Domain = "example.com",
    Name = "Product updates",
    DefaultSubscription = "opt_in",
});
```

### Templates

```csharp
var tmpl = await senddart.TemplateCreateAsync(new TemplateCreateOptions
{
    Name = "Welcome", Subject = "Welcome, {{first_name}}!", HtmlBody = "<p>Hi {{first_name}}</p>",
});
await senddart.TemplatePublishAsync(tmpl.Id);
await senddart.EmailSendAsync(new EmailMessage
{
    From = from, To = to,                // omit Subject -> the template's is used
    TemplateId = tmpl.Id,
    Variables = new() { ["first_name"] = "Ada" },
});
```

The template only fills fields you leave out: omit `From` / `ReplyTo` / `Subject`
and its own values apply, but a `Subject` you *do* pass wins over the template's.
`Template` carries `FolderId` and `CreatedBy`; list one folder with
`TemplateListAsync(new TemplateListOptions { FolderId = folderId })` (or
`TemplateListOptions.RootFolder` for templates in none), and narrow any list
with `Search` (name, alias or subject) and `Status` (`draft` | `published`).
Templates must be published before they can be sent (an unpublished one is a
422 `validation_error`), and pairing `TemplateId`/`Template` with `HtmlBody` or
`TextBody` is rejected — pick one.

### Automations & events

Every automation belongs to one of your sending domains — `Domain` is
required on create, and `EventSendAsync` names the domain it targets, so the
same event name across several products can never trigger the wrong automation.

```csharp
var automation = await senddart.AutomationCreateAsync(new AutomationCreateOptions
{
    Name = "Welcome series",
    Domain = "yourdomain.com",
    Trigger = "contact.created",
});
await senddart.AutomationAddStepAsync(automation.Id, new AutomationAddStepOptions
{
    Type = "send_email",
    Config = new() { ["template_id"] = "tmpl_welcome" },
});

// Fire a custom event — only yourdomain.com's automations are triggered
await senddart.EventSendAsync(new EventSendOptions
{
    Name = "signup.completed",
    Domain = "yourdomain.com",
    Email = "user@example.com",
    Data = new() { ["plan"] = "pro" },
}, idempotencyKey: "signup-user-1"); // optional: a retry cannot record (and enroll) it twice
// .RunLimitReached: the plan's automation-run limit kept the contact out of a NEW
// enrolment (the event is still recorded; this used to be a 429)

// Inspect execution (optionally filtered by run status)
var runs = await senddart.AutomationListRunsAsync(automation.Id, new AutomationRunListOptions
{
    Limit = 25, Status = new[] { "failed", "running" }, CreatedAfter = "2026-11-01",
});
await senddart.AutomationRetrieveRunAsync(automation.Id, runs.Data[0].Id);
await senddart.AutomationCancelRunAsync(automation.Id, runs.Data[0].Id); // Cancelled false if it had finished
await senddart.EventRetrieveAsync("signup.completed");           // definition by id or name
await senddart.AutomationDuplicateAsync(automation.Id);          // copy starts disabled
```

List rows carry `Runs` (total runs), and a row's `Status` may read `draining`
(disabled, with contacts still mid-flow). Turning an automation back on while
contacts have waited more than an hour is a 409 `waiting_enrollments` that
changes nothing; repeat it with `OnWaiting`:

```csharp
try
{
    await senddart.AutomationUpdateAsync(id, new AutomationUpdateOptions { Status = "enabled" });
}
catch (SendDartException ex) when (ex.Name == "waiting_enrollments")
{
    Console.WriteLine($"{ex.Waiting} waiting since {ex.Oldest}");
    await senddart.AutomationUpdateAsync(id, new AutomationUpdateOptions
    {
        Status = "enabled",
        OnWaiting = "resume",            // or "skip_waiting": new contacts only
    });
}
```

Enabling a scheduled (`senddart:schedule`) automation whose contact pool is
bigger than the automation runs your plan has left throws a 409
`insufficient_automation_runs` (never retried); `ex.Extra["contacts"]` and
`ex.Extra["runs_left"]` give the numbers. Upgrade, or set `AllowPartial = true`
to enable it anyway — contacts past the limit are skipped when it fires.

### Webhooks & signature verification

```csharp
var hook = await senddart.WebhookCreateAsync(new WebhookCreateOptions
{
    Endpoint = "https://yourapp.com/hooks/senddart",
    Events = { "email.delivered", "email.bounced", "email.unsubscribed" },
});
// hook.SigningSecret is shown ONCE — store it now.
```

Endpoints must be `https://` and must not resolve to a private address. Event
names come from a fixed vocabulary — `email.sent`, `email.delivered`,
`email.delivery_delayed`, `email.bounced`, `email.complained`, `email.opened`,
`email.clicked`, `email.failed`, `email.scheduled`, `email.suppressed`,
`email.received`, `email.replied`, `email.unsubscribed`, `contact.created`,
`contact.updated`, `contact.deleted`, `contact.topics.updated`,
`domain.created`, `domain.updated`, `domain.deleted`, `suppression.added`,
`suppression.removed`, `topic.created`, `topic.updated`, `topic.deleted`,
`inbox.created`, `inbox.updated`, `inbox.deleted`, `inbox.email.received`,
`inbox.email.sent`, `inbox.thread.created`, `inbox.thread.assigned`,
`inbox.thread.unassigned`, `inbox.thread.folder.updated`,
`inbox.thread.labels.updated`, `inbox.draft.created`, `inbox.draft.updated`,
`inbox.draft.deleted`, `inbox.draft.sent` — anything else is a 422.

What an endpoint was sent, and replays:

```csharp
await senddart.WebhookListEventsAsync(hook.Id, new WebhookListEventsOptions { Status = "failed", Type = "email.bounced" });
await senddart.WebhookRetrieveEventAsync(hook.Id, "msg_…");      // Payload = the posted { type, created_at, data }
await senddart.WebhookListEventAttemptsAsync(hook.Id, "msg_…");  // every attempt
await senddart.WebhookReplayEventAsync(hook.Id, "msg_…");        // one attempt, now
```

`WebhookTestAsync` returns the result (`Ok`/`Delivered` true, `Status`) when your
endpoint accepted the test. A **failed** delivery throws a `SendDartException`
named `webhook_delivery_failed` (HTTP 422) — `WebhookReplayEventAsync` does the
same — with the attempt's fields in `ex.Extra`: `delivered` (false), `status`
(your endpoint's HTTP status, when it responded) and `error` (e.g.
`lookup_failed`). Testing a disabled endpoint is a 422 `validation_error`.
(Before 1.2.0 a failed test returned `Ok == false` instead.)

```csharp
try
{
    await senddart.WebhookTestAsync(webhookId);
}
catch (SendDartException ex) when (ex.Name == "webhook_delivery_failed")
{
    ex.Extra.TryGetValue("status", out var status);
    Console.Error.WriteLine($"test delivery failed: {ex.Message} (status {status})");
}
```

Verify a delivery in your endpoint (pure local HMAC-SHA256; pass the EXACT raw
request body, not re-serialized JSON):

```csharp
var result = WebhookSignature.Verify(rawBody, new Dictionary<string, string>
{
    ["svix-id"] = Request.Headers["svix-id"]!,
    ["svix-timestamp"] = Request.Headers["svix-timestamp"]!,
    ["svix-signature"] = Request.Headers["svix-signature"]!,
}, signingSecret);

if (!result.Valid) return Unauthorized(result.Reason);
```

(Also available as `senddart.WebhookVerify(...)` on the client.)

### Suppressions

```csharp
await senddart.SuppressionCreateAsync(new SuppressionCreateOptions { Email = "a@b.com" });
await senddart.SuppressionListAsync(new SuppressionListOptions { Origin = "bounce", Search = "acme.com", Limit = 50 });
await senddart.SuppressionRetrieveAsync("a@b.com");              // by id or address
await senddart.SuppressionDeleteAsync("a@b.com");                // by address: every row for it
var added = await senddart.SuppressionBatchAddAsync(new SuppressionBatchAddOptions { Emails = new[] { "a@b.com", "c@d.com" } });
// added.Skipped says why any were not (invalid / duplicate / already_listed)
await senddart.SuppressionBatchRemoveAsync(new SuppressionBatchRemoveOptions { Ids = new[] { "17" }, Emails = new[] { "c@d.com" } });
```

### Inboxes

Shared inboxes with conversations, labels, drafts and agent settings. Path ids
come first, in path order. Sends (reply, forward, draft send) need a
full-access key and accept an `idempotencyKey`:

```csharp
var inbox = await senddart.InboxCreateAsync(new InboxCreateOptions
{
    EmailAddress = "support@yourdomain.com", Name = "Support",
    Receiving = "domain",                 // when the domain does not receive yet
}); // inbox.DomainStatus: the domain's verification status, or null
// Bring in mail sent to the address before the inbox existed (and anything missed):
InboxImportResult import;
do { import = await senddart.InboxImportAsync(inbox.Id); } while (import.More);
await senddart.InboxLabelCreateAsync(inbox.Id, new InboxLabelCreateOptions { Name = "VIP", Color = "red" });

var threads = await senddart.InboxThreadListAsync(inbox.Id, new InboxThreadListOptions { Unread = true, Limit = 25 });
await senddart.InboxThreadSearchAsync(inbox.Id, new InboxThreadSearchOptions { Query = "invoice has:attachment" });
await senddart.InboxThreadUpdateAsync(inbox.Id, threadId, new InboxThreadUpdateOptions
{
    Folder = "archive", Read = true, Assignee = Patch.Clear<string>(),   // unassign
});
await senddart.InboxThreadAddLabelsAsync(inbox.Id, threadId, new InboxThreadAddLabelsOptions { Labels = new[] { labelId } });
// Oldest first, up to 100 a page; while emails.HasMore, pass After = the last email's Id.
var emails = await senddart.InboxThreadListEmailsAsync(inbox.Id, threadId, new PaginationOptions { Limit = 100 });
await senddart.InboxThreadReplyAsync(inbox.Id, threadId, emails.Data[^1].Id,
    new InboxThreadReplyOptions { TextBody = "Thanks!" }, idempotencyKey: "reply-123");
await senddart.InboxThreadForwardAsync(inbox.Id, threadId, emails.Data[^1].Id,
    new InboxThreadForwardOptions { To = "ops@yourdomain.com" });

var draft = await senddart.InboxDraftCreateAsync(inbox.Id, new InboxDraftCreateOptions
{
    Mode = "reply", EmailId = emails.Data[^1].Id, TextBody = "Draft",
});
await senddart.InboxDraftSendAsync(inbox.Id, draft.Id);

await senddart.InboxAgentUpdateAsync(inbox.Id, new InboxAgentUpdateOptions
{
    Instructions = "Be brief.", Actions = new[] { "draft_reply" },
    Tone = new InboxAgentTone { Length = 20, Register = 40 },     // settings only
});
```

A reply, forward or draft send answers an `InboxSendResult` whose `Suppressed`
lists the recipients left out because they are on the suppression list, and
whose `SkippedAttachments` names any original files that could not be attached.

Inbox-rule refusals are a 422 `validation_error` (or 404 `not_found`) with a
machine-readable `code`, e.g. `receiving_choice_required` — read it from
`ex.Extra["code"]`.

### Account, logs, API keys, usage, reputation, polls

```csharp
Account me = await senddart.AccountRetrieveAsync();             // GET /user: plan, status, timezone
await senddart.LogListAsync(new LogListOptions { Limit = 100, Method = "POST", Status = 429 });
await senddart.ApiKeyListAsync();
ApiKeyCreated key = await senddart.ApiKeyCreateAsync(new ApiKeyCreateOptions
{
    Name = "CI", Permission = "sending_access", DomainIds = new[] { domainId },
});                                                              // key.Token: the secret, shown once
await senddart.ApiKeyUpdateAsync(key.Id, new ApiKeyUpdateOptions { Name = "CI (old)" });
await senddart.ApiKeyDeleteAsync(key.Id);
Usage usage = await senddart.UsageRetrieveAsync();               // meters; a null Limit = unlimited
SendingCapacity cap = await senddart.ReputationRetrieveAsync();  // GET /reputation: sending capacity
// cap.Account.Status: healthy / watch / throttled / paused / blocked;
// cap.Account.Hourly.Remaining (a null Limit = no limit); cap.Account.LiftsWhen;
// cap.Account.NextStage (Requires / Progress); cap.Domains: one entry per domain with its own state
await senddart.PollListAsync();
await senddart.PollRetrieveAsync(emailId);
```

**Creating, updating and revoking keys needs a full-access key** (or the
dashboard). A sending-only key gets 401 `restricted_api_key`, so a leaked
sending key cannot mint itself a wider one.

A listed API key's `Token` is only the 8-character display prefix (e.g.
`mb_ab12`); the full secret is returned once, by `ApiKeyCreateAsync`.
`TotalUses` counts the requests it has authenticated and `CreatedBy` names who
created it (null when not recorded).

### Pagination

`*ListAsync` methods accept optional cursor pagination:

```csharp
await senddart.CampaignListAsync(new PaginationOptions { Limit = 25, After = "cursor_abc" });
```

`limit` is an integer 1–100 (default 20); `After` and `Before` are item ids and
are mutually exclusive. Responses are `{ object: "list", has_more, data }` —
there is no total and no next-cursor: page forward with the last row's `Id`.
Note that several list endpoints (domains, api keys, topics, campaigns,
contacts, segments, contact properties, polls) ignore the default of 20 when you
pass no pagination options at all and return up to **1,000** rows in one
response, while templates, webhooks, audiences, automations, automation runs and
events cap at 20. That 1,000 is a ceiling, not a promise: `HasMore` stays
truthful when it bites, so always page with `After` rather than assuming one
call drained the collection.

`SendDartPagination.ListAllAsync` does that walk for you as an
`IAsyncEnumerable<T>`, fetching pages lazily (100 rows per request by default):

```csharp
await foreach (var contact in SendDartPagination.ListAllAsync(
    (page, ct) => senddart.ContactListAsync(new ContactListOptions { Domain = "example.com", Limit = page.Limit, After = page.After }, ct),
    c => c.Id))
{
    Console.WriteLine(contact.Email);
}
```

### Idempotency

`EmailSendAsync` and `EmailBatchAsync` (and the other methods listed below)
accept an idempotency key so a retry cannot send twice:

```csharp
await senddart.EmailSendAsync(message, idempotencyKey: "order-123");
```

- The key is **1–255 characters**, measured after the server trims it — 255, not
  256. `SendDartClient.MaxIdempotencyKeyLength` carries that number. The client
  sends the key verbatim and lets the **server** be the authority: an
  out-of-range key comes back as 400 `invalid_idempotency_key`
  (a `SendDartException`), not a local `ArgumentException`.
- Replaying a completed key returns the original response. Reusing it with a
  different payload is 409 `invalid_idempotent_request`; while the first request
  is still in flight it is 409 `concurrent_idempotent_requests`.
- **The sends honour the header** — `EmailSendAsync`, `EmailBatchAsync` /
  `EmailBatchSendAsync`, `ReceivedEmailReplyWithIdempotencyKeyAsync` /
  `ReceivedEmailForwardWithIdempotencyKeyAsync`, `CampaignTestAsync` and the inbox
  sends (`InboxThreadReplyAsync`, `InboxThreadForwardAsync`, `InboxDraftSendAsync`)
  — **and so do the campaign calls and event send**
  (`CampaignCreateWithIdempotencyKeyAsync`,
  `CampaignCreateFollowupWithIdempotencyKeyAsync`,
  `CampaignSendWithIdempotencyKeyAsync`,
  `CampaignContinueSendingWithIdempotencyKeyAsync`, `EventSendAsync`): a
  retried call with the same key cannot create or send a second campaign,
  follow-up, batch or event. The `idempotencyKey` parameter on
  `EventCreateAsync` is sent but ignored by the API — retrying it creates a
  second record. De-duplicate on your side instead.
- With a key, these calls are also retried automatically after a generic 503;
  without one they are not.

## Documentation

Full docs: <https://www.senddart.com/docs>

## License

MIT

## Recovery and tracking contracts

Use a stable, unique operation key for each intended send, batch, reply,
forward, campaign test send, inbox reply/forward/draft send, campaign /
follow-up create, campaign send or continue, or event send. Keep the same key
and payload when recovering that operation. These are the supported idempotent
endpoints; event create does not implement this header. Existing calls without
options still work.

```csharp
await senddart.ReceivedEmailReplyWithIdempotencyKeyAsync(id, reply, "reply-operation-1");
await senddart.ReceivedEmailForwardWithIdempotencyKeyAsync(id, forward, "forward-operation-1");
DomainTrackingHealth health = await senddart.DomainTrackingHealthAsync(domainId);
```

Automatic retries consider only 429/503. They stop on an original email `id`,
positive `sent_count`, nonempty `sent` or `reserved`, or `batch_incomplete`.
An ordinary rate limit (`rate_limit_exceeded`, or a `reputation_limit_exceeded`
marked retryable) can retry; a quota 429 never does. A generic 503 can retry a
read or a send with the same supported key. Other writes retry only documented
pre-processing rejections (`service_unavailable`, `sending_service_unavailable`,
`sending_configuration_unavailable`, `contacts_busy`, `contacts_timeout`).
A `Retry-After` above 30 seconds is not waited out: the exception is thrown
with the wait on `RateLimit.RetryAfter`. No network/body-read failure
(`network_error`, timeouts included), 409, 422, or other 5xx is retried
automatically.
The default transport refuses redirects; a custom transport/client must enforce
its own policy.

On a failed or unconfirmed send, inspect `id` with the email retrieval method
before creating another send. A 422 with an ID can identify an uncertain
provider handoff; 422 does not always mean nothing happened. For interrupted
batches, `sent` contains confirmed sends, `reserved` contains the original
attempted prefix (including uncertain handoffs), and `unsent_count` counts the
never-attempted tail. Do not resend the full batch or the reserved prefix under
a new key. Reconcile original IDs first, then submit only known unattempted
items as a new operation. Recovery fields remain available in the full error
body as well as language-specific fields/accessors.

Tracking health returns `custom_host`, `status` (`none`, `ready`, or
`unavailable`; older servers answer `shared` instead of `none`), and
`checked_at`. `none` means the domain has no tracking subdomain, so its mail is
sent untracked. Configure custom tracking through the domain
API and check health before relying on it. A healthy endpoint cannot guarantee
an open event: recipients may block images, and coupon redemption alone is not
proof that the tracking pixel loaded. SDKs preserve supplied HTML/text and do
not infer opens or rewrite editor spacing.

Campaign cancellation also stops pending follow-ups for an already-sent
campaign while retaining its sent history. Permanent received-email deletion
acknowledges a durable cleanup request; attachment/object cleanup can finish
asynchronously. Retrying that deletion is safe; it cannot be undone after the
purge request is accepted.
