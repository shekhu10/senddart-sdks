package com.senddart.resources;

import com.senddart.ListParams;
import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.http.Query;
import com.senddart.requests.AddInboxThreadLabelsRequest;
import com.senddart.requests.ForwardInboxThreadEmailRequest;
import com.senddart.requests.ListInboxThreadsParams;
import com.senddart.requests.ReplyInboxThreadEmailRequest;
import com.senddart.requests.SearchInboxThreadsParams;
import com.senddart.requests.SetInboxThreadLabelsRequest;
import com.senddart.requests.UpdateInboxThreadRequest;

/**
 * An inbox's conversations — {@code senddart.inboxes().threads()}.
 *
 * <p>A thread is {@code { object: 'inbox_thread', id, inbox_id, subject,
 * snippet, participants, folder, unread, assignee, messages, sent_only,
 * has_attachments, has_draft, labels, column, last_message_at, trashed_at }};
 * a thread email is {@code { object: 'inbox_email', id, inbox_id, thread_id,
 * direction ('in' | 'out'), source_id, stored, from, from_name, reply_to, to,
 * cc, bcc, subject, html, text, message_id, flagged, status, error,
 * attachments, created_at }}.
 *
 * <p>{@code reply} and {@code forward} send from the inbox address through
 * the normal send pipeline and answer {@code { object: 'email', id, inbox_id,
 * thread_id, suppressed }} — {@code suppressed} lists the recipients left out
 * because they are on the suppression list, and a forward adds
 * {@code skipped_attachments} naming original files it could not attach. They
 * need a full-access key and honour {@code Idempotency-Key}.
 */
public final class InboxThreads extends Resource {
    InboxThreads(ApiClient api) { super(api); }

    private String base(String inboxId) { return "/inboxes/" + api.pathSegment(inboxId) + "/threads"; }

    private String thread(String inboxId, String threadId) { return base(inboxId) + "/" + api.pathSegment(threadId); }

    /** The first page of the Inbox folder, most recently active first. {@code GET /inboxes/:id/threads} */
    public SendDartResponse list(String inboxId) { return list(inboxId, null); }

    /** One page of conversations; threads page forward with {@code after}. {@code GET /inboxes/:id/threads} */
    public SendDartResponse list(String inboxId, ListInboxThreadsParams params) {
        Query q = new Query();
        if (params != null) params.applyTo(q);
        return api.request("GET", base(inboxId) + q);
    }

    /**
     * Search conversations — across Inbox, Sent and Archive unless
     * {@code folder} is spam or trash. {@code GET /inboxes/:id/threads/search}
     */
    public SendDartResponse search(String inboxId, SearchInboxThreadsParams params) {
        Query q = new Query();
        if (params != null) params.applyTo(q);
        return api.request("GET", base(inboxId) + "/search" + q);
    }

    /** One conversation (its emails: {@link #listEmails}). {@code GET /inboxes/:id/threads/:threadId} */
    public SendDartResponse get(String inboxId, String threadId) {
        return api.request("GET", thread(inboxId, threadId));
    }

    /** File it, mark it read / unread, (un)assign it. Answers the thread. {@code PATCH /inboxes/:id/threads/:threadId} */
    public SendDartResponse update(String inboxId, String threadId, UpdateInboxThreadRequest request) {
        return api.request("PATCH", thread(inboxId, threadId), request);
    }

    /**
     * Move it to Trash; one already in Trash is removed for good. Answers
     * {@code { object: 'inbox_thread', id, inbox_id, deleted, folder }}.
     * {@code DELETE /inboxes/:id/threads/:threadId}
     */
    public SendDartResponse remove(String inboxId, String threadId) {
        return api.request("DELETE", thread(inboxId, threadId));
    }

    /** Add labels. Answers the thread. {@code POST /inboxes/:id/threads/:threadId/labels} */
    public SendDartResponse addLabels(String inboxId, String threadId, AddInboxThreadLabelsRequest request) {
        return api.request("POST", thread(inboxId, threadId) + "/labels", request);
    }

    /** Replace the thread's labels ({@code []} clears). Answers the thread. {@code PUT /inboxes/:id/threads/:threadId/labels} */
    public SendDartResponse setLabels(String inboxId, String threadId, SetInboxThreadLabelsRequest request) {
        return api.request("PUT", thread(inboxId, threadId) + "/labels", request);
    }

    /** Take one label off. Answers the thread. {@code DELETE /inboxes/:id/threads/:threadId/labels/:labelId} */
    public SendDartResponse removeLabel(String inboxId, String threadId, String labelId) {
        return api.request("DELETE", thread(inboxId, threadId) + "/labels/" + api.pathSegment(labelId));
    }

    /** The first page (up to 100) of the conversation's messages, oldest first. {@code GET /inboxes/:id/threads/:threadId/emails} */
    public SendDartResponse listEmails(String inboxId, String threadId) {
        return listEmails(inboxId, threadId, null);
    }

    /**
     * One page of the conversation's messages, oldest first: {@code limit} 1–100
     * (default 100). While {@code has_more} is true, call again with
     * {@code after} = the last email's {@code id}. Pages forward only; a
     * {@code before} is refused. {@code GET /inboxes/:id/threads/:threadId/emails}
     */
    public SendDartResponse listEmails(String inboxId, String threadId, ListParams params) {
        return api.request("GET", thread(inboxId, threadId) + "/emails" + paginate(params));
    }

    /** One message of the conversation. {@code GET /inboxes/:id/threads/:threadId/emails/:emailId} */
    public SendDartResponse getEmail(String inboxId, String threadId, String emailId) {
        return api.request("GET", thread(inboxId, threadId) + "/emails/" + api.pathSegment(emailId));
    }

    /** Reply to a message, threaded. {@code POST /inboxes/:id/threads/:threadId/emails/:emailId/reply} */
    public SendDartResponse reply(String inboxId, String threadId, String emailId, ReplyInboxThreadEmailRequest request) {
        return reply(inboxId, threadId, emailId, request, null);
    }

    /** {@link #reply} with an {@code Idempotency-Key}: a retry with the same key and body sends nothing. */
    public SendDartResponse reply(String inboxId, String threadId, String emailId, ReplyInboxThreadEmailRequest request, String idempotencyKey) {
        return api.request("POST", thread(inboxId, threadId) + "/emails/" + api.pathSegment(emailId) + "/reply", request, idempotencyKey);
    }

    /** Forward a message (quoted, with its stored files). {@code POST /inboxes/:id/threads/:threadId/emails/:emailId/forward} */
    public SendDartResponse forward(String inboxId, String threadId, String emailId, ForwardInboxThreadEmailRequest request) {
        return forward(inboxId, threadId, emailId, request, null);
    }

    /** {@link #forward} with an {@code Idempotency-Key}. */
    public SendDartResponse forward(String inboxId, String threadId, String emailId, ForwardInboxThreadEmailRequest request, String idempotencyKey) {
        return api.request("POST", thread(inboxId, threadId) + "/emails/" + api.pathSegment(emailId) + "/forward", request, idempotencyKey);
    }
}
