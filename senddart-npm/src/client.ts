import type { SendDartError, Result, RequestOptions, ResponseHeaders } from './types';
import { REFUSED_ID } from './query';

export const DEFAULT_BASE_URL = 'https://www.senddart.com/api';

/** Keep in sync with package.json "version". */
export const VERSION = '1.2.0';
export const USER_AGENT = `senddart-node/${VERSION}`;

/**
 * Max length of an `Idempotency-Key` accepted by the API (1–255 characters
 * after trimming — the storage column width). A longer or empty key is
 * rejected with `400 invalid_idempotency_key`.
 */
export const IDEMPOTENCY_KEY_MAX_LENGTH = 255;

export interface ClientConfig {
  baseUrl?: string;
  /** Override the fetch implementation (e.g. for tests or older runtimes). */
  fetch?: typeof fetch;
  /**
   * Per-request timeout in milliseconds. Default 30000 (30s). 0 disables it.
   * The long-running routes wait at least their own floor whatever this says
   * (see {@link timeoutMsFor}); a larger value here is always kept.
   */
  timeoutMs?: number;
  /**
   * Max automatic retries on a rate-limit (429) or service-unavailable (503)
   * response when no partial/uncertain work is reported. A 429 is retried only
   * for `rate_limit_exceeded` (or a `reputation_limit_exceeded` the response
   * marks retryable) — never for a quota error. Generic 503 writes
   * need send idempotency or a documented pre-application rejection. Honors `Retry-After`,
   * else exponential backoff; a `Retry-After` over 30s is not waited out — the
   * error is returned with `retry_after` set. Default 2 (→ up to 3 attempts). 0 disables retries.
   */
  maxRetries?: number;
}

const DEFAULT_TIMEOUT_MS = 30_000;
const DEFAULT_MAX_RETRIES = 2;
/** The longest the client sleeps before a retry. A longer `Retry-After` is the caller's to schedule. */
const MAX_RETRY_WAIT_MS = 30_000;
const RETRYABLE_STATUS = new Set([429, 503]);
const PRE_APPLICATION_ERRORS = new Set(['service_unavailable', 'sending_service_unavailable',
  'sending_configuration_unavailable', 'contacts_busy', 'contacts_timeout']);

/**
 * Writes the server deduplicates by Idempotency-Key (one answer per key for
 * 24h): POST /emails, /emails/batch, received-email reply/forward, /campaigns,
 * campaign test, follow-up create, send and continue, /events/send, inbox
 * reply/forward and inbox draft send. A generic 503 on a write is retried only
 * for these, and only when a non-blank Idempotency-Key was sent. POST /events
 * (an event definition) is not one of them.
 */
const KEYED_SEND_PATH = /^\/(?:emails(?:\/batch|\/receiving\/[^/]+\/(?:reply|forward))?|campaigns(?:\/[^/]+\/(?:test|followups|send|continue))?|events\/send|inboxes\/[^/]+\/(?:drafts\/[^/]+\/send|threads\/[^/]+\/emails\/[^/]+\/(?:reply|forward)))$/;

/**
 * Routes whose server-side budget is longer than the 30s default, with the
 * shortest time (ms) the client waits on them. Giving up earlier abandons work
 * the server is still doing — and a batch abandoned mid-request cannot tell
 * what was already sent. POST only; matched on the path without its query.
 */
const TIMEOUT_FLOORS_MS: ReadonlyArray<readonly [RegExp, number]> = [
  [/^\/emails\/batch$/, 120_000],
  [/^\/(?:audiences\/[^/]+\/)?contacts\/batch$/, 120_000],
  [/^\/audiences\/[^/]+\/contacts\/import(?:\/preview)?$/, 300_000],
  [/^\/audiences\/[^/]+\/contacts\/import-sheet$/, 120_000],
  [/^\/automations\/[^/]+\/ai$/, 120_000],
  [/^\/segments\/[^/]+\/move$/, 300_000],
];

/**
 * The timeout (ms) one request really uses: the configured `timeoutMs`, raised
 * to the route's floor on a long-running route. A disabled timeout (`<= 0`)
 * stays disabled, and a configured value above the floor is kept.
 */
export function timeoutMsFor(method: string, path: string, timeoutMs: number): number {
  if (timeoutMs <= 0 || method !== 'POST') return timeoutMs;
  const bare = path.split('?')[0];
  const floor = TIMEOUT_FLOORS_MS.find(([route]) => route.test(bare));
  return floor ? Math.max(timeoutMs, floor[1]) : timeoutMs;
}

function retryAllowed(status: number, body: unknown, method: string, path: string, key?: string): boolean {
  const error = body && typeof body === 'object' ? body as Record<string, unknown> : {};
  if ((typeof error.id === 'string' && error.id.length > 0)
    || (typeof error.sent_count === 'number' && error.sent_count > 0)
    || (Array.isArray(error.sent) && error.sent.length > 0)
    || (Array.isArray(error.reserved) && error.reserved.length > 0)
    || error.name === 'batch_incomplete') return false;
  if (status === 429) {
    // Only a throttle clears by waiting. Every other 429 is a quota
    // (daily/monthly sends, contacts, automations, AI credits, active keys)
    // that stays refused until the plan, the period or the account changes —
    // retrying it only delays the answer and spends the caller's rate limit.
    if (error.name === 'rate_limit_exceeded') return true;
    const reputation = error.reputation as { retryable?: unknown } | null | undefined;
    return error.name === 'reputation_limit_exceeded' && reputation?.retryable === true;
  }
  if (method === 'GET' || method === 'HEAD') return true;
  return PRE_APPLICATION_ERRORS.has(String(error.name)) || (method === 'POST' && !!key?.trim()
    && KEYED_SEND_PATH.test(path));
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * A response's Retry-After (delta-seconds or HTTP-date) in seconds, or `null`
 * when absent or unreadable. Not capped: this is the value reported on the
 * error, and a reputation gate can legitimately ask for an hour.
 */
function retryAfterOf(res: Response): number | null {
  const h = (res as { headers?: { get?: (name: string) => string | null } }).headers;
  const header = typeof h?.get === 'function' ? h.get('retry-after') : null;
  if (!header) return null;
  const secs = Number(header);
  if (Number.isFinite(secs)) return Math.max(0, secs);
  const when = Date.parse(header);
  if (!Number.isNaN(when)) return Math.max(0, Math.ceil((when - Date.now()) / 1000));
  return null;
}

/**
 * Copy a response's headers into a plain object with lower-cased names (the
 * shape Resend's Node SDK returns). `null` when the response carries no
 * readable headers (e.g. a hand-rolled `fetch` stub).
 */
function headersOf(res: Response): ResponseHeaders | null {
  const h = (res as { headers?: Headers }).headers;
  if (!h || typeof h.forEach !== 'function') return null;
  const out: ResponseHeaders = {};
  h.forEach((value, name) => { out[name.toLowerCase()] = value; });
  return out;
}

/** Decode a response body as JSON, falling back to the raw text. */
function parseBody(text: string): unknown {
  if (!text) return null;
  try { return JSON.parse(text); } catch { return text; }
}

/**
 * Normalize an error response into {@link SendDartError}.
 *
 * The API's envelope is `{ statusCode, name, message }`, but some errors carry
 * additive fields — `limit` on plan/quota rejections, `reputation` on
 * reputation gates, `sent`/`sent_count` on a partial batch failure — which are
 * preserved verbatim. One non-envelope shape also exists: the CSRF gate answers
 * `{"error":"csrf_failed"|"csrf_origin"}`. A Bearer request never trips it, but
 * the `error` string is lifted into `name` anyway so any such body can still be
 * branched on rather than collapsing to `application_error`.
 *
 * `sent_count` falls back to `sent.length` when the body names the emails that
 * went out but omits the count, so a caller deciding what NOT to resend never
 * has to compute it. It stays absent on errors that carry no `sent` list.
 *
 * `retry_after` is the response's `Retry-After` in seconds, when it sent one.
 *
 * An `error` field that sits beside a real `name` is data, not the name — a
 * `webhook_delivery_failed` reports why the delivery failed there — so it is
 * kept like any other additive field.
 */
function toError(parsed: unknown, status: number, retryAfter: number | null = null): SendDartError {
  const body = (parsed && typeof parsed === 'object' ? parsed : {}) as Record<string, unknown>;
  const { statusCode, name, message, error, ...rest } = body;
  const sent = rest.sent;
  if (Array.isArray(sent) && typeof rest.sent_count !== 'number') {
    rest.sent_count = sent.length;
  }
  return {
    ...rest,
    ...(typeof name === 'string' && error !== undefined ? { error } : {}),
    ...(retryAfter != null ? { retry_after: retryAfter } : {}),
    // Trust the transport status; `statusCode` in the body always mirrors it.
    statusCode: status,
    name: typeof name === 'string' ? name : typeof error === 'string' ? error : 'application_error',
    message: typeof message === 'string' ? message : `Request failed with status ${status}`,
  };
}

/** The answer for a path built from a refused id (see `seg` in ./query). Nothing is sent. */
function refusedId(): { data: null; error: SendDartError; headers: null } {
  return {
    data: null,
    error: { statusCode: 0, name: 'validation_error', message: 'SendDart: an id used in the request path cannot be empty, "." or "..".' },
    headers: null,
  };
}

export class HttpClient {
  private readonly apiKey: string;
  private readonly baseUrl: string;
  private readonly fetchImpl: typeof fetch;
  private readonly timeoutMs: number;
  private readonly maxRetries: number;

  constructor(apiKey: string, config: ClientConfig = {}) {
    if (!apiKey || typeof apiKey !== 'string') {
      throw new Error('SendDart: an API key is required, e.g. new SendDart("mb_...").');
    }
    this.apiKey = apiKey;
    this.baseUrl = (config.baseUrl ?? DEFAULT_BASE_URL).replace(/\/$/, '');
    const f = config.fetch ?? (globalThis.fetch as typeof fetch | undefined);
    if (!f) {
      throw new Error('SendDart: no global fetch available. Use Node 18+ or pass { fetch } in the options.');
    }
    this.fetchImpl = f;
    this.timeoutMs = config.timeoutMs ?? DEFAULT_TIMEOUT_MS;
    if (!Number.isFinite(this.timeoutMs) || !Number.isFinite(config.maxRetries ?? DEFAULT_MAX_RETRIES)) {
      throw new RangeError('SendDart: timeoutMs and maxRetries must be finite numbers.');
    }
    this.maxRetries = Math.max(0, Math.floor(config.maxRetries ?? DEFAULT_MAX_RETRIES));
  }

  /** Issue the fetch with a timeout, retrying only 429/503 (Retry-After aware). */
  private async send(path: string, init: RequestInit, raw = false): Promise<{status: number; ok: boolean; body: string | ArrayBuffer; headers: ResponseHeaders | null; retryAfter: number | null}> {
    const timeoutMs = timeoutMsFor(init.method!, path, this.timeoutMs);
    for (let attempt = 0; ; attempt++) {
      const signal = timeoutMs > 0 ? AbortSignal.timeout(timeoutMs) : undefined;
      const res = await this.fetchImpl(`${this.baseUrl}${path}`, { ...init, signal, redirect: 'manual' });
      // Consume every response under the same attempt's timeout. This closes
      // retry bodies and keeps body-read failures inside the Result boundary.
      const body = raw && res.ok ? await res.arrayBuffer() : await res.text();
      const key = (init.headers as Record<string, string>)['Idempotency-Key'];
      const retryAfter = retryAfterOf(res);
      const wait = retryAfter != null ? retryAfter * 1000 : Math.min(MAX_RETRY_WAIT_MS, 500 * 2 ** attempt);
      // A wait the server sets beyond the cap is not slept on and not cut short
      // (a retry sent early is refused again): the error goes back to the
      // caller with `retry_after`, to schedule as it sees fit.
      if (!RETRYABLE_STATUS.has(res.status) || attempt >= this.maxRetries
        || !retryAllowed(res.status, parseBody(String(body)), init.method!, path, key)
        || wait > MAX_RETRY_WAIT_MS) {
        return { status: res.status, ok: res.ok, body, headers: headersOf(res), retryAfter };
      }
      await sleep(wait);
    }
  }

  async request<T>(method: string, path: string, body?: unknown, options: RequestOptions = {}): Promise<Result<T>> {
    if (path.includes(REFUSED_ID)) return refusedId();
    const headers: Record<string, string> = {
      Authorization: `Bearer ${this.apiKey}`,
      'Content-Type': 'application/json',
      'User-Agent': USER_AGENT,
    };
    if (options.idempotencyKey) headers['Idempotency-Key'] = options.idempotencyKey;

    let res: Awaited<ReturnType<HttpClient['send']>>;
    try {
      res = await this.send(path, {
        method,
        headers,
        body: body === undefined ? undefined : JSON.stringify(body),
      });
    } catch (err) {
      return { data: null, error: { statusCode: 0, name: 'network_error', message: (err as Error).message }, headers: null };
    }

    const parsed = parseBody(res.body as string);
    if (!res.ok) return { data: null, error: toError(parsed, res.status, res.retryAfter), headers: res.headers };
    return { data: parsed as T, error: null, headers: res.headers };
  }

  /**
   * Like `request`, but for endpoints that return plain text rather than JSON
   * (e.g. a domain's DNS records as CSV). Errors are still the JSON envelope.
   */
  async requestText(method: string, path: string): Promise<Result<string>> {
    if (path.includes(REFUSED_ID)) return refusedId();
    const headers: Record<string, string> = {
      Authorization: `Bearer ${this.apiKey}`,
      'User-Agent': USER_AGENT,
    };

    let res: Awaited<ReturnType<HttpClient['send']>>;
    try {
      res = await this.send(path, { method, headers });
    } catch (err) {
      return { data: null, error: { statusCode: 0, name: 'network_error', message: (err as Error).message }, headers: null };
    }

    const text = res.body as string;
    if (!res.ok) return { data: null, error: toError(parseBody(text), res.status, res.retryAfter), headers: res.headers };
    return { data: text, error: null, headers: res.headers };
  }

  /**
   * Like `request`, but for endpoints that stream raw binary bytes (e.g. a
   * received-email attachment download). On success returns the response body
   * as an ArrayBuffer; on error parses the JSON error body like `request`.
   */
  async requestRaw(method: string, path: string, options: RequestOptions = {}): Promise<Result<ArrayBuffer>> {
    if (path.includes(REFUSED_ID)) return refusedId();
    const headers: Record<string, string> = {
      Authorization: `Bearer ${this.apiKey}`,
      'User-Agent': USER_AGENT,
    };
    if (options.idempotencyKey) headers['Idempotency-Key'] = options.idempotencyKey;

    let res: Awaited<ReturnType<HttpClient['send']>>;
    try {
      res = await this.send(path, { method, headers }, true);
    } catch (err) {
      return { data: null, error: { statusCode: 0, name: 'network_error', message: (err as Error).message }, headers: null };
    }

    if (!res.ok) return { data: null, error: toError(parseBody(res.body as string), res.status, res.retryAfter), headers: res.headers };
    return { data: res.body as ArrayBuffer, error: null, headers: res.headers };
  }
}
