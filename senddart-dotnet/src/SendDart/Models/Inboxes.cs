using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>A shared inbox (GET /inboxes/:id).</summary>
public class Inbox
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "inbox";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("address")]
    public string Address { get; set; } = null!;

    [JsonPropertyName("name")]
    public string? Name { get; set; }

    /// <summary>Sender name on mail sent from the inbox.</summary>
    [JsonPropertyName("from_name")]
    public string? FromName { get; set; }

    /// <summary><c>list</c> | <c>grouped</c> | <c>board</c> | <c>swimlanes</c> | <c>cards</c>.</summary>
    [JsonPropertyName("view_mode")]
    public string ViewMode { get; set; } = "list";

    [JsonPropertyName("domain_id")]
    public string DomainId { get; set; } = null!;

    [JsonPropertyName("domain")]
    public string? Domain { get; set; }

    /// <summary>The inbox domain's verification status (e.g. <c>verified</c>), or null.</summary>
    [JsonPropertyName("domain_status")]
    public string? DomainStatus { get; set; }

    /// <summary>How mail reaches it: <c>forward</c> | <c>ready</c> | <c>pending</c> | <c>off</c>.</summary>
    [JsonPropertyName("receiving")]
    public string Receiving { get; set; } = null!;

    /// <summary>The SendDart forwarding address when <see cref="Receiving"/> is <c>forward</c>.</summary>
    [JsonPropertyName("forward_address")]
    public string? ForwardAddress { get; set; }

    /// <summary>Unread conversations in the Inbox folder.</summary>
    [JsonPropertyName("unread")]
    public int Unread { get; set; }

    [JsonPropertyName("drafts")]
    public int Drafts { get; set; }

    [JsonPropertyName("last_received_at")]
    public string? LastReceivedAt { get; set; }

    [JsonPropertyName("created_at")]
    public string? CreatedAt { get; set; }
}

/// <summary>A label of an inbox.</summary>
public class InboxLabel
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "inbox_label";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("inbox_id")]
    public string InboxId { get; set; } = null!;

    [JsonPropertyName("name")]
    public string Name { get; set; } = null!;

    [JsonPropertyName("color")]
    public string Color { get; set; } = null!;

    /// <summary>How many threads carry the label.</summary>
    [JsonPropertyName("threads")]
    public int Threads { get; set; }
}

/// <summary>Delete acknowledgement of an inbox's child (label, draft): <c>{ object, id, inbox_id, deleted }</c>.</summary>
public class InboxItemDeleted : RemovedResponse
{
    [JsonPropertyName("inbox_id")]
    public string InboxId { get; set; } = null!;
}

/// <summary>A label as it appears on a thread.</summary>
public class InboxThreadLabel
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("name")]
    public string Name { get; set; } = null!;

    [JsonPropertyName("color")]
    public string Color { get; set; } = null!;
}

/// <summary>One participant of a thread: address <c>a</c> and name <c>n</c>.</summary>
public class InboxThreadParticipant
{
    [JsonPropertyName("a")]
    public string Address { get; set; } = null!;

    [JsonPropertyName("n")]
    public string? Name { get; set; }
}

/// <summary>A conversation in an inbox.</summary>
public class InboxThread
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "inbox_thread";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("inbox_id")]
    public string InboxId { get; set; } = null!;

    [JsonPropertyName("subject")]
    public string? Subject { get; set; }

    [JsonPropertyName("snippet")]
    public string? Snippet { get; set; }

    [JsonPropertyName("participants")]
    public List<InboxThreadParticipant> Participants { get; set; } = new();

    /// <summary><c>inbox</c> | <c>archive</c> | <c>spam</c> | <c>trash</c>.</summary>
    [JsonPropertyName("folder")]
    public string Folder { get; set; } = null!;

    [JsonPropertyName("unread")]
    public bool Unread { get; set; }

    /// <summary>The teammate the thread is assigned to, or null.</summary>
    [JsonPropertyName("assignee")]
    public string? Assignee { get; set; }

    /// <summary>Number of messages in the conversation.</summary>
    [JsonPropertyName("messages")]
    public int Messages { get; set; }

    /// <summary>True when every message is one the inbox sent (what the Sent view lists).</summary>
    [JsonPropertyName("sent_only")]
    public bool SentOnly { get; set; }

    [JsonPropertyName("has_attachments")]
    public bool HasAttachments { get; set; }

    [JsonPropertyName("has_draft")]
    public bool HasDraft { get; set; }

    [JsonPropertyName("labels")]
    public List<InboxThreadLabel> Labels { get; set; } = new();

    /// <summary>The board column id, or null.</summary>
    [JsonPropertyName("column")]
    public string? Column { get; set; }

    [JsonPropertyName("last_message_at")]
    public string? LastMessageAt { get; set; }

    [JsonPropertyName("trashed_at")]
    public string? TrashedAt { get; set; }
}

/// <summary>
/// Answer of DELETE /inboxes/:id/threads/:thread_id: <see cref="RemovedResponse.Deleted"/>
/// is false when the thread was moved to Trash, true when one already in Trash was removed.
/// </summary>
public class InboxThreadDeleted : InboxItemDeleted
{
    [JsonPropertyName("folder")]
    public string? Folder { get; set; }
}

/// <summary>A file on a thread email.</summary>
public class InboxEmailAttachment
{
    /// <summary>The attachment id; a numeric id on an older received file is read as its string form.</summary>
    [JsonPropertyName("id")]
    [JsonConverter(typeof(StringOrNumberConverter))]
    public string Id { get; set; } = null!;

    [JsonPropertyName("filename")]
    public string? Filename { get; set; }

    [JsonPropertyName("content_type")]
    public string? ContentType { get; set; }

    [JsonPropertyName("size")]
    public long Size { get; set; }

    /// <summary>Download path for a received file; null for a sent one (listed by name only).</summary>
    [JsonPropertyName("url")]
    public string? Url { get; set; }
}

/// <summary>One message of a conversation.</summary>
public class InboxEmail
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "inbox_email";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("inbox_id")]
    public string InboxId { get; set; } = null!;

    [JsonPropertyName("thread_id")]
    public string ThreadId { get; set; } = null!;

    /// <summary><c>in</c> (received) | <c>out</c> (sent).</summary>
    [JsonPropertyName("direction")]
    public string Direction { get; set; } = null!;

    /// <summary>The received email / sent email id — where Emails shows this message.</summary>
    [JsonPropertyName("source_id")]
    public string? SourceId { get; set; }

    /// <summary>False when the message was deleted from Emails or aged out of retention.</summary>
    [JsonPropertyName("stored")]
    public bool Stored { get; set; }

    [JsonPropertyName("from")]
    public string? From { get; set; }

    [JsonPropertyName("from_name")]
    public string? FromName { get; set; }

    [JsonPropertyName("reply_to")]
    public string? ReplyTo { get; set; }

    [JsonPropertyName("to")]
    public List<string> To { get; set; } = new();

    [JsonPropertyName("cc")]
    public List<string> Cc { get; set; } = new();

    [JsonPropertyName("bcc")]
    public List<string> Bcc { get; set; } = new();

    [JsonPropertyName("subject")]
    public string? Subject { get; set; }

    [JsonPropertyName("html")]
    public string? HtmlBody { get; set; }

    [JsonPropertyName("text")]
    public string? TextBody { get; set; }

    [JsonPropertyName("message_id")]
    public string? MessageId { get; set; }

    /// <summary>Failed the spam check on arrival.</summary>
    [JsonPropertyName("flagged")]
    public bool Flagged { get; set; }

    /// <summary>Delivery state of a sent message (sent, delivered, bounced…); null for received mail.</summary>
    [JsonPropertyName("status")]
    public string? Status { get; set; }

    [JsonPropertyName("error")]
    public string? Error { get; set; }

    [JsonPropertyName("attachments")]
    public List<InboxEmailAttachment> Attachments { get; set; } = new();

    [JsonPropertyName("created_at")]
    public string? CreatedAt { get; set; }
}

/// <summary>A file on a draft.</summary>
public class InboxDraftAttachment
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("filename")]
    public string? Filename { get; set; }

    [JsonPropertyName("content_type")]
    public string? ContentType { get; set; }

    [JsonPropertyName("size")]
    public long Size { get; set; }
}

/// <summary>An unsent message of an inbox.</summary>
public class InboxDraft
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "inbox_draft";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("inbox_id")]
    public string InboxId { get; set; } = null!;

    /// <summary><c>compose</c> | <c>reply</c> | <c>reply_all</c> | <c>forward</c>.</summary>
    [JsonPropertyName("mode")]
    public string Mode { get; set; } = "compose";

    [JsonPropertyName("thread_id")]
    public string? ThreadId { get; set; }

    /// <summary>The thread email this draft answers, or null.</summary>
    [JsonPropertyName("reply_to_id")]
    public string? ReplyToId { get; set; }

    [JsonPropertyName("to")]
    public List<string> To { get; set; } = new();

    [JsonPropertyName("cc")]
    public List<string> Cc { get; set; } = new();

    [JsonPropertyName("bcc")]
    public List<string> Bcc { get; set; } = new();

    [JsonPropertyName("subject")]
    public string Subject { get; set; } = "";

    [JsonPropertyName("html")]
    public string HtmlBody { get; set; } = "";

    [JsonPropertyName("text")]
    public string TextBody { get; set; } = "";

    [JsonPropertyName("attachments")]
    public List<InboxDraftAttachment> Attachments { get; set; } = new();

    /// <summary>Who wrote it.</summary>
    [JsonPropertyName("author")]
    public string? Author { get; set; }

    [JsonPropertyName("updated_at")]
    public string? UpdatedAt { get; set; }
}

/// <summary>What an inbox send answers: <c>{ object: 'email', id, inbox_id, thread_id }</c>.</summary>
public class InboxSendResult
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "email";

    /// <summary>The sent email's id.</summary>
    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("inbox_id")]
    public string InboxId { get; set; } = null!;

    [JsonPropertyName("thread_id")]
    public string? ThreadId { get; set; }

    /// <summary>
    /// Recipients left out because they are on the suppression list. Always
    /// sent by the API (usually empty); empty from an older server.
    /// </summary>
    [JsonPropertyName("suppressed")]
    public List<string> Suppressed { get; set; } = new();

    /// <summary>
    /// The original message's files that could not be attached, by name; null
    /// when every file was attached (or there were none).
    /// </summary>
    [JsonPropertyName("skipped_attachments")]
    public List<string>? SkippedAttachments { get; set; }
}

/// <summary>
/// Answer of POST /inboxes/:id/import: how many earlier messages this call
/// filed, and whether there is more to import (call again while
/// <see cref="More"/> is true).
/// </summary>
public class InboxImportResult
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "inbox_import";

    [JsonPropertyName("inbox_id")]
    public string InboxId { get; set; } = null!;

    /// <summary>Messages filed into the inbox's conversations by this call.</summary>
    [JsonPropertyName("imported")]
    public int Imported { get; set; }

    /// <summary>True while there is still mail to import — call again.</summary>
    [JsonPropertyName("more")]
    public bool More { get; set; }
}

/// <summary>
/// The agent's tone, as a point on a pad: <c>Length</c> 0 (concise) to 100
/// (expanded), <c>Register</c> 0 (professional) to 100 (casual). Set either or
/// both when updating.
/// </summary>
public class InboxAgentTone
{
    [JsonPropertyName("length")]
    public int? Length { get; set; }

    [JsonPropertyName("register")]
    public int? Register { get; set; }
}

/// <summary>An inbox's AI agent settings (defaults until first saved). Settings only.</summary>
public class InboxAgent
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "inbox_agent";

    [JsonPropertyName("inbox_id")]
    public string InboxId { get; set; } = null!;

    [JsonPropertyName("instructions")]
    public string? Instructions { get; set; }

    [JsonPropertyName("actions")]
    public List<string> Actions { get; set; } = new();

    [JsonPropertyName("tone")]
    public InboxAgentTone Tone { get; set; } = new();

    /// <summary>Every action the agent can be allowed.</summary>
    [JsonPropertyName("available_actions")]
    public List<string> AvailableActions { get; set; } = new();

    [JsonPropertyName("updated_at")]
    public string? UpdatedAt { get; set; }
}
