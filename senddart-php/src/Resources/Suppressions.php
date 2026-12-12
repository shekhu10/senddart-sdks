<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * The addresses SendDart will not send to — `$senddart->suppressions`.
 *
 * A suppression is ['object' => 'suppression', 'id' => (a number as text),
 * 'email', 'origin' ('bounce' | 'complaint' | 'manual' | 'unsubscribe'),
 * 'domain' (null for an account-wide row, else the sending domain),
 * 'created_at']. Adding and removing raise the `suppression.added` /
 * `suppression.removed` webhook events.
 */
class Suppressions extends Resource
{
    /**
     * Suppress one address (origin 'manual'): 201 when new, 200 with the
     * existing row when already listed. POST /suppressions
     *
     * @param array $payload ['email' => …]
     */
    public function create(array $payload): array
    {
        return $this->client->request('POST', '/suppressions', $payload);
    }

    /**
     * The suppression list, newest first. GET /suppressions
     *
     * @param array $params Paging 'limit', 'after', 'before' (suppression ids)
     *                      plus 'origin', 'search', 'created_after' /
     *                      'created_before' (ISO 8601; malformed is a 422).
     */
    public function list(array $params = []): array
    {
        return $this->client->request('GET', '/suppressions' . $this->paginationQuery(
            $params,
            ['origin', 'search', 'created_after', 'created_before']
        ));
    }

    /** One suppression by id or address (the account-wide row first). GET /suppressions/:id_or_email */
    public function get(string $idOrEmail): array
    {
        return $this->client->request('GET', '/suppressions/' . $this->client->pathSegment($idOrEmail));
    }

    /**
     * Remove a suppression; by address removes every row for it.
     * DELETE /suppressions/:id_or_email
     *
     * @return array{object: 'suppression', id: string, email: string, deleted: true}
     */
    public function remove(string $idOrEmail): array
    {
        return $this->client->request('DELETE', '/suppressions/' . $this->client->pathSegment($idOrEmail));
    }

    /**
     * Suppress up to 1,000 addresses. POST /suppressions/batch/add
     *
     * @param array $payload ['emails' => [...]]
     * @return array ['object' => 'list', 'data' => [suppression], 'skipped' =>
     *               [['email', 'reason' => 'invalid' | 'duplicate' | 'already_listed']]]
     */
    public function batchAdd(array $payload): array
    {
        return $this->client->request('POST', '/suppressions/batch/add', $payload);
    }

    /**
     * Remove up to 1,000 suppressions. POST /suppressions/batch/remove
     *
     * @param array $payload ['ids' => [...]] and/or ['emails' => [...]]
     * @return array ['object' => 'list', 'data' => [removed suppression]]
     */
    public function batchRemove(array $payload): array
    {
        return $this->client->request('POST', '/suppressions/batch/remove', $payload);
    }
}
