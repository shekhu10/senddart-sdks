<?php

declare(strict_types=1);

namespace SendDart;

/**
 * The rate-limit state the API reported on one response, read from its
 * `RateLimit-Limit`, `RateLimit-Remaining`, `RateLimit-Reset` and
 * `Retry-After` headers. Every field is null when its header was absent or
 * not a number.
 *
 * Reach it through {@see Client::lastResponse()} (after any call) or
 * {@see Exceptions\SendDartException::getRateLimit()} (most useful on a 429).
 */
final class RateLimit
{
    public function __construct(
        /** Requests allowed in the current window (`RateLimit-Limit`). */
        public readonly ?int $limit,
        /** Requests left in the current window (`RateLimit-Remaining`). */
        public readonly ?int $remaining,
        /** Seconds until the window resets (`RateLimit-Reset`). */
        public readonly ?int $reset,
        /**
         * Seconds to wait before retrying (`Retry-After`; an HTTP-date is
         * converted to seconds from now, floored at 0).
         */
        public readonly ?int $retryAfter,
    ) {
    }

    /**
     * Build from response headers (names lower-cased, as {@see ResponseMeta}
     * and the exception keep them). Null when none of the four headers is
     * present.
     *
     * @param array<string, string> $headers
     */
    public static function fromHeaders(array $headers): ?self
    {
        $keys = ['ratelimit-limit', 'ratelimit-remaining', 'ratelimit-reset', 'retry-after'];
        if (array_intersect_key($headers, array_flip($keys)) === []) {
            return null;
        }

        return new self(
            self::int($headers['ratelimit-limit'] ?? null),
            self::int($headers['ratelimit-remaining'] ?? null),
            self::int($headers['ratelimit-reset'] ?? null),
            self::retryAfter($headers['retry-after'] ?? null),
        );
    }

    private static function int(?string $value): ?int
    {
        $value = $value === null ? '' : trim($value);
        return $value !== '' && ctype_digit($value) ? (int) $value : null;
    }

    private static function retryAfter(?string $value): ?int
    {
        $seconds = self::int($value);
        if ($seconds !== null || $value === null || trim($value) === '') {
            return $seconds;
        }
        $timestamp = strtotime(trim($value));

        return $timestamp === false ? null : max(0, $timestamp - time());
    }
}
