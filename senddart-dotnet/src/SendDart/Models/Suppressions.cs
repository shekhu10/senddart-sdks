using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>An address SendDart will not send to.</summary>
public class Suppression
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "suppression";

    /// <summary>A number, as text.</summary>
    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("email")]
    public string Email { get; set; } = null!;

    /// <summary><c>bounce</c> | <c>complaint</c> | <c>manual</c> | <c>unsubscribe</c>.</summary>
    [JsonPropertyName("origin")]
    public string Origin { get; set; } = null!;

    /// <summary>Null when account-wide; else the sending domain the row applies to.</summary>
    [JsonPropertyName("domain")]
    public string? Domain { get; set; }

    [JsonPropertyName("created_at")]
    public string? CreatedAt { get; set; }
}

/// <summary>Answer of DELETE /suppressions/:id_or_email: <c>{ object, id, email, deleted }</c>.</summary>
public class SuppressionDeleted : RemovedResponse
{
    [JsonPropertyName("email")]
    public string Email { get; set; } = null!;
}

/// <summary>Payload for POST /suppressions: one address (origin <c>manual</c>).</summary>
public class SuppressionCreateOptions
{
    [JsonPropertyName("email")]
    public string Email { get; set; } = null!;
}

/// <summary>
/// Query for GET /suppressions: cursor pagination (suppression ids) plus
/// <c>origin</c> (<c>bounce</c>, <c>complaint</c>, <c>manual</c>,
/// <c>unsubscribe</c>), a substring <c>search</c> and an ISO 8601
/// <c>created_after</c> / <c>created_before</c> window.
/// </summary>
public class SuppressionListOptions : PaginationOptions
{
    public string? Origin { get; set; }

    public string? Search { get; set; }

    public string? CreatedAfter { get; set; }

    public string? CreatedBefore { get; set; }
}

/// <summary>Payload for POST /suppressions/batch/add: up to 1,000 addresses.</summary>
public class SuppressionBatchAddOptions
{
    [JsonPropertyName("emails")]
    public IEnumerable<string> Emails { get; set; } = Array.Empty<string>();
}

/// <summary>Payload for POST /suppressions/batch/remove: ids and/or addresses, 1,000 in all.</summary>
public class SuppressionBatchRemoveOptions
{
    [JsonPropertyName("ids")]
    public IEnumerable<string>? Ids { get; set; }

    [JsonPropertyName("emails")]
    public IEnumerable<string>? Emails { get; set; }
}

/// <summary>An address a batch add did not write, and why.</summary>
public class SuppressionSkipped
{
    [JsonPropertyName("email")]
    public string Email { get; set; } = null!;

    /// <summary><c>invalid</c> | <c>duplicate</c> | <c>already_listed</c>.</summary>
    [JsonPropertyName("reason")]
    public string Reason { get; set; } = null!;
}

/// <summary>Answer of POST /suppressions/batch/add: the rows added plus the addresses skipped.</summary>
public class SuppressionBatchAddResult
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "list";

    [JsonPropertyName("data")]
    public List<Suppression> Data { get; set; } = new();

    [JsonPropertyName("skipped")]
    public List<SuppressionSkipped> Skipped { get; set; } = new();
}
