<?php

declare(strict_types=1);

namespace SendDart\Resources;

use SendDart\Client;

/**
 * Shared team inboxes — `$senddart->inboxes`, with the sub-resources
 * `->labels`, `->threads` (conversations and their emails), `->drafts` and
 * `->agent` (AI agent settings). Path ids come first, in path order, then one
 * params array.
 *
 * Lists answer ['object' => 'list', 'has_more' => bool, 'data' => […]]. A
 * refusal from the inbox rules is a 422 `validation_error` (404 `not_found`)
 * whose body also carries a machine 'code' (e.g. 'receiving_choice_required'),
 * readable from the exception's body.
 */
class Inboxes extends Resource
{
    public readonly InboxLabels $labels;
    public readonly InboxThreads $threads;
    public readonly InboxDrafts $drafts;
    public readonly InboxAgent $agent;

    public function __construct(Client $client)
    {
        parent::__construct($client);
        $this->labels = new InboxLabels($client);
        $this->threads = new InboxThreads($client);
        $this->drafts = new InboxDrafts($client);
        $this->agent = new InboxAgent($client);
    }

    /**
     * Create an inbox. POST /inboxes
     *
     * @param array $payload 'email_address' (full address; its domain is looked
     *                       up by name) OR 'local' + 'domain_id'; plus 'name',
     *                       'from_name', 'receiving' ('domain' | 'forward',
     *                       asked only when the domain cannot receive yet).
     * @return array The 'inbox': id, address, name, from_name, view_mode,
     *               domain_id, domain, domain_status (the domain's
     *               verification status, or null), receiving ('forward' |
     *               'ready' | 'pending' | 'off'), forward_address, unread,
     *               drafts, last_received_at, created_at.
     */
    public function create(array $payload): array
    {
        return $this->client->request('POST', '/inboxes', $payload);
    }

    /** List the workspace's inboxes (limit, after, before). GET /inboxes */
    public function list(array $params = []): array
    {
        return $this->client->request('GET', '/inboxes' . $this->paginationQuery($params));
    }

    /** Retrieve an inbox. GET /inboxes/:id */
    public function get(string $id): array
    {
        return $this->client->request('GET', '/inboxes/' . $this->client->pathSegment($id));
    }

    /**
     * Update an inbox. PATCH /inboxes/:id
     *
     * @param array $payload 'name', 'from_name', 'view_mode' ('list' | 'board').
     */
    public function update(string $id, array $payload): array
    {
        return $this->client->request('PATCH', '/inboxes/' . $this->client->pathSegment($id), $payload);
    }

    /**
     * Delete an inbox with its threads, labels and drafts (the messages stay
     * under Emails). DELETE /inboxes/:id
     *
     * @return array{object: 'inbox', id: string, deleted: true}
     */
    public function remove(string $id): array
    {
        return $this->client->request('DELETE', '/inboxes/' . $this->client->pathSegment($id));
    }

    /**
     * File mail sent to the inbox's address that is not in it yet (mail from
     * before the inbox existed, anything the live filing missed) into its
     * conversations. Each call files what fits in a few seconds; call again
     * while 'more' is true. Safe to repeat: mail already in the inbox is
     * skipped. Needs a full-access key. POST /inboxes/:id/import
     *
     * ```php
     * do { $page = $senddart->inboxes->import($id); } while ($page['more']);
     * ```
     *
     * @return array{object: 'inbox_import', inbox_id: string, imported: int, more: bool}
     */
    public function import(string $id): array
    {
        return $this->client->request('POST', '/inboxes/' . $this->client->pathSegment($id) . '/import');
    }
}
