<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * API keys — `$senddart->apiKeys`.
 *
 * Creating, updating and revoking a key needs a FULL-ACCESS key (or a
 * signed-in dashboard session): a sending-only key is refused with
 * 401 `restricted_api_key`, so a leaked sending key cannot mint itself a
 * full-access one.
 */
class ApiKeys extends Resource
{
    /**
     * Create a key. POST /api-keys
     *
     * @param array $payload 'name' (required, at most 50 characters),
     *                       'permission' ('full_access' default |
     *                       'sending_access'), 'domain_id' / 'domain_ids' (a
     *                       restriction, sending_access keys only).
     * @return array{id: string, object: 'api_key', token: string, domain_id: ?string, domain_ids: ?list<string>}
     *               'token' is the secret, shown ONCE.
     */
    public function create(array $payload): array
    {
        return $this->client->request('POST', '/api-keys', $payload);
    }

    /**
     * List API keys (non-secret display prefixes only; revoked keys are
     * excluded). GET /api-keys
     *
     * Each row also carries 'total_uses' (int, requests the key has
     * authenticated) and 'created_by' (the creator's email, or null when not
     * recorded).
     *
     * @param array $params Optional cursor pagination (limit, after, before).
     *                      With no params the endpoint answers in ONE page
     *                      instead of a 20-row one, but it is still capped at
     *                      1000 rows and reports the truncation as
     *                      'has_more' => true.
     */
    public function list(array $params = []): array
    {
        return $this->client->request('GET', '/api-keys' . $this->paginationQuery($params));
    }

    /**
     * Change a key's 'name', 'permission' (switching to full_access clears a
     * domain restriction) or 'domain_id' / 'domain_ids'. The secret never
     * changes. Returns the 'api_key' row. PATCH /api-keys/:id
     */
    public function update(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/api-keys/' . $this->client->pathSegment($id), $payload);
    }

    /**
     * Revoke a key. DELETE /api-keys/:id
     *
     * @return array{object: 'api_key', id: string, deleted: true}
     */
    public function remove(string $id): array
    {
        return $this->client->request('DELETE', '/api-keys/' . $this->client->pathSegment($id));
    }
}
