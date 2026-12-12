<?php

declare(strict_types=1);

namespace SendDart\Resources;

use SendDart\Client;

/**
 * Contacts are DOMAIN-FIRST: each sending domain has its own contact pool (the
 * same address on two domains is two records with separate consent).
 *
 * - Pass 'domain' to use the flat `/contacts` API (REQUIRED there on
 *   create/list; on get/update/remove it disambiguates an EMAIL id across pools).
 * - Pass 'audienceId' instead to target a specific audience via the nested
 *   `/audiences/:id/contacts` API.
 *
 * The keys the SDK reads itself are accepted in either spelling —
 * 'audienceId' / 'audience_id', 'on_conflict' / 'onConflict',
 * 'create_properties' / 'createProperties', 'segment_id' / 'segmentId',
 * 'storage_key' / 'storageKey', 'file_name' / 'fileName' — so a mis-cased one
 * is never forwarded as a stray field or dropped.
 */
class Contacts extends Resource
{
    /**
     * Create a contact. POST /contacts (flat, 'domain' required) or
     * POST /audiences/:id/contacts (when 'audienceId' is given).
     * Returns the slim ack ['object' => 'contact', 'id' => …].
     *
     * @param array $params domain|audienceId + email (required), first_name,
     *                      last_name, unsubscribed, properties.
     */
    public function create(array $params): array
    {
        $audienceId = Client::opt($params, 'audienceId');
        unset($params['audienceId'], $params['audience_id']);
        if ($audienceId !== null) {
            // The nested audience route derives its pool from the path; only
            // the flat route takes `domain` in the body.
            unset($params['domain']);
            return $this->client->request('POST', '/audiences/' . $this->client->pathSegment((string) $audienceId) . '/contacts', $params);
        }
        return $this->client->request('POST', '/contacts', $params);
    }

    /**
     * Retrieve a contact by id or email. An id is exact; an EMAIL can exist in
     * several domains' pools, so pass 'domain' to pick the pool (omitted → the
     * oldest match anywhere).
     *
     * @param array $params ['id' => contact id or email, 'domain' => …, 'audienceId' => …]
     */
    public function get(array $params): array
    {
        $id = $this->client->pathSegment((string) ($params['id'] ?? ''));
        $audienceId = Client::opt($params, 'audienceId');
        if (!empty($audienceId)) {
            return $this->client->request(
                'GET',
                '/audiences/' . $this->client->pathSegment((string) $audienceId) . '/contacts/' . $id
            );
        }
        $qs = isset($params['domain']) ? '?domain=' . rawurlencode((string) $params['domain']) : '';
        return $this->client->request('GET', '/contacts/' . $id . $qs);
    }

    /**
     * List contacts. Domain-first: 'domain' is required on the flat `/contacts`
     * list (names the pool); pass 'audienceId' for the nested list instead.
     * 'segment_id' restricts to members of that segment (both APIs).
     *
     * @param array $params domain|audienceId, limit, after, before, segment_id.
     */
    public function list(array $params = []): array
    {
        $audienceId = Client::opt($params, 'audienceId');
        $query = [];
        if ($audienceId === null && isset($params['domain'])) {
            $query['domain'] = $params['domain'];
        }
        foreach (['limit', 'after', 'before', 'segment_id'] as $key) {
            $value = Client::opt($params, $key);
            if ($value !== null) {
                $query[$key] = $value;
            }
        }
        $base = $audienceId !== null
            ? '/audiences/' . $this->client->pathSegment((string) $audienceId) . '/contacts'
            : '/contacts';
        return $this->client->request('GET', $base . $this->client->query($query));
    }

    /**
     * Bulk-import contacts from an array. Upserts by email; max 10,000 per
     * call. Domain-first, like create(): pass 'domain' for the flat
     * POST /contacts/batch, or 'audienceId' for
     * POST /audiences/:id/contacts/batch.
     *
     * Prefer this over a create() loop for many contacts: one batch takes the
     * account's contact-limit lock once, a loop takes it per contact.
     *
     * @param array $params ['domain' => … | 'audienceId' => …,
     *                      'contacts' => [ … ],
     *                      'on_conflict' => 'upsert'|'skip' ('skip' leaves
     *                      existing contacts untouched; default 'upsert')]
     */
    public function batch(array $params): array
    {
        $onConflict = Client::opt($params, 'on_conflict');
        $qs = $onConflict !== null ? '?on_conflict=' . rawurlencode((string) $onConflict) : '';
        // array_values(): a list that went through array_filter() or unset()
        // has gaps in its keys and would otherwise be encoded as a JSON object.
        $contacts = $params['contacts'] ?? [];
        $body = ['contacts' => is_array($contacts) ? array_values($contacts) : $contacts];
        $audienceId = Client::opt($params, 'audienceId');
        if (!empty($audienceId)) {
            return $this->client->request(
                'POST',
                '/audiences/' . $this->client->pathSegment((string) $audienceId) . '/contacts/batch' . $qs,
                $body
            );
        }
        // The nested route derives its pool from the path; only the flat route
        // takes 'domain' (in the body, same as POST /contacts).
        if (isset($params['domain'])) {
            $body['domain'] = $params['domain'];
        }
        return $this->client->request('POST', '/contacts/batch' . $qs, $body);
    }

    /**
     * Bulk-import contacts from CSV. Upserts by email. By default every
     * non-builtin CSV column is auto-registered as a custom property (so
     * `company`, `plan`, … survive and become {{merge}} tags); pass
     * 'create_properties' => false for strict mode.
     * POST /audiences/:id/contacts/import
     *
     * Two input modes: inline 'csv' text (max 5 MB / 10,000 rows), or
     * 'storage_key' from {@see createImportUpload()} for a file uploaded straight to
     * storage (no size limit beyond the upload cap; rows beyond the account's
     * remaining contact capacity are reported as limit_skipped instead of
     * failing).
     *
     * @param array $params ['audienceId' => …,
     *                      'csv' => … OR 'storage_key' => …,
     *                      'file_name' => name recorded for the inline CSV,
     *                      'on_conflict' => 'upsert'|'skip',
     *                      'create_properties' => bool,
     *                      'segment_id' => add every imported email to this
     *                      segment (must belong to the same audience),
     *                      'mapping' => ['<CSV header>' => 'email' |
     *                      'first_name' | 'last_name' | 'unsubscribed' |
     *                      'ignore' | '<property key>'] (one column must be
     *                      email; a field once)]
     *
     * @return array ['object' => 'contact_import', 'imported', 'updated',
     *               'skipped', 'total', 'invalid_rows', 'limit_skipped',
     *               'system_skipped', 'ignored_columns', 'bad_rows',
     *               'duplicate_rows', 'source_file', 'contact_limit', …].
     *               'bad_rows' lists the first skipped rows as
     *               [['row' => line number, 'reason' => …], …];
     *               'duplicate_rows' counts rows that repeated an email from
     *               an earlier row of the file.
     */
    public function import(array $params): array
    {
        $query = [];
        $onConflict = Client::opt($params, 'on_conflict');
        if ($onConflict !== null) {
            $query['on_conflict'] = $onConflict;
        }
        if (Client::opt($params, 'create_properties') === false) {
            $query['create_properties'] = 'false';
        }
        $segmentId = Client::opt($params, 'segment_id');
        if ($segmentId !== null) {
            $query['segment_id'] = $segmentId;
        }

        $body = [];
        foreach (['csv', 'storage_key', 'file_name', 'mapping'] as $key) {
            $value = Client::opt($params, $key);
            if ($value !== null) {
                $body[$key] = $value;
            }
        }
        if ($body === []) {
            $body['csv'] = '';
        }

        return $this->client->request(
            'POST',
            '/audiences/' . $this->client->pathSegment((string) Client::opt($params, 'audienceId')) . '/contacts/import' . $this->client->query($query),
            self::emptyAsObject($body, 'mapping')
        );
    }

    /**
     * Mint a presigned URL for uploading a CSV straight to storage, so a large
     * file never passes through the API. PUT the file to the returned
     * 'upload_url', then hand the returned 'storage_key' to {@see import()}.
     * POST /audiences/:id/contacts/import/upload
     * Check the file first with {@see previewImport()} if you like.
     *
     * The returned 'upload_url' is a bearer credential — do not log it.
     *
     * @param array $params ['audienceId' => …, 'filename' => must end in .csv,
     *                      'size' => file size in bytes (max 256 MB)]
     */
    public function createImportUpload(array $params): array
    {
        $body = [];
        foreach (['filename', 'size'] as $key) {
            $value = Client::opt($params, $key);
            if ($value !== null) {
                $body[$key] = $value;
            }
        }
        return $this->client->request(
            'POST',
            '/audiences/' . $this->client->pathSegment((string) Client::opt($params, 'audienceId')) . '/contacts/import/upload',
            $body
        );
    }

    /**
     * Dry-run an uploaded CSV before importing it: columns, row counts,
     * duplicates, invalid rows, how many contacts are new vs existing, and up
     * to 20 parsed sample rows. Nothing is written.
     * POST /audiences/:id/contacts/import/preview
     *
     * @param array $params ['audienceId' => …, 'storage_key' => from
     *                      {@see createImportUpload()}, after the file was PUT,
     *                      'mapping' => as in {@see import()}]
     *
     * @return array{
     *     object: 'contact_import_preview', file_name: string, size_bytes: int,
     *     has_header: bool, header_row: list<string>, header_is_data: bool,
     *     mapping: array<string, string>, columns: list<string>, property_keys: list<string>,
     *     source_rows: int, valid_rows: int, unique_contacts: int,
     *     duplicate_rows: int, invalid_rows: int, existing_contacts: int,
     *     new_contacts: int, sample: list<array>, warnings: list<string>
     * }
     */
    public function previewImport(array $params): array
    {
        $body = [];
        foreach (['storage_key', 'mapping'] as $key) {
            $value = Client::opt($params, $key);
            if ($value !== null) {
                $body[$key] = $value;
            }
        }
        return $this->client->request(
            'POST',
            '/audiences/' . $this->client->pathSegment((string) Client::opt($params, 'audienceId')) . '/contacts/import/preview',
            self::emptyAsObject($body, 'mapping')
        );
    }

    /**
     * Update a contact. Returns the slim ack ['object' => 'contact', 'id' => …].
     * On the flat API, pass 'domain' when 'id' is an EMAIL (disambiguates
     * across pools).
     *
     * @param array $params ['id' => contact id or email, 'audienceId' => …,
     *                      'domain' => …] + first_name, last_name,
     *                      unsubscribed, properties.
     */
    public function update(array $params): array
    {
        $id = (string) ($params['id'] ?? '');
        $audienceId = Client::opt($params, 'audienceId');
        unset($params['id'], $params['audienceId'], $params['audience_id']);
        if ($audienceId !== null) {
            // The nested audience route derives its pool from the path; the
            // flat route takes an optional `domain` in the body.
            unset($params['domain']);
            return $this->client->request(
                'PATCH',
                '/audiences/' . $this->client->pathSegment((string) $audienceId) . '/contacts/' . $this->client->pathSegment($id),
                $params
            );
        }
        return $this->client->request('PATCH', '/contacts/' . $this->client->pathSegment($id), $params);
    }

    /**
     * Delete a contact. On the flat API, pass 'domain' when 'id' is an EMAIL
     * (disambiguates across pools).
     *
     * @param array $params ['id' => contact id or email, 'domain' => …, 'audienceId' => …]
     */
    public function remove(array $params): array
    {
        $id = $this->client->pathSegment((string) ($params['id'] ?? ''));
        $audienceId = Client::opt($params, 'audienceId');
        if (!empty($audienceId)) {
            return $this->client->request(
                'DELETE',
                '/audiences/' . $this->client->pathSegment((string) $audienceId) . '/contacts/' . $id
            );
        }
        $qs = isset($params['domain']) ? '?domain=' . rawurlencode((string) $params['domain']) : '';
        return $this->client->request('DELETE', '/contacts/' . $id . $qs);
    }

    /**
     * Add a contact to a segment. POST /contacts/:id/segments/:segmentId
     *
     * The segment and topic calls take a contact id or an EMAIL. The same
     * address can be a contact on several domains, so with an email pass
     * ['domain' => 'yourdomain.com'] to say which pool's contact is meant.
     *
     * @param array $params Optional 'domain'.
     */
    public function addToSegment(string $id, string $segmentId, array $params = []): array
    {
        return $this->client->request(
            'POST',
            '/contacts/' . $this->client->pathSegment($id) . '/segments/' . $this->client->pathSegment($segmentId) . $this->listQuery($params, ['domain'])
        );
    }

    /**
     * Remove a contact from a segment ('domain' as on {@see addToSegment()}).
     * DELETE /contacts/:id/segments/:segmentId
     */
    public function removeFromSegment(string $id, string $segmentId, array $params = []): array
    {
        return $this->client->request(
            'DELETE',
            '/contacts/' . $this->client->pathSegment($id) . '/segments/' . $this->client->pathSegment($segmentId) . $this->listQuery($params, ['domain'])
        );
    }

    /**
     * List the segments a contact belongs to. GET /contacts/:id/segments
     *
     * @param array $params Optional cursor pagination (limit, after, before)
     *                      and 'domain' (when $id is an EMAIL).
     *                      With no params the list comes back in ONE page
     *                      instead of a 20-row one, still capped at 1000 rows
     *                      with 'has_more' reporting the truncation.
     */
    public function listSegments(string $id, array $params = []): array
    {
        return $this->client->request(
            'GET',
            '/contacts/' . $this->client->pathSegment($id) . '/segments' . $this->paginationQuery($params, ['domain'])
        );
    }

    /**
     * Get a contact's topic subscriptions. GET /contacts/:id/topics
     *
     * @param array $params Optional cursor pagination (limit, after, before)
     *                      and 'domain' (when $id is an EMAIL).
     *                      With no params the list comes back in ONE page
     *                      instead of a 20-row one, still capped at 1000 rows
     *                      with 'has_more' reporting the truncation.
     */
    public function getTopics(string $id, array $params = []): array
    {
        return $this->client->request(
            'GET',
            '/contacts/' . $this->client->pathSegment($id) . '/topics' . $this->paginationQuery($params, ['domain'])
        );
    }

    /**
     * Update a contact's topic subscriptions. PATCH /contacts/:id/topics
     *
     * @param array $payload ['topics' => [['id' => …, 'subscription' => 'opt_in'|'opt_out'], …],
     *                       'domain' => … (optional; name the domain when $id is an EMAIL)]
     */
    public function updateTopics(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/contacts/' . $this->client->pathSegment($id) . '/topics', $payload);
    }
}
