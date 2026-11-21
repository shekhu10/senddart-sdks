using System.Runtime.CompilerServices;

namespace SendDart;

/// <summary>
/// Walks a cursor-paginated list for you: requests a page, yields its rows,
/// then requests the next page with <c>After</c> = the last row's id, while
/// <c>has_more</c> is true.
/// <code>
/// await foreach (var campaign in SendDartPagination.ListAllAsync(
///     (page, ct) =&gt; senddart.CampaignListAsync(page, ct), c =&gt; c.Id))
/// {
///     Console.WriteLine(campaign.Name);
/// }
/// </code>
/// For a list method that takes its own options type, copy the page's
/// <c>Limit</c> / <c>After</c> across:
/// <code>
/// SendDartPagination.ListAllAsync(
///     (page, ct) =&gt; senddart.EmailListAsync(new EmailListOptions { Limit = page.Limit, After = page.After, Status = "bounced" }, ct),
///     e =&gt; e.Id);
/// </code>
/// </summary>
public static class SendDartPagination
{
    /// <summary>Largest page size the API accepts.</summary>
    public const int MaxPageSize = 100;

    /// <summary>
    /// Enumerate every row of a list, one page request at a time (pages are
    /// fetched lazily as you iterate; stop early with <c>break</c>).
    /// </summary>
    /// <typeparam name="T">The row type.</typeparam>
    /// <param name="listPage">Fetches one page for the given <see cref="PaginationOptions"/> (only <c>Limit</c> and <c>After</c> are set).</param>
    /// <param name="cursorOf">The row's id, used as the next <c>After</c> cursor.</param>
    /// <param name="pageSize">Rows per request, 1–100 (default 100).</param>
    /// <param name="cancellationToken">Cancels the enumeration and the in-flight request.</param>
    public static async IAsyncEnumerable<T> ListAllAsync<T>(
        Func<PaginationOptions, CancellationToken, Task<ListResponse<T>>> listPage,
        Func<T, string> cursorOf,
        int pageSize = MaxPageSize,
        [EnumeratorCancellation] CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(listPage);
        ArgumentNullException.ThrowIfNull(cursorOf);
        if (pageSize is < 1 or > MaxPageSize)
        {
            throw new ArgumentOutOfRangeException(nameof(pageSize), pageSize, "pageSize must be 1–100.");
        }

        string? after = null;
        while (true)
        {
            var page = await listPage(new PaginationOptions { Limit = pageSize, After = after }, cancellationToken).ConfigureAwait(false);
            foreach (var row in page.Data)
            {
                yield return row;
            }
            // An empty page, or one whose cursor would not advance, ends the walk
            // even if has_more claims otherwise — never loop on the same page.
            if (!page.HasMore || page.Data.Count == 0) yield break;
            var next = cursorOf(page.Data[^1]);
            if (string.IsNullOrEmpty(next) || next == after) yield break;
            after = next;
        }
    }
}
