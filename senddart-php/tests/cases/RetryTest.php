<?php

declare(strict_types=1);

use SendDart\Transport\CurlTransport;

/**
 * Drives the retry/backoff loop in CurlTransport without real network I/O by
 * overriding perform() (returns scripted statuses) and sleepSeconds() (records
 * waits instead of sleeping).
 */
const RATE_LIMITED = '{"statusCode":429,"name":"rate_limit_exceeded","message":"Slow down."}';

class ScriptedCurlTransport extends CurlTransport
{
    /** @var array<int, array{status: int, retryAfter?: ?string, body?: string}> */
    private array $script;
    public int $calls = 0;
    /** @var float[] */
    public array $waits = [];

    /**
     * A 429 step without a 'body' is a rate limit (rate_limit_exceeded) — the
     * only 429 the transport retries; give a 'body' for any other.
     *
     * @param array<int, array{status: int, retryAfter?: ?string, body?: string}> $script
     */
    public function __construct(array $script, int $timeoutSeconds = 30, int $maxRetries = 2)
    {
        parent::__construct($timeoutSeconds, $maxRetries);
        $this->script = $script;
    }

    protected function perform(string $method, string $url, array $headers, ?string $body): array
    {
        $step = $this->script[$this->calls] ?? $this->script[count($this->script) - 1];
        $this->calls++;
        $body = $step['body'] ?? ($step['status'] === 429 ? RATE_LIMITED : '{}');
        return ['status' => $step['status'], 'body' => $body, 'retryAfter' => $step['retryAfter'] ?? null];
    }

    protected function sleepSeconds(float $seconds): void
    {
        $this->waits[] = $seconds;
    }
}

// ---- 429 exhausts retries: maxRetries=2 → 3 attempts, 2 waits, returns last ----
$t = new ScriptedCurlTransport([['status' => 429]], 30, 2);
$res = $t->request('POST', 'https://x/', [], null);
check_same('retry: 429 attempt count = maxRetries+1', 3, $t->calls);
check_same('retry: 429 wait count = maxRetries', 2, count($t->waits));
check_same('retry: returns final status after exhausting', 429, $res['status']);

// ---- retryable then success: stops as soon as a non-retryable status arrives ----
$t = new ScriptedCurlTransport([['status' => 503], ['status' => 200]], 30, 2);
$res = $t->request('GET', 'https://x/', [], null);
check_same('retry: 503→200 makes 2 attempts', 2, $t->calls);
check_same('retry: 503→200 waits once', 1, count($t->waits));
check_same('retry: 503→200 returns 200', 200, $res['status']);

// ---- non-retryable 5xx is NOT retried ----
$t = new ScriptedCurlTransport([['status' => 500]], 30, 2);
$res = $t->request('POST', 'https://x/', [], null);
check_same('retry: 500 not retried (single attempt)', 1, $t->calls);
check_same('retry: 500 no waits', 0, count($t->waits));

// ---- maxRetries=0 disables retrying even on 429 ----
$t = new ScriptedCurlTransport([['status' => 429]], 30, 0);
$res = $t->request('POST', 'https://x/', [], null);
check_same('retry: maxRetries=0 → single attempt', 1, $t->calls);
check_same('retry: maxRetries=0 → no waits', 0, count($t->waits));

// ---- exponential backoff when Retry-After absent: 0.5, 1.0 ----
$t = new ScriptedCurlTransport([['status' => 429]], 30, 2);
$t->request('POST', 'https://x/', [], null);
check_same('backoff: exponential attempt 0 = 0.5s', 0.5, $t->waits[0]);
check_same('backoff: exponential attempt 1 = 1.0s', 1.0, $t->waits[1]);

// ---- Retry-After numeric seconds is honored verbatim ----
$t = new ScriptedCurlTransport([['status' => 429, 'retryAfter' => '5'], ['status' => 200]], 30, 2);
$t->request('POST', 'https://x/', [], null);
check_same('backoff: Retry-After "5" → 5.0s', 5.0, $t->waits[0]);

// ---- Retry-After of exactly the 30s cap is still waited out and retried ----
$t = new ScriptedCurlTransport([['status' => 429, 'retryAfter' => '30'], ['status' => 200]], 30, 2);
$res = $t->request('POST', 'https://x/', [], null);
check_same('backoff: Retry-After "30" honored', [30.0], $t->waits);
check_same('backoff: Retry-After "30" retried', 200, $res['status']);

// ---- Retry-After over the cap: no sleep, no early retry — the error surfaces with the wait ----
foreach ([[429, RATE_LIMITED], [503, '{}']] as [$status, $errorBody]) {
    $t = new ScriptedCurlTransport([['status' => $status, 'retryAfter' => '120', 'body' => $errorBody], ['status' => 200]], 30, 2);
    $res = $t->request('GET', 'https://x/', [], null);
    check_same("retry-after over cap ({$status}): single attempt", 1, $t->calls);
    check_same("retry-after over cap ({$status}): no sleep", [], $t->waits);
    check_same("retry-after over cap ({$status}): response returned", $status, $res['status']);
    check_same("retry-after over cap ({$status}): retry-after header kept", '120', $res['headers']['retry-after'] ?? null);

    $fresh = new ScriptedCurlTransport([['status' => $status, 'retryAfter' => '120', 'body' => $errorBody], ['status' => 200]], 30, 2);
    $mb = \SendDart\SendDart::client('mb_test_key', ['transport' => $fresh]);
    $caught = null;
    try {
        $mb->emails->get('em_1');
    } catch (\SendDart\Exceptions\SendDartException $e) {
        $caught = $e;
    }
    check_same("retry-after over cap ({$status}): thrown with the status", $status, $caught?->getStatusCode());
    check_same("retry-after over cap ({$status}): getRetryAfter() uncapped", 120, $caught?->getRetryAfter());
}

// ---- quota 429s are permanent: never retried ----
foreach (['daily_quota_exceeded', 'monthly_quota_exceeded', 'contact_limit_reached',
    'automation_quota_exceeded', 'ai_credits_exceeded', 'max_active_keys'] as $name) {
    $t = new ScriptedCurlTransport([
        ['status' => 429, 'retryAfter' => '1', 'body' => (string) json_encode(['statusCode' => 429, 'name' => $name, 'message' => 'x'])],
        ['status' => 200],
    ], 30, 2);
    $res = $t->request('POST', 'https://x/emails', [], '{}');
    check_same("retry: {$name} not retried", 1, $t->calls);
    check_same("retry: {$name} no waits", [], $t->waits);
    check_same("retry: {$name} returned", 429, $res['status']);
}

// ---- a 429 without a rate-limit name is not retried either ----
foreach (['{}', 'proxy says no', '{"name":"something_new"}'] as $raw) {
    $t = new ScriptedCurlTransport([['status' => 429, 'body' => $raw], ['status' => 200]], 30, 2);
    $t->request('GET', 'https://x/', [], null);
    check_same('retry: unnamed 429 not retried (' . $raw . ')', 1, $t->calls);
}

// ---- reputation_limit_exceeded is retried only when marked retryable ----
$reputationLimited = static fn (?array $reputation): string => (string) json_encode(
    ['statusCode' => 429, 'name' => 'reputation_limit_exceeded', 'message' => 'x']
    + ($reputation === null ? [] : ['reputation' => $reputation])
);
$t = new ScriptedCurlTransport([
    ['status' => 429, 'body' => $reputationLimited(['retryable' => true, 'scope' => 'domain'])],
    ['status' => 200],
], 30, 2);
$res = $t->request('POST', 'https://x/emails', [], '{}');
check_same('retry: retryable reputation limit retried', 2, $t->calls);
check_same('retry: retryable reputation limit then 200', 200, $res['status']);
foreach ([['retryable' => false], ['retryable' => 'true'], ['scope' => 'tenant'], null] as $reputation) {
    $t = new ScriptedCurlTransport([['status' => 429, 'body' => $reputationLimited($reputation)], ['status' => 200]], 30, 2);
    $t->request('POST', 'https://x/emails', [], '{}');
    check_same('retry: reputation limit ' . json_encode($reputation) . ' not retried', 1, $t->calls);
}

// ---- Retry-After HTTP-date in the past → 0 (negative floored) ----
$t = new ScriptedCurlTransport([
    ['status' => 429, 'retryAfter' => 'Wed, 21 Oct 2015 07:28:00 GMT'],
    ['status' => 200],
], 30, 2);
$t->request('POST', 'https://x/', [], null);
check_same('backoff: past HTTP-date → 0s', 0.0, $t->waits[0]);

// ---- unparseable Retry-After falls back to exponential backoff ----
$t = new ScriptedCurlTransport([['status' => 429, 'retryAfter' => 'not-a-date'], ['status' => 200]], 30, 2);
$t->request('POST', 'https://x/', [], null);
check_same('backoff: unparseable Retry-After → exponential 0.5s', 0.5, $t->waits[0]);

// ---- client options thread timeout/maxRetries into the default transport ----
$mb = \SendDart\SendDart::client('mb_test_key', ['timeout' => 5, 'maxRetries' => 4]);
check('client: constructs with timeout/maxRetries options', $mb instanceof \SendDart\Client);

// ---- per-route timeout floors (POST only; 0 stays off; a longer timeout wins) ----
class TimeoutProbe extends CurlTransport
{
    public function probe(string $method, string $url): int
    {
        return $this->timeoutFor($method, $url);
    }
}
$floors = [
    '/emails/batch' => 120,
    '/contacts/batch?on_conflict=skip' => 120,
    '/audiences/aud_1/contacts/batch' => 120,
    '/audiences/aud_1/contacts/import?segment_id=s' => 300,
    '/audiences/aud_1/contacts/import/preview' => 300,
    '/audiences/aud_1/contacts/import-sheet' => 120,
    '/automations/auto_1/ai' => 120,
    '/segments/seg_1/move' => 300,
];
$probe = new TimeoutProbe(30, 2);
foreach ($floors as $path => $floor) {
    check_same("timeout floor: POST {$path}", $floor, $probe->probe('POST', 'https://www.senddart.com/api' . $path));
}
foreach (['/emails', '/audiences/aud_1/contacts/import/upload', '/audiences/aud_1/contacts', '/segments',
    '/automations/auto_1/steps', '/contacts/c_1/segments/move'] as $path) {
    check_same("timeout floor: POST {$path} keeps the configured timeout", 30, $probe->probe('POST', 'https://www.senddart.com/api' . $path));
}
check_same('timeout floor: GET is not floored', 30, $probe->probe('GET', 'https://www.senddart.com/api/segments/seg_1/move'));
check_same('timeout floor: a longer timeout wins', 600, (new TimeoutProbe(600, 2))->probe('POST', 'https://x/api/emails/batch'));
check_same('timeout floor: timeout 0 stays off', 0, (new TimeoutProbe(0, 2))->probe('POST', 'https://x/api/emails/batch'));

// The resource methods really hit the floored routes.
$routes = [];
[$mbr, $tr] = make_client();
$mbr->batch->send([['from' => 'a@yourdomain.com', 'to' => ['b@yourdomain.com'], 'subject' => 's', 'html' => 'h']]);
$routes[] = $tr->last();
$mbr->contacts->batch(['domain' => 'yourdomain.com', 'contacts' => [['email' => 'a@b.com']]]);
$routes[] = $tr->last();
$mbr->contacts->import(['audienceId' => 'aud_1', 'csv' => "email\na@b.com"]);
$routes[] = $tr->last();
$mbr->contacts->previewImport(['audienceId' => 'aud_1', 'storage_key' => 'k']);
$routes[] = $tr->last();
$mbr->audiences->importSheet('aud_1', ['url' => 'https://docs.google.com/x']);
$routes[] = $tr->last();
$mbr->automations->createWithAi('auto_1', ['prompt' => 'welcome series']);
$routes[] = $tr->last();
$mbr->segments->move('seg_1', ['destination_id' => 'seg_2', 'all' => true]);
$routes[] = $tr->last();
check_same(
    'timeout floor: resource methods reach the floored routes',
    [120, 120, 300, 300, 120, 120, 300],
    array_map(static fn (array $r): int => $probe->probe($r['method'], $r['url']), $routes)
);

// ---- network errors are never retried, and surface as network_error ----
class FailingCurlTransport extends CurlTransport
{
    public int $calls = 0;
    protected function perform(string $method, string $url, array $headers, ?string $body): array
    {
        $this->calls++;
        throw new \SendDart\Exceptions\SendDartException('Network error: Operation timed out', 0, 'network_error');
    }
}
$ft = new FailingCurlTransport(30, 2);
$mbf = \SendDart\SendDart::client('mb_test_key', ['transport' => $ft]);
$caught = null;
try {
    $mbf->emails->send(['from' => 'a@yourdomain.com', 'to' => ['b@yourdomain.com'], 'subject' => 's', 'html' => 'h'],
        ['idempotencyKey' => 'order-1']);
} catch (\SendDart\Exceptions\SendDartException $e) {
    $caught = $e;
}
check_same('network error: name', 'network_error', $caught?->getName());
check_same('network error: status 0', 0, $caught?->getStatusCode());
check_same('network error: a keyed POST is attempted exactly once', 1, $ft->calls);
