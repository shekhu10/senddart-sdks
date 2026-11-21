<?php

declare(strict_types=1);

// ---- inboxes: create / list / get / update / remove ----
[$mb, $t] = make_client();
$t->queue(201, ['object' => 'inbox', 'id' => '7', 'address' => 'support@acme.com', 'receiving' => 'ready']);
$res = $mb->inboxes->create(['email_address' => 'support@acme.com', 'name' => 'Support']);
check_same('inboxes.create: method', 'POST', $t->last()['method']);
check_same('inboxes.create: path', '/inboxes', $t->lastPath());
check_same('inboxes.create: body', ['email_address' => 'support@acme.com', 'name' => 'Support'], $t->lastJson());
check_same('inboxes.create: decoded', 'ready', $res['receiving']);
check_auth('inboxes.create', $t->last());

$mb->inboxes->list();
check_same('inboxes.list: path', '/inboxes', $t->lastPath());
$mb->inboxes->list(['limit' => 5, 'after' => '3']);
check_same('inboxes.list: pagination', '/inboxes?limit=5&after=3', $t->lastPath());
$mb->inboxes->get('7');
check_same('inboxes.get: path', '/inboxes/7', $t->lastPath());
$mb->inboxes->update('7', ['view_mode' => 'board']);
check_same('inboxes.update: method', 'PATCH', $t->last()['method']);
check_same('inboxes.update: body', ['view_mode' => 'board'], $t->lastJson());
$t->queue(200, ['object' => 'inbox', 'id' => '7', 'deleted' => true]);
$res = $mb->inboxes->remove('7');
check_same('inboxes.remove: method', 'DELETE', $t->last()['method']);
check_same('inboxes.remove: path', '/inboxes/7', $t->lastPath());
check_same('inboxes.remove: decoded', true, $res['deleted']);

$mb->inboxes->threads->get('7', '../x');
check_same('inboxes: ids are escaped', '/inboxes/7/threads/..%2Fx', $t->lastPath());

// ---- labels ----
$t->queue(201, ['object' => 'inbox_label', 'id' => 'l_1', 'threads' => 0]);
$res = $mb->inboxes->labels->create('7', ['name' => 'Billing', 'color' => 'amber']);
check_same('labels.create: path', '/inboxes/7/labels', $t->lastPath());
check_same('labels.create: body', ['name' => 'Billing', 'color' => 'amber'], $t->lastJson());
check_same('labels.create: decoded', 0, $res['threads']);
$mb->inboxes->labels->list('7');
check_same('labels.list: path', '/inboxes/7/labels', $t->lastPath());
$mb->inboxes->labels->update('7', 'l_1', ['color' => 'red']);
check_same('labels.update: method', 'PATCH', $t->last()['method']);
check_same('labels.update: path', '/inboxes/7/labels/l_1', $t->lastPath());
$mb->inboxes->labels->remove('7', 'l_1');
check_same('labels.remove: method', 'DELETE', $t->last()['method']);
check_same('labels.remove: path', '/inboxes/7/labels/l_1', $t->lastPath());

// ---- threads ----
$t->queue(200, ['object' => 'list', 'has_more' => false, 'data' => [['id' => 't_1']]]);
$res = $mb->inboxes->threads->list('7', [
    'folder' => 'archive', 'from' => ['a@x.com', 'b@x.com'], 'unread' => true, 'limit' => 10, 'after' => 't_0',
]);
check_same('threads.list: query', '/inboxes/7/threads?folder=archive&from=a%40x.com%2Cb%40x.com&unread=true&limit=10&after=t_0', $t->lastPath());
check_same('threads.list: decoded', 't_1', $res['data'][0]['id']);
$mb->inboxes->threads->list('7', ['unread' => false]);
check_same('threads.list: unread false', '/inboxes/7/threads?unread=false', $t->lastPath());
$mb->inboxes->threads->search('7', ['query' => 'refund', 'start_date' => '2026-11-01']);
check_same('threads.search: path', '/inboxes/7/threads/search?query=refund&start_date=2026-11-01', $t->lastPath());

$mb->inboxes->threads->get('7', 't_1');
check_same('threads.get: path', '/inboxes/7/threads/t_1', $t->lastPath());
$mb->inboxes->threads->update('7', 't_1', ['read' => true, 'assignee' => null]);
check_same('threads.update: method', 'PATCH', $t->last()['method']);
check_same('threads.update: body', ['read' => true, 'assignee' => null], $t->lastJson());
$t->queue(200, ['object' => 'inbox_thread', 'id' => 't_1', 'deleted' => false, 'folder' => 'trash']);
$res = $mb->inboxes->threads->remove('7', 't_1');
check_same('threads.remove: method', 'DELETE', $t->last()['method']);
check_same('threads.remove: decoded', 'trash', $res['folder']);

$mb->inboxes->threads->addLabels('7', 't_1', ['labels' => ['l_1']]);
check_same('threads.addLabels: method', 'POST', $t->last()['method']);
check_same('threads.addLabels: path', '/inboxes/7/threads/t_1/labels', $t->lastPath());
check_same('threads.addLabels: body', ['labels' => ['l_1']], $t->lastJson());
$mb->inboxes->threads->setLabels('7', 't_1', ['labels' => []]);
check_same('threads.setLabels: method', 'PUT', $t->last()['method']);
check_same('threads.setLabels: empty list stays an array', '{"labels":[]}', $t->last()['body']);
$mb->inboxes->threads->removeLabel('7', 't_1', 'l_1');
check_same('threads.removeLabel: method', 'DELETE', $t->last()['method']);
check_same('threads.removeLabel: path', '/inboxes/7/threads/t_1/labels/l_1', $t->lastPath());

$mb->inboxes->threads->listEmails('7', 't_1');
check_same('threads.listEmails: path', '/inboxes/7/threads/t_1/emails', $t->lastPath());
$mb->inboxes->threads->getEmail('7', 't_1', 'm_1');
check_same('threads.getEmail: path', '/inboxes/7/threads/t_1/emails/m_1', $t->lastPath());

$sent = ['object' => 'email', 'id' => 'em_9', 'inbox_id' => '7', 'thread_id' => 't_1'];
$t->queue(200, $sent);
$res = $mb->inboxes->threads->reply('7', 't_1', 'm_1', ['html' => '<p>Hi</p>', 'reply_all' => true], ['idempotencyKey' => 'r-1']);
check_same('threads.reply: path', '/inboxes/7/threads/t_1/emails/m_1/reply', $t->lastPath());
check_same('threads.reply: body', ['html' => '<p>Hi</p>', 'reply_all' => true], $t->lastJson());
check('threads.reply: idempotency key', in_array('Idempotency-Key: r-1', $t->last()['headers'], true));
check_same('threads.reply: decoded', $sent, $res);
$mb->inboxes->threads->forward('7', 't_1', 'm_1', ['to' => ['b@acme.com']]);
check_same('threads.forward: path', '/inboxes/7/threads/t_1/emails/m_1/forward', $t->lastPath());
check_same('threads.forward: body', ['to' => ['b@acme.com']], $t->lastJson());

// ---- drafts ----
$mb->inboxes->drafts->create('7');
check_same('drafts.create: path', '/inboxes/7/drafts', $t->lastPath());
check_same('drafts.create: empty body is an object', '{}', $t->last()['body']);
$mb->inboxes->drafts->create('7', ['mode' => 'reply', 'email_id' => 'm_1']);
check_same('drafts.create: body', ['mode' => 'reply', 'email_id' => 'm_1'], $t->lastJson());
$mb->inboxes->drafts->list('7', ['limit' => 2]);
check_same('drafts.list: path', '/inboxes/7/drafts?limit=2', $t->lastPath());
$mb->inboxes->drafts->get('7', 'd_1');
check_same('drafts.get: path', '/inboxes/7/drafts/d_1', $t->lastPath());
$mb->inboxes->drafts->update('7', 'd_1', ['subject' => 'Re: hi']);
check_same('drafts.update: method', 'PATCH', $t->last()['method']);
check_same('drafts.update: body', ['subject' => 'Re: hi'], $t->lastJson());
$mb->inboxes->drafts->remove('7', 'd_1');
check_same('drafts.remove: method', 'DELETE', $t->last()['method']);
$t->queue(200, $sent);
$res = $mb->inboxes->drafts->send('7', 'd_1', ['idempotencyKey' => 's-1']);
check_same('drafts.send: path', '/inboxes/7/drafts/d_1/send', $t->lastPath());
check_same('drafts.send: no body', null, $t->last()['body']);
check('drafts.send: idempotency key', in_array('Idempotency-Key: s-1', $t->last()['headers'], true));
check_same('drafts.send: decoded', 'em_9', $res['id']);

// ---- agent ----
$t->queue(200, ['object' => 'inbox_agent', 'tone' => ['length' => 50, 'register' => 50]]);
$res = $mb->inboxes->agent->get('7');
check_same('agent.get: path', '/inboxes/7/agent', $t->lastPath());
check_same('agent.get: decoded', 50, $res['tone']['length']);
$mb->inboxes->agent->update('7', ['instructions' => 'Be brief.', 'tone' => ['register' => 20]]);
check_same('agent.update: method', 'PATCH', $t->last()['method']);
check_same('agent.update: body', ['instructions' => 'Be brief.', 'tone' => ['register' => 20]], $t->lastJson());
