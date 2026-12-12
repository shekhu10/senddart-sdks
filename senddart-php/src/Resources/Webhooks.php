<?php

declare(strict_types=1);

namespace SendDart\Resources;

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
        return $this->client->request('GET', '/webhooks/' . $this->client->pathSegment($id));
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
        return $this->client->request('PATCH', '/webhooks/' . $this->client->pathSegment($id), $payload);
    }

    /**
     * Rotate the signing secret. The new plaintext 'signing_secret' is returned
     * ONCE (reveal-once); the old secret stops verifying immediately.
     * POST /webhooks/:id/rotate
     */
    public function rotate(string $id): array
    {
        return $this->client->request('POST', '/webhooks/' . $this->client->pathSegment($id) . '/rotate');
    }

    /**
     * Send a synchronous test delivery and return the endpoint's live result.
     * POST /webhooks/:id/test
     *
     * Returns the result when your endpoint accepted the test. When the
     * delivery FAILED the API answers 422 and this THROWS a
     * {@see \SendDart\Exceptions\SendDartException} named
     * `webhook_delivery_failed`, with the attempt's fields on getBody():
     * 'delivered' => false, 'status' (your endpoint's HTTP status when it
     * responded at all) and 'error' (e.g. 'lookup_failed'):
     *
     *     try {
     *         $mb->webhooks->test($id);
     *     } catch (SendDartException $e) {
     *         if ($e->getName() !== 'webhook_delivery_failed') throw $e;
     *         error_log('test delivery failed: ' . ($e->getBody()['status'] ?? $e->getBody()['error'] ?? ''));
     *     }
     *
     * A disabled endpoint is a 422 validation_error (nothing was sent). It is
     * a single attempt — no retries are scheduled.
     *
     * @return array{object: string, id: string, ok: true, delivered: true, status?: int}
     */
    public function test(string $id): array
    {
        return $this->client->request('POST', '/webhooks/' . $this->client->pathSegment($id) . '/test');
    }

    /** Delete a webhook. DELETE /webhooks/:id */
    public function remove(string $id): array
    {
        return $this->client->request('DELETE', '/webhooks/' . $this->client->pathSegment($id));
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
            '/webhooks/' . $this->client->pathSegment($id) . '/events' . $this->listQuery($params, ['limit', 'after', 'status', 'type'])
        );
    }

    /**
     * One event, with the 'payload' that was sent: the full JSON body your
     * endpoint received, ['type', 'created_at', 'data']. GET /webhooks/:id/events/:eventId
     */
    public function getEvent(string $id, string $eventId): array
    {
        return $this->client->request('GET', '/webhooks/' . $this->client->pathSegment($id) . '/events/' . $this->client->pathSegment($eventId));
    }

    /**
     * Every try at delivering one event, oldest first: ['object' =>
     * 'webhook_event_attempt', 'id', 'event_id', 'attempt', 'status'
     * ('succeeded' | 'failed'), 'response_status', 'error', 'created_at'].
     * GET /webhooks/:id/events/:eventId/attempts
     */
    public function listEventAttempts(string $id, string $eventId): array
    {
        return $this->client->request('GET', '/webhooks/' . $this->client->pathSegment($id) . '/events/' . $this->client->pathSegment($eventId) . '/attempts');
    }

    /**
     * Send one event again now (same payload and message id, one attempt, no
     * automatic retries). Needs write access. A replay whose delivery FAILED
     * throws `webhook_delivery_failed` (422) with the same fields on
     * getBody() ('delivered' => false, 'attempt', 'event'). A disabled
     * endpoint, one no longer listening for the type, or a test event is a 422
     * validation_error. POST /webhooks/:id/events/:eventId/replay
     *
     * @return array ['object' => 'webhook_event_replay', 'id', 'delivered' => true, 'attempt', 'event']
     */
    public function replayEvent(string $id, string $eventId): array
    {
        return $this->client->request('POST', '/webhooks/' . $this->client->pathSegment($id) . '/events/' . $this->client->pathSegment($eventId) . '/replay');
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
