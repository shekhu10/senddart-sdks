<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * Audiences. Note the domain-first model: each sending domain also has its own
 * auto-managed contact POOL audience (its `domain` field names the domain).
 */
class Audiences extends Resource
{
    /**
     * Create an audience. POST /audiences
     *
     * @param array $payload ['name' => …]
     */
    public function create(array $payload): array
    {
        return $this->client->request('POST', '/audiences', $payload);
    }

    /** Retrieve an audience. GET /audiences/:id */
    public function get(string $id): array
    {
        return $this->client->request('GET', '/audiences/' . $this->client->pathSegment($id));
    }

    /**
     * List audiences. GET /audiences
     *
     * @param array $params Cursor pagination: limit, after, before.
     */
    public function list(array $params = []): array
    {
        return $this->client->request('GET', '/audiences' . $this->paginationQuery($params));
    }

    /**
     * Import contacts from a link-shared Google Sheet. Header columns become
     * contact properties (usable as {{merge_tags}}); rows land in a fresh
     * segment. POST /audiences/:id/contacts/import-sheet
     *
     * The answer carries 'bad_rows' (the first skipped rows, at most 20, as
     * ['row' => …, 'reason' => …] by spreadsheet row number) and
     * 'duplicate_rows' (rows that repeated an email from an earlier row), as
     * the CSV import does. At the plan's segment limit the contacts are still
     * imported but no segment is made: 'segment_id' and 'segment_name' are
     * null and 'segment_skipped' is ['reason' => 'segment_limit_reached',
     * 'message' => …].
     *
     * @param array $payload ['url' => sheet URL, 'segment_name' => …]
     */
    public function importSheet(string $audienceId, array $payload): array
    {
        return $this->client->request(
            'POST',
            '/audiences/' . $this->client->pathSegment($audienceId) . '/contacts/import-sheet',
            $payload
        );
    }

    /**
     * Rename an audience. PATCH /audiences/:id
     *
     * @param array $payload ['name' => …]
     */
    public function update(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/audiences/' . $this->client->pathSegment($id), $payload);
    }

    /** Delete an audience. DELETE /audiences/:id */
    public function remove(string $id): array
    {
        return $this->client->request('DELETE', '/audiences/' . $this->client->pathSegment($id));
    }
}
