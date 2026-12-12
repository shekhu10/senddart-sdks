<?php

declare(strict_types=1);

namespace SendDart\Resources;


/**
 * The inbox's AI agent settings — `$senddart->inboxes->agent`.
 */
class InboxAgent extends Resource
{
    /**
     * GET /inboxes/:id/agent
     *
     * @return array ['object' => 'inbox_agent', 'inbox_id', 'instructions',
     *               'actions', 'tone' => ['length', 'register'],
     *               'available_actions', 'updated_at']
     */
    public function get(string $inboxId): array
    {
        return $this->client->request('GET', '/inboxes/' . $this->client->pathSegment($inboxId) . '/agent');
    }

    /**
     * PATCH /inboxes/:id/agent
     *
     * @param array $payload 'instructions', 'actions' (any of the agent's
     *                       'available_actions'), 'tone' => ['length' => 0-100,
     *                       'register' => 0-100].
     */
    public function update(string $inboxId, array $payload): array
    {
        return $this->client->request('PATCH', '/inboxes/' . $this->client->pathSegment($inboxId) . '/agent', $payload);
    }
}
