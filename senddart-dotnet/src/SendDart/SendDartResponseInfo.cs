using System.Globalization;
using System.Net.Http.Headers;

namespace SendDart;

/// <summary>
/// What the API answered on the wire for one request: the HTTP status and the
/// response headers, plus the rate-limit headers parsed into
/// <see cref="RateLimitInfo"/>. Read it from
/// <see cref="ISendDart.LastResponse"/> after a call, or from
/// <see cref="SendDartException.Headers"/> / <see cref="SendDartException.RateLimit"/>
/// when the call threw. Immutable.
/// </summary>
public sealed class SendDartResponseInfo
{
    internal SendDartResponseInfo(int statusCode, IReadOnlyDictionary<string, string> headers)
    {
        StatusCode = statusCode;
        Headers = headers;
        RateLimit = RateLimitInfo.From(headers);
    }

    /// <summary>HTTP status of the response.</summary>
    public int StatusCode { get; }

    /// <summary>
    /// Every response header (and content header), keyed case-insensitively.
    /// A header that appeared more than once is joined with <c>", "</c>.
    /// </summary>
    public IReadOnlyDictionary<string, string> Headers { get; }

    /// <summary>
    /// <c>RateLimit-Limit</c> / <c>RateLimit-Remaining</c> / <c>RateLimit-Reset</c>
    /// / <c>Retry-After</c>, parsed; <c>null</c> when the response carried none of them.
    /// </summary>
    public RateLimitInfo? RateLimit { get; }

    internal static SendDartResponseInfo From(HttpResponseMessage response)
        => new((int)response.StatusCode, ReadHeaders(response));

    internal static IReadOnlyDictionary<string, string> ReadHeaders(HttpResponseMessage response)
    {
        var headers = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        Add(headers, response.Headers);
        if (response.Content is not null)
        {
            Add(headers, response.Content.Headers);
        }
        return headers;
    }

    private static void Add(Dictionary<string, string> target, HttpHeaders source)
    {
        foreach (var (name, values) in source)
        {
            target[name] = string.Join(", ", values);
        }
    }
}

/// <summary>
/// The rate-limit headers of one response. Every member is <c>null</c> when its
/// header was absent or not a number. The <c>/emails</c> send routes carry the
/// <c>RateLimit-*</c> trio on every answer and <c>Retry-After</c> on a 429; other
/// routes may carry only <c>Retry-After</c> (e.g. a 503 <c>contacts_busy</c>).
/// </summary>
public sealed class RateLimitInfo
{
    /// <summary><c>RateLimit-Limit</c>: requests allowed in the current window.</summary>
    public long? Limit { get; init; }

    /// <summary><c>RateLimit-Remaining</c>: requests left in the current window.</summary>
    public long? Remaining { get; init; }

    /// <summary><c>RateLimit-Reset</c>: seconds until the window resets.</summary>
    public long? Reset { get; init; }

    /// <summary>
    /// <c>Retry-After</c> as a wait: delta-seconds, or the time left until the
    /// HTTP-date it named (never negative). Not capped — the client's own retry
    /// loop caps its waits at 30s separately.
    /// </summary>
    public TimeSpan? RetryAfter { get; init; }

    internal static RateLimitInfo? From(IReadOnlyDictionary<string, string> headers)
    {
        var info = new RateLimitInfo
        {
            Limit = Number(headers, "RateLimit-Limit"),
            Remaining = Number(headers, "RateLimit-Remaining"),
            Reset = Number(headers, "RateLimit-Reset"),
            RetryAfter = RetryAfterOf(headers),
        };
        return info.Limit is null && info.Remaining is null && info.Reset is null && info.RetryAfter is null ? null : info;
    }

    private static long? Number(IReadOnlyDictionary<string, string> headers, string name)
        => headers.TryGetValue(name, out var raw)
            && long.TryParse(raw.Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var value)
            ? value : null;

    private static TimeSpan? RetryAfterOf(IReadOnlyDictionary<string, string> headers)
    {
        if (!headers.TryGetValue("Retry-After", out var raw)) return null;
        raw = raw.Trim();
        if (long.TryParse(raw, NumberStyles.Integer, CultureInfo.InvariantCulture, out var seconds))
        {
            return TimeSpan.FromSeconds(Math.Max(0, seconds));
        }
        if (DateTimeOffset.TryParse(raw, CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var date))
        {
            var wait = date - DateTimeOffset.UtcNow;
            return wait < TimeSpan.Zero ? TimeSpan.Zero : wait;
        }
        return null;
    }
}
