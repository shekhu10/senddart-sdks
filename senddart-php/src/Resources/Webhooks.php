<?php

declare(strict_types=1);

namespace SendDart\Resources;

use SendDart\Client;
use SendDart\WebhookSignature;

/**
 * Webhooks — endpoint management plus a local signature verify helper.
 */
class Webhooks extends Resource
{
    /**
     * Create a webhook. POST /webhooks
     * The plaintext 'signing_secret' is returned ONCE, only here.
     *
     * @param array $payload ['endpoint' => URL, 'events' => ['email.delivered', …],
     *                       'secret' => optional caller-supplied signing secret]
     */
    public function create(array $payload): array
    {
        return $this->client->request('POST', '/webhooks', $payload);
    }

    /** Retrieve a webhook. GET /webhooks/:id */
    public function get(string $id): array
    {
        return $this->client->request('GET', '/webhooks/' . Client::e($id));
    }

    /**
     * List webhooks. GET /webhooks
     *
     * @param array $params Cursor pagination: limit, after, before.
     */
    public function list(array $params = []): array
    {
        return $this->client->request('GET', '/webhooks' . $this->paginationQuery($params));
    }

    /**
     * Update a webhook (endpoint/events/status). PATCH /webhooks/:id
     * Returns the slim ack ['object' => 'webhook', 'id' => …].
     */
    public function update(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/webhooks/' . Client::e($id), $payload);
    }

    /**
     * Rotate the signing secret. The new plaintext 'signing_secret' is returned
     * ONCE (reveal-once); the old secret stops verifying immediately.
     * POST /webhooks/:id/rotate
     */
    public function rotate(string $id): array
    {
        return $this->client->request('POST', '/webhooks/' . Client::e($id) . '/rotate');
    }

    /**
     * Send a synchronous test delivery and return the endpoint's live result.
     * POST /webhooks/:id/test
     *
     * A FAILED delivery is still HTTP 200, so this does NOT throw when your
     * endpoint rejects the test — the outcome is `ok`:
     *
     *     $result = $mb->webhooks->test($id);
     *     if (!$result['ok']) {
     *         error_log("test delivery failed: {$result['error']}");
     *     }
     *
     * `status` is your endpoint's HTTP status when it responded at all;
     * `error` says why the delivery failed (e.g. 'lookup_failed',
     * 'webhook missing or disabled'). It is a single attempt — no retries are
     * scheduled.
     *
     * @return array{object: string, id: string, ok: bool, status?: int, error?: string}
     */
    public function test(string $id): array
    {
        return $this->client->request('POST', '/webhooks/' . Client::e($id) . '/test');
    }

    /** Delete a webhook. DELETE /webhooks/:id */
    public function remove(string $id): array
    {
        return $this->client->request('DELETE', '/webhooks/' . Client::e($id));
    }

    /**
     * What this endpoint was sent, newest first — one event per message id:
     * ['object' => 'webhook_event', 'id' => 'msg_…', 'webhook_id', 'type',
     * 'status' ('delivered' | 'failed' | 'retrying'), 'attempts',
     * 'response_status', 'error', 'created_at', 'last_attempt_at'].
     * GET /webhooks/:id/events
     *
     * @param array $params 'status', 'type' (an event name); paging 'limit'
     *                      (1-100, default 20) and 'after' (no 'before').
     */
    public function listEvents(string $id, array $params = []): array
    {
        return $this->client->request(
            'GET',
            '/webhooks/' . Client::e($id) . '/events' . $this->listQuery($params, ['limit', 'after', 'status', 'type'])
        );
    }

    /** One event, with the 'payload' that was sent. GET /webhooks/:id/events/:eventId */
    public function getEvent(string $id, string $eventId): array
    {
        return $this->client->request('GET', '/webhooks/' . Client::e($id) . '/events/' . Client::e($eventId));
    }

    /**
     * Every try at delivering one event, oldest first: ['object' =>
     * 'webhook_event_attempt', 'id', 'event_id', 'attempt', 'status'
     * ('succeeded' | 'failed'), 'response_status', 'error', 'created_at'].
     * GET /webhooks/:id/events/:eventId/attempts
     */
    public function listEventAttempts(string $id, string $eventId): array
    {
        return $this->client->request('GET', '/webhooks/' . Client::e($id) . '/events/' . Client::e($eventId) . '/attempts');
    }

    /**
     * Send one event again now (same payload and message id, one attempt, no
     * automatic retries). Needs write access. A disabled endpoint, one no
     * longer listening for the type, or a test event is a 422
     * validation_error. POST /webhooks/:id/events/:eventId/replay
     *
     * @return array ['object' => 'webhook_event_replay', 'id', 'attempt', 'event']
     */
    public function replayEvent(string $id, string $eventId): array
    {
        return $this->client->request('POST', '/webhooks/' . Client::e($id) . '/events/' . Client::e($eventId) . '/replay');
    }

    /**
     * Verify a webhook delivery's Svix-style signature against your endpoint's
     * signing secret (`{id}.{timestamp}.{body}` → base64 HMAC-SHA256, tagged
     * `v1,`). A pure local computation — makes no HTTP request.
     *
     * `$payload` MUST be the exact raw request body string the server sent.
     * See {@see WebhookSignature::verify()} for details.
     *
     * @return array{valid: bool, reason?: string}
     */
    public function verify(string $payload, array $headers, string $secret, array $options = []): array
    {
        return WebhookSignature::verify($payload, $headers, $secret, $options);
    }
}
