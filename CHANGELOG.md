# SendDart SDKs

<!-- Set the date when v1.3.0 is tagged. -->
## 1.4.0

- Add localized client messages and consolidate HTTP retry policy across SDKs.
- Share request and response handling across Java, .NET, and Rust operations.

## 1.3.0 (unreleased)

Sending-capacity and tracking release. All packages (npm, Python, Ruby, Go,
Rust, Java, .NET, PHP, CLI) move in lock-step. Everything is additive except
the two .NET notes under "Check before upgrading".

### New
- `GET /reputation`: the account's sending capacity — for the account and each
  domain, its status (`healthy`, `watch`, `throttled`, `paused`, `blocked`),
  warm-up stage of `max_stage`, the hourly and 24-hour limits with what is used
  and when room frees up (`limit: null` = no limit), why a limit applies
  (`reason`, `cause`), what lifts it (`lifted_by`, `lifts_when`) and what the
  next warm-up stage needs. npm `senddart.reputation.get()`, Python
  `senddart.Reputation.get()`, Ruby `SendDart::Reputation.get`, Go
  `client.Reputation.Get()`, Rust `senddart.reputation.get()`, Java
  `senddart.reputation().get()`, .NET `ReputationRetrieveAsync()`, PHP
  `$senddart->reputation->get()`, CLI `senddart reputation get`.
- Reputation refusals (`429 reputation_limit_exceeded`, `403
  reputation_paused`, `503 sending_service_unavailable`) now say why: the
  error's reputation detail gains `reason`, `cause`, `stage`, `max_stage`,
  `requested`, `limit_window`, `next_stage`, `lifted_by` and `lifts_when`.
  Every enum-like field is a plain string, so a value newer than the SDK still
  reads.
- Domains carry a read-only `tracking_active`: true only when open/click
  tracking is on **and** the domain's tracking subdomain is verified. SendDart
  no longer tracks through a shared host: without a verified tracking subdomain
  mail is sent untracked.
- `GET /domains/:id/tracking-health` answers status `none` when no tracking
  subdomain is set (it answered `shared`); typed SDKs accept both.

### Check before upgrading
- .NET: `ISendDart` gains `ReputationRetrieveAsync` — a class that implements
  the interface itself must add it (as in 1.2.0).
- .NET: the new reputation fields are typed properties on `ReputationDetail`,
  so they no longer appear in `ReputationDetail.Extra`.
- Rust: new public fields on `Domain` and `ReputationDetail` — struct literals
  need `..Default::default()` (they already did since 1.2.0).

## 1.2.0 (2026-11-27)

Safety release. All packages (npm, Python, Ruby, Go, Rust, Java, .NET, PHP,
CLI) move in lock-step. No method was removed and every new parameter is
optional, but several behaviour changes are deliberate — read "Check before
upgrading" below. The CLI has one deliberate breaking change: destructive
commands now need `--yes`.

### Check before upgrading
- Every SDK: quota 429s are no longer retried; a `Retry-After` over 30 s comes
  back as the error; paging helpers raise `pagination_error` where they used
  to stop silently; a failed webhook test or replay delivery is now an error
  (`webhook_delivery_failed`) instead of `ok: false`.
- Every SDK (API changes now surfaced): `events.send` no longer fails with
  `429 automation_quota_exceeded` at the automation-run limit — read
  `run_limit_reached` on the answer; enabling a scheduled automation can now
  fail with `409 insufficient_automation_runs`.
- Ruby: timeouts, DNS failures and dropped connections now raise
  `SendDart::NetworkError` — code that rescued `Net::ReadTimeout`,
  `SocketError` or `Errno::ECONNRESET` directly no longer catches them
  (rescue `SendDart::Error`).
- .NET: a timeout's error name is `network_error` (it was `timeout`; check
  `ex.IsTimeout`). New members on `ISendDart` break classes that implement it
  themselves. A caller-supplied `HttpClient` keeps its own `Timeout` (100 s by
  default), which caps the 300 s floors — raise it for imports.
- Go: `NewClient` no longer sets a 30 s timeout on the underlying
  `http.Client`; `Client.Timeout` is the one setting, and `0` now really means
  no timeout.
- Rust: new public fields on option and response structs mean struct literals
  without `..Default::default()` stop compiling. A client passed with
  `with_client` keeps its own timeout, so it gets no per-route floors.
- PHP: `$senddart->contacts->get([])` with no id now throws instead of
  calling `/contacts/`.
- npm and .NET: the sheet-import result's `segment_id` / `segment_name` are
  now nullable (`string | null`, `string?`), because the API answers `null`
  when the plan's segment limit kept it from making a segment. Code that
  assigns them to a non-null `string` gets a compile error (npm) or a
  nullable warning (.NET).

### Changed — every SDK
- Timeouts: the long-running routes now wait at least their own server-side
  budget, whatever the configured timeout says — batch send, contacts batch,
  Google-Sheet import and AI automation creation 120 s; contact import, import
  preview and segment move 300 s. A larger configured timeout is kept, a
  disabled one stays disabled, and every other call keeps the 30 s default.
  Before, the default gave up on work the server was still doing — for a batch,
  without any way to tell what had already been sent.
- Retries: a 429 is retried only for `rate_limit_exceeded`, or for
  `reputation_limit_exceeded` when the response marks it
  `reputation.retryable: true`. Quota errors (`daily_quota_exceeded`,
  `monthly_quota_exceeded`, `contact_limit_reached`,
  `automation_quota_exceeded`, `ai_credits_exceeded`, `max_active_keys`) and
  unnamed 429s now come back at once instead of being retried until they fail
  again.
- A `Retry-After` longer than 30 s is no longer cut to 30 s and retried early
  (to be refused again): the error comes back at once carrying the server's
  value (`retry_after`, or the language's equivalent) for the caller to
  schedule. A `Retry-After` of 30 s or less is still waited out.
- Retries: a generic `503` is now also retried for these calls when they carry
  a non-blank idempotency key, exactly like keyed email sends — campaign
  create (`POST /campaigns`), campaign test, follow-up create, campaign send
  and continue (`POST /campaigns/:id/test | followups | send | continue`) and
  event send (`POST /events/send`). Without a key they are not retried, and
  recording an event definition (`POST /events`) is never retried. The same
  stop rules apply: a response that names an email or reports progress is
  final, and a path with an empty id or a trailing slash does not count. A
  follow-up retry (`…/followups/:followup_id/retry`) takes no key and is never
  retried. The shared recovery corpus every SDK runs covers these cases.
- Path ids: an empty id, `.` or `..` is refused with a client-side
  `validation_error` (status 0) before any request. Percent-encoding leaves
  them intact and URL resolution then collapses them, so a contact id of `..`
  addressed its audience and an empty id the whole collection.
- Auto-pagination helpers page on `email_id` when rows have no `id` (polls),
  and raise a `pagination_error` instead of stopping silently when `has_more`
  is true but the last row offers no cursor. (Rust has no helper; loop on
  `has_more` with the poll's `email_id`.)
- Docs: a campaign `scheduled_at` at or before now is a `422 validation_error`.
- Webhooks: the API now answers a failed test delivery (`webhooks.test`) and
  a failed event replay (`replayEvent`) with `422 webhook_delivery_failed`
  instead of `200` with `ok: false`; the SDKs return it as the ordinary API
  error with the name kept and the body's `delivered: false` and attempt
  fields on it (npm also keeps the delivery's `error` string). Testing a
  disabled endpoint is a `422 validation_error`. Code that checked
  `data.ok === false` should check for that error instead. Result types gain
  `delivered`.
- Webhooks: an event's `payload` (`getEvent`, replay) is the whole posted
  body, `{ type, created_at, data }` — the event's own fields are under
  `data` — and is typed that way.

### Added — every SDK
- `campaigns.send` takes `recipient_limit` (a manual batch: the next N
  recipients not attempted yet), and its result type covers the whole answer:
  `id`, `status` (`queued` | `scheduled`), `scheduled_at`, `recipients`, and
  `batch_id` / `selected_count` for a manual batch. Only `id` is guaranteed.
- An optional idempotency key on campaign create (including `send: true`) and
  campaign follow-up create, sent as `Idempotency-Key` exactly like email send.
  A retry with the same key and body gets the first answer back instead of a
  second campaign or follow-up. Nothing is generated for you; existing calls
  are unchanged.
- The same optional idempotency key on campaign send (`POST
  /campaigns/:id/send`, `recipient_limit` batches included), campaign
  continue (`POST /campaigns/:id/continue`) and event send (`POST
  /events/send`): same option name, same 1–255 characters, same header. A
  retry with the same key and body gets the first answer back, so a retried
  batch cannot send the next batch and a retried event is not recorded (and
  enrolled) twice; reusing the key with a different body is a `409
  invalid_idempotent_request`, and one still running is a `409
  concurrent_idempotent_requests`. The docs that told you to check before
  retrying these calls, because the API ignored the key, are gone.
- Inbox thread emails page: the thread's message list (`GET
  /inboxes/:id/threads/:thread_id/emails`) takes `limit` (1–100, default 100)
  and `after` (the last email `id` of the previous page), oldest first, and
  its `has_more` now says whether more messages follow (it used to be
  `false` even when a long conversation was cut off). Nothing is sent when
  they are unset. CLI: `inboxes threads emails --limit --after`.
- Retry a failed campaign follow-up: `POST
  /campaigns/:id/followups/:followup_id/retry` sends a `failed` follow-up
  again, once the cause of its failure is fixed, to the recipients it has not
  reached (nobody gets it twice). It works for inline and managed follow-ups,
  needs write + send scope, takes no body and no idempotency key (so it is
  never retried automatically), and answers `{ object: 'campaign_followup',
  id, status }` (`scheduled`, or `active` for an automatic one); `409` when it
  is not failed, nothing is left, or the campaign can no longer send
  follow-ups, `422` when the From domain is not verified or it needs opens
  with open tracking off. npm `campaigns.retryFollowup`
  (`CampaignFollowupRetried`), Python `Campaigns.retry_followup`, Ruby
  `Campaigns.retry_followup`, PHP `campaigns->retryFollowup`, Go
  `Campaigns.RetryFollowup` / `RetryFollowupWithContext`
  (`CampaignFollowupRetried`), Rust `campaigns.retry_followup`
  (`CampaignFollowupRetried`), Java `campaigns().retryFollowup`, .NET
  `CampaignRetryFollowupAsync` (`CampaignFollowupRetried`). CLI: `campaigns
  followup-retry <id> <followupId>`.
- Campaign follow-up rows (`campaign.followups`) expose `mode`: `legacy` for
  follow-ups created inline with the campaign — which the follow-up methods
  (get / update / remove) answer `404` for, as their docs now say — and
  `manual` / `auto` for ones made by `createFollowup`.
- `templates.list` takes `search` (name, alias or subject, at most 200
  characters) and `status` (`draft` | `published`) filters, combinable with
  `folder_id`; nothing is sent when they are unset (CLI:
  `templates list --search --status`).
- Inbox import: `inboxes.import(id)` (`POST /inboxes/:id/import`) files mail
  the inbox's address received before the inbox existed, or that live filing
  missed, into its conversations. It answers `{ object: 'inbox_import',
  inbox_id, imported, more }`; call again while `more` is true. Safe to
  repeat; needs a full-access key. Where `import` is a keyword the method is
  named for it (Python `Inboxes.import_mail`).
- Inbox reply, forward and draft send results carry `suppressed` (recipients
  left out because they are on the suppression list; always present, `[]` when
  none) and `skipped_attachments` (original files that could not be attached,
  only when there are some); a received-email forward carries
  `skipped_attachments` too.
- Inboxes carry `domain_status`: the status of the address's domain
  (`verified`, `revoked`, …), or `null` when the workspace no longer has it.
- Batch sends expose the emails left out: an inline batch where some emails
  could not be mailed at all still sends the rest and answers
  `errors: [{ index, name, message }]` beside `data`; a batch that fails part
  way returns an error with `sent`, `failed_index` and `errors`; one where
  nothing could be sent is a `422 validation_error` with `errors`. (npm types
  them on `BatchSendResponse` and `SendDartError`; Python adds
  `SendDartError.errors` / `.failed_index`.)
- Docs: received-email reply and forward need a full-access key (write and
  send scope).
- Automations: enabling a scheduled automation whose contact pool is bigger
  than the automation runs the plan has left answers
  `409 insufficient_automation_runs` with `contacts` and `runs_left`;
  `automations.update` takes `allow_partial: true` to enable it anyway (only
  the first `runs_left` contacts are enrolled when it fires). CLI:
  `automations update --allow-partial`.
- `events.send` answers carry `run_limit_reached`: `true` when the plan's
  automation-run limit kept the contact out of an automation. The event is
  still recorded and still wakes runs already waiting for it (this used to be
  a `429 automation_quota_exceeded`).
- CSV contact import (`contacts.import`) answers carry `bad_rows` (the first
  skipped rows, at most 20, as `{ row, reason }`; the header is row 1) and
  `duplicate_rows` (rows whose email already appeared earlier in the file).
- Google-Sheet import (`audiences.importSheet` / `import_sheet`) answers carry
  the same `bad_rows` and `duplicate_rows`, typed like the CSV import's (Go
  `SheetImportResponse.BadRows` / `DuplicateRows`, Rust
  `SheetImportResponse.bad_rows` / `duplicate_rows`, .NET
  `SheetImportResult.BadRows` / `DuplicateRows`).
- Google-Sheet import at the plan's segment limit: the contacts are still
  imported but no segment is made, and the answer says so with
  `segment_skipped: { reason, message }` (`reason` is
  `segment_limit_reached`) beside `segment_id: null` and
  `segment_name: null`. Typed as npm `segment_skipped?` with `segment_id` /
  `segment_name` now `string | null`; Go `SegmentSkipped`
  (`*SheetImportSegmentSkipped`); Rust `segment_skipped`
  (`Option<SheetImportSegmentSkipped>`); .NET `SegmentSkipped`
  (`SheetImportSegmentSkipped`) with `SegmentId` / `SegmentName` now
  `string?`. Go and Rust keep `segment_id` / `segment_name` as strings and
  read `null` as `""` — Rust used to fail to decode this answer at all.
- A contact given by email can name its `domain` on the segment and topic
  calls: list segments, add to / remove from a segment, get topics (query
  `domain`) and update topics (`domain` in the body). CLI: `--domain` on
  `contacts segments | topics | add-to-segment | remove-from-segment |
  set-topics`.

### Language notes
- npm: errors carry `retry_after` (seconds) whenever the response sent
  `Retry-After`; new `SendCampaignOptions` / `CampaignSendResult` types;
  `autoPaginate` accepts rows keyed by `email_id`; `campaigns.create`,
  `campaigns.createFollowup`, `campaigns.send` (third argument) and
  `campaigns.continueSending` take an optional `RequestOptions`;
  `events.send` now honours the `idempotencyKey` it already accepted;
  `inboxes.threads.listEmails(inboxId, threadId, params?)` takes
  `ListInboxThreadEmailsParams` (`limit`, `after`).
- Python: `SendDartError.retry_after` now also reports a wait the client did
  not sleep on; refused path ids and cursor-less pages raise `SendDartError`
  with `status_code` 0; new `Campaigns.SendParams`; `Campaigns.create`,
  `Campaigns.create_followup`, `Campaigns.send(campaign_id, params=None,
  options=None)` and `Campaigns.continue_sending(campaign_id, options=None)`
  take `options={"idempotency_key": ...}`, and `Events.send` now honours the
  one it already took; `Inboxes.Threads.list_emails(inbox_id, thread_id,
  params=None)` takes `limit` / `after`; a keyed send is recognised by its
  API path, so a longer path that only ends the same way is never retried.
- Ruby: Net::HTTP no longer silently re-sends a GET, PUT or DELETE once after
  a timeout or connection reset (`max_retries = 0`), so a lost thread DELETE
  can no longer purge the thread from Trash; network failures are raised as
  `SendDart::NetworkError < SendDart::Error` (`error_name` `network_error`,
  original exception on `#cause`); a timeout of `0` disables it and `nil`
  means the default; no `cgi` deprecation warning on new Rubies; option keys
  are accepted in either spelling (`idempotency_key` / `idempotencyKey`);
  auto-pagination works for polls; batch docs describe the queued (`202`,
  `queued: true`) outcome; README idempotency wording corrected;
  `Campaigns.send(id, params = {}, options = {})` and
  `Campaigns.continue_sending(id, options = {})` take the idempotency key and
  `Events.send` now honours it; `Inboxes::Threads.list_emails(inbox_id,
  thread_id, params = {})` takes `limit` / `after`; a keyed send is
  recognised by its path under the base URL (`Client.api_path`).
- PHP: an empty `payload`, `schema` or `mapping` is sent as a JSON object, not
  `[]`, and so is an empty email `headers` or `variables` map (also a
  `template`'s `variables`, in `emails->send`, `emails->batch` and
  `batch->send`), which the API refused as `[]`; filtered batch, contact and recipient arrays are re-indexed so they
  stay JSON arrays; option keys are accepted in either spelling
  (`idempotency_key` / `idempotencyKey`, `audience_id` / `audienceId`, …); new
  `SendDartException::getRetryAfter()`; auto-pagination works for polls;
  README idempotency wording corrected; `campaigns->send($id, $payload = [],
  $options = [])` and `campaigns->continueSending($id, $options = [])` take
  the idempotency key and `events->send` now honours it;
  `inboxes->threads->listEmails($inboxId, $threadId, $params = [])` takes
  `limit` / `after`; `CurlTransport` takes an optional third argument, the
  base URL's path (the client passes it), so a keyed send is recognised by
  its API path.
- .NET: a timeout is reported as `network_error` like every other SDK
  (`ex.IsTimeout` tells it apart); a 2xx answer that cannot be parsed keeps its
  body on `ex.RawBody`, so a caller can see the send went through; new
  `CampaignSendDetailedAsync` and `CampaignSendOptions.RecipientLimit`; new
  `CampaignCreateWithIdempotencyKeyAsync` and
  `CampaignCreateFollowupWithIdempotencyKeyAsync`,
  `CampaignSendWithIdempotencyKeyAsync` (`CampaignSendDetailedAsync` now
  calls it with no key) and
  `CampaignContinueSendingWithIdempotencyKeyAsync`; `EventSendAsync` now
  honours the `idempotencyKey` it already took; an
  `InboxThreadListEmailsAsync(inboxId, threadId, PaginationOptions?, …)`
  overload for thread email paging; follow-ups carry `Mode`;
  webhook test and replay results carry `Delivered`;
  `TemplateListOptions.Search` / `Status`; a numeric received-attachment id is
  read as well as a string one.
- Go: `SendCampaignRequest.RecipientLimit` and `Campaigns.SendDetailed` (the
  full answer); `Campaigns.CreateWithOptions` / `CreateFollowupWithOptions`,
  `SendWithOptions` / `SendDetailedWithOptions` and
  `ContinueSendingWithOptions` take the idempotency key, and
  `Events.SendWithOptions` is no longer deprecated (the key is honoured);
  `Inboxes.Threads.ListEmailsWithParams` with `ListInboxThreadEmailsRequest`
  (`Limit`, `After`); `ListTemplatesRequest.Search` / `Status`; an
  inbox draft update can clear recipients and blank fields, and
  `UpdateInboxRequest` gains `ClearName` / `ClearFromName` (the same
  `omitempty` trap is fixed on automation connections and template
  variables); nil params no longer panic (`Segments.List`, `Topics.List`, the
  `Contacts` methods); a caller's own `http.Client` still refuses redirects;
  a numeric received-attachment id is read as well as a string one.
- Rust: `SendCampaignOptions::with_recipient_limit` and
  `campaigns.send_detailed` (`CampaignSendResult`);
  `campaigns.create_with_idempotency_key` /
  `create_followup_with_idempotency_key`,
  `send_with_idempotency_key` / `send_detailed_with_idempotency_key` and
  `continue_sending_with_idempotency_key`; `events.send_with_idempotency_key`
  is no longer deprecated (the key is honoured);
  `inboxes.threads.list_emails_with_params` with
  `ListInboxThreadEmailsParams` (`with_limit`, `with_after`);
  `CampaignFollowupInfo.mode`;
  `ListTemplatesParams::with_search` / `with_status`; domain create takes
  `custom_tracking` and update `custom_return_path`; the "deprecated since"
  notes now say 1.0.0, when those methods were really deprecated; idempotency
  wording corrected; the `comntacts` typo is fixed; a numeric
  received-attachment id is read as well as a string one.
- Java: `campaigns().sendBatch(id, limit[, scheduledAt, timezone])`; an
  optional idempotency key on `campaigns().create` (2 arguments),
  `createFollowup` (3 arguments), `send(id, scheduledAt, timezone, key)`,
  `sendBatch(id, limit, scheduledAt, timezone, key)` and
  `continueSending(id, key)`; `events().send(request, key)` is no longer
  deprecated (the key is honoured); `inboxes().threads().listEmails(inboxId,
  threadId, ListParams)` for thread email paging; `CreateDomainRequest.customTracking`;
  `ListTemplatesParams.search` / `status`; `Pages` pages polls by `email_id`;
  the `comntacts` typo is fixed in the README and Javadoc.
- Where the inbox, batch, automation and contact additions above are named
  per language:
  - Go: `Inboxes.Import`; `InboxSendResult.Suppressed` / `SkippedAttachments`;
    `BatchSendResponse.Errors`, `SendDartError.FailedIndex` / `Errors`;
    `UpdateAutomationRequest.AllowPartial`; `SendEventResponse.RunLimitReached`;
    `ImportContactsResponse.BadRows` / `DuplicateRows`;
    `Contacts.AddToSegmentInDomain`, `RemoveFromSegmentInDomain`,
    `ListSegmentsInDomain`, `GetTopicsInDomain`, and
    `UpdateContactTopicsRequest.Domain`.
  - Rust: `inboxes.import` (`InboxImportResult`); `ApiError::failed_index()` /
    `errors()`; `UpdateAutomationOptions::with_allow_partial`;
    `contacts.add_to_segment_in_domain`, `remove_from_segment_in_domain`,
    `list_segments_in_domain`, `get_topics_in_domain`, and
    `UpdateContactTopicsOptions::with_domain`.
  - Java: `inboxes().importMail(id)` (`import` is a keyword);
    `SendDartException.getFailedIndex()` / `getErrors()`;
    `UpdateAutomationRequest.Builder.allowPartial`; domain overloads of
    `contacts().addToSegment`, `removeFromSegment`, `listSegments` and
    `getTopics`.
  - .NET: `InboxImportAsync`; `InboxSendResult.Suppressed` /
    `SkippedAttachments`; `ex.Errors` / `ex.FailedIndex` and
    `BatchSendResponse.Errors`; `AutomationUpdateOptions.AllowPartial`;
    `EventSendResponse.RunLimitReached`; `ImportContactsResponse.BadRows` /
    `DuplicateRows`; new `…InDomainAsync` contact methods (new names rather
    than overloads, so existing calls keep compiling).
  - Ruby / PHP: `Inboxes.import(id)` / `inboxes->import($id)`; batch errors on
    `e.errors` / `getErrors()` and `e.failed_index` / `getFailedIndex()`; an
    optional `domain` on the five contact segment and topic calls.

### Changed — CLI (breaking)
- `domains delete`, `inboxes delete`, `audiences delete`, `api-keys delete`,
  `suppressions delete`, `segments move --all` and
  `campaigns remove-bounced-contacts` now change nothing unless `--yes` is
  passed. Without it they print a `confirmation_required` JSON error saying
  what they would have done and exit 1. Add `--yes` to scripts that run these
  commands. (`segments move --all --preview` and a single-contact
  `segments move --contact-id` need no `--yes`.)

### Added — CLI
- `--timeout <ms>` on every command and the `SENDDART_TIMEOUT_MS` environment
  variable (the flag wins; `0` disables). The long-running commands still wait
  at least their route's budget.
- `campaigns send --recipient-limit <n>` (manual batch).
- `domains add --custom-tracking` / `--no-custom-tracking`.
- `--idempotency-key` on `campaigns create`, `campaigns followup-create`,
  `campaigns send`, `campaigns continue` and `events send`.
- `inboxes threads emails --limit <n> --after <emailId>` pages a long
  conversation (keep paging while `has_more` is true).
- `campaigns followup-retry <id> <followupId>` sends a failed follow-up again.
- `inboxes import <inboxId>` (one call) and `--all` (calls again while the
  API says `more`, then prints the total `imported`).
- Requires `senddart` ≥ 1.2.0, so every SDK change above applies.

### Fixed — CLI
- Every failure now prints the documented `{ statusCode, name, message }` JSON
  object on stderr and exits 1: usage errors (missing or unknown flags and
  arguments, unknown commands — `cli_error`; commander's plain `error: …`
  line is gone) and unexpected exceptions, such as an `--output` file that
  cannot be written (`unexpected_error`). Before, these printed a bare text
  line instead.
- A command group run with no command (`senddart emails`, `senddart inboxes
  threads`, bare `senddart`) is a `cli_error` too — ``Missing command.
  Available: <its commands>. Run `senddart <group> --help` for details.`` —
  instead of the group's usage help on stderr. `--help` still prints help and
  exits 0.
- `webhooks test` and `webhooks replay-event` print the
  `webhook_delivery_failed` error object and exit 1 when the delivery failed
  (an older API's `200 { ok: false }` still exits 1 too).
- `emails send --attachment`: local files are now refused above 3 MB in all
  (was 40 MB), with a message pointing at `--attachment-url`. They travel
  inline as base64, and the request-size limit refused anything much larger
  anyway — after reading and encoding it. The API's own caps are 25 MB per
  file and 27 MB per message, which hosted `--attachment-url` files can use.
  `inboxes threads reply`, `inboxes threads forward` and `inboxes drafts
  create` apply the same limit (they had none); reply and forward gain
  `--attachment-url`, while drafts take inline files only.

### Notes
- Server-side companions ship with the SendDart website, not in these
  packages: numeric received-attachment ids are stringified by the API, and
  the docs site's `comntacts` typo is fixed there.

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
