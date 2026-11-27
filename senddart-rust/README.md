# senddart

Official Rust SDK for the [SendDart](https://www.senddart.com) email API — send transactional and marketing email from your own verified domain.

## Install

```bash
cargo add senddart
cargo add tokio -F macros,rt-multi-thread
```

## Usage

```rust
use senddart::{SendEmailOptions, SendDart, Result};

#[tokio::main]
async fn main() -> Result<()> {
    let senddart = SendDart::new("mb_xxxxxxxxx");

    let from = "Acme <hello@yourdomain.com>";
    let to = ["delivered@test.senddart.com"]; // the simulator address — always delivers
    let subject = "Hello from SendDart";

    let email = SendEmailOptions::new(from, to, subject)
        .with_html("<p>Your first email 🎉</p>");

    let sent = senddart.emails.send(email).await?;
    println!("sent {}", sent.id);
    Ok(())
}
```

Every method is `async` and returns `Result<T, senddart::Error>`. API failures surface as `Error::Api(Box<ApiError>)`, parsed from the standard SendDart `{ statusCode, name, message }` error body; transport and decode problems are `Error::Http` / `Error::Json`.

Branch on `name`, never on `message` — messages are scrubbed of provider identifiers and are not a stable contract. A handler may also override the status a `name` normally maps to — a missing `User-Agent` is the one `validation_error` that is 403 rather than 422 — so read `status_code` off the error rather than a hard-coded table. The SDK sends the required `User-Agent` on every request for you.

```rust
use senddart::Error;

match senddart.emails.get("em_missing").await {
    Ok(email) => println!("{}", email.status),
    Err(Error::Api(api)) => {
        eprintln!("{} {}: {}", api.status_code, api.name, api.message);
    }
    Err(other) => eprintln!("transport error: {other}"),
}
```

#### Errors that carry more than the envelope

Some errors are a superset of `{ statusCode, name, message }`. `ApiError` models each extra as an `Option` (or an empty `Vec`) that is absent on ordinary errors, and keeps the whole parsed body in `api.body` for anything not modelled yet:

| Field | Present on | Tells you |
| --- | --- | --- |
| `limit` | `plan_limit_reached`, `daily_quota_exceeded`, `monthly_quota_exceeded`, `contact_limit_reached`, `ai_credits_exceeded`, `automation_quota_exceeded` | WHICH allowance ran out (`kind`), `used` / `limit` / `remaining`, the rolling `period`, the current `plan`, the cheapest `next_plan` that would fit (`None` when only Enterprise does), and prepaid `credits` for the email-quota kinds |
| `reputation` | `reputation_paused`, `reputation_limit_exceeded`, `sending_service_unavailable` | whether it is `retryable`, the `scope` (`tenant` / `domain` / `platform`), hourly and daily counters, and `retry_at`; why (`reason`, `cause`), the warm-up `stage` / `max_stage` and `next_stage`, the `requested` count and the `limit_window` that ran out, and what lifts it (`lifted_by`, `lifts_when`) |
| `sent` / `sent_count` | any `POST /emails/batch` that failed part way through, with or without an `Idempotency-Key` | the emails that DID go out, so a retry does not send them twice. The key changes only the status — a keyless partial is downgraded to `422` so nothing auto-retries it. `sent_count` falls back to `sent.len()` when the server omits it |
| `failed_index()` / `errors()` | a `POST /emails/batch` that failed part way through (`errors()` also on the `422` when no email could be sent) | the request position of the email that stopped the batch, and the emails left out because they could not be mailed (`index`, `name`, `message`). A batch that succeeds with some left out answers `200` with those in `SendEmailBatchResponse::errors` |
| `waiting()` / `oldest()` | `409 waiting_enrollments` from `automations.update` when enabling an automation whose contacts waited more than an hour | how many contacts are waiting and since when. Not retryable as-is — repeat the update with `.with_on_waiting(OnWaiting::Resume)` or `OnWaiting::SkipWaiting` |
| `headers` / `rate_limit()` | every API error | the response headers (lower-cased names; `api.header(name)` is case-insensitive) and the parsed `RateLimit-*` / `Retry-After` values — see [Rate limits](#rate-limits) |

```rust
match senddart.emails.send(email).await {
    Ok(sent) => println!("sent {}", sent.id),
    Err(err) => match err.api() {
        Some(api) => {
            if let Some(limit) = &api.limit {
                // e.g. "emails_daily cap hit: 100/100, upgrade to Pro"
                eprintln!("{} cap hit: {}/{}", limit.kind, limit.used, limit.limit);
            }
            if let Some(rep) = &api.reputation {
                eprintln!("{} sending gated, retryable={}", rep.scope, rep.retryable);
            }
            // On a partial batch failure, skip these on retry.
            for already in &api.sent {
                eprintln!("already delivered: {}", already.id);
            }
        }
        None => eprintln!("transport error: {err}"),
    },
}
```

### Attachments

Attach files by hosted URL (fetched at send time) or inline base64:

```rust
use senddart::{Attachment, SendEmailOptions};

let email = SendEmailOptions::new(from, to, "Your invoice")
    .with_html("<p>Invoice attached.</p>")
    .with_attachment(Attachment::from_path(
        "invoice.pdf",
        "https://yourdomain.com/invoices/invoice.pdf",
    ))
    .with_attachment(
        Attachment::from_content("report.csv", base64_content).with_content_type("text/csv"),
    );
```

Each attachment decodes to at most 25 MB, and all attachments on one message to at most 40 MB. Attachments are single-send only — the batch endpoint rejects them, along with `scheduled_at`.

Other caps worth knowing when you build a payload: `to` takes 1–50 recipients (`cc` and `bcc` up to 50 each), `from` is at most 320 characters, `preview_text` at most 150, `scheduled_at` at most 30 days ahead (ISO 8601 or a phrase like `"in 1 min"`), and a batch at most 100 emails. `subject` is uncapped. There is no `tags` field — sending one is a `422 validation_error`, not a silent drop.

### Options

```rust
// Override the API host (proxy, staging, tests):
let senddart = SendDart::with_base_url("mb_xxxxxxxxx", "https://www.senddart.com/api");

// Change the per-request timeout (default 30 s; `no_timeout()` removes it):
let senddart = SendDart::builder("mb_xxxxxxxxx")
    .timeout(std::time::Duration::from_secs(60))
    .max_retries(2) // 429/503 retries; the default, 0 turns them off
    .build();

// Bring your own reqwest client (proxies, pools, TLS). Keep redirects off
// and give it no timeout, or one of at least 300 s — see below:
let client = reqwest::Client::builder()
    .redirect(reqwest::redirect::Policy::none())
    .build()
    .unwrap();
let senddart = SendDart::with_client("mb_xxxxxxxxx", senddart::DEFAULT_BASE_URL, client);
```

**Timeouts.** `SendDart::builder(key).timeout(..)` is the setting to change. A
few routes legitimately run longer than 30 s, so a request to one of them is
given **max(timeout, floor)** however low the timeout is set — giving up early
would leave you unable to tell whether the work took effect:

| Route | Method | Floor |
|-------|--------|-------|
| `POST /emails/batch` | `batch.send_emails`, `batch.send`, `emails.batch` | 120 s |
| `POST /contacts/batch`, `POST /audiences/:id/contacts/batch` | `contacts.batch`, `contacts.batch_in_domain` | 120 s |
| `POST /audiences/:id/contacts/import`, `.../import/preview` | `contacts.import`, `contacts.import_from_storage_key`, `contacts.preview_import` | 300 s |
| `POST /audiences/:id/contacts/import-sheet` | `audiences.import_sheet` | 120 s |
| `POST /automations/:id/ai` | `automations.create_with_ai` | 120 s |
| `POST /segments/:id/move` | `segments.move_contacts` | 300 s |

With no timeout at all, those routes stay unbounded too. A client you supply
(`with_client` / `builder(..).client(..)`) keeps its own timeout as it is: the
crate cannot read it, so it cannot raise it to a floor, and it does not add the
no-redirect policy either.

## Domain-first parameters

SendDart is **domain-first**: each verified sending domain owns its own contact pool — the same address on two domains is two records with separate consent. That shows up in the SDK as required `domain` parameters:

| Surface | `domain` |
|---|---|
| `contacts` (flat `/contacts` API) | REQUIRED on create/list (email lookups take it to pick the pool); the nested audience API derives the pool from the path instead |
| `segments` | REQUIRED on create + list (names unique per domain; every domain has an auto-created "General" segment) |
| `topics` | REQUIRED on create + list |
| `campaigns.create` | REQUIRED (picks the contact pool; orthogonal to `from`) |
| `automations.create` | REQUIRED (only same-domain events trigger it) |
| `events.send` | REQUIRED (routes the event to that domain's automations and pool) |

## Resources

One client field per resource, each following a consistent `create` / `get` / `list` / `update` / `remove` shape plus resource-specific verbs:

`emails` (with nested `emails.receiving`), `batch`, `domains`, `audiences`, `contacts`, `contact_properties`, `campaigns`, `segments`, `topics`, `templates`, `automations`, `webhooks`, `logs`, `events`, `api_keys`, `polls`, `account`, `inboxes` (with nested `labels`, `threads`, `drafts`, `agent`), `suppressions`, `usage`, `reputation`.

```rust
use senddart::*;

// Emails
senddart.emails.send(email).await?;
senddart.emails.list(Some(PaginationParams::new().with_limit(20))).await?;
senddart.emails.list_filtered(Some(                         // server-side filters
    ListEmailsParams::new().with_status("bounced").with_search("acme"),
)).await?;
senddart.emails.list_filtered(Some(                         // folder takes one of the four
    ListEmailsParams::new().with_folder(FOLDER_SCHEDULED),    // FOLDER_* consts (outbox/sent/
)).await?;                                                    // scheduled/failed); any other
                                                              // value is rejected
senddart.emails.list_filtered(Some(
    ListEmailsParams::new()
        .with_engagement("opened")                            // delivered/opened/clicked/
                                                              // replied/bounced/complained
        .with_campaign_scope(CAMPAIGN_SCOPE_DIRECT)           // one-off sends only
        .with_created_after("2026-01-01T00:00:00Z")           // inclusive; `after`/`before`
        .with_created_before("2026-02-01T00:00:00Z"),         // stay the page cursors
)).await?;
senddart.emails.list_filtered(Some(
    ListEmailsParams::new()
        .with_statuses(["bounced", "failed"])                 // any of these (merged with status)
        .with_api_key_id(key_id)                              // sent with this API key
        .with_query("invoice"),                               // Resend's name for search
)).await?;
senddart.emails.metrics(EmailMetricsParams::new()             // counters per UTC day /
    .with_start_date("2026-11-01")                            // domain / campaign
    .with_end_date("2026-11-07")
    .with_dimensions("period,domain")).await?;
senddart.emails.share(id).await?;                           // public link, 48 h; replaces the last
senddart.emails.sources().await?;                           // per-source totals (campaign/
                                                              // automation/api/individual)
senddart.emails.get(id).await?;
senddart.emails.list_attachments(id).await?;                // metadata only, no bytes
senddart.emails.update(id, "2026-08-01T09:00:00Z").await?;  // reschedule
senddart.emails.cancel(id).await?;

// Inbound email
senddart.emails.receiving.list(None).await?;
senddart.emails.receiving.list_filtered(Some(
    ListReceivedEmailsParams::new().with_search("invoice").with_created_after("2026-11-01T00:00:00Z"),
)).await?;
senddart.emails.receiving.list_addresses().await?;
senddart.emails.receiving.get(id).await?;
senddart.emails.receiving.update(id, UpdateReceivedEmailOptions::new().with_read(true)).await?; // read / read_at
senddart.emails.receiving.list_attachments(id, None).await?;
let pdf: Vec<u8> = senddart.emails.receiving.get_attachment(id, att_id).await?;
senddart.emails.receiving.forward(id, ForwardReceivedEmailOptions::new(from, ["team@you.com"])).await?;
senddart.emails.receiving.reply(id, ReplyReceivedEmailOptions::new(from).with_html("<p>Thanks!</p>")).await?;

// Batch send — up to 100 per call. Items are `BatchEmailOptions`, which simply
// has no `attachments` / `scheduled_at` because the batch route rejects both.
// Above 40 emails the batch is QUEUED for the worker instead of sent inline:
// the response's `queued` flag is then true and the ids are emails that have
// not gone out yet.
let batch = senddart.batch.send_emails(vec![
    BatchEmailOptions::new(from, to, subject).with_html(html),
]).await?;
if batch.queued { /* not transmitted yet — poll emails.get(id) */ }

// Domains (incl. claiming a domain verified elsewhere)
senddart.domains.create(CreateDomainOptions::new("example.com").with_custom_tracking(true)).await?;
senddart.domains.update(id, UpdateDomainOptions::new().with_custom_return_path("mail")).await?;
senddart.domains.verify(id).await?;
senddart.domains.claim(ClaimDomainOptions::new("example.com")).await?;
senddart.domains.verify_claim(id).await?;
senddart.domains.mx_check("example.com").await?;
let csv: Vec<u8> = senddart.domains.records_csv(id).await?; // add these at your DNS provider
// Domain.tracking_active is true only when open/click tracking is on AND the
// tracking subdomain is verified — there is no shared tracking host.
// detect_dns / apply_cloudflare_dns / apply_godaddy_dns / apply_namecheap_dns are
// #[deprecated]: automatic DNS setup was retired on 2026-10-15 and the API answers
// 410 dns_setup_disabled. They will be removed in 2.0.

// Contacts are DOMAIN-FIRST
senddart.contacts.create(
    CreateContactOptions::new("user@example.com")
        .with_domain("example.com")
        .with_first_name("Ada"),
).await?;
senddart.contacts.list(ListContactsParams::for_domain("example.com")).await?;
senddart.contacts.get(ContactLookup::new(contact_id)).await?;              // by id (exact) …
senddart.contacts.get(ContactLookup::new("user@example.com").with_domain("example.com")).await?; // … or by email + domain
senddart.contacts.update(UpdateContactOptions::new(contact_id).with_unsubscribed(true)).await?;
senddart.contacts.remove(ContactLookup::new(contact_id)).await?;
senddart.contacts.add_to_segment(contact_id, segment_id).await?;
senddart.contacts.list_segments(contact_id, None).await?;
senddart.contacts.batch(audience_id, contacts, Some(OnConflict::Skip)).await?;
// Domain-first: import straight into a domain's pool, no audience id needed.
senddart.contacts.batch_in_domain("yourdomain.com", contacts, None).await?;
senddart.contacts.import(audience_id, csv_text, ImportCsvOptions::new()).await?; // inline: ≤5 MB / 10k rows; result: bad_rows (first 20, with reasons), duplicate_rows
// Bigger files: presign a direct upload, PUT the bytes yourself, then import by key.
let slot = senddart.contacts.create_import_upload(audience_id, "contacts.csv", size).await?;
let preview = senddart.contacts.preview_import(audience_id, &slot.storage_key).await?; // writes nothing
println!("{} new, {} existing, {} invalid", preview.new_contacts, preview.existing_contacts, preview.invalid_rows);
senddart.contacts.import_from_storage_key(audience_id, &slot.storage_key, ImportCsvOptions::new()).await?;
// Map columns yourself (one must be "email"); the preview echoes header_row,
// header_is_data and the mapping it used.
let mapping = HashMap::from([("E-mail".to_string(), "email".to_string())]);
senddart.contacts.preview_import_with_mapping(audience_id, &slot.storage_key, mapping).await?;
senddart.contacts.import_from_storage_key(audience_id, &slot.storage_key,
    ImportCsvOptions::new().with_mapping("E-mail", "email")).await?;

// Contact properties (custom fields / merge tags)
senddart.contact_properties.create(
    CreateContactPropertyOptions::new("plan", ContactPropertyType::String),
).await?;

// Campaigns & Segments — also domain-first
senddart.campaigns.create(
    CreateCampaignOptions::new("example.com", from, subject)
        .with_html(html)
        .with_segment_id(segment_id),
).await?;
senddart.campaigns.send(id, Some("2026-08-01T09:00:00Z")).await?;
// A manual batch: only the next 500 recipients not sent to yet. Repeat for the
// next batch; `batches(id)` says how many remain. With a key a retry replays
// the first answer instead of sending the next batch. `send_detailed` returns
// the whole answer (`send_with_idempotency_key` returns the id).
let sent = senddart.campaigns.send_detailed_with_idempotency_key(id,
    SendCampaignOptions::new().with_recipient_limit(500), "launch-batch-3").await?;
println!("{:?} {:?} {:?}", sent.status, sent.batch_id, sent.selected_count);
// Create (or create-and-send) safely under retries:
senddart.campaigns.create_with_idempotency_key(options, "launch-2026-12").await?;
senddart.campaigns.stats(id).await?;
senddart.campaigns.engagement(id).await?; // who opened / clicked / replied (≤500 each)
senddart.campaigns.update(id, UpdateCampaignOptions::new().with_name("Q4 launch")).await?; // a rename works in any status
senddart.campaigns.test(id, ["me@yourdomain.com"]).await?;  // "[Test] " subject, 1–5 addresses
senddart.campaigns.duplicate(id).await?;                    // new draft copy
senddart.campaigns.save_as_template(id).await?;             // new draft template
senddart.campaigns.continue_sending_with_idempotency_key(id, "continue-1").await?; // resume a `paused` campaign
senddart.campaigns.batches(id).await?;                      // send batches, newest first
let bounced = senddart.campaigns.bounced_contacts(id).await?;
senddart.campaigns.remove_bounced_contacts(id, &bounced.version).await?; // 409 if the list changed

// Managed follow-ups on a sending / sent campaign (max 5 active)
let followup = senddart.campaigns.create_followup(
    id,
    CampaignFollowupOptions::new(ManagedFollowupCondition::Opened, 2, 0, "<p>Did you see this?</p>")
        .with_auto_followup(true),
).await?;
senddart.campaigns.get_followup(id, &followup.id).await?;  // incl. delivery_counts
senddart.campaigns.update_followup(                          // send the FULL follow-up again
    id,
    &followup.id,
    UpdateCampaignFollowupOptions::new(
        CampaignFollowupOptions::new(ManagedFollowupCondition::Opened, 3, 0, "<p>Last call</p>"),
    )
    .with_resend_previously_sent(false),
).await?;
senddart.campaigns.remove_followup(id, &followup.id).await?; // cancels it (`canceled: true`)
// These address follow-ups made with create_followup only (`mode` "manual" or
// "auto"). One created inline (CreateCampaignOptions::with_followup) is listed
// in `campaign.followups` with `mode` "legacy" and answers 404 here — replace
// the list with UpdateCampaignOptions::with_followups.
// create_followup_with_idempotency_key(id, options, key) makes it retry-safe.
senddart.campaigns.recipients(id, Some(ListCampaignRecipientsParams::new().with_type("opened"))).await?;
senddart.campaigns.clicked_links(id).await?;                // links by click total (or clicked_links_with_limit)

senddart.segments.create(
    CreateSegmentOptions::new("yourdomain.com", "VIP")
        .with_filter(
            SegmentFilterOptions::new()
                .with_status(SegmentStatus::Subscribed)
                .with_engagement(SegmentEngagement::new(EngagementEvent::Clicked, campaign_id)),
        ),
).await?;
senddart.segments.list(ListSegmentsParams::new("example.com")).await?;
senddart.segments.contacts(id, None).await?; // preview who matches
// Move one contact (SegmentMoveOptions::contact) or all of them to another segment
// in the same audience. Preview first, then pin the count so a change in between
// fails with 409 instead of moving a different set.
let plan = senddart.segments.move_contacts(id, SegmentMoveOptions::all(dest_id).with_preview(true)).await?;
senddart.segments.move_contacts(id, SegmentMoveOptions::all(dest_id).with_expected_count(plan.count)).await?;

// Templates
senddart.templates.create(CreateTemplateOptions::new("Welcome").with_subject("Hi {{first_name}}").with_html(html)).await?;
senddart.templates.duplicate(id, None).await?;
senddart.templates.publish(id).await?;
senddart.templates.list_filtered(Some(ListTemplatesParams::new().with_folder_id(TEMPLATE_FOLDER_ROOT))).await?;
senddart.templates.list_filtered(Some(ListTemplatesParams::new().with_search("receipt").with_status("published"))).await?; // name, alias or subject; draft | published
senddart.emails.send(
    SendEmailOptions::new(from, to, subject)          // an explicit from/subject wins
        .with_template_id(template_id)
        .with_variable("first_name", "Ada"),
).await?;
senddart.emails.send(SendEmailOptions {            // leave them empty and the
    to: vec![to.into()],                             // template's own from and
    template: Some(TemplateRef::by_id(template_id)   // rendered subject fill in
        .with_variable("first_name", "Ada")),
    ..Default::default()
}).await?;

// API keys — on `list`, `token` is the 8-character display prefix, never the
// secret; rows also carry `total_uses` and `created_by`. Writes need a
// full-access key (see "API keys" below).
senddart.api_keys.list(None).await?;
let key = senddart.api_keys.create(CreateApiKeyOptions::new("Production")
    .with_permission(ApiKeyPermission::SendingAccess)
    .with_domain_ids([domain_id])).await?;              // key.token: the full secret, once
senddart.api_keys.update(&key.id, UpdateApiKeyOptions::new().with_name("Prod sender")).await?;
senddart.api_keys.remove(&key.id).await?;

// Suppressions — addresses the account will not send to
senddart.suppressions.create(CreateSuppressionOptions::new("jane@example.com")).await?;
senddart.suppressions.list(Some(ListSuppressionsParams::new().with_origin("bounce"))).await?;
senddart.suppressions.get("jane@example.com").await?;   // by id or address
senddart.suppressions.remove("jane@example.com").await?;
senddart.suppressions.batch_add(BatchAddSuppressionsOptions::new(emails)).await?;     // ≤1,000; `skipped` says why
senddart.suppressions.batch_remove(BatchRemoveSuppressionsOptions::new(emails)).await?; // or .with_ids(..)

// Usage — meters and limits; `limit: None` means unlimited
senddart.usage.get().await?;

// Reputation — sending capacity: warm-up stage, hourly/daily limits and what
// lifts them, for the account and each domain; `limit: None` means no limit
senddart.reputation.get().await?;

// Account — the plan in force (lapse-aware), stored plan, status, timezone
let account = senddart.account.get().await?;

// Polls (read-only in-email poll results)
senddart.polls.list(None).await?; // rows have no `id`: page with with_after(last.email_id)
senddart.polls.get(email_id).await?;

// Logs
senddart.logs.list(Some(ListLogsParams::new().with_limit(100))).await?;
senddart.logs.get(log_id).await?;
```

### API keys

`api_keys.create`, `update` and `remove` need a **full-access** key (or the dashboard). A sending-access key is refused with `401 restricted_api_key`, so a leaked sending key cannot mint itself a replacement, promote itself to `full_access`, widen its own domain scope, or revoke other keys:

```rust
match senddart.api_keys.create(CreateApiKeyOptions::new("CI")).await {
    Err(e) if e.api().is_some_and(|a| a.name == "restricted_api_key") => { /* use a full-access key */ }
    other => { other?; }
}
```

`create` returns the full secret in `token` once; `list` only ever shows the non-secret 8-character prefix. A domain restriction (`with_domain_ids`) applies to sending-access keys only; switching a key to full access clears it, and `UpdateApiKeyOptions::new().with_domain_ids(Vec::<String>::new())` clears it explicitly.

### Inboxes

Shared inboxes: one address on a domain you send from, with labels, conversations (threads), drafts and AI agent settings.

```rust
let inbox = senddart.inboxes.create(
    CreateInboxOptions::new().with_email_address("support@yourdomain.com").with_name("Support"),
).await?;
let label = senddart.inboxes.labels.create(&inbox.id, CreateInboxLabelOptions::new("Billing")).await?;

let threads = senddart.inboxes.threads.list(&inbox.id, None).await?; // Inbox folder, most recent first
senddart.inboxes.threads.search(&inbox.id,
    SearchInboxThreadsParams::new().with_query("invoice").with_from("jane@example.com")).await?;
let th = &threads.data[0];
senddart.inboxes.threads.update(&inbox.id, &th.id,
    UpdateInboxThreadOptions::new().with_folder("archive").with_read(true).with_assignee("ops@yourdomain.com")).await?;
senddart.inboxes.threads.add_labels(&inbox.id, &th.id, AddInboxThreadLabelsOptions::new([&label.id])).await?;
senddart.inboxes.threads.remove_label(&inbox.id, &th.id, &label.id).await?;
senddart.inboxes.threads.remove(&inbox.id, &th.id).await?; // to Trash; again from Trash deletes it

// Oldest first, up to 100 a page; while `has_more`, pass `with_after(last id)`.
let emails = senddart.inboxes.threads.list_emails_with_params(&inbox.id, &th.id,
    Some(ListInboxThreadEmailsParams::new().with_limit(100))).await?;
let last = emails.data.last().unwrap();
senddart.inboxes.threads.reply_with_idempotency_key(&inbox.id, &th.id, &last.id,
    ReplyInboxThreadEmailOptions::new().with_html("<p>Thanks — we are on it.</p>"), "reply-1").await?;
senddart.inboxes.threads.forward(&inbox.id, &th.id, &last.id,
    ForwardInboxThreadEmailOptions::new(["teammate@yourdomain.com"])).await?;

let draft = senddart.inboxes.drafts.create(&inbox.id, CreateInboxDraftOptions::new()
    .with_to(["jane@example.com"]).with_subject("Following up").with_html("<p>Hi Jane</p>")).await?;
senddart.inboxes.drafts.send(&inbox.id, &draft.id).await?; // { id, inbox_id, thread_id, suppressed, skipped_attachments }
// Bring in mail sent to the address before the inbox existed; repeat while `more`.
while senddart.inboxes.import(&inbox.id).await?.more {}

senddart.inboxes.agent.update(&inbox.id, UpdateInboxAgentOptions::new()
    .with_instructions("Answer billing questions politely.")
    .with_actions(["draft_reply", "apply_label"])
    .with_tone(InboxAgentTone::new().with_length(30).with_register(20))).await?;
```

Replies, forwards and draft sends need a full-access key and go through the normal send pipeline. Inbox errors are `422 validation_error` / `404 not_found` with a machine `code` in the error body (for example `receiving_choice_required` — set `CreateInboxOptions::with_receiving`).

### Topics

Topics let contacts manage granular subscriptions (e.g. "Product updates"):

```rust
let topic = senddart.topics.create(
    CreateTopicOptions::new("example.com", "Product updates", SubscriptionState::OptIn)
        .with_description("New features and releases"),
).await?;

senddart.topics.list(ListTopicsParams::new("example.com").with_limit(50)).await?;

// Subscribe/unsubscribe a contact per-topic
senddart.contacts.update_topics(
    contact_id,
    UpdateContactTopicsOptions::new().with_topic(&topic.id, SubscriptionState::OptIn),
).await?;
// A contact addressed by email that exists on several domains: say which one —
// `.with_domain(..)` here, and add_to_segment_in_domain /
// remove_from_segment_in_domain / list_segments_in_domain / get_topics_in_domain.
```

### Automations & Events

Every automation belongs to one of your sending domains — `domain` is required on create, and `events.send` names the domain it targets, so the same event name across several products can never trigger the wrong automation.

```rust
let automation = senddart.automations.create(
    CreateAutomationOptions::new("Welcome series", "yourdomain.com")
        .with_trigger("contact.created"),
).await?;

senddart.automations.add_step(
    &automation.id,
    AddAutomationStepOptions::new("send_email")
        .with_config(serde_json::json!({ "template_id": "tmpl_welcome" })),
).await?;
senddart.automations.update(&automation.id, UpdateAutomationOptions::new().with_status("enabled")).await?;

// Or let the model build the graph (the automation must be disabled and empty)
senddart.automations.create_with_ai(
    &automation.id,
    AutomationAiOptions::new("Welcome new signups, then nudge non-openers after 3 days"),
).await?;

// Fire a custom event — only yourdomain.com's automations are triggered. The
// key makes a retry replay the first answer instead of recording it twice.
senddart.events.send_with_idempotency_key(
    SendEventOptions::new("signup.completed", "yourdomain.com")
        .with_email("user@example.com")
        .with_payload_entry("plan", "pro"),
    "signup-user-2026-11",
).await?;
// The plan's run limit no longer refuses the event (no 429): it is recorded,
// and `run_limit_reached` says it kept the contact out of an automation.

// Inspect execution
let runs = senddart.automations.runs_filtered(
    &automation.id,
    Some(ListAutomationRunsParams::new()
        .with_status(["failed", "cancelled"])
        .with_created_after("2026-11-01T00:00:00Z")),          // and with_created_before
).await?;
senddart.automations.get_run(&automation.id, &runs.data[0].id).await?;
senddart.automations.cancel_run(&automation.id, &runs.data[0].id).await?; // `cancelled: false` if already finished
senddart.automations.stop(&automation.id).await?;
senddart.automations.duplicate(&automation.id).await?; // copy starts disabled
// `automations.list()` rows also carry `runs` (total runs), and a disabled
// automation with contacts still mid-flow is listed as `draining`.
```

Turning an automation back on after its contacts have waited more than an hour answers `409 waiting_enrollments` instead of silently firing every overdue step. Decide, then repeat the update with `on_waiting`:

```rust
let enable = UpdateAutomationOptions::new().with_status("enabled");
if let Err(err) = senddart.automations.update(&automation.id, enable.clone()).await {
    match err.api() {
        Some(api) if api.name == "waiting_enrollments" => {
            eprintln!("{:?} contacts waiting since {:?}", api.waiting(), api.oldest());
            // Resume runs their next step now; SkipWaiting enables for new contacts only.
            senddart.automations.update(&automation.id, enable.with_on_waiting(OnWaiting::Resume)).await?;
        }
        _ => return Err(err),
    }
}
```

Enabling a scheduled automation whose contacts outnumber the automation runs your plan has left answers `409 insufficient_automation_runs` (its `body` has `contacts` and `runs_left`) and changes nothing. Upgrade, or repeat the update with `.with_allow_partial(true)` to enrol only the first of them.

Structural edits — `domain`, `trigger`, `trigger_config`, `connections`, and any step add/edit/delete — require the automation to be **disabled** first; the API answers `422 validation_error` otherwise.

### Webhooks

```rust
let hook = senddart.webhooks.create(CreateWebhookOptions::new(
    "https://yourapp.com/hooks/senddart",
    ["email.delivered", "email.bounced", "email.unsubscribed"],
)).await?;
// hook.signing_secret is revealed ONCE — store it now.

senddart.webhooks.list(None).await?;
senddart.webhooks.rotate(&hook.id).await?; // new secret, revealed once
senddart.webhooks.test(&hook.id).await?;   // a failed delivery is Err: 422 webhook_delivery_failed

// What the endpoint was sent, and sending one again
let events = senddart.webhooks.list_events(&hook.id,
    Some(ListWebhookEventsParams::new().with_status("failed"))).await?;
let ev = senddart.webhooks.get_event(&hook.id, &events.data[0].id).await?; // `payload`: the posted { type, created_at, data }
senddart.webhooks.list_event_attempts(&hook.id, &ev.id).await?;
senddart.webhooks.replay_event(&hook.id, &ev.id).await?; // one attempt now, same payload and id; not taken ⇒ Err webhook_delivery_failed
```

The endpoint must be `https://` and must not resolve to a private address. Event names are
`email.sent`, `email.delivered`, `email.delivery_delayed`, `email.bounced`, `email.complained`,
`email.opened`, `email.clicked`, `email.failed`, `email.scheduled`, `email.suppressed`,
`email.received`, `email.replied`, `email.unsubscribed`, `contact.created`, `contact.updated`,
`contact.deleted`, `domain.created`, `domain.updated`, `domain.deleted`, `contact.topics.updated`,
`suppression.added`, `suppression.removed`, `topic.created`, `topic.updated`, `topic.deleted`,
`inbox.created`, `inbox.updated`, `inbox.deleted`, `inbox.email.received`, `inbox.email.sent`,
`inbox.thread.created`, `inbox.thread.assigned`, `inbox.thread.unassigned`,
`inbox.thread.folder.updated`, `inbox.thread.labels.updated`, `inbox.draft.created`,
`inbox.draft.updated`, `inbox.draft.deleted`, `inbox.draft.sent` — short aliases such as
`opened` or `bounce` are accepted on write and stored in canonical form.

Verify deliveries locally (pure HMAC-SHA256 — no HTTP request). Pass the EXACT raw body string; re-serializing parsed JSON breaks the signature:

```rust
use senddart::{verify_webhook_signature, VerifyWebhookOptions, WebhookHeaders};

let headers = WebhookHeaders::new(svix_id, svix_timestamp, svix_signature);
let result = verify_webhook_signature(raw_body, &headers, &signing_secret, &VerifyWebhookOptions::default());
if result.valid {
    // process the event
}
// also available as senddart.webhooks.verify(...)
```

### Pagination

`list` methods accept optional cursor pagination (there is no auto-paging stream — the crate stays free of a `futures` dependency; loop with `with_after(last_id)` while `has_more` is true):

```rust
use senddart::PaginationParams;

senddart.campaigns.list(Some(PaginationParams::new().with_limit(25).with_after("cursor_abc"))).await?;
```

`limit` must be an integer 1–100 (default 20); `after` and `before` are item ids and are mutually exclusive — violating either is a `422 validation_error`. An unknown cursor is not an error: you get an empty page with `has_more: false`. Responses are `{ object: "list", has_more, data }` — there is no total and no next-cursor field, so page forward with the last `data[].id`.

Watch the unpaged default: `domains`, `api_keys`, `topics`, `campaigns`, `contacts`, `contact_properties`, `segments`, `segments.contacts`, `contacts.list_segments`, `contacts.get_topics` and `emails.receiving.list_attachments` skip the 20-row default when you pass no pagination params — but they are still capped, at **1,000** rows per page, and `has_more` reports the truncation. They do **not** return the whole collection: keep paging with `with_after(last_id)` while `has_more` is true. `templates`, `webhooks`, `audiences`, `automations`, `automations.runs` and `events` always cap at 20.

### Idempotency

Safely retry a send with an idempotency key. The key must be **1–255 characters**, measured after the server trims it — 255, not 256 (`senddart::IDEMPOTENCY_KEY_MAX_LEN`). The crate sends the key verbatim and lets the **server** be the authority: outside that range the API answers `400 invalid_idempotency_key`.

```rust
senddart.emails.send_with_idempotency_key(email, "order-123").await?;
senddart.batch.send_emails_with_idempotency_key(emails, "batch-42").await?;
```

`POST /emails`, `POST /emails/batch`, received-email reply/forward, campaign test sends, inbox sends (`inboxes.threads.reply_with_idempotency_key` / `forward_with_idempotency_key`, `inboxes.drafts.send_with_idempotency_key`), campaign create (`campaigns.create_with_idempotency_key`), campaign send (`campaigns.send_with_idempotency_key` / `send_detailed_with_idempotency_key`), campaign continue (`campaigns.continue_sending_with_idempotency_key`), campaign follow-up create (`campaigns.create_followup_with_idempotency_key`) and event send (`events.send_with_idempotency_key`) implement it. With a key, these calls are also retried after a generic `503`. Every other endpoint — including `events.create` — ignores the header, so a retry there creates a second resource; de-duplicate on your side instead.

Reusing a key with a different payload is `409 invalid_idempotent_request`; reusing it while the first request is still in flight is `409 concurrent_idempotent_requests`; reusing it after the first request finished replays the stored status and body.

### Rate limits

Only the `/emails` **send** surface is rate-limited: 30 requests / 60s per client IP. Reads (`GET /emails`, `GET /emails/:id`, the whole `emails.receiving` subtree and attachment listings) are NOT subject to that cap, so paging a large list no longer risks a 429. Capped responses carry `RateLimit-Limit` / `RateLimit-Remaining` / `RateLimit-Reset` on success as well as on a 429, which is the supported way to pace yourself. The client already retries `429` and `503` automatically (honoring `Retry-After`, up to `DEFAULT_MAX_RETRIES` times) — tune it with `SendDart::builder(key).max_retries(n)`.

Not every `429` is worth waiting for. Only a throttle is retried: `rate_limit_exceeded`, and `reputation_limit_exceeded` when the error's `reputation.retryable` is true. The quota errors — `daily_quota_exceeded`, `monthly_quota_exceeded`, `contact_limit_reached`, `automation_quota_exceeded`, `ai_credits_exceeded`, `max_active_keys` — stay refused until the plan, the period or the account changes, so they are returned at once (read `api.limit`). And when `Retry-After` asks for more than 30 s, the client neither sleeps through it nor cuts it short: the error comes straight back and `api.rate_limit().retry_after` holds the full wait.

Return types stay exactly as they were, so response headers are reached two ways:

- **On an error**, `ApiError::headers` holds that response's headers and `api.rate_limit()` parses them — always the headers of the call that failed.
- **After a success**, `senddart.last_response()` returns the status and headers of the most recent response the client received (after any retries), or `None` before the first call. The slot is shared by every clone of the client, so with concurrent calls read it right after your own `.await`.

```rust
senddart.emails.send(email).await?;
if let Some(meta) = senddart.last_response() {
    let rl = meta.rate_limit(); // RateLimit { limit, remaining, reset, retry_after }
    if rl.remaining == Some(0) {
        tokio::time::sleep(std::time::Duration::from_secs(rl.reset.unwrap_or(60))).await;
    }
    let request_id = meta.header("x-request-id"); // any header, case-insensitive
}
```

`reset` is seconds until the window resets; `retry_after` is the `Retry-After` wait, not capped (the client itself only waits out a `Retry-After` of up to 30s).

## Requirements

- Rust 1.75+
- An async runtime ([`tokio`](https://tokio.rs) shown above; any executor that can drive `reqwest` futures works)

## Documentation

Full docs: <https://www.senddart.com/docs>

## License

MIT

## Recovery and tracking contracts

Use a stable, unique operation key for each intended send, batch, reply, or
forward. Keep the same key and payload when recovering that operation. The
calls listed under **Idempotency** are the supported idempotent endpoints;
event send is one of them, event create is not. Existing calls without options
still work.

```rust
senddart.emails.receiving.reply_with_idempotency_key(id, reply, "reply-operation-1").await?;
senddart.emails.receiving.forward_with_idempotency_key(id, forward, "forward-operation-1").await?;
let health = senddart.domains.tracking_health(domain_id).await?;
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
`..` is refused before anything is sent — the call returns an `ApiError` named
`validation_error` with `status_code` 0. Those three would otherwise address
the collection or the parent resource instead of one item.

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
`unavailable`; older servers answered `shared` instead of `none`), and
`checked_at`. `none` means no tracking subdomain is set: mail is sent untracked. Configure custom tracking through the domain
API and check health before relying on it. A healthy endpoint cannot guarantee
an open event: recipients may block images, and coupon redemption alone is not
proof that the tracking pixel loaded. SDKs preserve supplied HTML/text and do
not infer opens or rewrite editor spacing.

Campaign cancellation also stops pending follow-ups for an already-sent
campaign while retaining its sent history. Permanent received-email deletion
acknowledges a durable cleanup request; attachment/object cleanup can finish
asynchronously. Retrying that deletion is safe; it cannot be undone after the
purge request is accepted.
