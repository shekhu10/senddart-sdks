<?php

declare(strict_types=1);

namespace SendDart;

use SendDart\Exceptions\SendDartException;
use SendDart\Transport\CurlTransport;
use SendDart\Transport\TransportInterface;

/**
 * The SendDart API client. Construct via {@see SendDart::client()}.
 *
 * Exposes one property per resource:
 * `emails` (with nested `emails->receiving`),
 * `batch`, `domains`, `audiences`, `contacts`, `contactProperties`,
 * `campaigns`, `segments`, `topics`, `templates`, `automations`, `webhooks`,
 * `logs`, `events`, `apiKeys`, `polls`, `account`, `inboxes` (with
 * `inboxes->labels`, `->threads`, `->drafts`, `->agent`), `suppressions`,
 * `usage`, `reputation`.
 *
 * Successful calls return the decoded JSON response as an associative array.
 * Every non-2xx response throws {@see SendDartException} carrying the API
 * error shape (statusCode / name / message). The status and headers of the
 * most recent response (including rate-limit headers) are on
 * {@see lastResponse()}; {@see autoPaginate()} walks every page of a list.
 */
class Client
{
    public const DEFAULT_BASE_URL = 'https://www.senddart.com/api';
    public const USER_AGENT = 'senddart-php/' . SendDart::VERSION;

    /**
     * Longest `Idempotency-Key` the API accepts. The accepted range is
     * 1-255 characters measured after the server trims the value (the storage
     * column is VARCHAR(255)); anything outside it is a
     * 400 `invalid_idempotency_key`. The header is honoured by
     * `POST /emails`, `POST /emails/batch`, received-email reply/forward,
     * campaign create, campaign follow-up create, campaign test sends,
     * campaign send and continue, event send (`POST /events/send`) and the
     * inbox sends (thread reply/forward, draft send). Do not rely on it
     * elsewhere: an endpoint that ignores it (`POST /events`, for one)
     * creates a second resource on a retry.
     *
     * The SDK does not check the length itself: the server is the authority.
     */
    public const IDEMPOTENCY_KEY_MAX_LENGTH = 255;

    private string $apiKey;
    private string $baseUrl;
    private ?string $locale;
    private TransportInterface $transport;
    private ?ResponseMeta $lastResponse = null;

    public readonly Resources\Emails $emails;
    public readonly Resources\Batch $batch;
    public readonly Resources\Domains $domains;
    public readonly Resources\Audiences $audiences;
    public readonly Resources\Contacts $contacts;
    public readonly Resources\ContactProperties $contactProperties;
    public readonly Resources\Campaigns $campaigns;
    public readonly Resources\Segments $segments;
    public readonly Resources\Topics $topics;
    public readonly Resources\Templates $templates;
    public readonly Resources\Automations $automations;
    public readonly Resources\Webhooks $webhooks;
    public readonly Resources\Logs $logs;
    public readonly Resources\Events $events;
    public readonly Resources\ApiKeys $apiKeys;
    public readonly Resources\Polls $polls;
    public readonly Resources\Account $account;
    public readonly Resources\Inboxes $inboxes;
    public readonly Resources\Suppressions $suppressions;
    public readonly Resources\Usage $usage;
    public readonly Resources\Reputation $reputation;

    /**
     * @param string $apiKey  Your API key, e.g. 'mb_xxxxxxxxx'.
     * @param array  $options 'baseUrl' (string), 'transport' (TransportInterface),
     *                        'timeout' (int seconds per request, default 30; 0 = no timeout;
     *                        long-running routes use at least 120-300 s — see
     *                        {@see CurlTransport::TIMEOUT_FLOORS}),
     *                        'maxRetries' (int automatic retries of a rate-limit 429 or a 503,
     *                        default 2; 0 disables).
     *                        'timeout'/'maxRetries' apply only to the default curl transport;
     *                        a supplied 'transport' is used as-is. 'base_url' and
     *                        'max_retries' are accepted as spellings of the same options.
     */
    public function __construct(string $apiKey, array $options = [])
    {
        if ($apiKey === '') {
            throw new \InvalidArgumentException(
                LocaleMessages::message($options['locale'] ?? null, 'auth.missingKey', 'SendDart: an API key is required, e.g. SendDart::client("mb_...").')
            );
        }
        $this->apiKey = $apiKey;
        $this->locale = $options['locale'] ?? null;
        if ($this->locale !== null && !preg_match('/^[a-zA-Z]{2,3}(?:-[a-zA-Z0-9]{2,8})*$/D', $this->locale)) {
            throw new \InvalidArgumentException('Expected a language tag for locale.');
        }
        $this->baseUrl = rtrim((string) (self::opt($options, 'baseUrl') ?? self::DEFAULT_BASE_URL), '/');
        $transport = $options['transport'] ?? new CurlTransport(
            (int) ($options['timeout'] ?? 30),
            (int) (self::opt($options, 'maxRetries') ?? 2),
            (string) parse_url($this->baseUrl, PHP_URL_PATH),
        );
        if (!$transport instanceof TransportInterface) {
            throw new \InvalidArgumentException('SendDart: "transport" must implement TransportInterface.');
        }
        $this->transport = $transport;

        $this->emails = new Resources\Emails($this);
        $this->batch = new Resources\Batch($this);
        $this->domains = new Resources\Domains($this);
        $this->audiences = new Resources\Audiences($this);
        $this->contacts = new Resources\Contacts($this);
        $this->contactProperties = new Resources\ContactProperties($this);
        $this->campaigns = new Resources\Campaigns($this);
        $this->segments = new Resources\Segments($this);
        $this->topics = new Resources\Topics($this);
        $this->templates = new Resources\Templates($this);
        $this->automations = new Resources\Automations($this);
        $this->webhooks = new Resources\Webhooks($this);
        $this->logs = new Resources\Logs($this);
        $this->events = new Resources\Events($this);
        $this->apiKeys = new Resources\ApiKeys($this);
        $this->polls = new Resources\Polls($this);
        $this->account = new Resources\Account($this);
        $this->inboxes = new Resources\Inboxes($this);
        $this->suppressions = new Resources\Suppressions($this);
        $this->usage = new Resources\Usage($this);
        $this->reputation = new Resources\Reputation($this);
    }

    /**
     * Status and headers of the most recent HTTP response this client
     * received — success or error — or null before the first call (and after
     * a network failure, which has no response). Resource methods keep
     * returning the plain decoded array; read this right after a call for
     * what only the headers carry:
     *
     * ```php
     * $senddart->emails->send([...]);
     * $rl = $senddart->lastResponse()?->rateLimit();
     * echo $rl?->remaining;   // RateLimit-Remaining
     * ```
     *
     * One value per client: it is overwritten by every request (including
     * each page an {@see autoPaginate()} loop fetches). Errors also carry
     * their own headers on {@see SendDartException::getHeaders()}.
     */
    public function lastResponse(): ?ResponseMeta
    {
        return $this->lastResponse;
    }

    /**
     * Iterate every item of a cursor-paginated list, fetching pages lazily.
     *
     * `$listPage` is called with the params for each page — pass a list
     * method, or a closure for one that needs an id or a required filter.
     * After each page the cursor advances to the last item's id ('after')
     * while the response says 'has_more'.
     *
     * ```php
     * foreach ($senddart->autoPaginate([$senddart->campaigns, 'list'], ['limit' => 100]) as $campaign) { … }
     * foreach ($senddart->autoPaginate(
     *     fn (array $p) => $senddart->contacts->list(['domain' => 'yourdomain.com'] + $p),
     *     ['limit' => 100],
     * ) as $contact) { … }
     * ```
     *
     * Walks forward only: an 'after' in $params is the starting cursor, and
     * 'before' is rejected. Not for the non-paginated endpoints
     * (e.g. `campaigns->batches()`, `emails->sources()`).
     *
     * The cursor is the last row's 'id', or its 'email_id' for rows that have
     * no id of their own (`polls->list()`). A page that says 'has_more' but
     * offers nothing to continue from (no rows, or a last row with neither
     * key) throws a `pagination_error` instead of ending early and passing a
     * partial list off as the whole one. A cursor that repeats ends the walk,
     * so a server that ignores 'after' cannot loop forever.
     *
     * @param callable(array): array $listPage
     * @param array                  $params   First-page params (limit, filters, optional 'after').
     *
     * @return \Generator<int, array> Each list item, in API order.
     *
     * @throws SendDartException from the page fetch that failed, or named
     *                           `pagination_error` (status 0) as described above.
     */
    public function autoPaginate(callable $listPage, array $params = []): \Generator
    {
        if (isset($params['before'])) {
            throw new \InvalidArgumentException(LocaleMessages::message($this->locale, 'pagination.forward', "SendDart: autoPaginate() pages forward with 'after'; 'before' is not supported."));
        }
        while (true) {
            $page = $listPage($params);
            $data = is_array($page['data'] ?? null) ? $page['data'] : [];
            foreach ($data as $item) {
                yield $item;
            }
            if (empty($page['has_more'])) {
                return;
            }
            $cursor = self::pageCursor($data === [] ? null : $data[array_key_last($data)]);
            if ($cursor === null) {
                throw new SendDartException(
                    LocaleMessages::message($this->locale, 'pagination.cursor', "SendDart: autoPaginate() got a page that reports 'has_more' but whose last row has no 'id' or "
                    . "'email_id' to continue from — stopping here would silently drop the remaining rows."),
                    0,
                    'pagination_error'
                );
            }
            if (isset($params['after']) && (string) $params['after'] === $cursor) {
                return;
            }
            $params['after'] = $cursor;
        }
    }

    /** The 'after' cursor a row offers: its 'id', else its 'email_id'; null when it has neither. */
    private static function pageCursor(mixed $row): ?string
    {
        if (!is_array($row)) {
            return null;
        }
        foreach (['id', 'email_id'] as $key) {
            $value = $row[$key] ?? null;
            if ((is_string($value) || is_int($value)) && (string) $value !== '') {
                return (string) $value;
            }
        }

        return null;
    }

    /**
     * Perform a JSON API request.
     *
     * @param string            $method  HTTP method.
     * @param string            $path    API path beginning with '/', already URL-encoded.
     * @param array|object|null $body    JSON body (null sends none; [] sends {}). A
     *                                   list body, and the recipient lists ('to',
     *                                   'cc', 'bcc', 'reply_to') of a body or of
     *                                   each batch item, are re-indexed so an
     *                                   array with gaps (array_filter(), unset())
     *                                   is still sent as a JSON array.
     * @param array             $options 'idempotencyKey' (string; 'idempotency_key' is
     *                                   accepted too) — sent verbatim as
     *                                   Idempotency-Key. Honoured by the endpoints
     *                                   listed on {@see self::IDEMPOTENCY_KEY_MAX_LENGTH};
     *                                   1-255 characters, validated server-side.
     *
     * @return array The decoded JSON response.
     *
     * @throws SendDartException on any non-2xx response or network failure.
     */
    public function request(string $method, string $path, array|object|null $body = null, array $options = []): array
    {
        $json = null;
        if ($body !== null) {
            // An empty PHP array must serialize as a JSON object ({}), not [] —
            // every empty-body endpoint here (campaigns->send, templates->duplicate, …)
            // expects an object. List bodies (e.g. /emails/batch) are never empty.
            if (is_array($body) && $body === []) {
                $body = new \stdClass();
            } elseif (is_array($body)) {
                $body = self::reindexLists($body);
            }
            $json = json_encode($body, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE);
            if ($json === false) {
                throw new \InvalidArgumentException('SendDart: request body could not be JSON-encoded.');
            }
        }

        $headers = [
            'Authorization: Bearer ' . $this->apiKey,
            'Content-Type: application/json',
            'Accept: application/json',
            'User-Agent: ' . self::USER_AGENT,
        ];
        $idempotencyKey = self::idempotencyHeaderValue($options);
        if ($idempotencyKey !== null) {
            $headers[] = 'Idempotency-Key: ' . $idempotencyKey;
        }

        $res = $this->send($method, $path, $headers, $json);

        $decoded = $res['body'] !== '' ? json_decode($res['body'], true) : null;

        if ($res['status'] < 200 || $res['status'] >= 300) {
            throw SendDartException::fromHttpResponse($res['status'], is_array($decoded) ? $decoded : [], $this->lastResponse?->headers ?? [], $this->locale);
        }

        return is_array($decoded) ? $decoded : [];
    }

    /**
     * Like {@see request()}, but for endpoints that stream raw bytes (e.g. a
     * received-email attachment download). Returns the raw body string; error
     * responses are parsed as JSON and thrown like `request`.
     *
     * @throws SendDartException on any non-2xx response or network failure.
     */
    public function requestRaw(string $method, string $path, array $options = []): string
    {
        $headers = [
            'Authorization: Bearer ' . $this->apiKey,
            'User-Agent: ' . self::USER_AGENT,
        ];
        $idempotencyKey = self::idempotencyHeaderValue($options);
        if ($idempotencyKey !== null) {
            $headers[] = 'Idempotency-Key: ' . $idempotencyKey;
        }

        $res = $this->send($method, $path, $headers, null);

        if ($res['status'] < 200 || $res['status'] >= 300) {
            $decoded = $res['body'] !== '' ? json_decode($res['body'], true) : null;
            throw SendDartException::fromHttpResponse($res['status'], is_array($decoded) ? $decoded : [], $this->lastResponse?->headers ?? [], $this->locale);
        }

        return $res['body'];
    }

    /**
     * Run one request through the transport and record its status + headers
     * for {@see lastResponse()}.
     *
     * @param string[] $headers
     *
     * @return array{status: int, body: string}
     */
    private function send(string $method, string $path, array $headers, ?string $body): array
    {
        $this->lastResponse = null;
        if ($this->locale !== null) {
            $headers[] = 'Accept-Language: ' . $this->locale;
        }
        $res = $this->transport->request($method, $this->baseUrl . $path, $headers, $body);
        $raw = $res['headers'] ?? [];
        $this->lastResponse = new ResponseMeta($res['status'], ResponseMeta::normalize(is_array($raw) ? $raw : []));

        return $res;
    }

    /**
     * Build a query string ('' or '?a=b&c=d') from params. Nulls are dropped;
     * booleans become 'true'/'false'.
     */
    public function query(array $params): string
    {
        $clean = [];
        foreach ($params as $key => $value) {
            if ($value === null) {
                continue;
            }
            if (is_bool($value)) {
                $value = $value ? 'true' : 'false';
            }
            $clean[$key] = $value;
        }
        if ($clean === []) {
            return '';
        }
        return '?' . http_build_query($clean, '', '&', PHP_QUERY_RFC3986);
    }

    public function pathSegment(string $id): string
    {
        return self::e($id, $this->locale);
    }

    /**
     * Percent-encode a single path segment, so an id like '../api-keys' can't
     * traverse the URL path and forge a request to a different endpoint.
     *
     * An empty id, '.' and '..' are refused before any request: none of them
     * survives as a segment ('/campaigns/' is the collection, '/campaigns/..'
     * the parent resource), so the call would land on a different endpoint
     * than the one asked for.
     *
     * @throws SendDartException named `validation_error` (status 0: nothing was sent).
     */
    public static function e(string $segment, ?string $locale = null): string
    {
        if ($segment === '' || $segment === '.' || $segment === '..') {
            throw new SendDartException(
                LocaleMessages::message($locale, 'validation.pathId', 'SendDart: ' . var_export($segment, true)
                . ' is not a usable id — a URL path segment cannot be empty, "." or "..".'),
                0,
                'validation_error'
            );
        }

        return rawurlencode($segment);
    }

    /**
     * Read an option the SDK itself consumes, in either spelling: the
     * documented one ('idempotencyKey', 'audienceId', 'on_conflict') or its
     * camelCase / snake_case twin ('idempotency_key', 'audience_id',
     * 'onConflict'). The documented spelling wins when both are set. Accepting
     * both means a mis-cased 'idempotency_key' can never be dropped silently,
     * which would turn a retry-safe send into a plain one.
     *
     * @internal
     *
     * @return mixed The value, or null when neither spelling is set (or set to null).
     */
    public static function opt(array $params, string $key): mixed
    {
        foreach (self::spellings($key) as $name) {
            if (isset($params[$name])) {
                return $params[$name];
            }
        }

        return null;
    }

    /**
     * Both spellings of an option key, the given one first:
     * 'audienceId' => ['audienceId', 'audience_id'], 'domain' => ['domain'].
     *
     * @internal
     *
     * @return string[]
     */
    public static function spellings(string $key): array
    {
        $camel = lcfirst(str_replace('_', '', ucwords($key, '_')));
        $snake = strtolower((string) preg_replace('/(?<!^)[A-Z]/', '_$0', $key));

        return array_values(array_unique([$key, $camel, $snake]));
    }

    /**
     * Make the arrays that must be JSON arrays into PHP lists. json_encode()
     * turns an array whose keys are not 0..n-1 into a JSON OBJECT, so a batch
     * or a recipient list that went through array_filter() or unset() would
     * reach the API as {"0": …, "2": …} and be refused.
     *
     * A body whose keys are all integers is a list of payloads (POST
     * /emails/batch): it is re-indexed, and so are the recipient lists of
     * each item. Otherwise only the body's own recipient lists are.
     */
    private static function reindexLists(array $body): array
    {
        if (array_filter(array_keys($body), 'is_string') === []) {
            return array_map(
                static fn ($item) => is_array($item) ? self::reindexRecipients($item) : $item,
                array_values($body)
            );
        }

        return self::reindexRecipients($body);
    }

    private static function reindexRecipients(array $payload): array
    {
        foreach (['to', 'cc', 'bcc', 'reply_to'] as $key) {
            if (isset($payload[$key]) && is_array($payload[$key])) {
                $payload[$key] = array_values($payload[$key]);
            }
        }

        return $payload;
    }

    /**
     * The `Idempotency-Key` value to send, or null when the caller supplied none.
     *
     * The gate is "present, scalar, and non-empty once stringified" rather than
     * `!empty()`: PHP's empty() is also true for the string '0' and the integer
     * 0, and both are VALID keys — the API accepts 1-255 characters. Dropping
     * one turned an idempotent send into a plain one silently, so a transport
     * retry on 429/503 could deliver the same email twice. Only a genuinely
     * absent, empty, non-scalar or boolean value is skipped.
     */
    private static function idempotencyHeaderValue(array $options): ?string
    {
        // 'idempotency_key' (the header's own casing, and the other SDKs'
        // spelling) is read too, so a mis-cased key is never dropped silently.
        $raw = self::opt($options, 'idempotencyKey');
        if ($raw === null || is_bool($raw) || !is_scalar($raw)) {
            return null;
        }
        $key = (string) $raw;

        return $key === '' ? null : $key;
    }
}
