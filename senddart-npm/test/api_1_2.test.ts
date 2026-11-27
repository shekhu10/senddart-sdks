// 1.2.0: per-route timeout floors, the narrowed 429 retry rule and the
// Retry-After cap, manual campaign batches (`recipient_limit`), idempotent
// campaign and follow-up creation, refused path ids, `email_id` cursors in
// autoPaginate and `mode` on campaign follow-ups.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { HttpClient, timeoutMsFor } from '../src/client';
import {
  SendDart,
  autoPaginate,
  parseRateLimit,
  SendDartPaginationError,
  type Campaign,
  type CampaignSendResult,
  type Poll,
  type WebhookEventPayload,
  type InboxImportResult,
  type InboxSendResult,
  type Inbox,
  type BatchItemError,
  type BatchSendResponse,
  type ReceivedEmailForwardResult,
  type ImportContactsResponse,
  type SendEventResponse,
} from '../src/index';

interface Captured { url: string; method: string; headers: Record<string, string>; body: any }

/** Answers each call with the next response in `answers` (the last one repeats). */
function sequence(answers: Array<() => Response>) {
  const calls: Captured[] = [];
  const fn = (async (url: string, init: any) => {
    calls.push({ url, method: init.method, headers: init.headers, body: init.body ? JSON.parse(init.body) : undefined });
    return answers[Math.min(calls.length, answers.length) - 1]();
  }) as unknown as typeof fetch;
  return { fn, calls, mb: new SendDart('mb_test', { baseUrl: 'https://api.test', fetch: fn }) };
}

const json = (status: number, body: unknown, headers: Record<string, string> = {}) =>
  () => new Response(JSON.stringify(body), { status, headers });
const ok = json(200, { id: 'ok' });

// ---- SD1: per-route timeout floors ----

test('long-running routes wait max(timeoutMs, floor); everything else keeps timeoutMs', () => {
  const floors: Array<[string, number]> = [
    ['/emails/batch', 120_000],
    ['/contacts/batch', 120_000],
    ['/audiences/aud_1/contacts/batch', 120_000],
    ['/audiences/aud_1/contacts/import', 300_000],
    ['/audiences/aud_1/contacts/import/preview', 300_000],
    ['/audiences/aud_1/contacts/import-sheet', 120_000],
    ['/automations/auto_1/ai', 120_000],
    ['/segments/seg_1/move', 300_000],
  ];
  for (const [path, floor] of floors) {
    assert.equal(timeoutMsFor('POST', path, 30_000), floor, path);
    // The query string is not part of the route.
    assert.equal(timeoutMsFor('POST', `${path}?on_conflict=skip`, 30_000), floor, `${path}?…`);
    // A configured timeout above the floor is kept; 0 (disabled) stays disabled.
    assert.equal(timeoutMsFor('POST', path, 600_000), 600_000, `${path} above the floor`);
    assert.equal(timeoutMsFor('POST', path, 0), 0, `${path} disabled`);
    // The floor belongs to the POST, not to a read that shares the path.
    assert.equal(timeoutMsFor('GET', path, 30_000), 30_000, `GET ${path}`);
  }
  for (const path of ['/emails', '/domains', '/campaigns/c_1/send', '/audiences/aud_1/contacts',
    '/audiences/aud_1/contacts/import/upload', '/segments/seg_1', '/automations/auto_1', '/emails/batch/extra']) {
    assert.equal(timeoutMsFor('POST', path, 30_000), 30_000, path);
    assert.equal(timeoutMsFor('POST', path, 5_000), 5_000, path);
  }
});

test('a floored route outlives a short timeoutMs; an ordinary route is cut off by it', async () => {
  // Answers after 60ms unless the request's own signal aborts first.
  const slow = (async (_url: string, init: any) => new Promise<Response>((resolve, reject) => {
    const timer = setTimeout(() => resolve(Response.json({ id: 'done' })), 60);
    init.signal?.addEventListener('abort', () => { clearTimeout(timer); reject(init.signal.reason); });
  })) as unknown as typeof fetch;
  const mb = new SendDart('mb_test', { baseUrl: 'https://api.test', fetch: slow, timeoutMs: 15 });

  const cut = await mb.domains.list();
  assert.equal(cut.error?.name, 'network_error', 'an ordinary route still times out at timeoutMs');

  const email = { from: 'a@x.com', to: 'b@y.com', subject: 's', text: 't' };
  const long: Array<[string, Promise<{ error: unknown }>]> = [
    ['batch.send', mb.batch.send([email])],
    ['emails.batch', mb.emails.batch([email])],
    ['contacts.batch (flat)', mb.contacts.batch({ domain: 'acme.com', contacts: [{ email: 'a@x.com' }] })],
    ['contacts.batch (audience)', mb.contacts.batch({ audienceId: 'aud_1', contacts: [{ email: 'a@x.com' }] })],
    ['contacts.import', mb.contacts.import({ audienceId: 'aud_1', csv: 'email\na@x.com' })],
    ['contacts.previewImport', mb.contacts.previewImport({ audienceId: 'aud_1', storage_key: 'k' })],
    ['audiences.importSheet', mb.audiences.importSheet('aud_1', { url: 'https://docs.google.com/spreadsheets/d/x' })],
    ['automations.createWithAi', mb.automations.createWithAi('auto_1', { prompt: 'welcome series' })],
    ['segments.move', mb.segments.move('seg_1', { destination_id: 'seg_2', all: true })],
  ];
  for (const [name, pending] of long) assert.equal((await pending).error, null, name);
});

// ---- SD4: which 429s are retried, and the Retry-After cap ----

test('a permanent quota 429 is returned at once, never retried', async () => {
  for (const name of ['daily_quota_exceeded', 'monthly_quota_exceeded', 'contact_limit_reached',
    'automation_quota_exceeded', 'ai_credits_exceeded', 'max_active_keys']) {
    const { mb, calls } = sequence([json(429, { statusCode: 429, name, message: 'over the limit' }, { 'Retry-After': '0' }), ok]);
    const res = await mb.emails.get('em_1');
    assert.equal(calls.length, 1, `${name} must not be retried`);
    assert.equal(res.error?.name, name);
    assert.equal(res.error?.statusCode, 429);
  }
});

test('a 429 with no recognisable name is not retried', async () => {
  for (const first of [
    json(429, { statusCode: 429, message: 'no name' }, { 'Retry-After': '0' }),
    json(429, { statusCode: 429, name: 'some_new_limit', message: 'unknown' }, { 'Retry-After': '0' }),
    () => new Response('Too Many Requests', { status: 429, headers: { 'Retry-After': '0' } }),
    () => new Response('', { status: 429, headers: { 'Retry-After': '0' } }),
  ]) {
    const { mb, calls } = sequence([first, ok]);
    const res = await mb.emails.get('em_1');
    assert.equal(calls.length, 1);
    assert.equal(res.error?.statusCode, 429);
  }
});

test('rate_limit_exceeded is retried; reputation_limit_exceeded only when marked retryable', async () => {
  const limited = sequence([json(429, { statusCode: 429, name: 'rate_limit_exceeded', message: 'slow down' }, { 'Retry-After': '0' }), ok]);
  assert.equal((await limited.mb.emails.send({ from: 'a@x.com', to: 'b@y.com', subject: 's', text: 't' })).error, null);
  assert.equal(limited.calls.length, 2);

  const warming = (reputation: unknown) => json(429,
    { statusCode: 429, name: 'reputation_limit_exceeded', message: 'Warm-up capacity reached.', reputation }, { 'Retry-After': '0' });
  const retryable = sequence([warming({ retryable: true, scope: 'domain' }), ok]);
  assert.equal((await retryable.mb.emails.send({ from: 'a@x.com', to: 'b@y.com', subject: 's', text: 't' })).error, null);
  assert.equal(retryable.calls.length, 2);

  for (const reputation of [{ retryable: false, scope: 'tenant' }, { scope: 'domain' }, undefined, null, 'true']) {
    const blocked = sequence([warming(reputation), ok]);
    const res = await blocked.mb.emails.send({ from: 'a@x.com', to: 'b@y.com', subject: 's', text: 't' });
    assert.equal(blocked.calls.length, 1, JSON.stringify(reputation));
    assert.equal(res.error?.name, 'reputation_limit_exceeded');
  }
});

test('a Retry-After beyond the 30s cap is not slept on: the error comes back with retry_after', async () => {
  // Each of these would hang the test for its full wait if the client slept.
  const limited = sequence([json(429, { statusCode: 429, name: 'rate_limit_exceeded', message: 'slow down' }, { 'Retry-After': '31' }), ok]);
  const res = await limited.mb.emails.get('em_1');
  assert.equal(limited.calls.length, 1);
  assert.equal(res.error?.name, 'rate_limit_exceeded');
  assert.equal(res.error?.retry_after, 31);
  assert.equal(parseRateLimit(res.headers).retryAfter, 31);

  const date = new Date(Date.now() + 3_600_000).toUTCString();
  const gated = sequence([json(429, { statusCode: 429, name: 'reputation_limit_exceeded', message: 'wait', reputation: { retryable: true } }, { 'Retry-After': date }), ok]);
  const hour = await gated.mb.emails.send({ from: 'a@x.com', to: 'b@y.com', subject: 's', text: 't' });
  assert.equal(gated.calls.length, 1);
  assert.ok((hour.error?.retry_after ?? 0) > 3_500 && (hour.error?.retry_after ?? 0) <= 3_600, `got ${hour.error?.retry_after}`);

  const down = sequence([() => new Response('proxy unavailable', { status: 503, headers: { 'Retry-After': '120' } }), ok]);
  const read = await down.mb.domains.list();
  assert.equal(down.calls.length, 1);
  assert.equal(read.error?.statusCode, 503);
  assert.equal(read.error?.retry_after, 120);
});

test('a Retry-After of exactly 30s is still waited out and retried', async (t) => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  const { mb, calls } = sequence([json(429, { statusCode: 429, name: 'rate_limit_exceeded', message: 'slow down' }, { 'Retry-After': '30' }), ok]);
  const pending = mb.emails.get('em_1');
  // Let the first answer land and the client reach its sleep, then run the clock.
  while (calls.length < 2) {
    await new Promise((resolve) => setImmediate(resolve));
    t.mock.timers.tick(30_000);
  }
  assert.equal((await pending).error, null);
  assert.equal(calls.length, 2);
});

test('retry_after is reported on any error that carried Retry-After, and absent otherwise', async () => {
  const client = new HttpClient('mb_test', { maxRetries: 0, fetch: async () => new Response(
    JSON.stringify({ statusCode: 429, name: 'rate_limit_exceeded', message: 'slow down' }), { status: 429, headers: { 'Retry-After': '2' } }) });
  assert.equal((await client.request('GET', '/domains')).error?.retry_after, 2);
  assert.equal((await client.requestText('GET', '/domains/d1/records.csv')).error?.retry_after, 2);
  assert.equal((await client.requestRaw('GET', '/emails/receiving/r1/raw')).error?.retry_after, 2);

  const plain = new HttpClient('mb_test', { fetch: async () => Response.json({ statusCode: 422, name: 'validation_error', message: 'bad' }, { status: 422 }) });
  const error = (await plain.request('GET', '/domains')).error;
  assert.deepEqual(error, { statusCode: 422, name: 'validation_error', message: 'bad' });
});

// ---- SD5: manual campaign batches ----

test('campaigns.send forwards recipient_limit and types the wider answer', async () => {
  const batch = sequence([json(200, { id: 'c1', batch_id: 'cb_1', selected_count: 500 })]);
  const res = await batch.mb.campaigns.send('c1', { recipient_limit: 500, scheduled_at: 'in 1 hour', schedule_timezone: 'Asia/Kolkata' });
  assert.equal(batch.calls[0].method, 'POST');
  assert.equal(batch.calls[0].url, 'https://api.test/campaigns/c1/send');
  assert.deepEqual(batch.calls[0].body, { recipient_limit: 500, scheduled_at: 'in 1 hour', schedule_timezone: 'Asia/Kolkata' });
  const sent: CampaignSendResult | null = res.data;
  const batchId: string | undefined = sent?.batch_id;
  const selected: number | undefined = sent?.selected_count;
  assert.deepEqual([sent?.id, batchId, selected], ['c1', 'cb_1', 500]);

  const whole = sequence([json(200, { id: 'c1', status: 'scheduled', scheduled_at: '2026-12-01T09:00:00.000Z', recipients: 1200 })]);
  const all = await whole.mb.campaigns.send('c1');
  assert.deepEqual(whole.calls[0].body, {}, 'no options still posts an empty body');
  const status: string | undefined = all.data?.status;
  const at: string | null | undefined = all.data?.scheduled_at;
  const recipients: number | undefined = all.data?.recipients;
  assert.deepEqual([status, at, recipients], ['scheduled', '2026-12-01T09:00:00.000Z', 1200]);

  // The old answer, `{ id }` alone, still satisfies the type.
  const old = sequence([json(200, { id: 'c1' })]);
  assert.deepEqual((await old.mb.campaigns.send('c1', { scheduled_at: 'in 1 min' })).data, { id: 'c1' });
});

test('campaigns.create and campaigns.createFollowup forward an optional Idempotency-Key', async () => {
  const campaign = { domain: 'acme.com', from: 'Acme <hi@acme.com>', subject: 'Launch', html: '<p>hi</p>', send: true };
  const created = sequence([json(200, { id: 'c1', status: 'queued', scheduled_at: null, recipients: 40 })]);
  await created.mb.campaigns.create(campaign, { idempotencyKey: 'launch-2026-12' });
  assert.equal(created.calls[0].url, 'https://api.test/campaigns');
  assert.equal(created.calls[0].headers['Idempotency-Key'], 'launch-2026-12');
  assert.deepEqual(created.calls[0].body, campaign);

  const followup = { condition: 'opened' as const, delay_days: 2, delay_hours: 0, html: '<p>again</p>' };
  const added = sequence([json(201, { object: 'campaign_followup', id: 'f1', recipients: 12 })]);
  const res = await added.mb.campaigns.createFollowup('c1', followup, { idempotencyKey: 'c1-followup-1' });
  assert.equal(added.calls[0].url, 'https://api.test/campaigns/c1/followups');
  assert.equal(added.calls[0].headers['Idempotency-Key'], 'c1-followup-1');
  assert.deepEqual(added.calls[0].body, followup);
  assert.equal(res.data?.recipients, 12);

  // The key is never invented: calls without options send no header, as before.
  const plain = sequence([json(200, { id: 'c2' })]);
  await plain.mb.campaigns.create(campaign);
  await plain.mb.campaigns.createFollowup('c2', followup);
  assert.equal(plain.calls[0].headers['Idempotency-Key'], undefined);
  assert.equal(plain.calls[1].headers['Idempotency-Key'], undefined);
});

test('campaigns.send, campaigns.continueSending and events.send forward an optional Idempotency-Key', async () => {
  const sent = sequence([json(200, { id: 'c1', status: 'queued', scheduled_at: null, recipients: 40 })]);
  await sent.mb.campaigns.send('c1', { recipient_limit: 500 }, { idempotencyKey: 'c1-batch-3' });
  await sent.mb.campaigns.send('c1', undefined, { idempotencyKey: 'c1-send' });
  await sent.mb.campaigns.continueSending('c1', { idempotencyKey: 'c1-continue-1' });
  await sent.mb.events.send({ event: 'signup.completed', domain: 'acme.com', email: 'a@acme.com' }, { idempotencyKey: 'evt-1' });
  assert.deepEqual(sent.calls.map((c) => [c.method, c.url, c.headers['Idempotency-Key'], c.body]), [
    ['POST', 'https://api.test/campaigns/c1/send', 'c1-batch-3', { recipient_limit: 500 }],
    ['POST', 'https://api.test/campaigns/c1/send', 'c1-send', {}],
    ['POST', 'https://api.test/campaigns/c1/continue', 'c1-continue-1', undefined],
    ['POST', 'https://api.test/events/send', 'evt-1', { event: 'signup.completed', domain: 'acme.com', email: 'a@acme.com' }],
  ]);

  // The key is never invented: calls without options send no header, as before.
  const plain = sequence([json(200, { id: 'c2' })]);
  await plain.mb.campaigns.send('c2');
  await plain.mb.campaigns.continueSending('c2');
  await plain.mb.events.send({ event: 'signup.completed', domain: 'acme.com', email: 'a@acme.com' });
  assert.deepEqual(plain.calls.map((c) => c.headers['Idempotency-Key']), [undefined, undefined, undefined]);
});

test('a keyed campaign send, continue or event send is retried after a 503; an unkeyed one is not', async () => {
  const outage = () => new Response('proxy unavailable', { status: 503, headers: { 'Retry-After': '0' } });
  const calls = async (run: (mb: SendDart) => Promise<unknown>) => {
    const s = sequence([outage, json(200, { id: 'c1' })]);
    await run(s.mb);
    return s.calls.length;
  };
  const event = { event: 'signup.completed', domain: 'acme.com', email: 'a@acme.com' };
  assert.equal(await calls((mb) => mb.campaigns.send('c1', {}, { idempotencyKey: 'k1' })), 2);
  assert.equal(await calls((mb) => mb.campaigns.continueSending('c1', { idempotencyKey: 'k1' })), 2);
  assert.equal(await calls((mb) => mb.events.send(event, { idempotencyKey: 'k1' })), 2);
  assert.equal(await calls((mb) => mb.campaigns.send('c1')), 1);
  assert.equal(await calls((mb) => mb.campaigns.continueSending('c1')), 1);
  assert.equal(await calls((mb) => mb.events.send(event)), 1);
  // Recording an event definition is not keyed on the server, so a key there buys no retry.
  assert.equal(await calls((mb) => mb.events.create({ name: 'signup.completed' }, { idempotencyKey: 'k1' })), 1);
});

// ---- SD12: ids that cannot be a path segment ----

test('an empty id, "." and ".." are refused before any request', async () => {
  for (const bad of ['', '.', '..']) {
    const { mb, calls } = sequence([ok]);
    const attempts: Array<[string, Promise<{ data: unknown; error: { statusCode: number; name: string; message: string } | null; headers?: unknown }>]> = [
      ['domains.get', mb.domains.get(bad)],
      ['domains.remove', mb.domains.remove(bad)],
      ['domains.recordsCsv (text)', mb.domains.recordsCsv(bad)],
      ['emails.receiving.getRaw (binary)', mb.emails.receiving.getRaw(bad)],
      ['emails.receiving.getAttachment', mb.emails.receiving.getAttachment('rcv_1', bad)],
      ['contacts.get', mb.contacts.get({ id: bad })],
      ['contacts.remove (audience)', mb.contacts.remove({ audienceId: 'aud_1', id: bad })],
      ['contacts.update', mb.contacts.update({ id: bad, first_name: 'Ada' })],
      ['contacts.addToSegment', mb.contacts.addToSegment('con_1', bad)],
      ['contacts.removeFromSegment', mb.contacts.removeFromSegment(bad, 'seg_1')],
      ['contacts.updateTopics', mb.contacts.updateTopics(bad, { topics: [] })],
      ['audiences.importSheet', mb.audiences.importSheet(bad, { url: 'https://docs.google.com/spreadsheets/d/x' })],
      ['polls.get', mb.polls.get(bad)],
      ['campaigns.removeFollowup', mb.campaigns.removeFollowup('c1', bad)],
      ['apiKeys.remove', mb.apiKeys.remove(bad)],
      ['inboxes.remove', mb.inboxes.remove(bad)],
      ['inboxes.labels.remove', mb.inboxes.labels.remove('inb_1', bad)],
      ['suppressions.remove', mb.suppressions.remove(bad)],
    ];
    for (const [name, pending] of attempts) {
      const res = await pending;
      assert.equal(res.data, null, `${name}(${JSON.stringify(bad)})`);
      assert.equal(res.error?.name, 'validation_error', `${name}(${JSON.stringify(bad)})`);
      assert.equal(res.error?.statusCode, 0, 'refused locally, so no HTTP status');
      assert.equal(res.headers, null);
    }
    assert.equal(calls.length, 0, `nothing may be sent for ${JSON.stringify(bad)}`);
  }
});

test('ids that only contain dots or slashes are still sent, encoded', async () => {
  const { mb, calls } = sequence([ok]);
  await mb.domains.get('...');
  await mb.domains.get('a.b');
  await mb.domains.get('../api-keys');
  await mb.contacts.get({ id: 'ada@example.com' });
  await mb.polls.get('.hidden');
  assert.deepEqual(calls.map((c) => c.url), [
    'https://api.test/domains/...',
    'https://api.test/domains/a.b',
    'https://api.test/domains/..%2Fapi-keys',
    'https://api.test/contacts/ada%40example.com',
    'https://api.test/polls/.hidden',
  ]);
});

// ---- SD16: cursors in autoPaginate ----

test('autoPaginate walks polls, whose rows are keyed by email_id', async () => {
  const poll = (email_id: string): Poll => ({ object: 'poll', email_id, subject: null, responses: 1, distinct_answers: 1, last_response_at: null });
  const pages: Record<string, unknown> = {
    '': { object: 'list', has_more: true, data: [poll('em_1'), poll('em_2')] },
    em_2: { object: 'list', has_more: false, data: [poll('em_3')] },
  };
  const urls: string[] = [];
  const fn = (async (url: string) => {
    urls.push(url);
    return Response.json(pages[new URL(url).searchParams.get('after') ?? '']);
  }) as unknown as typeof fetch;
  const mb = new SendDart('mb_test', { baseUrl: 'https://api.test', fetch: fn });
  const seen: string[] = [];
  for await (const row of autoPaginate((page) => mb.polls.list(page))) seen.push(row.email_id);
  assert.deepEqual(seen, ['em_1', 'em_2', 'em_3']);
  assert.equal(urls.length, 2);
  assert.equal(new URL(urls[1]).searchParams.get('after'), 'em_2');
});

test('autoPaginate throws when has_more is true but no cursor can be derived', async () => {
  for (const data of [[{ name: 'first' }, { name: 'no id here' }], [], [{ id: '', email_id: '' }], [{ id: true }]]) {
    const { mb } = sequence([json(200, { object: 'list', has_more: true, data })]);
    const seen: unknown[] = [];
    await assert.rejects(async () => {
      for await (const row of autoPaginate((page) => mb.domains.list(page))) seen.push(row);
    }, (e: unknown) => e instanceof SendDartPaginationError && e.error.name === 'pagination_error' && e.error.statusCode === 0);
    assert.equal(seen.length, data.length, 'the rows of the page that did arrive are still yielded first');
  }
  // has_more false needs no cursor at all.
  const { mb } = sequence([json(200, { object: 'list', has_more: false, data: [{ name: 'only' }] })]);
  const rows: unknown[] = [];
  for await (const row of autoPaginate((page) => mb.domains.list(page))) rows.push(row);
  assert.equal(rows.length, 1);
});

// ---- SD6: inline (legacy) follow-ups ----

test('campaign.followups rows expose mode, and the follow-up methods say legacy ones are not addressable', async () => {
  const { mb } = sequence([json(200, {
    object: 'campaign', id: 'c1', followups: [
      { id: 'f1', condition: 'not_opened', delay: '2 days', subject: null, status: 'pending', run_at: null, sent_count: 0, mode: 'legacy' },
      { id: 'f2', condition: 'opened', delay: '1 day', subject: null, status: 'scheduled', run_at: null, sent_count: 0, mode: 'manual' },
    ],
  })]);
  const campaign: Campaign | null = (await mb.campaigns.get('c1')).data;
  const mode: 'legacy' | 'manual' | 'auto' | (string & {}) | undefined = campaign?.followups?.[0].mode;
  assert.equal(mode, 'legacy');
  assert.equal(campaign?.followups?.[1].mode, 'manual');

  const src = readFileSync(new URL('../src/index.ts', import.meta.url), 'utf8');
  for (const name of ['createFollowup', 'getFollowup', 'updateFollowup', 'removeFollowup']) {
    const at = src.indexOf(`  ${name}(`);
    assert.ok(at > 0, name);
    const doc = src.slice(src.lastIndexOf('/**', at), at);
    assert.match(doc, /legacy[\s\S]*404/, `${name} says inline follow-ups answer 404`);
  }
});

// ---- Webhook test / replay failures are API errors; event payload envelope ----

test('a failed webhook test is the error webhook_delivery_failed, with the delivery fields kept', async () => {
  const failed = {
    statusCode: 422, name: 'webhook_delivery_failed', message: 'Your endpoint answered HTTP 500. The test event was not delivered.',
    object: 'webhook_test', id: '7', ok: false, status: 500, error: 'HTTP 500', delivered: false,
  };
  const { mb, calls } = sequence([json(422, failed), ok]);
  const res = await mb.webhooks.test('7');
  assert.equal(calls.length, 1, 'a 422 is never retried');
  assert.equal(calls[0].url, 'https://api.test/webhooks/7/test');
  assert.equal(res.data, null);
  assert.deepEqual(res.error, failed, 'name preserved, and every delivery field — `error` included — kept');

  const disabled = sequence([json(422, { statusCode: 422, name: 'validation_error', message: 'This endpoint is disabled. Enable it, then send a test.' })]);
  const off = await disabled.mb.webhooks.test('7');
  assert.equal(off.error?.name, 'validation_error');
  assert.equal(off.error?.statusCode, 422);

  const delivered = sequence([json(200, { object: 'webhook_test', id: '7', ok: true, status: 200, delivered: true })]);
  const good = await delivered.mb.webhooks.test('7');
  assert.equal(good.error, null);
  assert.equal(good.data?.delivered, true);
  assert.equal(good.data?.ok, true);
});

test('a failed webhook replay is the error webhook_delivery_failed, carrying the attempt and the event', async () => {
  const attempt = { object: 'webhook_event_attempt', id: '91', event_id: 'msg_1', attempt: 4, status: 'failed', response_status: 503, error: null, created_at: '2026-11-27T10:00:00.000Z' };
  const event = { object: 'webhook_event', id: 'msg_1', webhook_id: '7', type: 'email.bounced', status: 'failed', attempts: 4,
    response_status: 503, error: null, created_at: '2026-11-27T09:00:00.000Z', last_attempt_at: '2026-11-27T10:00:00.000Z',
    payload: { type: 'email.bounced', created_at: '2026-11-27T09:00:00.000Z', data: { email_id: 'em_1' } } };
  const body = { statusCode: 422, name: 'webhook_delivery_failed', message: 'Your endpoint answered HTTP 503. The replay was not delivered.',
    object: 'webhook_event_replay', id: 'msg_1', delivered: false, attempt, event };
  const { mb, calls } = sequence([json(422, body), ok]);
  const res = await mb.webhooks.replayEvent('7', 'msg_1');
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, 'https://api.test/webhooks/7/events/msg_1/replay');
  assert.equal(res.error?.name, 'webhook_delivery_failed');
  assert.equal(res.error?.delivered, false);
  assert.deepEqual(res.error?.attempt, attempt);
  assert.deepEqual(res.error?.event, event);

  const fine = sequence([json(200, { object: 'webhook_event_replay', id: 'msg_1', delivered: true, attempt: { ...attempt, status: 'succeeded' }, event })]);
  assert.equal((await fine.mb.webhooks.replayEvent('7', 'msg_1')).data?.delivered, true);
});

test('webhooks.getEvent types payload as the posted envelope { type, created_at, data }', async () => {
  const posted = { type: 'email.delivered', created_at: '2026-11-27T09:00:00.000Z', data: { email_id: 'em_1', to: ['a@x.com'] } };
  const { mb } = sequence([json(200, { object: 'webhook_event', id: 'msg_1', webhook_id: '7', type: 'email.delivered', status: 'delivered',
    attempts: 1, response_status: 200, error: null, created_at: posted.created_at, last_attempt_at: posted.created_at, payload: posted })]);
  const payload: WebhookEventPayload | null | undefined = (await mb.webhooks.getEvent('7', 'msg_1')).data?.payload;
  const type: string | undefined = payload?.type;
  const data: Record<string, unknown> | undefined = payload?.data;
  assert.deepEqual([type, payload?.created_at, data], [posted.type, posted.created_at, posted.data]);
});

test('an `error` string with no `name` is still lifted into the name, not duplicated', async () => {
  const { mb } = sequence([json(403, { error: 'csrf_failed' })]);
  const res = await mb.domains.list();
  assert.deepEqual(res.error, { statusCode: 403, name: 'csrf_failed', message: 'Request failed with status 403' });
});

test('templates.list forwards search and status', async () => {
  const { mb, calls } = sequence([json(200, { object: 'list', has_more: false, data: [] })]);
  await mb.templates.list({ search: 'welcome & co', status: 'published', folder_id: 'root', limit: 5 });
  const url = new URL(calls[0].url);
  assert.equal(url.pathname, '/templates');
  assert.deepEqual(Object.fromEntries(url.searchParams), { limit: '5', folder_id: 'root', search: 'welcome & co', status: 'published' });
  await mb.templates.list();
  assert.equal(calls[1].url, 'https://api.test/templates');
});

// ---- inbox import, inbox send extras, batch item errors ----

test('inboxes.import posts to /inboxes/:id/import and types { imported, more }', async () => {
  const { mb, calls } = sequence([json(200, { object: 'inbox_import', inbox_id: '12', imported: 250, more: true })]);
  const res = await mb.inboxes.import('12');
  assert.equal(calls[0].method, 'POST');
  assert.equal(calls[0].url, 'https://api.test/inboxes/12/import');
  assert.equal(calls[0].body, undefined);
  const data: InboxImportResult | null = res.data;
  assert.deepEqual([data?.imported, data?.more], [250, true]);
  // Refused ids never reach the network here either.
  const bad = await mb.inboxes.import('..');
  assert.equal(bad.error?.name, 'validation_error');
  assert.equal(calls.length, 1);
});

test('inbox sends, received forward and inboxes expose the new fields', async () => {
  const sent = { object: 'email', id: 'em_1', inbox_id: '12', thread_id: 'thr_1', suppressed: ['gone@x.com'], skipped_attachments: ['big.zip'] };
  const { mb } = sequence([json(200, sent)]);
  const reply: InboxSendResult | null = (await mb.inboxes.threads.forward('12', 'thr_1', 'm1', { to: 'a@x.com' })).data;
  assert.deepEqual([reply?.suppressed, reply?.skipped_attachments], [['gone@x.com'], ['big.zip']]);

  const fwd = sequence([json(200, { object: 'email', id: 'em_2', skipped_attachments: ['scan.pdf'] })]);
  const forwarded: ReceivedEmailForwardResult | null = (await fwd.mb.emails.receiving.forward('rcv_1', { from: 'me@acme.com', to: 'a@x.com' })).data;
  assert.deepEqual(forwarded?.skipped_attachments, ['scan.pdf']);

  const box = sequence([json(200, { object: 'inbox', id: '12', address: 'help@acme.com', domain_status: 'revoked' })]);
  const inbox: Inbox | null = (await box.mb.inboxes.get('12')).data;
  const status: string | null | undefined = inbox?.domain_status;
  assert.equal(status, 'revoked');
});

test('batch item errors are exposed on a 200 result and on a partial-failure error', async () => {
  const left: BatchItemError[] = [{ index: 1, name: 'validation_error', message: 'Recipient is suppressed.' }];
  const ok200 = sequence([json(200, { data: [{ id: 'em_1' }, { id: 'em_3' }], errors: left })]);
  const sent: BatchSendResponse | null = (await ok200.mb.batch.send([])).data;
  assert.deepEqual(sent?.errors, left);

  const partial = { statusCode: 429, name: 'daily_quota_exceeded', message: 'Daily quota reached.', sent: [{ id: 'em_1' }], sent_count: 1, failed_index: 2, errors: left };
  const stopped = sequence([json(429, partial, { 'Retry-After': '0' }), ok]);
  const res = await stopped.mb.emails.batch([], { idempotencyKey: 'b-1' });
  assert.equal(stopped.calls.length, 1, 'a partial batch is never retried');
  const failedIndex: number | undefined = res.error?.failed_index;
  const errors: BatchItemError[] | undefined = res.error?.errors;
  assert.equal(failedIndex, 2);
  assert.deepEqual(errors, left);
  assert.deepEqual(res.error?.sent, [{ id: 'em_1' }]);

  const none = sequence([json(422, { statusCode: 422, name: 'validation_error', message: 'None could be sent.', errors: left })]);
  assert.deepEqual((await none.mb.batch.send([])).error?.errors, left);
});

test('received-email reply and forward docs say a full-access key is needed', () => {
  const src = readFileSync(new URL('../src/index.ts', import.meta.url), 'utf8');
  for (const name of ['forward', 'reply']) {
    const at = src.indexOf(`  ${name}(id: string, payload: ${name === 'forward' ? 'Forward' : 'Reply'}ReceivedEmailOptions`);
    assert.ok(at > 0, name);
    assert.match(src.slice(src.lastIndexOf('/**', at), at), /full-access key/, name);
  }
});

// ---- automation allow_partial, events run_limit_reached, CSV import rows, contact domain ----

test('automations.update forwards allow_partial; insufficient_automation_runs keeps its numbers', async () => {
  const refused = { statusCode: 409, name: 'insufficient_automation_runs', message: 'Upgrade, or repeat with allow_partial.', contacts: 1200, runs_left: 300 };
  const { mb, calls } = sequence([json(409, refused), json(200, { object: 'automation', id: 'a1', status: 'enabled' })]);
  const first = await mb.automations.update('a1', { status: 'enabled' });
  assert.equal(first.error?.name, 'insufficient_automation_runs');
  const counts: [number | undefined, number | undefined] = [first.error?.contacts, first.error?.runs_left];
  assert.deepEqual(counts, [1200, 300]);
  await mb.automations.update('a1', { status: 'enabled', allow_partial: true });
  assert.equal(calls.length, 2, 'a 409 is not retried');
  assert.deepEqual(calls[1].body, { status: 'enabled', allow_partial: true });
});

test('events.send types run_limit_reached', async () => {
  const { mb } = sequence([json(200, { object: 'event', id: 'ev_1', event: 'signup', contact_id: 'c1', enrolled: 0, run_limit_reached: true })]);
  const data: SendEventResponse | null = (await mb.events.send({ domain: 'acme.com', name: 'signup', email: 'a@x.com' })).data;
  const capped: boolean | undefined = data?.run_limit_reached;
  assert.equal(capped, true);
});

test('contacts.import types bad_rows and duplicate_rows', async () => {
  const answer = { object: 'contact_import', imported: 8, updated: 0, skipped: 2, total: 10,
    bad_rows: [{ row: 4, reason: 'Missing email.' }, { row: 9, reason: 'Not a valid email address.' }], duplicate_rows: 1 };
  const { mb } = sequence([json(200, answer)]);
  const data: ImportContactsResponse | null = (await mb.contacts.import({ audienceId: 'aud_1', csv: 'email\n' })).data;
  const rows: Array<{ row: number; reason: string }> | undefined = data?.bad_rows;
  assert.deepEqual([rows, data?.duplicate_rows], [answer.bad_rows, 1]);
});

test('audiences.importSheet types bad_rows and duplicate_rows like the CSV import', async () => {
  const answer = { object: 'sheet_import', imported: 8, updated: 0, skipped: 2, total: 10, segment_id: 'seg_1',
    segment_name: 'Sheet import', segment_added: 8, variables: ['plan'],
    bad_rows: [{ row: 4, reason: 'Missing email.' }], duplicate_rows: 1 };
  const { mb } = sequence([json(201, answer)]);
  const data = (await mb.audiences.importSheet('aud_1', { url: 'https://docs.google.com/x' })).data;
  const rows: Array<{ row: number; reason: string }> | undefined = data?.bad_rows;
  const duplicates: number | undefined = data?.duplicate_rows;
  assert.deepEqual([rows, duplicates], [answer.bad_rows, 1]);

  // At the plan's segment limit no segment is made: null ids and the reason.
  const skipped = { ...answer, segment_id: null, segment_name: null, segment_added: 0,
    segment_skipped: { reason: 'segment_limit_reached', message: 'Your plan’s segment limit is reached.' } };
  const limited = sequence([json(201, skipped)]);
  const out = (await limited.mb.audiences.importSheet('aud_1', { url: 'https://docs.google.com/x' })).data;
  const segmentId: string | null | undefined = out?.segment_id;
  const reason: string | undefined = out?.segment_skipped?.reason;
  assert.deepEqual([segmentId, out?.segment_name, reason, out?.imported], [null, null, 'segment_limit_reached', 8]);
});

test('contact segment and topic calls take domain for a contact given by email', async () => {
  const { mb, calls } = sequence([ok]);
  await mb.contacts.listSegments('ada@x.com', { domain: 'acme.com', limit: 5 });
  await mb.contacts.getTopics('ada@x.com', { domain: 'acme.com' });
  await mb.contacts.addToSegment('ada@x.com', 'seg_1', { domain: 'acme.com' });
  await mb.contacts.removeFromSegment('ada@x.com', 'seg_1', { domain: 'acme.com' });
  await mb.contacts.updateTopics('ada@x.com', { topics: [{ id: 't1', subscription: 'opt_out' }], domain: 'acme.com' });
  assert.deepEqual(calls.map((c) => `${c.method} ${c.url}`), [
    'GET https://api.test/contacts/ada%40x.com/segments?limit=5&domain=acme.com',
    'GET https://api.test/contacts/ada%40x.com/topics?domain=acme.com',
    'POST https://api.test/contacts/ada%40x.com/segments/seg_1?domain=acme.com',
    'DELETE https://api.test/contacts/ada%40x.com/segments/seg_1?domain=acme.com',
    'PATCH https://api.test/contacts/ada%40x.com/topics',
  ]);
  assert.deepEqual(calls[4].body, { topics: [{ id: 't1', subscription: 'opt_out' }], domain: 'acme.com' });

  // Without the option every call is exactly what it was.
  const plain = sequence([ok]);
  await plain.mb.contacts.listSegments('c1');
  await plain.mb.contacts.getTopics('c1', { limit: 2 });
  await plain.mb.contacts.addToSegment('c1', 'seg_1');
  await plain.mb.contacts.removeFromSegment('c1', 'seg_1');
  assert.deepEqual(plain.calls.map((c) => c.url), [
    'https://api.test/contacts/c1/segments',
    'https://api.test/contacts/c1/topics?limit=2',
    'https://api.test/contacts/c1/segments/seg_1',
    'https://api.test/contacts/c1/segments/seg_1',
  ]);
});
