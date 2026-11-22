# SendDart SDKs

## 1.1.1 (2026-11-22)

Fix release. All packages (npm, Python, Ruby, Go, Rust, Java, .NET, PHP, CLI)
move in lock-step; no method was added, removed or re-signed.

### Fixed
- Automatic retries for inbox sends: `POST /inboxes/:id/threads/:thread_id/emails/:email_id/reply`,
  `…/forward` and `POST /inboxes/:id/drafts/:draft_id/send` made with an
  Idempotency-Key are now retried on a generic 503, exactly like keyed
  `POST /emails` calls, in the npm, Python, Ruby, PHP, Java and .NET SDKs (and
  the CLI, through the npm SDK). Before, one temporary 503 failed the call.
  The same statuses and stop rules apply as for `/emails`: only 429 and 503
  are candidates, a response that names an email or reports progress is never
  retried, and network errors, timeouts, 409, 422 and other 5xx are never
  retried. Without a key (or with a blank one) a generic 503 on these calls is
  still not retried.
- Rust: an inbox send path with an empty id segment (for example
  `/inboxes/inb_1/drafts//send`) no longer counts as a keyed send, matching
  the received-email reply/forward rule and Go.
- Tests: the shared HTTP recovery corpus that every SDK runs now covers the
  three inbox sends, keyed and unkeyed.

### Notes
- Keyed inbox reply, forward and draft send previously failed on the server
  side. That fix ships separately on the SendDart website and needs no SDK
  user action.

## 1.1.0 (2026-11-21)

Additive release — no method was removed or changed its signature. All
packages (npm, Python, Ruby, Go, Rust, Java, .NET, PHP, CLI) move in lock-step.

### Added — every SDK
- Campaigns: duplicate, test send (1–5 addresses, honours an Idempotency-Key),
  save as template, continue a paused send (`continueSending` — `continue` is a
  keyword in several languages), bounced contacts (review + remove with the
  reviewed `version`), daily batches, and follow-ups (create / get / update /
  cancel; `condition`, `delay_days`, `delay_hours`, `html`, `subject`,
  `auto_followup`, `resend_previously_sent`).
- `automations.duplicate`, `segments.move` (Rust: `move_contacts`),
  `contacts.previewImport` (`POST /audiences/:id/contacts/import/preview`),
  `emails.receiving.update` (mark read / unread) and a new `account.get()`
  resource (`GET /user`).
- `emails.list` filters: `engagement`, `campaign_scope`, `created_after`,
  `created_before`.
- `automations.update` accepts `on_waiting` (`resume` | `skip_waiting`); the
  `409 waiting_enrollments` error exposes `waiting` and `oldest`.
- Models / docs: automation list rows carry `runs`; API-key rows carry
  `total_uses` and `created_by`; received emails carry `read` / `read_at`;
  a name-only `campaigns.update` rename is accepted in any status.
- Response headers (`RateLimit-Limit`, `RateLimit-Remaining`, `RateLimit-Reset`,
  `Retry-After`) are now reachable:
  - npm: every result carries `headers` (Resend's `{ data, error, headers }`
    shape) plus `parseRateLimit(headers)`.
  - Python: `senddart.last_response()` (thread-local) and
    `SendDartError.headers` / `.rate_limit`.
  - Ruby: `SendDart.last_response` (per thread) and `SendDart::Error#headers` /
    `#rate_limit`.
  - Go: `senddart.WithResponse(ctx, &resp)` per call; `SendDartError.Header` and
    `RateLimit()`.
  - Rust: `SendDart::last_response()`; `ApiError.headers` / `rate_limit()`.
  - Java: `SendDartResponse.headers()` / `rateLimit()`, `SendDart.lastResponse()`,
    `SendDartException.getHeaders()` / `getRateLimit()`.
  - .NET: `ISendDart.LastResponse`; `SendDartException.Headers` / `RateLimit`.
  - PHP: `$client->lastResponse()`; `SendDartException::getHeaders()` /
    `getRateLimit()`.
- Auto-pagination helpers: npm `autoPaginate` (async generator), Python
  `senddart.auto_paginate`, Ruby `SendDart.paginate` (Enumerator), Go
  `senddart.ForEach`, Java `Pages.iterate`, .NET `SendDartPagination.ListAllAsync`
  (`IAsyncEnumerable`), PHP `$client->autoPaginate()` (Generator). Rust has none
  (it would need a new `futures` dependency) — loop on `has_more`.

### Added — every SDK (dashboard round 6)
- Inboxes API (29 calls): inboxes create / list / get / update / remove;
  labels; threads (list, `search`, get, update, remove, add / set / remove
  labels, list emails, get email, `reply`, `forward`); drafts (create, list,
  get, update, remove, `send`); agent settings get / update (with a typed
  tone). Reply, forward and draft send accept an Idempotency-Key.
- Suppressions: create, list (`origin`, `search`, date window, cursors), get by
  id or email, remove, batch add (≤ 1,000, with per-address skip reasons) and
  batch remove (`ids` and/or `emails`). `usage.get()` (`GET /usage`).
- API keys: `create`, `update`, `remove` with a full-access key (a sending-only
  key gets `401 restricted_api_key`); Ruby `delete`, .NET `ApiKeyDeleteAsync`.
- Emails: `metrics` (period / domain / campaign dimensions) and `share` (a
  48-hour link). `emails.list` gains `statuses`, `api_key_id`, `query`; the
  received list gains `search` / `query` and `created_after` / `created_before`.
- Webhook event history: list events, get one (with its payload), list its
  delivery attempts, replay it.
- Campaigns: `recipients` (by delivery outcome) and `clickedLinks`;
  `events.get` (by id or name); `automations.cancelRun`, and the runs list
  takes any run status plus a date window.
- `templates.list` takes `folder_id`; contact import and its preview take a CSV
  header `mapping`.
- Models / docs: templates carry `folder_id` and `created_by`, campaigns
  `updated_at`; automations may be `draining`; runs may be `cancelled` or
  `quota_exceeded`; import previews carry `header_row`, `header_is_data`,
  `mapping`; 20 new webhook event names (39 in all), including `inbox.*`,
  `suppression.added` / `.removed`, `topic.*` and `contact.topics.updated`.

### Added — CLI
- `campaigns duplicate | test | save-template | continue | batches |
  bounced-contacts | remove-bounced-contacts | followup-create | followup-get |
  followup-update | followup-cancel`, `automations duplicate`,
  `automations update --on-waiting`, `segments move`, `contacts import-preview`,
  `emails receiving mark-read [--unread]`, `account get`, and
  `emails list --engagement --campaign-scope --created-after --created-before`.
- `inboxes` (labels, threads, drafts, agent), `suppressions` and `usage`
  command groups; `emails metrics | share`; `webhooks events | event |
  event-attempts | replay-event`; `campaigns recipients | clicked-links`;
  `events get`; `automations cancel-run`; `api-keys create | update | delete`.
- New flags: `emails list --statuses --api-key-id --query`, `emails receiving
  list --search --created-after --created-before`, `templates list
  --folder-id`, `automations runs --created-after --created-before`,
  `contacts import | import-preview --mapping`.
- Requires `senddart` ≥ 1.1.0 (the dependency range moves with the release).

### Deprecated
- `detectDns`, `applyCloudflareDns`, `applyGoDaddyDns`, `applyNamecheapDns` in
  every SDK (JSDoc `@deprecated`, Python `DeprecationWarning`, Ruby `warn`, Go
  `// Deprecated:`, Rust `#[deprecated]`, Java `@Deprecated`, .NET `[Obsolete]`,
  PHP `E_USER_DEPRECATED`) and the CLI `domains dns` group: automatic DNS setup
  was retired on 2026-10-15 and the API answers `410 dns_setup_disabled`. They
  will be removed in 2.0.

### Notes
- Rust: the new public fields on existing structs (`ApiError`, `ApiKey`,
  `Automation`, `ReceivedEmail`, `ListEmailsParams`, `UpdateAutomationOptions`,
  `SendDart`)
  break code that builds those structs with an exhaustive literal or matches
  them without `..`; method signatures are unchanged. The round 6 additions
  do the same for `ListEmailsParams`, `ListReceivedEmailsParams`,
  `ListAutomationRunsParams`, `ImportCsvOptions`, `Campaign`,
  `CampaignListItem`, `Template`, `TemplateListItem` and
  `ContactImportPreview`; build them with `::new()` / `Default` and the
  `with_*` setters to stay unaffected.

## 1.0.0

Initial SendDart release, continuing the existing email API under the SendDart name.
