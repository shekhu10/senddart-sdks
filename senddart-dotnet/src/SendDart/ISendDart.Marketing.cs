namespace SendDart;

public partial interface ISendDart
{
    // ---- Campaigns (domain-first) ----

    /// <summary>Create a campaign. <c>options.Domain</c> is REQUIRED (names the contact pool it targets). POST /campaigns</summary>
    Task<IdResponse> CampaignCreateAsync(CampaignCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>
    /// <see cref="CampaignCreateAsync"/> with a stable operation key, sent as
    /// <c>Idempotency-Key</c> (1–255 characters; null or empty sends none): a
    /// retried create with the same key cannot create — or, with
    /// <c>Send = true</c>, send — a second campaign. A separate method so the
    /// existing cancellation-token overload is preserved. POST /campaigns
    /// </summary>
    Task<IdResponse> CampaignCreateWithIdempotencyKeyAsync(CampaignCreateOptions options, string? idempotencyKey, CancellationToken cancellationToken = default);

    /// <summary>
    /// Retrieve a campaign (includes statistics/followups/list_address). GET /campaigns/:id
    /// <para>
    /// <see cref="Campaign.Followups"/> lists every follow-up with its
    /// <see cref="CampaignFollowupInfo.Mode"/>. <c>manual</c> / <c>auto</c> ones
    /// were added with <see cref="CampaignCreateFollowupAsync"/> and are the only
    /// ones the Retrieve/Update/DeleteFollowup methods can address. A
    /// <c>legacy</c> one was created inline (<c>Followups</c> on create/update)
    /// and answers 404 there — replace those through
    /// <see cref="CampaignUpdateAsync"/> instead.
    /// </para>
    /// </summary>
    Task<Campaign> CampaignRetrieveAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>
    /// List campaigns. Rows are the trimmed <see cref="CampaignListItem"/> — no
    /// bodies, follow-ups, recurrence or statistics; use
    /// <see cref="CampaignRetrieveAsync"/> for those. GET /campaigns
    /// </summary>
    Task<ListResponse<CampaignListItem>> CampaignListAsync(PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Update a campaign. A rename (only <c>Name</c> set) is allowed in any
    /// status; every other change requires a <c>draft</c> campaign.
    /// PATCH /campaigns/:id
    /// </summary>
    Task<IdResponse> CampaignUpdateAsync(string campaignId, CampaignUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Send a campaign now, or schedule it with <paramref name="scheduledAt"/>. POST /campaigns/:id/send</summary>
    /// <param name="campaignId">Id of the campaign to send.</param>
    /// <param name="scheduledAt">ISO 8601 (or natural-language) schedule; null sends immediately.</param>
    /// <param name="cancellationToken">Token to cancel the request.</param>
    Task<IdResponse> CampaignSendAsync(string campaignId, string? scheduledAt = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Send (or schedule) a campaign with <see cref="CampaignSendOptions"/> —
    /// <c>scheduled_at</c> plus an optional IANA <c>schedule_timezone</c>,
    /// persisted onto the campaign so daily batching evaluates batch-days in
    /// that zone, and an optional <c>RecipientLimit</c> for a manual batch.
    /// POST /campaigns/:id/send
    /// </summary>
    Task<IdResponse> CampaignSendAsync(string campaignId, CampaignSendOptions options, CancellationToken cancellationToken = default);

    /// <summary>
    /// <see cref="CampaignSendAsync(string, CampaignSendOptions, CancellationToken)"/>
    /// returning the whole answer: <c>Status</c> (<c>queued</c> or
    /// <c>scheduled</c>), <c>ScheduledAt</c>, <c>Recipients</c> and, for a manual
    /// batch (<see cref="CampaignSendOptions.RecipientLimit"/>), <c>BatchId</c> and
    /// <c>SelectedCount</c>. POST /campaigns/:id/send
    /// </summary>
    Task<CampaignSendResult> CampaignSendDetailedAsync(string campaignId, CampaignSendOptions options, CancellationToken cancellationToken = default);

    /// <summary>
    /// <see cref="CampaignSendDetailedAsync"/> with a stable operation key, sent
    /// as <c>Idempotency-Key</c> (1–255 characters; null or empty sends none): a
    /// retried send with the same key and body gets the first answer back, so it
    /// cannot send twice — or, for a manual batch, send the NEXT batch. With a
    /// key, a generic 503 is retried automatically. A separate method so the
    /// existing cancellation-token overloads are preserved.
    /// POST /campaigns/:id/send
    /// </summary>
    Task<CampaignSendResult> CampaignSendWithIdempotencyKeyAsync(string campaignId, CampaignSendOptions options, string? idempotencyKey, CancellationToken cancellationToken = default);

    /// <summary>
    /// Stop a campaign before it finishes fanning out. Accepted only on
    /// <c>scheduled</c>, <c>recurring</c>, <c>paused</c> and <c>queued</c>; any
    /// other status is a 422. POST /campaigns/:id/cancel
    /// <para>
    /// The resulting status depends on how far the send got, so read
    /// <see cref="Campaign.Status"/> rather than assuming:
    /// </para>
    /// <list type="bullet">
    ///   <item><description><c>scheduled</c> / <c>recurring</c> / <c>paused</c> →
    ///   back to <c>draft</c>: nothing was mailed, so it can be edited and
    ///   re-sent.</description></item>
    ///   <item><description><c>queued</c> (already fanning out) →
    ///   <c>canceled</c>, which is TERMINAL. Part of the audience has been
    ///   mailed and those copies cannot be recalled; what this stops is every
    ///   remaining recipient (for a staggered campaign, every future batch-day).
    ///   A canceled campaign can NOT be re-sent.</description></item>
    /// </list>
    /// </summary>
    Task<Campaign> CampaignCancelAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>Per-campaign analytics (counts, engagement rates, top links). GET /campaigns/:id/stats</summary>
    Task<CampaignStats> CampaignRetrieveStatsAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Per-recipient engagement (who opened / clicked / replied). Not paginated —
    /// each list is capped at 500 rows. GET /campaigns/:id/engagement
    /// </summary>
    Task<CampaignEngagement> CampaignRetrieveEngagementAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>A/B winner evaluation for an A/B campaign. GET /campaigns/:id/ab</summary>
    Task<CampaignAbResult> CampaignRetrieveAbResultAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>Delete a campaign. DELETE /campaigns/:id</summary>
    Task<RemovedResponse> CampaignDeleteAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>
    /// One page of the people a campaign went to, optionally only one outcome
    /// (<c>Type</c>). Page on with <c>After</c> = the last row's id. A
    /// marketing-analytics feature (plan-gated). GET /campaigns/:id/recipients
    /// </summary>
    Task<ListResponse<CampaignRecipient>> CampaignListRecipientsAsync(string campaignId, CampaignListRecipientsOptions? options = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Every tracked link with its click total, most-clicked first;
    /// <paramref name="limit"/> 1–100 (default 50). GET /campaigns/:id/clicked-links
    /// </summary>
    Task<ListResponse<CampaignLink>> CampaignListClickedLinksAsync(string campaignId, int? limit = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Copy a campaign (any status) into a new <c>draft</c>; its follow-up rules
    /// are copied too. POST /campaigns/:id/duplicate
    /// </summary>
    Task<NamedObjectRef> CampaignDuplicateAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Send a test copy of a campaign to 1–5 addresses. The subject is prefixed
    /// <c>[Test] </c>, merge tags render sample/fallback values, and the
    /// campaign's status is unchanged. Needs send scope.
    /// POST /campaigns/:id/test
    /// </summary>
    /// <param name="campaignId">Id of the campaign.</param>
    /// <param name="to">1–5 recipients (a single string converts implicitly).</param>
    /// <param name="idempotencyKey">
    /// Optional <c>Idempotency-Key</c> (1–255 characters, server-checked).
    /// Replaying it returns the original answer instead of sending again.
    /// </param>
    /// <param name="cancellationToken">Token to cancel the request.</param>
    Task<CampaignTestSend> CampaignTestAsync(string campaignId, EmailAddressList to, string? idempotencyKey = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Save a campaign's content as a new draft template. A campaign with no
    /// content is a 422 <c>validation_error</c>. POST /campaigns/:id/template
    /// </summary>
    Task<NamedObjectRef> CampaignSaveAsTemplateAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Resume a campaign the system <c>paused</c> (reputation or limit pause)
    /// after the server re-checks quota and reputation. Needs send scope.
    /// POST /campaigns/:id/continue
    /// <para>
    /// 409 <c>validation_error</c> when it is not paused, changed meanwhile, or
    /// has nobody left; 429 <c>daily_quota_exceeded</c> / plan-limit names (see
    /// <see cref="SendDartException.Limit"/>) or a reputation gate
    /// (<see cref="SendDartException.Reputation"/>) when it still cannot send.
    /// </para>
    /// </summary>
    Task<CampaignContinueResult> CampaignContinueSendingAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>
    /// <see cref="CampaignContinueSendingAsync"/> with a stable operation key,
    /// sent as <c>Idempotency-Key</c> (1–255 characters; null or empty sends
    /// none): a retry with the same key gets the first answer back instead of
    /// resuming twice. POST /campaigns/:id/continue
    /// </summary>
    Task<CampaignContinueResult> CampaignContinueSendingWithIdempotencyKeyAsync(string campaignId, string? idempotencyKey, CancellationToken cancellationToken = default);

    /// <summary>
    /// How many of the campaign's audience contacts have hard-bounced, a sample
    /// of up to 25 addresses, and a <c>Version</c> token to pass to
    /// <see cref="CampaignRemoveBouncedContactsAsync"/>.
    /// GET /campaigns/:id/bounced-contacts
    /// </summary>
    Task<CampaignBouncedContacts> CampaignRetrieveBouncedContactsAsync(string campaignId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Remove the bounced contacts reviewed with
    /// <see cref="CampaignRetrieveBouncedContactsAsync"/>. <paramref name="version"/>
    /// is that call's <c>Version</c>; if the list changed since, the API answers
    /// 409 <c>validation_error</c> — retrieve again and re-confirm.
    /// POST /campaigns/:id/bounced-contacts
    /// </summary>
    Task<CampaignBouncedContactsRemoved> CampaignRemoveBouncedContactsAsync(string campaignId, string version, CancellationToken cancellationToken = default);

    /// <summary>
    /// The campaign's send batches (newest first, at most 100) plus how many
    /// recipients remain and whether another batch can be sent. Not a
    /// paginated list. GET /campaigns/:id/batches
    /// </summary>
    Task<CampaignBatches> CampaignRetrieveBatchesAsync(string campaignId, CancellationToken cancellationToken = default);

    // ---- Campaign follow-ups (managed) ----

    /// <summary>
    /// Add a follow-up to a campaign that is <c>sending</c> or <c>sent</c>: an
    /// email to recipients matching <c>Condition</c>, after
    /// <c>DelayDays</c> + <c>DelayHours</c>. At most 5 active follow-ups per
    /// campaign (else 422). Needs write and send scope.
    /// POST /campaigns/:id/followups
    /// </summary>
    Task<CampaignFollowupWriteResult> CampaignCreateFollowupAsync(string campaignId, CampaignFollowupCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>
    /// <see cref="CampaignCreateFollowupAsync"/> with a stable operation key,
    /// sent as <c>Idempotency-Key</c> (1–255 characters; null or empty sends
    /// none): a retried create with the same key cannot create or send a second
    /// follow-up. POST /campaigns/:id/followups
    /// </summary>
    Task<CampaignFollowupWriteResult> CampaignCreateFollowupWithIdempotencyKeyAsync(string campaignId, CampaignFollowupCreateOptions options, string? idempotencyKey, CancellationToken cancellationToken = default);

    /// <summary>Retrieve a follow-up with its delivery counts. GET /campaigns/:id/followups/:followupId</summary>
    Task<CampaignFollowupDetail> CampaignRetrieveFollowupAsync(string campaignId, string followupId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Replace a follow-up. Send the FULL definition again (validated exactly
    /// like create); set <c>ResendPreviouslySent</c> to also re-send it to
    /// recipients who already got the previous version. Needs write and send
    /// scope. PATCH /campaigns/:id/followups/:followupId
    /// </summary>
    Task<CampaignFollowupWriteResult> CampaignUpdateFollowupAsync(string campaignId, string followupId, CampaignFollowupUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>
    /// Cancel a follow-up — pending deliveries stop; sent history stays. Answers
    /// <c>{ canceled: true }</c>, not the usual delete shape.
    /// DELETE /campaigns/:id/followups/:followupId
    /// </summary>
    Task<CampaignFollowupCanceled> CampaignDeleteFollowupAsync(string campaignId, string followupId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Send a <c>failed</c> follow-up again, once the cause of its failure is fixed, to the
    /// recipients it has not reached (nobody gets it twice). Works for inline and managed
    /// follow-ups; write + send scope. A 409 <c>validation_error</c> when it is not failed,
    /// nothing is left, or the campaign can no longer send follow-ups; 422 when the From domain
    /// is not verified or it needs opens with open tracking off. It takes no idempotency key:
    /// after a timeout, check <c>CampaignRetrieveAsync</c> before calling again.
    /// POST /campaigns/:id/followups/:followupId/retry
    /// </summary>
    Task<CampaignFollowupRetried> CampaignRetryFollowupAsync(string campaignId, string followupId, CancellationToken cancellationToken = default);

    // ---- Segments (domain-first) ----

    /// <summary>
    /// Create a segment on a sending domain. <c>options.Domain</c> is REQUIRED;
    /// segment names are unique within a domain. POST /segments
    /// </summary>
    Task<Segment> SegmentCreateAsync(SegmentCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Retrieve a segment. GET /segments/:id</summary>
    Task<Segment> SegmentRetrieveAsync(string segmentId, CancellationToken cancellationToken = default);

    /// <summary>
    /// List a domain's segments (<paramref name="domain"/> is REQUIRED; includes
    /// its auto-created "General" segment). GET /segments?domain=…
    /// </summary>
    Task<ListResponse<Segment>> SegmentListAsync(string domain, PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// Preview the contacts a segment currently resolves to (filter matches plus
    /// explicit members). Rows are the REDUCED <see cref="SegmentContact"/> shape.
    /// With no pagination options the API answers in one response, capped at
    /// 1,000 rows with <c>HasMore</c> reporting the truncation — page with
    /// <c>After</c> for a larger segment. GET /segments/:id/contacts
    /// </summary>
    Task<ListResponse<SegmentContact>> SegmentListContactsAsync(string segmentId, PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>Update a segment. PATCH /segments/:id</summary>
    Task<Segment> SegmentUpdateAsync(string segmentId, SegmentUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Delete a segment. DELETE /segments/:id</summary>
    Task<RemovedResponse> SegmentDeleteAsync(string segmentId, CancellationToken cancellationToken = default);

    /// <summary>
    /// Move one contact (<c>ContactId</c>) or every contact (<c>All</c>) from
    /// this segment to <c>DestinationId</c>. Set <c>Preview</c> to get the count
    /// without moving, then pass it back as <c>ExpectedCount</c> so a source that
    /// changed meanwhile is a 409 instead of a surprise. Contacts that do not
    /// fit the destination's rules make the whole move a 422; a busy segment is
    /// a 503 <c>application_error</c>. POST /segments/:id/move
    /// </summary>
    Task<SegmentMoveResult> SegmentMoveAsync(string segmentId, SegmentMoveOptions options, CancellationToken cancellationToken = default);

    // ---- Topics (domain-first) ----

    /// <summary>Create a topic on a sending domain. <c>options.Domain</c> is REQUIRED. POST /topics</summary>
    Task<Topic> TopicCreateAsync(TopicCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Retrieve a topic. GET /topics/:id</summary>
    Task<Topic> TopicRetrieveAsync(string topicId, CancellationToken cancellationToken = default);

    /// <summary>List a domain's topics (<paramref name="domain"/> is REQUIRED). GET /topics?domain=…</summary>
    Task<ListResponse<Topic>> TopicListAsync(string domain, PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>Update a topic. PATCH /topics/:id</summary>
    Task<Topic> TopicUpdateAsync(string topicId, TopicUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Delete a topic. DELETE /topics/:id</summary>
    Task<RemovedResponse> TopicDeleteAsync(string topicId, CancellationToken cancellationToken = default);

    // ---- Templates ----

    /// <summary>Create a template. POST /templates</summary>
    Task<ObjectRef> TemplateCreateAsync(TemplateCreateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Retrieve a template. GET /templates/:id</summary>
    Task<Template> TemplateRetrieveAsync(string templateId, CancellationToken cancellationToken = default);

    /// <summary>
    /// List templates. Rows are the trimmed <see cref="TemplateListItem"/> — no
    /// <c>from</c>/<c>reply_to</c>/<c>text</c>/<c>variables</c>; use
    /// <see cref="TemplateRetrieveAsync"/> for those. GET /templates
    /// </summary>
    Task<ListResponse<TemplateListItem>> TemplateListAsync(PaginationOptions? pagination = null, CancellationToken cancellationToken = default);

    /// <summary>
    /// List templates in one folder (<c>FolderId</c>), or in none
    /// (<see cref="TemplateListOptions.RootFolder"/>), optionally narrowed by
    /// <c>Search</c> (name, alias or subject) and <c>Status</c> (<c>draft</c> |
    /// <c>published</c>). The filters combine; a null one is not sent.
    /// GET /templates?folder_id=&amp;search=&amp;status=
    /// </summary>
    Task<ListResponse<TemplateListItem>> TemplateListAsync(TemplateListOptions options, CancellationToken cancellationToken = default);

    /// <summary>Update a template (creates a new draft version). PATCH /templates/:id</summary>
    Task<ObjectRef> TemplateUpdateAsync(string templateId, TemplateUpdateOptions options, CancellationToken cancellationToken = default);

    /// <summary>Duplicate a template. POST /templates/:id/duplicate</summary>
    Task<ObjectRef> TemplateDuplicateAsync(string templateId, TemplateDuplicateOptions? options = null, CancellationToken cancellationToken = default);

    /// <summary>Publish a template (make its latest draft live). POST /templates/:id/publish</summary>
    Task<ObjectRef> TemplatePublishAsync(string templateId, CancellationToken cancellationToken = default);

    /// <summary>Delete a template. DELETE /templates/:id</summary>
    Task<RemovedResponse> TemplateDeleteAsync(string templateId, CancellationToken cancellationToken = default);
}
