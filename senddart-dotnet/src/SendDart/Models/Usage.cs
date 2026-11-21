using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>A meter: <c>Used</c> against <c>Limit</c> (null = unlimited).</summary>
public class UsageMeter
{
    [JsonPropertyName("used")]
    public long Used { get; set; }

    [JsonPropertyName("limit")]
    public long? Limit { get; set; }
}

/// <summary>An email meter that also counts received mail.</summary>
public class UsageEmailMeter : UsageMeter
{
    [JsonPropertyName("received")]
    public long Received { get; set; }
}

/// <summary>A plan reference: <c>{ id, name }</c>.</summary>
public class UsagePlan
{
    [JsonPropertyName("id")]
    public string? Id { get; set; }

    [JsonPropertyName("name")]
    public string? Name { get; set; }
}

/// <summary>Transactional email usage.</summary>
public class UsageTransactional
{
    [JsonPropertyName("plan")]
    public UsagePlan? Plan { get; set; }

    [JsonPropertyName("monthly")]
    public UsageEmailMeter Monthly { get; set; } = new();

    [JsonPropertyName("daily")]
    public UsageEmailMeter Daily { get; set; } = new();

    /// <summary>Null on accounts without a webhook-endpoint limit.</summary>
    [JsonPropertyName("webhook_endpoints")]
    public UsageMeter? WebhookEndpoints { get; set; }
}

/// <summary>Marketing usage.</summary>
public class UsageMarketing
{
    [JsonPropertyName("plan")]
    public UsagePlan? Plan { get; set; }

    [JsonPropertyName("contacts")]
    public UsageMeter Contacts { get; set; } = new();

    [JsonPropertyName("segments")]
    public UsageMeter Segments { get; set; } = new();

    /// <summary>Always <c>unlimited</c>.</summary>
    [JsonPropertyName("broadcasts")]
    public string? Broadcasts { get; set; }
}

/// <summary>Workspace-wide usage.</summary>
public class UsageTeam
{
    [JsonPropertyName("ai_credits")]
    public UsageMeter AiCredits { get; set; } = new();

    [JsonPropertyName("automation_runs")]
    public UsageMeter AutomationRuns { get; set; } = new();

    [JsonPropertyName("domains")]
    public UsageMeter Domains { get; set; } = new();

    [JsonPropertyName("inboxes")]
    public UsageMeter Inboxes { get; set; } = new();

    [JsonPropertyName("retention_days")]
    public int? RetentionDays { get; set; }
}

/// <summary>The account's usage meters and limits (GET /usage).</summary>
public class Usage
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "usage";

    [JsonPropertyName("transactional")]
    public UsageTransactional Transactional { get; set; } = new();

    [JsonPropertyName("marketing")]
    public UsageMarketing Marketing { get; set; } = new();

    [JsonPropertyName("team")]
    public UsageTeam Team { get; set; } = new();
}
