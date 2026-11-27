'use strict';

// 1.1.0 commands: campaign tools and follow-ups, automation duplicate and
// --on-waiting, segment move, import preview, inbound mark-read, account, the
// new `emails list` filters and the deprecated `domains dns` group.
const { test } = require('node:test');
const assert = require('node:assert/strict');

const { createContext, run } = require('../src/cli');

/** Fake SDK client: any resource.method(...args) is recorded and answers `response`. */
function mockClient(calls, response) {
  const recorder = (resource) => new Proxy({}, {
    get: (_t, method) => {
      if (resource === 'emails' && method === 'receiving') return recorder('emails.receiving');
      return (...args) => { calls.push({ resource, method, args }); return Promise.resolve(response); };
    },
  });
  return new Proxy({}, { get: (_t, resource) => recorder(resource) });
}

async function cli(argv, response = { data: { id: 'obj_1' }, error: null }) {
  const calls = [];
  let out = '';
  let err = '';
  const ctx = createContext({
    createClient: () => mockClient(calls, response),
    stdout: (s) => { out += s; },
    stderr: (s) => { err += s; },
    env: { SENDDART_API_KEY: 'mb_test_key' },
  });
  const exitCode = await run(ctx, argv);
  return { calls, out, err, exitCode };
}

async function one(argv, response) {
  const r = await cli(argv, response);
  assert.equal(r.exitCode, 0, `stderr: ${r.err}`);
  assert.equal(r.calls.length, 1, JSON.stringify(r.calls));
  return r.calls[0];
}

test('campaigns duplicate / save-template / continue / batches / bounced-contacts map to the SDK', async () => {
  assert.deepEqual(await one(['campaigns', 'duplicate', 'c1']), { resource: 'campaigns', method: 'duplicate', args: ['c1'] });
  assert.deepEqual(await one(['campaigns', 'save-template', 'c1']), { resource: 'campaigns', method: 'saveAsTemplate', args: ['c1'] });
  assert.deepEqual(await one(['campaigns', 'continue', 'c1']), { resource: 'campaigns', method: 'continueSending', args: ['c1'] });
  assert.deepEqual(await one(['campaigns', 'batches', 'c1']), { resource: 'campaigns', method: 'batches', args: ['c1'] });
  assert.deepEqual(await one(['campaigns', 'bounced-contacts', 'c1']), { resource: 'campaigns', method: 'bouncedContacts', args: ['c1'] });
  const v = 'b'.repeat(64);
  assert.deepEqual(await one(['campaigns', 'remove-bounced-contacts', 'c1', v, '--yes']),
    { resource: 'campaigns', method: 'removeBouncedContacts', args: ['c1', { version: v }] });
});

test('campaigns test collects --to and forwards --idempotency-key', async () => {
  const c = await one(['campaigns', 'test', 'c1', '--to', 'a@x.com', '--to', 'b@x.com,c@x.com', '--idempotency-key', 'k1']);
  assert.equal(c.method, 'test');
  assert.deepEqual(c.args, ['c1', { to: ['a@x.com', 'b@x.com', 'c@x.com'] }, { idempotencyKey: 'k1' }]);
  const plain = await one(['campaigns', 'test', 'c1', '--to', 'a@x.com']);
  assert.deepEqual(plain.args, ['c1', { to: ['a@x.com'] }, undefined]);
});

test('campaigns followup-create / -get / -update / -cancel', async () => {
  const create = await one(['campaigns', 'followup-create', 'c1', '--condition', 'opened', '--delay-days', '1',
    '--delay-hours', '0', '--html', '<p>x</p>', '--auto-followup']);
  assert.equal(create.method, 'createFollowup');
  assert.deepEqual(create.args, ['c1', { condition: 'opened', delay_days: 1, delay_hours: 0, html: '<p>x</p>', auto_followup: true }]);

  assert.deepEqual(await one(['campaigns', 'followup-get', 'c1', 'f1']), { resource: 'campaigns', method: 'getFollowup', args: ['c1', 'f1'] });

  const update = await one(['campaigns', 'followup-update', 'c1', 'f1', '--condition', 'clicked', '--delay-days', '0',
    '--delay-hours', '6', '--html', '<p>y</p>', '--subject', 'Again', '--resend-previously-sent']);
  assert.equal(update.method, 'updateFollowup');
  assert.deepEqual(update.args, ['c1', 'f1', { condition: 'clicked', delay_days: 0, delay_hours: 6, html: '<p>y</p>', subject: 'Again', resend_previously_sent: true }]);

  assert.deepEqual(await one(['campaigns', 'followup-cancel', 'c1', 'f1']), { resource: 'campaigns', method: 'removeFollowup', args: ['c1', 'f1'] });
  assert.deepEqual(await one(['campaigns', 'followup-retry', 'c1', 'f1']), { resource: 'campaigns', method: 'retryFollowup', args: ['c1', 'f1'] });
  assert.doesNotMatch((await cli(['campaigns', 'followup-retry', '--help'])).out, /--idempotency-key/);

  const bad = await cli(['campaigns', 'followup-create', 'c1', '--condition', 'opened', '--delay-days', 'x', '--delay-hours', '0', '--html', 'h']);
  assert.equal(bad.exitCode, 1);
  assert.equal(bad.calls.length, 0);
  assert.match(bad.err, /--delay-days must be an integer/);
});

test('automations duplicate and update --on-waiting', async () => {
  assert.deepEqual(await one(['automations', 'duplicate', 'a1']), { resource: 'automations', method: 'duplicate', args: ['a1'] });
  const u = await one(['automations', 'update', 'a1', '--status', 'enabled', '--on-waiting', 'skip_waiting']);
  assert.deepEqual(u.args, ['a1', { status: 'enabled', on_waiting: 'skip_waiting' }]);
});

test('a 409 waiting_enrollments error is printed with waiting/oldest and exits 1', async () => {
  const r = await cli(['automations', 'update', 'a1', '--status', 'enabled', '--json'], {
    data: null, error: { statusCode: 409, name: 'waiting_enrollments', message: 'waiting', waiting: 3, oldest: '2026-11-01T00:00:00.000Z' },
  });
  assert.equal(r.exitCode, 1);
  const printed = JSON.parse(r.err);
  assert.equal(printed.waiting, 3);
  assert.equal(printed.oldest, '2026-11-01T00:00:00.000Z');
});

test('segments move requires exactly one of --contact-id / --all', async () => {
  const all = await one(['segments', 'move', 's1', '--destination-id', 's2', '--all', '--preview', '--expected-count', '4']);
  assert.deepEqual(all.args, ['s1', { destination_id: 's2', all: true, preview: true, expected_count: 4 }]);
  const single = await one(['segments', 'move', 's1', '--destination-id', 's2', '--contact-id', 'ct1']);
  assert.deepEqual(single.args, ['s1', { destination_id: 's2', contact_id: 'ct1' }]);
  for (const argv of [['segments', 'move', 's1', '--destination-id', 's2'],
    ['segments', 'move', 's1', '--destination-id', 's2', '--all', '--contact-id', 'ct1']]) {
    const r = await cli(argv);
    assert.equal(r.exitCode, 1);
    assert.equal(r.calls.length, 0);
    assert.match(r.err, /exactly one of --contact-id or --all/);
  }
});

test('contacts import-preview, emails receiving mark-read, account get', async () => {
  assert.deepEqual(await one(['contacts', 'import-preview', 'aud1', '--storage-key', 'imports/k.csv']),
    { resource: 'contacts', method: 'previewImport', args: [{ audienceId: 'aud1', storage_key: 'imports/k.csv' }] });
  assert.deepEqual(await one(['emails', 'receiving', 'mark-read', 'r1']),
    { resource: 'emails.receiving', method: 'update', args: ['r1', { read: true }] });
  assert.deepEqual(await one(['emails', 'receiving', 'mark-read', 'r1', '--unread']),
    { resource: 'emails.receiving', method: 'update', args: ['r1', { read: false }] });
  assert.deepEqual(await one(['account', 'get']), { resource: 'account', method: 'get', args: [] });
});

test('emails list forwards --engagement, --campaign-scope and the created window', async () => {
  const c = await one(['emails', 'list', '--engagement', 'opened', '--campaign-scope', 'direct',
    '--created-after', '2026-01-01T00:00:00Z', '--created-before', '2026-02-01T00:00:00Z', '--limit', '5']);
  assert.deepEqual(c.args, [{ limit: 5, engagement: 'opened', campaign_scope: 'direct',
    created_after: '2026-01-01T00:00:00Z', created_before: '2026-02-01T00:00:00Z' }]);
});

test('campaigns update help notes the any-status rename; domains dns is marked deprecated', async () => {
  const upd = await cli(['campaigns', 'update', '--help']);
  assert.match(upd.out, /--name-only rename works in any status/);
  const dns = await cli(['domains', 'dns', '--help']);
  assert.match(dns.out, /\[deprecated\]/);
  assert.match(dns.out, /410 dns_setup_disabled/);
  // Still wired: the call goes through and the 410 is reported.
  const r = await cli(['domains', 'dns', 'detect', 'd1'], { data: null, error: { statusCode: 410, name: 'dns_setup_disabled', message: 'gone' } });
  assert.equal(r.exitCode, 1);
  assert.deepEqual(r.calls, [{ resource: 'domains', method: 'detectDns', args: ['d1'] }]);
});
