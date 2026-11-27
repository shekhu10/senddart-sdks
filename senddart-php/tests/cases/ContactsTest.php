<?php

declare(strict_types=1);

// ---- create: flat, domain-first ----
[$mb, $t] = make_client();
$mb->contacts->create([
    'domain' => 'example.com',
    'email' => 'user@example.com',
    'first_name' => 'Ada',
]);
check_same('contacts.create flat: method', 'POST', $t->last()['method']);
check_same('contacts.create flat: path', '/contacts', $t->lastPath());
check_same('contacts.create flat: domain kept in body', [
    'domain' => 'example.com',
    'email' => 'user@example.com',
    'first_name' => 'Ada',
], $t->lastJson());

// ---- create: nested audience route strips audienceId + domain from body ----
$mb->contacts->create([
    'audienceId' => 'aud_1',
    'domain' => 'example.com',
    'email' => 'user@example.com',
]);
check_same('contacts.create nested: path', '/audiences/aud_1/contacts', $t->lastPath());
check_same('contacts.create nested: body has neither audienceId nor domain', ['email' => 'user@example.com'], $t->lastJson());

// ---- get: by email + domain ----
$mb->contacts->get(['id' => 'user@example.com', 'domain' => 'example.com']);
check_same('contacts.get: email id encoded + domain query', '/contacts/user%40example.com?domain=example.com', $t->lastPath());

$mb->contacts->get(['id' => 'cont_1', 'audienceId' => 'aud_1']);
check_same('contacts.get nested: path', '/audiences/aud_1/contacts/cont_1', $t->lastPath());

// ---- list: flat requires domain; nested ignores it ----
$mb->contacts->list(['domain' => 'example.com', 'limit' => 10, 'segment_id' => 'seg_1']);
check_same('contacts.list flat: path', '/contacts?domain=example.com&limit=10&segment_id=seg_1', $t->lastPath());

$mb->contacts->list(['audienceId' => 'aud_1', 'domain' => 'example.com', 'limit' => 10]);
check_same('contacts.list nested: domain omitted from query', '/audiences/aud_1/contacts?limit=10', $t->lastPath());

// ---- batch import ----
$mb->contacts->batch([
    'audienceId' => 'aud_1',
    'on_conflict' => 'skip',
    'contacts' => [['email' => 'a@b.com'], ['email' => 'c@d.com']],
]);
check_same('contacts.batch: path', '/audiences/aud_1/contacts/batch?on_conflict=skip', $t->lastPath());
check_same('contacts.batch: body wraps contacts', ['contacts' => [['email' => 'a@b.com'], ['email' => 'c@d.com']]], $t->lastJson());

// ---- batch import, domain-first ----
// One batch takes the account's contact-limit lock once; a create() loop takes
// it per contact, which is why this door exists.
$mb->contacts->batch([
    'domain' => 'x.com',
    'contacts' => [['email' => 'a@b.com']],
]);
check_same('contacts.batch: flat path', '/contacts/batch', $t->lastPath());
// `domain` travels in the BODY here, exactly as for POST /contacts.
check_same(
    'contacts.batch: flat body carries domain',
    ['contacts' => [['email' => 'a@b.com']], 'domain' => 'x.com'],
    $t->lastJson()
);

$mb->contacts->batch([
    'domain' => 'x.com',
    'on_conflict' => 'skip',
    'contacts' => [['email' => 'a@b.com']],
]);
check_same('contacts.batch: flat path keeps on_conflict', '/contacts/batch?on_conflict=skip', $t->lastPath());

// The audience-scoped form must NOT start sending a domain.
$mb->contacts->batch([
    'audienceId' => 'aud_1',
    'contacts' => [['email' => 'a@b.com']],
]);
check_same('contacts.batch: nested body has no domain', ['contacts' => [['email' => 'a@b.com']]], $t->lastJson());

// An EMPTY audienceId counts as absent — the flat route, never the malformed
// POST /audiences//contacts/batch.
$mb->contacts->batch([
    'audienceId' => '',
    'domain' => 'x.com',
    'contacts' => [['email' => 'a@b.com']],
]);
check_same('contacts.batch: empty audienceId uses the flat path', '/contacts/batch', $t->lastPath());
check_same(
    'contacts.batch: empty audienceId still carries domain in the body',
    ['contacts' => [['email' => 'a@b.com']], 'domain' => 'x.com'],
    $t->lastJson()
);

// ---- CSV import ----
$mb->contacts->import([
    'audienceId' => 'aud_1',
    'csv' => "email,company\na@b.com,Acme",
    'create_properties' => false,
]);
check_same('contacts.import: strict-mode query', '/audiences/aud_1/contacts/import?create_properties=false', $t->lastPath());
check_same('contacts.import: csv body', ['csv' => "email,company\na@b.com,Acme"], $t->lastJson());

// segment_id rides on the query string alongside on_conflict
$mb->contacts->import([
    'audienceId' => 'aud_1',
    'csv' => 'email\na@b.com',
    'file_name' => 'leads.csv',
    'on_conflict' => 'skip',
    'segment_id' => 'seg_1',
]);
check_same('contacts.import: segment_id query', '/audiences/aud_1/contacts/import?on_conflict=skip&segment_id=seg_1', $t->lastPath());
check_same('contacts.import: file_name body', ['csv' => 'email\na@b.com', 'file_name' => 'leads.csv'], $t->lastJson());

// pre-uploaded file mode sends storage_key instead of csv
$mb->contacts->import(['audienceId' => 'aud_1', 'storage_key' => 'imports/abc.csv']);
check_same('contacts.import: storage_key body', ['storage_key' => 'imports/abc.csv'], $t->lastJson());

// ---- presigned direct upload ----
$mb->contacts->createImportUpload(['audienceId' => 'aud_1', 'filename' => 'leads.csv', 'size' => 2048]);
check_same('contacts.createImportUpload: method', 'POST', $t->last()['method']);
check_same('contacts.createImportUpload: path', '/audiences/aud_1/contacts/import/upload', $t->lastPath());
check_same('contacts.createImportUpload: body', ['filename' => 'leads.csv', 'size' => 2048], $t->lastJson());

// ---- update: flat by email keeps domain in body ----
$mb->contacts->update([
    'id' => 'user@example.com',
    'domain' => 'example.com',
    'unsubscribed' => true,
]);
check_same('contacts.update flat: method', 'PATCH', $t->last()['method']);
check_same('contacts.update flat: path', '/contacts/user%40example.com', $t->lastPath());
check_same('contacts.update flat: body', ['domain' => 'example.com', 'unsubscribed' => true], $t->lastJson());

// ---- remove: nested + flat with domain ----
$mb->contacts->remove(['id' => 'cont_1', 'audienceId' => 'aud_1']);
check_same('contacts.remove nested: method', 'DELETE', $t->last()['method']);
check_same('contacts.remove nested: path', '/audiences/aud_1/contacts/cont_1', $t->lastPath());

$mb->contacts->remove(['id' => 'user@example.com', 'domain' => 'example.com']);
check_same('contacts.remove flat: path', '/contacts/user%40example.com?domain=example.com', $t->lastPath());

// ---- segments + topics helpers ----
$mb->contacts->addToSegment('cont_1', 'seg_1');
check_same('contacts.addToSegment: method', 'POST', $t->last()['method']);
check_same('contacts.addToSegment: path', '/contacts/cont_1/segments/seg_1', $t->lastPath());

$mb->contacts->removeFromSegment('cont_1', 'seg_1');
check_same('contacts.removeFromSegment: method', 'DELETE', $t->last()['method']);

$mb->contacts->listSegments('cont_1');
check_same('contacts.listSegments: path', '/contacts/cont_1/segments', $t->lastPath());
$mb->contacts->listSegments('cont_1', ['limit' => 5]);
check_same('contacts.listSegments: pagination', '/contacts/cont_1/segments?limit=5', $t->lastPath());

$mb->contacts->getTopics('cont_1');
check_same('contacts.getTopics: path', '/contacts/cont_1/topics', $t->lastPath());
$mb->contacts->getTopics('cont_1', ['limit' => 5]);
check_same('contacts.getTopics: pagination', '/contacts/cont_1/topics?limit=5', $t->lastPath());

$mb->contacts->updateTopics('cont_1', ['topics' => [['id' => 'top_1', 'subscription' => 'opt_in']]]);
check_same('contacts.updateTopics: method', 'PATCH', $t->last()['method']);
check_same('contacts.updateTopics: path', '/contacts/cont_1/topics', $t->lastPath());
check_same('contacts.updateTopics: body', ['topics' => [['id' => 'top_1', 'subscription' => 'opt_in']]], $t->lastJson());

// ---- option keys the SDK reads are accepted in either spelling (SD11) ----
// 'audience_id' used to be posted to the FLAT route as a stray body field.
[$mb, $t] = make_client();
$mb->contacts->create(['audience_id' => 'aud_1', 'domain' => 'yourdomain.com', 'email' => 'a@b.com']);
check_same('contacts.create (audience_id): nested route', '/audiences/aud_1/contacts', $t->lastPath());
check_same('contacts.create (audience_id): routing key not in body', ['email' => 'a@b.com'], $t->lastJson());
$mb->contacts->update(['id' => 'cont_1', 'audience_id' => 'aud_1', 'first_name' => 'Ada']);
check_same('contacts.update (audience_id): nested route', '/audiences/aud_1/contacts/cont_1', $t->lastPath());
check_same('contacts.update (audience_id): body', ['first_name' => 'Ada'], $t->lastJson());
$mb->contacts->get(['id' => 'cont_1', 'audience_id' => 'aud_1']);
check_same('contacts.get (audience_id): nested route', '/audiences/aud_1/contacts/cont_1', $t->lastPath());
$mb->contacts->remove(['id' => 'cont_1', 'audience_id' => 'aud_1']);
check_same('contacts.remove (audience_id): nested route', '/audiences/aud_1/contacts/cont_1', $t->lastPath());
$mb->contacts->list(['audience_id' => 'aud_1', 'segmentId' => 'seg_1', 'limit' => 5]);
check_same('contacts.list (audience_id, segmentId): query', '/audiences/aud_1/contacts?limit=5&segment_id=seg_1', $t->lastPath());
$mb->contacts->batch(['audience_id' => 'aud_1', 'contacts' => [['email' => 'a@b.com']], 'onConflict' => 'skip']);
check_same('contacts.batch (audience_id, onConflict): route', '/audiences/aud_1/contacts/batch?on_conflict=skip', $t->lastPath());
$mb->contacts->import(['audience_id' => 'aud_1', 'csv' => "email\na@b.com", 'createProperties' => false,
    'segmentId' => 'seg_1', 'fileName' => 'list.csv']);
check_same('contacts.import (camelCase options): route', '/audiences/aud_1/contacts/import?create_properties=false&segment_id=seg_1', $t->lastPath());
check_same('contacts.import (camelCase options): body', ['csv' => "email\na@b.com", 'file_name' => 'list.csv'], $t->lastJson());
$mb->contacts->previewImport(['audience_id' => 'aud_1', 'storageKey' => 'k']);
check_same('contacts.previewImport (storageKey): body', ['storage_key' => 'k'], $t->lastJson());
$mb->contacts->createImportUpload(['audience_id' => 'aud_1', 'filename' => 'list.csv', 'size' => 10]);
check_same('contacts.createImportUpload (audience_id): route', '/audiences/aud_1/contacts/import/upload', $t->lastPath());
// The documented spelling wins when both are given.
$mb->contacts->get(['id' => 'cont_1', 'audienceId' => 'aud_doc', 'audience_id' => 'aud_twin']);
check_same('contacts.get: documented spelling wins', '/audiences/aud_doc/contacts/cont_1', $t->lastPath());
// Query filters too: a mis-cased filter is applied, not dropped.
$mb->templates->list(['folderId' => 'root', 'limit' => 5]);
check_same('templates.list (folderId): filter applied', '/templates?folder_id=root&limit=5', $t->lastPath());
$mb->templates->list(['folderId' => 'twin', 'folder_id' => 'doc']);
check_same('templates.list: documented spelling wins', '/templates?folder_id=doc', $t->lastPath());
$mb->automations->runs('auto_1', ['createdAfter' => '2026-01-01', 'limit' => 2]);
check_same('automations.runs (createdAfter): filter applied', '/automations/auto_1/runs?created_after=2026-01-01&limit=2', $t->lastPath());

// ---- an empty mapping is a JSON object; a contacts list with gaps stays a JSON array (SD9) ----
$mb->contacts->import(['audienceId' => 'aud_1', 'storage_key' => 'k', 'mapping' => []]);
check_same('contacts.import: empty mapping sent as {}', '{"storage_key":"k","mapping":{}}', $t->last()['body']);
$mb->contacts->previewImport(['audienceId' => 'aud_1', 'storage_key' => 'k', 'mapping' => []]);
check_same('contacts.previewImport: empty mapping sent as {}', '{"storage_key":"k","mapping":{}}', $t->last()['body']);
$mb->contacts->import(['audienceId' => 'aud_1', 'storage_key' => 'k', 'mapping' => ['E-mail' => 'email']]);
check_same('contacts.import: a mapping stays an object', ['E-mail' => 'email'], $t->lastJson()['mapping'] ?? null);
$filtered = array_filter([['email' => 'a@b.com'], ['email' => ''], ['email' => 'c@d.com']], static fn (array $c): bool => $c['email'] !== '');
$mb->contacts->batch(['domain' => 'yourdomain.com', 'contacts' => $filtered]);
check_same('contacts.batch: filtered list re-indexed into a JSON array',
    '{"contacts":[{"email":"a@b.com"},{"email":"c@d.com"}],"domain":"yourdomain.com"}', $t->last()['body']);

// ---- contact segment / topic calls by EMAIL take a 'domain' ----
[$mb, $t] = make_client();
$mb->contacts->addToSegment('ada@example.com', 'seg_1', ['domain' => 'yourdomain.com']);
check_same('contacts.addToSegment (domain): path', '/contacts/ada%40example.com/segments/seg_1?domain=yourdomain.com', $t->lastPath());
check_same('contacts.addToSegment (domain): no body', null, $t->last()['body']);
$mb->contacts->removeFromSegment('ada@example.com', 'seg_1', ['domain' => 'yourdomain.com']);
check_same('contacts.removeFromSegment (domain): path', '/contacts/ada%40example.com/segments/seg_1?domain=yourdomain.com', $t->lastPath());
$mb->contacts->listSegments('ada@example.com', ['domain' => 'yourdomain.com', 'limit' => 5]);
check_same('contacts.listSegments (domain): query', '/contacts/ada%40example.com/segments?domain=yourdomain.com&limit=5', $t->lastPath());
$mb->contacts->getTopics('ada@example.com', ['domain' => 'yourdomain.com']);
check_same('contacts.getTopics (domain): query', '/contacts/ada%40example.com/topics?domain=yourdomain.com', $t->lastPath());
$mb->contacts->updateTopics('ada@example.com', ['domain' => 'yourdomain.com', 'topics' => []]);
check_same('contacts.updateTopics (domain): in body', 'yourdomain.com', $t->lastJson()['domain'] ?? null);
$mb->contacts->addToSegment('cont_1', 'seg_1');
check_same('contacts.addToSegment: no domain → no query', '/contacts/cont_1/segments/seg_1', $t->lastPath());

// ---- CSV import results carry bad_rows and duplicate_rows ----
$t->queue(200, ['object' => 'contact_import', 'imported' => 8, 'skipped' => 2, 'invalid_rows' => 1,
    'bad_rows' => [['row' => 7, 'reason' => 'Not a valid email address.']], 'duplicate_rows' => 1]);
$res = $mb->contacts->import(['audienceId' => 'aud_1', 'csv' => "email\na@b.com"]);
check_same('contacts.import: bad_rows', [['row' => 7, 'reason' => 'Not a valid email address.']], $res['bad_rows']);
check_same('contacts.import: duplicate_rows', 1, $res['duplicate_rows']);
$t->queue(201, ['object' => 'sheet_import', 'imported' => 2, 'segment_id' => null,
    'bad_rows' => [['row' => 3, 'reason' => 'Not a valid email.']], 'duplicate_rows' => 1]);
$res = $mb->audiences->importSheet('aud_1', ['url' => 'https://docs.google.com/x']);
check_same('audiences.importSheet: bad_rows', [['row' => 3, 'reason' => 'Not a valid email.']], $res['bad_rows']);
check_same('audiences.importSheet: duplicate_rows', 1, $res['duplicate_rows']);
$t->queue(201, ['object' => 'sheet_import', 'imported' => 2, 'segment_id' => null, 'segment_name' => null,
    'segment_skipped' => ['reason' => 'segment_limit_reached', 'message' => 'Limit reached.']]);
$res = $mb->audiences->importSheet('aud_1', ['url' => 'https://docs.google.com/x']);
check_same('audiences.importSheet: no segment', [null, 'segment_limit_reached'], [$res['segment_id'], $res['segment_skipped']['reason']]);

// ---- automations: insufficient_automation_runs (409, not retried) and allow_partial ----
$t->queue(409, ['statusCode' => 409, 'name' => 'insufficient_automation_runs', 'message' => 'x', 'contacts' => 1200, 'runs_left' => 200]);
$before = count($t->requests);
$caught = null;
try {
    $mb->automations->update('auto_1', ['status' => 'enabled']);
} catch (\SendDart\Exceptions\SendDartException $e) {
    $caught = $e;
}
check_same('automations.update: insufficient_automation_runs', ['insufficient_automation_runs', 409, 1200, 200],
    [$caught?->getName(), $caught?->getStatusCode(), $caught?->getBody()['contacts'] ?? null, $caught?->getBody()['runs_left'] ?? null]);
check_same('automations.update: 409 sent once', 1, count($t->requests) - $before);
$mb->automations->update('auto_1', ['status' => 'enabled', 'allow_partial' => true]);
check_same('automations.update: allow_partial in body', ['status' => 'enabled', 'allow_partial' => true], $t->lastJson());

// ---- events.send: run_limit_reached instead of a 429 ----
$t->queue(200, ['object' => 'event', 'id' => 'ev_1', 'event' => 'signup.completed', 'contact_id' => 'c_1', 'enrolled' => 0, 'run_limit_reached' => true]);
$res = $mb->events->send(['event' => 'signup.completed', 'domain' => 'yourdomain.com', 'email' => 'a@b.com']);
check_same('events.send: run_limit_reached', true, $res['run_limit_reached']);
