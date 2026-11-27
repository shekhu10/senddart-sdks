<?php

declare(strict_types=1);

// ---- emails: new list filters, metrics, share, receiving filters ----
[$mb, $t] = make_client();
$mb->emails->list(['statuses' => ['bounced', 'failed'], 'api_key_id' => '41', 'query' => 'acme']);
check_same('emails.list: statuses/api_key_id/query', '/emails?statuses=bounced%2Cfailed&api_key_id=41&query=acme', $t->lastPath());
$mb->emails->list(['status' => 'sent', 'statuses' => 'opened,clicked']);
check_same('emails.list: status + statuses string', '/emails?status=sent&statuses=opened%2Cclicked', $t->lastPath());
$mb->emails->list(['limit' => 5, 'campaign_id' => 'c_1', 'folder' => 'sent']);
check_same('emails.list: existing filters unchanged', '/emails?limit=5&campaign_id=c_1&folder=sent', $t->lastPath());

$t->queue(200, ['object' => 'list', 'start_date' => '2026-11-01', 'end_date' => '2026-11-07',
    'dimensions' => ['period'], 'data' => [['period' => '2026-11-01', 'sent' => 4]]]);
$res = $mb->emails->metrics(['start_date' => '2026-11-01', 'end_date' => '2026-11-07',
    'dimensions' => ['period', 'domain'], 'domain_id' => ['d_1', 'd_2']]);
check_same('emails.metrics: query', '/emails/metrics?start_date=2026-11-01&end_date=2026-11-07&dimensions=period%2Cdomain&domain_id=d_1%2Cd_2', $t->lastPath());
check_same('emails.metrics: decoded', 4, $res['data'][0]['sent']);
$mb->emails->metrics();
check_same('emails.metrics: no params', '/emails/metrics', $t->lastPath());

$t->queue(200, ['object' => 'email_share', 'email_id' => 'em_1', 'url' => 'https://x', 'expires_at' => 't']);
$res = $mb->emails->share('em_1');
check_same('emails.share: method', 'POST', $t->last()['method']);
check_same('emails.share: path', '/emails/em_1/share', $t->lastPath());
check_same('emails.share: decoded', 'email_share', $res['object']);

$mb->emails->receiving->list(['received_for' => 'me@x.com', 'search' => 'invoice',
    'created_after' => '2026-11-01', 'created_before' => '2026-11-02']);
check_same('receiving.list: filters', '/emails/receiving?received_for=me%40x.com&search=invoice&created_after=2026-11-01&created_before=2026-11-02', $t->lastPath());
$mb->emails->receiving->list(['limit' => 5, 'query' => 'refund']);
check_same('receiving.list: query alias', '/emails/receiving?limit=5&query=refund', $t->lastPath());

// ---- webhooks: events ----
$t->queue(200, ['object' => 'list', 'has_more' => true, 'data' => [['id' => 'msg_1', 'status' => 'failed']]]);
$res = $mb->webhooks->listEvents('5', ['status' => 'failed', 'type' => 'email.bounced', 'limit' => 50, 'after' => 'msg_0']);
check_same('webhooks.listEvents: query', '/webhooks/5/events?status=failed&type=email.bounced&limit=50&after=msg_0', $t->lastPath());
check_same('webhooks.listEvents: decoded', true, $res['has_more']);
$mb->webhooks->listEvents('5');
check_same('webhooks.listEvents: no params', '/webhooks/5/events', $t->lastPath());
$mb->webhooks->getEvent('5', 'msg_1');
check_same('webhooks.getEvent: path', '/webhooks/5/events/msg_1', $t->lastPath());
$mb->webhooks->listEventAttempts('5', 'msg_1');
check_same('webhooks.listEventAttempts: path', '/webhooks/5/events/msg_1/attempts', $t->lastPath());
$t->queue(200, ['object' => 'webhook_event_replay', 'id' => 'msg_1', 'attempt' => ['attempt' => 2]]);
$res = $mb->webhooks->replayEvent('5', 'msg_1');
check_same('webhooks.replayEvent: method', 'POST', $t->last()['method']);
check_same('webhooks.replayEvent: path', '/webhooks/5/events/msg_1/replay', $t->lastPath());
check_same('webhooks.replayEvent: decoded', 2, $res['attempt']['attempt']);

// ---- campaigns: recipients / clicked links ----
$t->queue(200, ['object' => 'list', 'has_more' => false, 'data' => [['id' => '9', 'open_count' => 2]]]);
$res = $mb->campaigns->recipients('c_1', ['type' => 'opened', 'limit' => 50, 'after' => '8']);
check_same('campaigns.recipients: query', '/campaigns/c_1/recipients?type=opened&limit=50&after=8', $t->lastPath());
check_same('campaigns.recipients: decoded', 2, $res['data'][0]['open_count']);
$mb->campaigns->recipients('c_1');
check_same('campaigns.recipients: no params', '/campaigns/c_1/recipients', $t->lastPath());
$t->queue(200, ['object' => 'list', 'data' => [['object' => 'campaign_link', 'url' => 'https://a', 'clicks' => 3]]]);
$res = $mb->campaigns->clickedLinks('c_1', ['limit' => 10]);
check_same('campaigns.clickedLinks: query', '/campaigns/c_1/clicked-links?limit=10', $t->lastPath());
check_same('campaigns.clickedLinks: decoded', 3, $res['data'][0]['clicks']);

// ---- events.get, automations.cancelRun / runs filters ----
$mb->events->get('signup.completed');
check_same('events.get: by name', '/events/signup.completed', $t->lastPath());
$t->queue(200, ['object' => 'automation_run', 'id' => 'r_1', 'automation_id' => 'a_1', 'status' => 'cancelled', 'cancelled' => true]);
$res = $mb->automations->cancelRun('a_1', 'r_1');
check_same('automations.cancelRun: method', 'POST', $t->last()['method']);
check_same('automations.cancelRun: path', '/automations/a_1/runs/r_1/cancel', $t->lastPath());
check_same('automations.cancelRun: decoded', true, $res['cancelled']);
$mb->automations->runs('a_1', ['status' => ['running', 'cancelled'], 'created_after' => '2026-11-01', 'created_before' => '2026-11-02']);
check_same('automations.runs: filters', '/automations/a_1/runs?status=running%2Ccancelled&created_after=2026-11-01&created_before=2026-11-02', $t->lastPath());
$mb->automations->runs('a_1', ['limit' => 5, 'status' => 'failed']);
check_same('automations.runs: string status unchanged', '/automations/a_1/runs?limit=5&status=failed', $t->lastPath());

// ---- templates folder filter; contacts import mapping ----
$mb->templates->list(['folder_id' => 'root', 'limit' => 10]);
check_same('templates.list: folder_id', '/templates?folder_id=root&limit=10', $t->lastPath());
// search (name, alias or subject) and status (draft | published) combine with
// folder_id; unset filters are not sent.
$mb->templates->list(['search' => 'welcome mail', 'status' => 'published', 'folder_id' => 'f_1', 'limit' => 5]);
check_same('templates.list: search + status + folder_id', '/templates?search=welcome%20mail&status=published&folder_id=f_1&limit=5', $t->lastPath());
$mb->templates->list(['status' => 'draft', 'folderId' => 'root']);
check_same('templates.list: status with the folderId spelling', '/templates?status=draft&folder_id=root', $t->lastPath());
$mb->templates->list(['search' => null, 'status' => null]);
check_same('templates.list: unset filters send nothing', '/templates', $t->lastPath());

$mapping = ['E-mail' => 'email', 'Notes' => 'ignore'];
$mb->contacts->previewImport(['audienceId' => 'aud_1', 'storage_key' => 'k', 'mapping' => $mapping]);
check_same('contacts.previewImport: path', '/audiences/aud_1/contacts/import/preview', $t->lastPath());
check_same('contacts.previewImport: mapping in body', ['storage_key' => 'k', 'mapping' => $mapping], $t->lastJson());
$mb->contacts->import(['audienceId' => 'aud_1', 'csv' => "E-mail\na@b.com", 'mapping' => $mapping]);
check_same('contacts.import: mapping in body', ['csv' => "E-mail\na@b.com", 'mapping' => $mapping], $t->lastJson());
