'use strict';

// 1.3.0: `reputation get` (GET /reputation, the sending capacity read), the
// wider reputation detail printed on a 429, and `tracking_active` on a domain.
const { test } = require('node:test');
const assert = require('node:assert/strict');

const { createContext, run } = require('../src/cli');

/** Fake SDK client: any resource.method(...args) is recorded and answers `response`. */
function mockClient(calls, response) {
  const recorder = (resource) => new Proxy({}, {
    get: (_t, method) => (...args) => { calls.push({ resource, method, args }); return Promise.resolve(response); },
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

/** Run argv on the REAL local senddart SDK with fetch answering `status` / `body`. */
async function real(argv, status, body, headers = {}) {
  const seen = [];
  const realFetch = global.fetch;
  global.fetch = async (url, init) => {
    seen.push(`${init.method} ${String(url).replace('https://api.test', '')}`);
    return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } });
  };
  let out = '';
  let err = '';
  try {
    const ctx = createContext({
      stdout: (s) => { out += s; },
      stderr: (s) => { err += s; },
      env: { SENDDART_API_KEY: 'mb_test', SENDDART_BASE_URL: 'https://api.test' },
    });
    const exitCode = await run(ctx, argv);
    return { seen, out, err, exitCode };
  } finally {
    global.fetch = realFetch;
  }
}

// The documented GET /reputation example.
const CAPACITY = {
  object: 'sending_capacity',
  account: {
    scope: 'account', status: 'healthy', stage: 2, max_stage: 4, first_send_at: '2026-11-14T09:00:00.000Z',
    label: 'Warming up',
    summary: 'Stage 2 of 4: 300 recipients an hour and 2,000 a day. Limits rise automatically as you send.',
    reason: 'warming_up', cause: null, sending: true,
    hourly: { limit: 300, used: 25, remaining: 275, resets_at: '2026-11-18T09:12:40.000Z' },
    daily: { limit: 2000, used: 98, remaining: 1902, resets_at: '2026-11-18T10:02:11.000Z' },
    next_stage: {
      stage: 3, hourly_limit: 1000, daily_limit: 10000,
      requires: { days_since_first_send: 7, accepted_emails: 2000 },
      progress: { days_since_first_send: 4, accepted_emails: 1025 },
    },
    lifted_by: 'next_stage',
    lifts_when: 'Stage 3 (1,000 recipients an hour and 10,000 a day) starts automatically once the sender is 7 days past its first send and has 2,000 accepted emails (now 4 days and 1,025).',
  },
  domains: [{
    domain_id: '4ef9a417-02e9-4d39-ad75-9611e0fcc33c', domain_name: 'example.com', domain_key: 'example.com',
    scope: 'domain', status: 'throttled', stage: 2, max_stage: 4, first_send_at: '2026-11-14T09:00:00.000Z',
    label: 'Limited',
    summary: 'Limited to 25 recipients an hour and 100 a day because of a recent spam complaint.',
    reason: 'complaint_throttle', cause: 'complaints', sending: true,
    hourly: { limit: 25, used: 25, remaining: 0, resets_at: '2026-11-18T09:12:40.000Z' },
    daily: { limit: 100, used: 98, remaining: 2, resets_at: '2026-11-18T10:02:11.000Z' },
    next_stage: null,
    lifted_by: 'recovery',
    lifts_when: 'The limit lifts on its own once no spam complaint has come in for 24 hours and, at 1,000 or more emails a week, the 7-day complaint rate is under 0.05%.',
  }],
  support_email: 'support@senddart.com',
};

test('reputation get calls reputation.get() with no arguments, like usage get', async () => {
  for (const group of ['reputation', 'usage']) {
    const r = await cli([group, 'get']);
    assert.equal(r.exitCode, 0, r.err);
    assert.deepEqual(r.calls, [{ resource: group, method: 'get', args: [] }]);
  }
});

test('reputation get prints the JSON exactly as usage get does (pretty, or compact with --json)', async () => {
  const response = { data: CAPACITY, error: null };
  for (const group of ['reputation', 'usage']) {
    const pretty = await cli([group, 'get'], response);
    assert.equal(pretty.out, `${JSON.stringify(CAPACITY, null, 2)}\n`);
    assert.equal(pretty.err, '');
    const compact = await cli([group, 'get', '--json'], response);
    assert.equal(compact.out, `${JSON.stringify(CAPACITY)}\n`);
  }
});

test('a bare `reputation` names its command; --help lists it', async () => {
  const bare = await cli(['reputation']);
  assert.equal(bare.exitCode, 1);
  assert.equal(JSON.parse(bare.err).message, 'Missing command. Available: get. Run `senddart reputation --help` for details.');
  const help = await cli(['--help']);
  assert.equal(help.exitCode, 0);
  assert.match(help.out, /\n {2}reputation +Show the account's and each domain's sending capacity\n/);
});

test('reputation get reaches GET /reputation on the real local SDK and prints the body', async () => {
  const r = await real(['reputation', 'get'], 200, CAPACITY);
  assert.equal(r.exitCode, 0, r.err);
  assert.deepEqual(r.seen, ['GET /reputation']);
  assert.deepEqual(JSON.parse(r.out), CAPACITY);
  assert.equal(r.out, `${JSON.stringify(CAPACITY, null, 2)}\n`);
});

test('a 429 reputation_limit_exceeded prints every 1.3.0 reputation field', async () => {
  const reputation = {
    retryable: false, scope: 'tenant', status: 'throttled', reason: 'complaint_throttle', cause: 'complaints',
    stage: 2, max_stage: 4, hourly_limit: 25, daily_limit: 100, hourly_used: 25, daily_used: 60,
    requested: 1, limit_window: 'hourly', retry_at: '2026-11-18T14:05:02.000Z', next_stage: null,
    lifted_by: 'recovery',
    lifts_when: 'The limit lifts on its own once no spam complaint has come in for 24 hours and, at 1,000 or more emails a week, the 7-day complaint rate is under 0.05%.',
  };
  const r = await real(['emails', 'send', '--from', 'a@x.com', '--to', 'b@y.com', '--subject', 'Hi', '--text', 'x', '--json'], 429, {
    statusCode: 429, name: 'reputation_limit_exceeded', message: 'Your account is limited to 25 recipients an hour.', reputation,
  });
  assert.equal(r.exitCode, 1);
  assert.equal(r.out, '');
  const error = JSON.parse(r.err);
  assert.equal(error.name, 'reputation_limit_exceeded');
  assert.deepEqual(error.reputation, reputation);
});

test('domains get prints tracking_active and tracking-health prints status none', async () => {
  const domain = { object: 'domain', id: 'dom_1', name: 'example.com', status: 'verified', tracking_subdomain: null, tracking_active: false };
  const got = await real(['domains', 'get', 'dom_1'], 200, domain);
  assert.equal(got.exitCode, 0, got.err);
  assert.equal(JSON.parse(got.out).tracking_active, false);

  const health = await real(['domains', 'tracking-health', 'dom_1'], 200, { custom_host: null, status: 'none', checked_at: '2026-11-27T00:00:00Z' });
  assert.equal(health.exitCode, 0, health.err);
  assert.deepEqual(health.seen, ['GET /domains/dom_1/tracking-health']);
  assert.equal(JSON.parse(health.out).status, 'none');
});
