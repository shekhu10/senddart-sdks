# senddart-php

Official PHP SDK for the [SendDart](https://www.senddart.com) email API — send transactional and marketing email from your own verified domain.

## Requirements

PHP 8.1+ with the `curl` and `json` extensions. No other runtime dependencies.

## Install

```bash
composer require senddart/senddart
```

## Usage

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

Every method returns the decoded JSON response as an associative array. Any non-2xx
response throws `SendDart\Exceptions\SendDartException` carrying the API error
shape:

```php
use SendDart\Exceptions\SendDartException;

try {
    $senddart->emails->send($payload);
} catch (SendDartException $e) {
    echo $e->getStatusCode(); // 422
    echo $e->getName();       // 'validation_error'
    echo $e->getMessage();    // 'domain is required'
}
```

Branch on `getName()`, and read `getStatusCode()` from the response rather than
inferring it from the name — a handler may return a name with a non-default
status (a missing `User-Agent`, for example, is `validation_error` with a 403,
and `max_active_keys` is a 429). Messages are sanitized human text and change
freely, so never match on them.

Some errors carry more than that envelope. The extras are accessors on the
exception and return `null` on an ordinary error:

```php
} catch (SendDartException $e) {
    // WHICH quota ran out, and what would clear it.
    if ($limit = $e->getLimit()) {
        echo $limit['kind'];                    // 'emails_daily'
        echo "{$limit['used']}/{$limit['limit']} used over {$limit['period']}";
        echo $limit['next_plan']['name'] ?? ''; // 'Pro'
    }

    // Reputation gates: whether waiting helps, and until when.
    if ($rep = $e->getReputation()) {
        echo $rep['scope'], $rep['retryable'] ? " until {$rep['retry_at']}" : ' (not retryable)';
        // Why ('reason', e.g. 'complaint_throttle'; 'cause'), which window was
        // hit ('limit_window': hourly | daily), 'requested', 'stage' /
        // 'max_stage', 'next_stage', and what lifts it ('lifted_by', 'lifts_when').
        echo $rep['lifts_when'] ?? '';
    }

    // A batch that failed part way through — do NOT resend these.
    if ($sent = $e->getSent()) {
        echo "{$e->getSentCount()} already went out: " . implode(', ', array_column($sent, 'id'));
    }

    // 409 waiting_enrollments from automations->update(): enabling an
    // automation whose contacts waited over an hour. Not retryable as-is —
    // repeat the update with 'on_waiting' => 'resume' or 'skip_waiting'.
    if ($e->getName() === 'waiting_enrollments') {
        echo "{$e->getWaiting()} waiting since {$e->getOldest()}";
    }

    // The response headers — on a 429, how long to back off.
    echo $e->getRateLimit()?->retryAfter;   // Retry-After, in seconds
    echo $e->getHeader('RateLimit-Reset');
}
```

Three names are raised by the SDK itself, with `getStatusCode()` 0 because no
response is involved: `network_error` (a timeout, DNS failure, refused or reset
connection — never retried automatically, since the server may already have
applied the request; repeat a send with the SAME `idempotencyKey`),
`validation_error` when an id is empty, `'.'` or `'..'` (it could not be put in
the URL without landing on a different endpoint; nothing is sent), and
`pagination_error` from `autoPaginate()` (see [Pagination](#pagination)).

`$e->getBody()` is the whole parsed error body, so a field newer than this SDK
version is still reachable — inbox refusals, for example, carry a machine
`'code'` there (e.g. `'receiving_choice_required'`). A key without the scope a
call needs is a `401 restricted_api_key` (for example a sending-only key calling
`$senddart->apiKeys->create()`).

### Attachments

Attach files by hosted URL (`path`, fetched at send time) or inline base64 (`content`):

```php
$senddart->emails->send([
    'from' => 'Acme <hello@yourdomain.com>',
    'to' => ['delivered@test.senddart.com'],
    'subject' => 'Your invoice',
    'html' => '<p>Invoice attached.</p>',
    'attachments' => [
        ['filename' => 'invoice.pdf', 'path' => 'https://yourdomain.com/invoices/invoice.pdf'],
        ['filename' => 'report.csv', 'content' => $base64Content, 'content_type' => 'text/csv'],
    ],
]);
```

### Options

```php
$senddart = SendDart::client('mb_xxxxxxxxx', [
    'baseUrl' => 'https://www.senddart.com/api', // override your API host
    'timeout' => 30,     // per-request timeout in seconds (0 = no timeout)
    'maxRetries' => 2,   // automatic retries of a rate-limit 429 or a 503 (0 disables)
    // 'transport' => $fake, // any TransportInterface — see Testing
]);
```

`timeout` and `maxRetries` configure the default curl transport only; a
`transport` you supply is used as-is.

A few requests keep the server busy for longer than 30 seconds, so they run
with a **floor** — the larger of your `timeout` and the value below — instead
of being abandoned half way (and then repeated by your code while the first
one is still running):

| Request | Floor |
|---|---|
| `batch->send()` / `emails->batch()` | 120 s |
| `contacts->batch()` | 120 s |
| `contacts->import()`, `contacts->previewImport()` | 300 s |
| `audiences->importSheet()` | 120 s |
| `automations->createWithAi()` | 120 s |
| `segments->move()` | 300 s |

A `timeout` longer than the floor wins, and a `timeout` of `0` stays off
(`CurlTransport::TIMEOUT_FLOORS` holds the table).

Option keys the SDK reads itself are accepted in both spellings: the
documented one (`idempotencyKey`, `audienceId`, `on_conflict`, `folder_id`, …)
and its snake_case / camelCase twin (`idempotency_key`, `audience_id`,
`onConflict`, `folderId`, …), so a mis-cased key is never dropped silently. The
documented spelling wins when both are set.

## Resources

The client exposes one property per resource, each following a consistent
(`create` / `get` / `list` / `update` / `remove`, plus resource-specific verbs) shape:

`emails` (with nested `emails->receiving`), `batch`,
`domains`, `audiences`, `contacts`, `contactProperties`, `campaigns`, `segments`,
`topics`, `templates`, `automations`, `webhooks`, `logs`, `events`,
`apiKeys`, `polls`, `account`, `inboxes` (with `inboxes->labels`,
`inboxes->threads`, `inboxes->drafts`, `inboxes->agent`), `suppressions`,
`usage`, `reputation`.

```php
// Emails
$senddart->emails->send(['from' => …, 'to' => …, 'subject' => …, 'html' => …]);
$senddart->emails->list(['limit' => 20, 'after' => $cursor]); // cursor pagination
$senddart->emails->list(['status' => 'bounced', 'search' => 'ada@']); // server-side filters
$senddart->emails->list(['folder' => 'scheduled']); // outbox | sent | scheduled | failed — any other value is rejected (422)
$senddart->emails->list([
    'engagement' => 'opened',            // delivered | opened | clicked | replied | bounced | complained
    'campaign_scope' => 'direct',        // one-off sends only, campaign mail excluded
    'created_after' => '2026-01-01T00:00:00Z', // ISO 8601; created_after < created_before
    'created_before' => '2026-01-31T00:00:00Z',// (named created_* because after/before are the cursors)
]);
$senddart->emails->list(['statuses' => ['bounced', 'failed'], 'api_key_id' => '41', 'query' => 'acme']); // several statuses; the sending key
$senddart->emails->get($id);
$senddart->emails->sources();                                 // per-campaign/automation send metrics
$senddart->emails->metrics(['start_date' => '2026-11-01', 'end_date' => '2026-11-21', 'dimensions' => ['period', 'domain']]);
$senddart->emails->share($id);                                // public read-only link, valid 48 h
$senddart->emails->listAttachments(id: $id);
$senddart->emails->getAttachment(id: $id, attachmentId: $attachmentId);
$senddart->emails->update($id, ['scheduled_at' => $ts]);      // reschedule
$senddart->emails->cancel($id);

// Inbound email
$senddart->emails->receiving->list();
$senddart->emails->receiving->list(['query' => 'invoice', 'created_after' => '2026-11-01T00:00:00Z']);
$senddart->emails->receiving->listAddresses();                    // per-address inbound stats
$senddart->emails->receiving->get($id);
$senddart->emails->receiving->update($id, ['read' => true]);      // mark read/unread → 'read', 'read_at'
$senddart->emails->receiving->forward($id, ['from' => 'me@yourdomain.com', 'to' => 'team@you.com']); // full-access key; may carry 'skipped_attachments'
$senddart->emails->receiving->reply($id, ['from' => 'me@yourdomain.com', 'text' => 'Thanks!']);       // full-access key
$bytes = $senddart->emails->receiving->getAttachment($id, $attachmentId); // raw bytes
$mime = $senddart->emails->receiving->getRaw($id);                        // raw RFC822

// Batch send (alias of $senddart->emails->batch())
$res = $senddart->batch->send([ /* up to 100 email payloads */ ]);
// 1-40 are sent inline (HTTP 200, no 'queued' key). 41-100 are QUEUED (HTTP 202):
// $res['queued'] === true and $res['queued_count'] === count($res['data']), and
// the mail has NOT gone out yet — the worker sends it on its next tick.
if ($res['queued'] ?? false) { /* not transmitted yet — poll $senddart->emails->get($id) */ }
// An inline batch can leave out emails that cannot be mailed at all and still answer 200:
// $res['errors'] = [['index' => 1, 'name' => …, 'message' => …]] (absent when none). A batch that
// fails part way throws: getSent(), getSentCount(), getFailedIndex() (the email that stopped it), getErrors().

// Domains (incl. claiming a domain verified elsewhere)
$senddart->domains->create(['name' => 'example.com']);
$senddart->domains->verify($id);
$senddart->domains->claim(['name' => 'example.com']);
$senddart->domains->verifyClaim($id);
$senddart->domains->mxCheck('example.com');   // live MX lookup
$csv = $senddart->domains->recordsCsv($id);   // DNS records as CSV text — add them at your DNS provider
$senddart->domains->get($id)['tracking_active']; // true only when open/click tracking is on AND the tracking subdomain is verified
// Deprecated: detectDns(), applyCloudflareDns(), applyGoDaddyDns() and
// applyNamecheapDns(). Automatic DNS setup was retired on 2026-10-15 and the
// API answers 410 dns_setup_disabled; each call reports E_USER_DEPRECATED.
// They will be removed in 2.0 — use get() / recordsCsv() instead.

// Contacts are DOMAIN-FIRST: each sending domain has its own contact pool
// (the same address on two domains is two records with separate consent).
$senddart->contacts->create(['domain' => 'example.com', 'email' => $email, 'first_name' => 'Ada']);
$senddart->contacts->list(['domain' => 'example.com']);
$senddart->contacts->get(['id' => $contactId]);                            // by contact id (exact) …
$senddart->contacts->get(['id' => $email, 'domain' => 'example.com']);     // … or by email + domain
$senddart->contacts->update(['id' => $contactId, 'unsubscribed' => true]);
$senddart->contacts->remove(['id' => $contactId]);
$senddart->contacts->batch(['audienceId' => $audienceId, 'contacts' => [ … ]]);
$senddart->contacts->batch(['domain' => 'example.com', 'contacts' => [ … ]]); // domain-first
$senddart->contacts->import(['audienceId' => $audienceId, 'csv' => $csvText]);
// Large files: mint a presigned slot, PUT the file to $slot['upload_url']
// yourself (it is a bearer credential — do not log it), then import by key.
$slot = $senddart->contacts->createImportUpload(['audienceId' => $audienceId, 'filename' => 'leads.csv', 'size' => $bytes]);
$preview = $senddart->contacts->previewImport(['audienceId' => $audienceId, 'storage_key' => $slot['storage_key']]);
// dry run — columns, valid/invalid/duplicate rows, new vs existing, 20 sample rows; nothing is written
$senddart->contacts->import(['audienceId' => $audienceId, 'storage_key' => $slot['storage_key']]);
// Map columns yourself (one column must be email): previewImport and import both take 'mapping';
// the preview answers 'header_row', 'header_is_data' and the 'mapping' it used.
$mapping = ['E-mail' => 'email', 'Given name' => 'first_name', 'Notes' => 'ignore', 'Company' => 'company'];
$senddart->contacts->previewImport(['audienceId' => $audienceId, 'storage_key' => $slot['storage_key'], 'mapping' => $mapping]);
$result = $senddart->contacts->import(['audienceId' => $audienceId, 'storage_key' => $slot['storage_key'], 'mapping' => $mapping]);
$result['bad_rows'];       // [['row' => 7, 'reason' => …]] — the first skipped rows (line numbers)
$result['duplicate_rows']; // rows that repeated an email from an earlier row
$senddart->contacts->addToSegment($contactId, $segmentId);
$senddart->contacts->updateTopics($contactId, ['topics' => [['id' => 'top_1', 'subscription' => 'opt_in']]]);
// Addressing the contact by EMAIL? Say which domain's contact you mean:
$senddart->contacts->addToSegment('ada@example.com', $segmentId, ['domain' => 'yourdomain.com']);
$senddart->contacts->getTopics('ada@example.com', ['domain' => 'yourdomain.com']);
$senddart->contacts->updateTopics('ada@example.com', ['domain' => 'yourdomain.com', 'topics' => [['id' => 'top_1', 'subscription' => 'opt_out']]]);

// Contact properties (custom fields)
$senddart->contactProperties->create(['key' => 'plan', 'type' => 'string']);

// Campaigns, Segments — also domain-first: 'domain' picks the contact pool the
// campaign/segment targets. Segment names are unique per domain (reusable
// across domains), and every domain carries an auto-created "General" segment.
$senddart->campaigns->create(['domain' => 'example.com', 'from' => …, 'subject' => …, 'html' => …, 'segment_id' => $segmentId],
    ['idempotencyKey' => 'spring-launch-1']); // optional: a retried create with the same key cannot create or send a second campaign
$senddart->campaigns->send($id, ['scheduled_at' => $ts]);
// A manual batch: only the next 500 recipients not mailed yet (1-100000; repeat for the next batch).
// Answers 'id' plus, when the API reports them, 'status' ('queued' | 'scheduled'), 'scheduled_at',
// 'recipients' and, for a batch, 'batch_id' / 'selected_count'.
$senddart->campaigns->send($id, ['recipient_limit' => 500],
    ['idempotencyKey' => 'spring-launch-batch-3']); // optional: a retry cannot send the next batch
$senddart->campaigns->stats($id);       // counts, rates, top links
$senddart->campaigns->engagement($id);  // who opened / clicked / replied
$senddart->campaigns->recipients($id, ['type' => 'clicked', 'limit' => 50]); // page with 'after' => last id
$senddart->campaigns->clickedLinks($id, ['limit' => 10]);                    // most-clicked first
$senddart->campaigns->update($id, ['name' => 'Spring launch']); // a name-only rename works in any status; other edits are draft-only
$senddart->campaigns->duplicate($id);       // new draft copy (follow-up rules included)
$senddart->campaigns->saveAsTemplate($id);  // new draft template from its content
$senddart->campaigns->test($id, ['to' => ['me@yourdomain.com']], ['idempotencyKey' => 'test-1']); // 1-5 addresses, subject '[Test] …'
$senddart->campaigns->continueSending($id, ['idempotencyKey' => 'spring-launch-continue-1']); // resume a 'paused' campaign → ['status' => 'queued', 'remaining' => …]
$senddart->campaigns->batches($id);         // daily-batch progress + history (not a paginated list)
$bounced = $senddart->campaigns->bouncedContacts($id); // count, ≤25 sample addresses, version
$senddart->campaigns->removeBouncedContacts($id, ['version' => $bounced['version']]); // 409 if the list changed — fetch again

// Campaign follow-ups (campaign must be sending/sent; at most 5 active)
$fu = $senddart->campaigns->createFollowup($id, [
    'condition' => 'opened', 'delay_days' => 2, 'delay_hours' => 0, // delivered | opened | clicked | replied
    'html' => '<p>In case you missed it…</p>',                    // 'subject' omitted → the campaign's subject
], ['idempotencyKey' => 'spring-launch-followup-1']);              // optional, as on campaigns->create()
$senddart->campaigns->getFollowup($id, $fu['id']);                  // incl. delivery_counts
$senddart->campaigns->updateFollowup($id, $fu['id'], [/* the FULL create payload */ 'resend_previously_sent' => false]);
$senddart->campaigns->removeFollowup($id, $fu['id']);               // cancels → ['canceled' => true]
// campaigns->get($id)['followups'] lists every follow-up with its 'mode'. Only 'manual' / 'auto'
// ones (added with createFollowup) are addressable above; a follow-up created INLINE through the
// 'followups' field of create/update has mode 'legacy' and answers 404 there — replace those with
// campaigns->update($id, ['followups' => [...]]).

$senddart->segments->create(['domain' => 'yourdomain.com', 'name' => 'VIP']);
$senddart->segments->list(['domain' => 'yourdomain.com']);
$senddart->segments->contacts($id);   // preview who matches
$senddart->segments->move($id, ['destination_id' => $otherId, 'all' => true, 'preview' => true]); // count only
$senddart->segments->move($id, ['destination_id' => $otherId, 'contact_id' => $contactId]);       // or 'all' => true

// Templates
$senddart->templates->create(['name' => $name, 'subject' => $subject, 'html' => $html]);
$senddart->templates->duplicate($id);
$senddart->templates->publish($id);
$senddart->templates->list(['folder_id' => 'root']); // or a folder id; rows carry 'folder_id'
$senddart->templates->list(['search' => 'welcome', 'status' => 'published']); // name/alias/subject; 'draft' | 'published'
$senddart->emails->send(['from' => …, 'to' => …, 'template_id' => $templateId, 'variables' => ['first_name' => 'Ada']]);

// Audiences (incl. Google Sheet import)
$senddart->audiences->importSheet($audienceId, ['url' => $sheetUrl]);

// API keys (create / update / remove need a full-access key)
$senddart->apiKeys->list();   // rows include 'total_uses' and 'created_by'
$key = $senddart->apiKeys->create(['name' => 'Production', 'permission' => 'sending_access', 'domain_ids' => [$domainId]]);
$key['token'];                // the secret, shown once
$senddart->apiKeys->update($key['id'], ['name' => 'Production (EU)']);
$senddart->apiKeys->remove($key['id']);

// Suppressions
$senddart->suppressions->create(['email' => 'someone@example.com']);
$senddart->suppressions->list(['origin' => 'bounce', 'search' => 'example.com']);
$senddart->suppressions->get('someone@example.com');    // by id or address
$senddart->suppressions->remove('someone@example.com');
$senddart->suppressions->batchAdd(['emails' => ['a@example.com', 'b@example.com']]); // 'data' + 'skipped'
$senddart->suppressions->batchRemove(['ids' => ['12'], 'emails' => ['b@example.com']]);

// Usage meters and limits ('limit' => null means unlimited)
$senddart->usage->get();

// Sending capacity (reputation limits) for the account and each domain:
// 'status' (healthy | watch | throttled | paused | blocked), 'stage' of
// 'max_stage', 'hourly' / 'daily' windows ('limit' => null means no limit),
// 'next_stage' (or null) and 'lifts_when' — what clears a limit, in words.
$capacity = $senddart->reputation->get();
$capacity['account']['hourly']['remaining'];
foreach ($capacity['domains'] as $d) {
    echo "{$d['domain_name']}: {$d['label']} — {$d['summary']}";
}

// The account that owns the key: effective 'plan' (lapse-aware), 'stored_plan',
// 'plan_expires_at', 'account_status', timezone, …
$senddart->account->get();

// Custom events (the triggers for automations)
$senddart->events->create(['name' => 'signup.completed', 'schema' => ['plan' => 'string']]);
$senddart->events->update($eventId, ['schema' => ['plan' => 'string', 'seats' => 'number']]);
$senddart->events->get('signup.completed');   // by id or by name

// Polls (read-only results of the in-email poll widget)
$senddart->polls->list();
$senddart->polls->get($emailId);
```

### Managing API keys

`apiKeys->create()`, `apiKeys->update()` and `apiKeys->remove()` work with a
**full-access** key (or in the dashboard). A sending-only key is refused with
`401 restricted_api_key`, so a leaked sending key cannot mint itself a
full-access one. A domain restriction (`domain_id` / `domain_ids`) is only valid
on a `sending_access` key; the secret `token` is returned once, by `create()`.

### Inboxes

Shared inboxes: conversations (threads), their emails, labels, drafts and the
AI agent settings. Path ids come first, in path order, then one params array.

```php
$inbox = $senddart->inboxes->create(['email_address' => 'support@yourdomain.com', 'name' => 'Support']);
$senddart->inboxes->list();
$senddart->inboxes->update($inbox['id'], ['from_name' => 'Acme Support']);
$inbox['domain_status']; // the domain's verification status, or null
// Bring in mail sent to the address before the inbox existed (and anything missed); repeat while 'more'.
do { $page = $senddart->inboxes->import($inbox['id']); } while ($page['more']); // ['object' => 'inbox_import', 'inbox_id', 'imported', 'more']

$label = $senddart->inboxes->labels->create($inbox['id'], ['name' => 'Billing', 'color' => 'amber']);
$senddart->inboxes->labels->list($inbox['id']);

$threads = $senddart->inboxes->threads->list($inbox['id'], ['folder' => 'inbox', 'unread' => true]);
$senddart->inboxes->threads->search($inbox['id'], ['query' => 'refund', 'from' => 'ada@example.com']);
$threadId = $threads['data'][0]['id'];
$senddart->inboxes->threads->update($inbox['id'], $threadId, ['read' => true, 'assignee' => 'me@yourdomain.com']);
$senddart->inboxes->threads->addLabels($inbox['id'], $threadId, ['labels' => [$label['id']]]);
$senddart->inboxes->threads->setLabels($inbox['id'], $threadId, ['labels' => []]); // clear
$emails = $senddart->inboxes->threads->listEmails($inbox['id'], $threadId, ['limit' => 100]); // oldest first; while 'has_more', pass 'after' => the last email id
$emailId = end($emails['data'])['id'];
$senddart->inboxes->threads->reply($inbox['id'], $threadId, $emailId, ['html' => '<p>Done!</p>'], ['idempotencyKey' => 'reply-1']);
$senddart->inboxes->threads->forward($inbox['id'], $threadId, $emailId, ['to' => 'billing@yourdomain.com']);

$draft = $senddart->inboxes->drafts->create($inbox['id'], ['mode' => 'reply', 'email_id' => $emailId, 'html' => '<p>Hi</p>']);
$senddart->inboxes->drafts->update($inbox['id'], $draft['id'], ['subject' => 'Re: your order']);
$senddart->inboxes->drafts->send($inbox['id'], $draft['id']);

$senddart->inboxes->agent->get($inbox['id']);
$senddart->inboxes->agent->update($inbox['id'], ['instructions' => 'Be brief.', 'tone' => ['length' => 30]]);
```

Replying, forwarding and sending a draft need a full-access key and honour
`idempotencyKey`. Their answer carries `'suppressed'` (recipients left out
because they are on the suppression list; always present) and, when some of the
original files could not be attached, `'skipped_attachments'` (their names).

### Topics

Topics let contacts manage granular subscriptions (e.g. "Product updates").

```php
$topic = $senddart->topics->create([
    'domain' => 'example.com', // topics belong to a sending domain
    'name' => 'Product updates',
    'description' => 'New features and releases',
    'default_subscription' => 'opt_in',
]);

$senddart->topics->list(['domain' => 'example.com', 'limit' => 50]);
$senddart->topics->update($topic['id'], ['visibility' => 'private']);
$senddart->topics->remove($topic['id']);
```

### Automations

Build multi-step automations triggered by events, then inspect their runs.

Every automation belongs to one of your sending domains — `domain` is REQUIRED
on create, and `events->send()` names the domain it targets, so the same event
name across several products can never trigger the wrong automation.

```php
$automation = $senddart->automations->create([
    'name' => 'Welcome series',
    'domain' => 'yourdomain.com',
    'trigger' => 'contact.created',
]);

// Steps are only editable while the automation is disabled — new ones start
// that way, so build first and enable last (call stop() to edit a live one).
$senddart->automations->addStep($automation['id'], [
    'type' => 'send_email',
    'config' => ['template_id' => 'tmpl_welcome'],
]);
// A step update REPLACES the step rather than merging into it: send 'type' plus
// the complete 'config' every time — omitting 'type' is a 422, not "leave the
// type unchanged", and anything left out of 'config' is dropped, not preserved.
$senddart->automations->updateStep($automation['id'], $stepId, ['type' => 'delay', 'config' => ['duration' => '3 days']]);

// Or let AI draft the steps instead — also requires a stopped automation, and
// without 'attach' the automation must have no steps yet
$senddart->automations->createWithAi($automation['id'], ['prompt' => 'Welcome new signups over 3 days']);

// Enable it once the steps are in place. Re-enabling one whose contacts have
// waited over an hour throws a 409 waiting_enrollments ($e->getWaiting(),
// $e->getOldest()) — repeat with 'on_waiting' => 'resume' | 'skip_waiting'.
$senddart->automations->update($automation['id'], ['status' => 'enabled']);
$senddart->automations->update($automation['id'], ['status' => 'enabled', 'on_waiting' => 'resume']);
// A scheduled automation whose pool is bigger than the runs left throws a 409
// insufficient_automation_runs ($e->getBody()['contacts'], ['runs_left']) —
// upgrade, or enable it anyway (contacts past the limit are skipped when it fires):
$senddart->automations->update($automation['id'], ['status' => 'enabled', 'allow_partial' => true]);

$senddart->automations->duplicate($automation['id']); // full copy, status 'disabled'
// automations->list() rows also carry 'runs' (total run count); 'status' may
// read 'draining' while an automation being switched off finishes its runs

// Fire a custom event — only yourdomain.com's automations are triggered
$senddart->events->send([
    'event' => 'signup.completed',
    'domain' => 'yourdomain.com',
    'email' => 'delivered@test.senddart.com',
    'payload' => ['plan' => 'pro'],
], ['idempotencyKey' => 'signup-user-2026-11']); // optional: a retry cannot record (and enroll) it twice
// → ['object' => 'event', 'id', 'event', 'contact_id', 'enrolled', 'run_limit_reached']
// The event is always recorded; 'run_limit_reached' => true means the plan's
// automation-run limit kept the contact out of a NEW enrolment (no longer a 429).

// Inspect execution ('status' takes a list or a comma-separated list)
$runs = $senddart->automations->runs($automation['id'], [
    'limit' => 25, 'status' => ['failed', 'running'], 'created_after' => '2026-11-01T00:00:00Z',
]);
$senddart->automations->getRun($automation['id'], $runs['data'][0]['id']);
$senddart->automations->cancelRun($automation['id'], $runs['data'][0]['id']);
```

### Webhooks

```php
$hook = $senddart->webhooks->create([
    // The endpoint must be https:// and must not resolve to a private address.
    'endpoint' => 'https://yourapp.com/hooks/senddart',
    'events' => ['email.delivered', 'email.bounced', 'email.unsubscribed'],
]);
// $hook['signing_secret'] is shown ONCE — store it now.

$senddart->webhooks->list();
$senddart->webhooks->update($hook['id'], ['status' => 'disabled']);
$senddart->webhooks->rotate($hook['id']); // new signing_secret, revealed once

// A FAILED delivery throws `webhook_delivery_failed` (HTTP 422; replayEvent() too),
// with 'delivered' => false, 'status' (your endpoint's HTTP status, when it
// responded) and 'error' (e.g. 'lookup_failed') on getBody(). A disabled endpoint
// is a 422 validation_error. (Before 1.2.0 a failed test was a 200 with ok=false.)
try {
    $senddart->webhooks->test($hook['id']); // ['ok' => true, 'delivered' => true, 'status' => 200, …]
} catch (SendDartException $e) {
    if ($e->getName() !== 'webhook_delivery_failed') {
        throw $e;
    }
    error_log('test delivery failed: ' . ($e->getBody()['status'] ?? $e->getBody()['error'] ?? ''));
}

// What the endpoint was sent, and redelivery
$events = $senddart->webhooks->listEvents($hook['id'], ['status' => 'failed', 'type' => 'email.bounced']);
$eventId = $events['data'][0]['id'];
$senddart->webhooks->getEvent($hook['id'], $eventId);            // 'payload' = the body posted: type, created_at, data
$senddart->webhooks->listEventAttempts($hook['id'], $eventId);
$senddart->webhooks->replayEvent($hook['id'], $eventId);         // one attempt, now
```

Subscribable events: `email.sent`, `email.delivered`, `email.delivery_delayed`,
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
`inbox.draft.deleted`, `inbox.draft.sent`.
Anything else is rejected with a 422.

Verify a delivery's Svix-style signature in your endpoint (a pure local
HMAC-SHA256 computation — no HTTP request). Pass the EXACT raw request body:

```php
$payload = file_get_contents('php://input'); // do NOT re-serialize parsed JSON

$result = $senddart->webhooks->verify($payload, [
    'svix-id' => $_SERVER['HTTP_SVIX_ID'] ?? '',
    'svix-timestamp' => $_SERVER['HTTP_SVIX_TIMESTAMP'] ?? '',
    'svix-signature' => $_SERVER['HTTP_SVIX_SIGNATURE'] ?? '',
], $signingSecret);

if (!$result['valid']) {
    http_response_code(401); // $result['reason'] says why
}
```

Also available without a client: `SendDart\WebhookSignature::verify(...)`.

### Logs

```php
$senddart->logs->list(['limit' => 100, 'method' => 'POST', 'status' => 429]);
$senddart->logs->get($logId);
```

### Pagination

`list()` methods accept optional cursor pagination — `['limit' => …, 'after' => …, 'before' => …]` —
appended as a query string:

```php
$senddart->campaigns->list(['limit' => 25, 'after' => 'cursor_abc']);
```

`limit` must be an integer between 1 and 100 (default 20). `after` and `before`
are item ids and are mutually exclusive — passing both is a 422. Every list
response is `['object' => 'list', 'has_more' => bool, 'data' => [...]]`; there is
no total and no next cursor, so page forward with the last `data` item's `id` as
`after`. An unknown cursor returns an empty page, not an error.

`autoPaginate()` does that for you: it returns a lazy `Generator` that fetches
the next page only when the loop needs it.

```php
foreach ($senddart->autoPaginate([$senddart->campaigns, 'list'], ['limit' => 100]) as $campaign) {
    echo $campaign['id'];
}

// A closure for lists that need an id or a required filter:
$contacts = $senddart->autoPaginate(
    fn (array $page) => $senddart->contacts->list(['domain' => 'yourdomain.com'] + $page),
    ['limit' => 100],
);
```

It pages forward only (an `after` you pass is the starting cursor; `before` is
rejected), and an API error on any page is thrown from the loop.

The cursor is the last row's `id`, or its `email_id` for rows that have no id
of their own — so `autoPaginate([$senddart->polls, 'list'])` walks polls too. If
a page says `has_more` but gives nothing to continue from (no rows, or a last
row with neither key), the loop throws a `SendDartException` named
`pagination_error` instead of ending early with a partial list; a cursor that
repeats simply ends the walk.

Note that some list endpoints skip the 20-row default when you pass no
pagination params at all, returning everything up to a hard ceiling of **1,000
rows** instead — `domains`, `apiKeys`, `topics`, `campaigns`, `contacts`,
`contactProperties`, `segments`, `polls`, `segments->contacts()`,
`contacts->listSegments()`, `contacts->getTopics()` and
`emails->receiving->listAttachments()`. Do not read that as "the whole
collection": past 1,000 rows the response is truncated and `has_more` is
`true`, so page with `limit` + `after` rather than relying on one unpaginated
call. The other direction is just as uneven: `templates`, `webhooks`,
`audiences`, `automations`, `automations->runs()` and `events` always cap an
unpaginated call at 20.

### Idempotency

Pass an idempotency key to safely retry a send:

```php
$senddart->emails->send($payload, ['idempotencyKey' => 'order-123']);
$senddart->batch->send($payloads, ['idempotencyKey' => 'batch-2026-08-08']);
```

The key must be **1–255 characters**, measured after the server trims it — 255,
not 256. `SendDart\Client::IDEMPOTENCY_KEY_MAX_LENGTH` carries that number.
The SDK sends the key verbatim and lets the **server** be the authority: an
out-of-range key comes back as a 400 `invalid_idempotency_key`.

Replaying a key returns the original response; reusing it with a different
payload is a 409. The header is honoured by the **sends** — `emails->send()`,
`batch->send()` / `emails->batch()`, `emails->receiving->reply()` /
`->forward()`, `campaigns->test()`, and the inbox sends
`inboxes->threads->reply()` / `->forward()` and `inboxes->drafts->send()` — and
by `campaigns->create()`, `campaigns->createFollowup()`, `campaigns->send()`,
`campaigns->continueSending()` and `events->send()`, where a retry with the
same key gets the first answer back instead of a second campaign, follow-up,
send, resume or event. With a key, all of these calls are also retried
automatically after a generic 503; without one they are not. Do not rely on it
anywhere else: `events->create()`, for one, still accepts an `idempotencyKey`
option and forwards it, but the API ignores it there, so a retry creates a
second resource. De-duplicate on your side instead.

An empty `headers`, `variables` or `template['variables']` map on an email or
batch item is sent as the JSON object `{}`, as the API expects.

The option is spelled `idempotencyKey`; `idempotency_key` is accepted too, so a
mis-cased key is never dropped silently.

### Rate limits

Only the `/emails` SEND routes are rate limited: 30 requests per minute per IP.
Reads (`GET /emails`, `GET /emails/:id`, the `receiving` subtree and attachment
listings) are NOT subject to that cap — paging a large list no longer risks a
429. Capped responses carry
`RateLimit-Limit` / `RateLimit-Remaining` / `RateLimit-Reset` headers on success
too. `automations->createWithAi()` is separately limited to 20 requests per minute per
account. The default transport retries a rate-limit 429 or a 503 automatically
(honouring `Retry-After`) up to `maxRetries` times.

Not every 429 is a rate limit. Only `rate_limit_exceeded` is retried, plus
`reputation_limit_exceeded` when the response marks it `'retryable' => true`.
The quota and cap errors that share the status — `daily_quota_exceeded`,
`monthly_quota_exceeded`, `contact_limit_reached`, `automation_quota_exceeded`,
`ai_credits_exceeded`, `max_active_keys` — are thrown at once: waiting and
asking again cannot clear them. And when `Retry-After` is longer than 30
seconds the transport neither sleeps nor retries early; the exception is
thrown straight away with the wait on it:

```php
} catch (SendDartException $e) {
    $e->getRetryAfter(); // 120 — seconds the server asked for (null when it sent no Retry-After)
}
```

Resource methods return the plain decoded array, so the response headers are
on the client: `lastResponse()` holds the status and headers of the most recent
response (success or error; null before the first call), with a typed
`rateLimit()` helper. An exception carries its own headers too.

```php
$senddart->emails->send($payload);
$meta = $senddart->lastResponse();
$meta->status;                    // 200
$meta->header('ratelimit-limit'); // any header, case-insensitive
$rl = $meta->rateLimit();         // SendDart\RateLimit, or null when none were sent
$rl?->limit; $rl?->remaining; $rl?->reset; $rl?->retryAfter; // ints (seconds for reset/retryAfter)

try {
    $senddart->emails->send($payload);
} catch (SendDartException $e) {
    $e->getRateLimit()?->retryAfter; // a 429 that outlasted the automatic retries
    $e->getHeaders();                // ['ratelimit-remaining' => '0', …]
}
```

`lastResponse()` is per client and overwritten by every request (each page an
`autoPaginate()` loop fetches included), so read it straight after the call.

## Testing

The HTTP transport is swappable — pass any `SendDart\Transport\TransportInterface`
implementation as `'transport'` to fake responses in your tests. A real custom
transport must send the headers it is handed verbatim: the API rejects any
request without a non-empty `User-Agent` with a 403 before it even authenticates.
It may also return the response headers as an optional `'headers'` key (a
name => value map or raw `"Name: value"` lines) to feed `lastResponse()`; a
transport that omits it still works, with empty headers.

The SDK's own test suite (no framework needed) runs with:

```bash
php tests/run.php
```

## Documentation

Full docs: <https://www.senddart.com/docs>

## License

MIT

## Recovery and tracking contracts

Use a stable, unique operation key for each intended send, batch, reply,
forward, campaign test send, inbox reply/forward/draft send, campaign /
follow-up create, campaign send or continue, or event send. Keep the same key
and payload when recovering that operation. These are the supported idempotent
endpoints; `events->create()` does not implement this header. Existing calls
without options still work.

```php
$senddart->emails->receiving->reply($id, $reply, ['idempotencyKey' => 'reply-operation-1']);
$senddart->emails->receiving->forward($id, $forward, ['idempotencyKey' => 'forward-operation-1']);
$health = $senddart->domains->trackingHealth($domainId);
```

Automatic retries consider only 429/503. They stop on an original email `id`,
positive `sent_count`, nonempty `sent` or `reserved`, or `batch_incomplete`.
An ordinary rate limit (`rate_limit_exceeded`, or a `reputation_limit_exceeded`
marked retryable) can retry; a quota 429 never does. A generic 503 can retry a
read or a send with the same supported key. Other writes retry only documented
pre-processing rejections (`service_unavailable`, `sending_service_unavailable`,
`sending_configuration_unavailable`, `contacts_busy`, `contacts_timeout`).
A `Retry-After` above 30 seconds is not waited out: the exception is thrown
with the wait on `getRetryAfter()`. No network/body-read failure
(`network_error`), 409, 422, or other 5xx is retried automatically.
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
`none` — no tracking subdomain is set, so mail is sent untracked; older servers
answered `shared` instead), and `checked_at`. Tracking runs only through a
verified tracking subdomain, which a domain's `tracking_active` reports.
Configure custom tracking through the domain API and check health before
relying on it. A healthy endpoint cannot guarantee
an open event: recipients may block images, and coupon redemption alone is not
proof that the tracking pixel loaded. SDKs preserve supplied HTML/text and do
not infer opens or rewrite editor spacing.

Campaign cancellation also stops pending follow-ups for an already-sent
campaign while retaining its sent history. Permanent received-email deletion
acknowledges a durable cleanup request; attachment/object cleanup can finish
asynchronously. Retrying that deletion is safe; it cannot be undone after the
purge request is accepted.
