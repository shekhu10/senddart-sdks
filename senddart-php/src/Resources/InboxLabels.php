<?php

declare(strict_types=1);

namespace SendDart\Resources;

use SendDart\Client;

/**
 * An inbox's labels — `$senddart->inboxes->labels`. A label is
 * ['object' => 'inbox_label', 'id', 'inbox_id', 'name', 'color', 'threads'].
 */
class InboxLabels extends Resource
{
    /**
     * Create a label. POST /inboxes/:id/labels
     *
     * @param array $payload 'name' (required), 'color' (gray, red, orange,
     *                       amber, green, teal, blue, violet, pink).
     */
    public function create(string $inboxId, array $payload): array
    {
        return $this->client->request('POST', '/inboxes/' . Client::e($inboxId) . '/labels', $payload);
    }

    /** Every label of the inbox with how many threads carry it. GET /inboxes/:id/labels */
    public function list(string $inboxId, array $params = []): array
    {
        return $this->client->request('GET', '/inboxes/' . Client::e($inboxId) . '/labels' . $this->paginationQuery($params));
    }

    /** Rename or recolour a label ('name', 'color'). PATCH /inboxes/:id/labels/:labelId */
    public function update(string $inboxId, string $labelId, array $payload): array
    {
        return $this->client->request(
            'PATCH',
            '/inboxes/' . Client::e($inboxId) . '/labels/' . Client::e($labelId),
            $payload
        );
    }

    /** Delete a label (it comes off every thread; the threads stay). DELETE /inboxes/:id/labels/:labelId */
    public function remove(string $inboxId, string $labelId): array
    {
        return $this->client->request('DELETE', '/inboxes/' . Client::e($inboxId) . '/labels/' . Client::e($labelId));
    }
}
