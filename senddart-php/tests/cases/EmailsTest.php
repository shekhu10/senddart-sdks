<?php

declare(strict_types=1);

// ---- emails->send ----
[$mb, $t] = make_client();
$t->queue(200, ['id' => 'em_1']);
$res = $mb->emails->send([
    'from' => 'Acme <hello@yourdomain.com>',
    'to' => ['user@example.com'],
    'subject' => 'Hello',
    'html' => '<p>Hi</p>',
], ['idempotencyKey' => 'order-123']);
check_same('emails.send: method', 'POST', $t->last()['method']);
check_same('emails.send: path', '/emails', $t->lastPath());
check_same('emails.send: body', [
    'from' => 'Acme <hello@yourdomain.com>',
    'to' => ['user@example.com'],
    'subject' => 'Hello',
    'html' => '<p>Hi</p>',
], $t->lastJson());
check_auth('emails.send', $t->last());
check('emails.send: idempotency header', in_array('Idempotency-Key: order-123', $t->last()['headers'], true));
check_same('emails.send: response', ['id' => 'em_1'], $res);

// The documented bound is 1-255 characters measured AFTER the server trims the
// value (VARCHAR(255)) — 255, not 256. The constant is exported so the rule is
// discoverable; the key itself is sent verbatim and the server is the authority
// (400 invalid_idempotency_key), so an over-long key is NOT rejected here.
check_same('client: idempotency key max length', 255, \SendDart\Client::IDEMPOTENCY_KEY_MAX_LENGTH);
$t->queue(200, ['id' => 'em_2']);
$over = str_repeat('k', \SendDart\Client::IDEMPOTENCY_KEY_MAX_LENGTH + 1);
$mb->emails->send(['from' => 'a@x.com', 'to' => 'u@e.com', 'subject' => 's', 'text' => 'b'], ['idempotencyKey' => $over]);
check('emails.send: over-long idempotency key is left to the server', in_array('Idempotency-Key: ' . $over, $t->last()['headers'], true));

// A key the API accepts must never be dropped on the way out. '0' and 0 are
// valid 1-character keys, but PHP's empty() is true for both — gating the header
// on !empty() silently turned an idempotent send into a plain one, so an
// automatic 429/503 retry could deliver the same email twice.
$idemHeaders = static fn (array $request): array => array_values(array_filter(
    $request['headers'],
    static fn (string $h): bool => str_starts_with($h, 'Idempotency-Key:')
));
foreach ([['0', "'0'"], [0, '0 (int)'], [12345, '12345 (int)']] as [$key, $label]) {
    $t->queue(200, ['id' => 'em_3']);
    $mb->emails->send(
        ['from' => 'a@x.com', 'to' => 'delivered@test.senddart.com', 'subject' => 's', 'text' => 'b'],
        ['idempotencyKey' => $key],
    );
    check_same(
        "emails.send: idempotency key {$label} is sent verbatim",
        ['Idempotency-Key: ' . $key],
        $idemHeaders($t->last()),
    );
}
// An absent, empty or non-scalar key sends no header at all (the API rejects an
// empty one with 400 invalid_idempotency_key).
foreach ([[null, 'null'], ['', "''"], [[], 'array']] as [$key, $label]) {
    $t->queue(200, ['id' => 'em_4']);
    $mb->emails->send(
        ['from' => 'a@x.com', 'to' => 'delivered@test.senddart.com', 'subject' => 's', 'text' => 'b'],
        ['idempotencyKey' => $key],
    );
    check_same("emails.send: idempotency key {$label} sends no header", [], $idemHeaders($t->last()));
}

// ---- batch->send (JSON list body) ----
[$mb, $t] = make_client();
$t->queue(200, ['data' => [['id' => 'em_1'], ['id' => 'em_2']]]);
$mb->batch->send([
    ['from' => 'a@x.com', 'to' => 'u1@e.com', 'subject' => 's1', 'text' => 'b1'],
    ['from' => 'a@x.com', 'to' => 'u2@e.com', 'subject' => 's2', 'text' => 'b2'],
]);
check_same('batch.send: method', 'POST', $t->last()['method']);
check_same('batch.send: path', '/emails/batch', $t->lastPath());
check('batch.send: body is a JSON array', str_starts_with((string) $t->last()['body'], '['));

// emails->batch alias hits the same endpoint
$mb->emails->batch([['from' => 'a@x.com', 'to' => 'u@e.com', 'subject' => 's', 'text' => 'b']]);
check_same('emails.batch alias: path', '/emails/batch', $t->lastPath());

// ---- list with pagination ----
[$mb, $t] = make_client();
$mb->emails->list(['limit' => 2, 'after' => 'em_1']);
check_same('emails.list: method', 'GET', $t->last()['method']);
check_same('emails.list: path', '/emails?limit=2&after=em_1', $t->lastPath());
check_same('emails.list: no body on GET', null, $t->last()['body']);

// status/search filters are server-side
$mb->emails->list(['status' => 'bounced', 'search' => 'ada@', 'domain_id' => 'dom_1']);
check_same('emails.list: status/search filters', '/emails?status=bounced&search=ada%40&domain_id=dom_1', $t->lastPath());

// folder is forwarded too (outbox|sent|scheduled|failed; the server 422s
// any other value)
$mb->emails->list(['folder' => 'scheduled']);
check_same('emails.list: folder filter', '/emails?folder=scheduled', $t->lastPath());

// ---- sources (per-source send metrics, not paginated) ----
$mb->emails->sources();
check_same('emails.sources: method', 'GET', $t->last()['method']);
check_same('emails.sources: path', '/emails/sources', $t->lastPath());

// ---- get with a path-traversal id is escaped ----
$mb->emails->get('../api-keys');
check_same('emails.get: traversal id is percent-encoded', '/emails/..%2Fapi-keys', $t->lastPath());

// ---- update (reschedule) + cancel ----
$mb->emails->update('em_1', ['scheduled_at' => '2026-08-01T00:00:00Z']);
check_same('emails.update: method', 'PATCH', $t->last()['method']);
check_same('emails.update: path', '/emails/em_1', $t->lastPath());
check_same('emails.update: body', ['scheduled_at' => '2026-08-01T00:00:00Z'], $t->lastJson());

$mb->emails->cancel('em_1');
check_same('emails.cancel: method', 'POST', $t->last()['method']);
check_same('emails.cancel: path', '/emails/em_1/cancel', $t->lastPath());
check_same('emails.cancel: no body', null, $t->last()['body']);

// ---- sent-email attachments ----
$mb->emails->listAttachments(id: 'em_1');
check_same('emails.listAttachments: path', '/emails/em_1/attachments', $t->lastPath());
$mb->emails->getAttachment(id: 'em_1', attachmentId: 'att_9');
check_same('emails.getAttachment: path', '/emails/em_1/attachments/att_9', $t->lastPath());

// ---- receiving sub-resource ----
[$mb, $t] = make_client();
$mb->emails->receiving->list(['limit' => 5]);
check_same('receiving.list: path', '/emails/receiving?limit=5', $t->lastPath());

$mb->emails->receiving->get('rcv_1');
check_same('receiving.get: path', '/emails/receiving/rcv_1', $t->lastPath());

$mb->emails->receiving->listAddresses();
check_same('receiving.listAddresses: path', '/emails/receiving/addresses', $t->lastPath());

$mb->emails->receiving->listAttachments('rcv_1');
check_same('receiving.listAttachments: path', '/emails/receiving/rcv_1/attachments', $t->lastPath());

$mb->emails->receiving->listAttachments('rcv_1', ['limit' => 10]);
check_same('receiving.listAttachments: pagination', '/emails/receiving/rcv_1/attachments?limit=10', $t->lastPath());

$t->queue(200, 'RAWBYTES');
$bytes = $mb->emails->receiving->getAttachment('rcv_1', 'att_1');
check_same('receiving.getAttachment: raw bytes returned', 'RAWBYTES', $bytes);
check_same('receiving.getAttachment: path', '/emails/receiving/rcv_1/attachments/att_1', $t->lastPath());
check_auth('receiving.getAttachment', $t->last());

$t->queue(200, "From: a@b.c\r\n\r\nbody");
$raw = $mb->emails->receiving->getRaw('rcv_1');
check_same('receiving.getRaw: raw MIME returned', "From: a@b.c\r\n\r\nbody", $raw);
check_same('receiving.getRaw: path', '/emails/receiving/rcv_1/raw', $t->lastPath());

$mb->emails->receiving->forward('rcv_1', ['from' => 'me@yourdomain.com', 'to' => 'team@you.com']);
check_same('receiving.forward: method', 'POST', $t->last()['method']);
check_same('receiving.forward: path', '/emails/receiving/rcv_1/forward', $t->lastPath());
check_same('receiving.forward: body', ['from' => 'me@yourdomain.com', 'to' => 'team@you.com'], $t->lastJson());

$mb->emails->receiving->reply('rcv_1', ['from' => 'me@yourdomain.com', 'text' => 'thanks!']);
check_same('receiving.reply: path', '/emails/receiving/rcv_1/reply', $t->lastPath());

$mb->emails->receiving->remove('rcv_1');
check_same('receiving.remove: method', 'DELETE', $t->last()['method']);
check_same('receiving.remove: path', '/emails/receiving/rcv_1', $t->lastPath());

// ---- the idempotency key is read in both spellings (SD11) ----
// 'idempotency_key' (the header's own casing, and the other SDKs' spelling)
// used to be dropped without a word, turning a retry-safe send into a plain one.
[$mb, $t] = make_client();
$keyOf = static function (array $request): ?string {
    foreach ($request['headers'] as $header) {
        if (str_starts_with($header, 'Idempotency-Key: ')) {
            return substr($header, strlen('Idempotency-Key: '));
        }
    }
    return null;
};
$payload = ['from' => 'a@yourdomain.com', 'to' => ['b@example.com'], 'subject' => 's', 'html' => 'h'];
$mb->emails->send($payload, ['idempotency_key' => 'k-snake']);
check_same('idempotency: idempotency_key reaches the header', 'k-snake', $keyOf($t->last()));
$mb->batch->send([$payload], ['idempotency_key' => 'batch-1']);
check_same('idempotency: batch idempotency_key', 'batch-1', $keyOf($t->last()));
$mb->emails->receiving->reply('rcv_1', ['html' => 'h'], ['idempotency_key' => 'reply-1']);
check_same('idempotency: received reply idempotency_key', 'reply-1', $keyOf($t->last()));
$mb->inboxes->drafts->send('inb_1', 'drf_1', ['idempotency_key' => 'draft-1']);
check_same('idempotency: inbox draft send idempotency_key', 'draft-1', $keyOf($t->last()));
$mb->emails->send($payload, ['idempotency_key' => 'twin', 'idempotencyKey' => 'documented']);
check_same('idempotency: the documented spelling wins', 'documented', $keyOf($t->last()));

// ---- "", "." and ".." are refused before any request (SD12) ----
// "/emails/" is the list and "/campaigns/.." the parent resource, so such an
// id would land the call on a different endpoint.
[$mb, $t] = make_client();
$calls = [
    'emails.get' => static fn (string $id) => $mb->emails->get($id),
    'campaigns.remove' => static fn (string $id) => $mb->campaigns->remove($id),
    'campaigns.removeFollowup (2nd id)' => static fn (string $id) => $mb->campaigns->removeFollowup('cmp_1', $id),
    'inboxes.threads.remove' => static fn (string $id) => $mb->inboxes->threads->remove('inb_1', $id),
    'inboxes.threads.remove (inbox id)' => static fn (string $id) => $mb->inboxes->threads->remove($id, 'thr_1'),
    'contacts.remove' => static fn (string $id) => $mb->contacts->remove(['id' => $id]),
    'contacts.import (audience id)' => static fn (string $id) => $mb->contacts->import(['audienceId' => $id, 'csv' => 'email']),
];
foreach (['', '.', '..'] as $bad) {
    foreach ($calls as $name => $call) {
        $caught = null;
        try {
            $call($bad);
        } catch (\SendDart\Exceptions\SendDartException $e) {
            $caught = $e;
        }
        check_same("path escape: {$name} " . var_export($bad, true) . ' → validation_error', 'validation_error', $caught?->getName());
        check_same("path escape: {$name} " . var_export($bad, true) . ' → status 0', 0, $caught?->getStatusCode());
    }
}
check_same('path escape: nothing was sent', 0, count($t->requests));
check_same('path escape: a missing contact id is refused too', 'validation_error', (static function () use ($mb): ?string {
    try {
        $mb->contacts->get([]);
    } catch (\SendDart\Exceptions\SendDartException $e) {
        return $e->getName();
    }
    return null;
})());
$mb->emails->get('...');
check_same('path escape: "..." is an ordinary id', '/emails/...', $t->lastPath());
$mb->contacts->get(['id' => 'a.b@yourdomain.com']);
check_same('path escape: dotted email id', '/contacts/a.b%40yourdomain.com', $t->lastPath());
check_same('path escape: still percent-encodes', 'a%20b%2Fc..%2B%2A', \SendDart\Client::e('a b/c..+*'));
