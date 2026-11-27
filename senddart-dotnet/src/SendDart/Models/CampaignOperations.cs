using System.Text.Json.Serialization;

namespace SendDart;

// Models for the campaign operations beyond CRUD: test sends, continuing a
// paused send, bounced-contact clean-up, send batches and managed follow-ups.

/// <summary>Answer to a campaign test send (POST /campaigns/:id/test).</summary>
public class CampaignTestSend
{
    /// <summary>Always <c>email</c>.</summary>
    [JsonPropertyName("object")]
    public string Object { get; set; } = "email";

    /// <summary>Id of the test email — retrieve it with EmailRetrieveAsync.</summary>
    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    /// <summary>The recipients the test went to.</summary>
    [JsonPropertyName("to")]
    public List<string> To { get; set; } = new();
}

/// <summary>Answer to continuing a paused campaign (POST /campaigns/:id/continue).</summary>
public class CampaignContinueResult
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    /// <summary><c>queued</c>: sending has resumed.</summary>
    [JsonPropertyName("status")]
    public string Status { get; set; } = null!;

    /// <summary>Recipients still to be sent.</summary>
    [JsonPropertyName("remaining")]
    public int Remaining { get; set; }
}

/// <summary>The hard-bounced contacts of a campaign's audience (GET /campaigns/:id/bounced-contacts).</summary>
public class CampaignBouncedContacts
{
    [JsonPropertyName("count")]
    public int Count { get; set; }

    /// <summary>Up to 25 of the bounced addresses.</summary>
    [JsonPropertyName("sample")]
    public List<string> Sample { get; set; } = new();

    /// <summary>
    /// Opaque 64-hex token for this exact list; pass it to
    /// CampaignRemoveBouncedContactsAsync so a changed list is refused.
    /// </summary>
    [JsonPropertyName("version")]
    public string Version { get; set; } = null!;
}

/// <summary>Answer to removing bounced contacts (POST /campaigns/:id/bounced-contacts).</summary>
public class CampaignBouncedContactsRemoved
{
    [JsonPropertyName("removed")]
    public int Removed { get; set; }
}

/// <summary>
/// A campaign's send batches and what is left to send
/// (GET /campaigns/:id/batches). Not a paginated list.
/// </summary>
public class CampaignBatches
{
    /// <summary>Recipients not yet sent to.</summary>
    [JsonPropertyName("remaining_count")]
    public int RemainingCount { get; set; }

    /// <summary>The batch being sent now; null when none is.</summary>
    [JsonPropertyName("current_batch_id")]
    public string? CurrentBatchId { get; set; }

    /// <summary>Whether this caller may send another batch now.</summary>
    [JsonPropertyName("can_send")]
    public bool CanSend { get; set; }

    /// <summary>False when the recipient history is incomplete (older sends), which blocks batching.</summary>
    [JsonPropertyName("history_complete")]
    public bool HistoryComplete { get; set; }

    /// <summary>True while the campaign is <c>sending</c> or <c>scheduled</c>.</summary>
    [JsonPropertyName("in_progress")]
    public bool InProgress { get; set; }

    /// <summary>Batches, newest first (at most 100).</summary>
    [JsonPropertyName("data")]
    public List<CampaignBatch> Data { get; set; } = new();
}

/// <summary>One send batch of a campaign.</summary>
public class CampaignBatch
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    /// <summary>How many recipients the batch asked for.</summary>
    [JsonPropertyName("requested_count")]
    public int RequestedCount { get; set; }

    /// <summary>How many recipients were actually selected.</summary>
    [JsonPropertyName("selected_count")]
    public int SelectedCount { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = null!;

    [JsonPropertyName("attempted_count")]
    public int AttemptedCount { get; set; }

    [JsonPropertyName("sent_count")]
    public int SentCount { get; set; }

    [JsonPropertyName("failed_count")]
    public int FailedCount { get; set; }
}

/// <summary>
/// A managed follow-up (POST /campaigns/:id/followups). Every field except
/// <see cref="Subject"/> and <see cref="AutoFollowup"/> is required, and the
/// same full definition is sent again on update.
/// </summary>
public class CampaignFollowupCreateOptions
{
    /// <summary><c>delivered</c> | <c>opened</c> | <c>clicked</c> | <c>replied</c>.</summary>
    [JsonPropertyName("condition")]
    public string Condition { get; set; } = null!;

    /// <summary>Whole days to wait, 0–7.</summary>
    [JsonPropertyName("delay_days")]
    public int DelayDays { get; set; }

    /// <summary>Additional whole hours to wait, 0–23.</summary>
    [JsonPropertyName("delay_hours")]
    public int DelayHours { get; set; }

    /// <summary>The follow-up's HTML body. Required.</summary>
    [JsonPropertyName("html")]
    public string HtmlBody { get; set; } = null!;

    /// <summary>Omit (or leave empty) to reuse the campaign's subject.</summary>
    [JsonPropertyName("subject")]
    public string? Subject { get; set; }

    /// <summary>True makes it an automatic follow-up (<c>mode</c> <c>auto</c>); default manual.</summary>
    [JsonPropertyName("auto_followup")]
    public bool? AutoFollowup { get; set; }
}

/// <summary>
/// The full follow-up definition again (PATCH /campaigns/:id/followups/:followupId),
/// plus whether to re-send it to recipients who already got it.
/// </summary>
public class CampaignFollowupUpdateOptions : CampaignFollowupCreateOptions
{
    /// <summary>Also send the new version to recipients who received the old one.</summary>
    [JsonPropertyName("resend_previously_sent")]
    public bool? ResendPreviouslySent { get; set; }
}

/// <summary>Answer to creating or updating a follow-up.</summary>
public class CampaignFollowupWriteResult
{
    /// <summary>Always <c>campaign_followup</c>.</summary>
    [JsonPropertyName("object")]
    public string Object { get; set; } = "campaign_followup";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    /// <summary>Recipients the follow-up is (re)scheduled for.</summary>
    [JsonPropertyName("recipients")]
    public int Recipients { get; set; }
}

/// <summary>Answer to canceling a follow-up: <c>{ object, id, canceled: true }</c>.</summary>
public class CampaignFollowupCanceled
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "campaign_followup";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("canceled")]
    public bool Canceled { get; set; }
}

/// <summary>Result of retrying a failed follow-up (POST /campaigns/:id/followups/:followupId/retry).</summary>
public class CampaignFollowupRetried
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "campaign_followup";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    /// <summary>The follow-up's new status: <c>scheduled</c>, or <c>active</c> for an automatic one.</summary>
    [JsonPropertyName("status")]
    public string Status { get; set; } = null!;
}

/// <summary>A managed follow-up as retrieved (GET /campaigns/:id/followups/:followupId).</summary>
public class CampaignFollowupDetail
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "campaign_followup";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    /// <summary><c>delivered</c> | <c>opened</c> | <c>clicked</c> | <c>replied</c>.</summary>
    [JsonPropertyName("condition")]
    public string Condition { get; set; } = null!;

    /// <summary>The delay as a duration string (derived from the days/hours).</summary>
    [JsonPropertyName("delay")]
    public string? Delay { get; set; }

    /// <summary>Null when it reuses the campaign's subject.</summary>
    [JsonPropertyName("subject")]
    public string? Subject { get; set; }

    [JsonPropertyName("html")]
    public string? HtmlBody { get; set; }

    [JsonPropertyName("status")]
    public string Status { get; set; } = null!;

    [JsonPropertyName("run_at")]
    public string? RunAt { get; set; }

    [JsonPropertyName("sent_count")]
    public int SentCount { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = null!;

    [JsonPropertyName("updated_at")]
    public string? UpdatedAt { get; set; }

    /// <summary><c>manual</c> | <c>auto</c>.</summary>
    [JsonPropertyName("mode")]
    public string Mode { get; set; } = null!;

    [JsonPropertyName("auto_followup")]
    public bool AutoFollowup { get; set; }

    [JsonPropertyName("delay_days")]
    public int DelayDays { get; set; }

    [JsonPropertyName("delay_hours")]
    public int DelayHours { get; set; }

    /// <summary>Bumped each time the follow-up is updated.</summary>
    [JsonPropertyName("content_version")]
    public int ContentVersion { get; set; }

    /// <summary>False once canceled or finished; at most 5 active follow-ups per campaign.</summary>
    [JsonPropertyName("active")]
    public bool Active { get; set; }

    [JsonPropertyName("delivery_counts")]
    public CampaignFollowupDeliveryCounts? DeliveryCounts { get; set; }
}

/// <summary>Per-recipient delivery states of a follow-up.</summary>
public class CampaignFollowupDeliveryCounts
{
    [JsonPropertyName("pending")]
    public int Pending { get; set; }

    [JsonPropertyName("sending")]
    public int Sending { get; set; }

    [JsonPropertyName("sent")]
    public int Sent { get; set; }

    [JsonPropertyName("failed")]
    public int Failed { get; set; }

    [JsonPropertyName("canceled")]
    public int Canceled { get; set; }
}
