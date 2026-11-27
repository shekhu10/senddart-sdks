namespace SendDart;

// Shared inboxes. Reads need read scope, changes write scope, and every send
// (thread reply / forward, draft send) a full-access key (write AND send).
// Inbox-rule refusals are 422 validation_error (or 404 not_found) carrying a
// machine-readable `code` in SendDartException.Extra.
public partial interface ISendDart
{
    // ---- Inboxes ----

    /// <summary>Create an inbox. POST /inboxes</summary>
    Task<Inbox> InboxCreateAsync(InboxCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>The workspace's inboxes, newest first. GET /inboxes</summary>
    Task<ListResponse<Inbox>> InboxListAsync(InboxListOptions? options = null, CancellationToken cancellationToken = default);

    /// <summary>GET /inboxes/:id</summary>
    Task<Inbox> InboxRetrieveAsync(string inboxId, CancellationToken cancellationToken = default);

    /// <summary>Rename it, change its sender name or view. PATCH /inboxes/:id</summary>
    Task<Inbox> InboxUpdateAsync(string inboxId, InboxUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>
    /// Delete the inbox with its threads, labels and drafts; the messages stay
    /// under Emails. DELETE /inboxes/:id
    /// </summary>
    Task<RemovedResponse> InboxDeleteAsync(string inboxId, CancellationToken cancellationToken = default);

    /// <summary>
    /// File mail sent to the inbox's address that is not in it yet (mail from
    /// before the inbox existed, anything the live filing missed) into its
    /// conversations. Each call files what fits in a few seconds; call again
    /// while <see cref="InboxImportResult.More"/> is true. Safe to repeat: mail
    /// already in the inbox is skipped. Needs a full-access key.
    /// POST /inboxes/:id/import
    /// </summary>
    Task<InboxImportResult> InboxImportAsync(string inboxId, CancellationToken cancellationToken = default);

    // ---- Labels ----

    /// <summary>POST /inboxes/:id/labels</summary>
    Task<InboxLabel> InboxLabelCreateAsync(string inboxId, InboxLabelCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Every label of the inbox, with its thread count. GET /inboxes/:id/labels</summary>
    Task<ListResponse<InboxLabel>> InboxLabelListAsync(string inboxId, PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>PATCH /inboxes/:id/labels/:label_id</summary>
    Task<InboxLabel> InboxLabelUpdateAsync(string inboxId, string labelId, InboxLabelUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Delete the label; it comes off every thread. DELETE /inboxes/:id/labels/:label_id</summary>
    Task<InboxItemDeleted> InboxLabelDeleteAsync(string inboxId, string labelId, CancellationToken cancellationToken = default);

    // ---- Threads ----

    /// <summary>One page of conversations, most recently active first. GET /inboxes/:id/threads</summary>
    Task<ListResponse<InboxThread>> InboxThreadListAsync(string inboxId, InboxThreadListOptions? options = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Search conversations — across Inbox, Sent and Archive unless the folder
    /// is spam or trash. GET /inboxes/:id/threads/search
    /// </summary>
    Task<ListResponse<InboxThread>> InboxThreadSearchAsync(string inboxId, InboxThreadSearchOptions options, CancellationToken cancellationToken = default);

    /// <summary>GET /inboxes/:id/threads/:thread_id</summary>
    Task<InboxThread> InboxThreadRetrieveAsync(string inboxId, string threadId, CancellationToken cancellationToken = default);

    /// <summary>File it, mark it read / unread, (un)assign it. PATCH /inboxes/:id/threads/:thread_id</summary>
    Task<InboxThread> InboxThreadUpdateAsync(string inboxId, string threadId, InboxThreadUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>
    /// Move it to Trash (<c>Deleted</c> false); one already in Trash is removed
    /// for good (<c>Deleted</c> true). DELETE /inboxes/:id/threads/:thread_id
    /// </summary>
    Task<InboxThreadDeleted> InboxThreadDeleteAsync(string inboxId, string threadId, CancellationToken cancellationToken = default);

    /// <summary>Add labels; answers the thread. POST /inboxes/:id/threads/:thread_id/labels</summary>
    Task<InboxThread> InboxThreadAddLabelsAsync(string inboxId, string threadId, InboxThreadAddLabelsOptions options, CancellationToken cancellationToken = default);

    /// <summary>Replace the thread's labels (empty clears). PUT /inboxes/:id/threads/:thread_id/labels</summary>
    Task<InboxThread> InboxThreadSetLabelsAsync(string inboxId, string threadId, InboxThreadSetLabelsOptions options, CancellationToken cancellationToken = default);

    /// <summary>Take one label off. DELETE /inboxes/:id/threads/:thread_id/labels/:label_id</summary>
    Task<InboxThread> InboxThreadRemoveLabelAsync(string inboxId, string threadId, string labelId, CancellationToken cancellationToken = default);

    /// <summary>The first page (up to 100) of the conversation's messages, oldest first. GET /inboxes/:id/threads/:thread_id/emails</summary>
    Task<ListResponse<InboxEmail>> InboxThreadListEmailsAsync(string inboxId, string threadId, CancellationToken cancellationToken = default);

    /// <summary>
    /// One page of the conversation's messages, oldest first: <c>Limit</c> 1–100
    /// (default 100). While <see cref="ListResponse{T}.HasMore"/> is true, call
    /// again with <c>After</c> = the last email's id. Pages forward only; a
    /// <c>Before</c> is refused. GET /inboxes/:id/threads/:thread_id/emails
    /// </summary>
    Task<ListResponse<InboxEmail>> InboxThreadListEmailsAsync(string inboxId, string threadId, PaginationOptions? pagination, CancellationToken cancellationToken = default);

    /// <summary>One message. GET /inboxes/:id/threads/:thread_id/emails/:email_id</summary>
    Task<InboxEmail> InboxThreadRetrieveEmailAsync(string inboxId, string threadId, string emailId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Reply from the inbox address, threaded. <paramref name="idempotencyKey"/>
    /// makes a retry with the same body send nothing.
    /// POST /inboxes/:id/threads/:thread_id/emails/:email_id/reply
    /// </summary>
    Task<InboxSendResult> InboxThreadReplyAsync(string inboxId, string threadId, string emailId, InboxThreadReplyOptions options, string? idempotencyKey = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Forward a message (quoted, with its stored files) from the inbox address.
    /// POST /inboxes/:id/threads/:thread_id/emails/:email_id/forward
    /// </summary>
    Task<InboxSendResult> InboxThreadForwardAsync(string inboxId, string threadId, string emailId, InboxThreadForwardOptions options, string? idempotencyKey = null, CancellationToken cancellationToken = default);

    // ---- Drafts ----

    /// <summary>Start a draft, or get the open answer to that message. POST /inboxes/:id/drafts</summary>
    Task<InboxDraft> InboxDraftCreateAsync(string inboxId, InboxDraftCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>The inbox's drafts, most recently edited first. GET /inboxes/:id/drafts</summary>
    Task<ListResponse<InboxDraft>> InboxDraftListAsync(string inboxId, InboxDraftListOptions? options = null, CancellationToken cancellationToken = default);

    /// <summary>GET /inboxes/:id/drafts/:draft_id</summary>
    Task<InboxDraft> InboxDraftRetrieveAsync(string inboxId, string draftId, CancellationToken cancellationToken = default);

    /// <summary>PATCH /inboxes/:id/drafts/:draft_id</summary>
    Task<InboxDraft> InboxDraftUpdateAsync(string inboxId, string draftId, InboxDraftUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Discard it. DELETE /inboxes/:id/drafts/:draft_id</summary>
    Task<InboxItemDeleted> InboxDraftDeleteAsync(string inboxId, string draftId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Send the draft from the inbox address, file it in its conversation and
    /// remove it. POST /inboxes/:id/drafts/:draft_id/send
    /// </summary>
    Task<InboxSendResult> InboxDraftSendAsync(string inboxId, string draftId, string? idempotencyKey = null, CancellationToken cancellationToken = default);

    // ---- Agent ----

    /// <summary>The inbox's AI agent settings (defaults until first saved). GET /inboxes/:id/agent</summary>
    Task<InboxAgent> InboxAgentRetrieveAsync(string inboxId, CancellationToken cancellationToken = default);

    /// <summary>Change some of the settings. PATCH /inboxes/:id/agent</summary>
    Task<InboxAgent> InboxAgentUpdateAsync(string inboxId, InboxAgentUpdateOptions options, CancellationToken cancellationToken = default);
}
