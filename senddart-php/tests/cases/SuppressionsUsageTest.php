<?php

declare(strict_types=1);

use SendDart\Exceptions\SendDartException;

$supp = ['object' => 'suppression', 'id' => '12', 'email' => 'a@x.com', 'origin' => 'manual',
    'domain' => null, 'created_at' => '2026-11-21T00:00:00.000Z'];

// ---- suppressions ----
[$mb, $t] = make_client();
$t->queue(201, $supp);
$res = $mb->suppressions->create(['email' => 'a@x.com']);
check_same('suppressions.create: method', 'POST', $t->last()['method']);
check_same('suppressions.create: path', '/suppressions', $t->lastPath());
check_same('suppressions.create: body', ['email' => 'a@x.com'], $t->lastJson());
check_same('suppressions.create: decoded', $supp, $res);

$mb->suppressions->list();
check_same('suppressions.list: path', '/suppressions', $t->lastPath());
$mb->suppressions->list(['limit' => 10, 'after' => '12', 'origin' => 'bounce', 'search' => 'x.com',
    'created_after' => '2026-11-01T00:00:00Z']);
check_same('suppressions.list: filters', '/suppressions?limit=10&after=12&origin=bounce&search=x.com&created_after=2026-11-01T00%3A00%3A00Z', $t->lastPath());

$mb->suppressions->get('a+b@x.com');
check_same('suppressions.get: email escaped', '/suppressions/a%2Bb%40x.com', $t->lastPath());
$t->queue(200, ['object' => 'suppression', 'id' => '12', 'email' => 'a@x.com', 'deleted' => true]);
$res = $mb->suppressions->remove('12');
check_same('suppressions.remove: method', 'DELETE', $t->last()['method']);
check_same('suppressions.remove: path', '/suppressions/12', $t->lastPath());
check_same('suppressions.remove: decoded', true, $res['deleted']);

$t->queue(200, ['object' => 'list', 'data' => [$supp], 'skipped' => [['email' => 'bad', 'reason' => 'invalid']]]);
$res = $mb->suppressions->batchAdd(['emails' => ['a@x.com', 'bad']]);
check_same('suppressions.batchAdd: path', '/suppressions/batch/add', $t->lastPath());
check_same('suppressions.batchAdd: body', ['emails' => ['a@x.com', 'bad']], $t->lastJson());
check_same('suppressions.batchAdd: skipped reason', 'invalid', $res['skipped'][0]['reason']);
$mb->suppressions->batchRemove(['ids' => ['12'], 'emails' => ['b@x.com']]);
check_same('suppressions.batchRemove: path', '/suppressions/batch/remove', $t->lastPath());
check_same('suppressions.batchRemove: body', ['ids' => ['12'], 'emails' => ['b@x.com']], $t->lastJson());

// ---- usage ----
$t->queue(200, ['object' => 'usage', 'transactional' => ['monthly' => ['used' => 3, 'limit' => null]]]);
$res = $mb->usage->get();
check_same('usage.get: path', '/usage', $t->lastPath());
check_same('usage.get: unlimited is null', null, $res['transactional']['monthly']['limit']);

// ---- reputation (sending capacity) ----
$capacity = json_decode((string) file_get_contents(__DIR__ . '/../fixtures/reputation-get.json'), true);
$t->queue(200, $capacity);
$res = $mb->reputation->get();
check_same('reputation.get: method', 'GET', $t->last()['method']);
check_same('reputation.get: path', '/reputation', $t->lastPath());
check_same('reputation.get: no body', null, $t->last()['body']);
check_auth('reputation.get', $t->last());
check_same('reputation.get: decoded in full', $capacity, $res);
check_same('reputation.get: object', 'sending_capacity', $res['object']);
check_same('reputation.get: support_email', 'support@senddart.com', $res['support_email']);
$acct = $res['account'];
check_same('reputation.get: account scope', 'account', $acct['scope']);
check('reputation.get: account has no domain_id', !array_key_exists('domain_id', $acct));
check_same('reputation.get: account status', 'healthy', $acct['status']);
check_same('reputation.get: account label', 'Warming up', $acct['label']);
check('reputation.get: account summary', str_starts_with($acct['summary'], 'Stage 2 of 4'));
check_same('reputation.get: account reason', 'warming_up', $acct['reason']);
check('reputation.get: account cause null kept', array_key_exists('cause', $acct) && $acct['cause'] === null);
check_same('reputation.get: account stage', 2, $acct['stage']);
check_same('reputation.get: account max_stage', 4, $acct['max_stage']);
check_same('reputation.get: account sending', true, $acct['sending']);
check_same('reputation.get: account first_send_at', '2026-11-14T09:00:00.000Z', $acct['first_send_at']);
check_same('reputation.get: account hourly', ['limit' => 300, 'used' => 25, 'remaining' => 275,
    'resets_at' => '2026-11-18T09:12:40.000Z'], $acct['hourly']);
check_same('reputation.get: account daily', ['limit' => 2000, 'used' => 98, 'remaining' => 1902,
    'resets_at' => '2026-11-18T10:02:11.000Z'], $acct['daily']);
check_same('reputation.get: account next_stage', [
    'stage' => 3, 'hourly_limit' => 1000, 'daily_limit' => 10000,
    'requires' => ['days_since_first_send' => 7, 'accepted_emails' => 2000],
    'progress' => ['days_since_first_send' => 4, 'accepted_emails' => 1025],
], $acct['next_stage']);
check_same('reputation.get: account lifted_by', 'next_stage', $acct['lifted_by']);
check('reputation.get: account lifts_when', str_starts_with($acct['lifts_when'], 'Stage 3 (1,000 recipients'));
check_same('reputation.get: one domain', 1, count($res['domains']));
$dom = $res['domains'][0];
check_same('reputation.get: domain scope', 'domain', $dom['scope']);
check_same('reputation.get: domain_id', '4ef9a417-02e9-4d39-ad75-9611e0fcc33c', $dom['domain_id']);
check_same('reputation.get: domain_name', 'example.com', $dom['domain_name']);
check_same('reputation.get: domain_key', 'example.com', $dom['domain_key']);
check_same('reputation.get: domain status', 'throttled', $dom['status']);
check_same('reputation.get: domain label', 'Limited', $dom['label']);
check_same('reputation.get: domain reason', 'complaint_throttle', $dom['reason']);
check_same('reputation.get: domain cause', 'complaints', $dom['cause']);
check_same('reputation.get: domain stage', 2, $dom['stage']);
check_same('reputation.get: domain max_stage', 4, $dom['max_stage']);
check_same('reputation.get: domain sending', true, $dom['sending']);
check_same('reputation.get: domain hourly remaining', 0, $dom['hourly']['remaining']);
check_same('reputation.get: domain daily used', 98, $dom['daily']['used']);
check('reputation.get: domain next_stage null kept', array_key_exists('next_stage', $dom) && $dom['next_stage'] === null);
check_same('reputation.get: domain lifted_by', 'recovery', $dom['lifted_by']);
check('reputation.get: domain lifts_when', str_starts_with($dom['lifts_when'], 'The limit lifts on its own'));
// A window with no limit, and enum values newer than this SDK, decode as-is.
$t->queue(200, ['object' => 'sending_capacity', 'account' => ['scope' => 'account', 'status' => 'some_new_status',
    'reason' => null, 'lifted_by' => null, 'lifts_when' => null, 'first_send_at' => null, 'next_stage' => null,
    'hourly' => ['limit' => null, 'used' => 0, 'remaining' => null, 'resets_at' => null]],
    'domains' => [], 'support_email' => 'support@senddart.com']);
$res = $mb->reputation->get();
check_same('reputation.get: unknown status passes through', 'some_new_status', $res['account']['status']);
check_same('reputation.get: no-limit window', ['limit' => null, 'used' => 0, 'remaining' => null, 'resets_at' => null],
    $res['account']['hourly']);
check_same('reputation.get: no domains', [], $res['domains']);

// ---- api keys: create / update / remove ----
$t->queue(201, ['id' => '42', 'object' => 'api_key', 'token' => 'mb_secret', 'domain_id' => 'd_1', 'domain_ids' => ['d_1']]);
$res = $mb->apiKeys->create(['name' => 'Prod', 'permission' => 'sending_access', 'domain_ids' => ['d_1']]);
check_same('apiKeys.create: path', '/api-keys', $t->lastPath());
check_same('apiKeys.create: body', ['name' => 'Prod', 'permission' => 'sending_access', 'domain_ids' => ['d_1']], $t->lastJson());
check_same('apiKeys.create: token', 'mb_secret', $res['token']);
$mb->apiKeys->update('42', ['name' => 'Prod EU']);
check_same('apiKeys.update: method', 'PATCH', $t->last()['method']);
check_same('apiKeys.update: path', '/api-keys/42', $t->lastPath());
$t->queue(200, ['object' => 'api_key', 'id' => '42', 'deleted' => true]);
$res = $mb->apiKeys->remove('42');
check_same('apiKeys.remove: method', 'DELETE', $t->last()['method']);
check_same('apiKeys.remove: decoded', true, $res['deleted']);

$t->queue(401, ['statusCode' => 401, 'name' => 'restricted_api_key', 'message' => 'This API key is restricted to only send emails.']);
$caught = null;
try {
    $mb->apiKeys->create(['name' => 'x']);
} catch (SendDartException $e) {
    $caught = $e;
}
check_same('apiKeys.create: sending key → 401', 401, $caught?->getStatusCode());
check_same('apiKeys.create: restricted_api_key', 'restricted_api_key', $caught?->getName());
