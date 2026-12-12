package com.senddart.resources;

import com.senddart.ListParams;
import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.requests.CreateTemplateRequest;
import com.senddart.http.Query;
import com.senddart.requests.DuplicateTemplateRequest;
import com.senddart.requests.ListTemplatesParams;
import com.senddart.requests.UpdateTemplateRequest;

import java.util.Collections;

/**
 * Templates — {@code senddart.templates()}.
 *
 * <p>Every {@code /templates/:id} route accepts either the template UUID
 * <em>or</em> its {@code alias}; no other resource does. New templates start
 * as a {@code draft} and sends always use the published snapshot, so call
 * {@link #publish(String)} before referencing one from a send.
 */
public final class Templates extends Resource {
    public Templates(ApiClient api) { super(api); }

    /** Returns the slim ack {@code { object: 'template', id }}. {@code POST /templates} */
    public SendDartResponse create(CreateTemplateRequest request) {
        return api.request("POST", "/templates", request);
    }

    /**
     * Retrieve by id OR alias. The template carries {@code folder_id} (or
     * {@code null}) and {@code created_by} (or {@code null}).
     * {@code GET /templates/:id}
     */
    public SendDartResponse get(String id) {
        return api.request("GET", "/templates/" + api.pathSegment(id));
    }

    /**
     * List templates. This route always applies a limit — with no pagination
     * params you get the first 20. Items use a reduced shape (no
     * {@code object}, {@code from}, {@code text} or {@code variables}); fetch
     * one with {@link #get(String)} for the full object. Each row carries
     * {@code folder_id} (or {@code null}). {@code GET /templates}
     */
    public SendDartResponse list() { return list((ListParams) null); }

    public SendDartResponse list(ListParams params) {
        return api.request("GET", "/templates" + paginate(params));
    }

    /**
     * List templates in one folder ({@code folderId}), or in no folder
     * ({@code ListTemplatesParams.FOLDER_ROOT}), optionally narrowed by
     * {@code search} and {@code status}. {@code GET /templates?folder_id=&search=&status=}
     */
    public SendDartResponse list(ListTemplatesParams params) {
        Query q = new Query();
        if (params != null) params.applyTo(q);
        return api.request("GET", "/templates" + q);
    }

    /** Returns the slim ack. {@code PATCH /templates/:id} */
    public SendDartResponse update(String id, UpdateTemplateRequest request) {
        return api.request("PATCH", "/templates/" + api.pathSegment(id), request);
    }

    /** Duplicate a template. {@code POST /templates/:id/duplicate} */
    public SendDartResponse duplicate(String id) {
        return api.request("POST", "/templates/" + api.pathSegment(id) + "/duplicate", Collections.emptyMap());
    }

    public SendDartResponse duplicate(String id, DuplicateTemplateRequest request) {
        return api.request("POST", "/templates/" + api.pathSegment(id) + "/duplicate", request);
    }

    /** Publish a template (make its latest draft live). {@code POST /templates/:id/publish} */
    public SendDartResponse publish(String id) {
        return api.request("POST", "/templates/" + api.pathSegment(id) + "/publish");
    }

    /** {@code DELETE /templates/:id} */
    public SendDartResponse remove(String id) {
        return api.request("DELETE", "/templates/" + api.pathSegment(id));
    }
}
