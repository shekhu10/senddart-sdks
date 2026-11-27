using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>
/// One sending window: <c>Used</c> against <c>Limit</c> (null = no limit).
/// </summary>
public class CapacityWindow
{
    /// <summary>The window's cap; <c>null</c> means no limit.</summary>
    [JsonPropertyName("limit")]
    public long? Limit { get; set; }

    [JsonPropertyName("used")]
    public long Used { get; set; }

    /// <summary>What is left in the window; <c>null</c> when there is no limit.</summary>
    [JsonPropertyName("remaining")]
    public long? Remaining { get; set; }

    /// <summary>When the window resets (ISO 8601), or <c>null</c>.</summary>
    [JsonPropertyName("resets_at")]
    public string? ResetsAt { get; set; }
}

/// <summary>
/// A warm-up threshold: days since the first send and accepted emails —
/// what the next stage requires, or the progress towards it.
/// </summary>
public class NextStageCriteria
{
    [JsonPropertyName("days_since_first_send")]
    public int DaysSinceFirstSend { get; set; }

    [JsonPropertyName("accepted_emails")]
    public long AcceptedEmails { get; set; }
}

/// <summary>
/// The next warm-up stage: its limits, what it requires and how far along the
/// sender is. Also carried on a reputation error
/// (<see cref="ReputationDetail.NextStage"/>).
/// </summary>
public class NextStage
{
    [JsonPropertyName("stage")]
    public int Stage { get; set; }

    [JsonPropertyName("hourly_limit")]
    public long HourlyLimit { get; set; }

    [JsonPropertyName("daily_limit")]
    public long DailyLimit { get; set; }

    [JsonPropertyName("requires")]
    public NextStageCriteria Requires { get; set; } = new();

    [JsonPropertyName("progress")]
    public NextStageCriteria Progress { get; set; } = new();
}

/// <summary>
/// The sending capacity of the account or of one domain. Every enum-like
/// field is a plain string: treat the documented values as an open set.
/// </summary>
public class SendingCapacityScope
{
    /// <summary><c>account</c> or <c>domain</c>.</summary>
    [JsonPropertyName("scope")]
    public string Scope { get; set; } = null!;

    /// <summary>Present only when <see cref="Scope"/> is <c>domain</c>.</summary>
    [JsonPropertyName("domain_id")]
    public string? DomainId { get; set; }

    /// <summary>Present only when <see cref="Scope"/> is <c>domain</c>.</summary>
    [JsonPropertyName("domain_name")]
    public string? DomainName { get; set; }

    /// <summary>Present only when <see cref="Scope"/> is <c>domain</c>.</summary>
    [JsonPropertyName("domain_key")]
    public string? DomainKey { get; set; }

    /// <summary>
    /// <c>healthy</c>, <c>watch</c>, <c>throttled</c>, <c>paused</c> or <c>blocked</c>.
    /// </summary>
    [JsonPropertyName("status")]
    public string Status { get; set; } = null!;

    /// <summary>A short label for the state, e.g. <c>Warming up</c>.</summary>
    [JsonPropertyName("label")]
    public string Label { get; set; } = null!;

    /// <summary>One sentence describing the current limits.</summary>
    [JsonPropertyName("summary")]
    public string Summary { get; set; } = null!;

    /// <summary>
    /// Why sending is limited (e.g. <c>warming_up</c>, <c>complaint_throttle</c>;
    /// the same values as <see cref="ReputationDetail.Reason"/>), or <c>null</c>.
    /// </summary>
    [JsonPropertyName("reason")]
    public string? Reason { get; set; }

    /// <summary><c>complaints</c>, <c>bounces</c> or <c>review</c>, or <c>null</c>.</summary>
    [JsonPropertyName("cause")]
    public string? Cause { get; set; }

    /// <summary>The warm-up stage the sender is on.</summary>
    [JsonPropertyName("stage")]
    public int Stage { get; set; }

    /// <summary>The highest warm-up stage.</summary>
    [JsonPropertyName("max_stage")]
    public int MaxStage { get; set; }

    /// <summary>Whether email can go out right now.</summary>
    [JsonPropertyName("sending")]
    public bool Sending { get; set; }

    [JsonPropertyName("hourly")]
    public CapacityWindow Hourly { get; set; } = new();

    [JsonPropertyName("daily")]
    public CapacityWindow Daily { get; set; } = new();

    /// <summary>The next warm-up stage and the progress towards it, or <c>null</c>.</summary>
    [JsonPropertyName("next_stage")]
    public NextStage? NextStage { get; set; }

    /// <summary>
    /// What lifts the limit: <c>next_stage</c>, <c>window</c>, <c>recovery</c>,
    /// <c>review</c> or <c>retry</c>, or <c>null</c>.
    /// </summary>
    [JsonPropertyName("lifted_by")]
    public string? LiftedBy { get; set; }

    /// <summary>A sentence saying when the limit lifts, or <c>null</c>.</summary>
    [JsonPropertyName("lifts_when")]
    public string? LiftsWhen { get; set; }

    /// <summary>When the sender first sent (ISO 8601), or <c>null</c>.</summary>
    [JsonPropertyName("first_send_at")]
    public string? FirstSendAt { get; set; }
}

/// <summary>The account's sending capacity (GET /reputation).</summary>
public class SendingCapacity
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "sending_capacity";

    [JsonPropertyName("account")]
    public SendingCapacityScope Account { get; set; } = new();

    /// <summary>One entry per domain with its own state.</summary>
    [JsonPropertyName("domains")]
    public List<SendingCapacityScope> Domains { get; set; } = new();

    [JsonPropertyName("support_email")]
    public string? SupportEmail { get; set; }
}
