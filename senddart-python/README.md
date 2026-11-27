# senddart

Official Python SDK for the [SendDart](https://www.senddart.com) email API — send transactional and marketing email from your own verified domain.

Zero dependencies (Python standard library only). Python 3.8+.

## Install

```bash
pip install senddart
```

## Setup

Grab your API key from the [SendDart dashboard](https://www.senddart.com).

```python
import senddart

senddart.api_key = "mb_xxxxxxxxx"
```

## Send your first email

```python
import senddart

senddart.api_key = "mb_xxxxxxxxx"

params: senddart.Emails.SendParams = {
    "from": "Acme <hello@yourdomain.com>",
    "to": ["delivered@test.senddart.com"],
    "subject": "Hello from SendDart",
    "html": "<p>Your first email 🎉</p>",
}

email = senddart.Emails.send(params)
print(email["id"])
```

Every method returns the parsed JSON response — except the three binary
download helpers (`Emails.Receiving.get_attachment`, `Emails.Receiving.get_raw`
and `Domains.records_csv`), which return `bytes`. On any non-2xx status the SDK
raises `senddart.SendDartError` carrying the API error body:

```python
try:
    senddart.Emails.send(params)
except senddart.SendDartError as e:
    print(e.status_code, e.name, e.message)   # e.g. 422 validation_error "..."
```

### Attachments

Attach files by hosted URL (`path`, fetched at send time) or inline base64 (`content`):

```python
senddart.Emails.send({
    "from": "Acme <hello@yourdomain.com>",
    "to": ["delivered@test.senddart.com"],
    "subject": "Your invoice",
    "html": "<p>Invoice attached.</p>",
    "attachments": [
        {"filename": "invoice.pdf", "path": "https://yourdomain.com/invoices/invoice.pdf"},
        {"filename": "report.csv", "content": base64_content, "content_type": "text/csv"},
    ],
})
```

### Batch send

```python
senddart.Batch.send([
    {"from": "hello@yourdomain.com", "to": ["delivered@test.senddart.com"], "subject": "Hi A", "html": "<p>A</p>"},
    {"from": "hello@yourdomain.com", "to": ["delivered@test.senddart.com"], "subject": "Hi B", "html": "<p>B</p>"},
])  # up to 100 emails per request
```

A batch succeeds in one of two ways, chosen by its **size** alone — branch on
`queued`, not on the absence of an error:

| Batch size | Status | Response | What happened |
|---|---|---|---|
| 1–40 | `200` | no `queued` key at all — never `queued: False` | every id in `data` is already handed to the mail service |
| 41–100 | `202` | `queued: True`, `queued_count == len(result["data"])` | ids are real, but the emails are still `scheduled` — **nothing has been transmitted yet** |

```python
result = senddart.Batch.send(payloads)
if result.get("queued"):
    # Accepted, not sent. Poll senddart.Emails.get(id) for the outcome.
    ...
```

Queuing is the only way the documented 100-email maximum can be accepted at all:
100 inline sends run past the platform's request ceiling. A batch carrying an
`@test.senddart.com` simulator recipient in `to`, `cc` or `bcc` stays inline at any
size. An inline batch near the 40-email boundary can take ~100s server-side, so a
batch send waits at least 120 s whatever `senddart.timeout` says (see Options).
Always pass an `idempotency_key`, since a client that gives up mid-request cannot
tell what was already sent.

### Options

```python
senddart.base_url = "https://www.senddart.com/api"   # override your API host
senddart.timeout = 30            # per-request timeout in seconds (default 30)
senddart.max_retries = 2         # auto-retry 429/503 responses (default 2; 0 disables)
```

Requests time out after 30 seconds by default. A few routes legitimately run
longer, so these calls always wait at least their route's own budget, whatever
`senddart.timeout` says (a larger value is kept; `0` still disables the timeout):

| Call | Waits at least |
|---|---|
| `Batch.send` / `Emails.batch`, `Contacts.batch` | 120 s |
| `Audiences.import_sheet`, `Automations.create_with_ai` | 120 s |
| `Contacts.import_csv`, `Contacts.preview_import`, `Segments.move` | 300 s |

Automatic retries consider only HTTP 429 and 503 and honor `Retry-After`
(with capped exponential backoff otherwise). A 429 is retried only when it is
`rate_limit_exceeded` (or a `reputation_limit_exceeded` whose
`reputation["retryable"]` is `True`); quota errors (`daily_quota_exceeded`,
`monthly_quota_exceeded`, `contact_limit_reached`, `automation_quota_exceeded`,
`ai_credits_exceeded`, `max_active_keys`) are raised at once. A `Retry-After`
longer than 30 seconds is not waited out: the error is raised with
`e.retry_after` (seconds) for you to schedule. Partial or uncertain results stop
immediately. Generic 503 responses retry only reads or a send protected by an
operation key; other writes need a documented rejection before processing.
Network errors, timeouts, 409, 422, and other 5xx responses are never retried.
See **Recovery and tracking contracts** below before retrying in application code.

An id that goes into the URL path (`Domains.get(domain_id)`, …) may not be
empty, `.` or `..`: those would address a different resource, so the call
raises `SendDartError` (`status_code` 0, `name` `validation_error`) without
sending anything.

### Errors

`SendDartError` carries the `{statusCode, name, message}` envelope. Match on
`name` and read `status_code` — messages are scrubbed server-side and a few
handlers override the status a name usually maps to, so neither is safe to
hard-code. Extra fields ride along on the exception:

```python
try:
    senddart.Emails.send(params)
except senddart.SendDartError as e:
    if e.name == "daily_quota_exceeded":
        print(e.limit["used"], e.limit["limit"], e.limit["next_plan"])
    if e.retry_after:
        time.sleep(e.retry_after)
    print(e.body)          # the full parsed error body

try:
    senddart.Batch.send(payloads, options={"idempotency_key": "batch-1"})
except senddart.SendDartError as e:
    already_sent = e.sent          # [{"id": ...}, ...] — do NOT resend these
    print(e.sent_count, e.failed_index)
    print(e.errors)                # [{"index", "name", "message"}] — left out, not sent
```

A batch whose emails all went out answers `{"data": [...]}`; one where some
could not be mailed at all (e.g. a suppressed recipient) still sends the rest
and adds `"errors": [{"index", "name", "message"}]` for the ones left out.
Inbox replies, forwards and draft sends answer with `suppressed` (recipients
left out because they are on the suppression list) and, for a forward,
`skipped_attachments`.

A reputation gate (`reputation_paused`, `reputation_limit_exceeded`) puts its
detail on `e.reputation`: `retryable`, `scope`, `status`, the hourly/daily
limits and use, `retry_at`, and why and what lifts it — `reason` (e.g.
`warming_up`, `complaint_throttle`), `cause`, `stage` / `max_stage`,
`requested`, `limit_window` (`hourly` | `daily`), `next_stage`, `lifted_by`,
`lifts_when`. Values are plain strings; read with `.get` (every key is optional).

A key without the scope a call needs answers `401 restricted_api_key` (for
example a sending-only key calling `ApiKeys.create`). Inbox refusals also carry
a machine `code` in `e.body["code"]` (e.g. `receiving_choice_required`).

Enabling an automation whose contacts have waited more than an hour while it
was off answers `409 waiting_enrollments` (never retried). `e.waiting` is how
many contacts are waiting and `e.oldest` the oldest due time; repeat the update
with `on_waiting`:

```python
try:
    senddart.Automations.update(automation_id, {"status": "enabled"})
except senddart.SendDartError as e:
    if e.name != "waiting_enrollments":
        raise
    print(e.waiting, e.oldest)     # 12 '2026-11-20T08:00:00.000Z'
    senddart.Automations.update(automation_id, {"status": "enabled", "on_waiting": "resume"})
    # or "skip_waiting": skip them and enable for new contacts only
```

Enabling a scheduled automation whose pool is bigger than the automation runs
your plan has left answers `409 insufficient_automation_runs` (`e.contacts`,
`e.runs_left`); repeat with `"allow_partial": True` to enable it anyway.
`Events.send` always records the event and says `run_limit_reached: True` when
that limit kept the contact out of an automation (it is no longer a 429).

### Response headers and rate limits

Methods keep returning the parsed body. The status code and headers of the
most recent response are on `senddart.last_response()`, with header names
lower-cased and the `RateLimit-Limit` / `RateLimit-Remaining` /
`RateLimit-Reset` / `Retry-After` headers parsed into a `senddart.RateLimit`:

```python
senddart.Emails.send(params)
info = senddart.last_response()
print(info.status_code, info.header("ratelimit-remaining"))
limits = info.rate_limit          # RateLimit(limit=10, remaining=9, reset=1, retry_after=None)
if limits.remaining == 0:
    time.sleep(limits.reset or 1)
```

`last_response()` is thread-local — each thread sees its own latest call — so
read it straight after the call it describes. It is `None` before the first
call and after a call that got no HTTP response (network error, timeout,
missing API key). A raised `SendDartError` carries the same data on
`e.headers` and `e.rate_limit`, which is most useful on a 429.

## The domain-first model

SendDart is DOMAIN-FIRST: each of your verified sending domains has its own
contact pool — the same address on two domains is two records with separate
consent. That means:

- `Contacts` take a `domain` (required to create/list on the flat `/contacts`
  API; disambiguates an email id on get/update/remove).
- `Segments` and `Topics` belong to a domain (`domain` required on create and list).
- `Campaigns.create` REQUIRES `domain` — it picks the contact pool the campaign
  targets (the `from` address may be a different verified domain).
- `Automations.create` REQUIRES `domain`, and `Events.send` REQUIRES `domain` —
  only automations belonging to that domain are triggered, so the same event
  name (e.g. `user.created`) across several products can never double-fire.

## Resources

Each resource is a class with methods following a consistent
`create` / `get` / `list` / `update` / `remove` shape (plus resource-specific verbs):
`Emails` (with nested `Emails.Receiving`), `Batch`,
`Domains`, `Audiences`, `Contacts`, `ContactProperties`, `Campaigns`,
`Segments`, `Topics`, `Templates`, `Automations`, `Webhooks`, `Events`,
`ApiKeys`, `Logs`, `Polls`, `Account`, `Inboxes` (with nested
`Inboxes.Labels`, `Inboxes.Threads`, `Inboxes.Drafts`, `Inboxes.Agent`),
`Suppressions`, `Usage`, `Reputation`.

```python
# Emails
senddart.Emails.send(params)
senddart.Emails.list({"limit": 20, "after": cursor})   # cursor pagination
senddart.Emails.list({"status": "bounced", "search": "acme.com"})  # filters
senddart.Emails.list({"folder": "sent"})  # outbox / sent / scheduled / failed — any other value 422s
senddart.Emails.list({
    "engagement": "opened",                   # delivered / opened / clicked / replied / bounced / complained
    "campaign_scope": "direct",               # one-off sends only, no campaign mail
    "created_after": "2026-01-01T00:00:00Z",  # ISO 8601 range (after/before are the cursors)
    "created_before": "2026-01-31T00:00:00Z",
})
senddart.Emails.list({"statuses": ["bounced", "failed"], "api_key_id": "41", "query": "acme"})
senddart.Emails.get(email_id)
senddart.Emails.update(email_id, {"scheduled_at": "2026-08-01T09:00:00Z"})  # reschedule
senddart.Emails.cancel(email_id)
senddart.Emails.sources()                # per-campaign/automation send metrics
senddart.Emails.metrics({"start_date": "2026-11-01", "end_date": "2026-11-21", "dimensions": ["period", "domain"]})
senddart.Emails.share(email_id)          # public read-only link, valid 48 h
senddart.Emails.list_attachments(email_id)
senddart.Emails.get_attachment(email_id, attachment_id)

# Inbound email
senddart.Emails.Receiving.list()
senddart.Emails.Receiving.list({"query": "invoice", "created_after": "2026-11-01T00:00:00Z"})
senddart.Emails.Receiving.list_addresses()    # per-address inbound stats
senddart.Emails.Receiving.get(email_id)
senddart.Emails.Receiving.update(email_id, {"read": True})   # mark read / unread
senddart.Emails.Receiving.list_attachments(email_id)
senddart.Emails.Receiving.get_attachment(email_id, attachment_id)  # -> bytes
senddart.Emails.Receiving.get_raw(email_id)                            # -> bytes (RFC822)
# reply and forward need a full-access key (write and send scope)
senddart.Emails.Receiving.forward(email_id, {"from": "me@yourdomain.com", "to": "delivered@test.senddart.com"})  # "skipped_attachments": files left out
senddart.Emails.Receiving.reply(email_id, {"from": "me@yourdomain.com", "html": "<p>Thanks!</p>"})
senddart.Emails.Receiving.remove(email_id)

# Domains (incl. claiming a domain verified elsewhere)
senddart.Domains.create({"name": "yourdomain.com"})
senddart.Domains.verify(domain_id)
senddart.Domains.claim({"name": "yourdomain.com"})
senddart.Domains.verify_claim(domain_id)
senddart.Domains.mx_check("yourdomain.com")   # live MX lookup
senddart.Domains.records_csv(domain_id)       # -> bytes (text/csv)
senddart.Domains.get(domain_id)["tracking_active"]  # True only when open/click tracking is on AND the tracking subdomain is verified
# Deprecated: detect_dns, apply_cloudflare_dns, apply_godaddy_dns and
# apply_namecheap_dns raise a DeprecationWarning. Automatic DNS setup was retired
# on 2026-10-15 and the API answers 410 dns_setup_disabled — add the records from
# Domains.get / Domains.records_csv at your DNS provider. Removed in 2.0.

# Contacts (domain-first)
senddart.Contacts.create({"domain": "yourdomain.com", "email": "user@example.com", "first_name": "Ada"})
senddart.Contacts.list({"domain": "yourdomain.com"})
senddart.Contacts.get({"id": contact_id})                                # by id (exact) …
senddart.Contacts.get({"id": "user@example.com", "domain": "yourdomain.com"})  # … or by email + domain
senddart.Contacts.update({"id": contact_id, "unsubscribed": True})
senddart.Contacts.remove({"id": contact_id})
senddart.Contacts.batch({"audience_id": aud_id, "contacts": [{"email": "a@b.com"}]})
# Domain-first: import straight into a domain's pool, no audience id needed.
senddart.Contacts.batch({"domain": "yourdomain.com", "contacts": [{"email": "a@b.com"}]})
senddart.Contacts.import_csv({"audience_id": aud_id, "csv": "email,company\na@b.com,Acme"})
senddart.Contacts.create_import_upload({"audience_id": aud_id, "filename": "big.csv", "size": 90_000_000})
# After the PUT: check the file before importing it (read-only)
senddart.Contacts.preview_import({"audience_id": aud_id, "storage_key": storage_key})
# Map columns yourself (one column must be email): preview and import take `mapping`
mapping = {"E-mail": "email", "Given name": "first_name", "Notes": "ignore", "Company": "company"}
senddart.Contacts.preview_import({"audience_id": aud_id, "storage_key": storage_key, "mapping": mapping})
senddart.Contacts.import_csv({"audience_id": aud_id, "storage_key": storage_key, "mapping": mapping})
senddart.Contacts.add_to_segment(contact_id, segment_id)
senddart.Contacts.list_segments(contact_id)
senddart.Contacts.list_segments("ada@yourdomain.com", {"domain": "yourdomain.com"})  # by email: which domain's contact
# import_csv answers also carry bad_rows [{"row", "reason"}] and duplicate_rows
senddart.Contacts.update_topics(contact_id, {"topics": [{"id": topic_id, "subscription": "opt_in"}]})

# Contact properties (custom fields / merge tags)
senddart.ContactProperties.create({"key": "plan", "type": "string"})

# Campaigns & Segments (domain-first)
senddart.Campaigns.create({"domain": "yourdomain.com", "from": sender, "subject": subject, "html": html})
senddart.Campaigns.create({"domain": "yourdomain.com", "from": sender, "subject": subject, "html": html, "send": True},
                          {"idempotency_key": "launch-2026-12"})  # a retry cannot create (and send) it twice
senddart.Campaigns.send(campaign_id, {"scheduled_at": "tomorrow at 9am"})  # in the future; a past time is a 422
senddart.Campaigns.send(campaign_id, {"recipient_limit": 500},
                        {"idempotency_key": f"{campaign_id}-batch-3"})  # manual batch: the next 500 not yet attempted; a retry cannot send the next batch
# → {"id", "batch_id", "selected_count", "status", "scheduled_at", "recipients"}
senddart.Campaigns.stats(campaign_id)
senddart.Campaigns.engagement(campaign_id)   # who opened / clicked / replied
senddart.Campaigns.recipients(campaign_id, {"type": "clicked", "limit": 50})  # page with after=<last id>
senddart.Campaigns.clicked_links(campaign_id, {"limit": 10})                  # most-clicked first
senddart.Campaigns.ab(campaign_id)
senddart.Campaigns.update(campaign_id, {"name": "Spring launch"})  # rename works in any status; other fields are draft-only
senddart.Campaigns.duplicate(campaign_id)                     # new draft copy
senddart.Campaigns.test(campaign_id, {"to": ["me@yourdomain.com"]})  # 1-5 addresses, subject gets "[Test] "
senddart.Campaigns.save_as_template(campaign_id)              # new draft template
senddart.Campaigns.continue_sending(campaign_id, {"idempotency_key": f"{campaign_id}-continue-1"})  # resume a paused campaign
senddart.Campaigns.batches(campaign_id)                       # daily-batch progress
bounced = senddart.Campaigns.bounced_contacts(campaign_id)    # {"count", "sample", "version"}
senddart.Campaigns.remove_bounced_contacts(campaign_id, {"version": bounced["version"]})
# Inline "followups" from Campaigns.create are a different kind ("mode": "legacy"
# in Campaigns.get): get/update/remove_followup answer 404 for them.
followup = senddart.Campaigns.create_followup(campaign_id, {
    "condition": "opened", "delay_days": 2, "delay_hours": 0, "html": "<p>One more thing…</p>",
}, {"idempotency_key": f"{campaign_id}-followup-1"})
senddart.Campaigns.get_followup(campaign_id, followup["id"])
senddart.Campaigns.update_followup(campaign_id, followup["id"], {   # send the full body again
    "condition": "opened", "delay_days": 3, "delay_hours": 0, "html": "<p>Last call</p>",
    "resend_previously_sent": False,
})
senddart.Campaigns.remove_followup(campaign_id, followup["id"])   # cancels it
senddart.Segments.create({"domain": "yourdomain.com", "name": "VIP", "filter": {"status": "subscribed"}})
senddart.Segments.list({"domain": "yourdomain.com"})
senddart.Segments.contacts(segment_id)   # preview who matches
preview = senddart.Segments.move(segment_id, {"destination_id": other_id, "all": True, "preview": True})
senddart.Segments.move(segment_id, {"destination_id": other_id, "all": True, "expected_count": preview["count"]})

# Topics (domain-first)
senddart.Topics.create({"domain": "yourdomain.com", "name": "Product updates", "default_subscription": "opt_in"})
senddart.Topics.list({"domain": "yourdomain.com"})

# Templates
senddart.Templates.create({"name": "Welcome", "subject": "Hi {{first_name}}", "html": html})
senddart.Templates.duplicate(template_id)
senddart.Templates.publish(template_id)
senddart.Templates.list({"folder_id": "root"})   # or a folder id; rows carry folder_id
senddart.Templates.list({"search": "welcome", "status": "published"})  # name, alias or subject; draft | published
senddart.Emails.send({"from": sender, "to": to, "template_id": tmpl_id, "variables": {"first_name": "Ada"}})

# Audiences
senddart.Audiences.list()
senddart.Audiences.import_sheet(audience_id, {"url": sheet_url})

# API keys (create / update / remove need a full-access key)
senddart.ApiKeys.list()     # rows include total_uses and created_by
key = senddart.ApiKeys.create({"name": "Production", "permission": "sending_access", "domain_ids": [domain_id]})
key["token"]                # the secret, shown once
senddart.ApiKeys.update(key["id"], {"name": "Production (EU)"})
senddart.ApiKeys.remove(key["id"])

# Suppressions
senddart.Suppressions.create({"email": "someone@example.com"})
senddart.Suppressions.list({"origin": "bounce", "search": "example.com"})
senddart.Suppressions.get("someone@example.com")    # by id or address
senddart.Suppressions.remove("someone@example.com")
senddart.Suppressions.batch_add({"emails": ["a@example.com", "b@example.com"]})
senddart.Suppressions.batch_remove({"ids": ["12"], "emails": ["b@example.com"]})

# Usage meters and limits (limit None = unlimited)
senddart.Usage.get()

# Sending capacity: what the account and each sending domain may send right now
# (status, warm-up stage, hourly/daily windows, why a limit applies, what lifts it)
cap = senddart.Reputation.get()
cap["account"]["hourly"]["remaining"]   # None = no limit
cap["domains"][0]["next_stage"]         # {"stage", "hourly_limit", "daily_limit", "requires", "progress"} or None

# Account the key belongs to (plan, status, timezone)
senddart.Account.get()

# Logs & Polls
senddart.Logs.list({"limit": 100, "method": "POST", "status": 429})
senddart.Logs.get(log_id)
senddart.Polls.list()
senddart.Polls.get(email_id)
```

### Managing API keys

`ApiKeys.create`, `ApiKeys.update` and `ApiKeys.remove` work with a
**full-access** key (or in the dashboard). A sending-only key is refused with
`401 restricted_api_key`, so a leaked sending key cannot mint itself a
full-access one. A domain restriction (`domain_id` / `domain_ids`) is only valid
on a `sending_access` key; the secret `token` is returned once, by `create`.

### Inboxes

Shared inboxes: conversations (threads), their emails, labels, drafts and the
AI agent settings. Path ids come first, in path order, then one params dict.

```python
inbox = senddart.Inboxes.create({"email_address": "support@yourdomain.com", "name": "Support"})
senddart.Inboxes.list()
senddart.Inboxes.update(inbox["id"], {"from_name": "Acme Support"})
# inbox["domain_status"]: the domain's status ("verified", "revoked", ...) or None
# File mail the address received before the inbox existed (import is a keyword):
while senddart.Inboxes.import_mail(inbox["id"])["more"]:
    pass

label = senddart.Inboxes.Labels.create(inbox["id"], {"name": "Billing", "color": "amber"})
senddart.Inboxes.Labels.list(inbox["id"])

threads = senddart.Inboxes.Threads.list(inbox["id"], {"folder": "inbox", "unread": True})
senddart.Inboxes.Threads.search(inbox["id"], {"query": "refund", "from": "ada@example.com"})
thread_id = threads["data"][0]["id"]
senddart.Inboxes.Threads.update(inbox["id"], thread_id, {"read": True, "assignee": "me@yourdomain.com"})
senddart.Inboxes.Threads.add_labels(inbox["id"], thread_id, {"labels": [label["id"]]})
senddart.Inboxes.Threads.set_labels(inbox["id"], thread_id, {"labels": []})   # clear
emails = senddart.Inboxes.Threads.list_emails(inbox["id"], thread_id, {"limit": 100})  # oldest first; while has_more, pass "after": the last email id
email_id = emails["data"][-1]["id"]
senddart.Inboxes.Threads.reply(inbox["id"], thread_id, email_id, {"html": "<p>Done!</p>"},
                               options={"idempotency_key": "reply-1"})
senddart.Inboxes.Threads.forward(inbox["id"], thread_id, email_id, {"to": "billing@yourdomain.com"})

draft = senddart.Inboxes.Drafts.create(inbox["id"], {"mode": "reply", "email_id": email_id, "html": "<p>Hi</p>"})
senddart.Inboxes.Drafts.update(inbox["id"], draft["id"], {"subject": "Re: your order"})
senddart.Inboxes.Drafts.send(inbox["id"], draft["id"])

senddart.Inboxes.Agent.get(inbox["id"])
senddart.Inboxes.Agent.update(inbox["id"], {"instructions": "Be brief.", "tone": {"length": 30}})
```

Replying, forwarding and sending a draft need a full-access key and honour
`idempotency_key`.

### Automations & Events

Every automation belongs to one of your sending domains — `domain` is required
on create, and `Events.send` names the domain it targets.

```python
automation = senddart.Automations.create({
    "name": "Welcome series",
    "domain": "yourdomain.com",
    "trigger": "contact.created",
})

senddart.Automations.add_step(automation["id"], {
    "type": "send_email",
    "config": {"template_id": "tmpl_welcome"},
})
senddart.Automations.update(automation["id"], {"status": "enabled"})

# Fire a custom event — only yourdomain.com's automations are triggered
senddart.Events.send({
    "event": "signup.completed",
    "domain": "yourdomain.com",
    "email": "delivered@test.senddart.com",
    "payload": {"plan": "pro"},
}, {"idempotency_key": "signup-ada-2026-11"})  # a retry cannot record (and enroll) it twice
senddart.Events.create({"name": "signup.completed", "schema": {"plan": "string"}})
senddart.Events.update(event_id, {"schema": {"plan": "string", "seats": "number"}})
senddart.Events.get("signup.completed")   # by id or by name

# Inspect execution
runs = senddart.Automations.runs(automation["id"], {
    "limit": 25, "status": "running,failed", "created_after": "2026-11-01T00:00:00Z",
})
senddart.Automations.get_run(automation["id"], runs["data"][0]["id"])
senddart.Automations.cancel_run(automation["id"], runs["data"][0]["id"])
senddart.Automations.stop(automation["id"])
senddart.Automations.duplicate(automation["id"])   # disabled copy
```

`Automations.list` rows also carry `runs`, the automation's run count, and
`status` may read `draining` while an automation being switched off finishes
its in-flight runs.

The step graph is edited while the automation is **disabled** —
`add_step` / `update_step` / `delete_step` (and changing `domain`, `trigger` or
`connections`) all 422 on an enabled automation.
`Automations.create_with_ai` builds or extends the graph from a prompt:

```python
senddart.Automations.create_with_ai(automation["id"], {"prompt": "Wait 2 days, then send the welcome email"})
```

### Webhooks

```python
hook = senddart.Webhooks.create({
    "endpoint": "https://yourapp.com/hooks/senddart",   # must be https://
    "events": ["email.delivered", "email.bounced", "email.unsubscribed"],
})
signing_secret = hook["signing_secret"]   # shown ONCE, only here

senddart.Webhooks.list()
senddart.Webhooks.update(hook["id"], {"status": "disabled"})
senddart.Webhooks.rotate(hook["id"])    # new secret, returned once
try:
    senddart.Webhooks.test(hook["id"])
except senddart.SendDartError as e:
    if e.name == "webhook_delivery_failed":   # 422: your endpoint did not take it
        print("test delivery failed:", e.body.get("status"), e.body.get("error"))

# What the endpoint was sent, and redelivery
events = senddart.Webhooks.list_events(hook["id"], {"status": "failed", "type": "email.bounced"})
event_id = events["data"][0]["id"]
senddart.Webhooks.get_event(hook["id"], event_id)   # payload = the posted body {"type", "created_at", "data"}
senddart.Webhooks.list_event_attempts(hook["id"], event_id)
senddart.Webhooks.replay_event(hook["id"], event_id)  # a failed delivery raises webhook_delivery_failed too
```

A test or replay that your endpoint did not accept raises `SendDartError`
(422, `name` `webhook_delivery_failed`); `e.body` also holds `delivered: False`
and the attempt's fields (`status` / `error` for a test, `attempt` / `event` for
a replay). Testing a disabled endpoint raises `validation_error` (422) and
sends nothing.

Event names: `email.sent`, `email.delivered`, `email.delivery_delayed`,
`email.bounced`, `email.complained`, `email.opened`, `email.clicked`,
`email.failed`, `email.scheduled`, `email.suppressed`, `email.received`,
`email.replied`, `email.unsubscribed`, `contact.created`, `contact.updated`,
`contact.deleted`, `contact.topics.updated`, `domain.created`,
`domain.updated`, `domain.deleted`, `suppression.added`,
`suppression.removed`, `topic.created`, `topic.updated`, `topic.deleted`,
`inbox.created`, `inbox.updated`, `inbox.deleted`, `inbox.email.received`,
`inbox.email.sent`, `inbox.thread.created`, `inbox.thread.assigned`,
`inbox.thread.unassigned`, `inbox.thread.folder.updated`,
`inbox.thread.labels.updated`, `inbox.draft.created`, `inbox.draft.updated`,
`inbox.draft.deleted` and `inbox.draft.sent`.

Verify incoming deliveries locally (no HTTP request) — pass the EXACT raw
request body string, the `svix-*` headers, and your signing secret:

```python
result = senddart.Webhooks.verify(raw_body, request.headers, signing_secret)
if not result["valid"]:
    abort(401)   # result["reason"] says why, e.g. 'no_match'
```

### Pagination

`list()` methods accept optional cursor pagination — `{"limit", "after", "before"}`.
`limit` is an integer 1–100 (default 20); `after` and `before` are item ids and
cannot be combined. Responses are `{"object": "list", "has_more": bool, "data": [...]}` —
there is no `total` and no `next_cursor`, so page forward with the last
`data[-1]["id"]`:

```python
page = senddart.Campaigns.list({"limit": 25})
while page["has_more"]:
    page = senddart.Campaigns.list({"limit": 25, "after": page["data"][-1]["id"]})
```

Or let `senddart.auto_paginate` do it: a generator that yields every item and
fetches the next page (`limit=100` unless you set one) only as you iterate.
Filters pass through; for lists that also take an id, wrap the call:

```python
for campaign in senddart.auto_paginate(senddart.Campaigns.list):
    print(campaign["id"])

for contact in senddart.auto_paginate(senddart.Contacts.list, {"domain": "yourdomain.com"}):
    ...

failed = senddart.auto_paginate(lambda p: senddart.Automations.runs(automation_id, p), {"status": "failed"})
```

It pages forward only (`before` raises `ValueError`); start part-way with your
own `after`. The cursor is the last row's `id`, or its `email_id` on
`Polls.list`; a page that says `has_more` but offers neither raises
`SendDartError` (`name` `pagination_error`) rather than end early and pass for
a complete list.

Called with **no** pagination params, most list endpoints return the whole
collection up to a 1,000-item ceiling (`Campaigns`, `Contacts`, `Segments`,
`ContactProperties`, `Domains`, `ApiKeys`, `Topics`, `Polls`, and the nested
contact/segment/topic lists) — past that the response is truncated and
`has_more` is `True`, so keep paging rather than trusting one call to be
complete. `Audiences`, `Automations`, `Automations.runs`, `Templates`,
`Webhooks` and `Events` cap at 20 instead — pass `limit` explicitly when it
matters.
An unknown cursor is not an error: it returns an empty page with
`has_more: False`.

### Idempotency

Pass an idempotency key to safely retry a send — replaying the same key returns
the original response instead of sending twice:

```python
senddart.Emails.send(params, options={"idempotency_key": "order-123"})
senddart.Batch.send(payloads, options={"idempotency_key": "orders-2026-08-08"})
```

- The key must be **1 to 255 characters** — measured after the server trims it,
  so 255, not 256 (`senddart.IDEMPOTENCY_KEY_MAX_LENGTH`). The SDK sends the
  key verbatim and lets the **server** be the authority: an out-of-range key
  comes back as a `SendDartError` with `name == "invalid_idempotency_key"`
  (400).
- **`Emails.send`, `Batch.send`, received-email reply/forward, `Campaigns.create`,
  `Campaigns.create_followup`, `Campaigns.test`, `Campaigns.send`,
  `Campaigns.continue_sending`, `Events.send`, and inbox thread reply/forward
  and draft send honour it.** Every other endpoint —
  including `Events.create` — accepts and forwards the header but the API ignores
  it, so a retry there creates a second resource. De-duplicate on your side
  instead.
- With a key, these calls are also retried automatically after a generic 503;
  without one they are not.
- Reusing a key with a *different* body raises `invalid_idempotent_request`
  (409); reusing it while the first request is still running raises
  `concurrent_idempotent_requests` (409).

## Documentation

Full docs: <https://www.senddart.com/docs>

## License

MIT

## Recovery and tracking contracts

Use a stable, unique operation key for each intended send, batch, reply, or
forward. Keep the same key and payload when recovering that operation. The
calls listed under **Idempotency** are the supported idempotent endpoints;
`Events.send` is one of them, `Events.create` is not. Existing calls without
options still work.

```python
senddart.Emails.Receiving.reply(email_id, reply, {"idempotency_key": "reply-operation-1"})
senddart.Emails.Receiving.forward(email_id, forward, {"idempotency_key": "forward-operation-1"})
health = senddart.Domains.tracking_health(domain_id)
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

Tracking health returns `custom_host`, `status` (`ready`, `unavailable`, or
`none` — no tracking subdomain, so mail is sent untracked; older servers
answered `shared`), and `checked_at`. Tracking runs only through a verified
tracking subdomain: a domain's `tracking_active` is `True` only when open/click
tracking is on and that subdomain is verified. Configure custom tracking through the domain
API and check health before relying on it. A healthy endpoint cannot guarantee
an open event: recipients may block images, and coupon redemption alone is not
proof that the tracking pixel loaded. SDKs preserve supplied HTML/text and do
not infer opens or rewrite editor spacing.

Campaign cancellation also stops pending follow-ups for an already-sent
campaign while retaining its sent history. Permanent received-email deletion
acknowledges a durable cleanup request; attachment/object cleanup can finish
asynchronously. Retrying that deletion is safe; it cannot be undone after the
purge request is accepted.
