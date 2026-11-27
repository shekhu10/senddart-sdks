namespace SendDart;

/// <summary>
/// The SendDart API client surface — one flat async method per operation.
/// <code>
/// ISendDart senddart = SendDartClient.Create("mb_xxxxxxxxx");
/// await senddart.EmailSendAsync(new EmailMessage
/// {
///     From = "Acme &lt;hello@yourdomain.com&gt;",
///     To = "user@example.com",
///     Subject = "Hello",
///     HtmlBody = "&lt;p&gt;Hi&lt;/p&gt;",
/// });
/// </code>
/// Non-2xx API responses throw <see cref="SendDartException"/> with the
/// parsed StatusCode / Name / Message.
/// </summary>
public partial interface ISendDart
{
    // ---- Response metadata ----

    /// <summary>
    /// Status and headers of the most recent response this client received
    /// (success or error), including the parsed <c>RateLimit-*</c> /
    /// <c>Retry-After</c> headers; <c>null</c> before the first response. A
    /// retried 429/503 attempt is not recorded — only each call's final answer.
    /// <para>
    /// The client is shared, so with calls in flight concurrently this is
    /// whichever finished last. For per-call accuracy under concurrency, read
    /// <see cref="SendDartException.Headers"/> / <see cref="SendDartException.RateLimit"/>
    /// on failures, or use one client per worker.
    /// </para>
    /// </summary>
    SendDartResponseInfo? LastResponse { get; }

    // ---- Emails ----

    /// <summary>Send a single email. POST /emails</summary>
    /// <param name="message">The email to send.</param>
    /// <param name="idempotencyKey">
    /// Optional <c>Idempotency-Key</c> for safely retrying the send. Must be
    /// 1–255 characters after the server trims it
    /// (<see cref="SendDartClient.MaxIdempotencyKeyLength"/>); the server —
    /// not this client — rejects anything outside that range with
    /// 400 <c>invalid_idempotency_key</c>. Replaying the key returns the
    /// original result; reusing it with a different payload is a
    /// 409 <c>invalid_idempotent_request</c>.
    /// </param>
    /// <param name="cancellationToken">Token to cancel the request.</param>
    Task<EmailCreated> EmailSendAsync(EmailMessage message, string? idempotencyKey = null, CancellationToken cancellationToken = default);

    /// <summary>Send up to 100 emails in one request. POST /emails/batch</summary>
    [Obsolete("Use the BatchEmailMessage overload — batch items reject attachments and scheduled_at (send those individually via EmailSendAsync), which BatchEmailMessage enforces at compile time.")]
    Task<List<EmailCreated>> EmailBatchAsync(IEnumerable<EmailMessage> messages, string? idempotencyKey = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Send up to 100 emails in one request, returning just the created ids.
    /// Batch items reject <c>attachments</c> and <c>scheduled_at</c> — send those
    /// individually via <see cref="EmailSendAsync"/>.
    /// <paramref name="idempotencyKey"/> follows the same 1–255 character rule as
    /// <see cref="EmailSendAsync"/>. POST /emails/batch
    /// <para>
    /// The ids alone do NOT say whether the mail has gone out: a batch of 41–100
    /// is accepted and delivered in the BACKGROUND, and this overload cannot
    /// report that. Use <see cref="EmailBatchSendAsync"/> and read
    /// <see cref="BatchSendResponse.Queued"/> when that distinction matters.
    /// </para>
    /// </summary>
    Task<List<EmailCreated>> EmailBatchAsync(IEnumerable<BatchEmailMessage> messages, string? idempotencyKey = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Send up to 100 emails in one request and return the API's FULL answer —
    /// the created ids plus whether the batch was queued rather than sent inline.
    /// POST /emails/batch
    /// </summary>
    /// <remarks>
    /// <para>
    /// Identical request to <see cref="EmailBatchAsync(IEnumerable{BatchEmailMessage}, string, CancellationToken)"/>;
    /// the difference is the response. A batch of 1–40 is sent while the request
    /// is open (<see cref="BatchSendResponse.Queued"/> false); 41–100 are written
    /// as due-now sends and delivered in the background
    /// (<see cref="BatchSendResponse.Queued"/> true), so nothing has been
    /// transmitted when the call returns. Both are success.
    /// </para>
    /// <para>
    /// An inline batch near the 40 boundary can take ~100s server-side, well past
    /// this client's 30s default <see cref="SendDartClientOptions.Timeout"/> —
    /// raise it for batches that large, and always pass
    /// <paramref name="idempotencyKey"/>, because a client that gives up
    /// mid-request cannot otherwise tell what was already sent.
    /// </para>
    /// </remarks>
    /// <param name="messages">The emails to send (max 100).</param>
    /// <param name="idempotencyKey">
    /// Optional <c>Idempotency-Key</c>; same 1–255 character rule as
    /// <see cref="EmailSendAsync"/>. On a partial failure the recorded answer
    /// names the emails that DID go out — see <see cref="SendDartException.Sent"/>.
    /// </param>
    /// <param name="cancellationToken">Token to cancel the request.</param>
    Task<BatchSendResponse> EmailBatchSendAsync(IEnumerable<BatchEmailMessage> messages, string? idempotencyKey = null, CancellationToken cancellationToken = default);

    /// <summary>List sent emails (trimmed rows — see <see cref="SentEmailListItem"/>). GET /emails</summary>
    Task<ListResponse<SentEmailListItem>> EmailListAsync(PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// List sent emails with optional server-side <c>campaign_id</c> /
    /// <c>automation_id</c> / <c>source</c> / <c>domain_id</c> / <c>status</c> /
    /// <c>search</c> / <c>engagement</c> / <c>campaign_scope</c> /
    /// <c>created_after</c> / <c>created_before</c> / <c>statuses</c> /
    /// <c>api_key_id</c> / <c>query</c> filters. GET /emails
    /// </summary>
    Task<ListResponse<SentEmailListItem>> EmailListAsync(EmailListOptions options, CancellationToken cancellationToken = default);

    /// <summary>
    /// Send counters rolled up per origin (campaign / automation / individual).
    /// Not paginated. GET /emails/sources
    /// </summary>
    Task<ListResponse<EmailSource>> EmailListSourcesAsync(CancellationToken cancellationToken = default);

    /// <summary>Retrieve a sent email and its events. GET /emails/:id</summary>
    Task<Email> EmailRetrieveAsync(string emailId, CancellationToken cancellationToken = default);

    /// <summary>List a sent email's attachments. GET /emails/:id/attachments</summary>
    Task<ListResponse<AttachmentMeta>> EmailListAttachmentsAsync(string emailId, CancellationToken cancellationToken = default);

    /// <summary>Retrieve one attachment of a sent email. GET /emails/:id/attachments/:attachmentId</summary>
    Task<AttachmentMeta> EmailRetrieveAttachmentAsync(string emailId, string attachmentId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Reschedule an email — only while it is still <c>scheduled</c>; anything
    /// that has started sending is a 422. PATCH /emails/:id
    /// </summary>
    /// <param name="emailId">Id of the scheduled email.</param>
    /// <param name="scheduledAt">
    /// The new send time: an ISO 8601 timestamp or a relative phrase such as
    /// <c>in 1 min</c>. It must be in the future and at most 30 days ahead.
    /// </param>
    /// <param name="cancellationToken">Token to cancel the request.</param>
    Task<ObjectRef> EmailUpdateAsync(string emailId, string scheduledAt, CancellationToken cancellationToken = default);

    /// <summary>Cancel a scheduled email. POST /emails/:id/cancel</summary>
    Task<ObjectRef> EmailCancelAsync(string emailId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Create a public, read-only link to a sent email, valid 48 hours. A new
    /// link revokes the previous one, and the URL is only in this response.
    /// Write scope. POST /emails/:id/share
    /// </summary>
    Task<EmailShare> EmailShareAsync(string emailId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Delivery metrics for a window of UTC days (default the last 7, at most
    /// 92), optionally split by <c>period</c>, <c>domain</c> and
    /// <c>campaign</c>. A bad date or dimension is a 422. GET /emails/metrics
    /// </summary>
    Task<EmailMetrics> EmailRetrieveMetricsAsync(EmailRetrieveMetricsOptions? options = null, CancellationToken cancellationToken = default);

    // ---- Received (inbound) emails ----

    /// <summary>List received emails. GET /emails/receiving</summary>
    Task<ListResponse<ReceivedEmail>> ReceivedEmailListAsync(PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// List received emails with optional <c>received_for</c> (only messages
    /// received for that address), <c>search</c> / <c>query</c> and
    /// <c>created_after</c> / <c>created_before</c> filters. GET /emails/receiving
    /// </summary>
    Task<ListResponse<ReceivedEmail>> ReceivedEmailListAsync(ReceivedEmailListOptions options, CancellationToken cancellationToken = default);

    /// <summary>
    /// Inbound counters per receiving address. Not paginated.
    /// GET /emails/receiving/addresses
    /// </summary>
    Task<ListResponse<ReceivingAddressStats>> ReceivedEmailListAddressesAsync(CancellationToken cancellationToken = default);

    /// <summary>Retrieve a received email. GET /emails/receiving/:id</summary>
    Task<ReceivedEmail> ReceivedEmailRetrieveAsync(string receivedEmailId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Mark a received email read (<paramref name="read"/> true) or unread
    /// (false) and return it with the new <see cref="ReceivedEmail.Read"/> /
    /// <see cref="ReceivedEmail.ReadAt"/>. Read state is account-wide, so this
    /// needs write scope. PATCH /emails/receiving/:id
    /// </summary>
    Task<ReceivedEmail> ReceivedEmailUpdateAsync(string receivedEmailId, bool read, CancellationToken cancellationToken = default);

    /// <summary>
    /// List a received email's attachments. Pass <paramref name="pagination"/> to
    /// page; with no <c>Limit</c> and no <c>After</c> cursor the route answers in
    /// one response, still bounded by a 1,000-row ceiling that <c>HasMore</c>
    /// reports truthfully. GET /emails/receiving/:id/attachments
    /// </summary>
    Task<ListResponse<ReceivedAttachment>> ReceivedEmailListAttachmentsAsync(string receivedEmailId, PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>Download one attachment of a received email as raw bytes. GET /emails/receiving/:id/attachments/:attachmentId</summary>
    Task<byte[]> ReceivedEmailGetAttachmentAsync(string receivedEmailId, string attachmentId, CancellationToken cancellationToken = default);

    /// <summary>Download the original RFC822/MIME message as raw bytes. GET /emails/receiving/:id/raw</summary>
    Task<byte[]> ReceivedEmailGetRawAsync(string receivedEmailId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Forward a received email. Needs a full-access key (a sending-only key is
    /// a 401 <c>restricted_api_key</c>). <see cref="EmailCreated.SkippedAttachments"/>
    /// names the original files that could not be attached.
    /// POST /emails/receiving/:id/forward
    /// </summary>
    Task<EmailCreated> ReceivedEmailForwardAsync(string receivedEmailId, ReceivedEmailForwardOptions options, CancellationToken cancellationToken = default);
    /// <summary>Forward with a stable operation key, preserving the existing cancellation-token overload.</summary>
    Task<EmailCreated> ReceivedEmailForwardWithIdempotencyKeyAsync(string receivedEmailId, ReceivedEmailForwardOptions options, string? idempotencyKey, CancellationToken cancellationToken = default);

    /// <summary>
    /// Reply to a received email's sender, threaded into the same conversation.
    /// Needs a full-access key (a sending-only key is a 401
    /// <c>restricted_api_key</c>). POST /emails/receiving/:id/reply
    /// </summary>
    Task<EmailCreated> ReceivedEmailReplyAsync(string receivedEmailId, ReceivedEmailReplyOptions options, CancellationToken cancellationToken = default);
    /// <summary>Reply with a stable operation key, preserving the existing cancellation-token overload.</summary>
    Task<EmailCreated> ReceivedEmailReplyWithIdempotencyKeyAsync(string receivedEmailId, ReceivedEmailReplyOptions options, string? idempotencyKey, CancellationToken cancellationToken = default);

    /// <summary>Delete a received email. DELETE /emails/receiving/:id</summary>
    Task<RemovedResponse> ReceivedEmailDeleteAsync(string receivedEmailId, CancellationToken cancellationToken = default);
}
