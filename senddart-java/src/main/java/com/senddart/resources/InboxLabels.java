package com.senddart.resources;

import com.senddart.ListParams;
import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.requests.CreateInboxLabelRequest;
import com.senddart.requests.UpdateInboxLabelRequest;

/**
 * An inbox's labels — {@code senddart.inboxes().labels()}. A label is
 * {@code { object: 'inbox_label', id, inbox_id, name, color, threads }}
 * ({@code threads} = how many threads carry it).
 */
public final class InboxLabels extends Resource {
    InboxLabels(ApiClient api) { super(api); }

    /** Answers 201 with the label. {@code POST /inboxes/:id/labels} */
    public SendDartResponse create(String inboxId, CreateInboxLabelRequest request) {
        return api.request("POST", "/inboxes/" + api.pathSegment(inboxId) + "/labels", request);
    }

    /** Every label of the inbox, by name. {@code GET /inboxes/:id/labels} */
    public SendDartResponse list(String inboxId) { return list(inboxId, null); }

    public SendDartResponse list(String inboxId, ListParams params) {
        return api.request("GET", "/inboxes/" + api.pathSegment(inboxId) + "/labels" + paginate(params));
    }

    /** {@code PATCH /inboxes/:id/labels/:labelId} */
    public SendDartResponse update(String inboxId, String labelId, UpdateInboxLabelRequest request) {
        return api.request("PATCH", "/inboxes/" + api.pathSegment(inboxId) + "/labels/" + api.pathSegment(labelId), request);
    }

    /**
     * Delete the label; it comes off every thread and the threads stay.
     * Answers {@code { object: 'inbox_label', id, inbox_id, deleted: true }}.
     * {@code DELETE /inboxes/:id/labels/:labelId}
     */
    public SendDartResponse remove(String inboxId, String labelId) {
        return api.request("DELETE", "/inboxes/" + api.pathSegment(inboxId) + "/labels/" + api.pathSegment(labelId));
    }
}
