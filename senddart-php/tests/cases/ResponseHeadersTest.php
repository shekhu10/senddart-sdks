<?php

declare(strict_types=1);

use SendDart\Exceptions\SendDartException;
use SendDart\RateLimit;
use SendDart\ResponseMeta;
use SendDart\Transport\CurlTransport;

// ---- lastResponse(): status + headers of the latest success ----
[$mb, $t] = make_client();
check_same('lastResponse: null before the first call', null, $mb->lastResponse());

$t->queue(200, ['object' => 'email', 'id' => 'em_1'], [
    'RateLimit-Limit' => '10', 'RateLimit-Remaining' => '7', 'RateLimit-Reset' => '1', 'X-Request-Id' => 'req_1',
]);
$mb->emails->send(['from' => 'a@acme.com', 'to' => 'b@example.com', 'subject' => 's', 'text' => 't']);
$meta = $mb->lastResponse();
check('lastResponse: ResponseMeta after a call', $meta instanceof ResponseMeta);
check_same('lastResponse: status', 200, $meta?->status);
check_same('lastResponse: header names lower-cased', 'req_1', $meta?->headers['x-request-id'] ?? null);
check_same('lastResponse: header() is case-insensitive', '7', $meta?->header('RATELIMIT-REMAINING'));
check_same('lastResponse: absent header is null', null, $meta?->header('retry-after'));
$rl = $meta?->rateLimit();
check('lastResponse: rateLimit() typed helper', $rl instanceof RateLimit);
check_same('rateLimit: limit', 10, $rl?->limit);
check_same('rateLimit: remaining', 7, $rl?->remaining);
check_same('rateLimit: reset', 1, $rl?->reset);
check_same('rateLimit: retryAfter absent', null, $rl?->retryAfter);

// Raw "Name: value" lines from a transport are accepted too; repeats are joined.
$t->queue(200, ['object' => 'list', 'data' => []], ['Retry-After: 3', 'Vary: Accept', 'Vary: Origin']);
$mb->domains->list();
check_same('lastResponse: raw header lines parsed', '3', $mb->lastResponse()?->header('Retry-After'));
check_same('lastResponse: repeated header joined', 'Accept, Origin', $mb->lastResponse()?->header('vary'));
check_same('lastResponse: retryAfter only → rateLimit present', 3, $mb->lastResponse()?->rateLimit()?->retryAfter);
check_same('lastResponse: retryAfter only → limit null', null, $mb->lastResponse()?->rateLimit()?->limit);

$t->queue(200, ['object' => 'list', 'data' => []]);
$mb->domains->list();
check_same('lastResponse: no headers → []', [], $mb->lastResponse()?->headers);
check_same('lastResponse: no rate-limit headers → null', null, $mb->lastResponse()?->rateLimit());

// requestRaw() records it too.
$t->queue(200, "Type,Host\r\n", ['Content-Type' => 'text/csv']);
$mb->domains->recordsCsv('dom_1');
check_same('lastResponse: raw-body call recorded', 'text/csv', $mb->lastResponse()?->header('content-type'));

// ---- errors carry their headers (429 is the useful case) ----
$t->queue(429, ['statusCode' => 429, 'name' => 'rate_limit_exceeded', 'message' => 'Too many requests.'], [
    'RateLimit-Limit' => '10', 'RateLimit-Remaining' => '0', 'RateLimit-Reset' => '4', 'Retry-After' => '4',
]);
$caught = null;
try {
    $mb->emails->send(['from' => 'a@acme.com', 'to' => 'b@example.com', 'subject' => 's', 'text' => 't']);
} catch (SendDartException $e) {
    $caught = $e;
}
check_same('error headers: status', 429, $caught?->getStatusCode());
check_same('error headers: getHeader()', '4', $caught?->getHeader('Retry-After'));
check_same('error headers: getHeaders() lower-cased', '0', $caught?->getHeaders()['ratelimit-remaining'] ?? null);
check_same('error headers: rateLimit remaining', 0, $caught?->getRateLimit()?->remaining);
check_same('error headers: rateLimit retryAfter', 4, $caught?->getRateLimit()?->retryAfter);
check_same('error headers: lastResponse also set on error', 429, $mb->lastResponse()?->status);
check_same('error headers: fromResponse() keeps no headers', [], SendDartException::fromResponse(500, [])->getHeaders());
check_same('error headers: none → rateLimit null', null, SendDartException::fromResponse(500, [])->getRateLimit());

// ---- RateLimit parsing edge cases ----
check_same('rateLimit: non-numeric values → null', null, RateLimit::fromHeaders(['ratelimit-limit' => 'abc'])?->limit);
check_same('rateLimit: past HTTP-date Retry-After → 0', 0, RateLimit::fromHeaders(['retry-after' => 'Wed, 21 Oct 2015 07:28:00 GMT'])?->retryAfter);
$future = RateLimit::fromHeaders(['retry-after' => gmdate('D, d M Y H:i:s', time() + 120) . ' GMT'])?->retryAfter;
check('rateLimit: future HTTP-date Retry-After → seconds from now', $future !== null && $future > 100 && $future <= 120);
check_same('rateLimit: unrelated headers → null', null, RateLimit::fromHeaders(['content-type' => 'application/json']));

// ---- CurlTransport passes the final attempt's headers through the retry loop ----
class HeaderScriptedTransport extends CurlTransport
{
    public int $calls = 0;
    protected function perform(string $method, string $url, array $headers, ?string $body): array
    {
        $this->calls++;
        return $this->calls === 1
            ? ['status' => 429, 'body' => '{}', 'retryAfter' => '0', 'headers' => ['ratelimit-remaining' => '0', 'retry-after' => '0']]
            : ['status' => 200, 'body' => '{"id":"x"}', 'retryAfter' => null, 'headers' => ['ratelimit-remaining' => '9']];
    }
    protected function sleepSeconds(float $seconds): void
    {
    }
}
$ht = new HeaderScriptedTransport(30, 2);
$res = $ht->request('GET', 'https://x/', [], null);
check_same('curl transport: retried once', 2, $ht->calls);
check_same('curl transport: final headers returned', ['ratelimit-remaining' => '9'], $res['headers'] ?? null);
$mb2 = \SendDart\SendDart::client('mb_test_key', ['transport' => $ht]);
$mb2->polls->list();
check_same('curl transport: headers reach lastResponse()', 9, $mb2->lastResponse()?->rateLimit()?->remaining);

// ---- autoPaginate(): lazily walks every page with after=<last id> ----
[$mb, $t] = make_client();
$t->queue(200, ['object' => 'list', 'has_more' => true, 'data' => [['id' => 'c_1'], ['id' => 'c_2']]]);
$t->queue(200, ['object' => 'list', 'has_more' => true, 'data' => [['id' => 'c_3']]]);
$t->queue(200, ['object' => 'list', 'has_more' => false, 'data' => [['id' => 'c_4']]]);
$gen = $mb->autoPaginate([$mb->campaigns, 'list'], ['limit' => 2]);
check('autoPaginate: returns a Generator', $gen instanceof Generator);
check_same('autoPaginate: lazy — nothing fetched before iterating', 0, count($t->requests));
$ids = [];
foreach ($gen as $item) {
    $ids[] = $item['id'];
}
check_same('autoPaginate: every item in order', ['c_1', 'c_2', 'c_3', 'c_4'], $ids);
check_same('autoPaginate: three pages fetched', 3, count($t->requests));
$paths = array_map(static fn (array $r): string => substr($r['url'], strlen(\SendDart\Client::DEFAULT_BASE_URL)), $t->requests);
check_same('autoPaginate: cursor advances via after=<last id>', [
    '/campaigns?limit=2', '/campaigns?limit=2&after=c_2', '/campaigns?limit=2&after=c_3',
], $paths);

// A closure supplies the required filter / path id.
[$mb, $t] = make_client();
$t->queue(200, ['object' => 'list', 'has_more' => true, 'data' => [['id' => 'ct_1']]]);
$t->queue(200, ['object' => 'list', 'has_more' => false, 'data' => []]);
$all = iterator_to_array($mb->autoPaginate(
    fn (array $p) => $mb->contacts->list(['domain' => 'yourdomain.com'] + $p),
    ['limit' => 1],
), false);
check_same('autoPaginate: closure items', [['id' => 'ct_1']], $all);
check_same('autoPaginate: closure keeps the filter on later pages', '/contacts?domain=yourdomain.com&limit=1&after=ct_1', $t->lastPath());

// Stops on has_more=false even with a full page, and on an empty page.
[$mb, $t] = make_client();
$t->queue(200, ['object' => 'list', 'has_more' => false, 'data' => [['id' => 'a'], ['id' => 'b']]]);
check_same('autoPaginate: single page', 2, count(iterator_to_array($mb->autoPaginate([$mb->webhooks, 'list']), false)));
check_same('autoPaginate: single request', 1, count($t->requests));

// Breaking out early stops fetching.
[$mb, $t] = make_client();
$t->queue(200, ['object' => 'list', 'has_more' => true, 'data' => [['id' => 'a'], ['id' => 'b']]]);
foreach ($mb->autoPaginate([$mb->webhooks, 'list']) as $item) {
    break;
}
check_same('autoPaginate: early break fetches no further page', 1, count($t->requests));

// An error on a later page propagates from the loop.
[$mb, $t] = make_client();
$t->queue(200, ['object' => 'list', 'has_more' => true, 'data' => [['id' => 'a']]]);
$t->queue(500, ['statusCode' => 500, 'name' => 'application_error', 'message' => 'boom']);
$seen = 0;
$caught = null;
try {
    foreach ($mb->autoPaginate([$mb->webhooks, 'list']) as $item) {
        $seen++;
    }
} catch (SendDartException $e) {
    $caught = $e;
}
check_same('autoPaginate: items before the failing page were yielded', 1, $seen);
check_same('autoPaginate: page error propagates', 500, $caught?->getStatusCode());

$caught = null;
try {
    iterator_to_array($mb->autoPaginate([$mb->webhooks, 'list'], ['before' => 'x']));
} catch (InvalidArgumentException $e) {
    $caught = $e;
}
check('autoPaginate: before is rejected', $caught instanceof InvalidArgumentException);
