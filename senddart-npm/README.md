# senddart

Official Node.js SDK for the [SendDart](https://www.senddart.com) email API — send transactional and marketing email from your own verified domain.

## Install

```bash
npm install senddart
```

## Usage

```ts
import { SendDart } from 'senddart';

const mb = new SendDart('mb_xxxxxxxxx');

const { data, error } = await mb.emails.send({
  from: 'Acme <hello@yourdomain.com>',
  to: ['delivered@test.senddart.com'],
  subject: 'Hello from SendDart',
  html: '<p>Your first email 🎉</p>',
});

if (error) {
  console.error(error.name, error.message);
} else {
  console.log('sent', data.id);
}
```

Every method returns `{ data, error }` — `error` is `null` on success, or
`{ statusCode, name, message }` on failure (no exceptions to catch for API
errors). Branch on `error.name`, never on `error.message`: messages are scrubbed
of provider identifiers and may change.

Plan and quota rejections carry an extra `error.limit` describing what was hit
and which plan would fit:

```ts
if (error?.name === 'daily_quota_exceeded') {
  console.log(`${error.limit?.used}/${error.limit?.limit} sent today`);
  console.log('next plan:', error.limit?.next_plan?.name ?? 'Enterprise');
}
```

Reputation gates carry `error.reputation` (a `ReputationDetail`) saying what was
paused and whether waiting helps, and a `batch.send` that failed part way through
carries `error.sent` / `error.sent_count` — the emails that DID go out, so a retry
does not send them twice:

```ts
if (error?.reputation?.retryable) {
  console.log(`${error.reputation.scope} paused; retry at ${error.reputation.retry_at}`);
}
// Why (`reason`, e.g. 'warming_up' | 'complaint_throttle'), which window ran out
// (`limit_window`), and what lifts it (`lifted_by`, `lifts_when`, `next_stage`).
console.log(error?.reputation?.reason, error?.reputation?.lifts_when);
console.log('already sent, do not resend:', error?.sent_count ?? 0);
```

All three read as `undefined` on an ordinary error, and the full parsed body is
preserved, so a field newer than this SDK version is still reachable.

### Attachments

Attach files by hosted URL (`path`, fetched at send time) or inline base64 (`content`):

```ts
await mb.emails.send({
  from: 'Acme <hello@yourdomain.com>',
  to: ['delivered@test.senddart.com'],
  subject: 'Your invoice',
  html: '<p>Invoice attached.</p>',
  attachments: [
    { filename: 'invoice.pdf', path: 'https://yourdomain.com/invoices/invoice.pdf' },
    { filename: 'report.csv', content: base64Content, content_type: 'text/csv' },
  ],
});
```

### Options

```ts
const mb = new SendDart('mb_xxxxxxxxx', {
  baseUrl: 'https://www.senddart.com/api', // override your API host
  timeoutMs: 30000,  // per-request timeout (default 30s; 0 disables)
  maxRetries: 2,     // auto-retry 429/503 responses (default 2; 0 disables)
});
```

Requests time out after 30 seconds by default. A few routes legitimately run
longer, so these calls always wait at least their route's own budget, whatever
`timeoutMs` says (a larger `timeoutMs` is kept; `0` still disables the timeout):

| Call | Waits at least |
|---|---|
| `batch.send` / `emails.batch`, `contacts.batch` | 120 s |
| `audiences.importSheet`, `automations.createWithAi` | 120 s |
| `contacts.import`, `contacts.previewImport`, `segments.move` | 300 s |

Automatic retries consider only HTTP 429 and 503 and honor `Retry-After`
(with capped exponential backoff otherwise). A 429 is retried only when it is
`rate_limit_exceeded` (or a `reputation_limit_exceeded` whose `reputation.retryable`
is `true`); quota errors (`daily_quota_exceeded`, `monthly_quota_exceeded`,
`contact_limit_reached`, `automation_quota_exceeded`, `ai_credits_exceeded`,
`max_active_keys`) come back at once. A `Retry-After` longer than 30 seconds is
not waited out: the error comes back with `error.retry_after` (seconds) for you
to schedule. Partial or uncertain results stop
immediately. Generic 503 responses retry only reads or a send protected by an
operation key; other writes need a documented rejection before processing.
Network errors, timeouts, 409, 422, and other 5xx responses are never retried.
See **Recovery and tracking contracts** below before retrying in application code.

An id passed to a method that puts it in the URL path (`domains.get(id)`, …)
may not be empty, `.` or `..`: those would address a different resource, so
the call returns a `validation_error` (`statusCode` `0`) without sending
anything.

The send routes (`POST /emails` and `POST /emails/batch`) are rate limited to 30
requests per 60 seconds per IP — read endpoints are not capped. Tripping it
answers `429`, which the retry above already handles.

## Resources

The client exposes one property per resource. Most follow the same
(`create` / `get` / `list` / `update` / `remove`, plus resource-specific verbs)
shape:

`emails` (with nested `emails.receiving`), `batch`, `domains`, `audiences`,
`contacts`, `contactProperties`, `campaigns`, `segments`, `topics`,
`templates`, `automations`, `webhooks`, `logs`, `events`, `apiKeys`, `polls`,
`account`, `inboxes` (with nested `labels`, `threads`, `drafts`, `agent`),
`suppressions`, `usage`.

Several deliberately do not: `emails` sends rather than creates (`send`, plus
`list` / `get` / `update` / `cancel`) and `batch` is `send`-only; `logs` and
`polls` are read-only (`list` + `get`); `usage` is `get`-only; and `apiKeys`
writes need a full-access key — see [API keys](#api-keys).

```ts
// Emails
await mb.emails.send({ from, to, subject, html });   // to: 1-50 recipients
await mb.emails.list({ limit: 20, after });          // cursor pagination
await mb.emails.list({ status: 'bounced', search: 'ada@' });
await mb.emails.list({ folder: 'scheduled' });       // outbox | sent | scheduled | failed — any other value is rejected (422)
await mb.emails.list({ engagement: 'clicked', campaign_scope: 'direct' }); // one-off sends someone clicked
await mb.emails.list({ created_after: '2026-11-01T00:00:00Z', created_before: '2026-12-01T00:00:00Z' });
await mb.emails.list({ statuses: ['bounced', 'failed'], api_key_id: '7', query: 'invoice' }); // statuses merge with status
await mb.emails.get(id);
await mb.emails.sources();                           // per-campaign/automation metrics + api/individual one-off roll-ups
await mb.emails.metrics({ start_date: '2026-11-01', end_date: '2026-11-07', dimensions: ['period', 'domain'] }); // ≤92 UTC days
await mb.emails.share(id);                           // public read-only link, 48 h; replaces the previous one
await mb.emails.listAttachments(id);
await mb.emails.getAttachment(id, attachmentId);
await mb.emails.update(id, { scheduled_at });        // reschedule
await mb.emails.cancel(id);

// Inbound email — `from` must be one of your verified sending addresses
await mb.emails.receiving.list();
await mb.emails.receiving.list({ search: 'refund', created_after: '2026-11-01T00:00:00Z' }); // `query` is an alias of `search`
await mb.emails.receiving.get(id);
await mb.emails.receiving.listAddresses();               // per-address inbound stats
await mb.emails.receiving.update(id, { read: true });    // mark read (false = unread)
// reply and forward need a full-access key (write and send scope)
await mb.emails.receiving.forward(id, { from: 'hello@yourdomain.com', to: 'delivered@test.senddart.com' }); // data.skipped_attachments: files left out
await mb.emails.receiving.reply(id, { from: 'hello@yourdomain.com', text: 'Thanks!' });

// Batch send (alias of mb.emails.batch). Emails that cannot be mailed at all are
// left out and listed in `data.errors` ({ index, name, message }); a batch that
// fails part way returns an error with `sent`, `failed_index` and `errors`.
await mb.batch.send([ /* up to 100 emails */ ]);

// Domains (incl. claiming a domain verified elsewhere)
await mb.domains.create({ name: 'example.com' });
await mb.domains.verify(id);
// tracking_active: true only when open/click tracking is on AND the tracking subdomain is verified
const { data: domain } = await mb.domains.get(id);   // domain?.tracking_active
await mb.domains.recordsCsv(id);   // DNS records as CSV text
await mb.domains.claim({ name: 'example.com' });
await mb.domains.verifyClaim(id);
// detectDns / applyCloudflareDns / applyGoDaddyDns / applyNamecheapDns are
// deprecated: automatic DNS setup was retired and the API answers
// 410 dns_setup_disabled. Add the records from domains.get / recordsCsv at
// your DNS provider. They will be removed in 2.0.

// Contacts are DOMAIN-FIRST: each sending domain has its own contact pool
// (the same address on two domains is two records with separate consent).
await mb.contacts.create({ domain: 'example.com', email, first_name });
await mb.contacts.list({ domain: 'example.com' });
await mb.contacts.get({ id });                  // by contact id (exact) …
await mb.contacts.get({ id: email, domain: 'example.com' }); // … or by email + domain
await mb.contacts.update({ id, unsubscribed: true });
await mb.contacts.remove({ id });
// Bulk: ONE request per batch, not one per contact (max 10,000).
await mb.contacts.batch({ domain: 'example.com', contacts: [{ email }] });
await mb.contacts.batch({ audienceId, contacts: [{ email }], on_conflict: 'skip' });
// Large CSV: upload, preview (nothing written), then import.
const { data: upload } = await mb.contacts.createImportUpload({ audienceId, filename: 'list.csv', size });
// …PUT the file to upload.upload_url…
await mb.contacts.previewImport({ audienceId, storage_key: upload!.storage_key }); // header_row, header_is_data, mapping
// Optional column mapping (one column must map to `email`):
const mapping = { 'E-mail': 'email', Company: 'company', Notes: 'ignore' };
await mb.contacts.previewImport({ audienceId, storage_key: upload!.storage_key, mapping });
await mb.contacts.import({ audienceId, storage_key: upload!.storage_key, mapping }); // bad_rows [{ row, reason }], duplicate_rows
await mb.contacts.addToSegment(contactId, segmentId);
await mb.contacts.listSegments('ada@example.com', { domain: 'example.com' }); // by email: say which domain's contact
await mb.contacts.updateTopics(contactId, {
  topics: [{ id: 'topic_1', subscription: 'opt_in' }],
});

// Contact properties (custom fields)
await mb.contactProperties.create({ name: 'Plan', type: 'string' });

// Campaigns, Segments — also domain-first: `domain` picks the contact pool the
// campaign/segment targets. Segment names are unique per domain (reusable
// across domains), and every domain carries an auto-created "General" segment.
await mb.campaigns.create({ domain: 'example.com', from, subject, html, segment_id });
await mb.campaigns.create({ domain: 'example.com', from, subject, html, send: true },
  { idempotencyKey: 'launch-2026-12' }); // a retry cannot create (and send) it twice
await mb.campaigns.send(id, { scheduled_at }); // in the future; a past time is a 422
await mb.campaigns.send(id, { recipient_limit: 500 }, { idempotencyKey: `${id}-batch-3` }); // manual batch → { id, batch_id, selected_count, status, scheduled_at, recipients }; a retry cannot send the next batch
await mb.campaigns.stats(id);       // counts, rates, top links
await mb.campaigns.engagement(id);  // who opened / clicked / replied
await mb.campaigns.recipients(id, { type: 'clicked', limit: 50 }); // page with `after` = last row id
await mb.campaigns.clickedLinks(id, { limit: 10 });                // most-clicked first
await mb.campaigns.update(id, { name: 'Renamed' }); // a name-only rename works in any status; other edits are draft-only
await mb.campaigns.test(id, { to: ['delivered@test.senddart.com'] }); // [Test] copy to ≤5 inboxes
await mb.campaigns.duplicate(id);       // new draft copy
await mb.campaigns.saveAsTemplate(id);  // new draft template
await mb.campaigns.batches(id);         // daily-batch progress
await mb.campaigns.continueSending(id, { idempotencyKey: `${id}-continue-1` }); // resume a paused send after checks
const { data: bounced } = await mb.campaigns.bouncedContacts(id); // count, sample, version
await mb.campaigns.removeBouncedContacts(id, { version: bounced!.version });
// Follow-ups (campaign must be sending or sent; at most 5 active). Inline
// `followups` from campaigns.create are a different kind (`mode: 'legacy'` in
// campaign.followups): the methods below answer 404 for them.
const { data: fu } = await mb.campaigns.createFollowup(id, {
  condition: 'opened', delay_days: 1, delay_hours: 0, html: '<p>Did you see this?</p>',
}, { idempotencyKey: `${id}-followup-1` });
await mb.campaigns.getFollowup(id, fu!.id);
await mb.campaigns.updateFollowup(id, fu!.id, { condition: 'opened', delay_days: 2, delay_hours: 0, html: '<p>…</p>' });
await mb.campaigns.removeFollowup(id, fu!.id); // cancels it
await mb.campaigns.retryFollowup(id, followupId); // a failed one (inline or added), once fixed: sends to those it has not reached
await mb.segments.create({ domain: 'example.com', name, filter: { status: 'subscribed' } });
await mb.segments.list({ domain: 'example.com' });
await mb.segments.contacts(id);   // preview who matches
await mb.segments.move(id, { destination_id, all: true, preview: true }); // then again without preview

// Templates — every :id route also accepts the template's alias.
// Edits land on the DRAFT; sends always use the published snapshot.
await mb.templates.create({ name, subject, html });
await mb.templates.list({ folder_id: 'root' });   // a folder id, or 'root' = no folder; rows carry folder_id
await mb.templates.list({ search: 'welcome', status: 'published' }); // name, alias or subject; 'draft' | 'published'
await mb.templates.duplicate(id);
await mb.templates.publish(id);
await mb.emails.send({ from, to, template_id, variables: { first_name: 'Ada' } });

// API keys — writes need a full-access key. See "API keys" below.
await mb.apiKeys.list();             // rows include total_uses and created_by

// Account — the account this key belongs to (plan, status, timezone)
await mb.account.get();
// Usage meters and limits (`limit: null` = unlimited)
await mb.usage.get();
// Sending capacity: warm-up stage, throttles and hourly/daily windows for the
// account and each sending domain, why, and what lifts the limit (`limit: null` = no limit)
await mb.reputation.get();

// Suppression list — addresses SendDart will not send to
await mb.suppressions.create({ email: 'ada@example.com' });         // 201 new, 200 already listed
await mb.suppressions.list({ origin: 'bounce', search: 'example.com', limit: 50 });
await mb.suppressions.get('ada@example.com');                       // by id or by address
await mb.suppressions.remove('ada@example.com');                    // by address: every row for it
const { data: added } = await mb.suppressions.batchAdd({ emails: ['a@x.com', 'b@x.com'] }); // ≤1000; see added.skipped
await mb.suppressions.batchRemove({ emails: ['a@x.com'], ids: ['42'] });
```

### Inboxes

Shared inboxes: one address on a domain you send from, its conversations
(threads), labels, drafts and AI agent settings. Reads need read access;
changes need a full-access key; replies, forwards and draft sends need write
**and** send scope and honour an `idempotencyKey`; their answers list
`suppressed` recipients (left out, on the suppression list) and, for a forward,
`skipped_attachments`. Inbox errors carry a `code`
(e.g. `receiving_choice_required`, `address_taken`) next to `name`.

```ts
const { data: inbox } = await mb.inboxes.create({ email_address: 'support@example.com', name: 'Support' });
const inboxId = inbox!.id;
await mb.inboxes.list();
await mb.inboxes.update(inboxId, { from_name: 'Ada from Support', view_mode: 'board' });
// inbox.domain_status: the domain's status ('verified', 'revoked', …) or null
// File mail the address received before the inbox existed: call while `more`
let imported;
do { ({ data: imported } = await mb.inboxes.import(inboxId)); } while (imported?.more);

const { data: label } = await mb.inboxes.labels.create(inboxId, { name: 'Urgent', color: 'red' });
await mb.inboxes.labels.list(inboxId);

// Threads page forward with `after` (the last thread id)
const { data: threads } = await mb.inboxes.threads.list(inboxId, { folder: 'inbox', unread: true, limit: 20 });
await mb.inboxes.threads.search(inboxId, { query: 'invoice', from: 'carol@example.org' });
const threadId = threads!.data[0].id;
await mb.inboxes.threads.update(inboxId, threadId, { read: true, assignee: 'ada@example.com' });
await mb.inboxes.threads.addLabels(inboxId, threadId, { labels: [label!.id] });
await mb.inboxes.threads.setLabels(inboxId, threadId, { labels: [] });   // clears them
await mb.inboxes.threads.removeLabel(inboxId, threadId, label!.id);
await mb.inboxes.threads.remove(inboxId, threadId);                      // to Trash; again = for good

const { data: emails } = await mb.inboxes.threads.listEmails(inboxId, threadId, { limit: 100 }); // oldest first; while has_more, pass after: the last email id
const emailId = emails!.data.at(-1)!.id;
await mb.inboxes.threads.reply(inboxId, threadId, emailId, { text: 'Refund issued.' }, { idempotencyKey: 'refund-1041' });
await mb.inboxes.threads.forward(inboxId, threadId, emailId, { to: ['colleague@example.org'] });

const { data: draft } = await mb.inboxes.drafts.create(inboxId, { mode: 'reply', email_id: emailId, text: 'Hi' });
await mb.inboxes.drafts.update(inboxId, draft!.id, { subject: 'Your refund' });
await mb.inboxes.drafts.send(inboxId, draft!.id);    // { object: 'email', id, inbox_id, thread_id }

await mb.inboxes.agent.get(inboxId);
await mb.inboxes.agent.update(inboxId, { actions: ['draft_reply'], tone: { length: 30, register: 20 } });
```

### API keys

Any key that can read may list keys. Creating, editing and revoking keys need
a **full-access** key (or the dashboard). A sending-only key gets
`401 restricted_api_key`, so a leaked sending key cannot mint itself a wider
one. The full secret is returned once, in `create`'s `token`.

```ts
const { data } = await mb.apiKeys.list();
data!.data.forEach((k) => console.log(k.name, k.token, k.permission, k.last_used_at));

const { data: key } = await mb.apiKeys.create({ name: 'CI', permission: 'sending_access', domain_ids: [domainId] });
console.log(key!.token);                       // store it now — shown only here
await mb.apiKeys.update(key!.id, { name: 'CI (prod)' }); // permission / domain_ids too; full_access clears a restriction
await mb.apiKeys.remove(key!.id);              // revoke
```

### Topics

Topics let contacts manage granular subscriptions (e.g. "Product updates").

```ts
const { data: topic } = await mb.topics.create({
  domain: 'example.com', // topics belong to a sending domain
  name: 'Product updates',
  description: 'New features and releases',
  default_subscription: 'opt_in', // required, and immutable afterwards
});

await mb.topics.list({ domain: 'example.com', limit: 50 });
await mb.topics.update(topic!.id, { visibility: 'public' });
await mb.topics.remove(topic!.id);

// Subscribe/unsubscribe a contact per-topic. The whole list is validated
// before anything is written, so one bad entry rejects the call outright.
await mb.contacts.updateTopics(contactId, {
  topics: [{ id: topic!.id, subscription: 'opt_out' }],
});
```

### Webhooks

The endpoint must be `https://` and must not resolve to a private address.
Event names come from the `WebhookEvent` union (`WEBHOOK_EVENTS` lists them all),
including `suppression.added|removed`, `topic.created|updated|deleted`,
`contact.topics.updated` and the `inbox.*` events.

```ts
const { data: hook } = await mb.webhooks.create({
  endpoint: 'https://yourapp.com/hooks/senddart',
  events: ['email.delivered', 'email.bounced', 'email.unsubscribed'],
});
// hook.signing_secret is shown ONCE, here and on rotate() — store it now.

await mb.webhooks.list();
await mb.webhooks.update(hook!.id, { status: 'disabled' }); // `events` replaces, never merges
await mb.webhooks.remove(hook!.id);

// What the endpoint was sent (newest first), each attempt, and a manual replay
const { data: events } = await mb.webhooks.listEvents(hook!.id, { status: 'failed', type: 'email.bounced', limit: 20 });
const eventId = events!.data[0].id;                  // msg_… (the svix-id)
await mb.webhooks.getEvent(hook!.id, eventId);       // `payload` = the posted body { type, created_at, data }
await mb.webhooks.listEventAttempts(hook!.id, eventId);
await mb.webhooks.replayEvent(hook!.id, eventId);    // one attempt now, same payload and id

// A failed test (or replay) delivery is an error, 422 `webhook_delivery_failed`,
// carrying `delivered: false` and the attempt's fields; a disabled endpoint is
// a 422 `validation_error` and nothing is sent.
const { error: probeError } = await mb.webhooks.test(hook!.id);
if (probeError?.name === 'webhook_delivery_failed') {
  console.error('endpoint unreachable:', probeError.status, probeError.error);
}

// Verify an incoming delivery against the RAW request body. Deliveries older
// than 5 minutes are rejected — pass { toleranceSec: 0 } as a 4th arg to skip
// the freshness check. `verifyWebhookSignature` is also exported standalone,
// for a handler that has the raw body but no client.
const { valid, reason } = mb.webhooks.verify(rawBody, req.headers, signingSecret);
```

### Automations

Build multi-step automations triggered by events, then inspect their runs.

Every automation belongs to one of your sending domains — `domain` is required
on create, and `events.send` names the domain it targets, so the same event
name across several products can never trigger the wrong automation.

```ts
const { data: automation } = await mb.automations.create({
  name: 'Welcome series',
  domain: 'yourdomain.com',
  trigger: 'contact.created', // a plain event name, not an object
});

// Steps can only be added or edited while the automation is `disabled`.
await mb.automations.addStep(automation!.id, {
  type: 'send_email',
  config: { template_id: 'tmpl_welcome' },
});
await mb.automations.update(automation!.id, { status: 'enabled' });
// Re-enabling after contacts waited over an hour answers 409 waiting_enrollments
// (error.waiting, error.oldest) — repeat with on_waiting: 'resume' | 'skip_waiting'.
await mb.automations.update(automation!.id, { status: 'enabled', on_waiting: 'skip_waiting' });
// A scheduled automation bigger than the runs your plan has left answers 409
// insufficient_automation_runs (error.contacts, error.runs_left) — allow_partial: true enables it anyway.
await mb.automations.duplicate(automation!.id); // disabled copy

// Or let AI draft the graph from a prompt (automation must be disabled)
await mb.automations.createWithAi(automation!.id, { prompt: 'Wait 2 days, then send the welcome email' });

// Fire a custom event — only yourdomain.com's automations are triggered
await mb.events.send({ name: 'signup.completed', domain: 'yourdomain.com', email: 'delivered@test.senddart.com', data: { plan: 'pro' } },
  { idempotencyKey: 'signup-ada-2026-11' }); // a retry cannot record (and enroll) it twice
// Always recorded; `run_limit_reached: true` when the plan's automation-run limit kept the contact out of an automation.

// Inspect execution
const { data: runs } = await mb.automations.runs(automation!.id, { limit: 25, status: ['failed', 'cancelled'], created_after: '2026-11-01' });
await mb.automations.getRun(automation!.id, runs!.data[0].id);
await mb.automations.cancelRun(automation!.id, runs!.data[0].id); // `cancelled: false` if it had already finished

// Event definitions, by id or name
await mb.events.get('signup.completed');
```

`automations.list()` omits `steps` and `connections` — retrieve a single
automation to get its graph. List rows carry `runs` (total runs), and a
disabled automation with contacts still mid-flow reads `status: 'draining'`.

### Logs

```ts
await mb.logs.list({ limit: 100, after });
await mb.logs.get(logId);
```

### Pagination

`list()` methods accept optional cursor pagination — `{ limit?, after?, before? }`.
`limit` is an integer 1–100 (default 20), and `after`/`before` are item ids and
are mutually exclusive. Responses are `{ object: 'list', has_more, data }`;
there is no `total` and no `next_cursor` — page forward with the last row's `id`:

```ts
let after: string | undefined;
do {
  const { data } = await mb.campaigns.list({ limit: 25, after });
  after = data!.data.at(-1)?.id;
} while (/* data!.has_more */ after);
```

Or let `autoPaginate` fetch the pages (lazily, 100 per request by default). A
failed page throws `SendDartPaginationError` (its `error` is the API error). It
pages on the last row's `id`, or its `email_id` on `polls.list`; a page that
says `has_more` but offers neither throws too (`error.name` `pagination_error`)
rather than end early:

```ts
import { autoPaginate } from 'senddart';

for await (const contact of autoPaginate((page) => mb.contacts.list({ domain: 'example.com', ...page }))) {
  console.log(contact.email);
}
```

Some list endpoints return **everything** when you pass no pagination params at
all: `domains`, `apiKeys`, `topics`, `campaigns`, `contacts`, `segments`,
`contactProperties` and `polls`. Pass `limit` if you want a bounded page.
`templates`, `webhooks`, `audiences`, `automations`, `automations.runs` and
`events` always default to 20.

`emails.receiving.list()` is its own case: with no `limit` and no cursor it
returns up to **1000** rows in a single response (and
`emails.receiving.listAttachments()` returns every attachment). Pass `limit` for
normal 1–100 paging.

An unknown cursor is not an error — it returns an empty page with
`has_more: false`.

### Response headers and rate limits

Every result also carries the response `headers` (names lower-cased; `null`
when no response arrived), so you can watch your rate limit:

```ts
import { parseRateLimit } from 'senddart';

const { data, error, headers } = await mb.emails.send(payload);
const { limit, remaining, reset, retryAfter } = parseRateLimit(headers);
```

`reset` and `retryAfter` are seconds. The client already retries
`rate_limit_exceeded` 429s for you when the wait is 30 seconds or less (see
Options); the headers are for pacing your own work.

### Idempotency

Pass an idempotency key so a retried send is de-duplicated instead of delivered
twice.

```ts
await mb.emails.send(payload, { idempotencyKey: 'order-123' });
await mb.batch.send(payloads, { idempotencyKey: 'nightly-digest-2026-08-08' });
```

- The key must be **1–255 characters**, measured after the server trims it —
  255, not 256. The exported `IDEMPOTENCY_KEY_MAX_LENGTH` carries that number.
  The SDK sends the key verbatim and lets the **server** be the authority: an
  out-of-range key comes back as `400 invalid_idempotency_key`.
- **`emails.send`, `batch.send`, received-email reply/forward, `campaigns.create`, `campaigns.createFollowup`, `campaigns.test`, `campaigns.send`, `campaigns.continueSending`, `events.send`, and inbox thread reply/forward and draft send honour the header.** Everywhere else —
  including `events.create` — it is accepted and forwarded but ignored, so a retry
  there creates a second resource. De-duplicate on your side instead.
- With a key, these calls are also retried automatically after a generic
  `503` (see Options); without one they are not.
- Reusing a key with a different payload is a `409 invalid_idempotent_request`;
  reusing it while the first call is still in flight is
  `409 concurrent_idempotent_requests`; reusing it after the first call
  completed replays the original response.

## Requirements

Node.js 18+ (uses the global `fetch`). For older runtimes pass a `fetch` implementation: `new SendDart(key, { fetch })`.

The API rejects any request without a `User-Agent` header (`403
validation_error`). The SDK always sends one — if you supply your own `fetch`,
do not strip it.

## Documentation

Full docs: <https://www.senddart.com/docs>

## License

MIT

## Recovery and tracking contracts

Use a stable, unique operation key for each intended send, batch, reply, or
forward. Keep the same key and payload when recovering that operation. The
calls listed under **Idempotency** are the supported idempotent endpoints;
`events.send` is one of them, `events.create` is not. Existing calls without
options still work.

```ts
await mb.emails.receiving.reply(id, reply, { idempotencyKey: 'reply-operation-1' });
await mb.emails.receiving.forward(id, forward, { idempotencyKey: 'forward-operation-1' });
const health = await mb.domains.trackingHealth(domainId);
```

Automatic retries consider only 429/503. They stop on an original email `id`,
positive `sent_count`, nonempty `sent` or `reserved`, or `batch_incomplete`.
A 429 retries only as `rate_limit_exceeded` (or a retryable
`reputation_limit_exceeded`), never as a quota error, and never past a
`Retry-After` over 30 seconds; a generic 503 can retry a read or a send with
the same supported key. Other writes retry only documented pre-processing
rejections (`service_unavailable`, `sending_service_unavailable`,
`sending_configuration_unavailable`, `contacts_busy`, `contacts_timeout`).
No network/body-read failure, 409, 422, or other 5xx is retried automatically.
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
`unavailable`; `none` = no tracking subdomain, so mail is sent untracked —
servers before 1.3.0 answered `shared` instead), and `checked_at`. Tracking runs
only through a verified tracking subdomain; a domain's `tracking_active` says
whether it does. Configure custom tracking through the domain
API and check health before relying on it. A healthy endpoint cannot guarantee
an open event: recipients may block images, and coupon redemption alone is not
proof that the tracking pixel loaded. SDKs preserve supplied HTML/text and do
not infer opens or rewrite editor spacing.

Campaign cancellation also stops pending follow-ups for an already-sent
campaign while retaining its sent history. Permanent received-email deletion
acknowledges a durable cleanup request; attachment/object cleanup can finish
asynchronously. Retrying that deletion is safe; it cannot be undone after the
purge request is accepted.
