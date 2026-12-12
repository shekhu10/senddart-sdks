<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * Campaigns — bulk sends to a domain's contact pool (or a segment of it).
 * DOMAIN-FIRST: 'domain' is REQUIRED on create and picks the contact pool the
 * campaign targets (orthogonal to 'from', which may be a different verified
 * domain).
 */
class Campaigns extends Resource
{
    /**
     * Create a campaign. POST /campaigns
     *
     * @param array $payload domain (REQUIRED), from, subject, html/text,
     *                       reply_to, preview_text, name, segment_id, topic_id,
     *                       recurrence, recurrence_every, ab_test, followups,
     *                       list_to, unsubscribe_policy, send, scheduled_at,
     *                       schedule_timezone (IANA zone the schedule + daily
     *                       batching are evaluated in), daily_batch_size (max
     *                       recipients per batch-day, 1-100000).
     * @param array $options 'idempotencyKey' (1-255 characters; optional) so a
     *                       retried create with the same key cannot create — or,
     *                       with 'send' => true, send — a second campaign.
     */
    public function create(array $payload, array $options = []): array
    {
        return $this->client->request('POST', '/campaigns', $payload, $options);
    }

    /**
     * Retrieve a campaign (includes statistics and 'updated_at'). GET /campaigns/:id
     *
     * ['followups'] lists every follow-up with its 'mode'. 'manual' / 'auto'
     * ones were added with {@see createFollowup()} and are the only ones
     * {@see getFollowup()}, {@see updateFollowup()} and {@see removeFollowup()}
     * can address. A 'legacy' one was created inline (the 'followups' field of
     * create/update) and answers 404 there — replace those through
     * update($id, ['followups' => [...]]) instead.
     */
    public function get(string $id): array
    {
        return $this->client->request('GET', '/campaigns/' . $this->client->pathSegment($id));
    }

    /**
     * List campaigns (rows carry 'updated_at'). GET /campaigns
     *
     * @param array $params Cursor pagination: limit, after, before.
     */
    public function list(array $params = []): array
    {
        return $this->client->request('GET', '/campaigns' . $this->paginationQuery($params));
    }

    /**
     * Update a campaign. PATCH /campaigns/:id
     *
     * A rename (a payload of only ['name' => …]) is accepted in any status;
     * every other change is still draft-only.
     *
     * @param array $payload The create-side fields plus followups (replace
     *                       pending follow-ups; [] clears), list_to (bool),
     *                       unsubscribe_policy ('account'|'domain'|'ignore'),
     *                       schedule_timezone (IANA zone; null clears), and
     *                       daily_batch_size (1-100000; null clears).
     */
    public function update(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/campaigns/' . $this->client->pathSegment($id), $payload);
    }

    /**
     * Send now, or schedule with ['scheduled_at' => …]. An optional
     * 'schedule_timezone' (IANA name) is persisted onto the campaign so daily
     * batching evaluates batch-days in that zone. POST /campaigns/:id/send
     *
     * Pass 'recipient_limit' (int, 1-100000) to send a manual batch: only that
     * many of the recipients not mailed yet, now or at 'scheduled_at'. Repeat
     * it to work through the audience batch by batch (a 'sent' campaign
     * accepts another batch; {@see batches()} shows the history). Not
     * available on A/B or recurring campaigns.
     *
     * @param array $payload ['scheduled_at' => …, 'schedule_timezone' => …,
     *                       'recipient_limit' => 1-100000]
     * @param array $options 'idempotencyKey' (1-255 characters; optional) so a
     *                       retried send with the same key and payload gets the
     *                       first answer back — it cannot send the NEXT batch.
     *                       Without a key, read {@see batches()} after a
     *                       timeout before calling again.
     *
     * @return array{id: string, status?: 'queued'|'scheduled', scheduled_at?: ?string,
     *               recipients?: int, batch_id?: string, selected_count?: int}
     *               'id' always; the others as the API reports them — 'status'
     *               ('scheduled' for a future 'scheduled_at'), 'scheduled_at'
     *               (null unless scheduled), 'recipients' (how many this send
     *               covers) and, for a manual batch, 'batch_id' and
     *               'selected_count'. Read them with ?? since an older server
     *               may answer only the id.
     */
    public function send(string $id, array $payload = [], array $options = []): array
    {
        return $this->client->request('POST', '/campaigns/' . $this->client->pathSegment($id) . '/send', $payload, $options);
    }

    /**
     * Stop a campaign's remaining work. POST /campaigns/:id/cancel
     *
     * Accepted only on 'scheduled', 'recurring', 'paused' and 'queued'; any
     * other status is a validation_error. The resulting status depends on how
     * far the send got, so read ['status'] rather than assuming:
     *  - 'scheduled' / 'recurring' / 'paused' → back to 'draft': the pending
     *    job (next occurrence included) is dropped and the campaign can be
     *    edited and sent again.
     *  - 'queued' (already fanning out) → 'canceled', which is TERMINAL. Part
     *    of the audience has been mailed and those copies cannot be recalled;
     *    what this stops is every remaining recipient — for a staggered
     *    campaign, every future batch-day. A canceled campaign can NOT be
     *    re-sent.
     */
    public function cancel(string $id): array
    {
        return $this->client->request('POST', '/campaigns/' . $this->client->pathSegment($id) . '/cancel');
    }

    /** Per-campaign analytics (counts, engagement rates, top 50 links). GET /campaigns/:id/stats */
    public function stats(string $id): array
    {
        return $this->client->request('GET', '/campaigns/' . $this->client->pathSegment($id) . '/stats');
    }

    /**
     * Who opened, clicked and replied — the per-contact rows behind
     * {@see stats()}. Not paginated; each list is capped at 500 rows.
     * GET /campaigns/:id/engagement
     */
    public function engagement(string $id): array
    {
        return $this->client->request('GET', '/campaigns/' . $this->client->pathSegment($id) . '/engagement');
    }

    /** A/B winner evaluation for an A/B campaign. GET /campaigns/:id/ab */
    public function ab(string $id): array
    {
        return $this->client->request('GET', '/campaigns/' . $this->client->pathSegment($id) . '/ab');
    }

    /**
     * Copy a campaign (any status) into a new DRAFT, follow-up rules
     * included. POST /campaigns/:id/duplicate
     *
     * @return array{object: 'campaign', id: string, name: string}
     */
    public function duplicate(string $id): array
    {
        return $this->client->request('POST', '/campaigns/' . $this->client->pathSegment($id) . '/duplicate');
    }

    /**
     * Send the campaign's SAVED content as one ordinary test email (send
     * scope). The subject is prefixed '[Test] ', merge tags render with
     * sample/fallback values, and the campaign's status is not changed.
     * POST /campaigns/:id/test
     *
     * @param array $payload ['to' => 1-5 addresses, as a list or one
     *                       comma-separated string]
     * @param array $options 'idempotencyKey' (1-255 characters) so a retried
     *                       call cannot send the test twice.
     *
     * @return array{object: 'email', id: string, to: list<string>}
     */
    public function test(string $id, array $payload, array $options = []): array
    {
        return $this->client->request('POST', '/campaigns/' . $this->client->pathSegment($id) . '/test', $payload, $options);
    }

    /**
     * Save the campaign's content as a new DRAFT template. A campaign with no
     * content is a 422 validation_error. POST /campaigns/:id/template
     *
     * @return array{object: 'template', id: string, name: string}
     */
    public function saveAsTemplate(string $id): array
    {
        return $this->client->request('POST', '/campaigns/' . $this->client->pathSegment($id) . '/template');
    }

    /**
     * Resume a campaign in status 'paused' (stopped by a reputation or limit
     * pause) once the server's checks pass (send scope).
     * POST /campaigns/:id/continue
     *
     * Errors: 409 validation_error when it is not paused, changed meanwhile or
     * has nothing left to send; 429 daily_quota_exceeded or a plan-limit
     * name; a reputation-gate name when sending is still held.
     *
     * Named continueSending because `continue` is a reserved word.
     *
     * @param array $options 'idempotencyKey' (1-255 characters; optional) so a
     *                       retry with the same key gets the first answer back
     *                       instead of resuming twice.
     *
     * @return array{id: string, status: 'queued', remaining: int}
     */
    public function continueSending(string $id, array $options = []): array
    {
        return $this->client->request('POST', '/campaigns/' . $this->client->pathSegment($id) . '/continue', null, $options);
    }

    /**
     * The campaign's recipients that bounced: a count, up to 25 sample
     * addresses, and a 'version' (64 hex chars) to hand to
     * {@see removeBouncedContacts()}. GET /campaigns/:id/bounced-contacts
     *
     * @return array{count: int, sample: list<string>, version: string}
     */
    public function bouncedContacts(string $id): array
    {
        return $this->client->request('GET', '/campaigns/' . $this->client->pathSegment($id) . '/bounced-contacts');
    }

    /**
     * Remove the bounced contacts reported by {@see bouncedContacts()}.
     * POST /campaigns/:id/bounced-contacts
     *
     * A 409 validation_error means the list changed since that read — fetch
     * it again and retry with the new version. A version that is not 64 hex
     * characters is a 422.
     *
     * @param array $payload ['version' => the 'version' from bouncedContacts()]
     *
     * @return array{removed: int}
     */
    public function removeBouncedContacts(string $id, array $payload): array
    {
        return $this->client->request('POST', '/campaigns/' . $this->client->pathSegment($id) . '/bounced-contacts', $payload);
    }

    /**
     * Daily-batch progress for a staggered campaign: what is left, whether a
     * batch can be sent now, and the batch history (newest first, up to 100).
     * NOT a paginated list — there is no 'object'/'has_more'.
     * GET /campaigns/:id/batches
     *
     * @return array{
     *     remaining_count: int, current_batch_id: ?string, can_send: bool,
     *     history_complete: bool, in_progress: bool,
     *     data: list<array{id: string, requested_count: int, selected_count: int,
     *                      created_at: string, attempted_count: int,
     *                      sent_count: int, failed_count: int}>
     * }
     */
    public function batches(string $id): array
    {
        return $this->client->request('GET', '/campaigns/' . $this->client->pathSegment($id) . '/batches');
    }

    /**
     * Add a follow-up to a campaign that is 'sending' or 'sent' (write + send
     * scope; at most 5 active follow-ups, else 422).
     * POST /campaigns/:id/followups
     *
     * @param array $payload ['condition' => 'delivered'|'opened'|'clicked'|'replied',
     *                       'delay_days' => 0-7, 'delay_hours' => 0-23,
     *                       'html' => REQUIRED,
     *                       'subject' => omitted or '' reuses the campaign subject,
     *                       'auto_followup' => bool]
     * @param array $options 'idempotencyKey' (1-255 characters; optional) so a
     *                       retried create with the same key cannot create or
     *                       send a second follow-up.
     *
     * These follow-ups ('mode' 'manual' or 'auto') are the ones the
     * get/update/removeFollowup methods address; one created inline with the
     * campaign ('mode' 'legacy') is not — see {@see get()}.
     *
     * @return array{object: 'campaign_followup', id: string, recipients: int}
     */
    public function createFollowup(string $id, array $payload, array $options = []): array
    {
        return $this->client->request('POST', '/campaigns/' . $this->client->pathSegment($id) . '/followups', $payload, $options);
    }

    /**
     * Retrieve one follow-up. GET /campaigns/:id/followups/:followupId
     *
     * @return array{
     *     object: 'campaign_followup', id: string, condition: string,
     *     delay: ?string, subject: ?string, html: string, status: string,
     *     run_at: ?string, sent_count: int, created_at: string, updated_at: string,
     *     mode: 'manual'|'auto', auto_followup: bool, delay_days: int,
     *     delay_hours: int, content_version: int, active: bool,
     *     delivery_counts: array{pending: int, sending: int, sent: int, failed: int, canceled: int}
     * }
     */
    public function getFollowup(string $id, string $followupId): array
    {
        return $this->client->request(
            'GET',
            '/campaigns/' . $this->client->pathSegment($id) . '/followups/' . $this->client->pathSegment($followupId)
        );
    }

    /**
     * Replace a follow-up. The body is validated exactly like
     * {@see createFollowup()}, so send every required field again.
     * PATCH /campaigns/:id/followups/:followupId
     *
     * @param array $payload The full createFollowup() payload, plus
     *                       'resend_previously_sent' => bool.
     *
     * @return array{object: 'campaign_followup', id: string, recipients: int}
     */
    public function updateFollowup(string $id, string $followupId, array $payload): array
    {
        return $this->client->request(
            'PATCH',
            '/campaigns/' . $this->client->pathSegment($id) . '/followups/' . $this->client->pathSegment($followupId),
            $payload
        );
    }

    /**
     * Cancel a follow-up (it is kept, not hard-deleted, so the answer is
     * ['canceled' => true], not ['deleted' => true]).
     * DELETE /campaigns/:id/followups/:followupId
     *
     * @return array{object: 'campaign_followup', id: string, canceled: true}
     */
    public function removeFollowup(string $id, string $followupId): array
    {
        return $this->client->request(
            'DELETE',
            '/campaigns/' . $this->client->pathSegment($id) . '/followups/' . $this->client->pathSegment($followupId)
        );
    }

    /**
     * Send a 'failed' follow-up again, once its 'failure_reason' is fixed, to
     * the recipients it has not reached (nobody gets it twice). Works for
     * inline and managed follow-ups; write + send scope. A 409
     * validation_error when it is not failed, nothing is left, or the campaign
     * can no longer send follow-ups; 422 when the From domain is not verified
     * or it needs opens with open tracking off. Takes no idempotency key:
     * after a timeout, check get() before calling again.
     * POST /campaigns/:id/followups/:followupId/retry
     *
     * @return array{object: 'campaign_followup', id: string, status: string}
     */
    public function retryFollowup(string $id, string $followupId): array
    {
        return $this->client->request(
            'POST',
            '/campaigns/' . $this->client->pathSegment($id) . '/followups/' . $this->client->pathSegment($followupId) . '/retry'
        );
    }

    /**
     * One page of the people the campaign went to, optionally only one
     * outcome. Marketing analytics: paid marketing plans only.
     * GET /campaigns/:id/recipients
     *
     * @param array $params 'type' ('delivered', 'opened', 'clicked',
     *                      'bounced', 'complained', 'failed', 'suppressed'),
     *                      'limit' (1-100, default 20), 'after' (the last
     *                      row's 'id').
     * @return array ['object' => 'list', 'has_more', 'data' => [['object' =>
     *               'campaign_recipient', 'id', 'email', 'contact_id',
     *               'status', 'sent_at', 'opened_at', 'clicked_at',
     *               'open_count', 'click_count']]]
     */
    public function recipients(string $id, array $params = []): array
    {
        return $this->client->request(
            'GET',
            '/campaigns/' . $this->client->pathSegment($id) . '/recipients' . $this->listQuery($params, ['type', 'limit', 'after'])
        );
    }

    /**
     * Every tracked link with its click total, most-clicked first. Marketing
     * analytics: paid marketing plans only. GET /campaigns/:id/clicked-links
     *
     * @param array $params 'limit' (1-100, default 50).
     * @return array ['object' => 'list', 'data' => [['object' => 'campaign_link', 'url', 'clicks']]]
     */
    public function clickedLinks(string $id, array $params = []): array
    {
        return $this->client->request(
            'GET',
            '/campaigns/' . $this->client->pathSegment($id) . '/clicked-links' . $this->listQuery($params, ['limit'])
        );
    }

    /** Delete a campaign. DELETE /campaigns/:id */
    public function remove(string $id): array
    {
        return $this->client->request('DELETE', '/campaigns/' . $this->client->pathSegment($id));
    }
}
