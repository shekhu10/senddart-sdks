<?php

declare(strict_types=1);

namespace SendDart\Resources;

/**
 * The account's usage meters and limits — `$senddart->usage`.
 */
class Usage extends Resource
{
    /**
     * GET /usage (any key that can read).
     *
     * @return array ['object' => 'usage', 'transactional' => ['plan' => ['id',
     *               'name'], 'monthly' => ['used', 'limit', 'received'],
     *               'daily' => […], 'webhook_endpoints' => ['used', 'limit'] |
     *               null], 'marketing' => ['plan', 'contacts', 'segments',
     *               'broadcasts' => 'unlimited'], 'team' => ['ai_credits',
     *               'automation_runs', 'domains', 'inboxes',
     *               'retention_days']]. A 'limit' of null means unlimited.
     */
    public function get(): array
    {
        return $this->client->request('GET', '/usage');
    }
}
