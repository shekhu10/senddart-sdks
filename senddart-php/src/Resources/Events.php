<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * Custom events — the triggers for automations.
 */
class Events extends Resource
{
    /**
     * Send a custom event that automations can trigger on. POST /events/send
     *
     * DOMAIN-FIRST: 'domain' is REQUIRED — only automations belonging to that
     * domain are triggered, and contacts auto-created by the event land in the
     * domain's own contact pool.
     *
     * @param array $payload ['event' => name ('name' accepted as an alias),
     *                       'domain' => REQUIRED,
     *                       'contact_id' => … OR 'email' => …,
     *                       'payload' => [ … ] ('data' accepted as an alias)]
     * @param array $options 'idempotencyKey' (1-255 characters; optional) so a
     *                       retry with the same key and payload gets the first
     *                       answer back instead of a SECOND event that could
     *                       enroll the contact twice. Without a key, a retry
     *                       records the event again.
     *
     * An empty 'payload' => [] (or 'data' => []) is sent as the JSON object {}.
     *
     * @return array{object: 'event', id: string, event: string, contact_id: string,
     *               enrolled: int, run_limit_reached: bool}
     *               The event is always recorded; 'run_limit_reached' => true
     *               means the plan's automation-run limit kept the contact out
     *               of at least one NEW enrolment (no longer a 429).
     */
    public function send(array $payload, array $options = []): array
    {
        return $this->client->request('POST', '/events/send', self::emptyAsObject($payload, 'payload', 'data'), $options);
    }

    /**
     * Create a custom-event definition (name + optional payload schema).
     * Event names may not start with the reserved 'senddart:' prefix.
     * POST /events
     *
     * @param array $payload ['name' => …, 'schema' => ['key' => 'string'|'number'|'boolean'|'date', …]]
     * @param array $options Per-request options. 'idempotencyKey' is forwarded
     *                       but the API ignores it here (only {@see send()}
     *                       honours one). A duplicate event name is already a
     *                       422 validation_error.
     */
    public function create(array $payload, array $options = []): array
    {
        return $this->client->request('POST', '/events', self::emptyAsObject($payload, 'schema'), $options);
    }

    /**
     * List custom-event definitions. GET /events
     *
     * @param array $params Cursor pagination: limit, after, before.
     */
    public function list(array $params = []): array
    {
        return $this->client->request('GET', '/events' . $this->paginationQuery($params));
    }

    /**
     * Retrieve one custom-event definition by its id OR its name.
     * GET /events/:id
     *
     * @return array{object: 'event', id: string, name: string, schema: ?array, created_at: string, updated_at: string}
     */
    public function get(string $idOrName): array
    {
        return $this->client->request('GET', '/events/' . $this->client->pathSegment($idOrName));
    }

    /**
     * Update a custom-event definition's payload schema. PATCH /events/:id
     *
     * An event's name is immutable (automations reference it) — sending 'name'
     * is a 422. Pass ['schema' => null] to clear the schema (an empty
     * ['schema' => []] is sent as {}, a schema with no keys).
     *
     * @param array $payload ['schema' => ['key' => 'string'|'number'|'boolean'|'date', …] | null]
     */
    public function update(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/events/' . $this->client->pathSegment($id), self::emptyAsObject($payload, 'schema'));
    }

    /** Delete a custom-event definition. DELETE /events/:id */
    public function remove(string $id): array
    {
        return $this->client->request('DELETE', '/events/' . $this->client->pathSegment($id));
    }
}
