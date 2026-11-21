namespace SendDart;

// The suppression list: addresses SendDart will not send to. Changes raise the
// suppression.added / suppression.removed webhooks. Writes need write scope.
public partial interface ISendDart
{
    /// <summary>
    /// Add one address (origin <c>manual</c>). Adding one that is already
    /// listed is not an error: the row that is there comes back (200 instead
    /// of 201). POST /suppressions
    /// </summary>
    Task<Suppression> SuppressionCreateAsync(SuppressionCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>The suppression list, newest first. GET /suppressions</summary>
    Task<ListResponse<Suppression>> SuppressionListAsync(SuppressionListOptions? options = null, CancellationToken cancellationToken = default);

    /// <summary>One suppression, by its id or by address (the account-wide row first). GET /suppressions/:id_or_email</summary>
    Task<Suppression> SuppressionRetrieveAsync(string suppressionIdOrEmail, CancellationToken cancellationToken = default);

    /// <summary>
    /// Remove a suppression; by address it removes every row for that address
    /// (account-wide and per sending domain). DELETE /suppressions/:id_or_email
    /// </summary>
    Task<SuppressionDeleted> SuppressionDeleteAsync(string suppressionIdOrEmail, CancellationToken cancellationToken = default);

    /// <summary>
    /// Add up to 1,000 addresses; <c>Skipped</c> says why any were not
    /// (<c>invalid</c>, <c>duplicate</c>, <c>already_listed</c>).
    /// POST /suppressions/batch/add
    /// </summary>
    Task<SuppressionBatchAddResult> SuppressionBatchAddAsync(SuppressionBatchAddOptions options, CancellationToken cancellationToken = default);

    /// <summary>Remove up to 1,000 suppressions by id and/or address. POST /suppressions/batch/remove</summary>
    Task<ListResponse<Suppression>> SuppressionBatchRemoveAsync(SuppressionBatchRemoveOptions options, CancellationToken cancellationToken = default);
}
