# senddart-go

Official Go SDK for the [SendDart](https://www.senddart.com) email API — send transactional and marketing email from your own verified domain.

## Install

```bash
go get github.com/shekhu10/senddart-sdks/senddart-go
```

Requires Go 1.22+. The SDK depends only on the Go standard library.

## Usage

First, get an API key from the SendDart dashboard. `delivered@test.senddart.com`
below is the delivery simulator — safe to send to while you are wiring things up.
(Do not use `example.com`: it is a blocked recipient domain and the send comes
back `422` "All to recipients are suppressed".)

```go
package main

import (
	"fmt"

	"github.com/shekhu10/senddart-sdks/senddart-go"
)

func main() {
	client := senddart.NewClient("mb_xxxxxxxxx")

	sent, err := client.Emails.Send(&senddart.SendEmailRequest{
		From:    "Acme <hello@yourdomain.com>",
		To:      []string{"delivered@test.senddart.com"},
		Subject: "Hello from SendDart",
		Html:    "<p>Your first email 🎉</p>",
	})
	if err != nil {
		panic(err)
	}
	fmt.Println("sent", sent.Id)
}
```

Every method has a context-aware variant:

```go
sent, err := client.Emails.SendWithContext(ctx, params)
```

### Errors

Non-2xx API responses come back as a `*senddart.SendDartError` parsed from the API's `{statusCode, name, message}` error shape:

```go
sent, err := client.Emails.Send(params)
if err != nil {
	var apiErr *senddart.SendDartError
	if errors.As(err, &apiErr) {
		fmt.Println(apiErr.StatusCode, apiErr.Name, apiErr.Message)
	}
}
```

Branch on `Name`, never on `Message` — messages are scrubbed of provider
identifiers and are free to change. Do not infer the status from the name
either: a handler may override it (e.g. `validation_error` is `422` almost
everywhere, but `403` for a missing User-Agent and `409` for a duplicate
contact property or segment name). Read `StatusCode`.

#### Errors that carry more than the envelope

Some errors are a superset of `{statusCode, name, message}`. `SendDartError`
parses each extra into a field that stays nil/empty on an ordinary error, and
keeps the whole parsed body in `Body` for anything not modelled yet:

| Field | Present on | Tells you |
| --- | --- | --- |
| `Limit` (`*PlanLimitDetail`) | `plan_limit_reached`, `daily_quota_exceeded`, `monthly_quota_exceeded`, `contact_limit_reached`, `ai_credits_exceeded`, `automation_quota_exceeded` | WHICH allowance ran out (`Kind`), `Used` / `Limit` / `Remaining`, the rolling `Period`, the current `Plan`, the cheapest `NextPlan` that would fit (nil when only Enterprise does), and prepaid `Credits` for the email-quota kinds |
| `Reputation` (`*ReputationDetail`) | `reputation_paused`, `reputation_limit_exceeded`, `sending_service_unavailable` | whether it is `Retryable`, the `Scope` (`tenant` / `domain` / `platform`), hourly and daily counters, and `RetryAt`; why (`Reason`, `Cause`), the warm-up `Stage` / `MaxStage` and `NextStage`, the `Requested` count and the `LimitWindow` that ran out, and what lifts it (`LiftedBy`, `LiftsWhen`) |
| `Sent` / `SentCount` | a `POST /emails/batch` that failed part way through, with or without an `Idempotency-Key` | the emails that DID go out, so a retry does not send them twice. `SentCount` falls back to `len(Sent)` when the server omits it |
| `FailedIndex` / `Errors` | a `POST /emails/batch` that failed part way through (`Errors` also on the `422` when no email could be sent) | the request position of the email that stopped the batch, and the emails left out earlier because they could not be mailed (`Index`, `Name`, `Message`). A batch that succeeds with some emails left out answers `200` with those in `BatchSendResponse.Errors` |
| `Waiting` (`*int`) / `Oldest` (`*string`) | `409 waiting_enrollments` from `Automations.Update` | how many contacts were left waiting while the automation was off, and the ISO due time of the oldest. Not retryable as-is — repeat the update with `OnWaiting` (see [Automations](#automations)) |

```go
emails := []*senddart.BatchEmailRequest{ /* ... */ }
_, err := client.Batch.SendEmailsWithOptions(ctx, emails,
	&senddart.RequestOptions{IdempotencyKey: key})

var apiErr *senddart.SendDartError
if errors.As(err, &apiErr) {
	if apiErr.Limit != nil {
		// e.g. "emails_daily cap hit: 100/100"
		fmt.Printf("%s cap hit: %d/%d\n", apiErr.Limit.Kind, apiErr.Limit.Used, apiErr.Limit.Limit)
		if p := apiErr.Limit.NextPlan; p != nil {
			fmt.Printf("upgrade to %s\n", p.Name)
		}
	}
	if apiErr.Reputation != nil {
		fmt.Printf("%s sending gated, retryable=%v\n", apiErr.Reputation.Scope, apiErr.Reputation.Retryable)
	}
	for _, already := range apiErr.Sent {
		fmt.Println("already delivered:", already.Id) // skip these on retry
	}
}
```

The SDK always sends a non-empty `User-Agent` (`senddart-go/<version>`),
which the API requires on every `/api/*` resource route — a request without one
is rejected with `403 validation_error` before it is even authenticated. You may
override `client.UserAgent`; setting it to `""` falls back to the default rather
than producing a client that 403s on every call.

### Response headers and rate limits

Every method returns only the decoded body, so response headers are opt-in
and per call. Wrap the context you pass to a `...WithContext` (or
`...WithOptions`) method with `senddart.WithResponse`, and the SDK records the
final attempt's status code and headers into your `senddart.Response`:

```go
var resp senddart.Response
sent, err := client.Emails.SendWithContext(senddart.WithResponse(ctx, &resp), params)

rl := resp.RateLimit() // RateLimit-Limit / -Remaining / -Reset + Retry-After
if rl.Remaining != nil && *rl.Remaining < 5 && rl.Reset != nil {
	time.Sleep(time.Duration(*rl.Reset) * time.Second) // wait for the window to reset
}
fmt.Println(resp.StatusCode, resp.Header.Get("Content-Type"))
```

The destination travels with the context rather than living on the client,
so one shared `Client` used from many goroutines never mixes up calls. It is
filled on 2xx and non-2xx responses alike, and after retries it describes the
last attempt.

Errors carry their headers too: `apiErr.Header` and `apiErr.RateLimit()` on a
`*SendDartError` — most useful on a `429`. Each `RateLimit` field is a pointer
that stays nil when the header is absent; the `RateLimit-*` headers are sent by
the rate-limited send routes, and `Retry-After` on `429`s and retryable `503`s.

### Options

```go
client := senddart.NewClient("mb_xxxxxxxxx")
client.BaseURL = "https://www.senddart.com/api" // the default (senddart.DefaultBaseURL)
client.Timeout = 60 * time.Second               // per attempt; default 30s (senddart.DefaultTimeout), 0 = no timeout
client.MaxRetries = 2                           // 429/503 retries; the default, 0 turns them off
```

**Timeouts.** `client.Timeout` is the setting to change. It is applied to each
attempt as a context deadline, body read included. Setting
`client.HTTPClient = &http.Client{Timeout: ...}` does **not** raise the limit:
`client.Timeout` still ends the request at 30 s. An `http.Client` timeout is a
second, independent limit, and the shorter of the two applies.

A few routes legitimately run longer than 30 s, so a request to one of them is
given **max(`client.Timeout`, floor)** however low `Timeout` is set. Giving up
early on these would leave you unable to tell whether the work took effect:

| Route | Method | Floor |
|-------|--------|-------|
| `POST /emails/batch` | `Batch.SendEmails`, `Batch.Send`, `Emails.Batch` | 120 s |
| `POST /contacts/batch`, `POST /audiences/:id/contacts/batch` | `Contacts.Batch` | 120 s |
| `POST /audiences/:id/contacts/import`, `.../import/preview` | `Contacts.Import`, `Contacts.PreviewImport` | 300 s |
| `POST /audiences/:id/contacts/import-sheet` | `Audiences.ImportSheet` | 120 s |
| `POST /automations/:id/ai` | `Automations.CreateWithAi` | 120 s |
| `POST /segments/:id/move` | `Segments.Move` | 300 s |

`client.Timeout = 0` (no timeout) stays unbounded on every route. To end a call
sooner than a floor, pass a context with your own deadline to the
`...WithContext` variant — the caller's context always wins.

**Your own `http.Client`.** Replace `client.HTTPClient` to supply a
`Transport` (proxy, TLS settings, tracing). Two things carry over to it: on
the routes above its `Timeout`, if set, is lifted to the floor, and redirects
are still refused unless your client sets its own `CheckRedirect` (the API
never redirects, and following one would replay the request body elsewhere).
Your client itself is never modified.

## Domain-first model

SendDart is **domain-first**: each of your verified sending domains has its own contact pool. The same email address on two domains is two records with separate consent.

- **Contacts** — `Domain` is REQUIRED on the flat `/contacts` API (create/list) whenever `AudienceId` is omitted; pass `Domain` with an email `Id` to disambiguate across pools.
- **Segments / Topics** — `Domain` is REQUIRED on create and list. Segment names are unique within a domain (reusable across domains); every domain carries an auto-created "General" segment.
- **Campaigns** — `Domain` is REQUIRED on create: it names the contact pool the campaign targets (orthogonal to `From`, which may be a different verified domain).
- **Automations + Events** — `Domain` is REQUIRED on `Automations.Create` and `Events.Send`. Only automations belonging to that domain are triggered, so the same event name across several products can never double-fire.

## Resources

The client exposes one service per resource, each following a consistent
`Create` / `Get` / `List` / `Update` / `Remove` (plus resource-specific verbs) shape,
all with `...WithContext` variants:

`Emails` (with nested `Emails.Receiving`), `Batch`, `Domains`, `Audiences`,
`Contacts`, `ContactProperties`, `Campaigns`, `Segments`, `Topics`,
`Templates`, `Automations`, `Webhooks`, `Events`, `ApiKeys`, `Logs`, `Polls`,
`Account`, `Inboxes` (with nested `Labels`, `Threads`, `Drafts`, `Agent`),
`Suppressions`, `Usage`, `Reputation`.

```go
// Emails
client.Emails.Send(&senddart.SendEmailRequest{From: from, To: to, Subject: subject, Html: html})
client.Emails.List(&senddart.ListParams{Limit: 20, After: cursor}) // cursor pagination
client.Emails.ListFiltered(&senddart.ListEmailsRequest{             // server-side filters
	Status: "bounced", Search: "invoice", DomainId: domId, CampaignId: cmpId,
	// Folder takes exactly outbox / sent / scheduled / failed (the
	// senddart.EmailFolder* constants); any other value is rejected (422).
	Folder: senddart.EmailFolderSent,
})
client.Emails.ListFiltered(&senddart.ListEmailsRequest{
	Engagement:    senddart.EmailEngagementOpened,   // delivered / opened / clicked / replied / bounced / complained
	CampaignScope: senddart.EmailCampaignScopeDirect, // one-off sends only, no campaign mail
	CreatedAfter:  "2026-01-01T00:00:00Z",            // ISO 8601; After/Before stay the cursors
	CreatedBefore: "2026-02-01T00:00:00Z",
})
client.Emails.ListFiltered(&senddart.ListEmailsRequest{
	Statuses: []string{"bounced", "failed"}, // any of these (merged with Status)
	ApiKeyId: keyId,                         // sent with this API key
	Query:    "invoice",                     // Resend's name for Search
})
client.Emails.Sources() // per-campaign / automation / one-off (api, individual) send metrics
client.Emails.Metrics(&senddart.EmailMetricsRequest{ // counters per UTC day / domain / campaign
	StartDate: "2026-11-01", EndDate: "2026-11-07", Dimensions: "period,domain",
})
client.Emails.Share(id) // public read-only link, 48 hours; a new one revokes the last
client.Emails.Get(id)
client.Emails.ListAttachments(id)
client.Emails.GetAttachment(id, attachmentId)
client.Emails.Update(id, &senddart.UpdateEmailRequest{ScheduledAt: at}) // reschedule
client.Emails.Cancel(id)

// Inbound email
client.Emails.Receiving.List(nil)
client.Emails.Receiving.ListFiltered(&senddart.ListReceivedEmailsRequest{
	Search: "invoice", CreatedAfter: "2026-11-01T00:00:00Z",
})
client.Emails.Receiving.ListAddresses() // inbound volume per receiving address
client.Emails.Receiving.Get(id)
client.Emails.Receiving.Update(id, &senddart.UpdateReceivedEmailRequest{Read: true}) // mark read / unread
client.Emails.Receiving.GetAttachment(id, attachmentId) // raw []byte
client.Emails.Receiving.GetRaw(id)                      // original RFC822 message
client.Emails.Receiving.Forward(id, &senddart.ForwardReceivedEmailRequest{From: from, To: []string{"delivered@test.senddart.com"}})
client.Emails.Receiving.Reply(id, &senddart.ReplyReceivedEmailRequest{From: from, Html: "<p>Thanks!</p>"})

// Batch send (up to 100 emails — senddart.MaxBatchEmails)
client.Batch.SendEmails([]*senddart.BatchEmailRequest{ /* ... */ })
// client.Batch.Send / client.Batch.SendWithOptions / client.Emails.Batch take
// []*SendEmailRequest and are DEPRECATED: batch items reject Attachments and
// ScheduledAt, which BatchEmailRequest enforces at compile time. Send those
// individually with client.Emails.Send.

// Domains (incl. claiming a domain verified elsewhere)
client.Domains.Create(&senddart.CreateDomainRequest{Name: "example.com"})
client.Domains.Verify(id)
client.Domains.Claim(&senddart.ClaimDomainRequest{Name: "example.com"})
client.Domains.VerifyClaim(id)
client.Domains.MxCheck("example.com") // are the MX records already ours?
client.Domains.RecordsCSV(id)         // DNS records as CSV bytes — add them at your DNS provider
// Domain.TrackingActive is true only when open/click tracking is on AND the
// tracking subdomain is verified — there is no shared tracking host.
// DetectDns / ApplyCloudflareDns / ApplyGoDaddyDns / ApplyNamecheapDns are
// DEPRECATED: automatic DNS setup was retired on 2026-10-15 and the API answers
// 410 dns_setup_disabled. They will be removed in 2.0.

// Contacts (domain-first)
client.Contacts.Create(&senddart.CreateContactRequest{Domain: "example.com", Email: email, FirstName: "Ada"})
client.Contacts.List(&senddart.ListContactsRequest{Domain: "example.com"})
client.Contacts.Get(&senddart.GetContactRequest{Id: id})                              // by contact id (exact) …
client.Contacts.Get(&senddart.GetContactRequest{Id: email, Domain: "example.com"})     // … or by email + domain
client.Contacts.Update(&senddart.UpdateContactRequest{Id: id, Unsubscribed: senddart.Bool(true)})
client.Contacts.Remove(&senddart.RemoveContactRequest{Id: id})
client.Contacts.Batch(&senddart.BatchContactsRequest{AudienceId: audId, Contacts: contacts})
// Domain-first: import straight into a domain's pool, no audience id needed.
client.Contacts.Batch(&senddart.BatchContactsRequest{Domain: "yourdomain.com", Contacts: contacts})
client.Contacts.Import(&senddart.ImportContactsRequest{AudienceId: audId, Csv: csv})
// Large files: CreateImportUpload → PUT the CSV → PreviewImport (dry run) → Import
up, _ := client.Contacts.CreateImportUpload(&senddart.ImportContactsUploadRequest{AudienceId: audId, Filename: "list.csv", Size: size})
client.Contacts.PreviewImport(&senddart.PreviewContactImportRequest{AudienceId: audId, StorageKey: up.StorageKey})
client.Contacts.Import(&senddart.ImportContactsRequest{AudienceId: audId, StorageKey: up.StorageKey})
// Map columns yourself (one column must be "email"); the preview echoes
// HeaderRow, HeaderIsData and the Mapping it used.
client.Contacts.Import(&senddart.ImportContactsRequest{AudienceId: audId, StorageKey: up.StorageKey,
	Mapping: map[string]string{"E-mail": "email", "Notes": "ignore"}})
client.Contacts.AddToSegment(contactId, segmentId)
client.Contacts.ListSegments(contactId, nil) // nil ⇒ every segment; pass ListParams to page
client.Contacts.GetTopics(contactId, nil)
client.Contacts.UpdateTopics(contactId, &senddart.UpdateContactTopicsRequest{
	Topics: []senddart.TopicSubscriptionUpdate{{Id: topicId, Subscription: "opt_in"}},
})
// A contact addressed by email that exists on several domains: say which one.
client.Contacts.AddToSegmentInDomain(ctx, "jane@example.com", segmentId, "example.com")
// (also RemoveFromSegmentInDomain, ListSegmentsInDomain, GetTopicsInDomain,
// and UpdateContactTopicsRequest.Domain). A CSV import's result names the
// first skipped rows (BadRows: Row, Reason) and counts DuplicateRows.

// Contact properties (custom fields / merge tags)
client.ContactProperties.Create(&senddart.CreateContactPropertyRequest{Key: "plan", Type: "string"})

// Campaigns & Segments (domain-first)
client.Campaigns.Create(&senddart.CreateCampaignRequest{
	Domain: "example.com", From: from, Subject: subject, Html: html, SegmentId: segId,
})
client.Campaigns.Send(id, &senddart.SendCampaignRequest{ScheduledAt: at})
// A manual batch: only the next 500 recipients not sent to yet. Repeat for the
// next batch; Campaigns.Batches(id) says how many remain. With an
// IdempotencyKey a retry replays the first answer instead of sending the next
// batch. SendDetailed returns the whole answer where Send returns the id.
sent, _ := client.Campaigns.SendDetailedWithOptions(ctx, id,
	&senddart.SendCampaignRequest{RecipientLimit: 500},
	&senddart.RequestOptions{IdempotencyKey: id + "-batch-3"})
fmt.Println(sent.Status, sent.Recipients, sent.BatchId, sent.SelectedCount)
client.Campaigns.Stats(id)      // counts, rates, top 50 links
client.Campaigns.Engagement(id) // who opened / clicked / replied
client.Campaigns.Ab(id)         // A/B winner, lift, confidence
client.Campaigns.Update(id, &senddart.UpdateCampaignRequest{Name: "Renamed"}) // a rename works in any status; other edits are draft-only
client.Campaigns.Duplicate(id)      // new draft copy, follow-up rules included
client.Campaigns.SaveAsTemplate(id) // new draft template from the campaign's content
client.Campaigns.TestWithOptions(ctx, id, // "[Test] " copy to 1-5 inboxes; status unchanged
	&senddart.CampaignTestRequest{To: []string{"you@yourdomain.com"}},
	&senddart.RequestOptions{IdempotencyKey: "test-" + id})
client.Campaigns.ContinueSendingWithOptions(ctx, id, // resume a paused campaign
	&senddart.RequestOptions{IdempotencyKey: id + "-continue-1"})
client.Campaigns.Batches(id)         // manual send batches + remaining recipients
review, _ := client.Campaigns.BouncedContacts(id) // count, sample, version
client.Campaigns.RemoveBouncedContacts(id, review.Version) // 409 if the list changed since
fu, _ := client.Campaigns.CreateFollowup(id, &senddart.CampaignFollowupRequest{
	Condition: "opened", DelayDays: 2, DelayHours: 0, Html: "<p>Did you see this?</p>",
})
client.Campaigns.GetFollowup(id, fu.Id)
client.Campaigns.UpdateFollowup(id, fu.Id, &senddart.UpdateCampaignFollowupRequest{ /* full payload again */ })
client.Campaigns.RemoveFollowup(id, fu.Id) // cancels: {Canceled: true}
// These three address follow-ups made with CreateFollowup only (Mode "manual"
// or "auto"). A follow-up created inline with the campaign
// (CreateCampaignRequest.Followups) is listed in Campaign.Followups with Mode
// "legacy" and answers 404 here — replace the list with Campaigns.Update.
client.Campaigns.Recipients(id, &senddart.ListCampaignRecipientsRequest{Type: "opened"}) // who it went to, per outcome
client.Campaigns.ClickedLinks(id)                                                         // links by click total
client.Segments.Create(&senddart.CreateSegmentRequest{
	Domain: "yourdomain.com", Name: "VIP",
	Filter: &senddart.SegmentFilterInput{Status: "subscribed"},
})
client.Segments.List(&senddart.ListSegmentsRequest{Domain: "yourdomain.com"})
client.Segments.Contacts(id, nil) // preview who matches
preview, _ := client.Segments.Move(id, &senddart.MoveSegmentContactsRequest{DestinationId: otherId, All: true, Preview: true})
client.Segments.Move(id, &senddart.MoveSegmentContactsRequest{DestinationId: otherId, All: true, ExpectedCount: senddart.Int(preview.Count)})

// Topics (domain-first)
client.Topics.Create(&senddart.CreateTopicRequest{
	Domain: "example.com", Name: "Product updates", DefaultSubscription: "opt_in",
})
client.Topics.List(&senddart.ListTopicsRequest{Domain: "example.com"})

// Templates
client.Templates.Create(&senddart.CreateTemplateRequest{Name: name, Subject: subject, Html: html})
client.Templates.Duplicate(id, nil)
client.Templates.Publish(id)
client.Templates.ListFiltered(&senddart.ListTemplatesRequest{FolderId: folderId}) // or senddart.TemplateFolderRoot
client.Templates.ListFiltered(&senddart.ListTemplatesRequest{Search: "receipt", Status: "published"}) // name, alias or subject; draft | published
client.Emails.Send(&senddart.SendEmailRequest{
	From: from, To: to, TemplateId: tmplId,
	Variables: map[string]any{"first_name": "Ada"},
})

// API keys (create / update / revoke need a full-access key)
client.ApiKeys.List(nil) // incl. TotalUses and CreatedBy
key, _ := client.ApiKeys.Create(&senddart.CreateApiKeyRequest{
	Name: "Production", Permission: senddart.ApiKeySendingAccess, DomainIds: []string{domId},
})
fmt.Println(key.Token) // the full secret, shown only here
client.ApiKeys.Update(key.Id, &senddart.UpdateApiKeyRequest{Name: "Prod sender"})
client.ApiKeys.Remove(key.Id)

// Suppressions (addresses the account will not send to)
client.Suppressions.Create(&senddart.CreateSuppressionRequest{Email: "jane@example.com"})
client.Suppressions.List(&senddart.ListSuppressionsRequest{Origin: senddart.SuppressionOriginBounce})
client.Suppressions.Get("jane@example.com") // by id or by address
client.Suppressions.Remove("jane@example.com")
client.Suppressions.BatchAdd(&senddart.BatchAddSuppressionsRequest{Emails: emails})          // up to 1,000; Skipped says why
client.Suppressions.BatchRemove(&senddart.BatchRemoveSuppressionsRequest{Emails: emails})    // or Ids

// Usage (meters and limits; a nil Limit means unlimited)
client.Usage.Get()

// Reputation (sending capacity: warm-up stage, hourly/daily limits and what
// lifts them, for the account and each domain; a nil Limit means no limit)
client.Reputation.Get()

// Account
client.Account.Get() // effective Plan, StoredPlan, AccountStatus, timezone

// Custom events (definitions + ingestion)
client.Events.Create(&senddart.CreateEventRequest{
	Name:   "signup.completed",
	Schema: map[string]string{"plan": "string"},
})
client.Events.Get("signup.completed") // by id or by name
client.Events.Update(eventId, &senddart.UpdateEventRequest{
	Schema: map[string]string{"plan": "string", "seats": "number"},
})

// Logs & Polls
client.Logs.List(&senddart.ListLogsRequest{Limit: 100, Method: "POST", Status: 429})
client.Logs.Get(logId)
client.Polls.List(nil)
client.Polls.Get(emailId)
```

### API keys

`ApiKeys.Create`, `Update` and `Remove` need a **full-access** key (or the
dashboard). A sending-access key is refused with `401 restricted_api_key`, so a
leaked sending key cannot mint itself a replacement, promote itself to
`full_access`, widen its own domain scope, or revoke other keys:

```go
_, err := client.ApiKeys.Create(&senddart.CreateApiKeyRequest{Name: "CI"})
var apiErr *senddart.SendDartError
if errors.As(err, &apiErr) && apiErr.Name == "restricted_api_key" {
	// use a full-access key
}
```

`Create` returns the full secret in `Token` once; `List` only ever shows the
non-secret 8-character prefix. A domain restriction (`DomainIds`) applies to
sending-access keys only; switching a key to full access clears it, and
`UpdateApiKeyRequest{DomainIds: []string{}}` clears it explicitly.

### Inboxes

Shared inboxes: one address on a domain you send from, with labels,
conversations (threads), drafts and AI agent settings.

```go
inbox, _ := client.Inboxes.Create(&senddart.CreateInboxRequest{
	EmailAddress: "support@yourdomain.com", Name: "Support",
})
client.Inboxes.Update(inbox.Id, &senddart.UpdateInboxRequest{ClearFromName: true}) // "" alone changes nothing; the Clear flag blanks it
label, _ := client.Inboxes.Labels.Create(inbox.Id, &senddart.CreateInboxLabelRequest{Name: "Billing"})

threads, _ := client.Inboxes.Threads.List(inbox.Id, nil) // Inbox folder, most recent first
client.Inboxes.Threads.Search(inbox.Id, &senddart.SearchInboxThreadsRequest{Query: "invoice", From: "jane@example.com"})
th := threads.Data[0]
client.Inboxes.Threads.Update(inbox.Id, th.Id, &senddart.UpdateInboxThreadRequest{
	Folder: senddart.InboxFolderArchive, Read: senddart.Bool(true), Assignee: senddart.Set("ops@yourdomain.com"),
})
client.Inboxes.Threads.AddLabels(inbox.Id, th.Id, &senddart.AddInboxThreadLabelsRequest{Labels: []string{label.Id}})
client.Inboxes.Threads.SetLabels(inbox.Id, th.Id, &senddart.SetInboxThreadLabelsRequest{}) // clears
client.Inboxes.Threads.RemoveLabel(inbox.Id, th.Id, label.Id)
client.Inboxes.Threads.Remove(inbox.Id, th.Id) // to Trash; again from Trash deletes it

// Oldest first, up to 100 a page; while HasMore, pass After: the last email's Id.
emails, _ := client.Inboxes.Threads.ListEmailsWithParams(ctx, inbox.Id, th.Id,
	&senddart.ListInboxThreadEmailsRequest{Limit: 100})
last := emails.Data[len(emails.Data)-1]
client.Inboxes.Threads.ReplyWithOptions(ctx, inbox.Id, th.Id, last.Id,
	&senddart.ReplyInboxThreadEmailRequest{Html: "<p>Thanks — we are on it.</p>"},
	&senddart.RequestOptions{IdempotencyKey: "reply-" + last.Id})
client.Inboxes.Threads.Forward(inbox.Id, th.Id, last.Id,
	&senddart.ForwardInboxThreadEmailRequest{To: []string{"teammate@yourdomain.com"}})

draft, _ := client.Inboxes.Drafts.Create(inbox.Id, &senddart.CreateInboxDraftRequest{
	To: []string{"jane@example.com"}, Subject: "Following up", Html: "<p>Hi Jane</p>",
})
client.Inboxes.Drafts.Update(inbox.Id, draft.Id, &senddart.UpdateInboxDraftRequest{Subject: "Following up on your order"})
// Only what is set changes. To remove recipients pass a non-nil empty slice;
// to blank a text field set its Clear flag.
client.Inboxes.Drafts.Update(inbox.Id, draft.Id, &senddart.UpdateInboxDraftRequest{Cc: []string{}, ClearSubject: true})
client.Inboxes.Drafts.Send(inbox.Id, draft.Id) // {Id, InboxId, ThreadId, Suppressed, SkippedAttachments}
// Bring in mail sent to the address before the inbox existed; repeat while More.
for {
	res, err := client.Inboxes.Import(inbox.Id)
	if err != nil || !res.More {
		break
	}
}

client.Inboxes.Agent.Update(inbox.Id, &senddart.UpdateInboxAgentRequest{
	Instructions: "Answer billing questions politely.",
	Actions:      []string{"draft_reply", "apply_label"},
	Tone:         &senddart.InboxAgentTone{Length: 30, Register: 20}, // both values are sent
})
```

Replies, forwards and draft sends need a full-access key and go through the
normal send pipeline (quota, suppressions, delivery tracking). Inbox errors
are `422 validation_error` / `404 not_found` with a machine `code` in
`SendDartError.Body` (for example `receiving_choice_required` — set
`CreateInboxRequest.Receiving`).

### Automations

Build multi-step automations triggered by events, then inspect their runs.
Every automation belongs to one of your sending domains — `Domain` is required
on create, and `Events.Send` names the domain it targets.

```go
automation, err := client.Automations.Create(&senddart.CreateAutomationRequest{
	Name:    "Welcome series",
	Domain:  "yourdomain.com",
	Trigger: "contact.created",
})

client.Automations.AddStep(automation.Id, &senddart.AddAutomationStepRequest{
	Type:   "send_email",
	Config: map[string]any{"template_id": "tmpl_welcome"},
})
client.Automations.Update(automation.Id, &senddart.UpdateAutomationRequest{Status: "enabled"})

// Fire a custom event — only yourdomain.com's automations are triggered. The
// key makes a retry replay the first answer instead of recording it twice.
client.Events.SendWithOptions(ctx, &senddart.SendEventRequest{
	Event:  "signup.completed",
	Domain: "yourdomain.com",
	Email:  "delivered@test.senddart.com",
	Data:   map[string]any{"plan": "pro"},
}, &senddart.RequestOptions{IdempotencyKey: "signup-ada-2026-11"})
// The plan's run limit no longer refuses the event (no 429): it is recorded,
// and RunLimitReached says it kept the contact out of an automation.

// Inspect execution
runs, err := client.Automations.Runs(automation.Id, &senddart.ListParams{Limit: 25})
client.Automations.RunsFiltered(automation.Id, &senddart.ListAutomationRunsRequest{
	Status:       []string{"failed", "cancelled"},
	CreatedAfter: "2026-11-01T00:00:00Z", // and CreatedBefore (ISO 8601)
})
client.Automations.GetRun(automation.Id, runs.Data[0].Id)
client.Automations.CancelRun(automation.Id, runs.Data[0].Id) // Cancelled false when it had already finished
client.Automations.Stop(automation.Id)
client.Automations.Duplicate(automation.Id) // disabled copy of the whole graph

// Build the graph with AI (the automation must be stopped first)
client.Automations.CreateWithAi(automation.Id, &senddart.AutomationAiRequest{
	Prompt: "Wait a day, then send the onboarding template.",
})
```

Editing an automation's `Domain`, `Trigger`, `TriggerConfig`, `Connections` or
steps requires it to be **disabled** — call `Automations.Stop` first, or the
API answers `422`.

Turning an automation back on when contacts waited more than an hour while it
was off answers `409 waiting_enrollments` and changes nothing. The error says
how many are waiting and since when; repeat the update with `OnWaiting`:

```go
_, err := client.Automations.Update(id, &senddart.UpdateAutomationRequest{Status: "enabled"})
var apiErr *senddart.SendDartError
if errors.As(err, &apiErr) && apiErr.Name == "waiting_enrollments" {
	fmt.Println(*apiErr.Waiting, "contacts waiting")
	_, err = client.Automations.Update(id, &senddart.UpdateAutomationRequest{
		Status:    "enabled",
		OnWaiting: senddart.AutomationOnWaitingResume, // or AutomationOnWaitingSkip
	})
}
```

Enabling a scheduled automation whose contacts outnumber the automation runs
your plan has left answers `409 insufficient_automation_runs` (the error's
`Body` has `contacts` and `runs_left`) and changes nothing. Upgrade, or repeat
the update with `AllowPartial: true` to enrol only the first of them.

`Automations.List` rows also carry `Runs`, the automation's total run count,
and a disabled automation that still has contacts mid-flow is listed with
status `senddart.AutomationStatusDraining` (`"draining"`).

### Webhooks

```go
hook, err := client.Webhooks.Create(&senddart.CreateWebhookRequest{
	Endpoint: "https://yourapp.com/hooks/senddart",
	Events: []string{
		senddart.EventEmailDelivered,
		senddart.EventEmailBounced,
		senddart.EventEmailUnsubscribed,
	},
})
// hook.SigningSecret is shown ONCE — store it now.
```

`senddart.WebhookEvents` lists every valid event name (email, contact,
domain, topic, suppression and inbox events); an unknown one is a `422`. Endpoints must be `https://` and resolve to a public address.
`Webhooks.Test` returns the result only when the endpoint accepted the test.
A failed delivery is an error: a `*SendDartError` (`422`) named
`webhook_delivery_failed`, whose `Body` holds `delivered: false` and the
endpoint's `status` / `error`. Testing a disabled endpoint is a `422
validation_error`. `Webhooks.ReplayEvent` answers the same way, with the new
`attempt` and the `event` in the error's `Body`.

Verify deliveries in your handler with the local (no HTTP) signature check.
Pass the **exact raw request body** — re-serializing parsed JSON breaks the
signature:

```go
func handler(w http.ResponseWriter, r *http.Request) {
	payload, _ := io.ReadAll(r.Body)
	res := senddart.VerifyWebhookSignature(payload, r.Header, signingSecret, nil)
	if !res.Valid {
		http.Error(w, res.Reason, http.StatusUnauthorized)
		return
	}
	// process the event ...
}
```

Inspect and replay what an endpoint was sent:

```go
events, _ := client.Webhooks.ListEvents(hook.Id, &senddart.ListWebhookEventsRequest{Status: senddart.WebhookEventFailed})
ev, _ := client.Webhooks.GetEvent(hook.Id, events.Data[0].Id) // Payload: the posted {type, created_at, data}
client.Webhooks.ListEventAttempts(hook.Id, ev.Id)
client.Webhooks.ReplayEvent(hook.Id, ev.Id) // one attempt now, same payload and id
```

`client.Webhooks.Verify(...)` is an equivalent method form. The timestamp
freshness check defaults to 5 minutes; pass
`&senddart.VerifyWebhookOptions{ToleranceSec: -1}` to skip it.

### Pagination

`List` methods accept optional cursor pagination — `&senddart.ListParams{Limit, After, Before}` — appended as a query string. Pass `nil` for defaults.

`Limit` must be an integer between 1 and 100 (default 20); `After` and `Before`
are item ids and are mutually exclusive. Responses are
`{Object, HasMore, Data}` — there is no total and no next-cursor, so page by
feeding the last `Data[].Id` back in as `After`. An unknown cursor returns an
empty page, not an error.

To walk a whole list, `senddart.ForEach` fetches page after page for any
`ListWithContext` method that takes `*ListParams`:

```go
err := senddart.ForEach(ctx, &senddart.ListParams{Limit: 100},
	client.Campaigns.ListWithContext,
	func(c senddart.CampaignListItem) error {
		fmt.Println(c.Id, c.Status)
		return nil // or senddart.ErrStopPaging to stop early
	})
```

It pages forward only and leaves your `ListParams` untouched. (Go 1.22, this
module's minimum, has no range-over-func iterators, so it takes a callback.)
The cursor is the last row's `Id`, or its `EmailId` for the rows that have no
`Id` — `client.Polls.ListWithContext` pages this way. If a page says `HasMore`
but has no row to continue from, `ForEach` returns a `*SendDartError` named
`pagination_error` (`StatusCode` 0) instead of ending as if the list were
complete.

Watch the default: some endpoints skip the 20-row default when you pass no
pagination params at all, returning the whole collection in one page — but
**still capped at 1,000 rows**, with `HasMore` true when that ceiling bites, so
keep paging with `After`. Those are domains, API keys, topics, campaigns,
contacts, contact properties, segments, segment contacts, contact
segments/topics, polls, and received emails plus their attachments. The ones
that always cap at 20 are templates, webhooks, audiences, automations, events,
and automation runs.

### Idempotency

Pass an idempotency key to safely retry a send:

```go
client.Emails.SendWithOptions(ctx, payload, // *senddart.SendEmailRequest
	&senddart.RequestOptions{IdempotencyKey: "order-123"})
client.Batch.SendEmailsWithOptions(ctx, payloads, // []*senddart.BatchEmailRequest
	&senddart.RequestOptions{IdempotencyKey: "batch-2026-08-08"})
```

The key must be **1–255 characters**, measured after the server trims it — 255,
not 256 (`senddart.IdempotencyKeyMaxLen`). The SDK sends the key verbatim and
lets the **server** be the authority: anything outside that range comes back as
a `400 invalid_idempotency_key`. Reusing a key with a different payload is a `409`
`invalid_idempotent_request`, and reusing it while the first request is still
in flight is a `409` `concurrent_idempotent_requests`; once the original
completes, its response is replayed.

`POST /emails`, `POST /emails/batch`, received-email reply/forward, campaign test sends, inbox sends, campaign create, send and continue, campaign follow-up create and event send honour the header — i.e.
`Emails.SendWithOptions`, `Batch.SendEmailsWithOptions`, `Emails.Receiving.ReplyWithOptions`, `Emails.Receiving.ForwardWithOptions`,
`Campaigns.TestWithOptions`, `Inboxes.Threads.ReplyWithOptions` / `ForwardWithOptions`, `Inboxes.Drafts.SendWithOptions`,
`Campaigns.CreateWithOptions`, `Campaigns.CreateFollowupWithOptions`,
`Campaigns.SendWithOptions` / `SendDetailedWithOptions`, `Campaigns.ContinueSendingWithOptions`,
`Events.SendWithOptions`, and the deprecated `Batch.SendWithOptions`. With a key,
these calls are also retried after a generic `503`. Everywhere else the key is
ignored (`Events.Create` included), so a retry creates a second resource.
De-duplicate on your side instead.

### Rate limits and retries

The `/emails` **send** routes are capped at 30 requests per 60 s per client IP.
Reads (`GET /emails`, `GET /emails/:id`, the inbound subtree and attachment
listings) are NOT subject to that cap, so paging a large list no longer risks a
429; no other resource route is mount-limited.
The client retries `429` and `503` up to `MaxRetries` times (default 2),
honouring `Retry-After`, and never retries other 5xx, network errors, or
timeouts. Partial/uncertain outcomes stop; generic 503 writes require a supported
operation key. See **Recovery and tracking contracts** below. To throttle
before the API does, read the rate-limit headers — see
[Response headers and rate limits](#response-headers-and-rate-limits).

Not every `429` is worth waiting for. Only a throttle is retried:
`rate_limit_exceeded`, and `reputation_limit_exceeded` when the error's
`Reputation.Retryable` is true. The quota errors — `daily_quota_exceeded`,
`monthly_quota_exceeded`, `contact_limit_reached`, `automation_quota_exceeded`,
`ai_credits_exceeded`, `max_active_keys` — stay refused until the plan, the
period or the account changes, so they are returned at once (read
`apiErr.Limit`). And when `Retry-After` asks for more than 30 s, the client
does not sleep through it or cut it short: the error comes straight back and
`apiErr.RateLimit().RetryAfter` holds the full wait.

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

```go
mb.Emails.Receiving.ReplyWithOptions(ctx, id, reply, &senddart.RequestOptions{IdempotencyKey: "reply-operation-1"})
mb.Emails.Receiving.ForwardWithOptions(ctx, id, forward, &senddart.RequestOptions{IdempotencyKey: "forward-operation-1"})
health, err := mb.Domains.TrackingHealthWithContext(ctx, domainID)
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
`Retry-After` exceeds 30 s. Redirects are refused, with your own `http.Client`
too unless it sets a `CheckRedirect`.

An id used in a URL path is percent-encoded, and an id that is empty, `.` or
`..` is refused before anything is sent — the call returns a `*SendDartError`
named `validation_error` with `StatusCode` 0. Those three would otherwise
address the collection or the parent resource instead of one item.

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
