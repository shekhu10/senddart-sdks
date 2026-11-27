// URL helpers shared by the resource classes.
import type { PaginationParams } from './types';

/**
 * What {@link seg} writes in place of an id it refuses. An encoded id can never
 * contain a NUL (`encodeURIComponent` writes it as `%00`), so one in a path
 * means exactly "built from a refused id": `HttpClient` answers such a path
 * with a `validation_error` result and makes no request.
 */
export const REFUSED_ID = '\u0000';

/**
 * Percent-encode one id for use as a path segment. An empty id, `.` and `..`
 * are refused: percent-encoding leaves them as they are and a URL parser then
 * collapses them, so `/audiences/aud_1/contacts/..` would address the audience
 * itself and an empty id the whole collection.
 */
export function seg(value: unknown): string {
  const s = String(value);
  return s === '' || s === '.' || s === '..' ? REFUSED_ID : encodeURIComponent(s);
}

/**
 * Tagged template that percent-encodes every interpolated segment, so an id
 * like `../api-keys` or `dom_x/../../admin` can't traverse the URL path and
 * forge a request to a different endpoint. Use for all id-bearing paths; the
 * static string parts (which contain the intended `/`) pass through verbatim.
 * An empty id, `.` and `..` are refused — see {@link seg}.
 */
export function p(strings: TemplateStringsArray, ...values: unknown[]): string {
  return strings.reduce(
    (acc, s, i) => acc + s + (i < values.length ? seg(values[i]) : ''),
    '',
  );
}

/** Append `limit`/`after`/`before` to a URLSearchParams, skipping absent ones. */
export function addPagination(q: URLSearchParams, params?: PaginationParams): URLSearchParams {
  if (params?.limit != null) q.set('limit', String(params.limit));
  if (params?.after != null) q.set('after', params.after);
  if (params?.before != null) q.set('before', params.before);
  return q;
}

/** Render a URLSearchParams as `?a=b`, or `''` when empty. */
export function qs(q: URLSearchParams): string {
  const s = q.toString();
  return s ? `?${s}` : '';
}

/** Build a `?limit=&after=&before=` query string from pagination params. */
export function paginate(params?: PaginationParams): string {
  return params ? qs(addPagination(new URLSearchParams(), params)) : '';
}

/**
 * Set each present key of `params` on `q`: arrays are sent comma-separated,
 * booleans and numbers as text. `undefined` and `null` are skipped.
 */
export function setAll(q: URLSearchParams, params: object | undefined, keys: readonly string[]): URLSearchParams {
  const src = (params ?? {}) as Record<string, unknown>;
  for (const k of keys) {
    const v = src[k];
    if (v == null) continue;
    q.set(k, Array.isArray(v) ? v.join(',') : String(v));
  }
  return q;
}
