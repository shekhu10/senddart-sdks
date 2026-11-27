<?php

declare(strict_types=1);

namespace SendDart\Transport;

use SendDart\Exceptions\SendDartException;

/**
 * Default HTTP transport backed by the curl extension (no composer runtime deps).
 *
 * Every request is bounded by a configurable timeout and automatically retried a
 * bounded number of times on eligible HTTP 429 and 503 responses. Partial work
 * stops retries; writes need a pre-processing rejection or a supported key.
 * A 429 is retried only when it is a rate limit (`rate_limit_exceeded`, or a
 * `reputation_limit_exceeded` the response marks retryable) — never a quota or
 * cap — and a Retry-After longer than 30 s is not waited out: the response is
 * returned so the caller gets the error with the real wait on it.
 * No other status, network error, or
 * timeout is retried. Because both the JSON and raw/binary paths in {@see \SendDart\Client}
 * funnel through {@see request()}, both inherit the timeout and retry behavior.
 */
class CurlTransport implements TransportInterface
{
    /** Candidate statuses; retryAllowed also checks the response and operation. */
    private const RETRYABLE = [429, 503];

    /**
     * Writes the server deduplicates by Idempotency-Key (one answer per key for
     * 24h): POST /emails, /emails/batch, received-email reply/forward,
     * /campaigns, campaign test, follow-up create, send and continue,
     * /events/send, inbox reply/forward and inbox draft send. A generic 503 on a
     * write is retried only for these, and only when a non-blank key was sent.
     * Matched on the whole API path (the base URL's own path removed), so POST
     * /events (an event definition) and any longer path that merely ends the
     * same way are not retried.
     */
    private const KEYED_SEND_PATH = '~^/(?:emails(?:/batch|/receiving/[^/]+/(?:reply|forward))?'
        . '|campaigns(?:/[^/]+/(?:test|followups|send|continue))?'
        . '|events/send'
        . '|inboxes/[^/]+/(?:drafts/[^/]+/send|threads/[^/]+/emails/[^/]+/(?:reply|forward)))$~';

    /**
     * The base URL's own path, removed before matching KEYED_SEND_PATH. Starts
     * as the default base URL's ('/api'), so a subclass that skips the parent
     * constructor still has one.
     */
    private string $basePath = '/api';

    /** Hard cap on any single backoff wait, in seconds. */
    private const MAX_BACKOFF_SECONDS = 30.0;

    /**
     * Requests the server works on for longer than the default 30 s timeout,
     * as path pattern => floor in seconds. Each uses the larger of the
     * configured timeout and its floor, so a slow but successful import or
     * batch is not abandoned half way (and then repeated by the caller). POST
     * only; a disabled timeout (0) stays disabled.
     */
    public const TIMEOUT_FLOORS = [
        '~/emails/batch$~' => 120,
        '~/contacts/batch$~' => 120, // flat and /audiences/:id/contacts/batch
        '~/audiences/[^/]+/contacts/import(?:/preview)?$~' => 300,
        '~/audiences/[^/]+/contacts/import-sheet$~' => 120,
        '~/automations/[^/]+/ai$~' => 120,
        '~/segments/[^/]+/move$~' => 300,
    ];

    /**
     * @param int $timeoutSeconds Per-request timeout in seconds; 0 disables the timeout.
     *                            Long-running routes use at least their floor
     *                            ({@see self::TIMEOUT_FLOORS}).
     * @param int $maxRetries     Max automatic retries of a rate-limit 429 or a 503
     *                            (0 disables; default 2 → up to 3 attempts).
     * @param string|null $basePath The path of the base URL requests are sent
     *                            under (null: the default base URL's, '/api').
     *                            Only used to tell which API route a URL is.
     */
    public function __construct(
        private readonly int $timeoutSeconds = 30,
        private readonly int $maxRetries = 2,
        ?string $basePath = null,
    ) {
        if ($basePath !== null) {
            $this->basePath = rtrim($basePath, '/');
        }
    }

    public function request(string $method, string $url, array $headers, ?string $body): array
    {
        $maxRetries = max(0, $this->maxRetries);
        for ($attempt = 0; ; $attempt++) {
            $response = $this->perform($method, $url, $headers, $body);

            if (!in_array($response['status'], self::RETRYABLE, true) || $attempt >= $maxRetries
                || !self::retryAllowed($method, $this->apiPath($url), $headers, $response['status'], $response['body'])) {
                return [
                    'status' => $response['status'],
                    'body' => $response['body'],
                    'headers' => $response['headers'] ?? [],
                ];
            }

            // Longer than we are willing to sleep: retrying sooner would only be
            // refused again, so hand the response back now. The caller reads
            // the wait off the error (SendDartException::getRetryAfter()).
            $retryAfter = $this->parseRetryAfter($response['retryAfter'] ?? null);
            if ($retryAfter !== null && $retryAfter > self::MAX_BACKOFF_SECONDS) {
                return [
                    'status' => $response['status'],
                    'body' => $response['body'],
                    'headers' => ($response['headers'] ?? []) + ['retry-after' => (string) $response['retryAfter']],
                ];
            }

            $this->sleepSeconds($this->backoffSeconds($response['retryAfter'] ?? null, $attempt));
        }
    }

    /**
     * The timeout (seconds) one request runs under: the configured timeout, or
     * the route's floor when that is longer ({@see self::TIMEOUT_FLOORS}).
     * 0 — no timeout — when the configured timeout is 0.
     */
    protected function timeoutFor(string $method, string $url): int
    {
        if ($this->timeoutSeconds <= 0) {
            return 0;
        }
        if (strtoupper($method) !== 'POST') {
            return $this->timeoutSeconds;
        }
        $path = (string) parse_url($url, PHP_URL_PATH);
        foreach (self::TIMEOUT_FLOORS as $pattern => $floor) {
            if (preg_match($pattern, $path)) {
                return max($this->timeoutSeconds, $floor);
            }
        }

        return $this->timeoutSeconds;
    }

    /** A URL's path without the base URL's own path ('/api/campaigns' → '/campaigns'). */
    private function apiPath(string $url): string
    {
        $path = (string) parse_url($url, PHP_URL_PATH);
        return $this->basePath !== '' && str_starts_with($path, $this->basePath . '/')
            ? substr($path, strlen($this->basePath)) : $path;
    }

    private static function retryAllowed(string $method, string $path, array $headers, int $status, string $raw): bool
    {
        $body = json_decode($raw, true);
        $body = is_array($body) ? $body : [];
        if (!empty($body['id']) || (is_numeric($body['sent_count'] ?? null) && $body['sent_count'] > 0)
            || !empty($body['sent']) || !empty($body['reserved']) || ($body['name'] ?? null) === 'batch_incomplete') {
            return false;
        }
        if ($status === 429) {
            // Only a rate limit clears by waiting. Every other 429 is a quota or
            // cap (daily_quota_exceeded, monthly_quota_exceeded,
            // contact_limit_reached, automation_quota_exceeded,
            // ai_credits_exceeded, max_active_keys …) the same request would
            // only hit again.
            $name = $body['name'] ?? null;
            return $name === 'rate_limit_exceeded'
                || ($name === 'reputation_limit_exceeded' && is_array($body['reputation'] ?? null)
                    && ($body['reputation']['retryable'] ?? null) === true);
        }
        if ($status !== 503 || in_array($method, ['GET', 'HEAD'], true)) return true;
        if (in_array($body['name'] ?? null, ['service_unavailable', 'sending_service_unavailable',
            'sending_configuration_unavailable', 'contacts_busy', 'contacts_timeout'], true)) return true;
        foreach ($headers as $header) {
            if (strncasecmp($header, 'Idempotency-Key:', 16) === 0 && trim(substr($header, 16)) !== '') {
                return $method === 'POST' && (bool) preg_match(self::KEYED_SEND_PATH, $path);
            }
        }
        return false;
    }

    /**
     * Execute a single HTTP request via curl, capturing the status, body, the
     * Retry-After response header (null when absent) and every response header
     * (lower-cased name => value, repeats joined with ", "). Response headers are
     * read via a header callback since curl otherwise returns only the body; the
     * map restarts on each status line, so an interim `100 Continue` block is
     * dropped. Isolated behind a protected method so the retry loop above can be
     * exercised without real I/O.
     *
     * @param string[] $headers
     *
     * @return array{status: int, body: string, retryAfter: ?string, headers?: array<string, string>}
     */
    protected function perform(string $method, string $url, array $headers, ?string $body): array
    {
        $ch = curl_init($url);
        if ($ch === false) {
            throw new SendDartException('SendDart: failed to initialize curl.', 0, 'network_error');
        }

        $retryAfter = null;
        $responseHeaders = [];
        curl_setopt_array($ch, [
            CURLOPT_CUSTOMREQUEST => $method,
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_HTTPHEADER => $headers,
            CURLOPT_TIMEOUT => $this->timeoutFor($method, $url),
            CURLOPT_FOLLOWLOCATION => false,
            CURLOPT_HEADERFUNCTION => static function ($ch, string $header) use (&$retryAfter, &$responseHeaders): int {
                if (strncasecmp($header, 'HTTP/', 5) === 0) {
                    $retryAfter = null;
                    $responseHeaders = [];
                    return strlen($header);
                }
                $colon = strpos($header, ':');
                if ($colon !== false) {
                    $name = strtolower(trim(substr($header, 0, $colon)));
                    $value = trim(substr($header, $colon + 1));
                    if ($name === 'retry-after') {
                        $retryAfter = $value;
                    }
                    if ($name !== '') {
                        $responseHeaders[$name] = isset($responseHeaders[$name])
                            ? $responseHeaders[$name] . ', ' . $value
                            : $value;
                    }
                }
                return strlen($header);
            },
        ]);
        if ($body !== null) {
            curl_setopt($ch, CURLOPT_POSTFIELDS, $body);
        }

        $responseBody = curl_exec($ch);
        if ($responseBody === false) {
            $error = curl_error($ch);
            curl_close($ch);
            throw new SendDartException('Network error: ' . $error, 0, 'network_error');
        }

        $status = (int) curl_getinfo($ch, CURLINFO_RESPONSE_CODE);
        curl_close($ch);

        return [
            'status' => $status,
            'body' => (string) $responseBody,
            'retryAfter' => $retryAfter,
            'headers' => $responseHeaders,
        ];
    }

    /**
     * Seconds to wait before the next retry. Honors a Retry-After header when it is
     * a number of seconds or an HTTP-date; otherwise falls back to exponential
     * backoff min(30, 0.5 * 2**attempt) where $attempt is 0 for the first retry.
     * Never negative, always capped at 30s ({@see request()} does not retry at
     * all when the header asks for more than that).
     */
    protected function backoffSeconds(?string $retryAfter, int $attempt): float
    {
        $fromHeader = $this->parseRetryAfter($retryAfter);
        if ($fromHeader !== null) {
            return min(self::MAX_BACKOFF_SECONDS, $fromHeader);
        }

        return min(self::MAX_BACKOFF_SECONDS, 0.5 * (2 ** $attempt));
    }

    /**
     * Parse a Retry-After header into a wait in seconds (floored at 0, not
     * capped), or null when absent/unparseable so the caller falls back to
     * exponential backoff.
     */
    private function parseRetryAfter(?string $value): ?float
    {
        if ($value === null || $value === '') {
            return null;
        }

        if (is_numeric($value)) {
            $seconds = (float) $value;
        } else {
            $timestamp = strtotime($value);
            if ($timestamp === false) {
                return null;
            }
            $seconds = (float) ($timestamp - time());
        }

        return $seconds < 0 ? 0.0 : $seconds;
    }

    /** Sleep for a fractional number of seconds. Overridable so tests can skip real waits. */
    protected function sleepSeconds(float $seconds): void
    {
        if ($seconds > 0) {
            usleep((int) round($seconds * 1_000_000));
        }
    }
}
