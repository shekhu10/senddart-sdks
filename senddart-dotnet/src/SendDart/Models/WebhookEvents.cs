using System.Text.Json;
using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>
/// Query for GET /webhooks/:id/events: <c>limit</c> 1–100 (20), <c>after</c>
/// (the last event id, <c>msg_…</c>), <c>status</c> (<c>delivered</c>,
/// <c>failed</c>, <c>retrying</c>) and <c>type</c> (an event name).
/// </summary>
public class WebhookListEventsOptions
{
    public int? Limit { get; set; }

    public string? After { get; set; }

    public string? Status { get; set; }

    public string? Type { get; set; }
}

/// <summary>One event sent to a webhook endpoint (one per message id).</summary>
public class WebhookEvent
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "webhook_event";

    /// <summary>The message id, <c>msg_…</c> (the <c>svix-id</c> the receiver saw).</summary>
    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("webhook_id")]
    public string WebhookId { get; set; } = null!;

    [JsonPropertyName("type")]
    public string Type { get; set; } = null!;

    /// <summary><c>delivered</c> | <c>failed</c> | <c>retrying</c>.</summary>
    [JsonPropertyName("status")]
    public string Status { get; set; } = null!;

    [JsonPropertyName("attempts")]
    public int Attempts { get; set; }

    [JsonPropertyName("response_status")]
    public int? ResponseStatus { get; set; }

    [JsonPropertyName("error")]
    public string? Error { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = null!;

    [JsonPropertyName("last_attempt_at")]
    public string? LastAttemptAt { get; set; }

    /// <summary>
    /// The JSON body that was posted to your endpoint — the full envelope
    /// <c>{ type, created_at, data }</c> — only on <c>WebhookRetrieveEventAsync</c>.
    /// </summary>
    [JsonPropertyName("payload")]
    public JsonElement? Payload { get; set; }
}

/// <summary>One delivery attempt of a webhook event.</summary>
public class WebhookEventAttempt
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "webhook_event_attempt";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("event_id")]
    public string EventId { get; set; } = null!;

    [JsonPropertyName("attempt")]
    public int Attempt { get; set; }

    /// <summary><c>succeeded</c> | <c>failed</c>.</summary>
    [JsonPropertyName("status")]
    public string Status { get; set; } = null!;

    [JsonPropertyName("response_status")]
    public int? ResponseStatus { get; set; }

    [JsonPropertyName("error")]
    public string? Error { get; set; }

    [JsonPropertyName("created_at")]
    public string CreatedAt { get; set; } = null!;
}

/// <summary>
/// Answer of POST /webhooks/:id/events/:event_id/replay when your endpoint took
/// the event: the new attempt and the event after it. A replay whose delivery
/// failed is not returned — it throws <see cref="SendDartException"/>
/// <c>webhook_delivery_failed</c> (422) with <c>delivered</c>, <c>attempt</c>
/// and <c>event</c> in <see cref="SendDartException.Extra"/>.
/// </summary>
public class WebhookEventReplay
{
    [JsonPropertyName("object")]
    public string Object { get; set; } = "webhook_event_replay";

    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    /// <summary>Whether the replay was delivered (<c>true</c> here); null from an older server.</summary>
    [JsonPropertyName("delivered")]
    public bool? Delivered { get; set; }

    [JsonPropertyName("attempt")]
    public WebhookEventAttempt Attempt { get; set; } = new();

    [JsonPropertyName("event")]
    public WebhookEvent Event { get; set; } = new();
}
