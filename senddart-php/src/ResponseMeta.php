<?php

declare(strict_types=1);

namespace SendDart;

/**
 * The HTTP status and response headers of the most recent API call, from
 * {@see Client::lastResponse()}. Resource methods keep returning the decoded
 * JSON array; this is the side channel for what the body does not carry —
 * chiefly the rate-limit headers.
 *
 * Header names are lower-cased; a header sent more than once is joined with
 * ", ". A custom transport that does not return 'headers' yields [].
 */
final class ResponseMeta
{
    /**
     * @param array<string, string> $headers
     */
    public function __construct(
        public readonly int $status,
        public readonly array $headers,
    ) {
    }

    /** One header's value (case-insensitive name), or null when absent. */
    public function header(string $name): ?string
    {
        return $this->headers[strtolower($name)] ?? null;
    }

    /** The `RateLimit-*` / `Retry-After` values, or null when none were sent. */
    public function rateLimit(): ?RateLimit
    {
        return RateLimit::fromHeaders($this->headers);
    }

    /**
     * Normalize transport header data to lower-cased name => value. Accepts
     * either a name => value map or a list of raw "Name: value" lines.
     *
     * @internal
     *
     * @param array<int|string, mixed> $headers
     *
     * @return array<string, string>
     */
    public static function normalize(array $headers): array
    {
        $out = [];
        foreach ($headers as $name => $value) {
            if (is_int($name)) {
                if (!is_string($value) || !str_contains($value, ':')) {
                    continue;
                }
                [$name, $value] = explode(':', $value, 2);
            }
            if (!is_scalar($value)) {
                continue;
            }
            $key = strtolower(trim((string) $name));
            if ($key === '') {
                continue;
            }
            $value = trim((string) $value);
            $out[$key] = isset($out[$key]) ? $out[$key] . ', ' . $value : $value;
        }

        return $out;
    }
}
