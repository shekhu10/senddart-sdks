<?php

declare(strict_types=1);

// ---- audiences (incl. importSheet) ----
[$mb, $t] = make_client();
$mb->audiences->create(['name' => 'General']);
check_same('audiences.create: path', '/audiences', $t->lastPath());

$mb->audiences->importSheet('aud_1', ['url' => 'https://docs.google.com/spreadsheets/d/x', 'segment_name' => 'Sheet import']);
check_same('audiences.importSheet: path', '/audiences/aud_1/contacts/import-sheet', $t->lastPath());
check_same('audiences.importSheet: body', ['url' => 'https://docs.google.com/spreadsheets/d/x', 'segment_name' => 'Sheet import'], $t->lastJson());

$mb->audiences->update('aud_1', ['name' => 'Renamed']);
check_same('audiences.update: method', 'PATCH', $t->last()['method']);
$mb->audiences->remove('aud_1');
check_same('audiences.remove: method', 'DELETE', $t->last()['method']);

// ---- contact properties ----
$mb->contactProperties->create(['key' => 'plan', 'type' => 'string', 'fallback_value' => 'free']);
check_same('contactProperties.create: path', '/contact-properties', $t->lastPath());
$mb->contactProperties->list(['limit' => 10]);
check_same('contactProperties.list: path', '/contact-properties?limit=10', $t->lastPath());
$mb->contactProperties->update('prop_1', ['fallback_value' => 'pro']);
check_same('contactProperties.update: path', '/contact-properties/prop_1', $t->lastPath());
$mb->contactProperties->remove('prop_1');
check_same('contactProperties.remove: method', 'DELETE', $t->last()['method']);

// ---- segments (domain-required) ----
$mb->segments->create(['domain' => 'yourdomain.com', 'name' => 'VIP', 'filter' => ['status' => 'subscribed']]);
check_same('segments.create: path', '/segments', $t->lastPath());
check_same('segments.create: domain in body', ['domain' => 'yourdomain.com', 'name' => 'VIP', 'filter' => ['status' => 'subscribed']], $t->lastJson());

$mb->segments->list(['domain' => 'yourdomain.com', 'limit' => 5]);
check_same('segments.list: domain query required', '/segments?domain=yourdomain.com&limit=5', $t->lastPath());

$mb->segments->contacts('seg_1');
check_same('segments.contacts: path', '/segments/seg_1/contacts', $t->lastPath());
$mb->segments->contacts('seg_1', ['limit' => 50]);
check_same('segments.contacts: pagination', '/segments/seg_1/contacts?limit=50', $t->lastPath());
$mb->segments->update('seg_1', ['name' => 'VIP+']);
check_same('segments.update: method', 'PATCH', $t->last()['method']);
$mb->segments->remove('seg_1');
check_same('segments.remove: method', 'DELETE', $t->last()['method']);

// ---- topics (domain-required) ----
$mb->topics->create(['domain' => 'yourdomain.com', 'name' => 'Product updates', 'default_subscription' => 'opt_in']);
check_same('topics.create: path', '/topics', $t->lastPath());
check_same('topics.create: domain in body', ['domain' => 'yourdomain.com', 'name' => 'Product updates', 'default_subscription' => 'opt_in'], $t->lastJson());
$mb->topics->list(['domain' => 'yourdomain.com']);
check_same('topics.list: domain query', '/topics?domain=yourdomain.com', $t->lastPath());
$mb->topics->update('top_1', ['visibility' => 'private']);
check_same('topics.update: path', '/topics/top_1', $t->lastPath());
$mb->topics->remove('top_1');
check_same('topics.remove: method', 'DELETE', $t->last()['method']);

// ---- campaigns (domain-required; empty send payload → {}) ----
$mb->campaigns->create(['domain' => 'yourdomain.com', 'from' => 'a@yourdomain.com', 'subject' => 'S', 'html' => '<p>x</p>', 'segment_id' => 'seg_1']);
check_same('campaigns.create: path', '/campaigns', $t->lastPath());
check_same('campaigns.create: domain in body', 'yourdomain.com', $t->lastJson()['domain'] ?? null);

$mb->campaigns->send('cmp_1');
check_same('campaigns.send: path', '/campaigns/cmp_1/send', $t->lastPath());
check_same('campaigns.send: empty payload serializes as {}', '{}', $t->last()['body']);

$mb->campaigns->send('cmp_1', ['scheduled_at' => '2026-08-01T00:00:00Z']);
check_same('campaigns.send: scheduled body', ['scheduled_at' => '2026-08-01T00:00:00Z'], $t->lastJson());

$mb->campaigns->cancel('cmp_1');
check_same('campaigns.cancel: path', '/campaigns/cmp_1/cancel', $t->lastPath());
$mb->campaigns->stats('cmp_1');
check_same('campaigns.stats: path', '/campaigns/cmp_1/stats', $t->lastPath());
$mb->campaigns->engagement('cmp_1');
check_same('campaigns.engagement: method', 'GET', $t->last()['method']);
check_same('campaigns.engagement: path', '/campaigns/cmp_1/engagement', $t->lastPath());
$mb->campaigns->ab('cmp_1');
check_same('campaigns.ab: path', '/campaigns/cmp_1/ab', $t->lastPath());
$mb->campaigns->remove('cmp_1');
check_same('campaigns.remove: method', 'DELETE', $t->last()['method']);

// ---- templates ----
$mb->templates->create(['name' => 'Welcome', 'subject' => 'Hi {{first_name}}', 'html' => '<p>Hi</p>']);
check_same('templates.create: path', '/templates', $t->lastPath());
$mb->templates->duplicate('tmpl_1');
check_same('templates.duplicate: path', '/templates/tmpl_1/duplicate', $t->lastPath());
check_same('templates.duplicate: empty payload serializes as {}', '{}', $t->last()['body']);
$mb->templates->publish('tmpl_1');
check_same('templates.publish: path', '/templates/tmpl_1/publish', $t->lastPath());
check_same('templates.publish: no body', null, $t->last()['body']);
$mb->templates->update('tmpl_1', ['name' => 'Welcome v2']);
check_same('templates.update: method', 'PATCH', $t->last()['method']);
$mb->templates->remove('tmpl_1');
check_same('templates.remove: method', 'DELETE', $t->last()['method']);

// ---- automations (domain REQUIRED on create) ----
$mb->automations->create(['name' => 'Welcome series', 'domain' => 'yourdomain.com', 'trigger' => 'contact.created']);
check_same('automations.create: path', '/automations', $t->lastPath());
check_same('automations.create: body', ['name' => 'Welcome series', 'domain' => 'yourdomain.com', 'trigger' => 'contact.created'], $t->lastJson());

$mb->automations->addStep('auto_1', ['type' => 'send_email', 'config' => ['template_id' => 'tmpl_welcome']]);
check_same('automations.addStep: path', '/automations/auto_1/steps', $t->lastPath());

// A step update REPLACES the step, it does not merge into it: the API re-reads
// the whole body and rejects a missing 'type' with a 422 validation_error
// BEFORE it ever inspects 'config'. So a type-less PATCH is not "leave the type
// alone", it is an error every time — the key must be on the wire.
$mb->automations->updateStep('auto_1', 'step_2', ['type' => 'delay', 'config' => ['duration' => '3 days']]);
check_same('automations.updateStep: method', 'PATCH', $t->last()['method']);
check_same('automations.updateStep: path', '/automations/auto_1/steps/step_2', $t->lastPath());
check('automations.updateStep: type on the wire (a type-less body is a 422)', array_key_exists('type', $t->lastJson()));
check_same('automations.updateStep: body', ['type' => 'delay', 'config' => ['duration' => '3 days']], $t->lastJson());

$mb->automations->deleteStep('auto_1', 'step_2');
check_same('automations.deleteStep: method', 'DELETE', $t->last()['method']);
check_same('automations.deleteStep: path', '/automations/auto_1/steps/step_2', $t->lastPath());

$mb->automations->createWithAi('auto_1', ['prompt' => 'Welcome new signups over 3 days']);
check_same('automations.createWithAi: method', 'POST', $t->last()['method']);
check_same('automations.createWithAi: path', '/automations/auto_1/ai', $t->lastPath());
check_same('automations.createWithAi: body', ['prompt' => 'Welcome new signups over 3 days'], $t->lastJson());

$mb->automations->runs('auto_1', ['limit' => 25]);
check_same('automations.runs: path', '/automations/auto_1/runs?limit=25', $t->lastPath());

$mb->automations->runs('auto_1', ['status' => 'failed,running']);
check_same('automations.runs: status filter', '/automations/auto_1/runs?status=failed%2Crunning', $t->lastPath());

$mb->automations->getRun('auto_1', 'run_1');
check_same('automations.getRun: path', '/automations/auto_1/runs/run_1', $t->lastPath());

$mb->automations->stop('auto_1');
check_same('automations.stop: path', '/automations/auto_1/stop', $t->lastPath());
$mb->automations->update('auto_1', ['status' => 'enabled']);
check_same('automations.update: method', 'PATCH', $t->last()['method']);
$mb->automations->remove('auto_1');
check_same('automations.remove: method', 'DELETE', $t->last()['method']);

// ---- webhooks (HTTP endpoints; verify() is covered in WebhookVerifyTest) ----
$mb->webhooks->create(['endpoint' => 'https://yourapp.com/hooks', 'events' => ['email.delivered']]);
check_same('webhooks.create: path', '/webhooks', $t->lastPath());
$mb->webhooks->rotate('wh_1');
check_same('webhooks.rotate: path', '/webhooks/wh_1/rotate', $t->lastPath());
$mb->webhooks->test('wh_1');
check_same('webhooks.test: path', '/webhooks/wh_1/test', $t->lastPath());
// A FAILED test delivery is a 422 webhook_delivery_failed (it used to be a 200
// with ok=false): it throws, with the name and the attempt's fields kept, so no
// caller can read a failure as a success.
$t->queue(422, ['statusCode' => 422, 'name' => 'webhook_delivery_failed', 'message' => 'Your endpoint answered HTTP 500.',
    'object' => 'webhook_test', 'id' => 'wh_1', 'ok' => false, 'status' => 500, 'delivered' => false]);
$caught = null;
try {
    $mb->webhooks->test('wh_1');
} catch (\SendDart\Exceptions\SendDartException $e) {
    $caught = $e;
}
check_same('webhooks.test: failed delivery throws webhook_delivery_failed', 'webhook_delivery_failed', $caught?->getName());
check_same('webhooks.test: … with status 422', 422, $caught?->getStatusCode());
check_same('webhooks.test: … and the attempt on getBody()', [false, 500], [$caught?->getBody()['delivered'] ?? null, $caught?->getBody()['status'] ?? null]);
$t->queue(422, ['statusCode' => 422, 'name' => 'validation_error', 'message' => 'This endpoint is disabled. Enable it, then send a test.']);
$caught = null;
try {
    $mb->webhooks->test('wh_1');
} catch (\SendDart\Exceptions\SendDartException $e) {
    $caught = $e;
}
check_same('webhooks.test: a disabled endpoint is a validation_error', 'validation_error', $caught?->getName());
$t->queue(200, ['object' => 'webhook_test', 'id' => 'wh_1', 'ok' => true, 'status' => 200, 'delivered' => true]);
$delivered = $mb->webhooks->test('wh_1');
check_same('webhooks.test: successful delivery reports delivered=true', true, $delivered['delivered']);
check_same('webhooks.test: successful delivery carries the endpoint status', 200, $delivered['status']);
// A failed replay throws the same way, with the attempt and the event on the body.
$attempt = ['object' => 'webhook_event_attempt', 'id' => 'att_2', 'event_id' => 'msg_1', 'attempt' => 2,
    'status' => 'failed', 'response_status' => null, 'error' => 'lookup_failed'];
$t->queue(422, ['statusCode' => 422, 'name' => 'webhook_delivery_failed', 'message' => 'x', 'object' => 'webhook_event_replay',
    'id' => 'msg_1', 'delivered' => false, 'attempt' => $attempt, 'event' => ['id' => 'msg_1', 'status' => 'failed']]);
$caught = null;
try {
    $mb->webhooks->replayEvent('wh_1', 'msg_1');
} catch (\SendDart\Exceptions\SendDartException $e) {
    $caught = $e;
}
check_same('webhooks.replayEvent: failed delivery throws webhook_delivery_failed', 'webhook_delivery_failed', $caught?->getName());
check_same('webhooks.replayEvent: … with the attempt on getBody()', $attempt, $caught?->getBody()['attempt'] ?? null);
// getEvent(): 'payload' is the envelope that was posted.
$envelope = ['type' => 'email.delivered', 'created_at' => '2026-11-27T10:00:00.000Z', 'data' => ['email_id' => 'em_1']];
$t->queue(200, ['object' => 'webhook_event', 'id' => 'msg_1', 'type' => 'email.delivered', 'payload' => $envelope]);
check_same('webhooks.getEvent: payload is the posted envelope', $envelope, $mb->webhooks->getEvent('wh_1', 'msg_1')['payload']);
$mb->webhooks->update('wh_1', ['status' => 'disabled']);
check_same('webhooks.update: method', 'PATCH', $t->last()['method']);
$mb->webhooks->remove('wh_1');
check_same('webhooks.remove: method', 'DELETE', $t->last()['method']);

// ---- events (domain REQUIRED on send) ----
$mb->events->send(['event' => 'signup.completed', 'domain' => 'yourdomain.com', 'email' => 'user@example.com', 'payload' => ['plan' => 'pro']]);
check_same('events.send: path', '/events/send', $t->lastPath());
check_same('events.send: body', ['event' => 'signup.completed', 'domain' => 'yourdomain.com', 'email' => 'user@example.com', 'payload' => ['plan' => 'pro']], $t->lastJson());
// No options => no header at all.
check('events.send: no idempotency header by default', !array_filter(
    $t->last()['headers'],
    static fn (string $h): bool => str_starts_with($h, 'Idempotency-Key:')
));

// The $options parameter is still part of the signature (it is shared with
// every other resource) and a key given here is still forwarded — but only
// /emails and /emails/batch HONOUR the header, so this buys nothing. The
// docblock says so; the parameter stays so existing call sites keep working.
$mb->events->send(
    ['event' => 'signup.completed', 'domain' => 'yourdomain.com', 'email' => 'user@example.com'],
    ['idempotencyKey' => 'evt-1']
);
check('events.send: accepts and forwards an idempotency key', in_array('Idempotency-Key: evt-1', $t->last()['headers'], true));

$mb->events->create(['name' => 'signup.completed', 'schema' => ['plan' => 'string']]);
check_same('events.create: path', '/events', $t->lastPath());
$mb->events->create(['name' => 'signup.completed'], ['idempotencyKey' => 'evt-2']);
check('events.create: accepts and forwards an idempotency key', in_array('Idempotency-Key: evt-2', $t->last()['headers'], true));
$mb->events->list(['limit' => 10]);
check_same('events.list: path', '/events?limit=10', $t->lastPath());
$mb->events->update('evt_1', ['schema' => ['plan' => 'string']]);
check_same('events.update: method', 'PATCH', $t->last()['method']);
check_same('events.update: path', '/events/evt_1', $t->lastPath());
check_same('events.update: body', ['schema' => ['plan' => 'string']], $t->lastJson());
$mb->events->remove('evt_1');
check_same('events.remove: path', '/events/evt_1', $t->lastPath());

// ---- api keys (D3: a full-access key may create / update / remove) ----
$mb->apiKeys->list();
check_same('apiKeys.list: path', '/api-keys', $t->lastPath());
$mb->apiKeys->list(['limit' => 5]);
check_same('apiKeys.list: pagination', '/api-keys?limit=5', $t->lastPath());
foreach (['create', 'update', 'remove'] as $present) {
    check("apiKeys.$present: present", method_exists($mb->apiKeys, $present));
}
foreach (['delete', 'revoke'] as $absent) {
    check("apiKeys.$absent: absent (PHP keeps `remove`)", !method_exists($mb->apiKeys, $absent));
}

// ---- logs (method/status filters) ----
$mb->logs->list(['limit' => 100, 'method' => 'POST', 'status' => 429]);
check_same('logs.list: filters in query', '/logs?limit=100&method=POST&status=429', $t->lastPath());
$mb->logs->get('log_1');
check_same('logs.get: path', '/logs/log_1', $t->lastPath());

// ---- polls ----
$mb->polls->list(['limit' => 10]);
check_same('polls.list: path', '/polls?limit=10', $t->lastPath());
$mb->polls->get('em_1');
check_same('polls.get: path', '/polls/em_1', $t->lastPath());

// ---- campaigns: manual batch send with recipient_limit (SD5) ----
[$mb, $t] = make_client();
$t->queue(200, ['id' => 'cmp_1', 'batch_id' => 'cb_1', 'selected_count' => 500, 'status' => 'queued',
    'scheduled_at' => null, 'recipients' => 500]);
$sent = $mb->campaigns->send('cmp_1', ['recipient_limit' => 500]);
check_same('campaigns.send (recipient_limit): path', '/campaigns/cmp_1/send', $t->lastPath());
check_same('campaigns.send (recipient_limit): body', ['recipient_limit' => 500], $t->lastJson());
check_same('campaigns.send (recipient_limit): all six answer fields come back', [
    'id' => 'cmp_1', 'batch_id' => 'cb_1', 'selected_count' => 500, 'status' => 'queued',
    'scheduled_at' => null, 'recipients' => 500,
], $sent);
$t->queue(200, ['id' => 'cmp_1', 'status' => 'scheduled', 'scheduled_at' => '2026-12-01T09:00:00.000Z', 'recipients' => 50]);
$sent = $mb->campaigns->send('cmp_1', ['recipient_limit' => 50, 'scheduled_at' => '2026-12-01T09:00:00Z', 'schedule_timezone' => 'Asia/Kolkata']);
check_same('campaigns.send (scheduled batch): body',
    ['recipient_limit' => 50, 'scheduled_at' => '2026-12-01T09:00:00Z', 'schedule_timezone' => 'Asia/Kolkata'], $t->lastJson());
check_same('campaigns.send (scheduled batch): status', 'scheduled', $sent['status'] ?? null);

// ---- campaigns: optional Idempotency-Key on create and createFollowup (lead addition) ----
$idemOf = static function (array $request): ?string {
    foreach ($request['headers'] as $header) {
        if (str_starts_with($header, 'Idempotency-Key: ')) {
            return substr($header, strlen('Idempotency-Key: '));
        }
    }
    return null;
};
$campaign = ['domain' => 'yourdomain.com', 'from' => 'a@yourdomain.com', 'subject' => 'S', 'html' => '<p>x</p>'];
$followup = ['condition' => 'opened', 'delay_days' => 2, 'delay_hours' => 0, 'html' => '<p>x</p>'];
$mb->campaigns->create($campaign, ['idempotencyKey' => 'launch-1']);
check_same('campaigns.create: idempotency header', 'launch-1', $idemOf($t->last()));
check_same('campaigns.create: key not in body', $campaign, $t->lastJson());
$mb->campaigns->createFollowup('cmp_1', $followup, ['idempotency_key' => 'launch-1-fu']);
check_same('campaigns.createFollowup: path', '/campaigns/cmp_1/followups', $t->lastPath());
check_same('campaigns.createFollowup: idempotency header (snake spelling)', 'launch-1-fu', $idemOf($t->last()));
check_same('campaigns.createFollowup: body', $followup, $t->lastJson());
$mb->campaigns->create($campaign);
check_same('campaigns.create: no key → no header', null, $idemOf($t->last()));
$mb->campaigns->createFollowup('cmp_1', $followup);
check_same('campaigns.createFollowup: no key → no header', null, $idemOf($t->last()));

// ---- campaigns.get: each follow-up carries its mode (SD6) ----
$t->queue(200, ['object' => 'campaign', 'id' => 'cmp_1', 'followups' => [
    ['id' => 'fu_inline', 'mode' => 'legacy', 'condition' => 'not_opened'],
    ['id' => 'fu_managed', 'mode' => 'auto', 'condition' => 'opened', 'auto_followup' => true],
]]);
$got = $mb->campaigns->get('cmp_1');
check_same('campaigns.get: follow-up modes', ['legacy', 'auto'], array_column($got['followups'], 'mode'));

// ---- events: an empty payload / schema is a JSON object, not [] (SD9) ----
$mb->events->send(['event' => 'signup.completed', 'domain' => 'yourdomain.com', 'email' => 'u@example.com', 'payload' => []]);
check_same('events.send: empty payload sent as {}',
    '{"event":"signup.completed","domain":"yourdomain.com","email":"u@example.com","payload":{}}', $t->last()['body']);
$mb->events->send(['event' => 'signup.completed', 'domain' => 'yourdomain.com', 'email' => 'u@example.com', 'data' => []]);
check('events.send: empty data alias sent as {}', str_ends_with($t->last()['body'], '"data":{}}'));
$mb->events->create(['name' => 'signup.completed', 'schema' => []]);
check_same('events.create: empty schema sent as {}', '{"name":"signup.completed","schema":{}}', $t->last()['body']);
$mb->events->update('evt_1', ['schema' => []]);
check_same('events.update: empty schema sent as {}', '{"schema":{}}', $t->last()['body']);
$mb->events->update('evt_1', ['schema' => null]);
check_same('events.update: null schema still clears', '{"schema":null}', $t->last()['body']);
$mb->events->send(['event' => 'x', 'domain' => 'yourdomain.com', 'email' => 'u@example.com', 'payload' => ['plan' => 'pro']]);
check_same('events.send: non-empty payload unchanged', ['plan' => 'pro'], $t->lastJson()['payload'] ?? null);

// ---- a filtered batch / recipient list is still a JSON array (SD9) ----
$items = [
    ['from' => 'a@yourdomain.com', 'to' => ['x@example.com'], 'subject' => '1', 'html' => 'h'],
    ['from' => 'a@yourdomain.com', 'to' => ['skip@example.com'], 'subject' => '2', 'html' => 'h'],
    ['from' => 'a@yourdomain.com', 'to' => array_filter(['', 'y@example.com', 'z@example.com']), 'subject' => '3', 'html' => 'h',
        'cc' => [1 => 'c@example.com'], 'bcc' => [3 => 'b@example.com'], 'reply_to' => [2 => 'r@example.com']],
];
unset($items[1]);
$mb->batch->send($items);
$sentBody = json_decode($t->last()['body']);
check('batch.send: unset() item list re-indexed into a JSON array', is_array($sentBody));
check_same('batch.send: two items', 2, count($sentBody));
check_same('batch.send: an item\'s filtered `to` is a JSON array', ['y@example.com', 'z@example.com'], $sentBody[1]->to ?? null);
check_same('batch.send: cc / bcc / reply_to re-indexed', [['c@example.com'], ['b@example.com'], ['r@example.com']],
    [$sentBody[1]->cc ?? null, $sentBody[1]->bcc ?? null, $sentBody[1]->reply_to ?? null]);
$mb->emails->send(['from' => 'a@yourdomain.com', 'to' => [2 => 'x@example.com', 5 => 'y@example.com'], 'subject' => 's', 'html' => 'h',
    'headers' => ['X-Entity-Ref-ID' => '42']]);
check_same('emails.send: filtered `to` sent as a JSON array',
    '{"from":"a@yourdomain.com","to":["x@example.com","y@example.com"],"subject":"s","html":"h","headers":{"X-Entity-Ref-ID":"42"}}',
    $t->last()['body']);
$mb->campaigns->test('cmp_1', ['to' => [1 => 'me@yourdomain.com']]);
check_same('campaigns.test: filtered `to` sent as a JSON array', '{"to":["me@yourdomain.com"]}', $t->last()['body']);

// ---- emails: an empty headers / variables map is a JSON object, not [] ----
[$mb, $t] = make_client();
$mb->emails->send(['from' => 'a@yourdomain.com', 'to' => 'x@example.com', 'subject' => 's', 'html' => 'h', 'headers' => []]);
check_same('emails.send: empty headers sent as {}',
    '{"from":"a@yourdomain.com","to":"x@example.com","subject":"s","html":"h","headers":{}}', $t->last()['body']);
$mb->emails->send(['from' => 'a@yourdomain.com', 'to' => 'x@example.com', 'template_id' => 'tpl_1', 'variables' => []]);
check_same('emails.send: empty variables sent as {}',
    '{"from":"a@yourdomain.com","to":"x@example.com","template_id":"tpl_1","variables":{}}', $t->last()['body']);
$mb->emails->send(['from' => 'a@yourdomain.com', 'to' => 'x@example.com', 'template' => ['id' => 'tpl_1', 'variables' => []]]);
check_same('emails.send: empty template.variables sent as {}',
    '{"from":"a@yourdomain.com","to":"x@example.com","template":{"id":"tpl_1","variables":{}}}', $t->last()['body']);
$mb->emails->send(['from' => 'a@yourdomain.com', 'to' => 'x@example.com', 'template' => ['id' => 'tpl_1', 'variables' => ['name' => 'Ada']],
    'headers' => ['X-Ref' => '1']]);
check_same('emails.send: non-empty maps unchanged',
    '{"from":"a@yourdomain.com","to":"x@example.com","template":{"id":"tpl_1","variables":{"name":"Ada"}},"headers":{"X-Ref":"1"}}',
    $t->last()['body']);
$mb->batch->send([['from' => 'a@yourdomain.com', 'to' => 'x@example.com', 'subject' => 's', 'html' => 'h', 'headers' => []],
    ['from' => 'a@yourdomain.com', 'to' => 'y@example.com', 'template' => ['id' => 'tpl_1', 'variables' => []], 'variables' => []]]);
check_same('batch.send: empty headers / variables in items sent as {}',
    '[{"from":"a@yourdomain.com","to":"x@example.com","subject":"s","html":"h","headers":{}},'
    . '{"from":"a@yourdomain.com","to":"y@example.com","template":{"id":"tpl_1","variables":{}},"variables":{}}]',
    $t->last()['body']);
$mb->emails->batch([['from' => 'a@yourdomain.com', 'to' => 'x@example.com', 'headers' => []]]);
check_same('emails.batch: empty headers in an item sent as {}', '[{"from":"a@yourdomain.com","to":"x@example.com","headers":{}}]', $t->last()['body']);

// ---- campaign send / continue and event send take an optional idempotency key ----
[$mb, $t] = make_client();
$mb->campaigns->send('cmp_1', ['recipient_limit' => 500], ['idempotencyKey' => 'cmp_1-batch-3']);
check_same('campaigns.send: path with key', '/campaigns/cmp_1/send', $t->lastPath());
check('campaigns.send: key header', in_array('Idempotency-Key: cmp_1-batch-3', $t->last()['headers'], true));
check_same('campaigns.send: body unchanged by the key', '{"recipient_limit":500}', $t->last()['body']);
$mb->campaigns->continueSending('cmp_1', ['idempotency_key' => 'cmp_1-continue-1']);
check_same('campaigns.continueSending: path with key', '/campaigns/cmp_1/continue', $t->lastPath());
check('campaigns.continueSending: key header (snake_case spelling)', in_array('Idempotency-Key: cmp_1-continue-1', $t->last()['headers'], true));
check_same('campaigns.continueSending: still no body', null, $t->last()['body']);
$mb->events->send(['event' => 'signup.completed', 'domain' => 'yourdomain.com', 'email' => 'u@example.com'], ['idempotencyKey' => 'evt-1']);
check('events.send: key header', in_array('Idempotency-Key: evt-1', $t->last()['headers'], true));
$noKey = static fn (array $headers): bool => array_filter($headers, static fn ($h) => str_starts_with($h, 'Idempotency-Key:')) === [];
$mb->campaigns->send('cmp_1');
check('campaigns.send: no key invented', $noKey($t->last()['headers']));
$mb->campaigns->continueSending('cmp_1');
check('campaigns.continueSending: no key invented', $noKey($t->last()['headers']));
$mb->events->send(['event' => 'signup.completed', 'domain' => 'yourdomain.com', 'email' => 'u@example.com']);
check('events.send: no key invented', $noKey($t->last()['headers']));
