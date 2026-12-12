package com.senddart.resources;

import com.senddart.ListParams;
import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.requests.CreateApiKeyRequest;
import com.senddart.requests.UpdateApiKeyRequest;

/**
 * API keys — {@code senddart.apiKeys()}.
 *
 * <p>Listing needs any key that can read. Creating, updating and revoking need
 * a <strong>full-access</strong> key (or a dashboard session): a sending-only
 * key is refused with {@code 401 restricted_api_key}, so a leaked sending key
 * cannot mint itself a wider one. A full-access key already holds every scope,
 * so letting it manage keys escalates nothing.
 *
 * <p>{@code token} on a listed key is only the 8-character display prefix; the
 * full secret is returned once, by {@link #create(CreateApiKeyRequest)}.
 */
public final class ApiKeys extends Resource {
    public ApiKeys(ApiClient api) { super(api); }

    /**
     * List non-revoked keys. With no pagination params the route skips paging
     * and answers with all of them — capped at <strong>1,000</strong> rows,
     * with {@code has_more} true if that ceiling bites. Each key carries
     * {@code total_uses} and {@code created_by} (or {@code null}).
     * {@code GET /api-keys}
     */
    public SendDartResponse list() { return list(null); }

    public SendDartResponse list(ListParams params) {
        return api.request("GET", "/api-keys" + paginate(params));
    }

    /**
     * Create a key. Answers 201 {@code { id, object: 'api_key', token,
     * domain_id, domain_ids }} — {@code token} is the full secret, shown only
     * here. Over the hourly create cap it is {@code 429 rate_limit_exceeded};
     * over the active-key cap {@code 429 max_active_keys}.
     * {@code POST /api-keys}
     */
    public SendDartResponse create(CreateApiKeyRequest request) {
        return api.request("POST", "/api-keys", request);
    }

    /**
     * Rename a key, change its permission or its domain restriction. Answers
     * the updated {@code api_key} (same shape as a listed key).
     * {@code PATCH /api-keys/:id}
     */
    public SendDartResponse update(String id, UpdateApiKeyRequest request) {
        return api.request("PATCH", "/api-keys/" + api.pathSegment(id), request);
    }

    /**
     * Revoke a key; it stops authenticating at once. Answers
     * {@code { object: 'api_key', id, deleted: true }}. {@code DELETE /api-keys/:id}
     */
    public SendDartResponse remove(String id) {
        return api.request("DELETE", "/api-keys/" + api.pathSegment(id));
    }
}
