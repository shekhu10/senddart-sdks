package com.senddart.resources;

import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.http.Query;
import com.senddart.requests.BatchAddSuppressionsRequest;
import com.senddart.requests.BatchRemoveSuppressionsRequest;
import com.senddart.requests.CreateSuppressionRequest;
import com.senddart.requests.ListSuppressionsParams;

/**
 * The suppression list — {@code senddart.suppressions()}: addresses SendDart
 * will not send to. A suppression is {@code { object: 'suppression', id (a
 * number, as text), email, origin ('bounce' | 'complaint' | 'manual' |
 * 'unsubscribe'), domain (null when account-wide, else the sending domain),
 * created_at }}. Changes raise the {@code suppression.added} /
 * {@code suppression.removed} webhooks. Writes need write scope.
 */
public final class Suppressions extends Resource {
    public Suppressions(ApiClient api) { super(api); }

    /**
     * Add one address (origin {@code manual}). Answers the suppression — 201
     * when added, 200 when it was already listed. {@code POST /suppressions}
     */
    public SendDartResponse create(CreateSuppressionRequest request) {
        return api.request("POST", "/suppressions", request);
    }

    /** The suppression list, newest first (first page). {@code GET /suppressions} */
    public SendDartResponse list() { return list(null); }

    /** The suppression list, newest first, paged and filtered. {@code GET /suppressions} */
    public SendDartResponse list(ListSuppressionsParams params) {
        Query q = new Query();
        if (params != null) params.applyTo(q);
        return api.request("GET", "/suppressions" + q);
    }

    /**
     * One suppression, by its id or by address (the account-wide row first).
     * {@code GET /suppressions/:id_or_email}
     */
    public SendDartResponse get(String idOrEmail) {
        return api.request("GET", "/suppressions/" + api.pathSegment(idOrEmail));
    }

    /**
     * Remove a suppression. By address it removes every row for that address
     * (account-wide and per sending domain). Answers
     * {@code { object: 'suppression', id, email, deleted: true }}.
     * {@code DELETE /suppressions/:id_or_email}
     */
    public SendDartResponse remove(String idOrEmail) {
        return api.request("DELETE", "/suppressions/" + api.pathSegment(idOrEmail));
    }

    /**
     * Add up to 1,000 addresses. Answers {@code { object: 'list', data:
     * [suppression], skipped: [{ email, reason }] }} — reason is
     * {@code invalid}, {@code duplicate} or {@code already_listed}.
     * {@code POST /suppressions/batch/add}
     */
    public SendDartResponse batchAdd(BatchAddSuppressionsRequest request) {
        return api.request("POST", "/suppressions/batch/add", request);
    }

    /**
     * Remove up to 1,000 suppressions by id and/or address. Answers
     * {@code { object: 'list', data: [removed suppression] }}.
     * {@code POST /suppressions/batch/remove}
     */
    public SendDartResponse batchRemove(BatchRemoveSuppressionsRequest request) {
        return api.request("POST", "/suppressions/batch/remove", request);
    }
}
