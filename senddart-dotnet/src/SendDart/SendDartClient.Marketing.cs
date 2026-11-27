using System.Globalization;

namespace SendDart;

public partial class SendDartClient
{
    // ---- Campaigns ----

    public Task<IdResponse> CampaignCreateAsync(CampaignCreateOptions options, CancellationToken cancellationToken = default)
        => CampaignCreateWithIdempotencyKeyAsync(options, null, cancellationToken);

    public Task<IdResponse> CampaignCreateWithIdempotencyKeyAsync(CampaignCreateOptions options, string? idempotencyKey, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<IdResponse>(HttpMethod.Post, "/campaigns", options, idempotencyKey, cancellationToken);
    }

    public Task<Campaign> CampaignRetrieveAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<Campaign>(HttpMethod.Get, $"/campaigns/{E(campaignId)}", null, null, cancellationToken);

    public Task<ListResponse<CampaignListItem>> CampaignListAsync(PaginationOptions? pagination = null, CancellationToken cancellationToken = default)
        => RequestAsync<ListResponse<CampaignListItem>>(HttpMethod.Get, "/campaigns" + Paginate(pagination), null, null, cancellationToken);

    public Task<IdResponse> CampaignUpdateAsync(string campaignId, CampaignUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<IdResponse>(HttpMethod.Patch, $"/campaigns/{E(campaignId)}", options, null, cancellationToken);
    }

    // Both CampaignSendAsync overloads decode the full answer, so the IdResponse
    // they return is a CampaignSendResult underneath; CampaignSendDetailedAsync
    // hands it back typed.
    public async Task<IdResponse> CampaignSendAsync(string campaignId, string? scheduledAt = null, CancellationToken cancellationToken = default)
        => await CampaignSendDetailedAsync(campaignId, new CampaignSendOptions { ScheduledAt = scheduledAt }, cancellationToken).ConfigureAwait(false);

    public async Task<IdResponse> CampaignSendAsync(string campaignId, CampaignSendOptions options, CancellationToken cancellationToken = default)
        => await CampaignSendDetailedAsync(campaignId, options, cancellationToken).ConfigureAwait(false);

    public Task<CampaignSendResult> CampaignSendDetailedAsync(string campaignId, CampaignSendOptions options, CancellationToken cancellationToken = default)
        => CampaignSendWithIdempotencyKeyAsync(campaignId, options, null, cancellationToken);

    public Task<CampaignSendResult> CampaignSendWithIdempotencyKeyAsync(string campaignId, CampaignSendOptions options, string? idempotencyKey, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<CampaignSendResult>(HttpMethod.Post, $"/campaigns/{E(campaignId)}/send", options, idempotencyKey, cancellationToken);
    }

    public Task<Campaign> CampaignCancelAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<Campaign>(HttpMethod.Post, $"/campaigns/{E(campaignId)}/cancel", null, null, cancellationToken);

    public Task<CampaignStats> CampaignRetrieveStatsAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<CampaignStats>(HttpMethod.Get, $"/campaigns/{E(campaignId)}/stats", null, null, cancellationToken);

    public Task<CampaignEngagement> CampaignRetrieveEngagementAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<CampaignEngagement>(HttpMethod.Get, $"/campaigns/{E(campaignId)}/engagement", null, null, cancellationToken);

    public Task<CampaignAbResult> CampaignRetrieveAbResultAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<CampaignAbResult>(HttpMethod.Get, $"/campaigns/{E(campaignId)}/ab", null, null, cancellationToken);

    public Task<RemovedResponse> CampaignDeleteAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<RemovedResponse>(HttpMethod.Delete, $"/campaigns/{E(campaignId)}", null, null, cancellationToken);

    public Task<ListResponse<CampaignRecipient>> CampaignListRecipientsAsync(string campaignId, CampaignListRecipientsOptions? options = null, CancellationToken cancellationToken = default)
    {
        var query = Query(
            ("type", options?.Type),
            ("limit", options?.Limit?.ToString(CultureInfo.InvariantCulture)),
            ("after", options?.After));
        return RequestAsync<ListResponse<CampaignRecipient>>(HttpMethod.Get, $"/campaigns/{E(campaignId)}/recipients" + query, null, null, cancellationToken);
    }

    public Task<ListResponse<CampaignLink>> CampaignListClickedLinksAsync(string campaignId, int? limit = null, CancellationToken cancellationToken = default)
        => RequestAsync<ListResponse<CampaignLink>>(HttpMethod.Get, $"/campaigns/{E(campaignId)}/clicked-links"
            + Query(("limit", limit?.ToString(CultureInfo.InvariantCulture))), null, null, cancellationToken);

    public Task<NamedObjectRef> CampaignDuplicateAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<NamedObjectRef>(HttpMethod.Post, $"/campaigns/{E(campaignId)}/duplicate", null, null, cancellationToken);

    public Task<CampaignTestSend> CampaignTestAsync(string campaignId, EmailAddressList to, string? idempotencyKey = null, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(to);
        var body = new Dictionary<string, EmailAddressList> { ["to"] = to };
        return RequestAsync<CampaignTestSend>(HttpMethod.Post, $"/campaigns/{E(campaignId)}/test", body, idempotencyKey, cancellationToken);
    }

    public Task<NamedObjectRef> CampaignSaveAsTemplateAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<NamedObjectRef>(HttpMethod.Post, $"/campaigns/{E(campaignId)}/template", null, null, cancellationToken);

    public Task<CampaignContinueResult> CampaignContinueSendingAsync(string campaignId, CancellationToken cancellationToken = default)
        => CampaignContinueSendingWithIdempotencyKeyAsync(campaignId, null, cancellationToken);

    public Task<CampaignContinueResult> CampaignContinueSendingWithIdempotencyKeyAsync(string campaignId, string? idempotencyKey, CancellationToken cancellationToken = default)
        => RequestAsync<CampaignContinueResult>(HttpMethod.Post, $"/campaigns/{E(campaignId)}/continue", null, idempotencyKey, cancellationToken);

    public Task<CampaignBouncedContacts> CampaignRetrieveBouncedContactsAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<CampaignBouncedContacts>(HttpMethod.Get, $"/campaigns/{E(campaignId)}/bounced-contacts", null, null, cancellationToken);

    public Task<CampaignBouncedContactsRemoved> CampaignRemoveBouncedContactsAsync(string campaignId, string version, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(version);
        var body = new Dictionary<string, string> { ["version"] = version };
        return RequestAsync<CampaignBouncedContactsRemoved>(HttpMethod.Post, $"/campaigns/{E(campaignId)}/bounced-contacts", body, null, cancellationToken);
    }

    public Task<CampaignBatches> CampaignRetrieveBatchesAsync(string campaignId, CancellationToken cancellationToken = default)
        => RequestAsync<CampaignBatches>(HttpMethod.Get, $"/campaigns/{E(campaignId)}/batches", null, null, cancellationToken);

    // ---- Campaign follow-ups ----

    public Task<CampaignFollowupWriteResult> CampaignCreateFollowupAsync(string campaignId, CampaignFollowupCreateOptions options, CancellationToken cancellationToken = default)
        => CampaignCreateFollowupWithIdempotencyKeyAsync(campaignId, options, null, cancellationToken);

    public Task<CampaignFollowupWriteResult> CampaignCreateFollowupWithIdempotencyKeyAsync(string campaignId, CampaignFollowupCreateOptions options, string? idempotencyKey, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<CampaignFollowupWriteResult>(HttpMethod.Post, $"/campaigns/{E(campaignId)}/followups", options, idempotencyKey, cancellationToken);
    }

    public Task<CampaignFollowupDetail> CampaignRetrieveFollowupAsync(string campaignId, string followupId, CancellationToken cancellationToken = default)
        => RequestAsync<CampaignFollowupDetail>(HttpMethod.Get, $"/campaigns/{E(campaignId)}/followups/{E(followupId)}", null, null, cancellationToken);

    public Task<CampaignFollowupWriteResult> CampaignUpdateFollowupAsync(string campaignId, string followupId, CampaignFollowupUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<CampaignFollowupWriteResult>(HttpMethod.Patch, $"/campaigns/{E(campaignId)}/followups/{E(followupId)}", options, null, cancellationToken);
    }

    public Task<CampaignFollowupCanceled> CampaignDeleteFollowupAsync(string campaignId, string followupId, CancellationToken cancellationToken = default)
        => RequestAsync<CampaignFollowupCanceled>(HttpMethod.Delete, $"/campaigns/{E(campaignId)}/followups/{E(followupId)}", null, null, cancellationToken);

    public Task<CampaignFollowupRetried> CampaignRetryFollowupAsync(string campaignId, string followupId, CancellationToken cancellationToken = default)
        => RequestAsync<CampaignFollowupRetried>(HttpMethod.Post, $"/campaigns/{E(campaignId)}/followups/{E(followupId)}/retry", null, null, cancellationToken);

    // ---- Segments ----

    public Task<Segment> SegmentCreateAsync(SegmentCreateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<Segment>(HttpMethod.Post, "/segments", options, null, cancellationToken);
    }

    public Task<Segment> SegmentRetrieveAsync(string segmentId, CancellationToken cancellationToken = default)
        => RequestAsync<Segment>(HttpMethod.Get, $"/segments/{E(segmentId)}", null, null, cancellationToken);

    public Task<ListResponse<Segment>> SegmentListAsync(string domain, PaginationOptions? pagination = null, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(domain);
        var query = Query(
            ("domain", domain),
            ("limit", pagination?.Limit?.ToString(System.Globalization.CultureInfo.InvariantCulture)),
            ("after", pagination?.After),
            ("before", pagination?.Before));
        return RequestAsync<ListResponse<Segment>>(HttpMethod.Get, "/segments" + query, null, null, cancellationToken);
    }

    public Task<ListResponse<SegmentContact>> SegmentListContactsAsync(string segmentId, PaginationOptions? pagination = null, CancellationToken cancellationToken = default)
        => RequestAsync<ListResponse<SegmentContact>>(HttpMethod.Get, $"/segments/{E(segmentId)}/contacts" + Paginate(pagination), null, null, cancellationToken);

    public Task<Segment> SegmentUpdateAsync(string segmentId, SegmentUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<Segment>(HttpMethod.Patch, $"/segments/{E(segmentId)}", options, null, cancellationToken);
    }

    public Task<RemovedResponse> SegmentDeleteAsync(string segmentId, CancellationToken cancellationToken = default)
        => RequestAsync<RemovedResponse>(HttpMethod.Delete, $"/segments/{E(segmentId)}", null, null, cancellationToken);

    public Task<SegmentMoveResult> SegmentMoveAsync(string segmentId, SegmentMoveOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<SegmentMoveResult>(HttpMethod.Post, $"/segments/{E(segmentId)}/move", options, null, cancellationToken);
    }

    // ---- Topics ----

    public Task<Topic> TopicCreateAsync(TopicCreateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<Topic>(HttpMethod.Post, "/topics", options, null, cancellationToken);
    }

    public Task<Topic> TopicRetrieveAsync(string topicId, CancellationToken cancellationToken = default)
        => RequestAsync<Topic>(HttpMethod.Get, $"/topics/{E(topicId)}", null, null, cancellationToken);

    public Task<ListResponse<Topic>> TopicListAsync(string domain, PaginationOptions? pagination = null, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(domain);
        var query = Query(
            ("domain", domain),
            ("limit", pagination?.Limit?.ToString(System.Globalization.CultureInfo.InvariantCulture)),
            ("after", pagination?.After),
            ("before", pagination?.Before));
        return RequestAsync<ListResponse<Topic>>(HttpMethod.Get, "/topics" + query, null, null, cancellationToken);
    }

    public Task<Topic> TopicUpdateAsync(string topicId, TopicUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<Topic>(HttpMethod.Patch, $"/topics/{E(topicId)}", options, null, cancellationToken);
    }

    public Task<RemovedResponse> TopicDeleteAsync(string topicId, CancellationToken cancellationToken = default)
        => RequestAsync<RemovedResponse>(HttpMethod.Delete, $"/topics/{E(topicId)}", null, null, cancellationToken);

    // ---- Templates ----

    public Task<ObjectRef> TemplateCreateAsync(TemplateCreateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<ObjectRef>(HttpMethod.Post, "/templates", options, null, cancellationToken);
    }

    public Task<Template> TemplateRetrieveAsync(string templateId, CancellationToken cancellationToken = default)
        => RequestAsync<Template>(HttpMethod.Get, $"/templates/{E(templateId)}", null, null, cancellationToken);

    public Task<ListResponse<TemplateListItem>> TemplateListAsync(PaginationOptions? pagination = null, CancellationToken cancellationToken = default)
        => RequestAsync<ListResponse<TemplateListItem>>(HttpMethod.Get, "/templates" + Paginate(pagination), null, null, cancellationToken);

    public Task<ListResponse<TemplateListItem>> TemplateListAsync(TemplateListOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        var query = Query(
            ("limit", options.Limit?.ToString(CultureInfo.InvariantCulture)),
            ("after", options.After),
            ("before", options.Before),
            ("folder_id", options.FolderId),
            ("search", options.Search),
            ("status", options.Status));
        return RequestAsync<ListResponse<TemplateListItem>>(HttpMethod.Get, "/templates" + query, null, null, cancellationToken);
    }

    public Task<ObjectRef> TemplateUpdateAsync(string templateId, TemplateUpdateOptions options, CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(options);
        return RequestAsync<ObjectRef>(HttpMethod.Patch, $"/templates/{E(templateId)}", options, null, cancellationToken);
    }

    public Task<ObjectRef> TemplateDuplicateAsync(string templateId, TemplateDuplicateOptions? options = null, CancellationToken cancellationToken = default)
        => RequestAsync<ObjectRef>(HttpMethod.Post, $"/templates/{E(templateId)}/duplicate", options ?? new TemplateDuplicateOptions(), null, cancellationToken);

    public Task<ObjectRef> TemplatePublishAsync(string templateId, CancellationToken cancellationToken = default)
        => RequestAsync<ObjectRef>(HttpMethod.Post, $"/templates/{E(templateId)}/publish", null, null, cancellationToken);

    public Task<RemovedResponse> TemplateDeleteAsync(string templateId, CancellationToken cancellationToken = default)
        => RequestAsync<RemovedResponse>(HttpMethod.Delete, $"/templates/{E(templateId)}", null, null, cancellationToken);
}
