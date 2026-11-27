// 1.1.0 additions: campaign tools, follow-ups, segment moves, import preview,
// inbound read state, GET /user, new list filters, on_waiting, response
// headers, autoPaginate and the deprecated DNS methods.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import {
  SendDart,
  autoPaginate,
  parseRateLimit,
  SendDartPaginationError,
  type ApiKey,
  type Automation,
} from '../src/index';

interface Captured { url: string; method: string; headers: Record<string, string>; body: any }

// A fetch stub built on the real Response class, so `headers` behaves like production.
function stub(status: number, body: unknown, headers: Record<string, string> = {}) {
  const calls: Captured[] = [];
  const fn = (async (url: string, init: any) => {
    calls.push({ url, method: init.method, headers: init.headers, body: init.body ? JSON.parse(init.body) : undefined });
    return new Response(body === undefined ? '' : JSON.stringify(body), {
      status, headers: { 'Content-Type': 'application/json', ...headers },
    });
  }) as unknown as typeof fetch;
  return { fn, calls, mb: new SendDart('mb_test', { baseUrl: 'https://api.test', fetch: fn, maxRetries: 0 }) };
}

test('campaigns.duplicate / saveAsTemplate POST with no body and return { object, id, name }', async () => {
  const { mb, calls } = stub(201, { object: 'campaign', id: 'c2', name: 'Launch (copy)' });
  const dup = await mb.campaigns.duplicate('c 1');
  assert.equal(calls[0].method, 'POST');
  assert.equal(calls[0].url, 'https://api.test/campaigns/c%201/duplicate');
  assert.equal(calls[0].body, undefined);
  assert.equal(dup.data?.name, 'Launch (copy)');

  const t = stub(201, { object: 'template', id: 't1', name: 'Launch' });
  const res = await t.mb.campaigns.saveAsTemplate('c1');
  assert.equal(t.calls[0].url, 'https://api.test/campaigns/c1/template');
  assert.deepEqual(res.data, { object: 'template', id: 't1', name: 'Launch' });
});

test('campaigns.test sends { to } and forwards the Idempotency-Key', async () => {
  const { mb, calls } = stub(200, { object: 'email', id: 'em1', to: ['a@x.com', 'b@x.com'] });
  const res = await mb.campaigns.test('c1', { to: ['a@x.com', 'b@x.com'] }, { idempotencyKey: 'test-1' });
  assert.equal(calls[0].method, 'POST');
  assert.equal(calls[0].url, 'https://api.test/campaigns/c1/test');
  assert.deepEqual(calls[0].body, { to: ['a@x.com', 'b@x.com'] });
  assert.equal(calls[0].headers['Idempotency-Key'], 'test-1');
  assert.deepEqual(res.data?.to, ['a@x.com', 'b@x.com']);

  const one = stub(200, { object: 'email', id: 'em2', to: ['a@x.com'] });
  await one.mb.campaigns.test('c1', { to: 'a@x.com, b@x.com' });
  assert.deepEqual(one.calls[0].body, { to: 'a@x.com, b@x.com' });
  assert.equal(one.calls[0].headers['Idempotency-Key'], undefined);
});

test('campaigns.continueSending POSTs /continue and surfaces a 409', async () => {
  const ok = stub(200, { id: 'c1', status: 'queued', remaining: 42 });
  const res = await ok.mb.campaigns.continueSending('c1');
  assert.equal(ok.calls[0].url, 'https://api.test/campaigns/c1/continue');
  assert.equal(ok.calls[0].method, 'POST');
  assert.deepEqual(res.data, { id: 'c1', status: 'queued', remaining: 42 });

  const bad = stub(409, { statusCode: 409, name: 'validation_error', message: 'Only a paused campaign can be continued.' });
  const err = await bad.mb.campaigns.continueSending('c1');
  assert.equal(err.error?.statusCode, 409);
  assert.equal(err.error?.name, 'validation_error');
});

test('campaigns.bouncedContacts then removeBouncedContacts({ version })', async () => {
  const version = 'a'.repeat(64);
  const get = stub(200, { count: 2, sample: ['x@y.com', 'z@y.com'], version });
  const preview = await get.mb.campaigns.bouncedContacts('c1');
  assert.equal(get.calls[0].method, 'GET');
  assert.equal(get.calls[0].url, 'https://api.test/campaigns/c1/bounced-contacts');
  assert.equal(preview.data?.version, version);

  const post = stub(200, { removed: 2 });
  const removed = await post.mb.campaigns.removeBouncedContacts('c1', { version: preview.data!.version });
  assert.equal(post.calls[0].method, 'POST');
  assert.equal(post.calls[0].url, 'https://api.test/campaigns/c1/bounced-contacts');
  assert.deepEqual(post.calls[0].body, { version });
  assert.equal(removed.data?.removed, 2);
});

test('campaigns.batches GETs the daily-batch progress object', async () => {
  const body = {
    remaining_count: 10, current_batch_id: 'b1', can_send: true, history_complete: true, in_progress: false,
    data: [{ id: 'b1', requested_count: 5, selected_count: 5, created_at: '2026-11-20T00:00:00Z', attempted_count: 5, sent_count: 4, failed_count: 1 }],
  };
  const { mb, calls } = stub(200, body);
  const res = await mb.campaigns.batches('c1');
  assert.equal(calls[0].url, 'https://api.test/campaigns/c1/batches');
  assert.equal(res.data?.data[0].failed_count, 1);
  assert.equal(res.data?.remaining_count, 10);
});

test('campaign follow-ups: create, get, update (full body + resend flag), cancel', async () => {
  const create = stub(201, { object: 'campaign_followup', id: 'cfu_1', recipients: 3, status: 201 });
  const payload = { condition: 'opened' as const, delay_days: 0, delay_hours: 6, html: '<p>Hi again</p>' };
  const created = await create.mb.campaigns.createFollowup('c1', payload);
  assert.equal(create.calls[0].method, 'POST');
  assert.equal(create.calls[0].url, 'https://api.test/campaigns/c1/followups');
  assert.deepEqual(create.calls[0].body, payload);
  assert.equal(created.data?.recipients, 3);

  const get = stub(200, { object: 'campaign_followup', id: 'cfu_1', condition: 'opened', delay_days: 0, delay_hours: 6,
    delivery_counts: { pending: 1, sending: 0, sent: 2, failed: 0, canceled: 0 } });
  const one = await get.mb.campaigns.getFollowup('c1', 'cfu_1');
  assert.equal(get.calls[0].url, 'https://api.test/campaigns/c1/followups/cfu_1');
  assert.equal(one.data?.delivery_counts.sent, 2);

  const upd = stub(200, { object: 'campaign_followup', id: 'cfu_1', recipients: 5, status: 200 });
  await upd.mb.campaigns.updateFollowup('c1', 'cfu_1', { ...payload, subject: 'Still there?', resend_previously_sent: true });
  assert.equal(upd.calls[0].method, 'PATCH');
  assert.deepEqual(upd.calls[0].body, { ...payload, subject: 'Still there?', resend_previously_sent: true });

  const del = stub(200, { object: 'campaign_followup', id: 'cfu_1', canceled: true });
  const canceled = await del.mb.campaigns.removeFollowup('c1', 'cfu 1');
  assert.equal(del.calls[0].method, 'DELETE');
  assert.equal(del.calls[0].url, 'https://api.test/campaigns/c1/followups/cfu%201');
  assert.equal(canceled.data?.canceled, true);

  const retry = stub(200, { object: 'campaign_followup', id: 'cfu_1', status: 'scheduled' });
  const retried = await retry.mb.campaigns.retryFollowup('c1', 'cfu 1');
  assert.deepEqual([retry.calls[0].method, retry.calls[0].url, retry.calls[0].body],
    ['POST', 'https://api.test/campaigns/c1/followups/cfu%201/retry', undefined]);
  assert.equal(retry.calls[0].headers['Idempotency-Key'], undefined);
  const status: string | undefined = retried.data?.status;
  assert.equal(status, 'scheduled');
});

test('automations.duplicate POSTs /duplicate and returns the disabled copy', async () => {
  const { mb, calls } = stub(201, { object: 'automation', id: 'a2', name: 'Welcome (copy)', status: 'disabled' });
  const res = await mb.automations.duplicate('a1');
  assert.equal(calls[0].method, 'POST');
  assert.equal(calls[0].url, 'https://api.test/automations/a1/duplicate');
  assert.equal(res.data?.status, 'disabled');
});

test('automations.update sends on_waiting; a 409 waiting_enrollments carries waiting/oldest', async () => {
  const conflict = stub(409, {
    statusCode: 409, name: 'waiting_enrollments', message: '3 contacts have been waiting…', waiting: 3, oldest: '2026-11-01T00:00:00.000Z',
  });
  const first = await conflict.mb.automations.update('a1', { status: 'enabled' });
  assert.equal(conflict.calls.length, 1, 'a 409 is never retried');
  assert.equal(first.error?.name, 'waiting_enrollments');
  assert.equal(first.error?.waiting, 3);
  assert.equal(first.error?.oldest, '2026-11-01T00:00:00.000Z');

  const ok = stub(200, { object: 'automation', id: 'a1', status: 'enabled' });
  await ok.mb.automations.update('a1', { status: 'enabled', on_waiting: 'skip_waiting' });
  assert.deepEqual(ok.calls[0].body, { status: 'enabled', on_waiting: 'skip_waiting' });
});

test('list rows type the new fields: automations runs, api-keys total_uses / created_by', async () => {
  const a = stub(200, { object: 'list', has_more: false, data: [{ object: 'automation', id: 'a1', runs: 7 }] });
  const autos = await a.mb.automations.list();
  const row: Automation | undefined = autos.data?.data[0];
  assert.equal(row?.runs, 7);

  const k = stub(200, { object: 'list', has_more: false, data: [{ id: '1', name: 'ci', total_uses: 12, created_by: 'me@x.com' }] });
  const keys = await k.mb.apiKeys.list();
  const key: ApiKey | undefined = keys.data?.data[0];
  assert.equal(key?.total_uses, 12);
  assert.equal(key?.created_by, 'me@x.com');
});

test('segments.move POSTs the move request', async () => {
  const body = { source_id: 's1', destination_id: 's2', source_name: 'A', destination_name: 'B', count: 4, preview: true, moved: 0 };
  const { mb, calls } = stub(200, body);
  const res = await mb.segments.move('s1', { destination_id: 's2', all: true, preview: true });
  assert.equal(calls[0].method, 'POST');
  assert.equal(calls[0].url, 'https://api.test/segments/s1/move');
  assert.deepEqual(calls[0].body, { destination_id: 's2', all: true, preview: true });
  assert.deepEqual(res.data, body);
});

test('contacts.previewImport POSTs the storage_key to the audience preview route', async () => {
  const { mb, calls } = stub(200, { object: 'contact_import_preview', file_name: 'a.csv', valid_rows: 2, sample: [{ email: 'a@x.com' }], warnings: [] });
  const res = await mb.contacts.previewImport({ audienceId: 'aud 1', storage_key: 'imports/u/k.csv' });
  assert.equal(calls[0].method, 'POST');
  assert.equal(calls[0].url, 'https://api.test/audiences/aud%201/contacts/import/preview');
  assert.deepEqual(calls[0].body, { storage_key: 'imports/u/k.csv' });
  assert.equal(res.data?.object, 'contact_import_preview');
});

test('emails.receiving.update PATCHes { read }', async () => {
  const { mb, calls } = stub(200, { object: 'received_email', id: 'r1', read: false, read_at: null });
  const res = await mb.emails.receiving.update('r1', { read: false });
  assert.equal(calls[0].method, 'PATCH');
  assert.equal(calls[0].url, 'https://api.test/emails/receiving/r1');
  assert.deepEqual(calls[0].body, { read: false });
  assert.equal(res.data?.read, false);
  assert.equal(res.data?.read_at, null);
});

test('account.get GETs /user', async () => {
  const { mb, calls } = stub(200, { id: 7, email: 'me@x.com', plan: 'Free', stored_plan: 'Pro', plan_expires_at: null,
    account_status: 'active', timezone_name: 'UTC', timezone_offset: 0, created_at: '2026-01-01T00:00:00Z' });
  const res = await mb.account.get();
  assert.equal(calls[0].method, 'GET');
  assert.equal(calls[0].url, 'https://api.test/user');
  assert.equal(res.data?.stored_plan, 'Pro');
});

test('emails.list forwards engagement, campaign_scope and the created_* window', async () => {
  const { mb, calls } = stub(200, { object: 'list', has_more: false, data: [] });
  await mb.emails.list({ engagement: 'clicked', campaign_scope: 'direct', created_after: '2026-01-01T00:00:00Z', created_before: '2026-02-01T00:00:00Z', limit: 10 });
  const url = new URL(calls[0].url);
  assert.equal(url.pathname, '/emails');
  assert.equal(url.searchParams.get('engagement'), 'clicked');
  assert.equal(url.searchParams.get('campaign_scope'), 'direct');
  assert.equal(url.searchParams.get('created_after'), '2026-01-01T00:00:00Z');
  assert.equal(url.searchParams.get('created_before'), '2026-02-01T00:00:00Z');
  assert.equal(url.searchParams.get('limit'), '10');
});

test('results carry response headers (lower-cased) and parseRateLimit reads them', async () => {
  const { mb } = stub(200, { object: 'list', has_more: false, data: [] }, {
    'RateLimit-Limit': '10', 'RateLimit-Remaining': '9', 'RateLimit-Reset': '1',
  });
  const res = await mb.domains.list();
  assert.equal(res.headers?.['ratelimit-remaining'], '9');
  assert.deepEqual(parseRateLimit(res.headers), { limit: 10, remaining: 9, reset: 1, retryAfter: null });

  const text = stub(200, undefined, { 'RateLimit-Remaining': '3' });
  const csv = await text.mb.domains.recordsCsv('d1');
  assert.equal(csv.headers?.['ratelimit-remaining'], '3');
});

test('an error result keeps its headers (429 Retry-After); a network error has headers: null', async () => {
  const limited = stub(429, { statusCode: 429, name: 'rate_limit_exceeded', message: 'Too many requests' }, {
    'Retry-After': '2', 'RateLimit-Limit': '10', 'RateLimit-Remaining': '0', 'RateLimit-Reset': '2',
  });
  const res = await limited.mb.emails.get('e1');
  assert.equal(res.error?.name, 'rate_limit_exceeded');
  assert.equal(parseRateLimit(res.headers).retryAfter, 2);
  assert.equal(parseRateLimit(res.headers).remaining, 0);

  const down = new SendDart('mb_test', { baseUrl: 'https://api.test', fetch: (async () => { throw new Error('ECONNRESET'); }) as unknown as typeof fetch });
  const net = await down.emails.get('e1');
  assert.equal(net.error?.name, 'network_error');
  assert.equal(net.headers, null);
  assert.deepEqual(parseRateLimit(net.headers), { limit: null, remaining: null, reset: null, retryAfter: null });
});

test('autoPaginate walks every page lazily with after=<last id>', async () => {
  const pages: Record<string, unknown> = {
    '': { object: 'list', has_more: true, data: [{ id: 'c1' }, { id: 'c2' }] },
    c2: { object: 'list', has_more: true, data: [{ id: 'c3' }] },
    c3: { object: 'list', has_more: false, data: [{ id: 'c4' }] },
  };
  const urls: string[] = [];
  const fn = (async (url: string) => {
    urls.push(url);
    const after = new URL(url).searchParams.get('after') ?? '';
    return new Response(JSON.stringify(pages[after]), { status: 200 });
  }) as unknown as typeof fetch;
  const mb = new SendDart('mb_test', { baseUrl: 'https://api.test', fetch: fn });
  const ids: string[] = [];
  for await (const c of autoPaginate((page) => mb.contacts.list({ domain: 'acme.com', ...page }))) ids.push(c.id);
  assert.deepEqual(ids, ['c1', 'c2', 'c3', 'c4']);
  assert.equal(urls.length, 3);
  assert.equal(new URL(urls[0]).searchParams.get('limit'), '100');
  assert.equal(new URL(urls[0]).searchParams.get('domain'), 'acme.com');
  assert.equal(new URL(urls[2]).searchParams.get('after'), 'c3');

  // Breaking early fetches no further pages.
  urls.length = 0;
  for await (const c of autoPaginate((page) => mb.contacts.list({ domain: 'acme.com', ...page }), { limit: 2 })) {
    assert.equal(c.id, 'c1');
    break;
  }
  assert.equal(urls.length, 1);
});

test('autoPaginate throws SendDartPaginationError on a failed page and refuses `before`', async () => {
  const { mb } = stub(403, { statusCode: 403, name: 'restricted_api_key', message: 'no' });
  await assert.rejects(async () => {
    for await (const _ of autoPaginate((page) => mb.domains.list(page))) { /* none */ }
  }, (e: unknown) => e instanceof SendDartPaginationError && e.error.name === 'restricted_api_key');
  await assert.rejects(async () => {
    for await (const _ of autoPaginate((page) => mb.domains.list(page), { before: 'd1' })) { /* none */ }
  }, RangeError);
});

test('the four DNS auto-setup methods are marked @deprecated and still call through (410)', async () => {
  const src = readFileSync(new URL('../src/index.ts', import.meta.url), 'utf8');
  for (const name of ['detectDns', 'applyCloudflareDns', 'applyGoDaddyDns', 'applyNamecheapDns']) {
    const at = src.indexOf(`  ${name}(`);
    assert.ok(at > 0, name);
    const doc = src.slice(src.lastIndexOf('/**', at), at);
    assert.match(doc, /@deprecated[\s\S]*410 dns_setup_disabled/, `${name} carries @deprecated`);
  }
  const { mb, calls } = stub(410, { statusCode: 410, name: 'dns_setup_disabled', message: 'Automatic DNS setup is no longer available.' });
  const res = await mb.domains.detectDns('d1');
  assert.equal(calls[0].url, 'https://api.test/domains/d1/dns/detect');
  assert.equal(res.error?.name, 'dns_setup_disabled');
});
