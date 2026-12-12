package com.senddart.resources;

import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.http.Query;
import com.senddart.requests.CreateInboxRequest;
import com.senddart.requests.ListInboxesParams;
import com.senddart.requests.UpdateInboxRequest;

/**
 * Shared inboxes — {@code senddart.inboxes()}, with {@code labels()},
 * {@code threads()}, {@code drafts()} and {@code agent()}.
 *
 * <p>An inbox is {@code { object: 'inbox', id, address, name, from_name,
 * view_mode, domain_id, domain, receiving ('forward' | 'ready' | 'pending' |
 * 'off'), forward_address, unread, drafts, last_received_at, created_at,
 * domain_status }} — {@code domain_status} is the domain's status (e.g.
 * {@code verified}) or {@code null}.
 * Lists are {@code { object: 'list', has_more, data }}. Reads need read scope,
 * changes write scope, and every send (reply, forward, draft send) a
 * full-access key (write AND send). Inbox-rule refusals are
 * {@code 422 validation_error} (404 {@code not_found}) carrying a
 * machine-readable {@code code} — read it with {@code e.get("code")}.
 */
public final class Inboxes extends Resource {
    private final InboxLabels labels;
    private final InboxThreads threads;
    private final InboxDrafts drafts;
    private final InboxAgent agent;

    public Inboxes(ApiClient api) {
        super(api);
        this.labels = new InboxLabels(api);
        this.threads = new InboxThreads(api);
        this.drafts = new InboxDrafts(api);
        this.agent = new InboxAgent(api);
    }

    /** An inbox's labels. */
    public InboxLabels labels() { return labels; }

    /** An inbox's conversations, their emails, and replies / forwards. */
    public InboxThreads threads() { return threads; }

    /** An inbox's unsent messages. */
    public InboxDrafts drafts() { return drafts; }

    /** An inbox's AI agent settings. */
    public InboxAgent agent() { return agent; }

    /**
     * Create an inbox. Answers 201 with the inbox. A workspace that is out of
     * inboxes gets the plan-limit error. {@code POST /inboxes}
     */
    public SendDartResponse create(CreateInboxRequest request) {
        return api.request("POST", "/inboxes", request);
    }

    /** The workspace's inboxes, newest first. {@code GET /inboxes} */
    public SendDartResponse list() { return list(null); }

    public SendDartResponse list(ListInboxesParams params) {
        Query q = new Query();
        if (params != null) params.applyTo(q);
        return api.request("GET", "/inboxes" + q);
    }

    /** {@code GET /inboxes/:id} */
    public SendDartResponse get(String id) {
        return api.request("GET", "/inboxes/" + api.pathSegment(id));
    }

    /**
     * File mail sent to the inbox's address that is not in it yet — mail from
     * before the inbox existed, and anything the live filing missed — into its
     * conversations. Answers {@code { object: 'inbox_import', inbox_id,
     * imported, more }}; each call files what fits in a few seconds, so call
     * again while {@code more} is true. Safe to repeat: mail already in the
     * inbox is skipped. {@code POST /inboxes/:id/import}
     */
    public SendDartResponse importMail(String id) {
        return api.request("POST", "/inboxes/" + api.pathSegment(id) + "/import");
    }

    /** Rename it, change its sender name or view. {@code PATCH /inboxes/:id} */
    public SendDartResponse update(String id, UpdateInboxRequest request) {
        return api.request("PATCH", "/inboxes/" + api.pathSegment(id), request);
    }

    /**
     * Delete the inbox with its threads, labels and drafts — the messages
     * themselves stay under Emails. Answers {@code { object: 'inbox', id,
     * deleted: true }}. {@code DELETE /inboxes/:id}
     */
    public SendDartResponse remove(String id) {
        return api.request("DELETE", "/inboxes/" + api.pathSegment(id));
    }
}
