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
        return $this->client->query(self::pick($params, $keys));
    }

    /**
     * $params narrowed to the whitelisted $keys, in the caller's order. A key's
     * camelCase / snake_case twin ('folderId' for 'folder_id') counts as that
     * key, so a mis-cased filter is applied rather than dropped silently; the
     * documented spelling wins when both are set.
     */
    private static function pick(array $params, array $keys): array
    {
        $canonical = [];
        foreach ($keys as $key) {
            foreach (Client::spellings($key) as $name) {
                $canonical[$name] ??= $key;
            }
        }
        $picked = [];
        foreach ($params as $name => $value) {
            $key = is_string($name) ? ($canonical[$name] ?? null) : null;
            if ($key !== null && ($name === $key || !array_key_exists($key, $picked))) {
                $picked[$key] = $value;
            }
        }

        return $picked;
    }

    /**
     * Send {} rather than [] for the given keys when they hold an empty array.
     * These keys carry JSON objects (an event payload, a schema, a column
     * mapping); an empty PHP array would be encoded as a JSON array, which the
     * API refuses ("`payload` must be an object").
     */
    protected static function emptyAsObject(array $payload, string ...$keys): array
    {
        foreach ($keys as $key) {
            if (($payload[$key] ?? null) === []) {
                $payload[$key] = new \stdClass();
            }
        }

        return $payload;
    }

    /**
     * An email payload with its map fields sent as JSON objects when empty:
     * 'headers', 'variables' and 'template' => ['variables' => …]. The API
     * refuses headers that are not an object ("`headers` must be an object of
     * header names and values."), and template values are a map too.
     */
    protected static function emailObjects(array $payload): array
    {
        $payload = self::emptyAsObject($payload, 'headers', 'variables');
        if (is_array($payload['template'] ?? null)) {
            $payload['template'] = self::emptyAsObject($payload['template'], 'variables');
        }

        return $payload;
    }

    /** {@see emailObjects()} for each payload of a batch. */
    protected static function batchObjects(array $payloads): array
    {
        return array_map(static fn ($item) => is_array($item) ? self::emailObjects($item) : $item, $payloads);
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
        foreach (self::pick($params, $keys) as $key => $value) {
            if (is_array($value)) {
                $value = $value === [] ? null : implode(',', array_map('strval', $value));
            }
            $query[$key] = $value;
        }
        return $this->client->query($query);
    }
}
