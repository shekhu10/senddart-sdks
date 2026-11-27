<?php

declare(strict_types=1);

namespace SendDart\Resources;

use SendDart\Client;

/**
 * Emails — send, list, retrieve, reschedule, cancel. Sub-resource:
 * `$senddart->emails->receiving` (inbound email).
 */
class Emails extends Resource
{
    /** Inbound (received) email sub-resource. */
    public readonly ReceivingEmails $receiving;

    public function __construct(Client $client)
    {
        parent::__construct($client);
        $this->receiving = new ReceivingEmails($client);
    }

    /**
     * Send a single email. POST /emails
     *
     * @param array $payload from (<=320 chars), to (1-50 recipients), subject,
     *                       html/text (ordinary links in BOTH are converted to
     *                       tracked redirects at send time; your stored content
     *                       is never modified), cc (<=50), bcc (<=50), reply_to,
     *                       preview_text (<=150 chars), headers, attachments
     *                       (each with 'filename' + 'content' base64 OR 'path'
     *                       URL; <=25MB decoded each, <=40MB decoded total),
     *                       scheduled_at (ISO 8601 or a relative phrase like
     *                       'in 1 min'; at most 30 days ahead), topic_id,
     *                       template_id, template, variables.
     *                       'tags' is NOT a supported field — sending it is a 422.
     * @param array $options 'idempotencyKey' (1-255 characters) to safely retry.
     */
    public function send(array $payload, array $options = []): array
    {
        return $this->client->request('POST', '/emails', self::emailObjects($payload), $options);
    }

    /**
     * Send up to 100 emails in one request. POST /emails/batch
     * (alias of `$senddart->batch->send()`).
     *
     * Batch items reject 'attachments' and 'scheduled_at' — send those
     * individually via `send()`.
     *
     * A batch is served one of two ways, chosen by SIZE alone, and BOTH are
     * success statuses — branch on the response, never on "no exception was
     * thrown":
     *  - 1-40 emails are sent INLINE (HTTP 200). The returned array has NO
     *    'queued' key at all — absent, never false. Every id in ['data'] has
     *    already been handed to the mail service.
     *  - 41-100 emails are QUEUED for the worker (HTTP 202). The array then
     *    also carries 'queued' => true and 'queued_count' (=== the number of
     *    ['data'] rows). The ids are real, but the emails are still
     *    'scheduled' and NOTHING has been transmitted yet; the worker sends
     *    them on its next tick. Test it with `$res['queued'] ?? false`.
     * A batch carrying an @test.senddart.com simulator recipient (in to, cc or
     * bcc) stays inline at any size.
     *
     * @param array $payloads A list of send-email payloads.
     * @param array $options  'idempotencyKey' (1-255 characters) to safely retry.
     * An inline batch that left some emails out (they could not be mailed at
     * all) still answers 200: 'data' holds the ones sent, in request order, and
     * 'errors' => [['index', 'name', 'message'], …] the rest. A batch that fails
     * part way throws, with getSent(), getSentCount(), getFailedIndex() and
     * getErrors() on the exception.
     *
     * @return array Always 'data'; plus 'queued' and 'queued_count' when queued,
     *               and 'errors' when some emails were left out.
     */
    public function batch(array $payloads, array $options = []): array
    {
        return $this->client->request('POST', '/emails/batch', self::batchObjects($payloads), $options);
    }

    /**
     * List sent emails (trimmed list items — no status/html/text/events, and
     * unset cc/bcc/reply_to come back as null rather than []). GET /emails
     *
     * @param array $params Cursor pagination (limit, after, before) plus
     *                      optional server-side filters: campaign_id,
     *                      automation_id, source ('individual' restricts to
     *                      all one-off sends, 'api' to one-off API-key sends,
     *                      'dashboard' to dashboard-composed mail; ignored
     *                      when campaign_id or automation_id is supplied),
     *                      domain_id, status (matched
     *                      case-insensitively against the item's last_event),
     *                      search (matches recipients, subject or sender;
     *                      'q' is accepted as an alias), folder ('outbox',
     *                      'sent', 'scheduled' or 'failed'; any other value
     *                      is a 422), engagement ('delivered', 'opened',
     *                      'clicked', 'replied', 'bounced' or 'complained'),
     *                      campaign_scope ('direct' = one-off sends only,
     *                      campaign mail excluded), created_after /
     *                      created_before (ISO 8601 date-times such as
     *                      '2026-01-31T00:00:00Z'; created_after must be
     *                      earlier than created_before, and a malformed value
     *                      is a 422 — named created_* because 'after' and
     *                      'before' are the cursors), statuses (a list or
     *                      comma list of bounced, canceled, clicked,
     *                      complained, delivered, delivery_delayed, failed,
     *                      opened, queued, replied, scheduled, sent,
     *                      suppressed — merged with status; an unknown one is
     *                      a 422), api_key_id (the key that sent it) and
     *                      query (alias of search).
     */
    public function list(array $params = []): array
    {
        return $this->client->request('GET', '/emails' . $this->listQuery($params, [
            'limit', 'after', 'before', 'campaign_id', 'automation_id', 'source', 'domain_id', 'status',
            'statuses', 'api_key_id', 'search', 'query', 'q', 'folder', 'engagement', 'campaign_scope',
            'created_after', 'created_before',
        ]));
    }

    /**
     * What happened to the account's email over a window of UTC days.
     * GET /emails/metrics
     *
     * @param array $params 'start_date' / 'end_date' (YYYY-MM-DD; default the
     *                      last 7 days, at most 92), 'dimensions' (list or
     *                      comma list of 'period', 'domain', 'campaign'),
     *                      'domain_id', 'campaign_id' (list or comma list).
     * @return array ['object' => 'list', 'start_date', 'end_date',
     *               'dimensions', 'data' => [['period'?, 'domain_id'?,
     *               'campaign_id'?, 'sent', 'delivered', 'delivery_delayed',
     *               'opened', 'clicked', 'bounced', 'complained', 'failed']]]
     */
    public function metrics(array $params = []): array
    {
        return $this->client->request('GET', '/emails/metrics' . $this->listQuery(
            $params,
            ['start_date', 'end_date', 'dimensions', 'domain_id', 'campaign_id', 'broadcast_id']
        ));
    }

    /**
     * Create a public, read-only link to one sent email, valid 48 hours (a new
     * link revokes the previous one; the URL is only in this answer). Needs
     * write access. POST /emails/:id/share
     *
     * @return array{object: 'email_share', email_id: string, url: string, expires_at: string}
     */
    public function share(string $id): array
    {
        return $this->client->request('POST', '/emails/' . Client::e($id) . '/share');
    }

    /**
     * Per-source send metrics — one row per campaign and automation, plus one
     * 'api' row (one-off API-key sends) and one 'individual' row
     * (dashboard-composed one-offs); id/name/subject/status are null for the
     * 'api' and 'individual' rows. Not paginated. GET /emails/sources
     */
    public function sources(): array
    {
        return $this->client->request('GET', '/emails/sources');
    }

    /** Retrieve a sent email and its events. GET /emails/:id */
    public function get(string $id): array
    {
        return $this->client->request('GET', '/emails/' . Client::e($id));
    }

    /** List a sent email's attachments. GET /emails/:id/attachments */
    public function listAttachments(string $id): array
    {
        return $this->client->request('GET', '/emails/' . Client::e($id) . '/attachments');
    }

    /** Retrieve one attachment of a sent email (metadata + download_url). GET /emails/:id/attachments/:attachmentId */
    public function getAttachment(string $id, string $attachmentId): array
    {
        return $this->client->request(
            'GET',
            '/emails/' . Client::e($id) . '/attachments/' . Client::e($attachmentId)
        );
    }

    /**
     * Reschedule a scheduled email. PATCH /emails/:id
     *
     * @param array $payload ['scheduled_at' => ISO 8601 timestamp or a relative
     *                       phrase like 'in 1 min'; must be in the future and
     *                       at most 30 days ahead]
     */
    public function update(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/emails/' . Client::e($id), $payload);
    }

    /** Cancel a scheduled email. POST /emails/:id/cancel */
    public function cancel(string $id): array
    {
        return $this->client->request('POST', '/emails/' . Client::e($id) . '/cancel');
    }
}
