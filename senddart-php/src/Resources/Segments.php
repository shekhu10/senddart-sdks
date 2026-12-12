<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * Segments. DOMAIN-FIRST: 'domain' is REQUIRED on create and list — segment
 * names are unique within a domain (reusable across domains), and every domain
 * carries an auto-created "General" (all contacts) segment.
 */
class Segments extends Resource
{
    /**
     * Create a segment on a sending domain. POST /segments
     *
     * @param array $payload ['domain' => REQUIRED, 'name' => …,
     *                       'filter' => ['status' => 'all'|'subscribed'|'unsubscribed'|'members_only',
     *                                    'email_contains' => …,
     *                                    'property_filters' => [['key' => …, 'operator' => 'eq'|'contains'|'exists', 'value' => …], …],
     *                                    'engagement' => ['event' => 'opened'|'not_opened'|'clicked'|'not_clicked',
     *                                                     'campaign_id' => …]]]
     *                       Every filter field is also accepted at the top
     *                       level; a nested one wins.
     */
    public function create(array $payload): array
    {
        return $this->client->request('POST', '/segments', $payload);
    }

    /** Retrieve a segment. GET /segments/:id */
    public function get(string $id): array
    {
        return $this->client->request('GET', '/segments/' . $this->client->pathSegment($id));
    }

    /**
     * List a domain's segments ('domain' is REQUIRED; includes its
     * auto-created "General" segment). GET /segments?domain=…
     *
     * @param array $params ['domain' => REQUIRED, 'limit' => …, 'after' => …, 'before' => …]
     */
    public function list(array $params): array
    {
        return $this->client->request('GET', '/segments' . $this->paginationQuery($params, ['domain']));
    }

    /**
     * Preview the contacts a segment currently resolves to (filter matches plus
     * explicit memberships). GET /segments/:id/contacts
     *
     * @param array $params Optional cursor pagination (limit, after, before).
     *                      With no params the preview comes back in ONE page
     *                      rather than a 20-row one, but it is still capped at
     *                      1000 contacts — a segment can easily resolve to
     *                      more, so page with 'after' while 'has_more' is true
     *                      instead of treating the first response as the whole
     *                      segment.
     */
    public function contacts(string $id, array $params = []): array
    {
        return $this->client->request(
            'GET',
            '/segments/' . $this->client->pathSegment($id) . '/contacts' . $this->paginationQuery($params)
        );
    }

    /**
     * Update a segment. A segment's domain cannot change — passing 'domain'
     * (or 'audience_id') at all is a 422. PATCH /segments/:id
     */
    public function update(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/segments/' . $this->client->pathSegment($id), $payload);
    }

    /**
     * Move contacts from this segment to another one on the same domain.
     * POST /segments/:id/move
     *
     * Pass exactly one of 'contact_id' (one contact) or 'all' => true (every
     * member). 'preview' => true reports the count without moving anything;
     * send that count back as 'expected_count' to have the move refused
     * (409) if the segment changed in between.
     *
     * Errors: 422 validation_error (bad input or incompatible segment rules),
     * 404, 409 (source changed / expected_count mismatch), 503
     * application_error while the segment is busy — retry.
     *
     * @param array $payload ['destination_id' => REQUIRED, 'contact_id' => … | 'all' => true,
     *                       'preview' => bool, 'expected_count' => int >= 0]
     *
     * @return array{source_id: string, destination_id: string, source_name: string,
     *               destination_name: string, count: int, preview: bool, moved: int}
     */
    public function move(string $id, array $payload): array
    {
        return $this->client->request('POST', '/segments/' . $this->client->pathSegment($id) . '/move', $payload);
    }

    /** Delete a segment. DELETE /segments/:id */
    public function remove(string $id): array
    {
        return $this->client->request('DELETE', '/segments/' . $this->client->pathSegment($id));
    }
}
