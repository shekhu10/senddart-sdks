// 1.1.0 phase 2 (non-inbox): suppressions, emails.metrics / share, webhook
// event history, API-key lifecycle, campaign recipients / clicked links,
// events.get, automations.cancelRun, usage, and the new list params / fields.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  SendDart, WEBHOOK_EVENTS,
  type Usage, type Template, type TemplateListItem, type CampaignListItem, type ContactImportPreview,
  type WebhookEvent,
} from '../src/index';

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
const SUPP = { object: 'suppression', id: '42', email: 'a@x.com', origin: 'manual', domain: null, created_at: '2026-11-21T00:00:00.000Z' };

test('suppressions create / get / remove (id or email, percent-encoded)', async () => {
  const { mb, calls } = stub(201, SUPP);
  const res = await mb.suppressions.create({ email: 'a@x.com' });
  assert.equal(res.data?.origin, 'manual');
  assert.deepEqual(calls[0].body, { email: 'a@x.com' });
  await mb.suppressions.get('42');
  await mb.suppressions.get('a@x.com');
  await mb.suppressions.remove('a@x.com');
  assert.deepEqual(calls.map(line), [
    'POST /suppressions',
    'GET /suppressions/42',
    'GET /suppressions/a%40x.com',
    'DELETE /suppressions/a%40x.com',
  ]);
});

test('suppressions.list sends pagination and filters', async () => {
  const { mb, calls } = stub(200, { object: 'list', has_more: false, data: [SUPP] });
  const res = await mb.suppressions.list({
    limit: 10, after: '50', origin: 'bounce', search: 'x.com', created_after: '2026-01-01T00:00:00Z', created_before: '2026-02-01T00:00:00Z',
  });
  assert.equal(res.data?.data[0].id, '42');
  const u = new URL(calls[0].url);
  assert.equal(u.pathname, '/suppressions');
  assert.deepEqual(Object.fromEntries(u.searchParams), {
    limit: '10', after: '50', origin: 'bounce', search: 'x.com', created_after: '2026-01-01T00:00:00Z', created_before: '2026-02-01T00:00:00Z',
  });
  await mb.suppressions.list();
  assert.equal(calls[1].url, 'https://api.test/suppressions');
});

test('suppressions.batchAdd / batchRemove', async () => {
  const added = stub(200, { object: 'list', data: [SUPP], skipped: [{ email: 'bad', reason: 'invalid' }] });
  const r = await added.mb.suppressions.batchAdd({ emails: ['a@x.com', 'bad'] });
  assert.equal(line(added.calls[0]), 'POST /suppressions/batch/add');
  assert.deepEqual(added.calls[0].body, { emails: ['a@x.com', 'bad'] });
  assert.equal(r.data?.skipped[0].reason, 'invalid');

  const removed = stub(200, { object: 'list', data: [SUPP] });
  await removed.mb.suppressions.batchRemove({ ids: ['42'], emails: ['b@x.com'] });
  assert.equal(line(removed.calls[0]), 'POST /suppressions/batch/remove');
  assert.deepEqual(removed.calls[0].body, { ids: ['42'], emails: ['b@x.com'] });
});

test('emails.metrics sends the window, dimensions and id lists comma-joined', async () => {
  const body = {
    object: 'list', start_date: '2026-11-01', end_date: '2026-11-07', dimensions: ['period', 'domain'],
    data: [{ period: '2026-11-01', domain_id: 'd1', sent: 5, delivered: 4, delivery_delayed: 0, opened: 2, clicked: 1, bounced: 1, complained: 0, failed: 0 }],
  };
  const { mb, calls } = stub(200, body);
  const res = await mb.emails.metrics({ start_date: '2026-11-01', end_date: '2026-11-07', dimensions: ['period', 'domain'], domain_id: ['d1', 'd2'], campaign_id: 'c1' });
  assert.equal(res.data?.data[0].opened, 2);
  assert.equal(calls[0].url, 'https://api.test/emails/metrics?start_date=2026-11-01&end_date=2026-11-07&dimensions=period%2Cdomain&domain_id=d1%2Cd2&campaign_id=c1');
  await mb.emails.metrics();
  assert.equal(calls[1].url, 'https://api.test/emails/metrics');
});

test('emails.share POSTs with no body', async () => {
  const { mb, calls } = stub(200, { object: 'email_share', email_id: 'e1', url: 'https://x/s/abc', expires_at: '2026-11-23T00:00:00.000Z' });
  const res = await mb.emails.share('e 1');
  assert.equal(line(calls[0]), 'POST /emails/e%201/share');
  assert.equal(calls[0].body, undefined);
  assert.equal(res.data?.url, 'https://x/s/abc');
});

test('emails.list sends statuses, api_key_id and query', async () => {
  const { mb, calls } = stub(200, { object: 'list', has_more: false, data: [] });
  await mb.emails.list({ statuses: ['bounced', 'failed'], api_key_id: '7', query: 'invoice', status: 'sent' });
  const u = new URL(calls[0].url);
  assert.equal(u.searchParams.get('statuses'), 'bounced,failed');
  assert.equal(u.searchParams.get('status'), 'sent');
  assert.equal(u.searchParams.get('api_key_id'), '7');
  assert.equal(u.searchParams.get('query'), 'invoice');
});

test('emails.receiving.list sends search / query and the created window', async () => {
  const { mb, calls } = stub(200, { object: 'list', has_more: false, data: [] });
  await mb.emails.receiving.list({ limit: 5, received_for: 'a@x.com', search: 'order', created_after: '2026-01-01', created_before: '2026-02-01' });
  assert.equal(calls[0].url, 'https://api.test/emails/receiving?limit=5&received_for=a%40x.com&search=order&created_after=2026-01-01&created_before=2026-02-01');
  await mb.emails.receiving.list({ query: 'refund' });
  assert.equal(calls[1].url, 'https://api.test/emails/receiving?query=refund');
});

test('webhooks event history: listEvents / getEvent / listEventAttempts / replayEvent', async () => {
  const ev = { object: 'webhook_event', id: 'msg_1', webhook_id: '3', type: 'email.bounced', status: 'failed', attempts: 2, response_status: 500, error: 'boom', created_at: 'x', last_attempt_at: 'y' };
  const { mb, calls } = stub(200, { object: 'list', has_more: false, data: [ev] });
  const list = await mb.webhooks.listEvents('3', { limit: 10, after: 'msg_0', status: 'failed', type: 'email.bounced' });
  assert.equal(list.data?.data[0].status, 'failed');
  await mb.webhooks.listEvents('3');
  await mb.webhooks.getEvent('3', 'msg_1');
  await mb.webhooks.listEventAttempts('3', 'msg_1');
  await mb.webhooks.replayEvent('3', 'msg_1');
  assert.deepEqual(calls.map(line), [
    'GET /webhooks/3/events?limit=10&after=msg_0&status=failed&type=email.bounced',
    'GET /webhooks/3/events',
    'GET /webhooks/3/events/msg_1',
    'GET /webhooks/3/events/msg_1/attempts',
    'POST /webhooks/3/events/msg_1/replay',
  ]);
  assert.equal(calls[4].body, undefined);

  const replay = stub(200, {
    object: 'webhook_event_replay', id: 'msg_1',
    attempt: { object: 'webhook_event_attempt', id: '9', event_id: 'msg_1', attempt: 3, status: 'succeeded', response_status: 200, error: null, created_at: 'z' },
    event: { ...ev, status: 'delivered', payload: { type: 'email.bounced' } },
  });
  const r = await replay.mb.webhooks.replayEvent('3', 'msg_1');
  assert.equal(r.data?.attempt.status, 'succeeded');
  assert.deepEqual(r.data?.event.payload, { type: 'email.bounced' });
});

test('apiKeys.create / update / remove send the documented bodies', async () => {
  const c = stub(201, { object: 'api_key', id: '9', token: 'mb_secret', domain_id: null, domain_ids: ['d1'] });
  const res = await c.mb.apiKeys.create({ name: 'CI', permission: 'sending_access', domain_ids: ['d1'] });
  assert.equal(line(c.calls[0]), 'POST /api-keys');
  assert.deepEqual(c.calls[0].body, { name: 'CI', permission: 'sending_access', domain_ids: ['d1'] });
  assert.equal(res.data?.token, 'mb_secret');

  const u = stub(200, { object: 'api_key', id: '9', name: 'CI 2', token: 'mb_ab12', permission: 'full_access', domain_id: null, domain_ids: null, created_at: 'x', last_used_at: null });
  const upd = await u.mb.apiKeys.update('9', { name: 'CI 2', permission: 'full_access' });
  assert.equal(line(u.calls[0]), 'PATCH /api-keys/9');
  assert.deepEqual(u.calls[0].body, { name: 'CI 2', permission: 'full_access' });
  assert.equal(upd.data?.permission, 'full_access');

  const d = stub(200, { object: 'api_key', id: '9', deleted: true });
  const del = await d.mb.apiKeys.remove('9');
  assert.equal(line(d.calls[0]), 'DELETE /api-keys/9');
  assert.equal(del.data?.deleted, true);
});

test('a sending-only key gets 401 restricted_api_key on key writes', async () => {
  const { mb } = stub(401, { statusCode: 401, name: 'restricted_api_key', message: 'This API key is restricted to only send emails.' });
  const res = await mb.apiKeys.create({ name: 'x' });
  assert.equal(res.error?.statusCode, 401);
  assert.equal(res.error?.name, 'restricted_api_key');
});

test('campaigns.recipients / clickedLinks', async () => {
  const row = { object: 'campaign_recipient', id: '11', email: 'a@x.com', contact_id: null, status: 'opened', sent_at: 'x', opened_at: 'y', clicked_at: null, open_count: 2, click_count: 0 };
  const { mb, calls } = stub(200, { object: 'list', has_more: true, data: [row] });
  const res = await mb.campaigns.recipients('c1', { type: 'opened', limit: 50, after: '10' });
  assert.equal(res.data?.data[0].open_count, 2);
  await mb.campaigns.recipients('c1');
  assert.deepEqual(calls.map(line), ['GET /campaigns/c1/recipients?type=opened&limit=50&after=10', 'GET /campaigns/c1/recipients']);

  const l = stub(200, { object: 'list', data: [{ object: 'campaign_link', url: 'https://a', clicks: 4 }] });
  const links = await l.mb.campaigns.clickedLinks('c1', { limit: 5 });
  await l.mb.campaigns.clickedLinks('c1');
  assert.deepEqual(l.calls.map(line), ['GET /campaigns/c1/clicked-links?limit=5', 'GET /campaigns/c1/clicked-links']);
  assert.equal(links.data?.data[0].clicks, 4);
});

test('events.get takes an id or a name; automations.cancelRun POSTs', async () => {
  const e = stub(200, { object: 'event', id: 'ev1', name: 'user.signed_up', schema: null, created_at: 'x', updated_at: 'x' });
  const ev = await e.mb.events.get('user.signed_up');
  assert.equal(line(e.calls[0]), 'GET /events/user.signed_up');
  assert.equal(ev.data?.name, 'user.signed_up');

  const a = stub(200, { object: 'automation_run', id: 'r1', automation_id: 'a1', status: 'cancelled', cancelled: true });
  const run = await a.mb.automations.cancelRun('a1', 'r1');
  assert.equal(line(a.calls[0]), 'POST /automations/a1/runs/r1/cancel');
  assert.equal(a.calls[0].body, undefined);
  assert.equal(run.data?.cancelled, true);
});

test('automations.runs sends status list and created window', async () => {
  const { mb, calls } = stub(200, { object: 'list', has_more: false, data: [] });
  await mb.automations.runs('a1', { status: ['cancelled', 'quota_exceeded'], created_after: '2026-01-01', created_before: '2026-02-01', limit: 5 });
  assert.equal(calls[0].url, 'https://api.test/automations/a1/runs?limit=5&status=cancelled%2Cquota_exceeded&created_after=2026-01-01&created_before=2026-02-01');
  await mb.automations.runs('a1', { status: 'running' });
  assert.equal(calls[1].url, 'https://api.test/automations/a1/runs?status=running');
});

test('usage.get parses meters (limit null = unlimited)', async () => {
  const body = {
    object: 'usage',
    transactional: { plan: { id: 'free', name: 'Free' }, monthly: { used: 10, limit: 3000, received: 2 }, daily: { used: 1, limit: 100, received: 0 }, webhook_endpoints: null },
    marketing: { plan: { id: 'free', name: 'Free' }, contacts: { used: 5, limit: 1000 }, segments: { used: 0, limit: null }, broadcasts: 'unlimited' },
    team: { ai_credits: { used: 0, limit: 10 }, automation_runs: { used: 0, limit: 100 }, domains: { used: 1, limit: 1 }, inboxes: { used: 0, limit: 3 }, retention_days: 30 },
  };
  const { mb, calls } = stub(200, body);
  const res = await mb.usage.get();
  assert.equal(line(calls[0]), 'GET /usage');
  const u: Usage | null = res.data;
  assert.equal(u?.marketing.segments.limit, null);
  assert.equal(u?.transactional.webhook_endpoints, null);
});

test('templates.list sends folder_id; new template, campaign and preview fields are typed', async () => {
  const { mb, calls } = stub(200, { object: 'list', has_more: false, data: [{ id: 't1', folder_id: 'fld_1' }] });
  const res = await mb.templates.list({ folder_id: 'root', limit: 5 });
  assert.equal(calls[0].url, 'https://api.test/templates?limit=5&folder_id=root');
  const row: TemplateListItem | undefined = res.data?.data[0];
  assert.equal(row?.folder_id, 'fld_1');
  const t: Pick<Template, 'folder_id' | 'created_by'> = { folder_id: null, created_by: 'me@x.com' };
  assert.equal(t.created_by, 'me@x.com');
  const c: Pick<CampaignListItem, 'updated_at'> = { updated_at: '2026-11-21T00:00:00.000Z' };
  assert.ok(c.updated_at);
  const p: Pick<ContactImportPreview, 'header_row' | 'header_is_data' | 'mapping'> = { header_row: ['E-mail'], header_is_data: false, mapping: { 'E-mail': 'email' } };
  assert.equal(p.mapping?.['E-mail'], 'email');
});

test('contacts.import and previewImport send mapping in the JSON body', async () => {
  const { mb, calls } = stub(200, { object: 'contact_import_preview', header_row: ['Mail'], header_is_data: false, mapping: { Mail: 'email' } });
  await mb.contacts.import({ audienceId: 'aud1', csv: 'Mail\na@x.com', mapping: { Mail: 'email' } });
  assert.deepEqual(calls[0].body, { csv: 'Mail\na@x.com', mapping: { Mail: 'email' } });
  const prev = await mb.contacts.previewImport({ audienceId: 'aud1', storage_key: 'k1', mapping: { Mail: 'email' } });
  assert.equal(line(calls[1]), 'POST /audiences/aud1/contacts/import/preview');
  assert.deepEqual(calls[1].body, { storage_key: 'k1', mapping: { Mail: 'email' } });
  assert.deepEqual(prev.data?.mapping, { Mail: 'email' });
  await mb.contacts.previewImport({ audienceId: 'aud1', storage_key: 'k1' });
  assert.deepEqual(calls[2].body, { storage_key: 'k1' });
});

test('WEBHOOK_EVENTS lists every public event name, the 20 new ones included', () => {
  const added: WebhookEvent[] = [
    'contact.topics.updated', 'suppression.added', 'suppression.removed',
    'topic.created', 'topic.updated', 'topic.deleted',
    'inbox.created', 'inbox.updated', 'inbox.deleted', 'inbox.email.received', 'inbox.email.sent',
    'inbox.thread.created', 'inbox.thread.assigned', 'inbox.thread.unassigned',
    'inbox.thread.folder.updated', 'inbox.thread.labels.updated',
    'inbox.draft.created', 'inbox.draft.updated', 'inbox.draft.deleted', 'inbox.draft.sent',
  ];
  assert.equal(added.length, 20);
  for (const name of added) assert.ok(WEBHOOK_EVENTS.includes(name), name);
  assert.equal(WEBHOOK_EVENTS.length, 39);
  assert.equal(new Set(WEBHOOK_EVENTS).size, WEBHOOK_EVENTS.length);
});
