// 1.3.0: the sending capacity read (`reputation.get()`), the wider reputation
// detail on a 429 `reputation_limit_exceeded`, and `tracking_active` on a domain.
// (Tracking health `none` is covered in recovery.test.ts.)
import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  SendDart,
  type SendingCapacity, type SendingCapacityScope, type CapacityWindow, type NextStage,
  type ReputationDetail, type ReputationReason, type ReputationCause, type ReputationLiftedBy, type Domain,
} from '../src/index';

interface Captured { url: string; method: string }

function stub(status: number, body: unknown) {
  const calls: Captured[] = [];
  const fn = (async (url: string, init: any) => {
    calls.push({ url, method: init.method });
    return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
  }) as unknown as typeof fetch;
  return { calls, mb: new SendDart('mb_test', { baseUrl: 'https://api.test', fetch: fn, maxRetries: 0 }) };
}

const line = (c: Captured) => `${c.method} ${c.url.replace('https://api.test', '')}`;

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

test('reputation.get sends GET /reputation and parses the documented example fully', async () => {
  const { mb, calls } = stub(200, CAPACITY);
  const res = await mb.reputation.get();
  assert.equal(res.error, null);
  assert.deepEqual(calls.map(line), ['GET /reputation']);

  // Typed bindings: compile-time checks under `npm run typecheck:test`.
  const cap: SendingCapacity | null = res.data;
  assert.deepEqual(cap, CAPACITY);
  assert.equal(cap?.object, 'sending_capacity');
  assert.equal(cap?.support_email, 'support@senddart.com');

  const account: SendingCapacityScope | undefined = cap?.account;
  assert.equal(account?.scope, 'account');
  assert.equal(account?.status, 'healthy');
  assert.equal(account?.label, 'Warming up');
  assert.equal(account?.domain_id, undefined);
  const reason: ReputationReason | null | undefined = account?.reason;
  assert.equal(reason, 'warming_up');
  assert.equal(account?.cause, null);
  const stage: number | undefined = account?.stage;
  assert.equal(stage, 2);
  assert.equal(account?.max_stage, 4);
  const sending: boolean | undefined = account?.sending;
  assert.equal(sending, true);
  const hourly: CapacityWindow | undefined = account?.hourly;
  assert.deepEqual(hourly, { limit: 300, used: 25, remaining: 275, resets_at: '2026-11-18T09:12:40.000Z' });
  assert.equal(account?.daily.remaining, 1902);
  const next: NextStage | null | undefined = account?.next_stage;
  assert.equal(next?.stage, 3);
  assert.equal(next?.hourly_limit, 1000);
  assert.equal(next?.daily_limit, 10000);
  assert.deepEqual(next?.requires, { days_since_first_send: 7, accepted_emails: 2000 });
  assert.equal(next?.progress.accepted_emails, 1025);
  const liftedBy: ReputationLiftedBy | null | undefined = account?.lifted_by;
  assert.equal(liftedBy, 'next_stage');
  assert.match(account?.lifts_when ?? '', /^Stage 3 /);
  const firstSend: string | null | undefined = account?.first_send_at;
  assert.equal(firstSend, '2026-11-14T09:00:00.000Z');

  assert.equal(cap?.domains.length, 1);
  const dom: SendingCapacityScope | undefined = cap?.domains[0];
  assert.equal(dom?.scope, 'domain');
  assert.equal(dom?.domain_id, '4ef9a417-02e9-4d39-ad75-9611e0fcc33c');
  assert.equal(dom?.domain_name, 'example.com');
  assert.equal(dom?.domain_key, 'example.com');
  assert.equal(dom?.status, 'throttled');
  assert.equal(dom?.reason, 'complaint_throttle');
  const cause: ReputationCause | null | undefined = dom?.cause;
  assert.equal(cause, 'complaints');
  assert.equal(dom?.hourly.remaining, 0);
  assert.equal(dom?.next_stage, null);
  assert.equal(dom?.lifted_by, 'recovery');
});

test('reputation.get keeps no-limit windows (null) and unknown enum values', async () => {
  const unlimited = {
    ...CAPACITY,
    account: {
      ...CAPACITY.account, status: 'some_new_status', reason: 'some_new_reason', lifted_by: null, lifts_when: null, first_send_at: null,
      hourly: { limit: null, used: 0, remaining: null, resets_at: null },
    },
    domains: [],
  };
  const { mb } = stub(200, unlimited);
  const { data } = await mb.reputation.get();
  assert.deepEqual(data?.account.hourly, { limit: null, used: 0, remaining: null, resets_at: null });
  assert.equal(data?.account.status, 'some_new_status');
  assert.equal(data?.account.reason, 'some_new_reason');
  assert.equal(data?.account.lifted_by, null);
  assert.equal(data?.account.first_send_at, null);
  assert.deepEqual(data?.domains, []);
});

test('a 429 reputation_limit_exceeded exposes every 1.3.0 reputation field on the error', async () => {
  // The documented error body. `retryable: true` would be retried by default,
  // so retries are off here (maxRetries: 0 in stub).
  const reputation = {
    retryable: true, scope: 'tenant', status: 'throttled', reason: 'complaint_throttle', cause: 'complaints',
    stage: 2, max_stage: 4, hourly_limit: 25, daily_limit: 100, hourly_used: 25, daily_used: 60,
    requested: 1, limit_window: 'hourly', retry_at: '2026-11-18T14:05:02.000Z', next_stage: null,
    lifted_by: 'recovery',
    lifts_when: 'The limit lifts on its own once no spam complaint has come in for 24 hours and, at 1,000 or more emails a week, the 7-day complaint rate is under 0.05%.',
  };
  const { mb, calls } = stub(429, {
    statusCode: 429, name: 'reputation_limit_exceeded',
    message: 'Your account is limited to 25 recipients an hour and 100 a day because of a recent spam complaint.',
    reputation,
  });
  const res = await mb.emails.send({ from: 'a@x.com', to: 'b@y.com', subject: 'Hi', html: 'x' });
  assert.equal(calls.length, 1);
  assert.equal(res.error?.statusCode, 429);
  assert.equal(res.error?.name, 'reputation_limit_exceeded');
  const rep: ReputationDetail | undefined = res.error?.reputation;
  assert.deepEqual(rep, reputation);

  // Typed without a cast: these fail `typecheck:test` if a field goes missing.
  const reason: ReputationReason | undefined = rep?.reason;
  const cause: ReputationCause | null | undefined = rep?.cause;
  const stage: number | undefined = rep?.stage;
  const maxStage: number | undefined = rep?.max_stage;
  const requested: number | undefined = rep?.requested;
  const window: string | undefined = rep?.limit_window;
  const next: NextStage | null | undefined = rep?.next_stage;
  const liftedBy: ReputationLiftedBy | undefined = rep?.lifted_by;
  const liftsWhen: string | undefined = rep?.lifts_when;
  assert.equal(reason, 'complaint_throttle');
  assert.equal(cause, 'complaints');
  assert.equal(stage, 2);
  assert.equal(maxStage, 4);
  assert.equal(requested, 1);
  assert.equal(window, 'hourly');
  assert.equal(next, null);
  assert.equal(liftedBy, 'recovery');
  assert.match(liftsWhen ?? '', /^The limit lifts on its own/);
  // The 1.2.0 fields are unchanged.
  assert.equal(rep?.retryable, true);
  assert.equal(rep?.scope, 'tenant');
  assert.equal(rep?.hourly_used, 25);
  assert.equal(rep?.retry_at, '2026-11-18T14:05:02.000Z');
});

test('the reputation detail carries a next_stage object when the gate reports one', async () => {
  const nextStage = CAPACITY.account.next_stage;
  const { mb } = stub(429, {
    statusCode: 429, name: 'reputation_limit_exceeded', message: 'Warm-up capacity reached.',
    reputation: { retryable: false, scope: 'domain', reason: 'warming_up', cause: null, limit_window: 'daily', next_stage: nextStage, lifted_by: 'next_stage' },
  });
  const res = await mb.emails.send({ from: 'a@x.com', to: 'b@y.com', subject: 'Hi', html: 'x' });
  const next: NextStage | null | undefined = res.error?.reputation?.next_stage;
  assert.deepEqual(next, nextStage);
  assert.equal(next?.requires.days_since_first_send, 7);
  assert.equal(next?.progress.days_since_first_send, 4);
  assert.equal(res.error?.reputation?.cause, null);
});

test('a domain parses tracking_active', async () => {
  const domain = {
    object: 'domain', id: 'dom_1', name: 'example.com', status: 'verified', region: 'us-east-1',
    created_at: '2026-11-01T00:00:00.000Z', records: [], open_tracking: true, click_tracking: true,
    tracking_subdomain: 't', tracking_domain: 't.example.com', tracking_verified: true, tracking_active: true,
  };
  const { mb, calls } = stub(200, domain);
  const res = await mb.domains.get('dom_1');
  assert.equal(line(calls[0]), 'GET /domains/dom_1');
  const active: boolean | undefined = res.data?.tracking_active;
  assert.equal(active, true);

  const untracked: Pick<Domain, 'tracking_subdomain' | 'tracking_active'> = { tracking_subdomain: null, tracking_active: false };
  assert.equal(untracked.tracking_active, false);
  // Optional, so a server older than 1.3.0 still parses.
  const older: Pick<Domain, 'tracking_active'> = {};
  assert.equal(older.tracking_active, undefined);
});
