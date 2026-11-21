using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>
/// Payload for POST /api-keys. Needs a full-access key (a sending-only key gets
/// 401 <c>restricted_api_key</c>). A domain restriction is valid only with
/// <c>sending_access</c>.
/// </summary>
public class ApiKeyCreateOptions
{
    /// <summary>Required.</summary>
    [JsonPropertyName("name")]
    public string Name { get; set; } = null!;

    /// <summary><c>full_access</c> (default) | <c>sending_access</c>.</summary>
    [JsonPropertyName("permission")]
    public string? Permission { get; set; }

    /// <summary>Restrict to one domain. Send this or <see cref="DomainIds"/>, not both.</summary>
    [JsonPropertyName("domain_id")]
    public string? DomainId { get; set; }

    [JsonPropertyName("domain_ids")]
    public IEnumerable<string>? DomainIds { get; set; }
}

/// <summary>
/// Payload for PATCH /api-keys/:id — metadata only; send at least one field.
/// Switching to <c>full_access</c> clears the domain restriction.
/// </summary>
public class ApiKeyUpdateOptions
{
    [JsonPropertyName("name")]
    public string? Name { get; set; }

    [JsonPropertyName("permission")]
    public string? Permission { get; set; }

    [JsonPropertyName("domain_id")]
    public string? DomainId { get; set; }

    /// <summary>The domains to restrict to; <c>Patch.Clear&lt;List&lt;string&gt;&gt;()</c> removes the restriction.</summary>
    [JsonPropertyName("domain_ids")]
    public Patch<List<string>>? DomainIds { get; set; }
}

/// <summary>Answer of POST /api-keys. <see cref="Token"/> is the full secret, returned only here.</summary>
public class ApiKeyCreated
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "api_key";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("token")]
    public string Token { get; set; } = null!;

    [JsonPropertyName("domain_id")]
    public string? DomainId { get; set; }

    [JsonPropertyName("domain_ids")]
    public List<string>? DomainIds { get; set; }
}
