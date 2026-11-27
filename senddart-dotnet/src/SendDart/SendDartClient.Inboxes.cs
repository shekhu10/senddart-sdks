using System.Globalization;

namespace SendDart;

public partial class SendDartClient
{
    private static string InboxPath(string inboxId) => $"/inboxes/{E(inboxId)}";

    private static string ThreadPath(string inboxId, string threadId) => $"{InboxPath(inboxId)}/threads/{E(threadId)}";

    private static string ThreadQuery(InboxThreadListOptions? o) => Query(
        ("folder", o?.Folder),
        ("label", o?.Label),
        ("query", o?.Query),
        ("from", Csv(o?.From)),
        ("to", Csv(o?.To)),
        ("start_date", o?.StartDate),
        ("end_date", o?.EndDate),
        ("unread", o?.Unread is bool u ? (u ? "true" : "false") : null),
        ("limit", o?.Limit?.ToString(CultureInfo.InvariantCulture)),
        ("after", o?.After));

    /// <summary>Join a string list for a comma-separated query value; null when empty.</summary>
    private static string? Csv(IEnumerable<string>? values)
    {
        if (values is null) return null;
        var list = values.Where(v => !string.IsNullOrWhiteSpace(v)).ToList();
        return list.Count == 0 ? null : string.Join(",", list);
    }

    // ---- Inboxes ----

    public Task<Inbox> InboxCreateAsync(InboxCreateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<Inbox>(HttpMethod.Post, "/inboxes", options, null, cancellationToken);
    }

    public Task<ListResponse<Inbox>> InboxListAsync(InboxListOptions? options = null, CancellationToken cancellationToken = default)
        => RequestAsync<ListResponse<Inbox>>(HttpMethod.Get, "/inboxes" + Paginate(options), null, null, cancellationToken);

    public Task<Inbox> InboxRetrieveAsync(string inboxId, CancellationToken cancellationToken = default)
        => RequestAsync<Inbox>(HttpMethod.Get, InboxPath(inboxId), null, null, cancellationToken);

    public Task<Inbox> InboxUpdateAsync(string inboxId, InboxUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<Inbox>(HttpMethod.Patch, InboxPath(inboxId), options, null, cancellationToken);
    }

    public Task<RemovedResponse> InboxDeleteAsync(string inboxId, CancellationToken cancellationToken = default)
        => RequestAsync<RemovedResponse>(HttpMethod.Delete, InboxPath(inboxId), null, null, cancellationToken);

    public Task<InboxImportResult> InboxImportAsync(string inboxId, CancellationToken cancellationToken = default)
        => RequestAsync<InboxImportResult>(HttpMethod.Post, InboxPath(inboxId) + "/import", null, null, cancellationToken);

    // ---- Labels ----

    public Task<InboxLabel> InboxLabelCreateAsync(string inboxId, InboxLabelCreateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxLabel>(HttpMethod.Post, InboxPath(inboxId) + "/labels", options, null, cancellationToken);
    }

    public Task<ListResponse<InboxLabel>> InboxLabelListAsync(string inboxId, PaginationOptions? pagination = null, CancellationToken cancellationToken = default)
        => RequestAsync<ListResponse<InboxLabel>>(HttpMethod.Get, InboxPath(inboxId) + "/labels" + Paginate(pagination), null, null, cancellationToken);

    public Task<InboxLabel> InboxLabelUpdateAsync(string inboxId, string labelId, InboxLabelUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxLabel>(HttpMethod.Patch, $"{InboxPath(inboxId)}/labels/{E(labelId)}", options, null, cancellationToken);
    }

    public Task<InboxItemDeleted> InboxLabelDeleteAsync(string inboxId, string labelId, CancellationToken cancellationToken = default)
        => RequestAsync<InboxItemDeleted>(HttpMethod.Delete, $"{InboxPath(inboxId)}/labels/{E(labelId)}", null, null, cancellationToken);

    // ---- Threads ----

    public Task<ListResponse<InboxThread>> InboxThreadListAsync(string inboxId, InboxThreadListOptions? options = null, CancellationToken cancellationToken = default)
        => RequestAsync<ListResponse<InboxThread>>(HttpMethod.Get, InboxPath(inboxId) + "/threads" + ThreadQuery(options), null, null, cancellationToken);

    public Task<ListResponse<InboxThread>> InboxThreadSearchAsync(string inboxId, InboxThreadSearchOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<ListResponse<InboxThread>>(HttpMethod.Get, InboxPath(inboxId) + "/threads/search" + ThreadQuery(options), null, null, cancellationToken);
    }

    public Task<InboxThread> InboxThreadRetrieveAsync(string inboxId, string threadId, CancellationToken cancellationToken = default)
        => RequestAsync<InboxThread>(HttpMethod.Get, ThreadPath(inboxId, threadId), null, null, cancellationToken);

    public Task<InboxThread> InboxThreadUpdateAsync(string inboxId, string threadId, InboxThreadUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxThread>(HttpMethod.Patch, ThreadPath(inboxId, threadId), options, null, cancellationToken);
    }

    public Task<InboxThreadDeleted> InboxThreadDeleteAsync(string inboxId, string threadId, CancellationToken cancellationToken = default)
        => RequestAsync<InboxThreadDeleted>(HttpMethod.Delete, ThreadPath(inboxId, threadId), null, null, cancellationToken);

    public Task<InboxThread> InboxThreadAddLabelsAsync(string inboxId, string threadId, InboxThreadAddLabelsOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxThread>(HttpMethod.Post, ThreadPath(inboxId, threadId) + "/labels", options, null, cancellationToken);
    }

    public Task<InboxThread> InboxThreadSetLabelsAsync(string inboxId, string threadId, InboxThreadSetLabelsOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxThread>(HttpMethod.Put, ThreadPath(inboxId, threadId) + "/labels", options, null, cancellationToken);
    }

    public Task<InboxThread> InboxThreadRemoveLabelAsync(string inboxId, string threadId, string labelId, CancellationToken cancellationToken = default)
        => RequestAsync<InboxThread>(HttpMethod.Delete, $"{ThreadPath(inboxId, threadId)}/labels/{E(labelId)}", null, null, cancellationToken);

    public Task<ListResponse<InboxEmail>> InboxThreadListEmailsAsync(string inboxId, string threadId, CancellationToken cancellationToken = default)
        => InboxThreadListEmailsAsync(inboxId, threadId, null, cancellationToken);

    public Task<ListResponse<InboxEmail>> InboxThreadListEmailsAsync(string inboxId, string threadId, PaginationOptions? pagination, CancellationToken cancellationToken = default)
        => RequestAsync<ListResponse<InboxEmail>>(HttpMethod.Get, ThreadPath(inboxId, threadId) + "/emails" + Paginate(pagination), null, null, cancellationToken);

    public Task<InboxEmail> InboxThreadRetrieveEmailAsync(string inboxId, string threadId, string emailId, CancellationToken cancellationToken = default)
        => RequestAsync<InboxEmail>(HttpMethod.Get, $"{ThreadPath(inboxId, threadId)}/emails/{E(emailId)}", null, null, cancellationToken);

    public Task<InboxSendResult> InboxThreadReplyAsync(string inboxId, string threadId, string emailId, InboxThreadReplyOptions options, string? idempotencyKey = null, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxSendResult>(HttpMethod.Post, $"{ThreadPath(inboxId, threadId)}/emails/{E(emailId)}/reply", options, idempotencyKey, cancellationToken);
    }

    public Task<InboxSendResult> InboxThreadForwardAsync(string inboxId, string threadId, string emailId, InboxThreadForwardOptions options, string? idempotencyKey = null, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxSendResult>(HttpMethod.Post, $"{ThreadPath(inboxId, threadId)}/emails/{E(emailId)}/forward", options, idempotencyKey, cancellationToken);
    }

    // ---- Drafts ----

    public Task<InboxDraft> InboxDraftCreateAsync(string inboxId, InboxDraftCreateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxDraft>(HttpMethod.Post, InboxPath(inboxId) + "/drafts", options, null, cancellationToken);
    }

    public Task<ListResponse<InboxDraft>> InboxDraftListAsync(string inboxId, InboxDraftListOptions? options = null, CancellationToken cancellationToken = default)
        => RequestAsync<ListResponse<InboxDraft>>(HttpMethod.Get, InboxPath(inboxId) + "/drafts" + Paginate(options), null, null, cancellationToken);

    public Task<InboxDraft> InboxDraftRetrieveAsync(string inboxId, string draftId, CancellationToken cancellationToken = default)
        => RequestAsync<InboxDraft>(HttpMethod.Get, $"{InboxPath(inboxId)}/drafts/{E(draftId)}", null, null, cancellationToken);

    public Task<InboxDraft> InboxDraftUpdateAsync(string inboxId, string draftId, InboxDraftUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxDraft>(HttpMethod.Patch, $"{InboxPath(inboxId)}/drafts/{E(draftId)}", options, null, cancellationToken);
    }

    public Task<InboxItemDeleted> InboxDraftDeleteAsync(string inboxId, string draftId, CancellationToken cancellationToken = default)
        => RequestAsync<InboxItemDeleted>(HttpMethod.Delete, $"{InboxPath(inboxId)}/drafts/{E(draftId)}", null, null, cancellationToken);

    public Task<InboxSendResult> InboxDraftSendAsync(string inboxId, string draftId, string? idempotencyKey = null, CancellationToken cancellationToken = default)
        => RequestAsync<InboxSendResult>(HttpMethod.Post, $"{InboxPath(inboxId)}/drafts/{E(draftId)}/send", null, idempotencyKey, cancellationToken);

    // ---- Agent ----

    public Task<InboxAgent> InboxAgentRetrieveAsync(string inboxId, CancellationToken cancellationToken = default)
        => RequestAsync<InboxAgent>(HttpMethod.Get, InboxPath(inboxId) + "/agent", null, null, cancellationToken);

    public Task<InboxAgent> InboxAgentUpdateAsync(string inboxId, InboxAgentUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<InboxAgent>(HttpMethod.Patch, InboxPath(inboxId) + "/agent", options, null, cancellationToken);
    }
}
