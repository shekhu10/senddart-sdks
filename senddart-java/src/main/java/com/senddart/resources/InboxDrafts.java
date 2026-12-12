package com.senddart.resources;

import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.http.Query;
import com.senddart.requests.CreateInboxDraftRequest;
import com.senddart.requests.ListInboxDraftsParams;
import com.senddart.requests.UpdateInboxDraftRequest;

/**
 * An inbox's unsent messages — {@code senddart.inboxes().drafts()}. A draft is
 * {@code { object: 'inbox_draft', id, inbox_id, mode, thread_id, reply_to_id,
 * to, cc, bcc, subject, html, text, attachments, author, updated_at }}.
 */
public final class InboxDrafts extends Resource {
    InboxDrafts(ApiClient api) { super(api); }

    private String base(String inboxId) { return "/inboxes/" + api.pathSegment(inboxId) + "/drafts"; }

    /** Start a draft (or get the open answer to that message). Answers 201 with it. {@code POST /inboxes/:id/drafts} */
    public SendDartResponse create(String inboxId, CreateInboxDraftRequest request) {
        return api.request("POST", base(inboxId), request);
    }

    /** The inbox's drafts, most recently edited first. {@code GET /inboxes/:id/drafts} */
    public SendDartResponse list(String inboxId) { return list(inboxId, null); }

    public SendDartResponse list(String inboxId, ListInboxDraftsParams params) {
        Query q = new Query();
        if (params != null) params.applyTo(q);
        return api.request("GET", base(inboxId) + q);
    }

    /** {@code GET /inboxes/:id/drafts/:draftId} */
    public SendDartResponse get(String inboxId, String draftId) {
        return api.request("GET", base(inboxId) + "/" + api.pathSegment(draftId));
    }

    /** Change some of its content. Answers the draft. {@code PATCH /inboxes/:id/drafts/:draftId} */
    public SendDartResponse update(String inboxId, String draftId, UpdateInboxDraftRequest request) {
        return api.request("PATCH", base(inboxId) + "/" + api.pathSegment(draftId), request);
    }

    /** Discard it. Answers {@code { object: 'inbox_draft', id, inbox_id, deleted: true }}. {@code DELETE /inboxes/:id/drafts/:draftId} */
    public SendDartResponse remove(String inboxId, String draftId) {
        return api.request("DELETE", base(inboxId) + "/" + api.pathSegment(draftId));
    }

    /**
     * Send the draft from the inbox address, file it in its conversation and
     * remove the draft. Answers {@code { object: 'email', id, inbox_id,
     * thread_id, suppressed }} ({@code suppressed}: recipients left out because
     * they are on the suppression list; {@code skipped_attachments}, when
     * present: original files that could not be attached). Needs a full-access
     * key. {@code POST /inboxes/:id/drafts/:draftId/send}
     */
    public SendDartResponse send(String inboxId, String draftId) {
        return send(inboxId, draftId, null);
    }

    /** {@link #send(String, String)} with an {@code Idempotency-Key}: a retry never sends twice. */
    public SendDartResponse send(String inboxId, String draftId, String idempotencyKey) {
        return api.request("POST", base(inboxId) + "/" + api.pathSegment(draftId) + "/send", null, idempotencyKey);
    }
}
