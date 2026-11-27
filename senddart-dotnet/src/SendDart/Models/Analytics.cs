using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>
/// Query for GET /emails/metrics: a window of whole UTC days (YYYY-MM-DD;
/// default the last 7, at most 92), the <c>dimensions</c> to split by
/// (<c>period</c>, <c>domain</c>, <c>campaign</c>), and optional
/// <c>domain_id</c> / <c>campaign_id</c> narrowing (sent comma-separated).
/// </summary>
public class EmailRetrieveMetricsOptions
{
    public string? StartDate { get; set; }

    public string? EndDate { get; set; }

    public IEnumerable<string>? Dimensions { get; set; }

    public IEnumerable<string>? DomainId { get; set; }

    /// <summary>Campaign ids (Resend's <c>broadcast_id</c>).</summary>
    public IEnumerable<string>? CampaignId { get; set; }
}

/// <summary>One row of email metrics; the key fields are set only for the dimensions asked for.</summary>
public class EmailMetricsRow
{
    [JsonPropertyName("period")]
    public string? Period { get; set; }

    [JsonPropertyName("domain_id")]
    public string? DomainId { get; set; }

    [JsonPropertyName("campaign_id")]
    public string? CampaignId { get; set; }

    [JsonPropertyName("sent")]
    public long Sent { get; set; }

    [JsonPropertyName("delivered")]
    public long Delivered { get; set; }

    [JsonPropertyName("delivery_delayed")]
    public long DeliveryDelayed { get; set; }

    [JsonPropertyName("opened")]
    public long Opened { get; set; }

    [JsonPropertyName("clicked")]
    public long Clicked { get; set; }

    [JsonPropertyName("bounced")]
    public long Bounced { get; set; }

    [JsonPropertyName("complained")]
    public long Complained { get; set; }

    [JsonPropertyName("failed")]
    public long Failed { get; set; }
}

/// <summary>Answer of GET /emails/metrics.</summary>
public class EmailMetrics
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "list";

    [JsonPropertyName("start_date")]
    public string StartDate { get; set; } = null!;

    [JsonPropertyName("end_date")]
    public string EndDate { get; set; } = null!;

    [JsonPropertyName("dimensions")]
    public List<string> Dimensions { get; set; } = new();

    [JsonPropertyName("data")]
    public List<EmailMetricsRow> Data { get; set; } = new();
}

/// <summary>A public, read-only link to one sent email (valid 48 hours).</summary>
public class EmailShare
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "email_share";

    [JsonPropertyName("email_id")]
    public string EmailId { get; set; } = null!;

    [JsonPropertyName("url")]
    public string Url { get; set; } = null!;

    [JsonPropertyName("expires_at")]
    public string ExpiresAt { get; set; } = null!;
}

/// <summary>
/// Query for GET /campaigns/:id/recipients: <c>type</c> (<c>delivered</c>,
/// <c>opened</c>, <c>clicked</c>, <c>bounced</c>, <c>complained</c>,
/// <c>failed</c>, <c>suppressed</c>), <c>limit</c> 1–100 (20) and <c>after</c>
/// (the last row's id).
/// </summary>
public class CampaignListRecipientsOptions
{
    public string? Type { get; set; }

    public int? Limit { get; set; }

    public string? After { get; set; }
}

/// <summary>One person a campaign went to.</summary>
public class CampaignRecipient
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "campaign_recipient";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("email")]
    public string Email { get; set; } = null!;

    [JsonPropertyName("contact_id")]
    public string? ContactId { get; set; }

    [JsonPropertyName("status")]
    public string Status { get; set; } = null!;

    [JsonPropertyName("sent_at")]
    public string? SentAt { get; set; }

    [JsonPropertyName("opened_at")]
    public string? OpenedAt { get; set; }

    [JsonPropertyName("clicked_at")]
    public string? ClickedAt { get; set; }

    [JsonPropertyName("open_count")]
    public int OpenCount { get; set; }

    [JsonPropertyName("click_count")]
    public int ClickCount { get; set; }
}

/// <summary>A tracked link of a campaign with its click total.</summary>
public class CampaignLink
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "campaign_link";

    [JsonPropertyName("url")]
    public string Url { get; set; } = null!;

    [JsonPropertyName("clicks")]
    public long Clicks { get; set; }
}

/// <summary>
/// Answer of POST /automations/:id/runs/:run_id/cancel. <see cref="Cancelled"/>
/// is false (with the run's own status) when it had already finished.
/// </summary>
public class AutomationRunCancelled
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "automation_run";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("automation_id")]
    public string AutomationId { get; set; } = null!;

    [JsonPropertyName("status")]
    public string Status { get; set; } = null!;

    [JsonPropertyName("cancelled")]
    public bool Cancelled { get; set; }
}

/// <summary>Query for GET /templates with a <c>folder_id</c> filter (a folder id, or <c>root</c>).</summary>
public class TemplateListOptions
{
    /// <summary><c>FolderId</c> value for templates that are in no folder.</summary>
    public const string RootFolder = "root";

    public int? Limit { get; set; }

    public string? After { get; set; }

    public string? Before { get; set; }

    /// <summary>A folder id, or <see cref="RootFolder"/>.</summary>
    public string? FolderId { get; set; }

    /// <summary>
    /// Only templates whose name, alias or subject contains this text. The
    /// server keeps the first 200 characters. Null sends no filter.
    /// </summary>
    public string? Search { get; set; }

    /// <summary>
    /// Only <c>draft</c> or only <c>published</c> templates; anything else is a
    /// 422 <c>validation_error</c>. Null sends no filter.
    /// </summary>
    public string? Status { get; set; }
}
