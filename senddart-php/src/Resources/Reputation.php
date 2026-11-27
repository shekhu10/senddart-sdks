<?php

declare(strict_types=1);

namespace SendDart\Resources;

/**
 * The account's sending capacity (reputation limits) — `$senddart->reputation`.
 *
 * Every enum-like field is a plain string, so a value newer than this SDK
 * still decodes. Known values:
 * - 'status': healthy | watch | throttled | paused | blocked
 * - 'cause': complaints | bounces | review (null when nothing caused a limit)
 * - 'lifted_by': next_stage | window | recovery | review | retry
 * - 'reason': warming_up | top_stage | complaint_throttle | bounce_throttle |
 *   review_throttle | paused | blocked | platform_safety | domain_unavailable |
 *   duplicate_send
 */
class Reputation extends Resource
{
    /**
     * GET /reputation (any key that can read).
     *
     * @return array ['object' => 'sending_capacity', 'account' => scope,
     *               'domains' => [scope, …], 'support_email' => string].
     *               Each scope is ['scope' => 'account'|'domain', 'domain_id',
     *               'domain_name', 'domain_key' (the three present only for
     *               scope 'domain'), 'status', 'label', 'summary', 'reason'
     *               (string|null), 'cause' (string|null), 'stage' (int),
     *               'max_stage' (int), 'sending' (bool), 'hourly' => window,
     *               'daily' => window, 'next_stage' => null | ['stage',
     *               'hourly_limit', 'daily_limit', 'requires' =>
     *               ['days_since_first_send', 'accepted_emails'], 'progress' =>
     *               ['days_since_first_send', 'accepted_emails']], 'lifted_by'
     *               (string|null), 'lifts_when' (string|null), 'first_send_at'
     *               (ISO 8601 string|null)]. A window is ['limit' => int|null,
     *               'used' => int, 'remaining' => int|null, 'resets_at' =>
     *               string|null]; a 'limit' of null means no limit.
     */
    public function get(): array
    {
        return $this->client->request('GET', '/reputation');
    }
}
