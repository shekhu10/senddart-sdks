<?php

declare(strict_types=1);

namespace SendDart\Resources;

/**
 * The account that owns the API key — `$senddart->account`.
 */
class Account extends Resource
{
    /**
     * Retrieve the account. GET /user (read scope)
     *
     * @return array{
     *     id: int, email: string,
     *     plan: string, stored_plan: string, plan_expires_at: ?string,
     *     account_status: string, timezone_name: ?string,
     *     timezone_offset: ?int, created_at: string
     * } 'plan' is the EFFECTIVE plan (lapse-aware: what limits are enforced
     *   against today); 'stored_plan' is the plan on record, which can differ
     *   after 'plan_expires_at' has passed. 'account_status' is 'active',
     *   'suspended' or 'closed'.
     */
    public function get(): array
    {
        return $this->client->request('GET', '/user');
    }
}
