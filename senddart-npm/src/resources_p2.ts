// 1.1.0 phase-2 resources: `mb.suppressions` and `mb.usage`; 1.3.0 adds `mb.reputation`.
import type { HttpClient } from './client';
import type { ListResponse, Result } from './types';
import type {
  Suppression, ListSuppressionsParams, CreateSuppressionOptions, BatchAddSuppressionsOptions,
  BatchRemoveSuppressionsOptions, SuppressionBatchAddResult, SuppressionBatchRemoveResult,
  SuppressionRemoved, Usage, SendingCapacity,
} from './types_p2';
import { addPagination, p, qs, setAll } from './query';

/**
 * The suppression list — addresses SendDart will not send to. Writes need a
 * full-access key and raise `suppression.added` / `suppression.removed`.
 */
export class Suppressions {
  constructor(private readonly http: HttpClient) {}
  /**
   * Add one address (origin `manual`). Idempotent: an address already listed
   * answers 200 with the row that is there (201 when it is new). POST /suppressions
   */
  create(payload: CreateSuppressionOptions): Promise<Result<Suppression>> {
    return this.http.request('POST', '/suppressions', payload);
  }
  /**
   * The list, newest first. Cursor pagination by suppression id, plus
   * `origin`, `search` and a `created_after` / `created_before` window.
   * GET /suppressions
   */
  list(params?: ListSuppressionsParams): Promise<Result<ListResponse<Suppression>>> {
    const q = setAll(addPagination(new URLSearchParams(), params), params, ['origin', 'search', 'created_after', 'created_before']);
    return this.http.request('GET', `/suppressions${qs(q)}`);
  }
  /**
   * One suppression, by its id or by address (the account-wide row first).
   * GET /suppressions/:id_or_email
   */
  get(idOrEmail: string): Promise<Result<Suppression>> {
    return this.http.request('GET', p`/suppressions/${idOrEmail}`);
  }
  /**
   * Remove a suppression. By address, every row for it goes (account-wide and
   * per sending domain). DELETE /suppressions/:id_or_email
   */
  remove(idOrEmail: string): Promise<Result<SuppressionRemoved>> {
    return this.http.request('DELETE', p`/suppressions/${idOrEmail}`);
  }
  /**
   * Add up to 1,000 addresses. `skipped` says why any address was not added
   * (`invalid`, `duplicate`, `already_listed`). POST /suppressions/batch/add
   */
  batchAdd(payload: BatchAddSuppressionsOptions): Promise<Result<SuppressionBatchAddResult>> {
    return this.http.request('POST', '/suppressions/batch/add', payload);
  }
  /** Remove up to 1,000 suppressions by `ids` and/or `emails`. POST /suppressions/batch/remove */
  batchRemove(payload: BatchRemoveSuppressionsOptions): Promise<Result<SuppressionBatchRemoveResult>> {
    return this.http.request('POST', '/suppressions/batch/remove', payload);
  }
}

/** Account usage — `mb.usage`. */
export class UsageResource {
  constructor(private readonly http: HttpClient) {}
  /** The account's meters and limits (`limit: null` = unlimited). GET /usage (read scope) */
  get(): Promise<Result<Usage>> {
    return this.http.request('GET', '/usage');
  }
}

/** Sending capacity (warm-up stage, throttles, hourly/daily windows) — `mb.reputation`. */
export class ReputationResource {
  constructor(private readonly http: HttpClient) {}
  /**
   * How much the account and each sending domain may send now, why, and what
   * lifts the limit (`limit: null` = no limit). GET /reputation (read scope)
   */
  get(): Promise<Result<SendingCapacity>> {
    return this.http.request('GET', '/reputation');
  }
}
