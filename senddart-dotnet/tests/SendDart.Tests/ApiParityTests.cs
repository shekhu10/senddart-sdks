using System.Net;
using System.Reflection;
using System.Text.Json;
using Xunit;

namespace SendDart.Tests;

/// <summary>
/// The 1.1.0 additions: campaign operations, managed follow-ups, automation
/// duplicate + on_waiting, segment move, import preview, received-email read
/// state, account, list filters, DNS deprecation, response headers and the
/// auto-pager.
/// </summary>
public class ApiParityTests
{
    private const string Api = "https://www.senddart.com/api";

    private static (ISendDart Client, StubHttpMessageHandler Stub) CreateClient(string responseBody = "{}", HttpStatusCode status = HttpStatusCode.OK, int maxRetries = 2)
    {
        var stub = new StubHttpMessageHandler { ResponseBody = responseBody, StatusCode = status };
        var client = SendDartClient.Create("mb_test_key", new SendDartClientOptions { HttpMessageHandler = stub, MaxRetries = maxRetries });
        return (client, stub);
    }

    private static JsonElement Body(StubHttpMessageHandler stub) => JsonDocument.Parse(stub.LastRequestBody!).RootElement;

    private static void AssertRequest(StubHttpMessageHandler stub, HttpMethod method, string path)
    {
        Assert.Equal(method, stub.LastRequest.Method);
        Assert.Equal(Api + path, stub.LastRequest.RequestUri!.AbsoluteUri);
    }

    // ---- Campaign operations ----

    [Fact]
    public async Task CampaignDuplicate_PostsAndDecodesNamedRef()
    {
        var (client, stub) = CreateClient("""{"object":"campaign","id":"cmp_2","name":"Launch (copy)"}""", HttpStatusCode.Created);
        var copy = await client.CampaignDuplicateAsync("cmp_1");
        AssertRequest(stub, HttpMethod.Post, "/campaigns/cmp_1/duplicate");
        Assert.Null(stub.LastRequestBody);
        Assert.Equal(("campaign", "cmp_2", "Launch (copy)"), (copy.Object, copy.Id, copy.Name));
    }

    [Fact]
    public async Task CampaignTest_SendsRecipientArrayAndIdempotencyKey()
    {
        var (client, stub) = CreateClient("""{"object":"email","id":"em_9","to":["a@x.com","b@x.com"]}""");
        var sent = await client.CampaignTestAsync("cmp_1", new[] { "a@x.com", "b@x.com" }, idempotencyKey: "test-1");
        AssertRequest(stub, HttpMethod.Post, "/campaigns/cmp_1/test");
        Assert.Equal("test-1", stub.LastRequest.Headers.GetValues("Idempotency-Key").Single());
        Assert.Equal(2, Body(stub).GetProperty("to").GetArrayLength());
        Assert.Equal(("email", "em_9"), (sent.Object, sent.Id));
        Assert.Equal(new[] { "a@x.com", "b@x.com" }, sent.To);

        await client.CampaignTestAsync("cmp_1", "solo@x.com");
        Assert.Equal("solo@x.com", Body(stub).GetProperty("to")[0].GetString());
        Assert.False(stub.LastRequest.Headers.Contains("Idempotency-Key"));
    }

    [Fact]
    public async Task CampaignSaveAsTemplate_PostsToTemplateRoute()
    {
        var (client, stub) = CreateClient("""{"object":"template","id":"tpl_1","name":"Launch"}""", HttpStatusCode.Created);
        var t = await client.CampaignSaveAsTemplateAsync("cmp_1");
        AssertRequest(stub, HttpMethod.Post, "/campaigns/cmp_1/template");
        Assert.Equal(("template", "tpl_1", "Launch"), (t.Object, t.Id, t.Name));
    }

    [Fact]
    public async Task CampaignContinueSending_PostsAndDecodesRemaining()
    {
        var (client, stub) = CreateClient("""{"id":"cmp_1","status":"queued","remaining":420}""");
        var r = await client.CampaignContinueSendingAsync("cmp_1");
        AssertRequest(stub, HttpMethod.Post, "/campaigns/cmp_1/continue");
        Assert.Equal(("cmp_1", "queued", 420), (r.Id, r.Status, r.Remaining));
    }

    [Fact]
    public async Task CampaignBouncedContacts_RetrieveThenRemoveWithVersion()
    {
        var version = new string('a', 64);
        var (client, stub) = CreateClient($$"""{"count":2,"sample":["x@y.com","z@y.com"],"version":"{{version}}"}""");
        var bounced = await client.CampaignRetrieveBouncedContactsAsync("cmp_1");
        AssertRequest(stub, HttpMethod.Get, "/campaigns/cmp_1/bounced-contacts");
        Assert.Equal(2, bounced.Count);
        Assert.Equal(new[] { "x@y.com", "z@y.com" }, bounced.Sample);

        stub.ResponseBody = """{"removed":2}""";
        var removed = await client.CampaignRemoveBouncedContactsAsync("cmp_1", bounced.Version);
        AssertRequest(stub, HttpMethod.Post, "/campaigns/cmp_1/bounced-contacts");
        Assert.Equal(version, Body(stub).GetProperty("version").GetString());
        Assert.Equal(2, removed.Removed);
    }

    [Fact]
    public async Task CampaignRetrieveBatches_DecodesSummaryAndRows()
    {
        var (client, stub) = CreateClient("""
            {"remaining_count":300,"current_batch_id":null,"can_send":true,"history_complete":true,"in_progress":false,
             "data":[{"id":"cb_1","requested_count":100,"selected_count":98,"created_at":"2026-11-20T10:00:00.000Z","attempted_count":98,"sent_count":97,"failed_count":1}]}
            """);
        var b = await client.CampaignRetrieveBatchesAsync("cmp_1");
        AssertRequest(stub, HttpMethod.Get, "/campaigns/cmp_1/batches");
        Assert.Equal(300, b.RemainingCount);
        Assert.Null(b.CurrentBatchId);
        Assert.True(b.CanSend && b.HistoryComplete && !b.InProgress);
        var row = Assert.Single(b.Data);
        Assert.Equal(("cb_1", 100, 98, 98, 97, 1), (row.Id, row.RequestedCount, row.SelectedCount, row.AttemptedCount, row.SentCount, row.FailedCount));
    }

    // ---- Managed follow-ups ----

    [Fact]
    public async Task CampaignCreateFollowup_SendsDelayFieldsAndOmitsUnsetSubject()
    {
        var (client, stub) = CreateClient("""{"object":"campaign_followup","id":"cf_1","recipients":12,"status":201}""", HttpStatusCode.Created);
        var created = await client.CampaignCreateFollowupAsync("cmp_1", new CampaignFollowupCreateOptions
        {
            Condition = "opened", DelayDays = 0, DelayHours = 6, HtmlBody = "<p>Did you see?</p>",
        });
        AssertRequest(stub, HttpMethod.Post, "/campaigns/cmp_1/followups");
        var body = Body(stub);
        Assert.Equal("opened", body.GetProperty("condition").GetString());
        Assert.Equal(0, body.GetProperty("delay_days").GetInt32());   // zero is still sent: the field is required
        Assert.Equal(6, body.GetProperty("delay_hours").GetInt32());
        Assert.Equal("<p>Did you see?</p>", body.GetProperty("html").GetString());
        Assert.False(body.TryGetProperty("subject", out _));
        Assert.False(body.TryGetProperty("auto_followup", out _));
        Assert.Equal(("campaign_followup", "cf_1", 12), (created.Object, created.Id, created.Recipients));
    }

    [Fact]
    public async Task CampaignRetrieveFollowup_DecodesDeliveryCounts()
    {
        var (client, stub) = CreateClient("""
            {"object":"campaign_followup","id":"cf_1","condition":"clicked","delay":"1 day 2 hours","subject":null,"html":"<p>x</p>",
             "status":"active","run_at":null,"sent_count":5,"created_at":"2026-11-20T10:00:00.000Z","updated_at":"2026-11-20T11:00:00.000Z",
             "mode":"auto","auto_followup":true,"delay_days":1,"delay_hours":2,"content_version":3,"active":true,
             "pending_count":4,"delivery_counts":{"pending":4,"sending":0,"sent":5,"failed":1,"canceled":0}}
            """);
        var f = await client.CampaignRetrieveFollowupAsync("cmp_1", "cf_1");
        AssertRequest(stub, HttpMethod.Get, "/campaigns/cmp_1/followups/cf_1");
        Assert.Equal(("clicked", "auto", 1, 2, 3), (f.Condition, f.Mode, f.DelayDays, f.DelayHours, f.ContentVersion));
        Assert.True(f.AutoFollowup && f.Active);
        Assert.Null(f.Subject);
        Assert.Equal((4, 5, 1), (f.DeliveryCounts!.Pending, f.DeliveryCounts.Sent, f.DeliveryCounts.Failed));
    }

    [Fact]
    public async Task CampaignUpdateFollowup_PatchesFullBodyWithResendFlag()
    {
        var (client, stub) = CreateClient("""{"object":"campaign_followup","id":"cf_1","recipients":3}""");
        var r = await client.CampaignUpdateFollowupAsync("cmp_1", "cf_1", new CampaignFollowupUpdateOptions
        {
            Condition = "replied", DelayDays = 2, DelayHours = 0, HtmlBody = "<p>v2</p>", Subject = "Quick follow-up",
            AutoFollowup = true, ResendPreviouslySent = true,
        });
        AssertRequest(stub, HttpMethod.Patch, "/campaigns/cmp_1/followups/cf_1");
        var body = Body(stub);
        Assert.Equal("Quick follow-up", body.GetProperty("subject").GetString());
        Assert.True(body.GetProperty("auto_followup").GetBoolean());
        Assert.True(body.GetProperty("resend_previously_sent").GetBoolean());
        Assert.Equal(0, body.GetProperty("delay_hours").GetInt32());
        Assert.Equal(3, r.Recipients);
    }

    [Fact]
    public async Task CampaignDeleteFollowup_DecodesCanceledAck()
    {
        var (client, stub) = CreateClient("""{"object":"campaign_followup","id":"cf_1","canceled":true}""");
        var r = await client.CampaignDeleteFollowupAsync("cmp_1", "cf_1");
        AssertRequest(stub, HttpMethod.Delete, "/campaigns/cmp_1/followups/cf_1");
        Assert.True(r.Canceled);
        Assert.Equal("cf_1", r.Id);
    }

    [Fact]
    public async Task CampaignRetryFollowup_PostsRetryAndReadsStatus()
    {
        var (client, stub) = CreateClient("""{"object":"campaign_followup","id":"cf_1","status":"active"}""");
        var r = await client.CampaignRetryFollowupAsync("cmp_1", "cf_1");
        AssertRequest(stub, HttpMethod.Post, "/campaigns/cmp_1/followups/cf_1/retry");
        Assert.Equal(("cf_1", "active"), (r.Id, r.Status));
    }

    // ---- Automations ----

    [Fact]
    public async Task AutomationDuplicate_PostsAndDecodesDisabledCopy()
    {
        var (client, stub) = CreateClient("""{"object":"automation","id":"aut_2","audience_id":"aud_1","name":"Welcome (copy)","status":"disabled","created_at":"2026-11-21T00:00:00.000Z"}""", HttpStatusCode.Created);
        var a = await client.AutomationDuplicateAsync("aut_1");
        AssertRequest(stub, HttpMethod.Post, "/automations/aut_1/duplicate");
        Assert.Equal(("aut_2", "disabled"), (a.Id, a.Status));
    }

    [Fact]
    public async Task AutomationUpdate_WaitingEnrollments409_SurfacesExtrasAndIsNotRetried()
    {
        var (client, stub) = CreateClient("""{"statusCode":409,"name":"waiting_enrollments","message":"3 contacts have been waiting","waiting":3,"oldest":"2026-11-20T08:00:00.000Z"}""", HttpStatusCode.Conflict);
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.AutomationUpdateAsync("aut_1", new AutomationUpdateOptions { Status = "enabled" }));
        Assert.Equal((409, "waiting_enrollments"), (ex.StatusCode, ex.Name));
        Assert.Equal(3, ex.Waiting);
        Assert.Equal("2026-11-20T08:00:00.000Z", ex.Oldest);
        Assert.Single(stub.Requests);

        stub.StatusCode = HttpStatusCode.OK;
        stub.ResponseBody = """{"object":"automation","id":"aut_1","audience_id":"aud_1","name":"W","status":"enabled","created_at":"x","skipped_waiting":3}""";
        var a = await client.AutomationUpdateAsync("aut_1", new AutomationUpdateOptions { Status = "enabled", OnWaiting = "skip_waiting" });
        Assert.Equal("skip_waiting", Body(stub).GetProperty("on_waiting").GetString());
        Assert.Equal(3, a.SkippedWaiting);
    }

    [Fact]
    public async Task OrdinaryError_HasNoWaitingExtras()
    {
        var (client, _) = CreateClient("""{"name":"not_found","message":"nope"}""", HttpStatusCode.NotFound);
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.AutomationRetrieveAsync("aut_x"));
        Assert.Null(ex.Waiting);
        Assert.Null(ex.Oldest);
    }

    [Fact]
    public async Task AutomationList_DecodesRunsAndApiKeyList_DecodesUsage()
    {
        var (client, _) = CreateClient("""{"object":"list","has_more":false,"data":[{"object":"automation","id":"aut_1","audience_id":"a","name":"W","status":"enabled","created_at":"x","runs":17}]}""");
        Assert.Equal(17, (await client.AutomationListAsync()).Data[0].Runs);

        (client, _) = CreateClient("""{"object":"list","has_more":false,"data":[{"id":"1","name":"ci","token":"mb_ab12","permission":"full_access","created_at":"x","total_uses":1234,"created_by":"ops@acme.com"}]}""");
        var key = (await client.ApiKeyListAsync()).Data[0];
        Assert.Equal((1234L, "ops@acme.com"), (key.TotalUses, key.CreatedBy));
    }

    // ---- Segments, contacts, inbound, account ----

    [Fact]
    public async Task SegmentMove_PostsSelectionAndDecodesResult()
    {
        var (client, stub) = CreateClient("""{"source_id":"seg_1","destination_id":"seg_2","source_name":"Trial","destination_name":"Paid","count":40,"preview":true,"moved":0}""");
        var r = await client.SegmentMoveAsync("seg_1", new SegmentMoveOptions { DestinationId = "seg_2", All = true, Preview = true });
        AssertRequest(stub, HttpMethod.Post, "/segments/seg_1/move");
        var body = Body(stub);
        Assert.Equal("seg_2", body.GetProperty("destination_id").GetString());
        Assert.True(body.GetProperty("all").GetBoolean());
        Assert.False(body.TryGetProperty("contact_id", out _));
        Assert.False(body.TryGetProperty("expected_count", out _));
        Assert.Equal((40, true, 0, "Paid"), (r.Count, r.Preview, r.Moved, r.DestinationName));
    }

    [Fact]
    public async Task ContactImportPreview_PostsStorageKeyAndDecodesSample()
    {
        var (client, stub) = CreateClient("""
            {"object":"contact_import_preview","file_name":"leads.csv","size_bytes":2048,"has_header":true,"columns":["email","plan"],
             "property_keys":["plan"],"source_rows":3,"valid_rows":2,"unique_contacts":2,"duplicate_rows":0,"invalid_rows":1,
             "existing_contacts":1,"new_contacts":1,"sample":[{"email":"a@x.com","first_name":null,"last_name":null,"unsubscribed":false,"properties":{"plan":"pro"}}],
             "warnings":["1 row has no valid email."]}
            """);
        var p = await client.ContactImportPreviewAsync("aud_1", "imports/k.csv");
        AssertRequest(stub, HttpMethod.Post, "/audiences/aud_1/contacts/import/preview");
        Assert.Equal("imports/k.csv", Body(stub).GetProperty("storage_key").GetString());
        Assert.Equal(("leads.csv", 2048L, 1, 1), (p.FileName, p.SizeBytes, p.NewContacts, p.InvalidRows));
        Assert.Equal("a@x.com", Assert.Single(p.Sample).Email);
        Assert.Equal("pro", ((JsonElement)p.Sample[0].Properties!["plan"]!).GetString());
        Assert.Single(p.Warnings);
    }

    [Fact]
    public async Task ReceivedEmailUpdate_PatchesReadAndDecodesReadState()
    {
        var (client, stub) = CreateClient("""{"object":"received_email","id":"re_1","from":"a@x.com","from_name":"Ada","to":["in@y.com"],"read":true,"read_at":"2026-11-21T09:00:00.000Z","created_at":"x"}""");
        var e = await client.ReceivedEmailUpdateAsync("re_1", read: true);
        AssertRequest(stub, HttpMethod.Patch, "/emails/receiving/re_1");
        Assert.Equal("""{"read":true}""", stub.LastRequestBody);
        Assert.True(e.Read);
        Assert.Equal(("2026-11-21T09:00:00.000Z", "Ada"), (e.ReadAt, e.FromName));

        await client.ReceivedEmailUpdateAsync("re_1", read: false);
        Assert.Equal("""{"read":false}""", stub.LastRequestBody);
    }

    [Fact]
    public async Task AccountRetrieve_GetsUser()
    {
        var (client, stub) = CreateClient("""{"id":42,"email":"me@acme.com","plan":"free","stored_plan":"pro","plan_expires_at":"2026-10-01T00:00:00.000Z","account_status":"active","timezone_name":"Europe/Berlin","timezone_offset":60,"created_at":"2025-01-01T00:00:00.000Z"}""");
        var a = await client.AccountRetrieveAsync();
        AssertRequest(stub, HttpMethod.Get, "/user");
        Assert.Equal((42L, "free", "pro", "active", 60), (a.Id, a.Plan, a.StoredPlan, a.AccountStatus, a.TimezoneOffset));
    }

    [Fact]
    public async Task EmailList_BuildsEngagementScopeAndDateFilters()
    {
        var (client, stub) = CreateClient("""{"object":"list","has_more":false,"data":[]}""");
        await client.EmailListAsync(new EmailListOptions
        {
            Engagement = "opened", CampaignScope = "direct",
            CreatedAfter = "2026-01-01T00:00:00Z", CreatedBefore = "2026-01-31T00:00:00Z",
        });
        Assert.Equal(
            Api + "/emails?engagement=opened&campaign_scope=direct&created_after=2026-01-01T00%3A00%3A00Z&created_before=2026-01-31T00%3A00%3A00Z",
            stub.LastRequest.RequestUri!.AbsoluteUri);
    }

    // ---- DNS auto-setup deprecation ----

    [Theory]
    [InlineData("DomainDetectDnsAsync")]
    [InlineData("DomainApplyCloudflareDnsAsync")]
    [InlineData("DomainApplyGoDaddyDnsAsync")]
    [InlineData("DomainApplyNamecheapDnsAsync")]
    public void DnsAutoSetupMethods_AreObsoleteButNotErrors(string name)
    {
        foreach (var type in new[] { typeof(ISendDart), typeof(SendDartClient) })
        {
            var attr = type.GetMethod(name)!.GetCustomAttribute<ObsoleteAttribute>();
            Assert.NotNull(attr);
            Assert.False(attr!.IsError);
            Assert.Contains("410 dns_setup_disabled", attr.Message);
        }
    }

    [Fact]
    public async Task DeprecatedDnsMethod_StillCallsAndSurfaces410()
    {
        var (client, stub) = CreateClient("""{"name":"dns_setup_disabled","message":"retired"}""", HttpStatusCode.Gone);
#pragma warning disable CS0618 // exercising the deprecated method on purpose
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.DomainDetectDnsAsync("dom_1"));
#pragma warning restore CS0618
        AssertRequest(stub, HttpMethod.Get, "/domains/dom_1/dns/detect");
        Assert.Equal((410, "dns_setup_disabled"), (ex.StatusCode, ex.Name));
    }

    // ---- Response headers ----

    [Fact]
    public async Task LastResponse_ExposesStatusHeadersAndRateLimit()
    {
        var (client, stub) = CreateClient("""{"id":"em_1"}""");
        Assert.Null(client.LastResponse);
        stub.ResponseHeaders["RateLimit-Limit"] = "30";
        stub.ResponseHeaders["RateLimit-Remaining"] = "29";
        stub.ResponseHeaders["RateLimit-Reset"] = "42";
        stub.ResponseHeaders["X-Request-Id"] = "req_1";

        await client.EmailSendAsync(new EmailMessage { From = "a@b.com", To = "u@x.com", Subject = "Hi" });

        var last = client.LastResponse!;
        Assert.Equal(200, last.StatusCode);
        Assert.Equal("req_1", last.Headers["x-request-id"]);              // case-insensitive
        Assert.Equal("application/json; charset=utf-8", last.Headers["Content-Type"]);
        Assert.Equal((30L, 29L, 42L), (last.RateLimit!.Limit, last.RateLimit.Remaining, last.RateLimit.Reset));
        Assert.Null(last.RateLimit.RetryAfter);
    }

    [Fact]
    public async Task RateLimited429_CarriesHeadersOnExceptionAndLastResponse()
    {
        var (client, stub) = CreateClient("""{"name":"rate_limit_exceeded","message":"slow down"}""", HttpStatusCode.TooManyRequests, maxRetries: 0);
        stub.ResponseHeaders["RateLimit-Limit"] = "30";
        stub.ResponseHeaders["RateLimit-Remaining"] = "0";
        stub.ResponseHeaders["RateLimit-Reset"] = "17";
        stub.ResponseHeaders["Retry-After"] = "17";

        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.EmailSendAsync(new EmailMessage { From = "a@b.com", To = "u@x.com", Subject = "Hi" }));

        Assert.Equal("17", ex.Headers["retry-after"]);
        Assert.Equal((0L, 17L), (ex.RateLimit!.Remaining, ex.RateLimit.Reset));
        Assert.Equal(TimeSpan.FromSeconds(17), ex.RateLimit.RetryAfter);
        Assert.Equal(429, client.LastResponse!.StatusCode);
    }

    [Fact]
    public async Task LastResponse_RecordsOnlyTheFinalAttempt()
    {
        var (client, stub) = CreateClient("""{"object":"list","has_more":false,"data":[]}""");
        stub.ScriptedResponses.Enqueue((HttpStatusCode.TooManyRequests, """{"name":"rate_limit_exceeded","message":"x"}""", "0"));
        await client.DomainListAsync();
        Assert.Equal(2, stub.Requests.Count);
        Assert.Equal(200, client.LastResponse!.StatusCode);
        Assert.Null(client.LastResponse.RateLimit);
    }

    [Fact]
    public async Task NetworkError_HasEmptyHeaders()
    {
        var client = SendDartClient.Create("mb_test_key", new SendDartClientOptions { HttpMessageHandler = new ThrowingHandler() });
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.DomainListAsync());
        Assert.Equal("network_error", ex.Name);
        Assert.Empty(ex.Headers);
        Assert.Null(ex.RateLimit);
    }

    private sealed class ThrowingHandler : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
            => throw new HttpRequestException("connection refused");
    }

    // ---- Auto-pager ----

    [Fact]
    public async Task ListAllAsync_FollowsAfterCursorUntilHasMoreIsFalse()
    {
        var (client, stub) = CreateClient();
        stub.ScriptedResponses.Enqueue((HttpStatusCode.OK, """{"object":"list","has_more":true,"data":[{"id":"c1","name":"A"},{"id":"c2","name":"B"}]}""", null));
        stub.ScriptedResponses.Enqueue((HttpStatusCode.OK, """{"object":"list","has_more":false,"data":[{"id":"c3","name":"C"}]}""", null));

        var ids = new List<string>();
        await foreach (var c in SendDartPagination.ListAllAsync((page, ct) => client.CampaignListAsync(page, ct), c => c.Id, pageSize: 2))
        {
            ids.Add(c.Id);
        }

        Assert.Equal(new[] { "c1", "c2", "c3" }, ids);
        Assert.Equal(2, stub.Requests.Count);
        Assert.Equal(Api + "/campaigns?limit=2", stub.Requests[0].RequestUri!.AbsoluteUri);
        Assert.Equal(Api + "/campaigns?limit=2&after=c2", stub.Requests[1].RequestUri!.AbsoluteUri);
    }

    [Fact]
    public async Task ListAllAsync_StopsOnEmptyPageAndIsLazy()
    {
        var (client, stub) = CreateClient("""{"object":"list","has_more":true,"data":[]}""");
        var rows = new List<Domain>();
        await foreach (var d in SendDartPagination.ListAllAsync((page, ct) => client.DomainListAsync(page, ct), d => d.Id))
        {
            rows.Add(d);
        }
        Assert.Empty(rows);
        Assert.Single(stub.Requests);
        Assert.Equal(Api + "/domains?limit=100", stub.LastRequest.RequestUri!.AbsoluteUri);

        var pager = SendDartPagination.ListAllAsync((page, ct) => client.DomainListAsync(page, ct), d => d.Id);
        Assert.Single(stub.Requests); // nothing is fetched until iterated
        await Assert.ThrowsAsync<ArgumentOutOfRangeException>(async () =>
        {
            await foreach (var _ in SendDartPagination.ListAllAsync((page, ct) => client.DomainListAsync(page, ct), d => d.Id, pageSize: 101)) { }
        });
        _ = pager;
    }
}
