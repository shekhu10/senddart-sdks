namespace SendDart;

public partial class SendDartClient
{
    public Task<Suppression> SuppressionCreateAsync(SuppressionCreateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<Suppression>(HttpMethod.Post, "/suppressions", options, null, cancellationToken);
    }

    public Task<ListResponse<Suppression>> SuppressionListAsync(SuppressionListOptions? options = null, CancellationToken cancellationToken = default)
    {
        var query = Paginate(options);
        var filters = Query(
            ("origin", options?.Origin),
            ("search", options?.Search),
            ("created_after", options?.CreatedAfter),
            ("created_before", options?.CreatedBefore));
        if (filters.Length > 0) query += query.Length == 0 ? filters : "&" + filters[1..];
        return RequestAsync<ListResponse<Suppression>>(HttpMethod.Get, "/suppressions" + query, null, null, cancellationToken);
    }

    public Task<Suppression> SuppressionRetrieveAsync(string suppressionIdOrEmail, CancellationToken cancellationToken = default)
        => RequestAsync<Suppression>(HttpMethod.Get, $"/suppressions/{E(suppressionIdOrEmail)}", null, null, cancellationToken);

    public Task<SuppressionDeleted> SuppressionDeleteAsync(string suppressionIdOrEmail, CancellationToken cancellationToken = default)
        => RequestAsync<SuppressionDeleted>(HttpMethod.Delete, $"/suppressions/{E(suppressionIdOrEmail)}", null, null, cancellationToken);

    public Task<SuppressionBatchAddResult> SuppressionBatchAddAsync(SuppressionBatchAddOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<SuppressionBatchAddResult>(HttpMethod.Post, "/suppressions/batch/add", options, null, cancellationToken);
    }

    public Task<ListResponse<Suppression>> SuppressionBatchRemoveAsync(SuppressionBatchRemoveOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<ListResponse<Suppression>>(HttpMethod.Post, "/suppressions/batch/remove", options, null, cancellationToken);
    }
}
