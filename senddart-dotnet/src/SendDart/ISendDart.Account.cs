namespace SendDart;

public partial interface ISendDart
{
    // ---- Account ----

    /// <summary>
    /// The account this API key belongs to: id, email, effective plan (lapse-aware;
    /// <c>StoredPlan</c> is the purchased one), status and timezone. Read scope.
    /// GET /user
    /// </summary>
    Task<Account> AccountRetrieveAsync(CancellationToken cancellationToken = default);

    // ---- API keys ----
    //
    // Listing needs read scope. Creating, updating and revoking need a
    // FULL-ACCESS key (or a dashboard session): a sending-only key is refused
    // with 401 restricted_api_key, so a leaked sending key cannot mint itself
    // a wider one.

    /// <summary>
    /// List API keys (non-secret display prefixes only; revoked keys excluded).
    /// Omitting <paramref name="pagination"/> asks for the whole inventory in one
    /// response, but the route still caps it at 1,000 rows and reports the
    /// truncation through <c>HasMore</c> — keep walking with <c>After</c> while
    /// that is true rather than assuming a single page is complete.
    /// GET /api-keys
    /// </summary>
    Task<ListResponse<ApiKey>> ApiKeyListAsync(PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Create a key. <see cref="ApiKeyCreated.Token"/> is the full secret,
    /// returned only here. 429 <c>rate_limit_exceeded</c> / <c>max_active_keys</c>
    /// over the create caps. POST /api-keys
    /// </summary>
    Task<ApiKeyCreated> ApiKeyCreateAsync(ApiKeyCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Rename a key or change its permission / domain restriction. PATCH /api-keys/:id</summary>
    Task<ApiKey> ApiKeyUpdateAsync(string apiKeyId, ApiKeyUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Revoke a key; it stops authenticating at once. DELETE /api-keys/:id</summary>
    Task<RemovedResponse> ApiKeyDeleteAsync(string apiKeyId, CancellationToken cancellationToken = default);

    // ---- Usage ----

    /// <summary>
    /// The account's usage meters and limits (transactional, marketing, team);
    /// a null <c>Limit</c> means unlimited. Any key that can read. GET /usage
    /// </summary>
    Task<Usage> UsageRetrieveAsync(CancellationToken cancellationToken = default);

    // ---- Reputation ----

    /// <summary>
    /// The account's sending capacity: warm-up stage, hourly and daily limits,
    /// any throttle and what lifts it — for the account and for each domain
    /// with its own state. A null <c>Limit</c> means no limit. Any key that can
    /// read. GET /reputation
    /// </summary>
    Task<SendingCapacity> ReputationRetrieveAsync(CancellationToken cancellationToken = default);

    // ---- Logs ----

    /// <summary>
    /// List API request logs. Cursor-paginated with optional server-side
    /// method/status filters. GET /logs
    /// </summary>
    Task<ListResponse<LogEntry>> LogListAsync(LogListOptions? options = null, CancellationToken cancellationToken = default);

    /// <summary>Retrieve a log entry with request/response bodies. GET /logs/:id</summary>
    Task<LogEntry> LogRetrieveAsync(string logId, CancellationToken cancellationToken = default);

    // ---- Polls (read-only results of the in-email poll widget) ----

    /// <summary>One summary row per email that has poll responses. GET /polls</summary>
    Task<ListResponse<Poll>> PollListAsync(PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>The aggregated answer breakdown for one email. GET /polls/:emailId</summary>
    Task<PollResult> PollRetrieveAsync(string emailId, CancellationToken cancellationToken = default);
}
