'use strict';

// 1.2.0: --timeout / SENDDART_TIMEOUT_MS, `campaigns send --recipient-limit`,
// --idempotency-key on campaign and follow-up creation, `domains add
// --custom-tracking`, every failure as the JSON error object, and --yes on
// the destructive commands.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const os = require('node:os');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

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

/** Run the CLI on a mocked client; `created` records every client the CLI asked for. */
async function cli(argv, { env, createClient } = {}) {
  const calls = [];
  const created = [];
  let out = '';
  let err = '';
  const ctx = createContext({
    createClient: createClient || ((apiKey, options) => {
      created.push({ apiKey, options });
      return mockClient(calls, { data: { id: 'obj_1' }, error: null });
    }),
    stdout: (s) => { out += s; },
    stderr: (s) => { err += s; },
    env: env !== undefined ? env : { SENDDART_API_KEY: 'mb_test_key' },
  });
  const exitCode = await run(ctx, argv);
  return { calls, created, out, err, exitCode };
}

async function one(argv, options) {
  const r = await cli(argv, options);
  assert.equal(r.exitCode, 0, `stderr: ${r.err}`);
  assert.equal(r.calls.length, 1, JSON.stringify(r.calls));
  return r.calls[0];
}

/** The run must fail with exactly one JSON error object on stderr and nothing on stdout. */
function failure(r, name) {
  assert.equal(r.exitCode, 1, `expected a failure, stdout: ${r.out}`);
  assert.equal(r.out, '', 'stdout stays empty on failure');
  const error = JSON.parse(r.err);
  assert.deepEqual(Object.keys(error), ['statusCode', 'name', 'message']);
  assert.equal(error.name, name);
  assert.equal(typeof error.message, 'string');
  return error;
}

// ---- SD1: request timeout ----

test('--timeout and SENDDART_TIMEOUT_MS set the SDK timeout; the flag wins', async () => {
  let r = await cli(['emails', 'get', 'em_1', '--timeout', '120000']);
  assert.deepEqual(r.created[0].options, { timeoutMs: 120000 });

  r = await cli(['emails', 'get', 'em_1'], { env: { SENDDART_API_KEY: 'k', SENDDART_TIMEOUT_MS: '45000' } });
  assert.deepEqual(r.created[0].options, { timeoutMs: 45000 });

  r = await cli(['emails', 'get', 'em_1', '--timeout', '0', '--base-url', 'http://localhost:3000/api'],
    { env: { SENDDART_API_KEY: 'k', SENDDART_TIMEOUT_MS: '45000' } });
  assert.deepEqual(r.created[0].options, { baseUrl: 'http://localhost:3000/api', timeoutMs: 0 });

  // Neither set (or an empty variable): the SDK keeps its own 30s default.
  r = await cli(['emails', 'get', 'em_1'], { env: { SENDDART_API_KEY: 'k', SENDDART_TIMEOUT_MS: '' } });
  assert.deepEqual(r.created[0].options, {});

  const help = await cli(['emails', 'batch', '--help']);
  assert.match(help.out, /--timeout <ms>\s+request timeout in milliseconds/);
  assert.match((await cli(['--help'])).out, /SENDDART_TIMEOUT_MS/);
});

test('a timeout that is not a whole number of milliseconds is a usage error', async () => {
  for (const bad of ['abc', '-1', '1.5', ' ', '30s']) {
    const flag = await cli(['emails', 'get', 'em_1', '--timeout', bad]);
    assert.match(failure(flag, 'cli_error').message, /^--timeout must be a whole number of milliseconds/);
    assert.equal(flag.created.length, 0);

    const env = await cli(['emails', 'get', 'em_1'], { env: { SENDDART_API_KEY: 'k', SENDDART_TIMEOUT_MS: bad } });
    assert.match(failure(env, 'cli_error').message, /^SENDDART_TIMEOUT_MS must be a whole number of milliseconds/);
    assert.equal(env.created.length, 0);
  }
});

test('long-running commands outlive a short timeout on the real SDK; ordinary ones do not', async () => {
  // No mock client: the local senddart SDK, with a fetch that answers after
  // 60ms unless the request's own timeout aborts it first.
  const realFetch = global.fetch;
  global.fetch = (_url, init) => new Promise((resolve, reject) => {
    const timer = setTimeout(() => resolve(new Response('{"ok":true}', { status: 200 })), 60);
    if (init.signal) init.signal.addEventListener('abort', () => { clearTimeout(timer); reject(init.signal.reason); });
  });
  const runReal = async (argv) => {
    let out = '';
    let err = '';
    const ctx = createContext({
      stdout: (s) => { out += s; }, stderr: (s) => { err += s; },
      env: { SENDDART_API_KEY: 'mb_test', SENDDART_BASE_URL: 'https://api.test', SENDDART_TIMEOUT_MS: '15' },
    });
    return { exitCode: await run(ctx, argv), out, err };
  };
  try {
    const cut = await runReal(['domains', 'list']);
    assert.equal(cut.exitCode, 1);
    assert.equal(JSON.parse(cut.err).name, 'network_error');

    for (const argv of [
      ['emails', 'batch', '--data', '[{"from":"a@x.com","to":"b@y.com","subject":"s","text":"t"}]'],
      ['contacts', 'batch', '--domain', 'acme.com', '--data', '[{"email":"a@x.com"}]'],
      ['contacts', 'import-preview', 'aud_1', '--storage-key', 'k'],
      ['audiences', 'import-sheet', 'aud_1', '--url', 'https://docs.google.com/spreadsheets/d/x'],
      ['automations', 'ai', 'auto_1', '--prompt', 'welcome series'],
      ['segments', 'move', 'seg_1', '--destination-id', 'seg_2', '--all', '--yes'],
    ]) {
      const r = await runReal(argv);
      assert.equal(r.exitCode, 0, `${argv.join(' ')}: ${r.err}`);
    }
  } finally {
    global.fetch = realFetch;
  }
});

// ---- SD5 and the campaign idempotency keys ----

test('campaigns send --recipient-limit sends a manual batch', async () => {
  let c = await one(['campaigns', 'send', 'c1', '--recipient-limit', '500']);
  assert.deepEqual([c.resource, c.method, c.args], ['campaigns', 'send', ['c1', { recipient_limit: 500 }]]);

  c = await one(['campaigns', 'send', 'c1', '--recipient-limit', '250', '--scheduled-at', 'in 1 hour', '--schedule-timezone', 'Asia/Kolkata']);
  assert.deepEqual(c.args, ['c1', { scheduled_at: 'in 1 hour', schedule_timezone: 'Asia/Kolkata', recipient_limit: 250 }]);

  const bad = await cli(['campaigns', 'send', 'c1', '--recipient-limit', 'lots']);
  assert.match(failure(bad, 'cli_error').message, /--recipient-limit must be an integer/);
  assert.equal(bad.calls.length, 0);
});

test('campaigns create and followup-create forward --idempotency-key', async () => {
  const create = ['campaigns', 'create', '--domain', 'acme.com', '--from', 'Acme <hi@acme.com>', '--subject', 'Launch', '--html', '<p>hi</p>', '--send'];
  let c = await one([...create, '--idempotency-key', 'launch-2026-12']);
  assert.equal(c.method, 'create');
  assert.deepEqual(c.args, [
    { domain: 'acme.com', from: 'Acme <hi@acme.com>', subject: 'Launch', html: '<p>hi</p>', send: true },
    { idempotencyKey: 'launch-2026-12' },
  ]);
  // No key, no second argument: the call is what it always was.
  assert.equal((await one(create)).args.length, 1);

  const followup = ['campaigns', 'followup-create', 'c1', '--condition', 'opened', '--delay-days', '2', '--delay-hours', '0', '--html', '<p>again</p>'];
  c = await one([...followup, '--idempotency-key', 'c1-followup-1']);
  assert.equal(c.method, 'createFollowup');
  assert.deepEqual(c.args, [
    'c1', { condition: 'opened', delay_days: 2, delay_hours: 0, html: '<p>again</p>' }, { idempotencyKey: 'c1-followup-1' },
  ]);
  assert.equal((await one(followup)).args.length, 2);

  for (const cmd of ['create', 'followup-create']) {
    // Help text wraps at 80 columns, so any run of spaces may be a line break.
    assert.match((await cli(['campaigns', cmd, '--help'])).out, /--idempotency-key <key>\s+idempotency\s+key\s+for\s+safe\s+retries\s+\(1-255\s+characters\)/);
  }
  // The follow-up update is a PATCH the API does not de-duplicate: no such flag there.
  assert.doesNotMatch((await cli(['campaigns', 'followup-update', '--help'])).out, /--idempotency-key/);
});

test('--idempotency-key on campaigns send, campaigns continue and events send', async () => {
  let c = await one(['campaigns', 'send', 'c1', '--recipient-limit', '500', '--idempotency-key', 'c1-batch-3']);
  assert.deepEqual([c.method, c.args], ['send', ['c1', { recipient_limit: 500 }, { idempotencyKey: 'c1-batch-3' }]]);
  // A key with no other flag keeps the empty payload where it was.
  c = await one(['campaigns', 'send', 'c1', '--idempotency-key', 'c1-send']);
  assert.deepEqual(c.args, ['c1', undefined, { idempotencyKey: 'c1-send' }]);
  c = await one(['campaigns', 'continue', 'c1', '--idempotency-key', 'c1-continue-1']);
  assert.deepEqual([c.method, c.args], ['continueSending', ['c1', { idempotencyKey: 'c1-continue-1' }]]);
  const event = ['events', 'send', '--domain', 'acme.com', '--name', 'signup.completed', '--email', 'a@acme.com'];
  c = await one([...event, '--idempotency-key', 'evt-1']);
  assert.deepEqual([c.resource, c.method, c.args],
    ['events', 'send', [{ name: 'signup.completed', domain: 'acme.com', email: 'a@acme.com' }, { idempotencyKey: 'evt-1' }]]);

  // Without the flag each call is exactly what it was before.
  assert.deepEqual((await one(['campaigns', 'send', 'c1'])).args, ['c1', undefined]);
  assert.deepEqual((await one(['campaigns', 'continue', 'c1'])).args, ['c1']);
  assert.equal((await one(event)).args.length, 1);

  for (const argv of [['campaigns', 'send'], ['campaigns', 'continue'], ['events', 'send']]) {
    assert.match((await cli([...argv, '--help'])).out, /--idempotency-key <key>\s+idempotency\s+key\s+for\s+safe\s+retries\s+\(1-255\s+characters\)/,
      argv.join(' '));
  }
  // Recording an event definition is not de-duplicated by the API: no such flag there.
  assert.doesNotMatch((await cli(['events', 'create', '--help'])).out, /--idempotency-key/);
});

test('inboxes threads emails pages with --limit / --after', async () => {
  let c = await one(['inboxes', 'threads', 'emails', 'inb_1', 'thr_1', '--limit', '50', '--after', 'msg_9']);
  assert.deepEqual([c.resource, c.method, c.args], ['inboxes.threads', 'listEmails', ['inb_1', 'thr_1', { limit: 50, after: 'msg_9' }]]);
  c = await one(['inboxes', 'threads', 'emails', 'inb_1', 'thr_1', '--after', 'msg_9']);
  assert.deepEqual(c.args, ['inb_1', 'thr_1', { after: 'msg_9' }]);
  assert.deepEqual((await one(['inboxes', 'threads', 'emails', 'inb_1', 'thr_1'])).args, ['inb_1', 'thr_1']);
  failure(await cli(['inboxes', 'threads', 'emails', 'inb_1', 'thr_1', '--limit', 'many']), 'cli_error');
});

// ---- SD18 ----

test('domains add maps --custom-tracking / --no-custom-tracking', async () => {
  let c = await one(['domains', 'add', 'acme.com', '--tracking-subdomain', 'email', '--custom-tracking']);
  assert.deepEqual([c.method, c.args], ['create', [{ name: 'acme.com', custom_tracking: true, tracking_subdomain: 'email' }]]);
  c = await one(['domains', 'add', 'acme.com', '--no-custom-tracking']);
  assert.deepEqual(c.args, [{ name: 'acme.com', custom_tracking: false }]);
  c = await one(['domains', 'add', 'acme.com']);
  assert.deepEqual(c.args, [{ name: 'acme.com' }], 'unset: the field is not sent');
});

// ---- SD19: every failure is the JSON error object ----

test('usage errors are the JSON error object, not a plain line', async () => {
  const cases = [
    [['emails', 'send'], /required option '--to <address>' not specified/],
    [['emails', 'get'], /missing required argument 'id'/],
    [['emails', 'get', 'em_1', '--nope'], /unknown option '--nope'/],
    [['bogus'], /unknown command 'bogus'/],
    [['emails', 'bogus'], /unknown command 'bogus'/],
    [['campaigns', 'send', 'c1', '--recipient-limit'], /argument missing/],
  ];
  for (const [argv, message] of cases) {
    const r = await cli(argv);
    const error = failure(r, 'cli_error');
    assert.equal(error.statusCode, null);
    assert.match(error.message, message, argv.join(' '));
    assert.doesNotMatch(error.message, /^error: /);
    assert.equal(r.calls.length, 0);
  }
  // --json keeps its meaning for these too: one compact line.
  const compact = await cli(['emails', 'get', '--json']);
  assert.equal(compact.err, `${JSON.stringify({ statusCode: null, name: 'cli_error', message: "missing required argument 'id'" })}\n`);
});

test('an unexpected exception is reported as JSON and never escapes run()', async () => {
  const boom = () => { throw new TypeError('socket pool exploded'); };
  // Thrown while building the client…
  let r = await cli(['emails', 'get', 'em_1'], { createClient: boom });
  assert.deepEqual(failure(r, 'unexpected_error'), { statusCode: null, name: 'unexpected_error', message: 'socket pool exploded' });

  // …thrown by the SDK call itself, and rejected asynchronously.
  for (const get of [boom, () => Promise.reject(new Error('socket pool exploded'))]) {
    r = await cli(['emails', 'get', 'em_1', '--json'], { createClient: () => ({ emails: { get } }) });
    assert.equal(r.err, `${JSON.stringify({ statusCode: null, name: 'unexpected_error', message: 'socket pool exploded' })}\n`);
    assert.equal(r.exitCode, 1);
  }

  // A file the CLI cannot write is one of these, not a bare ENOENT line.
  const missingDir = path.join(os.tmpdir(), 'senddart-cli-no-such-dir', 'records.csv');
  r = await cli(['domains', 'records-csv', 'dom_1', '--output', missingDir],
    { createClient: () => ({ domains: { recordsCsv: async () => ({ data: 'Type,Host\r\n', error: null }) } }) });
  assert.match(failure(r, 'unexpected_error').message, /ENOENT/);
});

test('the installed binary exits 1 with a JSON error on stderr for a missing flag', () => {
  const bin = path.join(__dirname, '..', 'bin', 'senddart.js');
  const r = spawnSync(process.execPath, [bin, 'emails', 'send', '--json'], { encoding: 'utf8', env: { ...process.env, SENDDART_API_KEY: 'mb_test' } });
  assert.equal(r.status, 1);
  assert.equal(r.stdout, '');
  assert.deepEqual(JSON.parse(r.stderr), { statusCode: null, name: 'cli_error', message: "required option '--to <address>' not specified" });
});

test('a command group run on its own is a cli_error naming its commands; --help still prints help', async () => {
  let error = failure(await cli(['emails']), 'cli_error');
  assert.equal(error.statusCode, null);
  assert.equal(error.message, 'Missing command. Available: send, batch, get, list, update, cancel, sources, metrics, share, '
    + 'attachments, attachment, receiving. Run `senddart emails --help` for details.');

  error = failure(await cli([]), 'cli_error');
  assert.match(error.message, /^Missing command\. Available: emails, domains, contacts, .*, inboxes, suppressions, usage, reputation\. Run `senddart --help` for details\.$/);

  // A nested group names its own commands and its own help.
  error = failure(await cli(['inboxes', 'threads']), 'cli_error');
  assert.match(error.message, /^Missing command\. Available: list, search, get, .*\. Run `senddart inboxes threads --help` for details\.$/);

  // Nothing is resolved or sent, even with no API key.
  const bare = await cli(['campaigns'], { env: {} });
  failure(bare, 'cli_error');
  assert.equal(bare.created.length, 0);

  for (const argv of [['emails', '--help'], ['--help'], ['inboxes', 'threads', '--help']]) {
    const r = await cli(argv);
    assert.equal(r.exitCode, 0, argv.join(' '));
    assert.match(r.out, /^Usage: senddart/, argv.join(' '));
    assert.equal(r.err, '', argv.join(' '));
  }
});

// ---- SD19: destructive commands need --yes ----

const DESTRUCTIVE = [
  { argv: ['domains', 'delete', 'dom_1'], says: /delete domain dom_1/, call: ['domains', 'remove', ['dom_1']] },
  { argv: ['inboxes', 'delete', 'inb_1'], says: /delete inbox inb_1 with its threads, labels and drafts/, call: ['inboxes', 'remove', ['inb_1']] },
  { argv: ['audiences', 'delete', 'aud_1'], says: /delete audience aud_1 and every contact in it/, call: ['audiences', 'remove', ['aud_1']] },
  { argv: ['api-keys', 'delete', 'key_1'], says: /revoke API key key_1/, call: ['apiKeys', 'remove', ['key_1']] },
  { argv: ['suppressions', 'delete', 'ada@example.com'], says: /remove ada@example\.com from the suppression list/, call: ['suppressions', 'remove', ['ada@example.com']] },
  { argv: ['segments', 'move', 'seg_1', '--destination-id', 'seg_2', '--all'], says: /move every contact in segment seg_1 to segment seg_2/,
    call: ['segments', 'move', ['seg_1', { destination_id: 'seg_2', all: true }]] },
  { argv: ['campaigns', 'remove-bounced-contacts', 'c1', 'v'.repeat(64)], says: /delete every contact that bounced on campaign c1/,
    call: ['campaigns', 'removeBouncedContacts', ['c1', { version: 'v'.repeat(64) }]] },
];

test('destructive commands refuse to run without --yes and say what they would do', async () => {
  for (const { argv, says } of DESTRUCTIVE) {
    // No API key either: the refusal comes before anything is resolved or sent.
    const r = await cli(argv, { env: {} });
    const error = failure(r, 'confirmation_required');
    assert.equal(error.statusCode, null);
    assert.match(error.message, says, argv.join(' '));
    assert.match(error.message, /Nothing was changed\. Re-run with --yes to confirm\.$/);
    assert.equal(r.calls.length, 0, `${argv.join(' ')} must not reach the SDK`);
    assert.equal(r.created.length, 0);

    const compact = await cli([...argv, '--json']);
    assert.equal(compact.err, `${JSON.stringify(error)}\n`);
    assert.equal(compact.calls.length, 0);
  }
});

test('destructive commands run with --yes', async () => {
  for (const { argv, call } of DESTRUCTIVE) {
    const c = await one([...argv, '--yes']);
    assert.deepEqual([c.resource, c.method, c.args], call, argv.join(' '));
    assert.match((await cli([...argv.slice(0, 2), '--help'])).out, /--yes\s+confirm this destructive action/);
  }
});

test('segments move needs --yes only for a real bulk move', async () => {
  const preview = await one(['segments', 'move', 'seg_1', '--destination-id', 'seg_2', '--all', '--preview']);
  assert.deepEqual(preview.args, ['seg_1', { destination_id: 'seg_2', all: true, preview: true }]);
  const single = await one(['segments', 'move', 'seg_1', '--destination-id', 'seg_2', '--contact-id', 'con_1']);
  assert.deepEqual(single.args, ['seg_1', { destination_id: 'seg_2', contact_id: 'con_1' }]);
  // Contradictory flags are still the usage error they were, with or without --yes.
  const both = await cli(['segments', 'move', 'seg_1', '--destination-id', 'seg_2', '--all', '--contact-id', 'con_1']);
  assert.match(failure(both, 'cli_error').message, /exactly one of --contact-id or --all/);
});

test('commands outside the destructive set take no --yes and run as before', async () => {
  const c = await one(['templates', 'delete', 'tmpl_1']);
  assert.deepEqual([c.resource, c.method, c.args], ['templates', 'remove', ['tmpl_1']]);
  assert.match(failure(await cli(['templates', 'delete', 'tmpl_1', '--yes']), 'cli_error').message, /unknown option '--yes'/);
});

// ---- SD12, through the real SDK ----

test('an id of "..", "." or "" is refused by the SDK before any request', async () => {
  const seen = [];
  const realFetch = global.fetch;
  global.fetch = async (url, init) => {
    seen.push(`${init.method} ${url}`);
    return new Response('{"ok":true}', { status: 200 });
  };
  try {
    for (const argv of [
      ['domains', 'delete', '..', '--yes'],
      ['audiences', 'delete', '.', '--yes'],
      ['emails', 'get', ''],
      ['inboxes', 'labels', 'delete', 'inb_1', '..'],
    ]) {
      let err = '';
      const ctx = createContext({ stdout: () => {}, stderr: (s) => { err += s; }, env: { SENDDART_API_KEY: 'mb_test', SENDDART_BASE_URL: 'https://api.test' } });
      assert.equal(await run(ctx, argv), 1, argv.join(' '));
      const error = JSON.parse(err);
      assert.equal(error.name, 'validation_error');
      assert.equal(error.statusCode, 0);
    }
  } finally {
    global.fetch = realFetch;
  }
  assert.deepEqual(seen, []);
});

// ---- webhook test / replay failures ----

test('a failed webhook test or replay prints the webhook_delivery_failed error and exits 1', async () => {
  const realFetch = global.fetch;
  const answers = {
    'https://api.test/webhooks/7/test': {
      statusCode: 422, name: 'webhook_delivery_failed', message: 'Your endpoint answered HTTP 500. The test event was not delivered.',
      object: 'webhook_test', id: '7', ok: false, status: 500, error: 'HTTP 500', delivered: false,
    },
    'https://api.test/webhooks/7/events/msg_1/replay': {
      statusCode: 422, name: 'webhook_delivery_failed', message: 'The replay was not delivered.',
      object: 'webhook_event_replay', id: 'msg_1', delivered: false, attempt: { id: '91', status: 'failed' }, event: { id: 'msg_1' },
    },
    'https://api.test/webhooks/8/test': { statusCode: 422, name: 'validation_error', message: 'This endpoint is disabled. Enable it, then send a test.' },
  };
  global.fetch = async (url) => new Response(JSON.stringify(answers[url]), { status: 422 });
  const runReal = async (argv) => {
    let out = '';
    let err = '';
    const ctx = createContext({
      stdout: (s) => { out += s; }, stderr: (s) => { err += s; },
      env: { SENDDART_API_KEY: 'mb_test', SENDDART_BASE_URL: 'https://api.test' },
    });
    return { exitCode: await run(ctx, argv), out, err };
  };
  try {
    for (const [argv, url] of [
      [['webhooks', 'test', '7'], 'https://api.test/webhooks/7/test'],
      [['webhooks', 'replay-event', '7', 'msg_1'], 'https://api.test/webhooks/7/events/msg_1/replay'],
      [['webhooks', 'test', '8'], 'https://api.test/webhooks/8/test'],
    ]) {
      const r = await runReal(argv);
      assert.equal(r.exitCode, 1, argv.join(' '));
      assert.equal(r.out, '', 'nothing on stdout');
      assert.deepEqual(JSON.parse(r.err), answers[url], 'the whole API error, name and delivery fields intact');
    }
  } finally {
    global.fetch = realFetch;
  }
});

// ---- local attachment limit and template filters ----

test('emails send refuses more than 3 MB of local --attachment files and points at --attachment-url', async () => {
  const fs = require('node:fs');
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'senddart-cli-att-'));
  const limit = 3 * 1024 * 1024;
  const at = (name, bytes) => { const f = path.join(dir, name); fs.writeFileSync(f, Buffer.alloc(bytes)); return f; };
  const send = ['emails', 'send', '--from', 'hi@acme.com', '--to', 'a@x.com', '--subject', 's', '--text', 't'];
  try {
    // Exactly the limit is fine, hosted files ride along regardless of size.
    const c = await one([...send, '--attachment', at('exact.bin', limit), '--attachment-url', 'https://cdn.acme.com/big.pdf']);
    assert.equal(c.args[0].attachments.length, 2);

    for (const files of [[at('one-too-many.bin', limit + 1)], [at('a.bin', 2 * 1024 * 1024), at('b.bin', 2 * 1024 * 1024)]]) {
      const r = await cli([...send, ...files.flatMap((f) => ['--attachment', f])]);
      const error = failure(r, 'cli_error');
      assert.match(error.message, /limited to 3 MB per message in all/);
      assert.match(error.message, /--attachment-url/);
      assert.equal(r.calls.length, 0, 'nothing is sent');
    }
    assert.match((await cli(['emails', 'send', '--help'])).out, /up\s+to\s+3\s+MB\s+of\s+local\s+files\s+in\s+all/);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('templates list forwards --search and --status', async () => {
  let c = await one(['templates', 'list', '--search', 'welcome', '--status', 'published', '--limit', '10']);
  assert.deepEqual([c.resource, c.method, c.args], ['templates', 'list', [{ limit: 10, search: 'welcome', status: 'published' }]]);
  c = await one(['templates', 'list']);
  assert.deepEqual(c.args, [{}], 'unset filters are not sent');
});

test('inbox reply, forward and draft create apply the same 3 MB local-attachment limit', async () => {
  const fs = require('node:fs');
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'senddart-cli-inbox-att-'));
  const limit = 3 * 1024 * 1024;
  const at = (name, bytes) => { const f = path.join(dir, name); fs.writeFileSync(f, Buffer.alloc(bytes)); return f; };
  const exact = at('exact.bin', limit);
  const over = at('over.bin', limit + 1);
  const half = at('half.bin', 2 * 1024 * 1024);
  const commands = [
    { argv: ['inboxes', 'threads', 'reply', 'inb_1', 'thr_1', 'm1', '--text', 'see file'], urls: true },
    { argv: ['inboxes', 'threads', 'forward', 'inb_1', 'thr_1', 'm1', '--to', 'a@x.com'], urls: true },
    { argv: ['inboxes', 'drafts', 'create', 'inb_1', '--text', 'draft'], urls: false },
  ];
  try {
    for (const { argv, urls } of commands) {
      const name = argv.slice(0, 3).join(' ');
      const ok = await one([...argv, '--attachment', exact]);
      const body = ok.args[ok.args.length - (argv[1] === 'drafts' ? 1 : 2)];
      assert.equal(body.attachments.length, 1, name);

      for (const files of [[over], [half, half]]) {
        const r = await cli([...argv, ...files.flatMap((f) => ['--attachment', f])]);
        const error = failure(r, 'cli_error');
        assert.match(error.message, /limited to 3 MB per message in all/, name);
        assert.match(error.message, urls ? /pass --attachment-url <url> instead/ : /Drafts take inline files only: host larger files and link to them/, name);
        assert.equal(r.calls.length, 0, `${name}: nothing is sent`);
      }
      const help = (await cli([...argv.slice(0, 3), '--help'])).out;
      assert.match(help, /up\s+to\s+3\s+MB\s+of\s+local\s+files\s+in\s+all/, `${name} help`);
      assert.equal(/--attachment-url <url>/.test(help), urls, `${name}: --attachment-url only where the API takes hosted files`);
    }

    // Hosted files go to reply/forward as { filename, path }, alongside local ones.
    const fwd = await one(['inboxes', 'threads', 'forward', 'inb_1', 'thr_1', 'm1', '--to', 'a@x.com',
      '--attachment', exact, '--attachment-url', 'https://cdn.acme.com/files/big.pdf']);
    assert.deepEqual(fwd.args[3].attachments[1], { filename: 'big.pdf', path: 'https://cdn.acme.com/files/big.pdf' });
    const bad = await cli(['inboxes', 'threads', 'reply', 'inb_1', 'thr_1', 'm1', '--text', 'x', '--attachment-url', 'not a url']);
    assert.match(failure(bad, 'cli_error').message, /Invalid URL for --attachment-url/);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

// ---- inboxes import ----

test('inboxes import calls once; --all keeps calling while more and prints the total', async () => {
  const c = await one(['inboxes', 'import', 'inb_1']);
  assert.deepEqual([c.resource, c.method, c.args], ['inboxes', 'import', ['inb_1']]);

  const pages = [
    { object: 'inbox_import', inbox_id: 'inb_1', imported: 200, more: true },
    { object: 'inbox_import', inbox_id: 'inb_1', imported: 150, more: true },
    { object: 'inbox_import', inbox_id: 'inb_1', imported: 7, more: false },
  ];
  let n = 0;
  const all = await cli(['inboxes', 'import', 'inb_1', '--all', '--json'], {
    createClient: () => ({ inboxes: { import: async (id) => { assert.equal(id, 'inb_1'); return { data: pages[n++], error: null }; } } }),
  });
  assert.equal(all.exitCode, 0, all.err);
  assert.equal(n, 3);
  assert.deepEqual(JSON.parse(all.out), { object: 'inbox_import', inbox_id: 'inb_1', imported: 357, more: false });

  // An error part way stops the loop and is reported like any other (exit 1).
  let m = 0;
  const broken = await cli(['inboxes', 'import', 'inb_1', '--all'], {
    createClient: () => ({ inboxes: { import: async () => (m++ === 0
      ? { data: pages[0], error: null }
      : { data: null, error: { statusCode: 503, name: 'service_unavailable', message: 'try again' } }) } }),
  });
  assert.equal(m, 2);
  assert.equal(failure(broken, 'service_unavailable').statusCode, 503);

  // A server that never stops saying `more` cannot loop forever.
  let k = 0;
  const endless = await cli(['inboxes', 'import', 'inb_1', '--all', '--json'], {
    createClient: () => ({ inboxes: { import: async () => { k += 1; return { data: pages[0], error: null }; } } }),
  });
  assert.equal(endless.exitCode, 0);
  assert.equal(k, 1000);
  assert.equal(JSON.parse(endless.out).more, true, 'the cap reports honestly that mail is left');
});

test('inboxes import reaches the real SDK route', async () => {
  const realFetch = global.fetch;
  const seen = [];
  global.fetch = async (url, init) => {
    seen.push(`${init.method} ${url}`);
    return new Response(JSON.stringify({ object: 'inbox_import', inbox_id: '12', imported: 3, more: false }), { status: 200 });
  };
  try {
    let out = '';
    const ctx = createContext({ stdout: (s) => { out += s; }, stderr: () => {}, env: { SENDDART_API_KEY: 'mb_test', SENDDART_BASE_URL: 'https://api.test' } });
    assert.equal(await run(ctx, ['inboxes', 'import', '12', '--all', '--json']), 0);
    assert.deepEqual(JSON.parse(out), { object: 'inbox_import', inbox_id: '12', imported: 3, more: false });
  } finally {
    global.fetch = realFetch;
  }
  assert.deepEqual(seen, ['POST https://api.test/inboxes/12/import']);
});

// ---- automations --allow-partial and contact --domain ----

test('automations update --allow-partial; contact segment and topic commands take --domain', async () => {
  let c = await one(['automations', 'update', 'a1', '--status', 'enabled', '--allow-partial']);
  assert.deepEqual([c.method, c.args], ['update', ['a1', { status: 'enabled', allow_partial: true }]]);
  c = await one(['automations', 'update', 'a1', '--status', 'enabled']);
  assert.deepEqual(c.args, ['a1', { status: 'enabled' }], 'unset: not sent');

  const d = ['--domain', 'acme.com'];
  const cases = [
    [['contacts', 'segments', 'ada@x.com', ...d, '--limit', '5'], 'listSegments', ['ada@x.com', { limit: 5, domain: 'acme.com' }]],
    [['contacts', 'topics', 'ada@x.com', ...d], 'getTopics', ['ada@x.com', { domain: 'acme.com' }]],
    [['contacts', 'add-to-segment', 'ada@x.com', 'seg_1', ...d], 'addToSegment', ['ada@x.com', 'seg_1', { domain: 'acme.com' }]],
    [['contacts', 'remove-from-segment', 'ada@x.com', 'seg_1', ...d], 'removeFromSegment', ['ada@x.com', 'seg_1', { domain: 'acme.com' }]],
    [['contacts', 'set-topics', 'ada@x.com', '--topics', '[{"id":"t1","subscription":"opt_out"}]', ...d], 'updateTopics',
      ['ada@x.com', { topics: [{ id: 't1', subscription: 'opt_out' }], domain: 'acme.com' }]],
    // Without --domain each call is exactly what it was.
    [['contacts', 'add-to-segment', 'c1', 'seg_1'], 'addToSegment', ['c1', 'seg_1']],
    [['contacts', 'remove-from-segment', 'c1', 'seg_1'], 'removeFromSegment', ['c1', 'seg_1']],
    [['contacts', 'set-topics', 'c1', '--topics', '[]'], 'updateTopics', ['c1', { topics: [] }]],
  ];
  for (const [argv, method, args] of cases) {
    c = await one(argv);
    assert.deepEqual([c.resource, c.method, c.args], ['contacts', method, args], argv.join(' '));
  }
});
