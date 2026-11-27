# senddart

Official Ruby SDK for the [SendDart](https://www.senddart.com) email API — send transactional and marketing email from your own verified domain.

Zero runtime dependencies: the gem uses only Ruby's standard library (`Net::HTTP`, `JSON`, `OpenSSL`).

## Install

```bash
gem install senddart
```

Or in your Gemfile:

```ruby
gem "senddart"
```

## Setup

```ruby
require "senddart"

SendDart.api_key = "mb_xxxxxxxxx"

# or
SendDart.configure do |config|
  config.api_key = ENV["SENDDART_API_KEY"]
  # config.base_url = "https://www.senddart.com/api" # override your API host
  # config.timeout = 30      # seconds per request (connect and read); 0 = no timeout, nil = this default
  # config.max_retries = 2   # automatic retries of a rate-limit 429 or a 503; 0 disables
end
```

### Timeouts

`SendDart.timeout` (default 30 seconds) bounds the connect and the read of every request. `0` switches the timeout off entirely; `nil` restores the default.

A few requests keep the server busy for longer than 30 seconds, so they read with a **floor** — the larger of your timeout and the value below — instead of being abandoned half way (and then repeated by your code while the first one is still running):

| Request | Floor |
|---|---|
| `Batch.send` / `Emails.batch` | 120 s |
| `Contacts.batch` | 120 s |
| `Contacts.import`, `Contacts.preview_import` | 300 s |
| `Audiences.import_sheet` | 120 s |
| `Automations.create_with_ai` | 120 s |
| `Segments.move` | 300 s |

A timeout longer than the floor wins, and a timeout of `0` stays off. A request that times out is **never** re-sent by the SDK — neither by its own retry policy nor by `Net::HTTP`, whose built-in transparent retry of GET/PUT/DELETE is switched off.

## Usage

```ruby
sent = SendDart::Emails.send({
  from: "Acme <hello@yourdomain.com>",
  to: ["delivered@test.senddart.com"], # the mailbox simulator (see below)
  subject: "Hello from SendDart",
  html: "<p>Your first email 🎉</p>"
})
puts sent["id"]
```

`delivered@test.senddart.com` is SendDart's mailbox simulator: the send is accepted, produces a real email object and a delivery event, and never reaches a provider. `bounced@`, `complained@` and `suppressed@test.senddart.com` exercise the other outcomes, and `delivered@` / `bounced@` / `complained@` accept a `+label` suffix (`delivered+signup@test.senddart.com`). Do **not** point a send at `example.com`, `example.net`, `example.org`, or an address under `.test`, `.invalid`, `.localhost` or `.example`: those are reserved for documentation, so every recipient is suppressed and the call comes back 422 `validation_error` ("All `to` recipients are suppressed") having sent nothing. They are fine as *contact* records — only the send path rejects them.

Params are plain hashes with snake_case keys, passed through as JSON. Successful calls return the parsed response (a Hash, or a raw String for binary downloads). Any non-2xx response raises `SendDart::Error`:

```ruby
begin
  SendDart::Emails.send(params)
rescue SendDart::Error => e
  puts e.status_code # => 422
  puts e.name        # => "validation_error"
  puts e.message     # => human-readable explanation
end
```

A request that gets **no response at all** — a timeout, a DNS failure, a refused or reset connection, a TLS failure — raises `SendDart::NetworkError`. It is a subclass of `SendDart::Error`, so the `rescue` above catches it too:

```ruby
begin
  SendDart::Emails.send(params, { idempotency_key: "order-123" })
rescue SendDart::NetworkError => e
  e.name        # => "network_error"
  e.status_code # => 0 — there was no response
  e.cause       # => #<Net::ReadTimeout ...> — the original exception
rescue SendDart::Error => e
  # an API error (4xx / 5xx)
end
```

A network error is never retried automatically: the server may have received and applied the request before the connection failed. To retry a send yourself, repeat it with the **same** `idempotency_key` so it cannot go out twice. (Before 1.2.0 these failures surfaced as the raw `Net::ReadTimeout`, `SocketError`, `Errno::ECONNRESET`, … — code that rescued those classes should rescue `SendDart::NetworkError`; the original is on `e.cause`.)

Two more errors are raised locally, with `status_code` 0 because nothing was sent: `validation_error` when an id is empty, `"."` or `".."` (it could not be put in the URL without landing on a different endpoint), and `pagination_error` from `SendDart.paginate` (see [Pagination](#pagination)).

Branch on `e.name`, never on `e.message` — messages are sanitized server-side and may change. The same `name` can arrive with different HTTP statuses depending on the endpoint, so read `e.status_code` rather than assuming one. Common names: `missing_api_key` (401), `restricted_api_key` (401, the key lacks the scope — e.g. a sending-only key calling `ApiKeys.create`), `invalid_api_key` (403), `validation_error` (422), `not_found` (404), `plan_limit_reached` (402), `daily_quota_exceeded` / `monthly_quota_exceeded` / `rate_limit_exceeded` (429).

Some errors carry more than that envelope. The extras are readers on the error and are `nil` on an ordinary one:

```ruby
rescue SendDart::Error => e
  # WHICH quota ran out, and what would clear it.
  if (cap = e.limit)
    cap["kind"]                    # => "emails_daily"
    cap["used"], cap["limit"]      # => 100, 100
    cap["period"]                  # => "24h"
    cap.dig("next_plan", "name")   # => "Pro"
  end

  # Reputation gates: whether waiting helps, until when, why, and what lifts it.
  if (rep = e.reputation)
    rep["retryable"], rep["scope"], rep["retry_at"]
    rep["reason"], rep["cause"]          # => "complaint_throttle", "complaints"
    rep["limit_window"], rep["requested"] # => "hourly", 1
    rep["stage"], rep["max_stage"], rep["next_stage"] # next_stage: SendDart::Reputation.get shape, or nil
    rep["lifted_by"], rep["lifts_when"]  # => "recovery", "The limit lifts on its own once…"
  end

  # A batch that failed part way through — do NOT resend these.
  if (sent = e.sent)
    puts "#{e.sent_count} already went out: #{sent.map { |s| s['id'] }.join(', ')}"
  end
end
```

`e.body` is the whole parsed error body, so a field newer than this SDK version is still reachable. `e.waiting` / `e.oldest` carry the extras of a 409 `waiting_enrollments` (see Automations), and `e.response` / `e.headers` / `e.rate_limit` the failed response's headers (see [Response headers](#response-headers)).

Every request carries a `User-Agent` automatically — the API rejects requests without one with a 403 `validation_error`.

## Domain-first model

SendDart is **domain-first**: each sending domain has its own pool of contacts. The same email address on two domains is two records with separate consent, so unsubscribes on one product never leak into another.

That means `domain` (the sending domain, e.g. `"yourdomain.com"` — one of your verified domains) is **required** on:

- `Contacts.create` / `Contacts.list` (the flat `/contacts` API — pass `audience_id:` to use the nested audience routes instead)
- `Segments.create` / `Segments.list`
- `Topics.create` / `Topics.list`
- `Campaigns.create` (picks the contact pool the campaign targets; `from` may be a different verified domain)
- `Automations.create` and `Events.send` (only automations belonging to that domain are triggered)

## Emails

```ruby
SendDart::Emails.send({ from: from, to: to, subject: subject, html: html })
SendDart::Emails.list({ limit: 20, after: cursor })   # cursor pagination
SendDart::Emails.list({ status: "bounced", search: "acme.com" }) # filters
SendDart::Emails.list({ folder: "scheduled" }) # one of outbox | sent | scheduled | failed — any other value is rejected (422)
SendDart::Emails.list({ engagement: "opened" })     # delivered | opened | clicked | replied | bounced | complained
SendDart::Emails.list({ campaign_scope: "direct" }) # one-off sends only, no campaign mail
# Created between two ISO 8601 instants (after < before; a malformed value is a 422).
# `created_*`, because `after` / `before` are the pagination cursors.
SendDart::Emails.list({ created_after: "2026-01-01T00:00:00Z", created_before: "2026-01-31T00:00:00Z" })
SendDart::Emails.list({ statuses: %w[bounced failed], api_key_id: "41", query: "acme" }) # several statuses; the sending key
SendDart::Emails.sources                              # per-campaign/automation send metrics
SendDart::Emails.metrics({ start_date: "2026-11-01", end_date: "2026-11-21", dimensions: %w[period domain] })
SendDart::Emails.share(email_id)                      # public read-only link, valid 48 h
SendDart::Emails.get(email_id)
SendDart::Emails.list_attachments(email_id)
SendDart::Emails.get_attachment(email_id, attachment_id)
SendDart::Emails.update(email_id, { scheduled_at: "2026-08-01T09:00:00Z" }) # reschedule
SendDart::Emails.cancel(email_id)

# Batch send — up to 100 emails in one request.
# Batch items reject `attachments` and `scheduled_at` (422) — send those individually.
batch = SendDart::Batch.send([
  { from: from, to: ["delivered+a@test.senddart.com"], subject: "Hi A", html: "<p>A</p>" },
  { from: from, to: ["delivered+b@test.senddart.com"], subject: "Hi B", html: "<p>B</p>" }
])
# Up to 40 emails are sent inline (HTTP 200): no "queued" key, every id already handed over.
# 41-100 are QUEUED (HTTP 202): "queued" => true plus "queued_count", and nothing has been
# transmitted yet — the worker sends them on its next tick. Both are successes, so check:
batch["queued"] == true ? "queued #{batch['queued_count']}" : "sent #{batch['data'].size}"
# An inline batch can leave out emails that cannot be mailed at all and still answer 200:
# batch["errors"] => [{ "index" => 1, "name" => "...", "message" => "..." }] (absent when none).
# A batch that fails part way raises SendDart::Error with e.sent, e.sent_count,
# e.failed_index (the email that stopped it) and e.errors.

# Attachments: hosted URL (path) or inline base64 (content)
SendDart::Emails.send({
  from: from, to: to, subject: "Your invoice", html: "<p>Attached.</p>",
  attachments: [
    { filename: "invoice.pdf", path: "https://yourdomain.com/invoices/invoice.pdf" },
    { filename: "report.csv", content: base64_content, content_type: "text/csv" }
  ]
})
```

### Inbound email

```ruby
SendDart::Emails::Receiving.list
SendDart::Emails::Receiving.list({ query: "invoice", created_after: "2026-11-01T00:00:00Z" })
SendDart::Emails::Receiving.list_addresses # per-address inbound stats
SendDart::Emails::Receiving.get(id)
SendDart::Emails::Receiving.update(id, { read: true }) # mark read / unread; returns the email with "read" and "read_at"
SendDart::Emails::Receiving.list_attachments(id)
SendDart::Emails::Receiving.get_attachment(id, attachment_id) # => raw bytes (String)
SendDart::Emails::Receiving.get_raw(id)                           # => original RFC822 message
SendDart::Emails::Receiving.forward(id, { from: "you@yourdomain.com", to: "team@you.com" }) # full-access key; may carry "skipped_attachments"
SendDart::Emails::Receiving.reply(id, { from: "you@yourdomain.com", html: "<p>Thanks!</p>" })   # full-access key
SendDart::Emails::Receiving.delete(id)
```

## Domains

```ruby
SendDart::Domains.create({ name: "yourdomain.com" })
SendDart::Domains.get(id)
SendDart::Domains.list
SendDart::Domains.update(id, { click_tracking: true })
SendDart::Domains.verify(id)
SendDart::Domains.mx_check("yourdomain.com") # inspect live MX before enabling receiving
SendDart::Domains.records_csv(id)            # => CSV text (String)
SendDart::Domains.get(id)["tracking_active"] # true only when open/click tracking is on AND the tracking subdomain is verified
SendDart::Domains.delete(id)

# Claim a domain verified in another account
SendDart::Domains.claim({ name: "yourdomain.com" })
SendDart::Domains.get_claim(id)
SendDart::Domains.verify_claim(id)
```

**Deprecated:** `detect_dns`, `apply_cloudflare_dns`, `apply_godaddy_dns` and `apply_namecheap_dns`. Automatic DNS setup was retired on 2026-10-15 and the API now answers `410 dns_setup_disabled` to all four. They still send their request (so existing code keeps running and gets that 410 as a `SendDart::Error`), print a `[DEPRECATION]` warning on `$stderr` (silenced by `ruby -W0`), and will be removed in 2.0. Add the records from `Domains.get` / `Domains.records_csv` at your DNS provider instead.

## Contacts (domain-first)

```ruby
SendDart::Contacts.create({ domain: "yourdomain.com", email: "user@example.com", first_name: "Ada" })
SendDart::Contacts.list({ domain: "yourdomain.com" })
SendDart::Contacts.get({ id: contact_id })                                # by id (exact) …
SendDart::Contacts.get({ id: "user@example.com", domain: "yourdomain.com" }) # … or email + domain
SendDart::Contacts.update({ id: contact_id, unsubscribed: true })
SendDart::Contacts.delete({ id: contact_id })

# Nested audience variants
SendDart::Contacts.create({ audience_id: aud_id, email: "user@example.com" })
SendDart::Contacts.list({ audience_id: aud_id, segment_id: seg_id })

# Bulk import
SendDart::Contacts.batch({ audience_id: aud_id, contacts: [{ email: "a@b.com" }], on_conflict: "skip" })
# Domain-first: import straight into a domain's pool, no audience id needed.
SendDart::Contacts.batch({ domain: "yourdomain.com", contacts: [{ email: "a@b.com" }] })
SendDart::Contacts.import({ audience_id: aud_id, csv: "email,company\na@b.com,Acme" })

# CSV too big to inline (5 MB / 10,000 rows)? Upload it directly, then import by key.
slot = SendDart::Contacts.create_import_upload({ audience_id: aud_id, filename: "list.csv", size: bytes })
# PUT the file to slot["upload_url"], then optionally dry-run it (nothing is written) …
preview = SendDart::Contacts.preview_import({ audience_id: aud_id, storage_key: slot["storage_key"] })
preview["valid_rows"]; preview["new_contacts"]; preview["warnings"]; preview["sample"] # up to 20 parsed rows
# … and import it:
SendDart::Contacts.import({ audience_id: aud_id, storage_key: slot["storage_key"] })
# Map columns yourself (one column must be email): preview and import both take `mapping`;
# the preview answers "header_row", "header_is_data" and the "mapping" it used.
mapping = { "E-mail" => "email", "Given name" => "first_name", "Notes" => "ignore", "Company" => "company" }
SendDart::Contacts.preview_import({ audience_id: aud_id, storage_key: slot["storage_key"], mapping: mapping })
result = SendDart::Contacts.import({ audience_id: aud_id, storage_key: slot["storage_key"], mapping: mapping })
result["bad_rows"]       # => [{ "row" => 7, "reason" => "..." }] — the first skipped rows (line numbers)
result["duplicate_rows"] # rows that repeated an email from an earlier row

# Segments & topics per contact
SendDart::Contacts.add_to_segment(contact_id, segment_id)
SendDart::Contacts.remove_from_segment(contact_id, segment_id)
SendDart::Contacts.list_segments(contact_id)
SendDart::Contacts.get_topics(contact_id)
SendDart::Contacts.update_topics(contact_id, { topics: [{ id: topic_id, subscription: "opt_in" }] })
# Addressing the contact by EMAIL? Say which domain's contact you mean:
SendDart::Contacts.add_to_segment("ada@example.com", segment_id, { domain: "yourdomain.com" })
SendDart::Contacts.get_topics("ada@example.com", { domain: "yourdomain.com" })
SendDart::Contacts.update_topics("ada@example.com", { domain: "yourdomain.com", topics: [{ id: topic_id, subscription: "opt_out" }] })

# Custom contact properties ({{merge_tags}})
SendDart::ContactProperties.create({ key: "plan", type: "string", fallback_value: "free" })
```

## Audiences

```ruby
SendDart::Audiences.create({ name: "Newsletter" })
SendDart::Audiences.get(id)
SendDart::Audiences.list
SendDart::Audiences.update(id, { name: "Weekly newsletter" })
SendDart::Audiences.delete(id)

# Import from a link-shared Google Sheet
SendDart::Audiences.import_sheet(id, { url: sheet_url, segment_name: "June leads" })
```

## Segments & Topics (domain-first)

```ruby
SendDart::Segments.create({ domain: "yourdomain.com", name: "VIP", filter: { status: "subscribed" } })
SendDart::Segments.list({ domain: "yourdomain.com" })
SendDart::Segments.get(id)
SendDart::Segments.contacts(id) # preview who matches
SendDart::Segments.update(id, { name: "VIP customers" })
SendDart::Segments.delete(id)

# Move contacts to another segment: one (contact_id:) or all (all: true).
check = SendDart::Segments.move(id, { destination_id: other_id, all: true, preview: true }) # counts only
SendDart::Segments.move(id, { destination_id: other_id, all: true, expected_count: check["count"] }) # 409 if it changed

SendDart::Topics.create({ domain: "yourdomain.com", name: "Product updates", default_subscription: "opt_in" })
SendDart::Topics.list({ domain: "yourdomain.com" })
SendDart::Topics.update(id, { description: "New features" })
SendDart::Topics.delete(id)
```

## Campaigns (domain-first)

```ruby
campaign = SendDart::Campaigns.create({
  domain: "yourdomain.com", # REQUIRED — the contact pool this campaign targets
  from: "Acme <hello@yourdomain.com>",
  subject: "Big news",
  html: "<p>Hello {{first_name}}</p>",
  segment_id: seg_id # optional — subset instead of everyone
}, { idempotency_key: "spring-launch-1" }) # optional: a retried create with the same key cannot create or send a second campaign

SendDart::Campaigns.send(campaign["id"])                                    # send now
SendDart::Campaigns.send(campaign["id"], { scheduled_at: "2026-08-01T09:00:00Z" }) # or schedule
# A manual batch: only the next 500 recipients not mailed yet (1-100000; repeat for the next batch).
# The answer carries "id" plus, when the API reports them, "status" ("queued" | "scheduled"),
# "scheduled_at", "recipients" and, for a batch, "batch_id" / "selected_count".
SendDart::Campaigns.send(campaign["id"], { recipient_limit: 500 },
                        { idempotency_key: "spring-launch-batch-3" }) # optional: a retry cannot send the next batch
SendDart::Campaigns.cancel(campaign["id"])
SendDart::Campaigns.stats(campaign["id"])
SendDart::Campaigns.engagement(campaign["id"]) # who opened / clicked / replied
SendDart::Campaigns.recipients(campaign["id"], { type: "clicked", limit: 50 }) # page with after: <last id>
SendDart::Campaigns.clicked_links(campaign["id"], { limit: 10 })               # most-clicked first
SendDart::Campaigns.ab(campaign["id"]) # A/B winner evaluation
SendDart::Campaigns.get(campaign["id"])
SendDart::Campaigns.list({ limit: 25 })
SendDart::Campaigns.update(campaign["id"], { subject: "Bigger news" }) # draft only
SendDart::Campaigns.update(campaign["id"], { name: "Spring launch" })  # a name-only rename works in any status
SendDart::Campaigns.delete(campaign["id"])

# Check it in a real inbox first: 1-5 addresses, subject prefixed "[Test] ", status unchanged.
SendDart::Campaigns.test(campaign["id"], { to: ["you@yourdomain.com"] }, { idempotency_key: "test-1" })

SendDart::Campaigns.duplicate(campaign["id"])        # new draft copy => { "object" => "campaign", "id", "name" }
SendDart::Campaigns.save_as_template(campaign["id"]) # new draft template => { "object" => "template", "id", "name" }
SendDart::Campaigns.continue_sending(campaign["id"], { idempotency_key: "spring-launch-continue-1" }) # resume a `paused` campaign => { "status" => "queued", "remaining" }
SendDart::Campaigns.batches(campaign["id"])          # batch history (not a paginated list)

# Clean bounced recipients out of the audience.
bounced = SendDart::Campaigns.bounced_contacts(campaign["id"]) # { "count", "sample", "version" }
SendDart::Campaigns.remove_bounced_contacts(campaign["id"], { version: bounced["version"] }) # 409 if the list changed

# Follow-ups on a sending/sent campaign (at most 5 active).
fu = SendDart::Campaigns.create_followup(campaign["id"], {
  condition: "opened",        # delivered | opened | clicked | replied
  delay_days: 2, delay_hours: 0,
  html: "<p>Did you see this?</p>",
  subject: ""                 # empty or omitted = reuse the campaign subject
}, { idempotency_key: "spring-launch-followup-1" }) # optional, as on Campaigns.create
SendDart::Campaigns.get_followup(campaign["id"], fu["id"])["delivery_counts"]
# update_followup takes the FULL create params again, plus resend_previously_sent:
SendDart::Campaigns.update_followup(campaign["id"], fu["id"], {
  condition: "opened", delay_days: 3, delay_hours: 0, html: "<p>Last call</p>", resend_previously_sent: false
})
SendDart::Campaigns.delete_followup(campaign["id"], fu["id"]) # cancels it => { "canceled" => true }
```

`Campaigns.get(id)["followups"]` lists every follow-up with its `"mode"`. The ones added with `create_followup` are `"manual"` or `"auto"` and are the only ones `get_followup`, `update_followup` and `delete_followup` can address. A follow-up created **inline** — through the `followups:` param of `Campaigns.create` / `Campaigns.update` — has mode `"legacy"` and answers 404 `not_found` in those three methods; replace inline follow-ups with `Campaigns.update(id, { followups: [...] })` instead.

## Templates

```ruby
tmpl = SendDart::Templates.create({ name: "Welcome", subject: "Welcome!", html: "<p>Hi {{first_name}}</p>" })
SendDart::Templates.publish(tmpl["id"])
SendDart::Templates.duplicate(tmpl["id"], { name: "Welcome v2" })
SendDart::Templates.get(tmpl["id"])          # carries "folder_id" and "created_by"
SendDart::Templates.list({ folder_id: "root" }) # or a folder id
SendDart::Templates.list({ search: "welcome", status: "published" }) # name/alias/subject; "draft" | "published"
SendDart::Templates.list
SendDart::Templates.update(tmpl["id"], { subject: "Welcome aboard!" })
SendDart::Templates.delete(tmpl["id"])

# Send with a template
SendDart::Emails.send({ from: from, to: to, template_id: tmpl["id"], variables: { first_name: "Ada" } })
```

## Automations & Events (domain-first)

```ruby
automation = SendDart::Automations.create({
  name: "Welcome series",
  domain: "yourdomain.com", # REQUIRED
  trigger: "contact.created"
})

SendDart::Automations.add_step(automation["id"], { type: "send_email", config: { template_id: tmpl_id } })
# `type` is REQUIRED on update_step: PATCH re-validates the whole step and
# `config` REPLACES the stored config wholesale (there is no merge), so resend
# every key you want to keep. A step's graph `key` is create-only — settable on
# add_step, ignored here — so delete and re-add a step to re-key it.
SendDart::Automations.update_step(automation["id"], step_id, { type: "send_email", config: { template_id: tmpl_id, subject: "New subject" } })
SendDart::Automations.update(automation["id"], { status: "enabled" })
SendDart::Automations.duplicate(automation["id"]) # a full copy, starting `disabled`

# Or describe the flow and let the server build the steps (automation must be stopped)
SendDart::Automations.create_with_ai(automation["id"], { prompt: "Wait 2 days, then send the onboarding email" })

# Fire a custom event — only yourdomain.com's automations are triggered
SendDart::Events.send({
  event: "signup.completed",
  domain: "yourdomain.com", # REQUIRED
  email: "user@example.com",
  payload: { plan: "pro" }
}, { idempotency_key: "signup-user-2026-11" }) # optional: a retry cannot record (and enroll) it twice
# => { "object" => "event", "id", "event", "contact_id", "enrolled", "run_limit_reached" }
# The event is always recorded. "run_limit_reached" => true means the plan's automation-run
# limit kept the contact out of a NEW enrolment (this used to be a 429).

# Event definitions — schema types are "string", "number", "boolean" or "date".
# Event names cannot start with the reserved "senddart:" prefix.
SendDart::Events.create({ name: "signup.completed", schema: { plan: "string" } })
SendDart::Events.list
SendDart::Events.get("signup.completed") # by id or by name
SendDart::Events.update(event_id, { schema: { plan: "string", seats: "number" } }) # name is immutable
SendDart::Events.delete(event_id)

# Inspect execution
runs = SendDart::Automations.runs(automation["id"], { limit: 25, status: %w[running failed],
                                                      created_after: "2026-11-01T00:00:00Z" })
SendDart::Automations.get_run(automation["id"], runs["data"].first["id"])
SendDart::Automations.cancel_run(automation["id"], runs["data"].first["id"])
SendDart::Automations.delete_step(automation["id"], step_id)
SendDart::Automations.stop(automation["id"])
SendDart::Automations.delete(automation["id"])
```

`Automations.list` rows also carry `"runs"` (the automation's run count), and `"status"` may read `"draining"` while an automation being switched off finishes its in-flight runs.

Re-enabling an automation whose contacts have been waiting more than an hour answers **409 `waiting_enrollments`** (never retried automatically). The error says how many are waiting and since when; repeat the call with `on_waiting:` to choose what happens to them:

```ruby
begin
  SendDart::Automations.update(id, { status: "enabled" })
rescue SendDart::Error => e
  raise unless e.name == "waiting_enrollments"

  puts "#{e.waiting} contacts waiting since #{e.oldest}" # oldest may be nil
  # "resume" runs their next step now; "skip_waiting" skips them and enables for new contacts only.
  SendDart::Automations.update(id, { status: "enabled", on_waiting: "resume" })
end
```

Enabling a scheduled (`"senddart:schedule"`) automation whose contact pool is bigger than the automation runs your plan has left answers **409 `insufficient_automation_runs`** (never retried): `e.body["contacts"]` and `e.body["runs_left"]` give the numbers. Upgrade, or repeat the call with `allow_partial: true` to enable it anyway — contacts past the limit are skipped when it fires:

```ruby
SendDart::Automations.update(id, { status: "enabled", allow_partial: true })
```

## Webhooks

```ruby
hook = SendDart::Webhooks.create({
  endpoint: "https://yourapp.com/hooks/senddart",
  events: ["email.delivered", "email.bounced", "email.unsubscribed"]
})
hook["signing_secret"] # shown ONCE — store it

SendDart::Webhooks.list
SendDart::Webhooks.update(hook["id"], { status: "disabled" })
SendDart::Webhooks.rotate(hook["id"]) # new secret returned once
SendDart::Webhooks.test(hook["id"])
SendDart::Webhooks.delete(hook["id"])

# What the endpoint was sent, and redelivery
events = SendDart::Webhooks.list_events(hook["id"], { status: "failed", type: "email.bounced" })
event_id = events["data"].first["id"]
SendDart::Webhooks.get_event(hook["id"], event_id)            # "payload" = the body posted: { "type", "created_at", "data" }
SendDart::Webhooks.list_event_attempts(hook["id"], event_id)
SendDart::Webhooks.replay_event(hook["id"], event_id)         # one attempt, now
```

Endpoints must be `https://` and must not resolve to a private address. Valid event names are `email.sent`, `email.delivered`, `email.delivery_delayed`, `email.bounced`, `email.complained`, `email.opened`, `email.clicked`, `email.failed`, `email.scheduled`, `email.suppressed`, `email.received`, `email.replied`, `email.unsubscribed`, `contact.created`, `contact.updated`, `contact.deleted`, `contact.topics.updated`, `domain.created`, `domain.updated`, `domain.deleted`, `suppression.added`, `suppression.removed`, `topic.created`, `topic.updated`, `topic.deleted`, `inbox.created`, `inbox.updated`, `inbox.deleted`, `inbox.email.received`, `inbox.email.sent`, `inbox.thread.created`, `inbox.thread.assigned`, `inbox.thread.unassigned`, `inbox.thread.folder.updated`, `inbox.thread.labels.updated`, `inbox.draft.created`, `inbox.draft.updated`, `inbox.draft.deleted` and `inbox.draft.sent`. Anything else is a 422.

`Webhooks.test` returns `{ "ok" => true, "delivered" => true, "status" => 200, ... }` when your endpoint accepted the test. A **failed** delivery raises `SendDart::Error` named `webhook_delivery_failed` (HTTP 422) — `Webhooks.replay_event` does the same — with the attempt's fields on `e.body`: `"delivered" => false`, `"status"` (your endpoint's HTTP status, when it responded) and `"error"` (e.g. `"lookup_failed"`). Testing a disabled endpoint is a 422 `validation_error`. (Before 1.2.0 a failed test came back as a 200 with `"ok" => false`.)

```ruby
begin
  SendDart::Webhooks.test(hook["id"])
rescue SendDart::Error => e
  raise unless e.name == "webhook_delivery_failed"
  warn "test delivery failed: #{e.body['status'] || e.body['error']}"
end
```

### Verifying deliveries

`verify` checks the Svix-style HMAC-SHA256 signature locally (no HTTP request). Pass the **exact raw request body** — re-serializing parsed JSON breaks the signature.

```ruby
result = SendDart::Webhooks.verify(
  request.raw_post,          # raw body string
  {
    "svix-id" => request.headers["svix-id"],
    "svix-timestamp" => request.headers["svix-timestamp"],
    "svix-signature" => request.headers["svix-signature"]
  },
  signing_secret             # the whsec_... secret from create/rotate
)

head :unauthorized unless result[:valid]
# result => { valid: true } or { valid: false, reason: "no_match" | "timestamp_out_of_tolerance" | ... }
```

Pass `tolerance: 0` to skip the timestamp freshness check (default 300 seconds).

## Inboxes

Shared inboxes: conversations (threads), their emails, labels, drafts and the AI agent settings. Path ids come first, in path order, then one params hash.

```ruby
inbox = SendDart::Inboxes.create({ email_address: "support@yourdomain.com", name: "Support" })
SendDart::Inboxes.list
SendDart::Inboxes.update(inbox["id"], { from_name: "Acme Support" })
inbox["domain_status"] # the domain's verification status, or nil
# Bring in mail sent to the address before the inbox existed (and anything missed); repeat while "more".
loop { break unless SendDart::Inboxes.import(inbox["id"])["more"] } # { "object" => "inbox_import", "inbox_id", "imported", "more" }

label = SendDart::Inboxes::Labels.create(inbox["id"], { name: "Billing", color: "amber" })
SendDart::Inboxes::Labels.list(inbox["id"])

threads = SendDart::Inboxes::Threads.list(inbox["id"], { folder: "inbox", unread: true })
SendDart::Inboxes::Threads.search(inbox["id"], { query: "refund", from: "ada@example.com" })
thread_id = threads["data"].first["id"]
SendDart::Inboxes::Threads.update(inbox["id"], thread_id, { read: true, assignee: "me@yourdomain.com" })
SendDart::Inboxes::Threads.add_labels(inbox["id"], thread_id, { labels: [label["id"]] })
SendDart::Inboxes::Threads.set_labels(inbox["id"], thread_id, { labels: [] }) # clear
emails = SendDart::Inboxes::Threads.list_emails(inbox["id"], thread_id, { limit: 100 }) # oldest first; while "has_more", pass after: the last email "id"
email_id = emails["data"].last["id"]
SendDart::Inboxes::Threads.reply(inbox["id"], thread_id, email_id, { html: "<p>Done!</p>" },
                                 { idempotency_key: "reply-1" })
SendDart::Inboxes::Threads.forward(inbox["id"], thread_id, email_id, { to: "billing@yourdomain.com" })

draft = SendDart::Inboxes::Drafts.create(inbox["id"], { mode: "reply", email_id: email_id, html: "<p>Hi</p>" })
SendDart::Inboxes::Drafts.update(inbox["id"], draft["id"], { subject: "Re: your order" })
SendDart::Inboxes::Drafts.send(inbox["id"], draft["id"])

SendDart::Inboxes::Agent.get(inbox["id"])
SendDart::Inboxes::Agent.update(inbox["id"], { instructions: "Be brief.", tone: { length: 30 } })
```

Replying, forwarding and sending a draft need a full-access key and honour `idempotency_key`. Their answer carries `"suppressed"` (recipients left out because they are on the suppression list; always present) and, when some of the original files could not be attached, `"skipped_attachments"` (their names). Inbox refusals carry a machine `"code"` in `e.body` (e.g. `"receiving_choice_required"`).

## Suppressions & usage

```ruby
SendDart::Suppressions.create({ email: "someone@example.com" })
SendDart::Suppressions.list({ origin: "bounce", search: "example.com" })
SendDart::Suppressions.get("someone@example.com") # by id or address
SendDart::Suppressions.delete("someone@example.com")
SendDart::Suppressions.batch_add({ emails: ["a@example.com", "b@example.com"] }) # => "data" + "skipped"
SendDart::Suppressions.batch_remove({ ids: ["12"], emails: ["b@example.com"] })

SendDart::Usage.get # meters and limits; a "limit" of nil means unlimited

# Sending capacity: what the account and each sending domain may send right now
# (status, warm-up stage, hourly/daily windows, why a limit applies, what lifts it)
cap = SendDart::Reputation.get
cap["account"]["hourly"]["remaining"] # nil = no limit
cap["domains"][0]["next_stage"]       # { "stage", "hourly_limit", "daily_limit", "requires", "progress" } or nil
```

## Account, API keys, Logs & Polls

```ruby
SendDart::Account.get # => { "id", "email", "plan" (effective), "stored_plan", "plan_expires_at",
                      #      "account_status", "timezone_name", "timezone_offset", "created_at" }

SendDart::ApiKeys.list # `token` is the 8-character display prefix, never the secret;
                       # rows also carry "total_uses" and "created_by" (email or nil)
key = SendDart::ApiKeys.create({ name: "Production", permission: "sending_access", domain_ids: [domain_id] })
key["token"] # the secret, shown once
SendDart::ApiKeys.update(key["id"], { name: "Production (EU)" })
SendDart::ApiKeys.delete(key["id"])

SendDart::Logs.list({ limit: 100, method: "POST", status: 429 })
SendDart::Logs.get(log_id)

SendDart::Polls.list
SendDart::Polls.get(email_id) # aggregated answer breakdown
```

`ApiKeys.create`, `ApiKeys.update` and `ApiKeys.delete` work with a
**full-access** key (or in the dashboard). A sending-only key is refused with
`401 restricted_api_key`, so a leaked sending key cannot mint itself a
full-access one. A domain restriction (`domain_id` / `domain_ids`) is only valid
on a `sending_access` key.

## Pagination

`list` methods accept cursor pagination — `{ limit:, after:, before: }` — appended as a query string:

```ruby
page = SendDart::Campaigns.list({ limit: 25, after: "cursor_abc" })
page["object"]   # => "list"
page["has_more"] # => true when more rows exist beyond this page
page["data"]     # => [...]
```

`limit` is an integer between 1 and 100 (default 20); `after` and `before` are item ids and cannot be combined. An unknown cursor returns an empty page, not an error. There is no `total` and no `next_cursor` — page forward with the last `data` entry's `id` as `after`.

To read every row without writing that loop, `SendDart.paginate` returns a lazy `Enumerator` over the items. It requests the next page only when it gets there, so `.first(n)` stops early:

```ruby
SendDart.paginate(SendDart::Campaigns.method(:list), { limit: 100 }).each do |campaign|
  puts campaign["id"]
end

# Lists that take an id first: pass a block that fetches one page.
emails = SendDart.paginate({ limit: 100 }) { |page| SendDart::Segments.contacts(segment_id, page) }
                 .map { |c| c["email"] }
```

It pages forward with `after` (an `after` you pass is the starting cursor) until `has_more` is `false`. `before` is rejected with an `ArgumentError`. Pass `limit` so each request reads a full page.

The cursor is the last row's `"id"`, or its `"email_id"` for rows that have no id of their own — so `SendDart.paginate(SendDart::Polls.method(:list))` walks polls too. If a page says `has_more` but gives nothing to continue from (no rows, or a last row with neither key), `paginate` raises a `SendDart::Error` named `pagination_error` instead of ending early with a partial list; a cursor that repeats simply ends the walk.

Defaults differ per endpoint. `GET /templates`, `/webhooks`, `/audiences`, `/automations`, `/events` and `/automations/:id/runs` cap an unpaginated call at 20 rows. `/domains`, `/api-keys`, `/topics`, `/campaigns`, `/contacts`, `/contact-properties`, `/segments` and `/polls` instead return the collection in one response when you pass neither `limit` nor a cursor — but still bounded, at 1,000 rows. That ceiling is not silent: `has_more` is `true` when it bites, so keep paging with `after` rather than treating the first response as the whole table. Always pass `limit` if you depend on page size.

## Idempotency

Pass an idempotency key to safely retry a send.

```ruby
SendDart::Emails.send(payload, { idempotency_key: "order-123" })
SendDart::Batch.send(payloads, { idempotency_key: "orders-2026-08-08" })
```

The key must be **1–255 characters**, measured after the server trims it — 255, not 256. `SendDart::Client::IDEMPOTENCY_KEY_MAX_LENGTH` carries that number. The SDK sends the key verbatim and lets the **server** be the authority: an out-of-range key comes back as `400 invalid_idempotency_key` (a `SendDart::Error` with `name == "invalid_idempotency_key"`).

Reusing a key replays the original response; reusing it with a *different* body is a 409 (`invalid_idempotent_request`), and a second request while the first is still in flight is a 409 (`concurrent_idempotent_requests`).

The header is honoured by the **sends**: `Emails.send`, `Batch.send` / `Emails.batch`, `Emails::Receiving.reply` / `.forward`, `Campaigns.test`, and the inbox sends `Inboxes::Threads.reply` / `.forward` and `Inboxes::Drafts.send`. It is also honoured by `Campaigns.create`, `Campaigns.create_followup`, `Campaigns.send`, `Campaigns.continue_sending` and `Events.send` (pass `{ idempotency_key: "..." }` as the last argument): a retry with the same key gets the first answer back instead of a second campaign, send, resume or event. With a key, all of these calls are also retried automatically after a generic 503; without one they are not. Do not rely on it anywhere else: `Events.create`, for one, accepts and forwards the key but the API ignores it there. De-duplicate on your side instead.

The option is spelled `idempotency_key`; the `idempotencyKey` spelling of the other SendDart SDKs is accepted too (symbol or string), so a mis-cased key is never dropped silently. The same goes for the other keys the SDK reads itself, such as `audience_id` / `audienceId`.

## Rate limits

Only the `/emails` **send** routes are rate-limited: **30 requests per minute per IP**. Reads (`GET /emails`, `GET /emails/:id`, the `receiving` subtree and attachment listings) are NOT subject to that cap, so paging a large list no longer risks a 429. Capped responses carry `RateLimit-Limit`, `RateLimit-Remaining` and `RateLimit-Reset` headers (on successes too) so you can throttle before being rejected. The SDK retries a rate-limit 429 or a 503 automatically — up to `SendDart.max_retries` times (default 2), honouring `Retry-After`.

Not every 429 is a rate limit. Only `rate_limit_exceeded` is retried, plus `reputation_limit_exceeded` when the response marks it `"retryable" => true`. The quota and cap errors that share the status — `daily_quota_exceeded`, `monthly_quota_exceeded`, `contact_limit_reached`, `automation_quota_exceeded`, `ai_credits_exceeded`, `max_active_keys` — are raised at once: waiting a second and asking again cannot clear them. And when `Retry-After` is longer than 30 seconds the SDK does not sleep and does not retry early; it raises the error straight away with the wait on it:

```ruby
rescue SendDart::Error => e
  e.retry_after # => 120.0 — seconds the server asked for (nil when it sent no Retry-After)
```

## Response headers

Methods keep returning the parsed body. The status and headers of the most recent response are on `SendDart.last_response`, a `SendDart::Response`. It is kept **per thread** (and per fiber), so concurrent threads never read each other's; read it right after the call you care about. A raised `SendDart::Error` carries its own copy as `e.response`.

```ruby
SendDart::Emails.send(params)
res = SendDart.last_response
res.status_code               # => 200
res["RateLimit-Remaining"]    # => "29" (case-insensitive)
res.headers                   # => { "ratelimit-remaining" => "29", ... } (lower-cased keys)

rl = res.rate_limit           # SendDart::RateLimit; each field nil when the header is absent
rl.limit; rl.remaining        # => 30, 29   RateLimit-Limit / RateLimit-Remaining
rl.reset                      # => 41       RateLimit-Reset (seconds until the window resets)
rl.retry_after                # => nil      Retry-After in seconds (an HTTP-date is converted)

begin
  SendDart::Emails.send(params)
rescue SendDart::Error => e
  sleep(e.retry_after || 1) if e.name == "rate_limit_exceeded" # after the built-in retries ran out
end
```

`last_response` and `e.response` describe the final attempt when the SDK retried. A call that gets no response at all (`missing_api_key`, or a network error) leaves `last_response` `nil`, and a `missing_api_key` error has `e.response == nil`.

## Documentation

Full docs: <https://www.senddart.com/docs>

## License

MIT

## Recovery and tracking contracts

Use a stable, unique operation key for each intended send, batch, reply,
forward, campaign test send, inbox reply/forward/draft send, campaign /
follow-up create, campaign send or continue, or event send. Keep the same key
and payload when recovering that operation. These are the supported idempotent
endpoints; `Events.create` does not implement this header. Existing calls
without options still work.

```ruby
SendDart::Emails::Receiving.reply(id, reply, idempotency_key: "reply-operation-1")
SendDart::Emails::Receiving.forward(id, forward, idempotency_key: "forward-operation-1")
health = SendDart::Domains.tracking_health(domain_id)
```

Automatic retries consider only 429/503. They stop on an original email `id`,
positive `sent_count`, nonempty `sent` or `reserved`, or `batch_incomplete`.
An ordinary rate limit (`rate_limit_exceeded`, or a `reputation_limit_exceeded`
marked retryable) can retry; a quota 429 never does. A generic 503 can retry a
read or a send with the same supported key. Other writes retry only documented
pre-processing rejections (`service_unavailable`, `sending_service_unavailable`,
`sending_configuration_unavailable`, `contacts_busy`, `contacts_timeout`).
A `Retry-After` above 30 seconds is not waited out: the error is raised with
the wait on `retry_after`. No network/body-read failure (`SendDart::NetworkError`),
409, 422, or other 5xx is retried automatically.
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
tracking subdomain: a domain's `tracking_active` is `true` only when open/click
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
