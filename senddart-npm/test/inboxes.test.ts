// 1.1.0 phase 2: the Inboxes API — inboxes, labels, threads (with search),
// thread emails, reply/forward, drafts (with send) and agent settings.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { SendDart, type InboxThread, type InboxAgent, type InboxSendResult } from '../src/index';

interface Captured { url: string; method: string; headers: Record<string, string>; body: any }

function stub(status: number, body: unknown) {
  const calls: Captured[] = [];
  const fn = (async (url: string, init: any) => {
    calls.push({ url, method: init.method, headers: init.headers, body: init.body ? JSON.parse(init.body) : undefined });
    return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
  }) as unknown as typeof fetch;
  return { calls, mb: new SendDart('mb_test', { baseUrl: 'https://api.test', fetch: fn, maxRetries: 0 }) };
}

const line = (c: Captured) => `${c.method} ${c.url.replace('https://api.test', '')}`;

const INBOX = {
  object: 'inbox', id: 'inb_1', address: 'support@acme.com', name: 'Support', from_name: null, view_mode: 'list',
  domain_id: 'd1', domain: 'acme.com', receiving: 'ready', forward_address: null, unread: 2, drafts: 0,
  last_received_at: null, created_at: '2026-11-21T00:00:00.000Z',
};
const THREAD = {
  object: 'inbox_thread', id: 'thr_1', inbox_id: 'inb_1', subject: 'Order', snippet: 'Hi', participants: [{ a: 'c@x.com', n: 'Carol' }],
  folder: 'inbox', unread: true, assignee: null, messages: 2, sent_only: false, has_attachments: false, has_draft: false,
  labels: [{ id: 'lbl_1', name: 'Urgent', color: 'red' }], column: null, last_message_at: '2026-11-21T00:00:00.000Z', trashed_at: null,
};

test('inboxes create / list / get / update / remove hit /inboxes', async () => {
  const { mb, calls } = stub(201, INBOX);
  const created = await mb.inboxes.create({ email_address: 'support@acme.com', name: 'Support', receiving: 'domain' });
  assert.deepEqual(calls[0].body, { email_address: 'support@acme.com', name: 'Support', receiving: 'domain' });
  assert.equal(created.data?.receiving, 'ready');
  await mb.inboxes.list({ limit: 5, after: 'inb_0' });
  await mb.inboxes.get('inb 1');
  await mb.inboxes.update('inb_1', { name: 'Help', view_mode: 'board' });
  await mb.inboxes.remove('inb_1');
  assert.deepEqual(calls.map(line), [
    'POST /inboxes',
    'GET /inboxes?limit=5&after=inb_0',
    'GET /inboxes/inb%201',
    'PATCH /inboxes/inb_1',
    'DELETE /inboxes/inb_1',
  ]);
  assert.deepEqual(calls[3].body, { name: 'Help', view_mode: 'board' });
  assert.equal(calls[4].body, undefined);
});

test('inboxes.labels create / list / update / remove', async () => {
  const label = { object: 'inbox_label', id: 'lbl_1', inbox_id: 'inb_1', name: 'Urgent', color: 'red', threads: 0 };
  const { mb, calls } = stub(200, label);
  const res = await mb.inboxes.labels.create('inb_1', { name: 'Urgent', color: 'red' });
  assert.equal(res.data?.threads, 0);
  await mb.inboxes.labels.list('inb_1');
  await mb.inboxes.labels.list('inb_1', { limit: 10 });
  await mb.inboxes.labels.update('inb_1', 'lbl_1', { color: 'orange' });
  await mb.inboxes.labels.remove('inb_1', 'lbl_1');
  assert.deepEqual(calls.map(line), [
    'POST /inboxes/inb_1/labels',
    'GET /inboxes/inb_1/labels',
    'GET /inboxes/inb_1/labels?limit=10',
    'PATCH /inboxes/inb_1/labels/lbl_1',
    'DELETE /inboxes/inb_1/labels/lbl_1',
  ]);
  assert.deepEqual(calls[0].body, { name: 'Urgent', color: 'red' });
  assert.deepEqual(calls[3].body, { color: 'orange' });
});

test('inboxes.threads.list and .search serialise every filter (lists comma-joined, booleans as text)', async () => {
  const { mb, calls } = stub(200, { object: 'list', has_more: true, data: [THREAD] });
  const res = await mb.inboxes.threads.list('inb_1', {
    folder: 'archive', label: 'lbl_1', query: 'is:unread invoice', from: ['a@x.com', 'b@x.com'], to: 'c@x.com',
    start_date: '2026-09-01', end_date: '2026-10-01', unread: false, limit: 20, after: 'thr_0',
  });
  const t: InboxThread | undefined = res.data?.data[0];
  assert.equal(t?.labels[0].name, 'Urgent');
  assert.equal(calls[0].method, 'GET');
  const u = new URL(calls[0].url);
  assert.equal(u.pathname, '/inboxes/inb_1/threads');
  assert.deepEqual(Object.fromEntries(u.searchParams), {
    folder: 'archive', label: 'lbl_1', query: 'is:unread invoice', from: 'a@x.com,b@x.com', to: 'c@x.com',
    start_date: '2026-09-01', end_date: '2026-10-01', unread: 'false', limit: '20', after: 'thr_0',
  });
  await mb.inboxes.threads.list('inb_1');
  assert.equal(calls[1].url, 'https://api.test/inboxes/inb_1/threads');
  await mb.inboxes.threads.search('inb_1', { query: 'invoice', from: 'carol@example.org', limit: 2 });
  assert.equal(calls[2].url, 'https://api.test/inboxes/inb_1/threads/search?query=invoice&from=carol%40example.org&limit=2');
});

test('inboxes.threads get / update / remove / labels', async () => {
  const { mb, calls } = stub(200, THREAD);
  await mb.inboxes.threads.get('inb_1', 'thr_1');
  await mb.inboxes.threads.update('inb_1', 'thr_1', { read: true, folder: 'archive', assignee: null });
  await mb.inboxes.threads.remove('inb_1', 'thr_1');
  await mb.inboxes.threads.addLabels('inb_1', 'thr_1', { labels: ['lbl_1'] });
  await mb.inboxes.threads.setLabels('inb_1', 'thr_1', { labels: [] });
  await mb.inboxes.threads.removeLabel('inb_1', 'thr_1', 'lbl_1');
  assert.deepEqual(calls.map(line), [
    'GET /inboxes/inb_1/threads/thr_1',
    'PATCH /inboxes/inb_1/threads/thr_1',
    'DELETE /inboxes/inb_1/threads/thr_1',
    'POST /inboxes/inb_1/threads/thr_1/labels',
    'PUT /inboxes/inb_1/threads/thr_1/labels',
    'DELETE /inboxes/inb_1/threads/thr_1/labels/lbl_1',
  ]);
  assert.deepEqual(calls[1].body, { read: true, folder: 'archive', assignee: null });
  assert.deepEqual(calls[3].body, { labels: ['lbl_1'] });
  assert.deepEqual(calls[4].body, { labels: [] });
});

test('inboxes.threads.remove parses the trash result', async () => {
  const { mb } = stub(200, { object: 'inbox_thread', id: 'thr_1', inbox_id: 'inb_1', deleted: false, folder: 'trash' });
  const res = await mb.inboxes.threads.remove('inb_1', 'thr_1');
  assert.equal(res.data?.deleted, false);
  assert.equal(res.data?.folder, 'trash');
});

test('inboxes.threads listEmails / getEmail', async () => {
  const email = {
    object: 'inbox_email', id: 'msg_1', inbox_id: 'inb_1', thread_id: 'thr_1', direction: 'in', source_id: 'r1', stored: true,
    from: 'c@x.com', from_name: 'Carol', reply_to: null, to: ['support@acme.com'], cc: [], bcc: [], subject: 'Order',
    html: '<p>Hi</p>', text: 'Hi', message_id: '<a@b>', flagged: false, status: null, error: null, attachments: [], created_at: null,
  };
  const { mb, calls } = stub(200, { object: 'list', has_more: false, data: [email] });
  const list = await mb.inboxes.threads.listEmails('inb_1', 'thr_1');
  assert.equal(list.data?.data[0].direction, 'in');
  await mb.inboxes.threads.getEmail('inb_1', 'thr_1', 'msg/1');
  assert.deepEqual(calls.map(line), [
    'GET /inboxes/inb_1/threads/thr_1/emails',
    'GET /inboxes/inb_1/threads/thr_1/emails/msg%2F1',
  ]);
});

test('inboxes.threads.listEmails pages with limit / after and exposes has_more', async () => {
  const email = { object: 'inbox_email', id: 'msg_2', inbox_id: 'inb_1', thread_id: 'thr_1', direction: 'out' };
  const { mb, calls } = stub(200, { object: 'list', has_more: true, data: [email] });
  const page = await mb.inboxes.threads.listEmails('inb_1', 'thr_1', { limit: 1, after: 'msg_1' });
  const more: boolean | undefined = page.data?.has_more;
  assert.equal(more, true);
  assert.equal(page.data?.data[0].id, 'msg_2');
  await mb.inboxes.threads.listEmails('inb_1', 'thr_1', { limit: 50 });
  await mb.inboxes.threads.listEmails('inb_1', 'thr_1', {});
  assert.deepEqual(calls.map(line), [
    'GET /inboxes/inb_1/threads/thr_1/emails?limit=1&after=msg_1',
    'GET /inboxes/inb_1/threads/thr_1/emails?limit=50',
    'GET /inboxes/inb_1/threads/thr_1/emails',
  ]);
});

test('inboxes.threads reply / forward POST the body and forward the Idempotency-Key', async () => {
  const sent = { object: 'email', id: 'em_1', inbox_id: 'inb_1', thread_id: 'thr_1' };
  const { mb, calls } = stub(200, sent);
  const r = await mb.inboxes.threads.reply('inb_1', 'thr_1', 'msg_1', { text: 'Refund issued.', cc: ['b@x.com'], reply_all: true }, { idempotencyKey: 'r-1' });
  const result: InboxSendResult | null = r.data;
  assert.equal(result?.thread_id, 'thr_1');
  assert.equal(calls[0].url, 'https://api.test/inboxes/inb_1/threads/thr_1/emails/msg_1/reply');
  assert.deepEqual(calls[0].body, { text: 'Refund issued.', cc: ['b@x.com'], reply_all: true });
  assert.equal(calls[0].headers['Idempotency-Key'], 'r-1');
  await mb.inboxes.threads.forward('inb_1', 'thr_1', 'msg_1', { to: ['colleague@x.com'], text: 'Can you take this?' });
  assert.equal(calls[1].method, 'POST');
  assert.equal(calls[1].url, 'https://api.test/inboxes/inb_1/threads/thr_1/emails/msg_1/forward');
  assert.deepEqual(calls[1].body, { to: ['colleague@x.com'], text: 'Can you take this?' });
  assert.equal(calls[1].headers['Idempotency-Key'], undefined);
});

test('inboxes.drafts create / list / get / update / remove / send', async () => {
  const draft = {
    object: 'inbox_draft', id: 'drf_1', inbox_id: 'inb_1', mode: 'reply', thread_id: 'thr_1', reply_to_id: 'msg_1',
    to: ['c@x.com'], cc: [], bcc: [], subject: 'Re: Order', html: '', text: '', attachments: [], author: 'me@acme.com', updated_at: null,
  };
  const { mb, calls } = stub(201, draft);
  const res = await mb.inboxes.drafts.create('inb_1', { mode: 'reply', email_id: 'msg_1', text: 'Hi' });
  assert.equal(res.data?.mode, 'reply');
  await mb.inboxes.drafts.create('inb_1');
  await mb.inboxes.drafts.list('inb_1', { limit: 3 });
  await mb.inboxes.drafts.get('inb_1', 'drf_1');
  await mb.inboxes.drafts.update('inb_1', 'drf_1', { subject: 'Refund' });
  await mb.inboxes.drafts.remove('inb_1', 'drf_1');
  await mb.inboxes.drafts.send('inb_1', 'drf_1', { idempotencyKey: 'send-1' });
  assert.deepEqual(calls.map(line), [
    'POST /inboxes/inb_1/drafts',
    'POST /inboxes/inb_1/drafts',
    'GET /inboxes/inb_1/drafts?limit=3',
    'GET /inboxes/inb_1/drafts/drf_1',
    'PATCH /inboxes/inb_1/drafts/drf_1',
    'DELETE /inboxes/inb_1/drafts/drf_1',
    'POST /inboxes/inb_1/drafts/drf_1/send',
  ]);
  assert.deepEqual(calls[0].body, { mode: 'reply', email_id: 'msg_1', text: 'Hi' });
  assert.deepEqual(calls[1].body, {});
  assert.deepEqual(calls[4].body, { subject: 'Refund' });
  assert.equal(calls[6].body, undefined);
  assert.equal(calls[6].headers['Idempotency-Key'], 'send-1');
});

test('inboxes.agent get / update with a nested tone', async () => {
  const agent = {
    object: 'inbox_agent', inbox_id: 'inb_1', instructions: 'Be brief.', actions: ['draft_reply'],
    tone: { length: 30, register: 20 }, available_actions: ['draft_reply', 'apply_label'], updated_at: null,
  };
  const { mb, calls } = stub(200, agent);
  const got = await mb.inboxes.agent.get('inb_1');
  const a: InboxAgent | null = got.data;
  assert.equal(a?.tone.length, 30);
  await mb.inboxes.agent.update('inb_1', { instructions: 'Be brief.', actions: ['draft_reply'], tone: { length: 30, register: 20 } });
  assert.deepEqual(calls.map(line), ['GET /inboxes/inb_1/agent', 'PATCH /inboxes/inb_1/agent']);
  assert.deepEqual(calls[1].body, { instructions: 'Be brief.', actions: ['draft_reply'], tone: { length: 30, register: 20 } });
});

test('inbox errors surface the code alongside the SendDart error triple', async () => {
  const { mb } = stub(422, { statusCode: 422, name: 'validation_error', message: 'Choose how this inbox should receive.', code: 'receiving_choice_required' });
  const res = await mb.inboxes.create({ local: 'help', domain_id: 'd1' });
  assert.equal(res.error?.name, 'validation_error');
  assert.equal(res.error?.code, 'receiving_choice_required');
});

// Inbox reply, forward and draft send honour Idempotency-Key (one send per key
// for 24h), so a generic 503 on them is retried exactly like POST /emails:
// only when a non-blank key was sent.
const INBOX_SENDS: Array<[string, string, (mb: SendDart, key?: string) => Promise<{ data: InboxSendResult | null; error: any }>]> = [
  ['reply', '/inboxes/inb_1/threads/thr_1/emails/msg_1/reply',
    (mb, key) => mb.inboxes.threads.reply('inb_1', 'thr_1', 'msg_1', { text: 'a  b\n\n c' }, key === undefined ? undefined : { idempotencyKey: key })],
  ['forward', '/inboxes/inb_1/threads/thr_1/emails/msg_1/forward',
    (mb, key) => mb.inboxes.threads.forward('inb_1', 'thr_1', 'msg_1', { to: ['c@x.com'], text: 'a  b\n\n c' }, key === undefined ? undefined : { idempotencyKey: key })],
  ['draft send', '/inboxes/inb_1/drafts/drf_1/send',
    (mb, key) => mb.inboxes.drafts.send('inb_1', 'drf_1', key === undefined ? undefined : { idempotencyKey: key })],
];

/** First answer is a proxy 503 (Retry-After: 0), every later one the send result. */
function outageThenSent() {
  const calls: Captured[] = [];
  const fn = (async (url: string, init: any) => {
    calls.push({ url, method: init.method, headers: init.headers, body: init.body });
    return calls.length === 1
      ? new Response('proxy unavailable', { status: 503, headers: { 'Retry-After': '0' } })
      : Response.json({ object: 'email', id: 'em_1', inbox_id: 'inb_1', thread_id: 'thr_1' });
  }) as unknown as typeof fetch;
  return { calls, mb: new SendDart('mb_test', { baseUrl: 'https://api.test', fetch: fn }) };
}

test('keyed inbox reply, forward and draft send are retried once after a 503 and succeed', async () => {
  for (const [name, path, send] of INBOX_SENDS) {
    const { mb, calls } = outageThenSent();
    const res = await send(mb, `${name}-1`);
    assert.equal(res.error, null, name);
    assert.equal(res.data?.id, 'em_1', name);
    assert.equal(calls.length, 2, name);
    for (const c of calls) {
      assert.equal(line(c), `POST ${path}`, name);
      assert.equal(c.headers['Idempotency-Key'], `${name}-1`, name);
      assert.equal(c.body, calls[0].body, name); // the retry resends the same payload
    }
  }
});

test('unkeyed (or blank-keyed) inbox sends are not retried after a 503', async () => {
  for (const [name, , send] of INBOX_SENDS) {
    for (const key of [undefined, '   ']) {
      const { mb, calls } = outageThenSent();
      const res = await send(mb, key);
      assert.equal(calls.length, 1, `${name} key=${JSON.stringify(key)}`);
      assert.equal(res.error?.statusCode, 503, name);
      assert.equal(res.data, null, name);
    }
  }
});
