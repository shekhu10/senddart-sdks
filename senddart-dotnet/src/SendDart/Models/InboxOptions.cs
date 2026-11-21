using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>
/// Payload for POST /inboxes. Name the address as <see cref="EmailAddress"/>
/// (its domain must be one of yours) or as <see cref="Local"/> +
/// <see cref="DomainId"/>. When the domain does not receive mail yet,
/// <see cref="Receiving"/> is required (<c>domain</c> turns receiving on,
/// <c>forward</c> gives the inbox a SendDart forwarding address); without it
/// the API answers 422 with <c>code: receiving_choice_required</c> (read
/// <see cref="SendDartException.Extra"/>).
/// </summary>
public class InboxCreateOptions
{
    /// <summary>The full address, e.g. <c>support@acme.com</c>.</summary>
    [JsonPropertyName("email_address")]
    public string? EmailAddress { get; set; }

    /// <summary>The part before the <c>@</c>; use with <see cref="DomainId"/>.</summary>
    [JsonPropertyName("local")]
    public string? Local { get; set; }

    [JsonPropertyName("domain_id")]
    public string? DomainId { get; set; }

    [JsonPropertyName("name")]
    public string? Name { get; set; }

    /// <summary>Sender name on mail sent from the inbox.</summary>
    [JsonPropertyName("from_name")]
    public string? FromName { get; set; }

    /// <summary><c>domain</c> | <c>forward</c>.</summary>
    [JsonPropertyName("receiving")]
    public string? Receiving { get; set; }
}

/// <summary>Query for GET /inboxes: cursor pagination.</summary>
public class InboxListOptions : PaginationOptions
{
}

/// <summary>Payload for PATCH /inboxes/:id — send at least one field.</summary>
public class InboxUpdateOptions
{
    [JsonPropertyName("name")]
    public string? Name { get; set; }

    [JsonPropertyName("from_name")]
    public string? FromName { get; set; }

    /// <summary><c>list</c> | <c>grouped</c> | <c>board</c> | <c>swimlanes</c> | <c>cards</c>.</summary>
    [JsonPropertyName("view_mode")]
    public string? ViewMode { get; set; }
}

/// <summary>
/// Payload for POST /inboxes/:id/labels. <see cref="Color"/> is <c>gray</c>
/// (default), <c>red</c>, <c>orange</c>, <c>amber</c>, <c>green</c>,
/// <c>teal</c>, <c>blue</c>, <c>violet</c> or <c>pink</c>.
/// </summary>
public class InboxLabelCreateOptions
{
    /// <summary>Required; unique within the inbox.</summary>
    [JsonPropertyName("name")]
    public string Name { get; set; } = null!;

    [JsonPropertyName("color")]
    public string? Color { get; set; }
}

/// <summary>Payload for PATCH /inboxes/:id/labels/:label_id.</summary>
public class InboxLabelUpdateOptions
{
    [JsonPropertyName("name")]
    public string? Name { get; set; }

    [JsonPropertyName("color")]
    public string? Color { get; set; }
}

/// <summary>
/// Query for GET /inboxes/:id/threads: <c>folder</c> (<c>inbox</c> by default,
/// <c>sent</c>, <c>archive</c>, <c>spam</c>, <c>trash</c>), <c>label</c> (a
/// label id), <c>query</c> (the dashboard's search syntax), <c>from</c> /
/// <c>to</c> (sent comma-separated), <c>start_date</c> / <c>end_date</c>
/// (YYYY-MM-DD, end exclusive), <c>unread</c>, <c>limit</c> and <c>after</c>.
/// Threads page forward only — there is no <c>before</c>.
/// </summary>
public class InboxThreadListOptions
{
    public string? Folder { get; set; }

    /// <summary>A label id.</summary>
    public string? Label { get; set; }

    /// <summary>Search text: <c>from: to: label: has:attachment is:unread after: before:</c>.</summary>
    public string? Query { get; set; }

    public IEnumerable<string>? From { get; set; }

    public IEnumerable<string>? To { get; set; }

    public string? StartDate { get; set; }

    public string? EndDate { get; set; }

    public bool? Unread { get; set; }

    public int? Limit { get; set; }

    /// <summary>The last thread id of the previous page.</summary>
    public string? After { get; set; }
}

/// <summary>
/// Query for GET /inboxes/:id/threads/search — the same filters as
/// <see cref="InboxThreadListOptions"/>, but a search looks across Inbox, Sent
/// and Archive unless <c>Folder</c> is <c>spam</c> or <c>trash</c>.
/// </summary>
public class InboxThreadSearchOptions : InboxThreadListOptions
{
}

/// <summary>
/// Payload for PATCH /inboxes/:id/threads/:thread_id. Labels have their own
/// calls (<c>InboxThreadAddLabelsAsync</c> etc.).
/// </summary>
public class InboxThreadUpdateOptions
{
    /// <summary><c>inbox</c> | <c>archive</c> | <c>spam</c> | <c>trash</c>.</summary>
    [JsonPropertyName("folder")]
    public string? Folder { get; set; }

    /// <summary>True marks it read, false unread.</summary>
    [JsonPropertyName("read")]
    public bool? Read { get; set; }

    /// <summary>A teammate's address; <c>Patch.Clear&lt;string&gt;()</c> unassigns.</summary>
    [JsonPropertyName("assignee")]
    public Patch<string>? Assignee { get; set; }
}

/// <summary>Payload for POST /inboxes/:id/threads/:thread_id/labels: label ids to add.</summary>
public class InboxThreadAddLabelsOptions
{
    [JsonPropertyName("labels")]
    public IEnumerable<string> Labels { get; set; } = Array.Empty<string>();
}

/// <summary>Payload for PUT /inboxes/:id/threads/:thread_id/labels: the complete label set (empty clears).</summary>
public class InboxThreadSetLabelsOptions
{
    [JsonPropertyName("labels")]
    public IEnumerable<string> Labels { get; set; } = Array.Empty<string>();
}

/// <summary>
/// Payload for POST …/threads/:thread_id/emails/:email_id/reply. <c>HtmlBody</c>
/// or <c>TextBody</c> (or an attachment) is required. Goes to the sender —
/// everyone with <see cref="ReplyAll"/> — unless <see cref="To"/> is given.
/// </summary>
public class InboxThreadReplyOptions
{
    [JsonPropertyName("html")]
    public string? HtmlBody { get; set; }

    [JsonPropertyName("text")]
    public string? TextBody { get; set; }

    [JsonPropertyName("to")]
    public EmailAddressList? To { get; set; }

    [JsonPropertyName("cc")]
    public EmailAddressList? Cc { get; set; }

    [JsonPropertyName("bcc")]
    public EmailAddressList? Bcc { get; set; }

    [JsonPropertyName("subject")]
    public string? Subject { get; set; }

    [JsonPropertyName("reply_all")]
    public bool? ReplyAll { get; set; }

    /// <summary>Up to 20 files (<c>Content</c> or <c>Path</c>).</summary>
    [JsonPropertyName("attachments")]
    public List<EmailAttachment>? Attachments { get; set; }
}

/// <summary>
/// Payload for POST …/threads/:thread_id/emails/:email_id/forward. <see cref="To"/>
/// is required; the original is quoted and its stored files are attached.
/// </summary>
public class InboxThreadForwardOptions
{
    [JsonPropertyName("to")]
    public EmailAddressList To { get; set; } = new();

    [JsonPropertyName("cc")]
    public EmailAddressList? Cc { get; set; }

    [JsonPropertyName("bcc")]
    public EmailAddressList? Bcc { get; set; }

    [JsonPropertyName("subject")]
    public string? Subject { get; set; }

    [JsonPropertyName("html")]
    public string? HtmlBody { get; set; }

    [JsonPropertyName("text")]
    public string? TextBody { get; set; }

    [JsonPropertyName("attachments")]
    public List<EmailAttachment>? Attachments { get; set; }
}

/// <summary>
/// Payload for POST /inboxes/:id/drafts. <see cref="Mode"/> is <c>compose</c>
/// (default), <c>reply</c>, <c>reply_all</c> or <c>forward</c>; every mode but
/// compose needs <see cref="EmailId"/>. Attachments take base64
/// <c>Content</c>, never <c>Path</c>.
/// </summary>
public class InboxDraftCreateOptions
{
    [JsonPropertyName("mode")]
    public string? Mode { get; set; }

    /// <summary>The thread email being answered.</summary>
    [JsonPropertyName("email_id")]
    public string? EmailId { get; set; }

    [JsonPropertyName("to")]
    public EmailAddressList? To { get; set; }

    [JsonPropertyName("cc")]
    public EmailAddressList? Cc { get; set; }

    [JsonPropertyName("bcc")]
    public EmailAddressList? Bcc { get; set; }

    [JsonPropertyName("subject")]
    public string? Subject { get; set; }

    [JsonPropertyName("html")]
    public string? HtmlBody { get; set; }

    [JsonPropertyName("text")]
    public string? TextBody { get; set; }

    [JsonPropertyName("attachments")]
    public List<EmailAttachment>? Attachments { get; set; }
}

/// <summary>Query for GET /inboxes/:id/drafts: cursor pagination (most recently edited first).</summary>
public class InboxDraftListOptions : PaginationOptions
{
}

/// <summary>Payload for PATCH /inboxes/:id/drafts/:draft_id — at least one field.</summary>
public class InboxDraftUpdateOptions
{
    [JsonPropertyName("to")]
    public EmailAddressList? To { get; set; }

    [JsonPropertyName("cc")]
    public EmailAddressList? Cc { get; set; }

    [JsonPropertyName("bcc")]
    public EmailAddressList? Bcc { get; set; }

    [JsonPropertyName("subject")]
    public string? Subject { get; set; }

    [JsonPropertyName("html")]
    public string? HtmlBody { get; set; }

    [JsonPropertyName("text")]
    public string? TextBody { get; set; }
}

/// <summary>
/// Payload for PATCH /inboxes/:id/agent — at least one field. Actions are any
/// of <c>draft_reply</c>, <c>apply_label</c>, <c>assign</c>, <c>archive</c>,
/// <c>mark_spam</c>, <c>forward</c>.
/// </summary>
public class InboxAgentUpdateOptions
{
    [JsonPropertyName("instructions")]
    public string? Instructions { get; set; }

    [JsonPropertyName("actions")]
    public IEnumerable<string>? Actions { get; set; }

    [JsonPropertyName("tone")]
    public InboxAgentTone? Tone { get; set; }
}
