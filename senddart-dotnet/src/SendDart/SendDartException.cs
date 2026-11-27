using System.Text.Json;
using System.Text.Json.Serialization;

namespace SendDart;

/// <summary>
/// Thrown when the SendDart API returns a non-2xx response (or the response
/// cannot be reached/parsed). Carries the API error shape:
/// <c>{ statusCode, name, message }</c>.
/// </summary>
/// <remarks>
/// Some errors are a superset of that envelope. The additive fields are surfaced
/// as typed properties, and are <c>null</c> on an ordinary error:
/// <list type="bullet">
///   <item><see cref="Limit"/> — plan/quota rejections (<c>plan_limit_reached</c>,
///   <c>daily_quota_exceeded</c>, <c>monthly_quota_exceeded</c>,
///   <c>contact_limit_reached</c>, <c>ai_credits_exceeded</c>,
///   <c>automation_quota_exceeded</c>) say WHICH cap was hit.</item>
///   <item><see cref="Reputation"/> — reputation gates (<c>reputation_paused</c>,
///   <c>reputation_limit_exceeded</c>).</item>
///   <item><see cref="Sent"/> / <see cref="SentCount"/> — a
///   <c>POST /emails/batch</c> that failed part way through, naming the emails
///   that DID go out; <see cref="FailedIndex"/> the email that stopped it and
///   <see cref="Errors"/> the ones left out as unmailable.</item>
///   <item><see cref="Waiting"/> / <see cref="Oldest"/> — 409
///   <c>waiting_enrollments</c> on an automation update that would re-enable
///   it with contacts left waiting; repeat with <c>on_waiting</c>.</item>
/// </list>
/// The failed response's headers are on <see cref="Headers"/> (parsed rate-limit
/// headers on <see cref="RateLimit"/>).
/// Anything else the body carried stays reachable through <see cref="Extra"/>.
/// <para>
/// Three names are raised by the client itself, with <see cref="StatusCode"/> 0
/// because no response is involved: <c>network_error</c> (a timeout — see
/// <see cref="IsTimeout"/> — DNS failure, refused or reset connection; never
/// retried automatically), <c>validation_error</c> for an id that is empty,
/// <c>.</c> or <c>..</c>, and, with the real 2xx status, <c>invalid_response</c>
/// when a successful answer could not be read (its body is on
/// <see cref="RawBody"/>).
/// </para>
/// Branch on <see cref="Name"/> together with <see cref="StatusCode"/>, never on
/// <see cref="Exception.Message"/> — message text is scrubbed server-side and is
/// not a stable contract.
/// </remarks>
public class SendDartException : Exception
{
    /// <summary>HTTP status code of the failed response (0 for network errors).</summary>
    public int StatusCode { get; }

    /// <summary>
    /// <c>true</c> when this <c>network_error</c> is the per-attempt timeout
    /// firing (the <see cref="Exception.InnerException"/> is then a
    /// <see cref="TimeoutException"/>). Before 1.2.0 a timeout carried
    /// <see cref="Name"/> <c>"timeout"</c>; it is now <c>"network_error"</c>, like
    /// every other SendDart SDK, and this property is how to tell the two apart.
    /// </summary>
    public bool IsTimeout => InnerException is TimeoutException;

    /// <summary>
    /// The raw response body when a 2xx answer could not be read
    /// (<c>invalid_response</c>), else <c>null</c>. The request itself
    /// SUCCEEDED — for a send, the email went out — so inspect this (it usually
    /// still names the id) before repeating the call.
    /// </summary>
    public string? RawBody { get; private set; }

    internal SendDartException WithRawBody(string body)
    {
        RawBody = body;
        return this;
    }

    /// <summary>Machine-readable error name, e.g. <c>validation_error</c> or <c>not_found</c>.</summary>
    public string Name { get; }

    /// <summary>
    /// Every field the error body carried beyond <c>statusCode</c>, <c>name</c>
    /// and <c>message</c>, unparsed. Empty when the response was not a JSON
    /// object. Use it to read fields newer than this SDK version.
    /// </summary>
    public IReadOnlyDictionary<string, JsonElement> Extra { get; }

    /// <summary>
    /// The plan/quota cap this request hit, or <c>null</c> when the error is not
    /// a limit error. Tells you WHICH quota ran out (<c>Kind</c>), how much of it
    /// was used, and the cheapest plan that would fit.
    /// </summary>
    public PlanLimitDetail? Limit { get; }

    /// <summary>
    /// The reputation-gate detail on <c>reputation_paused</c> /
    /// <c>reputation_limit_exceeded</c>, else <c>null</c>.
    /// </summary>
    public ReputationDetail? Reputation { get; }

    /// <summary>
    /// The emails that were already sent before a batch failed part way through
    /// (<c>POST /emails/batch</c> with an <c>Idempotency-Key</c>), else
    /// <c>null</c>. Do NOT resend these.
    /// </summary>
    public IReadOnlyList<EmailCreated>? Sent { get; }

    /// <summary>
    /// How many emails went out before a batch failed part way through, else
    /// <c>null</c>. Falls back to <see cref="Sent"/>'s length when the body
    /// carried the list but not the count.
    /// </summary>
    public int? SentCount { get; }

    /// <summary>
    /// <c>POST /emails/batch</c>: the emails left out because they could not be
    /// mailed at all, by position in the request — on a batch that failed part
    /// way, or the 422 when none could be sent — else <c>null</c>.
    /// </summary>
    public IReadOnlyList<BatchItemError>? Errors { get; }

    /// <summary>
    /// <c>POST /emails/batch</c> failed part way through: the position (0-based)
    /// of the email that stopped it, else <c>null</c>. Emails after it were not sent.
    /// </summary>
    public int? FailedIndex { get; }

    /// <summary>Original logical email for a failed or unconfirmed send. Inspect before resending.</summary>
    public string? Id { get; }
    /// <summary>Reserved batch prefix, including unconfirmed provider handoffs.</summary>
    public IReadOnlyList<EmailCreated>? Reserved { get; }
    /// <summary>Items never attempted; does not count unconfirmed reserved items.</summary>
    public int? UnsentCount { get; }

    /// <summary>
    /// On 409 <c>waiting_enrollments</c> (turning an automation back on while
    /// contacts have waited more than an hour): how many contacts are waiting,
    /// else <c>null</c>. Repeat the update with
    /// <see cref="AutomationUpdateOptions.OnWaiting"/> set. Not retryable as-is.
    /// </summary>
    public int? Waiting { get; }

    /// <summary>
    /// On 409 <c>waiting_enrollments</c>: the oldest waiting contact's due time
    /// (ISO 8601), else <c>null</c>.
    /// </summary>
    public string? Oldest { get; }

    /// <summary>
    /// The failed response's headers, keyed case-insensitively; empty when no
    /// response arrived (<c>network_error</c>). Most useful on a
    /// 429 — see <see cref="RateLimit"/>.
    /// </summary>
    public IReadOnlyDictionary<string, string> Headers { get; internal set; } = EmptyHeaders;

    /// <summary>
    /// The failed response's <c>RateLimit-*</c> / <c>Retry-After</c> headers,
    /// parsed; <c>null</c> when it carried none (or no response arrived).
    /// </summary>
    public RateLimitInfo? RateLimit { get; internal set; }

    /// <summary>Attach the response the error came from (headers + rate limit).</summary>
    internal SendDartException WithResponse(SendDartResponseInfo response)
    {
        Headers = response.Headers;
        RateLimit = response.RateLimit;
        return this;
    }

    private static readonly IReadOnlyDictionary<string, string> EmptyHeaders =
        new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);

    public SendDartException(int statusCode, string name, string message)
        : this(statusCode, name, message, (IReadOnlyDictionary<string, JsonElement>?)null)
    {
    }

    public SendDartException(int statusCode, string name, string message, Exception innerException)
        : base(message, innerException)
    {
        StatusCode = statusCode;
        Name = name;
        Extra = EmptyExtra;
    }

    /// <param name="statusCode">HTTP status of the failed response.</param>
    /// <param name="name">The error body's machine-readable <c>name</c>.</param>
    /// <param name="message">The error body's <c>message</c>.</param>
    /// <param name="extra">
    /// The additive fields of the parsed error body (everything except
    /// <c>statusCode</c> / <c>name</c> / <c>message</c>), or <c>null</c> when the
    /// response was not a JSON object.
    /// </param>
    public SendDartException(int statusCode, string name, string message, IReadOnlyDictionary<string, JsonElement>? extra)
        : base(message)
    {
        StatusCode = statusCode;
        Name = name;
        Extra = extra ?? EmptyExtra;

        Limit = Read<PlanLimitDetail>(Extra, "limit");
        Reputation = Read<ReputationDetail>(Extra, "reputation");
        Sent = Read<List<EmailCreated>>(Extra, "sent");
        SentCount = ReadSentCount(Extra, Sent);
        Id = Read<string>(Extra, "id");
        Reserved = Read<List<EmailCreated>>(Extra, "reserved");
        UnsentCount = Extra.TryGetValue("unsent_count", out var count) && count.ValueKind == JsonValueKind.Number && count.TryGetInt32(out var value) ? value : null;
        Waiting = Extra.TryGetValue("waiting", out var waiting) && waiting.ValueKind == JsonValueKind.Number && waiting.TryGetInt32(out var waitingCount) ? waitingCount : null;
        Oldest = Extra.TryGetValue("oldest", out var oldest) && oldest.ValueKind == JsonValueKind.String ? oldest.GetString() : null;
        Errors = Read<List<BatchItemError>>(Extra, "errors");
        FailedIndex = Extra.TryGetValue("failed_index", out var failedIndex) && failedIndex.ValueKind == JsonValueKind.Number && failedIndex.TryGetInt32(out var index) ? index : null;
    }

    private static readonly IReadOnlyDictionary<string, JsonElement> EmptyExtra =
        new Dictionary<string, JsonElement>();

    /// <summary>
    /// Deserialize one additive field, tolerating a shape this SDK version does
    /// not know: a field we cannot parse becomes <c>null</c> rather than costing
    /// the caller the whole exception. The raw value is still in <see cref="Extra"/>.
    /// </summary>
    private static T? Read<T>(IReadOnlyDictionary<string, JsonElement> extra, string key) where T : class
    {
        if (!extra.TryGetValue(key, out var element) || element.ValueKind is JsonValueKind.Null or JsonValueKind.Undefined)
        {
            return null;
        }
        try
        {
            return element.Deserialize<T>(SendDartJson.Options);
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private static int? ReadSentCount(IReadOnlyDictionary<string, JsonElement> extra, IReadOnlyList<EmailCreated>? sent)
    {
        if (extra.TryGetValue("sent_count", out var element)
            && element.ValueKind == JsonValueKind.Number
            && element.TryGetInt32(out var count))
        {
            return count;
        }
        return sent?.Count;
    }
}

/// <summary>
/// The plan/quota cap attached to a limit rejection (see
/// <see cref="SendDartException.Limit"/>).
/// </summary>
public class PlanLimitDetail
{
    /// <summary>
    /// Which cap was hit: <c>emails_daily</c>, <c>emails_monthly</c>,
    /// <c>domains</c>, <c>automation_runs</c>, <c>ai_credits</c>,
    /// <c>contacts</c> or <c>campaign_preflight</c>. Treat it as an open set.
    /// </summary>
    [JsonPropertyName("kind")]
    public string Kind { get; set; } = null!;

    /// <summary>How much of the allowance is already consumed.</summary>
    [JsonPropertyName("used")]
    public long Used { get; set; }

    /// <summary>The allowance itself.</summary>
    [JsonPropertyName("limit")]
    public long Limit { get; set; }

    /// <summary>How much this request asked for.</summary>
    [JsonPropertyName("requested")]
    public long? Requested { get; set; }

    /// <summary>What is left of the allowance.</summary>
    [JsonPropertyName("remaining")]
    public long? Remaining { get; set; }

    /// <summary>Rolling window the cap is measured over: <c>24h</c> or <c>30d</c>.</summary>
    [JsonPropertyName("period")]
    public string? Period { get; set; }

    /// <summary>The plan the account is on.</summary>
    [JsonPropertyName("plan")]
    public PlanRef? Plan { get; set; }

    /// <summary>The cheapest plan that would fit, or <c>null</c> when only Enterprise does.</summary>
    [JsonPropertyName("next_plan")]
    public NextPlanRef? NextPlan { get; set; }

    /// <summary>Top-up credits — present only for the email-quota kinds.</summary>
    [JsonPropertyName("credits")]
    public PlanLimitCredits? Credits { get; set; }
}

/// <summary>The account's current plan, as named on a limit error.</summary>
public class PlanRef
{
    [JsonPropertyName("id")]
    public string Id { get; set; } = null!;

    [JsonPropertyName("name")]
    public string Name { get; set; } = null!;
}

/// <summary>The cheapest plan that would clear the cap, with its allowances.</summary>
public class NextPlanRef : PlanRef
{
    /// <summary>Price in the minor unit of <see cref="Currency"/> (e.g. cents).</summary>
    [JsonPropertyName("amount")]
    public int Amount { get; set; }

    [JsonPropertyName("currency")]
    public string Currency { get; set; } = null!;

    [JsonPropertyName("monthly_emails")]
    public long MonthlyEmails { get; set; }

    [JsonPropertyName("daily_emails")]
    public long DailyEmails { get; set; }

    [JsonPropertyName("domains")]
    public long Domains { get; set; }

    [JsonPropertyName("contacts")]
    public long Contacts { get; set; }

    [JsonPropertyName("ai_credits")]
    public long AiCredits { get; set; }

    [JsonPropertyName("automation_runs")]
    public long AutomationRuns { get; set; }
}

/// <summary>Top-up credit balance offered alongside an email-quota rejection.</summary>
public class PlanLimitCredits
{
    [JsonPropertyName("balance")]
    public long Balance { get; set; }

    [JsonPropertyName("needed")]
    public long Needed { get; set; }

    [JsonPropertyName("purchasable")]
    public bool Purchasable { get; set; }

    /// <summary>Credits sold per unit (e.g. 1000 emails).</summary>
    [JsonPropertyName("unit")]
    public long Unit { get; set; }

    [JsonPropertyName("amount_per_unit_cents")]
    public int AmountPerUnitCents { get; set; }
}

/// <summary>
/// The reputation-gate detail attached to <c>reputation_paused</c> /
/// <c>reputation_limit_exceeded</c> (see <see cref="SendDartException.Reputation"/>).
/// </summary>
public class ReputationDetail
{
    /// <summary>Whether waiting and retrying can succeed.</summary>
    [JsonPropertyName("retryable")]
    public bool Retryable { get; set; }

    /// <summary>What the gate applies to: <c>tenant</c>, <c>domain</c> or <c>platform</c>.</summary>
    [JsonPropertyName("scope")]
    public string? Scope { get; set; }

    /// <summary>The reputation status that triggered the gate.</summary>
    [JsonPropertyName("status")]
    public string? Status { get; set; }

    /// <summary>The specific tenant/domain the scope refers to.</summary>
    [JsonPropertyName("scope_key")]
    public string? ScopeKey { get; set; }

    [JsonPropertyName("hourly_limit")]
    public long? HourlyLimit { get; set; }

    [JsonPropertyName("daily_limit")]
    public long? DailyLimit { get; set; }

    [JsonPropertyName("hourly_used")]
    public long? HourlyUsed { get; set; }

    [JsonPropertyName("daily_used")]
    public long? DailyUsed { get; set; }

    /// <summary>When sending may resume.</summary>
    [JsonPropertyName("retry_at")]
    public string? RetryAt { get; set; }

    [JsonPropertyName("support_email")]
    public string? SupportEmail { get; set; }

    /// <summary>
    /// Why sending is limited: <c>warming_up</c>, <c>top_stage</c>,
    /// <c>complaint_throttle</c>, <c>bounce_throttle</c>, <c>review_throttle</c>,
    /// <c>paused</c>, <c>blocked</c>, <c>platform_safety</c>,
    /// <c>domain_unavailable</c> or <c>duplicate_send</c>. Treat it as an open set.
    /// </summary>
    [JsonPropertyName("reason")]
    public string? Reason { get; set; }

    /// <summary><c>complaints</c>, <c>bounces</c> or <c>review</c>, or <c>null</c>.</summary>
    [JsonPropertyName("cause")]
    public string? Cause { get; set; }

    /// <summary>The warm-up stage the sender is on.</summary>
    [JsonPropertyName("stage")]
    public int? Stage { get; set; }

    /// <summary>The highest warm-up stage.</summary>
    [JsonPropertyName("max_stage")]
    public int? MaxStage { get; set; }

    /// <summary>How many recipients this request asked for.</summary>
    [JsonPropertyName("requested")]
    public long? Requested { get; set; }

    /// <summary>The window that ran out: <c>hourly</c> or <c>daily</c>.</summary>
    [JsonPropertyName("limit_window")]
    public string? LimitWindow { get; set; }

    /// <summary>
    /// The next warm-up stage and the progress towards it, or <c>null</c> —
    /// the same shape as on <see cref="ISendDart.ReputationRetrieveAsync"/>.
    /// </summary>
    [JsonPropertyName("next_stage")]
    public NextStage? NextStage { get; set; }

    /// <summary>
    /// What lifts the limit: <c>next_stage</c>, <c>window</c>, <c>recovery</c>,
    /// <c>review</c> or <c>retry</c>.
    /// </summary>
    [JsonPropertyName("lifted_by")]
    public string? LiftedBy { get; set; }

    /// <summary>A sentence saying when the limit lifts.</summary>
    [JsonPropertyName("lifts_when")]
    public string? LiftsWhen { get; set; }

    /// <summary>Any reputation field newer than this SDK version.</summary>
    [JsonExtensionData]
    public Dictionary<string, JsonElement>? Extra { get; set; }
}
