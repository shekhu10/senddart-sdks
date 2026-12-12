namespace SendDart;

/// <summary>Optional configuration for <see cref="SendDartClient"/>.</summary>
public class SendDartClientOptions
{
    /// <summary>Preferred language for product messages returned by the API.</summary>
    public string? Locale { get; set; }

    /// <summary>API host override. Defaults to <c>https://www.senddart.com/api</c>.</summary>
    public string BaseUrl { get; set; } = SendDartClient.DefaultBaseUrl;

    /// <summary>
    /// Supply your own <see cref="System.Net.Http.HttpClient"/> (e.g. from
    /// IHttpClientFactory). When set, the client is NOT disposed by the SDK.
    /// Its own <see cref="System.Net.Http.HttpClient.Timeout"/> (100 s unless you
    /// change it) still applies on top of <see cref="Timeout"/> — set it to
    /// <see cref="System.Threading.Timeout.InfiniteTimeSpan"/> so the long-running
    /// routes can use their 120-300 s floors.
    /// </summary>
    public HttpClient? HttpClient { get; set; }

    /// <summary>
    /// Supply a custom <see cref="HttpMessageHandler"/> (e.g. a test stub).
    /// Ignored when <see cref="HttpClient"/> is set.
    /// </summary>
    public HttpMessageHandler? HttpMessageHandler { get; set; }

    /// <summary>
    /// Per-request timeout applied to every attempt (a retry gets a fresh
    /// timeout). Defaults to 30 seconds. Set to <see cref="System.TimeSpan.Zero"/>
    /// to disable the timeout. A few long-running POSTs wait at least their own
    /// floor whatever this says: batch send, contacts batch, sheet import and AI
    /// automation creation 120 s; contact import / import preview and segment
    /// move 300 s. A longer value here wins, and Zero stays off. A timeout
    /// surfaces as <see cref="SendDartException"/> <c>network_error</c> with
    /// <see cref="SendDartException.IsTimeout"/> set, and is never retried.
    /// </summary>
    public TimeSpan Timeout { get; set; } = TimeSpan.FromSeconds(30);

    /// <summary>
    /// Maximum number of automatic retries for retryable responses (HTTP 429 and
    /// 503 only). Defaults to 2 (up to 3 total attempts). Set to 0 to disable.
    /// A 429 is retried only when it is a rate limit (<c>rate_limit_exceeded</c>,
    /// or a <c>reputation_limit_exceeded</c> the response marks retryable) —
    /// never a quota or cap — and a <c>Retry-After</c> over 30 s is not waited
    /// out: the error is thrown at once with the wait on
    /// <see cref="SendDartException.RateLimit"/>.
    /// </summary>
    public int MaxRetries { get; set; } = 2;
}
