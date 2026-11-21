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
