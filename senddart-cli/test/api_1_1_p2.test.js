'use strict';

// 1.1.0 phase 2 commands: inboxes (labels, threads, drafts, agent),
// suppressions, usage, emails metrics/share, webhook event history,
// campaign recipients / clicked links, events get, automations cancel-run and
// the new list flags.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const { createContext, run } = require('../src/cli');

const NESTED = new Set(['emails.receiving', 'inboxes.labels', 'inboxes.threads', 'inboxes.drafts', 'inboxes.agent']);

/** Fake SDK client: any (nested) resource.method(...args) is recorded and answers `response`. */
function mockClient(calls, response) {
  const recorder = (resource) => new Proxy({}, {
    get: (_t, method) => {
      if (NESTED.has(`${resource}.${String(method)}`)) return recorder(`${resource}.${String(method)}`);
      return (...args) => { calls.push({ resource, method, args }); return Promise.resolve(response); };
    },
  });
  return new Proxy({}, { get: (_t, resource) => recorder(resource) });
}

async function cli(argv, ctxOverrides = {}) {
  const calls = [];
  let out = '';
  let err = '';
  const ctx = createContext({
    createClient: () => mockClient(calls, { data: { id: 'obj_1' }, error: null }),
    stdout: (s) => { out += s; },
    stderr: (s) => { err += s; },
    env: { SENDDART_API_KEY: 'mb_test_key' },
    ...ctxOverrides,
  });
  const exitCode = await run(ctx, argv);
  return { calls, out, err, exitCode };
}

/** Run one command and return its single SDK call as [resource, method, args]. */
async function one(argv) {
  const r = await cli(argv);
  assert.equal(r.exitCode, 0, `stderr: ${r.err}`);
  assert.equal(r.calls.length, 1, JSON.stringify(r.calls));
  const c = r.calls[0];
  return [c.resource, c.method, c.args];
}

async function rejected(argv) {
  const r = await cli(argv);
  assert.equal(r.exitCode, 1, `expected ${argv.join(' ')} to be rejected`);
  assert.equal(r.calls.length, 0);
}

test('inboxes create / list / get / update / delete', async () => {
  assert.deepEqual(await one(['inboxes', 'create', '--email-address', 'support@x.com', '--name', 'Support', '--receiving', 'domain']),
    ['inboxes', 'create', [{ email_address: 'support@x.com', name: 'Support', receiving: 'domain' }]]);
  assert.deepEqual(await one(['inboxes', 'create', '--local', 'help', '--domain-id', 'd1', '--from-name', 'Ada']),
    ['inboxes', 'create', [{ local: 'help', domain_id: 'd1', from_name: 'Ada' }]]);
  await rejected(['inboxes', 'create', '--local', 'help']);
  assert.deepEqual(await one(['inboxes', 'list', '--limit', '5']), ['inboxes', 'list', [{ limit: 5 }]]);
  assert.deepEqual(await one(['inboxes', 'get', 'inb_1']), ['inboxes', 'get', ['inb_1']]);
  assert.deepEqual(await one(['inboxes', 'update', 'inb_1', '--view-mode', 'board']), ['inboxes', 'update', ['inb_1', { view_mode: 'board' }]]);
  assert.deepEqual(await one(['inboxes', 'delete', 'inb_1', '--yes']), ['inboxes', 'remove', ['inb_1']]);
});

test('inboxes labels create / list / update / delete', async () => {
  assert.deepEqual(await one(['inboxes', 'labels', 'create', 'inb_1', '--name', 'Urgent', '--color', 'red']),
    ['inboxes.labels', 'create', ['inb_1', { name: 'Urgent', color: 'red' }]]);
  assert.deepEqual(await one(['inboxes', 'labels', 'list', 'inb_1']), ['inboxes.labels', 'list', ['inb_1', {}]]);
  assert.deepEqual(await one(['inboxes', 'labels', 'update', 'inb_1', 'lbl_1', '--color', 'blue']),
    ['inboxes.labels', 'update', ['inb_1', 'lbl_1', { color: 'blue' }]]);
  assert.deepEqual(await one(['inboxes', 'labels', 'delete', 'inb_1', 'lbl_1']), ['inboxes.labels', 'remove', ['inb_1', 'lbl_1']]);
});

test('inboxes threads list / search map every query flag', async () => {
  assert.deepEqual(await one([
    'inboxes', 'threads', 'list', 'inb_1', '--folder', 'archive', '--label', 'lbl_1', '--query', 'is:unread',
    '--from', 'a@x.com,b@x.com', '--to', 'c@x.com', '--start-date', '2026-09-01', '--end-date', '2026-10-01',
    '--unread', '--limit', '20', '--after', 'thr_0',
  ]), ['inboxes.threads', 'list', ['inb_1', {
    folder: 'archive', label: 'lbl_1', query: 'is:unread', from: ['a@x.com', 'b@x.com'], to: ['c@x.com'],
    start_date: '2026-09-01', end_date: '2026-10-01', unread: true, limit: 20, after: 'thr_0',
  }]]);
  assert.deepEqual(await one(['inboxes', 'threads', 'search', 'inb_1', '--query', 'invoice', '--read']),
    ['inboxes.threads', 'search', ['inb_1', { query: 'invoice', unread: false }]]);
  await rejected(['inboxes', 'threads', 'list', 'inb_1', '--read', '--unread']);
});

test('inboxes threads get / update / delete / labels', async () => {
  assert.deepEqual(await one(['inboxes', 'threads', 'get', 'inb_1', 'thr_1']), ['inboxes.threads', 'get', ['inb_1', 'thr_1']]);
  assert.deepEqual(await one(['inboxes', 'threads', 'update', 'inb_1', 'thr_1', '--read', '--folder', 'archive', '--unassign']),
    ['inboxes.threads', 'update', ['inb_1', 'thr_1', { folder: 'archive', read: true, assignee: null }]]);
  assert.deepEqual(await one(['inboxes', 'threads', 'update', 'inb_1', 'thr_1', '--unread', '--assignee', 'ada@x.com']),
    ['inboxes.threads', 'update', ['inb_1', 'thr_1', { unread: true, assignee: 'ada@x.com' }]]);
  assert.deepEqual(await one(['inboxes', 'threads', 'delete', 'inb_1', 'thr_1']), ['inboxes.threads', 'remove', ['inb_1', 'thr_1']]);
  assert.deepEqual(await one(['inboxes', 'threads', 'add-labels', 'inb_1', 'thr_1', '--labels', 'l1,l2']),
    ['inboxes.threads', 'addLabels', ['inb_1', 'thr_1', { labels: ['l1', 'l2'] }]]);
  assert.deepEqual(await one(['inboxes', 'threads', 'set-labels', 'inb_1', 'thr_1', '--clear']),
    ['inboxes.threads', 'setLabels', ['inb_1', 'thr_1', { labels: [] }]]);
  await rejected(['inboxes', 'threads', 'set-labels', 'inb_1', 'thr_1']);
  assert.deepEqual(await one(['inboxes', 'threads', 'remove-label', 'inb_1', 'thr_1', 'l1']),
    ['inboxes.threads', 'removeLabel', ['inb_1', 'thr_1', 'l1']]);
});

test('inboxes threads emails / email / reply / forward', async () => {
  assert.deepEqual(await one(['inboxes', 'threads', 'emails', 'inb_1', 'thr_1']), ['inboxes.threads', 'listEmails', ['inb_1', 'thr_1']]);
  assert.deepEqual(await one(['inboxes', 'threads', 'email', 'inb_1', 'thr_1', 'm1']), ['inboxes.threads', 'getEmail', ['inb_1', 'thr_1', 'm1']]);
  assert.deepEqual(await one(['inboxes', 'threads', 'reply', 'inb_1', 'thr_1', 'm1', '--text', 'Thanks', '--reply-all', '--idempotency-key', 'k1']),
    ['inboxes.threads', 'reply', ['inb_1', 'thr_1', 'm1', { text: 'Thanks', reply_all: true }, { idempotencyKey: 'k1' }]]);
  assert.deepEqual(await one(['inboxes', 'threads', 'forward', 'inb_1', 'thr_1', 'm1', '--to', 'b@x.com', '--html', '<p>FYI</p>']),
    ['inboxes.threads', 'forward', ['inb_1', 'thr_1', 'm1', { to: ['b@x.com'], html: '<p>FYI</p>' }, undefined]]);
  await rejected(['inboxes', 'threads', 'forward', 'inb_1', 'thr_1', 'm1']);
});

test('inboxes threads reply --attachment sends the file base64-encoded', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-cli-'));
  const file = path.join(dir, 'note.txt');
  fs.writeFileSync(file, 'hello');
  const [, , args] = await one(['inboxes', 'threads', 'reply', 'inb_1', 'thr_1', 'm1', '--text', 'see file', '--attachment', file]);
  assert.deepEqual(args[3].attachments, [{ filename: 'note.txt', content: Buffer.from('hello').toString('base64') }]);
  fs.rmSync(dir, { recursive: true, force: true });
});

test('inboxes drafts create / list / get / update / delete / send', async () => {
  assert.deepEqual(await one(['inboxes', 'drafts', 'create', 'inb_1', '--mode', 'reply', '--email-id', 'm1', '--text', 'Hi']),
    ['inboxes.drafts', 'create', ['inb_1', { mode: 'reply', email_id: 'm1', text: 'Hi' }]]);
  assert.deepEqual(await one(['inboxes', 'drafts', 'list', 'inb_1']), ['inboxes.drafts', 'list', ['inb_1', {}]]);
  assert.deepEqual(await one(['inboxes', 'drafts', 'get', 'inb_1', 'drf_1']), ['inboxes.drafts', 'get', ['inb_1', 'drf_1']]);
  assert.deepEqual(await one(['inboxes', 'drafts', 'update', 'inb_1', 'drf_1', '--subject', 'Refund', '--to', 'a@x.com']),
    ['inboxes.drafts', 'update', ['inb_1', 'drf_1', { to: ['a@x.com'], subject: 'Refund' }]]);
  await rejected(['inboxes', 'drafts', 'update', 'inb_1', 'drf_1']);
  assert.deepEqual(await one(['inboxes', 'drafts', 'delete', 'inb_1', 'drf_1']), ['inboxes.drafts', 'remove', ['inb_1', 'drf_1']]);
  assert.deepEqual(await one(['inboxes', 'drafts', 'send', 'inb_1', 'drf_1', '--idempotency-key', 's1']),
    ['inboxes.drafts', 'send', ['inb_1', 'drf_1', { idempotencyKey: 's1' }]]);
});

test('inboxes agent get / update (tone as JSON)', async () => {
  assert.deepEqual(await one(['inboxes', 'agent', 'get', 'inb_1']), ['inboxes.agent', 'get', ['inb_1']]);
  assert.deepEqual(await one(['inboxes', 'agent', 'update', 'inb_1', '--actions', 'draft_reply,apply_label', '--tone', '{"length":30,"register":20}']),
    ['inboxes.agent', 'update', ['inb_1', { actions: ['draft_reply', 'apply_label'], tone: { length: 30, register: 20 } }]]);
  await rejected(['inboxes', 'agent', 'update', 'inb_1']);
  await rejected(['inboxes', 'agent', 'update', 'inb_1', '--tone', '{bad']);
});

test('suppressions add / list / get / delete / batch-add / batch-remove', async () => {
  assert.deepEqual(await one(['suppressions', 'add', 'a@x.com']), ['suppressions', 'create', [{ email: 'a@x.com' }]]);
  assert.deepEqual(await one(['suppressions', 'list', '--origin', 'bounce', '--search', 'x.com', '--limit', '10', '--created-after', '2026-01-01']),
    ['suppressions', 'list', [{ limit: 10, origin: 'bounce', search: 'x.com', created_after: '2026-01-01' }]]);
  assert.deepEqual(await one(['suppressions', 'get', '42']), ['suppressions', 'get', ['42']]);
  assert.deepEqual(await one(['suppressions', 'delete', 'a@x.com', '--yes']), ['suppressions', 'remove', ['a@x.com']]);
  assert.deepEqual(await one(['suppressions', 'batch-add', '--emails', 'a@x.com,b@x.com']),
    ['suppressions', 'batchAdd', [{ emails: ['a@x.com', 'b@x.com'] }]]);
  assert.deepEqual(await one(['suppressions', 'batch-remove', '--ids', '1,2', '--emails', 'c@x.com']),
    ['suppressions', 'batchRemove', [{ ids: ['1', '2'], emails: ['c@x.com'] }]]);
  await rejected(['suppressions', 'batch-add']);
  await rejected(['suppressions', 'batch-remove']);
});

test('suppressions batch-add --file reads one address per line', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sd-cli-'));
  const file = path.join(dir, 'list.txt');
  fs.writeFileSync(file, 'a@x.com\nb@x.com\n\n');
  assert.deepEqual(await one(['suppressions', 'batch-add', '--file', file]), ['suppressions', 'batchAdd', [{ emails: ['a@x.com', 'b@x.com'] }]]);
  fs.rmSync(dir, { recursive: true, force: true });
});

test('usage get, events get, automations cancel-run, emails share', async () => {
  assert.deepEqual(await one(['usage', 'get']), ['usage', 'get', []]);
  assert.deepEqual(await one(['events', 'get', 'user.signed_up']), ['events', 'get', ['user.signed_up']]);
  assert.deepEqual(await one(['automations', 'cancel-run', 'a1', 'r1']), ['automations', 'cancelRun', ['a1', 'r1']]);
  assert.deepEqual(await one(['emails', 'share', 'e1']), ['emails', 'share', ['e1']]);
});

test('emails metrics collects dimensions and ids', async () => {
  assert.deepEqual(await one(['emails', 'metrics', '--start-date', '2026-11-01', '--end-date', '2026-11-07', '--dimensions', 'period,domain', '--domain-id', 'd1', '--campaign-id', 'c1,c2']),
    ['emails', 'metrics', [{ start_date: '2026-11-01', end_date: '2026-11-07', dimensions: ['period', 'domain'], domain_id: ['d1'], campaign_id: ['c1', 'c2'] }]]);
  assert.deepEqual(await one(['emails', 'metrics']), ['emails', 'metrics', [{}]]);
});

test('webhooks events / event / event-attempts / replay-event', async () => {
  assert.deepEqual(await one(['webhooks', 'events', '3', '--status', 'failed', '--type', 'email.bounced', '--limit', '10', '--after', 'msg_0']),
    ['webhooks', 'listEvents', ['3', { limit: 10, after: 'msg_0', status: 'failed', type: 'email.bounced' }]]);
  assert.deepEqual(await one(['webhooks', 'event', '3', 'msg_1']), ['webhooks', 'getEvent', ['3', 'msg_1']]);
  assert.deepEqual(await one(['webhooks', 'event-attempts', '3', 'msg_1']), ['webhooks', 'listEventAttempts', ['3', 'msg_1']]);
  assert.deepEqual(await one(['webhooks', 'replay-event', '3', 'msg_1']), ['webhooks', 'replayEvent', ['3', 'msg_1']]);
});

test('campaigns recipients / clicked-links', async () => {
  assert.deepEqual(await one(['campaigns', 'recipients', 'c1', '--type', 'opened', '--limit', '50', '--after', '10']),
    ['campaigns', 'recipients', ['c1', { type: 'opened', limit: 50, after: '10' }]]);
  assert.deepEqual(await one(['campaigns', 'clicked-links', 'c1', '--limit', '5']), ['campaigns', 'clickedLinks', ['c1', { limit: 5 }]]);
});

test('new list flags: emails list, receiving list, templates list, automations runs, contacts import(-preview) --mapping', async () => {
  const [, , emails] = await one(['emails', 'list', '--statuses', 'bounced,failed', '--api-key-id', '7', '--query', 'invoice']);
  assert.deepEqual(emails, [{ statuses: ['bounced', 'failed'], api_key_id: '7', query: 'invoice' }]);
  assert.deepEqual(await one(['emails', 'receiving', 'list', '--search', 'refund', '--created-after', '2026-01-01', '--created-before', '2026-02-01']),
    ['emails.receiving', 'list', [{ search: 'refund', created_after: '2026-01-01', created_before: '2026-02-01' }]]);
  assert.deepEqual(await one(['emails', 'receiving', 'list', '--query', 'refund']), ['emails.receiving', 'list', [{ query: 'refund' }]]);
  assert.deepEqual(await one(['templates', 'list', '--folder-id', 'root']), ['templates', 'list', [{ folder_id: 'root' }]]);
  assert.deepEqual(await one(['automations', 'runs', 'a1', '--status', 'cancelled,quota_exceeded', '--created-after', '2026-01-01']),
    ['automations', 'runs', ['a1', { status: ['cancelled', 'quota_exceeded'], created_after: '2026-01-01' }]]);
  assert.deepEqual(await one(['contacts', 'import-preview', 'aud1', '--storage-key', 'k1', '--mapping', '{"Mail":"email"}']),
    ['contacts', 'previewImport', [{ audienceId: 'aud1', storage_key: 'k1', mapping: { Mail: 'email' } }]]);
  const [, , imp] = await one(['contacts', 'import', 'aud1', '--storage-key', 'k1', '--mapping', '{"Mail":"email"}']);
  assert.deepEqual(imp, [{ audienceId: 'aud1', storage_key: 'k1', mapping: { Mail: 'email' } }]);
});

test('every new command reaches a real method of the local senddart SDK', async () => {
  // No mock: the real SDK client built by createContext, with fetch stubbed.
  const seen = [];
  const realFetch = global.fetch;
  global.fetch = async (url, init) => {
    seen.push(`${init.method} ${String(url).replace('https://api.test', '')}`);
    return new Response('{"ok":true}', { status: 200, headers: { 'Content-Type': 'application/json' } });
  };
  try {
    const argvs = [
      ['inboxes', 'threads', 'search', 'inb_1', '--query', 'x'],
      ['inboxes', 'drafts', 'send', 'inb_1', 'drf_1'],
      ['inboxes', 'agent', 'update', 'inb_1', '--tone', '{"length":10}'],
      ['inboxes', 'labels', 'delete', 'inb_1', 'lbl_1'],
      ['suppressions', 'batch-remove', '--ids', '1'],
      ['usage', 'get'],
      ['webhooks', 'replay-event', '3', 'msg_1'],
      ['api-keys', 'delete', '9', '--yes'],
      ['campaigns', 'clicked-links', 'c1'],
      ['automations', 'cancel-run', 'a1', 'r1'],
      ['emails', 'share', 'e1'],
      ['events', 'get', 'ev1'],
    ];
    for (const argv of argvs) {
      const ctx = createContext({ stdout: () => {}, stderr: () => {}, env: { SENDDART_API_KEY: 'mb_test', SENDDART_BASE_URL: 'https://api.test' } });
      assert.equal(await run(ctx, argv), 0, argv.join(' '));
    }
  } finally {
    global.fetch = realFetch;
  }
  assert.deepEqual(seen, [
    'GET /inboxes/inb_1/threads/search?query=x',
    'POST /inboxes/inb_1/drafts/drf_1/send',
    'PATCH /inboxes/inb_1/agent',
    'DELETE /inboxes/inb_1/labels/lbl_1',
    'POST /suppressions/batch/remove',
    'GET /usage',
    'POST /webhooks/3/events/msg_1/replay',
    'DELETE /api-keys/9',
    'GET /campaigns/c1/clicked-links',
    'POST /automations/a1/runs/r1/cancel',
    'POST /emails/e1/share',
    'GET /events/ev1',
  ]);
});
