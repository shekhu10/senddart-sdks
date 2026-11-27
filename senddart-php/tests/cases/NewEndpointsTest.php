<?php

declare(strict_types=1);

use SendDart\Exceptions\SendDartException;

// ---- campaigns: duplicate / test / saveAsTemplate / continueSending ----
[$mb, $t] = make_client();
$t->queue(201, ['object' => 'campaign', 'id' => 'cmp_2', 'name' => 'Launch (copy)']);
$res = $mb->campaigns->duplicate('cmp_1');
check_same('campaigns.duplicate: method', 'POST', $t->last()['method']);
check_same('campaigns.duplicate: path', '/campaigns/cmp_1/duplicate', $t->lastPath());
check_same('campaigns.duplicate: no body', null, $t->last()['body']);
check_same('campaigns.duplicate: decoded', ['object' => 'campaign', 'id' => 'cmp_2', 'name' => 'Launch (copy)'], $res);
check_auth('campaigns.duplicate', $t->last());

$t->queue(200, ['object' => 'email', 'id' => 'em_1', 'to' => ['a@example.com', 'b@example.com']]);
$res = $mb->campaigns->test('cmp_1', ['to' => ['a@example.com', 'b@example.com']], ['idempotencyKey' => 'test-1']);
check_same('campaigns.test: method', 'POST', $t->last()['method']);
check_same('campaigns.test: path', '/campaigns/cmp_1/test', $t->lastPath());
check_same('campaigns.test: body', ['to' => ['a@example.com', 'b@example.com']], $t->lastJson());
check('campaigns.test: idempotency key header', in_array('Idempotency-Key: test-1', $t->last()['headers'], true));
check_same('campaigns.test: decoded to', ['a@example.com', 'b@example.com'], $res['to']);

$mb->campaigns->test('cmp_1', ['to' => 'a@example.com, b@example.com']);
check_same('campaigns.test: comma-separated string passes through', ['to' => 'a@example.com, b@example.com'], $t->lastJson());
check('campaigns.test: no idempotency header by default', !array_filter(
    $t->last()['headers'],
    static fn (string $h): bool => str_starts_with($h, 'Idempotency-Key:')
));

$t->queue(201, ['object' => 'template', 'id' => 'tmpl_9', 'name' => 'Launch']);
$res = $mb->campaigns->saveAsTemplate('cmp_1');
check_same('campaigns.saveAsTemplate: method', 'POST', $t->last()['method']);
check_same('campaigns.saveAsTemplate: path', '/campaigns/cmp_1/template', $t->lastPath());
check_same('campaigns.saveAsTemplate: decoded', 'template', $res['object']);

$t->queue(200, ['id' => 'cmp_1', 'status' => 'queued', 'remaining' => 420]);
$res = $mb->campaigns->continueSending('cmp_1');
check_same('campaigns.continueSending: method', 'POST', $t->last()['method']);
check_same('campaigns.continueSending: path', '/campaigns/cmp_1/continue', $t->lastPath());
check_same('campaigns.continueSending: decoded', ['id' => 'cmp_1', 'status' => 'queued', 'remaining' => 420], $res);

$t->queue(409, ['statusCode' => 409, 'name' => 'validation_error', 'message' => 'Campaign is not paused.']);
$caught = null;
try {
    $mb->campaigns->continueSending('cmp_1');
} catch (SendDartException $e) {
    $caught = $e;
}
check_same('campaigns.continueSending: 409 surfaces', 409, $caught?->getStatusCode());

// ---- campaigns: bounced contacts ----
$version = str_repeat('ab', 32);
$t->queue(200, ['count' => 2, 'sample' => ['x@example.com', 'y@example.com'], 'version' => $version]);
$res = $mb->campaigns->bouncedContacts('cmp_1');
check_same('campaigns.bouncedContacts: method', 'GET', $t->last()['method']);
check_same('campaigns.bouncedContacts: path', '/campaigns/cmp_1/bounced-contacts', $t->lastPath());
check_same('campaigns.bouncedContacts: count', 2, $res['count']);
check_same('campaigns.bouncedContacts: version', $version, $res['version']);

$t->queue(200, ['removed' => 2]);
$res = $mb->campaigns->removeBouncedContacts('cmp_1', ['version' => $version]);
check_same('campaigns.removeBouncedContacts: method', 'POST', $t->last()['method']);
check_same('campaigns.removeBouncedContacts: path', '/campaigns/cmp_1/bounced-contacts', $t->lastPath());
check_same('campaigns.removeBouncedContacts: body', ['version' => $version], $t->lastJson());
check_same('campaigns.removeBouncedContacts: decoded', ['removed' => 2], $res);

// ---- campaigns: batches (not a paginated list) ----
$batches = [
    'remaining_count' => 300, 'current_batch_id' => null, 'can_send' => true,
    'history_complete' => true, 'in_progress' => false,
    'data' => [['id' => 'b_1', 'requested_count' => 100, 'selected_count' => 100,
        'created_at' => '2026-11-20T00:00:00Z', 'attempted_count' => 100, 'sent_count' => 99, 'failed_count' => 1]],
];
$t->queue(200, $batches);
$res = $mb->campaigns->batches('cmp_1');
check_same('campaigns.batches: method', 'GET', $t->last()['method']);
check_same('campaigns.batches: path', '/campaigns/cmp_1/batches', $t->lastPath());
check_same('campaigns.batches: decoded', $batches, $res);

// ---- campaigns: follow-ups ----
$followup = ['condition' => 'opened', 'delay_days' => 2, 'delay_hours' => 6, 'html' => '<p>Did you see?</p>', 'subject' => '', 'auto_followup' => true];
$t->queue(201, ['object' => 'campaign_followup', 'id' => 'fu_1', 'recipients' => 120]);
$res = $mb->campaigns->createFollowup('cmp_1', $followup);
check_same('campaigns.createFollowup: method', 'POST', $t->last()['method']);
check_same('campaigns.createFollowup: path', '/campaigns/cmp_1/followups', $t->lastPath());
check_same('campaigns.createFollowup: body', $followup, $t->lastJson());
check_same('campaigns.createFollowup: decoded', ['object' => 'campaign_followup', 'id' => 'fu_1', 'recipients' => 120], $res);

$t->queue(200, ['object' => 'campaign_followup', 'id' => 'fu_1', 'condition' => 'opened', 'mode' => 'auto',
    'delivery_counts' => ['pending' => 1, 'sending' => 0, 'sent' => 5, 'failed' => 0, 'canceled' => 0]]);
$res = $mb->campaigns->getFollowup('cmp_1', 'fu_1');
check_same('campaigns.getFollowup: method', 'GET', $t->last()['method']);
check_same('campaigns.getFollowup: path', '/campaigns/cmp_1/followups/fu_1', $t->lastPath());
check_same('campaigns.getFollowup: delivery counts', 5, $res['delivery_counts']['sent']);

$t->queue(200, ['object' => 'campaign_followup', 'id' => 'fu_1', 'recipients' => 80]);
$mb->campaigns->updateFollowup('cmp_1', 'fu_1', $followup + ['resend_previously_sent' => false]);
check_same('campaigns.updateFollowup: method', 'PATCH', $t->last()['method']);
check_same('campaigns.updateFollowup: path', '/campaigns/cmp_1/followups/fu_1', $t->lastPath());
check_same('campaigns.updateFollowup: full body + resend flag', $followup + ['resend_previously_sent' => false], $t->lastJson());

$t->queue(200, ['object' => 'campaign_followup', 'id' => 'fu_1', 'canceled' => true]);
$res = $mb->campaigns->removeFollowup('cmp_1', 'fu/1');
check_same('campaigns.removeFollowup: method', 'DELETE', $t->last()['method']);
check_same('campaigns.removeFollowup: path (id encoded)', '/campaigns/cmp_1/followups/fu%2F1', $t->lastPath());
check_same('campaigns.removeFollowup: canceled', true, $res['canceled']);

$t->queue(200, ['object' => 'campaign_followup', 'id' => 'fu_1', 'status' => 'scheduled']);
$res = $mb->campaigns->retryFollowup('cmp_1', 'fu/1');
check_same('campaigns.retryFollowup: method', 'POST', $t->last()['method']);
check_same('campaigns.retryFollowup: path (id encoded)', '/campaigns/cmp_1/followups/fu%2F1/retry', $t->lastPath());
check_same('campaigns.retryFollowup: status', 'scheduled', $res['status']);

// ---- campaigns.update: name-only rename ----
$mb->campaigns->update('cmp_1', ['name' => 'Renamed']);
check_same('campaigns.update: rename body', ['name' => 'Renamed'], $t->lastJson());

// ---- automations: duplicate + on_waiting ----
$t->queue(201, ['object' => 'automation', 'id' => 'auto_2', 'status' => 'disabled']);
$res = $mb->automations->duplicate('auto_1');
check_same('automations.duplicate: method', 'POST', $t->last()['method']);
check_same('automations.duplicate: path', '/automations/auto_1/duplicate', $t->lastPath());
check_same('automations.duplicate: disabled copy', 'disabled', $res['status']);

$t->queue(409, ['statusCode' => 409, 'name' => 'waiting_enrollments',
    'message' => '12 contacts have been waiting since this automation was turned off.',
    'waiting' => 12, 'oldest' => '2026-11-01T09:00:00.000Z']);
$caught = null;
try {
    $mb->automations->update('auto_1', ['status' => 'enabled']);
} catch (SendDartException $e) {
    $caught = $e;
}
check_same('automations.update: 409 status', 409, $caught?->getStatusCode());
check_same('automations.update: waiting_enrollments name', 'waiting_enrollments', $caught?->getName());
check_same('automations.update: waiting count', 12, $caught?->getWaiting());
check_same('automations.update: oldest due time', '2026-11-01T09:00:00.000Z', $caught?->getOldest());

$t->queue(409, ['statusCode' => 409, 'name' => 'waiting_enrollments', 'message' => 'm', 'waiting' => 1, 'oldest' => null]);
$caught = null;
try {
    $mb->automations->update('auto_1', ['status' => 'enabled']);
} catch (SendDartException $e) {
    $caught = $e;
}
check_same('automations.update: null oldest stays null', null, $caught?->getOldest());
check_same('errors: ordinary error has no waiting', null, SendDartException::fromResponse(422, ['name' => 'validation_error'])->getWaiting());

$mb->automations->update('auto_1', ['status' => 'enabled', 'on_waiting' => 'skip_waiting']);
check_same('automations.update: on_waiting body', ['status' => 'enabled', 'on_waiting' => 'skip_waiting'], $t->lastJson());

$t->queue(200, ['object' => 'list', 'has_more' => false, 'data' => [['id' => 'auto_1', 'runs' => 7]]]);
check_same('automations.list: runs decoded', 7, $mb->automations->list()['data'][0]['runs']);

// ---- segments.move ----
$t->queue(200, ['source_id' => 'seg_1', 'destination_id' => 'seg_2', 'source_name' => 'Leads',
    'destination_name' => 'Customers', 'count' => 40, 'preview' => true, 'moved' => 0]);
$res = $mb->segments->move('seg_1', ['destination_id' => 'seg_2', 'all' => true, 'preview' => true]);
check_same('segments.move: method', 'POST', $t->last()['method']);
check_same('segments.move: path', '/segments/seg_1/move', $t->lastPath());
check_same('segments.move: body', ['destination_id' => 'seg_2', 'all' => true, 'preview' => true], $t->lastJson());
check_same('segments.move: preview count', 40, $res['count']);
$mb->segments->move('seg_1', ['destination_id' => 'seg_2', 'contact_id' => 'ct_1', 'expected_count' => 1]);
check_same('segments.move: single contact body', ['destination_id' => 'seg_2', 'contact_id' => 'ct_1', 'expected_count' => 1], $t->lastJson());

// ---- contacts.previewImport ----
$t->queue(200, ['object' => 'contact_import_preview', 'file_name' => 'list.csv', 'valid_rows' => 9, 'new_contacts' => 4,
    'sample' => [['email' => 'a@example.com']], 'warnings' => []]);
$res = $mb->contacts->previewImport(['audienceId' => 'aud_1', 'storage_key' => 'imports/u/list.csv']);
check_same('contacts.previewImport: method', 'POST', $t->last()['method']);
check_same('contacts.previewImport: path', '/audiences/aud_1/contacts/import/preview', $t->lastPath());
check_same('contacts.previewImport: body (audienceId not sent)', ['storage_key' => 'imports/u/list.csv'], $t->lastJson());
check_same('contacts.previewImport: decoded', 'contact_import_preview', $res['object']);

// ---- emails.receiving.update (read state) ----
$t->queue(200, ['object' => 'received_email', 'id' => 'rcv_1', 'read' => true, 'read_at' => '2026-11-21T08:00:00Z']);
$res = $mb->emails->receiving->update('rcv_1', ['read' => true]);
check_same('receiving.update: method', 'PATCH', $t->last()['method']);
check_same('receiving.update: path', '/emails/receiving/rcv_1', $t->lastPath());
check_same('receiving.update: body', ['read' => true], $t->lastJson());
check_same('receiving.update: read_at decoded', '2026-11-21T08:00:00Z', $res['read_at']);
$mb->emails->receiving->update('rcv_1', ['read' => false]);
check_same('receiving.update: unread body', '{"read":false}', $t->last()['body']);

// ---- account.get ----
$account = ['id' => 7, 'email' => 'owner@example.com', 'plan' => 'free', 'stored_plan' => 'pro',
    'plan_expires_at' => '2026-10-01T00:00:00Z', 'account_status' => 'active',
    'timezone_name' => 'Europe/Berlin', 'timezone_offset' => 60, 'created_at' => '2026-01-01T00:00:00Z'];
$t->queue(200, $account);
$res = $mb->account->get();
check_same('account.get: method', 'GET', $t->last()['method']);
check_same('account.get: path', '/user', $t->lastPath());
check_same('account.get: no body', null, $t->last()['body']);
check_same('account.get: decoded', $account, $res);
check_auth('account.get', $t->last());

// ---- emails.list: new filters ----
$mb->emails->list([
    'engagement' => 'opened', 'campaign_scope' => 'direct',
    'created_after' => '2026-01-01T00:00:00Z', 'created_before' => '2026-01-31T00:00:00Z',
    'limit' => 10, 'unknown' => 'dropped',
]);
check_same(
    'emails.list: engagement/campaign_scope/created_* in query',
    '/emails?engagement=opened&campaign_scope=direct&created_after=2026-01-01T00%3A00%3A00Z&created_before=2026-01-31T00%3A00%3A00Z&limit=10',
    $t->lastPath()
);

// ---- apiKeys.list: total_uses / created_by decode ----
$t->queue(200, ['object' => 'list', 'has_more' => false, 'data' => [['id' => 'k_1', 'total_uses' => 42, 'created_by' => null]]]);
$row = $mb->apiKeys->list()['data'][0];
check_same('apiKeys.list: total_uses', 42, $row['total_uses']);
check('apiKeys.list: created_by null kept', array_key_exists('created_by', $row) && $row['created_by'] === null);
