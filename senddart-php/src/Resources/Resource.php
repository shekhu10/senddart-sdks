<?php

declare(strict_types=1);

namespace SendDart\Resources;

use SendDart\Client;

/**
 * Base class for API resources.
 */
abstract class Resource
{
    public function __construct(protected readonly Client $client)
    {
    }

    /**
     * Build a `?limit=&after=&before=` cursor-pagination query string from
     * params (plus any extra whitelisted keys).
     */
    protected function paginationQuery(array $params, array $extraKeys = []): string
    {
        $keys = array_merge(['limit', 'after', 'before'], $extraKeys);
        return $this->client->query(array_intersect_key($params, array_flip($keys)));
    }

    /**
     * Like {@see paginationQuery()} — only the whitelisted $keys, in the
     * caller's order — but a list value is sent comma-separated ('statuses',
     * 'dimensions', 'from' …) rather than as `key[0]=`; booleans become
     * 'true'/'false'.
     */
    protected function listQuery(array $params, array $keys): string
    {
        $query = [];
        foreach (array_intersect_key($params, array_flip($keys)) as $key => $value) {
            if (is_array($value)) {
                $value = $value === [] ? null : implode(',', array_map('strval', $value));
            }
            $query[$key] = $value;
        }
        return $this->client->query($query);
    }
}
