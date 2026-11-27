# senddart-java

Official Java SDK for the [SendDart](https://www.senddart.com) email API — send transactional and marketing email from your own verified domain.

- **Zero dependencies** — built on `java.net.http.HttpClient` with hand-rolled JSON.
- **Java 11+**.

## Install

### Maven

```xml
<dependency>
  <groupId>com.senddart</groupId>
  <artifactId>senddart</artifactId>
  <version>1.3.0</version>
</dependency>
```

### Gradle

```groovy
implementation 'com.senddart:senddart:1.3.0'
```

The jar is plain JVM bytecode compiled for **Java 11**, so it is consumable
unchanged from **Kotlin** (and any other JVM language) — there is no separate
Kotlin artifact, and the same Gradle line works in a `build.gradle.kts`.

## Usage

First, get an API key from your SendDart dashboard.

```java
import com.senddart.SendDart;
import com.senddart.SendDartException;
import com.senddart.SendDartResponse;
import com.senddart.requests.SendEmailRequest;

public class Main {
    public static void main(String[] args) {
        SendDart senddart = new SendDart("mb_xxxxxxxxx");

        SendEmailRequest request = SendEmailRequest.builder()
                .from("Acme <hi@yourdomain.com>")
                .to("delivered@test.senddart.com")
                .subject("Hello from SendDart")
                .html("<p>Your first email 🎉</p>")
                .build();

        try {
            SendDartResponse response = senddart.emails().send(request);
            System.out.println("sent " + response.getString("id"));
        } catch (SendDartException e) {
            System.err.println(e.getStatusCode() + " " + e.getName() + ": " + e.getMessage());
        }
    }
}
```

`delivered@test.senddart.com` is SendDart's delivery simulator — safe to send to
while you wire things up. Do not point examples at `example.com`: it is a
blocked recipient domain, and a send to it fails with
`422 validation_error` / "All to recipients are suppressed".

### Responses and errors

Every method returns a `SendDartResponse` wrapping the raw JSON body with
dotted-path helper getters — `getString("id")`, `getBoolean("has_more")`,
`getList("data")`, `getString("data.0.id")` (numeric segments index into
lists), `asMap()`, and `raw()` for the exact body text. Binary downloads
(received-email attachments, raw MIME) return `byte[]` instead.

Any non-2xx response throws `SendDartException` carrying the API error
envelope: `getStatusCode()`, `getName()`, `getMessage()`.

Branch on `getName()` plus `getStatusCode()` — never on message text, which is
scrubbed server-side and is not a stable contract. A name does not imply a
status either: `validation_error` is 422 most of the time, but 403 for a
missing `User-Agent` and 409 for a duplicate contact-property key.

Some errors add fields on top of the envelope, reachable through `getBody()`,
the dotted-path `get(...)`, or the `getLimit()` shortcut:

```java
try {
    senddart.emails().send(request);
} catch (SendDartException e) {
    if (e.getLimit() != null) {                       // plan / quota rejection
        System.out.println("used " + e.get("limit.used") + " of " + e.get("limit.limit"));
        System.out.println("upgrade to " + e.get("limit.next_plan.name"));
    }
    if (e.getReputation() != null) {                  // reputation gate
        // reason (e.g. warming_up, complaint_throttle), limit_window (hourly / daily),
        // lifted_by, next_stage — the same shapes as reputation().get()
        System.out.println(e.get("reputation.reason") + ": " + e.get("reputation.lifts_when"));
    }
    // Any partial batch failure carries `sent` and `sent_count`, key or not —
    // the key only changes the status (a keyless partial is downgraded to 422
    // so nothing auto-retries it); reputation errors carry `reputation`.
    // getFailedIndex() is the email that stopped it; getErrors() lists the
    // emails left out because they could not be mailed ({ index, name, message }).
    // A batch that succeeds with some left out answers 200 with `errors` in its body.
}
```

Enabling an automation whose contacts have been waiting more than an hour is
a `409 waiting_enrollments`. It is not retried; read `getWaiting()` (how many)
and `getOldest()` (ISO due time, or `null`), then repeat the update with
`onWaiting(...)` — see [Automations & events](#automations--events).

### Response headers

Every `SendDartResponse` carries the headers of its own call, and every
`SendDartException` carries the headers of the failed one — both as a
read-only, case-insensitive map plus a typed `RateLimit` view of
`RateLimit-Limit` / `RateLimit-Remaining` / `RateLimit-Reset` / `Retry-After`
(each `null` when absent):

```java
SendDartResponse res = senddart.emails().send(request);
Integer left = res.rateLimit().remaining();
String requestId = res.header("x-request-id");

try {
    senddart.emails().send(request);
} catch (SendDartException e) {
    if (e.getStatusCode() == 429) {
        Long wait = e.getRateLimit().retryAfterSeconds(); // null for an HTTP-date
    }
}

// The client also remembers the most recent response (status + headers),
// success or error — the only way to read headers of the calls that return
// byte[] or String (attachment downloads, recordsCsv):
ResponseMeta last = senddart.lastResponse();
```

`lastResponse()` is thread-safe, but with several threads sharing one client
it is whichever response landed last — read the per-call `headers()` /
`getHeaders()` when you need a specific request's values. No existing method
signature changed to make room for headers.

The SDK always sends a non-empty `User-Agent`. If you build an `ApiClient`
yourself, keep it non-empty — the API rejects requests without one with a 403
`validation_error` before authentication even runs.

### Attachments

Attach files by hosted URL (`path`, fetched at send time) or inline base64 (`content`):

```java
SendEmailRequest request = SendEmailRequest.builder()
        .from("Acme <hi@yourdomain.com>")
        .to("delivered@test.senddart.com")
        .subject("Your invoice")
        .html("<p>Invoice attached.</p>")
        .attachment(Attachment.builder()
                .filename("invoice.pdf")
                .path("https://yourdomain.com/invoices/invoice.pdf")
                .build())
        .attachment(Attachment.builder()
                .filename("report.csv")
                .content(base64Content)
                .contentType("text/csv")
                .build())
        .build();
```

### Options

```java
// Override the API host:
SendDart senddart = new SendDart("mb_xxxxxxxxx", "https://www.senddart.com/api");
// Per-request timeout and retry budget (defaults: 30s, 2 retries; null timeout = none):
SendDart senddart = new SendDart("mb_xxxxxxxxx", "https://www.senddart.com/api", Duration.ofSeconds(60), 2);
// Inject a custom transport (e.g. for tests):
SendDart senddart = new SendDart("mb_xxxxxxxxx", "https://www.senddart.com/api", myTransport);
```

**Timeouts.** A few routes legitimately run longer than 30 s, so the default
transport gives a request to one of them **max(timeout, floor)** however low
the timeout is set — giving up early would leave you unable to tell whether the
work took effect:

| Route | Method | Floor |
|-------|--------|-------|
| `POST /emails/batch` | `batch().sendEmails`, `emails().batch` | 120 s |
| `POST /contacts/batch`, `POST /audiences/:id/contacts/batch` | `contacts().batch` | 120 s |
| `POST /audiences/:id/contacts/import`, `.../import/preview` | `contacts().importCsv`, `contacts().previewImport` | 300 s |
| `POST /audiences/:id/contacts/import-sheet` | `audiences().importSheet` | 120 s |
| `POST /automations/:id/ai` | `automations().createWithAi` | 120 s |
| `POST /segments/:id/move` | `segments().move` | 300 s |

A `null` (no) timeout stays unbounded on every route, and a timeout above a
floor is kept. A custom `HttpTransport` receives each request as it is — the
timeout, the floors (`DefaultHttpTransport.timeoutFor(method, url, timeout)`
gives a route's floor) and retries are its own to apply.

## Resources

One accessor per resource, each following a consistent
(`create` / `get` / `list` / `update` / `remove`, plus resource-specific verbs) shape:

`emails()` (with nested `emails().receiving()`), `batch()`, `domains()`,
`audiences()`, `contacts()`, `contactProperties()`, `campaigns()`,
`segments()`, `topics()`, `templates()`, `automations()`, `webhooks()`,
`logs()`, `events()`, `apiKeys()`, `polls()`, `account()`, `suppressions()`,
`inboxes()` (with `labels()`, `threads()`, `drafts()`, `agent()`), `usage()`,
`reputation()`.

Read-only resources expose only the verbs they support — `polls()` is
list/get, and `account()`, `usage()` and `reputation()` are get-only.

```java
// Emails
senddart.emails().send(request);
senddart.emails().list(ListParams.builder().limit(20).after(cursor).build());
senddart.emails().list(ListEmailsParams.builder()   // server-side filters
        .status("bounced").search("acme.com").domainId(domainId).build());
// `folder` takes one of outbox / sent / scheduled / failed (the
// ListEmailsParams.FOLDER_* constants); any other value is rejected (422).
senddart.emails().list(ListEmailsParams.builder()
        .folder(ListEmailsParams.FOLDER_SCHEDULED).build());
// Engagement, one-off-only, and a created-at window (ISO 8601). The window is
// `createdAfter`/`createdBefore` because `after`/`before` are the cursors.
senddart.emails().list(ListEmailsParams.builder()
        .engagement(ListEmailsParams.ENGAGEMENT_OPENED)   // delivered / opened / clicked /
                                                          // replied / bounced / complained
        .campaignScope(ListEmailsParams.CAMPAIGN_SCOPE_DIRECT) // no campaign mail
        .createdAfter("2026-01-01T00:00:00Z")
        .createdBefore("2026-01-31T00:00:00Z")
        .build());
senddart.emails().sources();   // per-campaign / automation send metrics,
                                 // plus "api" and "individual" roll-up rows
// Resend-style filters: several statuses, the sending API key, `query`
senddart.emails().list(ListEmailsParams.builder()
        .statuses("bounced", "complained").apiKeyId("42").query("acme.com").build());
// Delivery metrics over UTC days (default: the last 7), split by dimension
senddart.emails().metrics(EmailMetricsParams.builder()
        .startDate("2026-11-01").endDate("2026-11-07")
        .dimensions(EmailMetricsParams.DIMENSION_PERIOD, EmailMetricsParams.DIMENSION_DOMAIN)
        .build());
senddart.emails().share(id);   // public read-only link, valid 48 h (replaces the last one)
senddart.emails().get(id);
senddart.emails().listAttachments(id);
senddart.emails().getAttachment(id, attachmentId);
senddart.emails().update(id, "2026-08-05T11:52:01.858Z"); // reschedule
senddart.emails().cancel(id);

// Inbound email
senddart.emails().receiving().list();
senddart.emails().receiving().list(ListReceivedEmailsParams.builder()
        .search("invoice").createdAfter("2026-11-01T00:00:00Z").build()); // `query` is an alias
senddart.emails().receiving().listAddresses(); // per-address inbound stats
senddart.emails().receiving().get(id);           // incl. `read` / `read_at`
senddart.emails().receiving().update(id, true);    // mark read (false = unread)
byte[] file = senddart.emails().receiving().getAttachment(id, attachmentId);
byte[] mime = senddart.emails().receiving().getRaw(id);
senddart.emails().receiving().forward(id,
        ForwardEmailRequest.builder().from("you@yourdomain.com").to("delivered@test.senddart.com").build());
senddart.emails().receiving().reply(id,
        ReplyEmailRequest.builder().from("you@yourdomain.com").html("<p>Thanks!</p>").build());

// Batch send — up to 100 emails. Items reject `attachments` and
// `scheduled_at`; send those individually via emails().send(...).
// Up to 40 go out inline (200). 41-100 are ACCEPTED AND QUEUED (202):
// `queued`/`queued_count` are set and the ids are real, but nothing has been
// transmitted yet — check res.statusCode() == 202 before treating a batch as
// sent, and poll emails().get(id) for the outcome. An inline batch near the 40
// boundary can take ~100s server-side; the default transport waits at least
// 120s on this route (see Options), and an Idempotency-Key makes a retry safe.
senddart.batch().sendEmails(List.of(batchRequest1, batchRequest2));

// Domains (incl. claiming a domain verified elsewhere)
senddart.domains().create(CreateDomainRequest.builder().name("example.com")
        .customTracking(true).build()); // optional: tracking from the domain's own host
senddart.domains().verify(id);
senddart.domains().claim(ClaimDomainRequest.builder().name("example.com").build());
senddart.domains().verifyClaim(id);
senddart.domains().mxCheck("example.com");   // inbound MX pre-flight
String csv = senddart.domains().recordsCsv(id); // DNS records as text/csv
// tracking_active: true only when open/click tracking is on AND the tracking subdomain is verified
Boolean tracked = senddart.domains().get(id).getBoolean("tracking_active");

// Account behind the API key
SendDartResponse me = senddart.account().get();
me.getString("plan");            // effective plan (a lapsed paid plan reads as what you're capped at)
me.getString("account_status");  // active / suspended / closed
```

**Automatic DNS setup is retired.** `detectDns`, `applyCloudflareDns`,
`applyGoDaddyDns` and `applyNamecheapDns` are `@Deprecated`: since 2026-10-15
the API answers them with `410 dns_setup_disabled`. Add the records from
`domains().get(id)` or `domains().recordsCsv(id)` at your DNS provider instead.
The methods stay until 2.0.

### Contacts are DOMAIN-FIRST

Each sending domain has its own contact pool — the same address on two domains
is two records with separate consent. `domain` is required on the flat
`/contacts` API (pass `audienceId` instead to use the nested audience API):

```java
senddart.contacts().create(CreateContactRequest.builder()
        .domain("example.com")
        .email("ada@lovelace.dev")
        .firstName("Ada")
        .property("plan", "pro")
        .build());

senddart.contacts().list("example.com");
senddart.contacts().get(contactId);                          // by id (exact)
senddart.contacts().get("ada@lovelace.dev", "example.com");  // by email + domain
senddart.contacts().update(UpdateContactRequest.builder()
        .id(contactId).unsubscribed(true).build());
senddart.contacts().remove(contactId);

// Bulk import (array or CSV) + segment membership + topics
senddart.contacts().batch(BatchContactsRequest.builder()
        .audienceId(audienceId)
        .contact(ContactInput.builder().email("a@b.com").build())
        .onConflict("skip")
        .build());
// Domain-first: import straight into a domain's pool, no audience id needed.
senddart.contacts().batch(BatchContactsRequest.builder()
        .domain("yourdomain.com")
        .contact(ContactInput.builder().email("a@b.com").build())
        .build());
senddart.contacts().importCsv(ImportContactsRequest.builder()
        .audienceId(audienceId).csv("email,company\na@b.com,Acme").build());

// Inline CSV is capped at 5 MB / 10,000 rows. For bigger files, mint a
// presigned URL, PUT the file to it yourself, then import by storage key:
SendDartResponse upload = senddart.contacts()
        .createImportUpload(audienceId, "contacts.csv", fileSizeBytes);
// ... PUT the bytes to upload.getString("upload_url") — do not log that URL ...
// Optional dry run — counts, columns, warnings and a 20-row sample; nothing is written.
SendDartResponse preview = senddart.contacts()
        .previewImport(audienceId, upload.getString("storage_key"));
preview.getInt("new_contacts");
preview.getList("header_row");          // plus header_is_data and the `mapping` used
// Optional: say what each CSV header is (email / first_name / last_name /
// unsubscribed / ignore / a property key) — previewImport(id, key, mapping) too.
senddart.contacts().importCsv(ImportContactsRequest.builder()
        .audienceId(audienceId)
        .storageKey(upload.getString("storage_key"))
        .mapping("E-mail", "email").mapping("Notes", "ignore")
        .build());

senddart.contacts().addToSegment(contactId, segmentId);
senddart.contacts().listSegments(contactId);
senddart.contacts().updateTopics(contactId, UpdateContactTopicsRequest.builder()
        .optIn(topicId).build());
// A contact addressed by email that exists on several domains: say which one.
senddart.contacts().addToSegment("jane@example.com", segmentId, "example.com");
// (also removeFromSegment / listSegments / getTopics with a trailing domain,
// and UpdateContactTopicsRequest.builder().domain(...)). A CSV import's answer
// names the first skipped rows (`bad_rows`: row, reason) and counts `duplicate_rows`.

// Contact properties (custom merge-tag fields)
senddart.contactProperties().create(CreateContactPropertyRequest.builder()
        .key("plan").type("string").build());
```

### Campaigns, segments, topics — also domain-first

`domain` picks the contact pool the campaign/segment/topic targets and is
REQUIRED on create (and on segment/topic list):

```java
senddart.campaigns().create(CreateCampaignRequest.builder()
        .domain("example.com")
        .from("Acme <hi@example.com>")
        .subject("Launch day")
        .html("<h1>We shipped!</h1>")
        .segmentId(segmentId)
        .build());
senddart.campaigns().send(id);                        // now
senddart.campaigns().send(id, "2026-08-05T11:00:00Z"); // scheduled (max 30 days out)
senddart.campaigns().send(id, null, null, "launch-send-1"); // now, with an Idempotency-Key
// A manual batch: only the next 500 recipients not attempted yet. The answer has
// id, batch_id, selected_count, status, scheduled_at and recipients. Repeat for
// the next batch once it finished. Without a key, read batches(id) after a
// timeout first: a repeated call sends the NEXT batch. With one, a retry
// replays the first answer.
SendDartResponse sent = senddart.campaigns().sendBatch(id, 500, null, null, "batch-3");
sent.getString("batch_id"); sent.getInt("selected_count");
senddart.campaigns().stats(id);
senddart.campaigns().engagement(id); // who opened / clicked / replied
senddart.campaigns().ab(id);         // A/B winner evaluation
senddart.campaigns().recipients(id, ListCampaignRecipientsParams.builder()
        .type("clicked").limit(50).build());  // page on with .after(lastRow.id)
senddart.campaigns().clickedLinks(id);        // [{ url, clicks }], most-clicked first
senddart.campaigns().update(id, UpdateCampaignRequest.builder().name("Q3 launch").build());
                                     // a name-only rename works in any status;
                                     // anything else needs a draft

senddart.campaigns().duplicate(id);       // new draft copy -> { object, id, name }
senddart.campaigns().saveAsTemplate(id);  // new draft template -> { object, id, name }
senddart.campaigns().test(id, List.of("me@yourdomain.com"));        // "[Test] " subject,
senddart.campaigns().test(id, "a@yourdomain.com, b@yourdomain.com", // 1-5 addresses;
        "test-op-1");                     // optional Idempotency-Key
senddart.campaigns().continueSending(id, "continue-1"); // resume a server-paused campaign
                                          // (`continue` is a Java keyword); key optional
senddart.campaigns().batches(id);         // daily-batch progress (not a paged list)

// Clean bounced contacts out of the audience: review, then remove that exact set.
SendDartResponse bounced = senddart.campaigns().bouncedContacts(id); // { count, sample, version }
senddart.campaigns().removeBouncedContacts(id, bounced.getString("version"));
// A 409 means the list changed since the review — fetch again.

// Managed follow-ups on a sending/sent campaign (max 5 active).
SendDartResponse fu = senddart.campaigns().createFollowup(id, CampaignFollowupRequest.builder()
        .condition(CampaignFollowupRequest.CONDITION_OPENED) // delivered / opened / clicked / replied
        .delayDays(2).delayHours(0)                          // 0-7 days + 0-23 hours
        .html("<p>Did you get a chance to look?</p>")        // subject defaults to the campaign's
        .build());
senddart.campaigns().getFollowup(id, fu.getString("id"));
senddart.campaigns().updateFollowup(id, fu.getString("id"), CampaignFollowupRequest.builder()
        .condition("opened").delayDays(3).delayHours(0).html("<p>v2</p>")
        .resendPreviouslySent(true)   // PATCH takes the FULL body again
        .build());
senddart.campaigns().removeFollowup(id, fu.getString("id")); // cancels -> { canceled: true }
// Those three address follow-ups made with createFollowup only (`mode` manual /
// auto). Inline ones set on CreateCampaignRequest.followup(...) are listed in the
// campaign's `followups` with `mode: "legacy"` and answer 404 there — change them
// by sending the whole list again with campaigns().update(...).

senddart.segments().create(CreateSegmentRequest.builder()
        .domain("example.com")
        .name("Pro users")
        .filter(SegmentFilter.builder().status("subscribed")
                .propertyFilter("plan", "eq", "pro").build())
        .build());
senddart.segments().list("example.com");
senddart.segments().contacts(id); // preview who matches

// Move one contact (contactId) or every member (all()) to another segment.
SendDartResponse plan = senddart.segments().move(id, SegmentMoveRequest.builder()
        .destinationId(otherSegmentId).all().preview(true).build());
senddart.segments().move(id, SegmentMoveRequest.builder()
        .destinationId(otherSegmentId).all()
        .expectedCount(plan.getInt("count"))   // 409 if the segment changed meanwhile
        .build());

senddart.topics().create(CreateTopicRequest.builder()
        .domain("example.com")
        .name("Product updates")
        .defaultSubscription("opt_in")
        .build());
senddart.topics().list("example.com");
```

### Templates

```java
senddart.templates().create(CreateTemplateRequest.builder()
        .name("Welcome").subject("Hi {{first_name}}").html("<p>Welcome!</p>")
        .variable(TemplateVariable.of("first_name", "string", "there"))
        .build());
senddart.templates().duplicate(id);
senddart.templates().publish(id);
// One folder, or ListTemplatesParams.FOLDER_ROOT for templates in none.
// Rows carry `folder_id`; get(id) also carries `created_by`.
senddart.templates().list(ListTemplatesParams.builder().folderId(folderId).build());
senddart.templates().list(ListTemplatesParams.builder().search("receipt")        // name, alias or subject
        .status(ListTemplatesParams.STATUS_PUBLISHED).build());                  // or STATUS_DRAFT
```

### Automations & events

Every automation belongs to one of your sending domains — `domain` is REQUIRED
on create, and `events().send(...)` names the domain it targets, so the same
event name across several products can never trigger the wrong automation:

```java
SendDartResponse automation = senddart.automations().create(
        CreateAutomationRequest.builder()
                .name("Welcome series")
                .domain("yourdomain.com")
                .trigger("contact.created")
                .build());

senddart.automations().addStep(automation.getString("id"), AutomationStep.builder()
        .type("send_email")
        .config("template_id", "tmpl_welcome")
        .build());
senddart.automations().update(automation.getString("id"),
        UpdateAutomationRequest.builder().status("enabled").build());

// Re-enabling after contacts waited > 1 hour answers 409 waiting_enrollments.
try {
    senddart.automations().update(id, UpdateAutomationRequest.builder().status("enabled").build());
} catch (SendDartException e) {
    if ("waiting_enrollments".equals(e.getName())) {
        System.out.println(e.getWaiting() + " waiting since " + e.getOldest());
        senddart.automations().update(id, UpdateAutomationRequest.builder()
                .status("enabled")
                .onWaiting(UpdateAutomationRequest.ON_WAITING_RESUME) // or ON_WAITING_SKIP_WAITING
                .build());
    }
    // A scheduled automation with more contacts than the runs your plan has left
    // is a 409 insufficient_automation_runs (e.get("contacts"), e.get("runs_left")):
    // upgrade, or repeat with .allowPartial(true) to enrol only the first of them.
}

senddart.automations().duplicate(id); // full copy, starts disabled
senddart.automations().list();        // list rows also carry `runs` (run count);
                                      // `status` may read "draining" (disabled,
                                      // contacts still mid-flow)

// Fire a custom event — only yourdomain.com's automations are triggered
senddart.events().send(SendEventRequest.builder()
        .event("signup.completed")
        .domain("yourdomain.com")        // REQUIRED
        .email("delivered@test.senddart.com")
        .payload("plan", "pro")
        .build(), "signup-jane-1");      // optional Idempotency-Key
// The plan's run limit no longer refuses the event (no 429): it is recorded,
// and `run_limit_reached` says it kept the contact out of an automation.

// Inspect execution
senddart.automations().runs(automationId, ListParams.builder().limit(25).build());
senddart.automations().runs(automationId, ListAutomationRunsParams.builder()
        .status("failed", "running").createdAfter("2026-11-01").limit(50).build());
senddart.automations().getRun(automationId, runId);
senddart.automations().cancelRun(automationId, runId); // `cancelled` false if it had finished
senddart.events().get("signup.completed");             // event definition by id or name
senddart.automations().stop(automationId);

// Editing steps requires a stopped automation. `type` is required even when
// only the config changes, and the step's graph `key` is not editable here —
// PATCH forwards only type/config, so a key sent there is silently dropped.
senddart.automations().updateStep(automationId, stepId, UpdateAutomationStepRequest.builder()
        .type("delay").config("duration", "3 days").build());
```

`events().send(request, key)` honours `Idempotency-Key`: a retry with the same
key and body replays the first answer instead of recording a second event that
can enroll the contact twice. Without a key, dedupe before you call.

### Webhooks

```java
SendDartResponse hook = senddart.webhooks().create(CreateWebhookRequest.builder()
        .endpoint("https://yourapp.com/hooks/senddart") // must be https://
        .events("email.delivered", "email.bounced", "email.unsubscribed")
        .build());
String secret = hook.getString("signing_secret"); // shown ONCE — store it

senddart.webhooks().rotate(id); // new secret, also shown once

// A failed test delivery throws: 422 webhook_delivery_failed, the result in the body.
try {
    senddart.webhooks().test(id);
} catch (SendDartException e) {
    if (!"webhook_delivery_failed".equals(e.getName())) throw e;
    System.err.println("endpoint did not take it: " + e.getMessage());
}
```

Event names are `email.sent`, `email.delivered`, `email.delivery_delayed`,
`email.bounced`, `email.complained`, `email.opened`, `email.clicked`,
`email.failed`, `email.scheduled`, `email.suppressed`, `email.received`,
`email.replied`, `email.unsubscribed`, `contact.created`, `contact.updated`,
`contact.deleted`, `contact.topics.updated`, `domain.created`,
`domain.updated`, `domain.deleted`, `suppression.added`, `suppression.removed`,
`topic.created`, `topic.updated`, `topic.deleted`, `inbox.created`,
`inbox.updated`, `inbox.deleted`, `inbox.email.received`, `inbox.email.sent`,
`inbox.thread.created`, `inbox.thread.assigned`, `inbox.thread.unassigned`,
`inbox.thread.folder.updated`, `inbox.thread.labels.updated`,
`inbox.draft.created`, `inbox.draft.updated`, `inbox.draft.deleted` and
`inbox.draft.sent`. Anything else is a 422 — note there is no
`contact.unsubscribed`.

What an endpoint was sent, and replays:

```java
senddart.webhooks().listEvents(webhookId, ListWebhookEventsParams.builder()
        .status(ListWebhookEventsParams.STATUS_FAILED).type("email.bounced").build());
senddart.webhooks().getEvent(webhookId, "msg_…");          // `payload`: the posted { type, created_at, data }
senddart.webhooks().listEventAttempts(webhookId, "msg_…"); // every attempt
senddart.webhooks().replayEvent(webhookId, "msg_…");       // one attempt, now; not taken ⇒ 422 webhook_delivery_failed
```

Verify deliveries locally (no HTTP call) — pass the EXACT raw request body and
the `svix-*` headers:

```java
import com.senddart.resources.Webhooks;
import com.senddart.resources.VerifyWebhookResult;

VerifyWebhookResult result = Webhooks.verifyWebhookSignature(rawBody, headers, secret);
if (!result.isValid()) {
    System.err.println("rejected: " + result.getReason());
}
```

`headers` is a `Map<String, String>` containing `svix-id`, `svix-timestamp`
and `svix-signature` (read case-insensitively). A fourth argument sets the
timestamp tolerance in seconds (default 300; pass 0 to disable the check).

### Suppressions

```java
senddart.suppressions().create(CreateSuppressionRequest.builder().email("a@b.com").build());
senddart.suppressions().list(ListSuppressionsParams.builder()
        .origin(ListSuppressionsParams.ORIGIN_BOUNCE).search("acme.com").limit(50).build());
senddart.suppressions().get("a@b.com");    // by id or address
senddart.suppressions().remove("a@b.com"); // by address: every row for it
senddart.suppressions().batchAdd(BatchAddSuppressionsRequest.builder()
        .emails("a@b.com", "c@d.com").build());   // `skipped` says why any were not
senddart.suppressions().batchRemove(BatchRemoveSuppressionsRequest.builder()
        .ids("17").emails("c@d.com").build());
```

### Inboxes

Shared inboxes with conversations, labels, drafts and agent settings. Path ids
come first, in path order:

```java
SendDartResponse inbox = senddart.inboxes().create(CreateInboxRequest.builder()
        .emailAddress("support@yourdomain.com").name("Support")
        .receiving(CreateInboxRequest.RECEIVING_DOMAIN)   // when the domain does not receive yet
        .build());
String inboxId = inbox.getString("id");

senddart.inboxes().labels().create(inboxId, CreateInboxLabelRequest.builder().name("VIP").color("red").build());

senddart.inboxes().threads().list(inboxId, ListInboxThreadsParams.builder().unread(true).limit(25).build());
senddart.inboxes().threads().search(inboxId, SearchInboxThreadsParams.builder()
        .query("invoice has:attachment").build());
senddart.inboxes().threads().update(inboxId, threadId, UpdateInboxThreadRequest.builder()
        .folder("archive").read(true).build());
senddart.inboxes().threads().addLabels(inboxId, threadId,
        AddInboxThreadLabelsRequest.builder().labels(labelId).build());
// Messages oldest first, up to 100 a page; while has_more, page on with
// .after(the last email's id)
senddart.inboxes().threads().listEmails(inboxId, threadId, ListParams.builder().limit(100).build());

// Answer from the inbox address (full-access key; Idempotency-Key honoured)
senddart.inboxes().threads().reply(inboxId, threadId, emailId,
        ReplyInboxThreadEmailRequest.builder().text("Thanks!").build(), "reply-123");
senddart.inboxes().threads().forward(inboxId, threadId, emailId,
        ForwardInboxThreadEmailRequest.builder().to("ops@yourdomain.com").build());

// Drafts
SendDartResponse draft = senddart.inboxes().drafts().create(inboxId, CreateInboxDraftRequest.builder()
        .mode(CreateInboxDraftRequest.MODE_REPLY).emailId(emailId).text("Draft").build());
senddart.inboxes().drafts().send(inboxId, draft.getString("id")); // + suppressed, skipped_attachments
// Bring in mail sent to the address before the inbox existed; repeat while `more`.
while (Boolean.TRUE.equals(senddart.inboxes().importMail(inboxId).getBoolean("more"))) { }

// Agent settings (settings only — nothing acts on them by itself)
senddart.inboxes().agent().update(inboxId, UpdateInboxAgentRequest.builder()
        .instructions("Be brief.").actions("draft_reply")
        .tone(InboxAgentTone.builder().length(20).register(40).build()).build());
```

Inbox-rule refusals are a `422 validation_error` (or `404 not_found`) with a
machine-readable `code`, e.g. `receiving_choice_required` — read it with
`e.get("code")`.

### Logs, API keys, usage, reputation, polls

```java
senddart.logs().list(ListLogsParams.builder().limit(100).method("POST").status(429).build());
senddart.logs().get(logId);

senddart.apiKeys().list();   // display prefixes, permission, domain scoping,
                             // total_uses and created_by
SendDartResponse key = senddart.apiKeys().create(CreateApiKeyRequest.builder()
        .name("CI").permission(CreateApiKeyRequest.PERMISSION_SENDING_ACCESS)
        .domainIds(domainId).build());   // key.getString("token") — shown once
senddart.apiKeys().update(key.getString("id"), UpdateApiKeyRequest.builder().name("CI (old)").build());
senddart.apiKeys().remove(key.getString("id"));

senddart.usage().get();      // plan meters and limits; a null limit = unlimited

SendDartResponse cap = senddart.reputation().get();   // sending capacity
cap.getString("account.status");         // healthy / watch / throttled / paused / blocked
cap.getInt("account.hourly.remaining");  // a null limit/remaining = no limit
cap.getString("account.lifts_when");     // when a throttle or warm-up stage lifts
cap.getString("domains.0.domain_name");  // one entry per domain with its own state

senddart.polls().list();
senddart.polls().get(emailId);
```

**Creating, updating and revoking keys needs a full-access key** (or the
dashboard). A sending-only key gets `401 restricted_api_key`, so a leaked
sending key cannot mint itself a wider one. `token` on a listed key is only the
8-character display prefix; the full secret is returned once, by `create`.

### Pagination

`list()` methods accept optional cursor pagination — `limit` is an integer
1–100 and `after`/`before` are item ids (supplying both is a 422):

```java
senddart.campaigns().list(ListParams.builder().limit(25).after("cursor_abc").build());
```

Responses are `{ "object": "list", "has_more": bool, "data": [...] }`. There is
no `total` and no `next_cursor` — page forward with the last `data[].id` as
`after`, and stop when `has_more` is false. An unknown cursor returns an empty
page rather than an error.

`Pages.iterate(...)` walks every page for you. Give it the call for one page
given the `after` cursor (`null` for the first); it fetches lazily, one request
per page, and stops when `has_more` is false. Rows without an `id` are keyed by
`email_id` (poll rows), so `polls().list(...)` pages too. If a page says
`has_more` but has no row to continue from, the loop throws a
`SendDartException` named `pagination_error` (status 0) instead of ending as if
the list were complete:

```java
for (Map<String, Object> campaign : Pages.iterate(after ->
        senddart.campaigns().list(ListParams.builder().limit(100).after(after).build()))) {
    System.out.println(campaign.get("id"));
}
// Any list whose params take `after` works, e.g. filtered emails:
Pages.iterate(after -> senddart.emails().list(ListEmailsParams.builder()
        .engagement(ListEmailsParams.ENGAGEMENT_BOUNCED).limit(100).after(after).build()));
```

An API error is thrown from the loop as a `SendDartException`.

**The unpaged default is not uniform.** Called with no pagination params,
`domains()`, `apiKeys()`, `topics()`, `campaigns()`, `contacts()`,
`contactProperties()`, `segments()` and the contact/segment sub-lists return
the **whole collection**, while `templates()`, `webhooks()`, `audiences()`,
`automations()`, `automations().runs(...)` and `events()` cap at **20**. Pass an
explicit `limit` whenever you care which you get.

### Rate limits

The `/emails` **send** routes share one limit of **30 requests per 60 seconds
per client IP**. Reads (`GET /emails`, `GET /emails/:id`, the whole `receiving`
subtree and attachment listings) are NOT subject to that cap, so paging a large
list no longer risks a 429.
Over the cap you get a 429 `rate_limit_exceeded`. Those responses carry
`RateLimit-Limit` / `RateLimit-Remaining` / `RateLimit-Reset` and a
`Retry-After`, which the default transport already honours: it retries 429 and
503 up to twice, waiting out `Retry-After` or falling back to exponential
backoff. When `Retry-After` asks for more than 30s it does not sleep through it
or cut it short: the error comes straight back with the full wait in
`e.getRateLimit()`. Only a throttle is retried — `rate_limit_exceeded`, and
`reputation_limit_exceeded` whose `reputation.retryable` is true. The quota
errors (`daily_quota_exceeded`, `monthly_quota_exceeded`,
`contact_limit_reached`, `automation_quota_exceeded`, `ai_credits_exceeded`,
`max_active_keys`) stay refused until the plan, the period or the account
changes, so they are thrown at once. Once those retries are spent the headers are on the
exception (`e.getRateLimit()`), and on success on `res.rateLimit()` — see
[Response headers](#response-headers). Tune or disable retries per client:

```java
SendDart senddart = new SendDart(
        "mb_xxxxxxxxx", "https://www.senddart.com/api", Duration.ofSeconds(30), 0);
```

No other resource is rate-limited at the mount level; `automations().createWithAi(...)`
allows 20 requests/60s per account.

### Idempotency

`POST /emails`, `POST /emails/batch`, received-email reply/forward, the
inbox sends (`inboxes().threads().reply/forward`, `inboxes().drafts().send`),
campaign test sends, campaign create, follow-up create, send (`send`,
`sendBatch`) and continue (`continueSending`), and event send
(`events().send`) read `Idempotency-Key`. Pass one to make a retry replay the
first response instead of sending (or creating) twice; with one, the default
transport also retries a generic 503 on these calls:

```java
senddart.emails().send(request, "order-123");
senddart.batch().sendEmails(requests, "digest-2026-08-08");
senddart.campaigns().create(campaignRequest, "launch-2026-08");    // incl. send(true)
senddart.campaigns().createFollowup(id, followupRequest, "fu-1");
senddart.campaigns().sendBatch(id, 500, null, null, "batch-3");
senddart.campaigns().continueSending(id, "continue-1");
senddart.events().send(eventRequest, "signup-jane-1");
```

- The key must be **1–255 characters**, measured after the server trims it —
  255, not 256 (`SendDart.IDEMPOTENCY_KEY_MAX_LENGTH`). The SDK sends the key
  verbatim and lets the **server** be the authority: anything else is a
  `400 invalid_idempotency_key`.
- It is bound to the request body: reusing it with a different payload is a
  `409 invalid_idempotent_request`, and reusing it while the first call is
  still in flight is `409 concurrent_idempotent_requests`.
- Every other endpoint ignores the header, so a retry there creates a second
  resource. `events().create(request, key)` is deprecated for exactly that
  reason — dedupe it on your side.

## Building from source

Plain `javac` is enough — there are no dependencies:

```bash
javac -d out $(find src/main/java -name '*.java')
```

The test suite is a set of plain `main()` runner classes (no JUnit):

```bash
javac -d out $(find src -name '*.java')
java -cp out com.senddart.tests.AllTests
```

## Documentation

Full docs: <https://www.senddart.com/docs>

## License

MIT

## Recovery and tracking contracts

Use a stable, unique operation key for each intended send, batch, reply, or
forward. Keep the same key and payload when recovering that operation. The
calls listed under **Idempotency** are the supported idempotent endpoints;
`events().send` is one of them, `events().create` is not. Existing calls
without options still work.

```java
senddart.emails().receiving().reply(id, reply, "reply-operation-1");
senddart.emails().receiving().forward(id, forward, "forward-operation-1");
SendDartResponse health = senddart.domains().trackingHealth(domainId);
```

Automatic retries consider only 429/503. They stop on an original email `id`,
positive `sent_count`, nonempty `sent` or `reserved`, or `batch_incomplete`.
An ordinary rate limit (`rate_limit_exceeded`, or a retryable
`reputation_limit_exceeded`) can retry; a quota 429 never does. A generic 503
can retry a read or a send with the same supported key. Other writes retry only
documented pre-processing rejections (`service_unavailable`,
`sending_service_unavailable`, `sending_configuration_unavailable`,
`contacts_busy`, `contacts_timeout`). No network/body-read failure, 409, 422,
or other 5xx is retried automatically, and nothing is retried when
`Retry-After` exceeds 30 s. The default transport refuses redirects; a custom
transport/client must enforce its own policy.

An id used in a URL path is percent-encoded, and an id that is empty, `.` or
`..` is refused before anything is sent — the call throws a
`SendDartException` named `validation_error` with status 0. Those three would
otherwise address the collection or the parent resource instead of one item.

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
