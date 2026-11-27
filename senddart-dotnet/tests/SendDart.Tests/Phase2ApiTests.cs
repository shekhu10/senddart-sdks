using System.Net;
using System.Text.Json;
using Xunit;

namespace SendDart.Tests;

/// <summary>
/// Phase-2 (1.1.0) additions outside inboxes: email metrics + share,
/// suppressions, API-key lifecycle, usage, event retrieve, campaign recipients
/// and clicked links, run cancel, webhook events, and the new list filters.
/// Plus 1.3.0: reputation retrieve, the wider reputation error detail,
/// <c>tracking_active</c> on a domain and tracking-health <c>none</c>.
/// </summary>
public class Phase2ApiTests
{
    private const string Api = "https://www.senddart.com/api";

    private static (ISendDart Client, StubHttpMessageHandler Stub) CreateClient(string responseBody = "{}", HttpStatusCode status = HttpStatusCode.OK)
    {
        var stub = new StubHttpMessageHandler { ResponseBody = responseBody, StatusCode = status };
        var client = SendDartClient.Create("mb_test_key", new SendDartClientOptions { HttpMessageHandler = stub, MaxRetries = 0 });
        return (client, stub);
    }

    private static JsonElement Body(StubHttpMessageHandler stub) => JsonDocument.Parse(stub.LastRequestBody!).RootElement;

    private static void AssertRequest(StubHttpMessageHandler stub, HttpMethod method, string path)
    {
        Assert.Equal(method, stub.LastRequest.Method);
        Assert.Equal(Api + path, stub.LastRequest.RequestUri!.AbsoluteUri);
    }

    private const string Sup = """{"object":"suppression","id":"17","email":"a@b.com","origin":"manual","domain":null,"created_at":"2026-11-21T00:00:00.000Z"}""";

    [Fact]
    public async Task EmailRetrieveMetrics_SendsWindowAndDimensions()
    {
        var (client, stub) = CreateClient("""{"object":"list","start_date":"2026-11-01","end_date":"2026-11-07","dimensions":["period"],"data":[{"period":"2026-11-01","sent":5,"delivered":4,"delivery_delayed":0,"opened":2,"clicked":1,"bounced":1,"complained":0,"failed":0}]}""");
        var m = await client.EmailRetrieveMetricsAsync(new EmailRetrieveMetricsOptions
        {
            StartDate = "2026-11-01", EndDate = "2026-11-07",
            Dimensions = new[] { "period", "domain" }, DomainId = new[] { "d_1", "d_2" }, CampaignId = new[] { "c_1" },
        });
        AssertRequest(stub, HttpMethod.Get, "/emails/metrics?start_date=2026-11-01&end_date=2026-11-07&dimensions=period%2Cdomain&domain_id=d_1%2Cd_2&campaign_id=c_1");
        Assert.Equal(("2026-11-01", 5L, 4L, 1L), (m.Data[0].Period, m.Data[0].Sent, m.Data[0].Delivered, m.Data[0].Bounced));
        Assert.Equal("2026-11-07", m.EndDate);

        await client.EmailRetrieveMetricsAsync();
        AssertRequest(stub, HttpMethod.Get, "/emails/metrics");
    }

    [Fact]
    public async Task EmailShare_PostsAndDecodesLink()
    {
        var (client, stub) = CreateClient("""{"object":"email_share","email_id":"em_1","url":"https://x/s/abc","expires_at":"2026-11-23T00:00:00.000Z"}""");
        var share = await client.EmailShareAsync("em_1");
        AssertRequest(stub, HttpMethod.Post, "/emails/em_1/share");
        Assert.Null(stub.LastRequestBody);
        Assert.Equal(("em_1", "https://x/s/abc"), (share.EmailId, share.Url));
    }

    [Fact]
    public async Task EmailAndReceivingList_SendNewFilters()
    {
        var (client, stub) = CreateClient("""{"object":"list","has_more":false,"data":[]}""");
        await client.EmailListAsync(new EmailListOptions { Statuses = new[] { "bounced", "delivery_delayed" }, ApiKeyId = "42", Query = "acme" });
        AssertRequest(stub, HttpMethod.Get, "/emails?statuses=bounced%2Cdelivery_delayed&api_key_id=42&query=acme");

        await client.ReceivedEmailListAsync(new ReceivedEmailListOptions { Search = "invoice", CreatedAfter = "2026-11-01T00:00:00Z", CreatedBefore = "2026-11-02T00:00:00Z" });
        AssertRequest(stub, HttpMethod.Get, "/emails/receiving?search=invoice&created_after=2026-11-01T00%3A00%3A00Z&created_before=2026-11-02T00%3A00%3A00Z");
        await client.ReceivedEmailListAsync(new ReceivedEmailListOptions { Query = "refund" });
        AssertRequest(stub, HttpMethod.Get, "/emails/receiving?query=refund");
    }

    [Fact]
    public async Task Suppressions_CreateListGetDelete()
    {
        var (client, stub) = CreateClient(Sup, HttpStatusCode.Created);
        var s = await client.SuppressionCreateAsync(new SuppressionCreateOptions { Email = "a@b.com" });
        AssertRequest(stub, HttpMethod.Post, "/suppressions");
        Assert.Equal("a@b.com", Body(stub).GetProperty("email").GetString());
        Assert.Equal(("17", "manual"), (s.Id, s.Origin));
        Assert.Null(s.Domain);

        stub.ResponseBody = $$"""{"object":"list","has_more":true,"data":[{{Sup}}]}""";
        var list = await client.SuppressionListAsync(new SuppressionListOptions
        {
            Limit = 10, After = "20", Origin = "bounce", Search = "acme", CreatedAfter = "2026-11-01", CreatedBefore = "2026-11-30",
        });
        AssertRequest(stub, HttpMethod.Get, "/suppressions?limit=10&after=20&origin=bounce&search=acme&created_after=2026-11-01&created_before=2026-11-30");
        Assert.True(list.HasMore);
        Assert.Equal("a@b.com", list.Data[0].Email);
        await client.SuppressionListAsync(new SuppressionListOptions { Origin = "manual" });
        AssertRequest(stub, HttpMethod.Get, "/suppressions?origin=manual");
        await client.SuppressionListAsync();
        AssertRequest(stub, HttpMethod.Get, "/suppressions");

        stub.ResponseBody = Sup;
        await client.SuppressionRetrieveAsync("a@b.com");
        AssertRequest(stub, HttpMethod.Get, "/suppressions/a%40b.com");

        stub.ResponseBody = """{"object":"suppression","id":"17","email":"a@b.com","deleted":true}""";
        var del = await client.SuppressionDeleteAsync("17");
        AssertRequest(stub, HttpMethod.Delete, "/suppressions/17");
        Assert.Equal(("17", "a@b.com", true), (del.Id, del.Email, del.Deleted));
    }

    [Fact]
    public async Task Suppressions_BatchAddAndRemove()
    {
        var (client, stub) = CreateClient($$"""{"object":"list","data":[{{Sup}}],"skipped":[{"email":"bad","reason":"invalid"}]}""");
        var added = await client.SuppressionBatchAddAsync(new SuppressionBatchAddOptions { Emails = new[] { "a@b.com", "bad" } });
        AssertRequest(stub, HttpMethod.Post, "/suppressions/batch/add");
        Assert.Equal(2, Body(stub).GetProperty("emails").GetArrayLength());
        Assert.Single(added.Data);
        Assert.Equal(("bad", "invalid"), (added.Skipped[0].Email, added.Skipped[0].Reason));

        stub.ResponseBody = $$"""{"object":"list","data":[{{Sup}}]}""";
        var removed = await client.SuppressionBatchRemoveAsync(new SuppressionBatchRemoveOptions { Ids = new[] { "17" } });
        AssertRequest(stub, HttpMethod.Post, "/suppressions/batch/remove");
        Assert.Equal("""{"ids":["17"]}""", stub.LastRequestBody);
        Assert.Equal("17", removed.Data[0].Id);
    }

    [Fact]
    public async Task ApiKeys_CreateUpdateDelete()
    {
        var (client, stub) = CreateClient("""{"id":"9","object":"api_key","token":"mb_full_secret","domain_id":"d_1","domain_ids":["d_1"]}""", HttpStatusCode.Created);
        var created = await client.ApiKeyCreateAsync(new ApiKeyCreateOptions { Name = "CI", Permission = "sending_access", DomainIds = new[] { "d_1" } });
        AssertRequest(stub, HttpMethod.Post, "/api-keys");
        Assert.Equal("""{"name":"CI","permission":"sending_access","domain_ids":["d_1"]}""", stub.LastRequestBody);
        Assert.Equal(("9", "mb_full_secret"), (created.Id, created.Token));

        stub.ResponseBody = """{"id":"9","object":"api_key","name":"CI 2","token":"mb_ab12","permission":"full_access","domain_id":null,"domain_ids":null,"created_at":"2026-11-21T00:00:00Z","total_uses":0,"created_by":null}""";
        var updated = await client.ApiKeyUpdateAsync("9", new ApiKeyUpdateOptions { Name = "CI 2", DomainIds = Patch.Clear<List<string>>() });
        AssertRequest(stub, HttpMethod.Patch, "/api-keys/9");
        Assert.Equal("""{"name":"CI 2","domain_ids":null}""", stub.LastRequestBody);
        Assert.Equal("full_access", updated.Permission);

        stub.ResponseBody = """{"object":"api_key","id":"9","deleted":true}""";
        var del = await client.ApiKeyDeleteAsync("9");
        AssertRequest(stub, HttpMethod.Delete, "/api-keys/9");
        Assert.True(del.Deleted);
    }

    [Fact]
    public async Task ApiKeyCreate_SendingOnlyKeyGetsRestrictedApiKey()
    {
        var (client, _) = CreateClient("""{"statusCode":401,"name":"restricted_api_key","message":"This API key is restricted to only send emails."}""", HttpStatusCode.Unauthorized);
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.ApiKeyCreateAsync(new ApiKeyCreateOptions { Name = "x" }));
        Assert.Equal((401, "restricted_api_key"), (ex.StatusCode, ex.Name));
    }

    [Fact]
    public async Task UsageRetrieve_DecodesMetersAndUnlimited()
    {
        var (client, stub) = CreateClient("""{"object":"usage","transactional":{"plan":{"id":"pro","name":"Pro"},"monthly":{"used":10,"limit":50000,"received":3},"daily":{"used":1,"limit":null,"received":0},"webhook_endpoints":null},"marketing":{"plan":{"id":"free","name":"Free"},"contacts":{"used":5,"limit":1000},"segments":{"used":0,"limit":null},"broadcasts":"unlimited"},"team":{"ai_credits":{"used":0,"limit":10},"automation_runs":{"used":0,"limit":100},"domains":{"used":1,"limit":5},"inboxes":{"used":1,"limit":3},"retention_days":30}}""");
        var u = await client.UsageRetrieveAsync();
        AssertRequest(stub, HttpMethod.Get, "/usage");
        Assert.Equal(("pro", 50000L, 3L), (u.Transactional.Plan!.Id, u.Transactional.Monthly.Limit, u.Transactional.Monthly.Received));
        Assert.Null(u.Transactional.Daily.Limit);
        Assert.Null(u.Transactional.WebhookEndpoints);
        Assert.Equal("unlimited", u.Marketing.Broadcasts);
        Assert.Equal((3L, 30), (u.Team.Inboxes.Limit!.Value, u.Team.RetentionDays!.Value));
    }

    // ---- 1.3.0: GET /reputation, the wider reputation error detail, tracking_active, tracking-health none ----

    private const string NextStageJson = """{"stage":3,"hourly_limit":1000,"daily_limit":10000,"requires":{"days_since_first_send":7,"accepted_emails":2000},"progress":{"days_since_first_send":4,"accepted_emails":1025}}""";

    /// <summary>The shared GET /reputation fixture (sdk13 spec).</summary>
    private const string SendingCapacityJson = """
        {
          "object": "sending_capacity",
          "account": {
            "scope": "account", "status": "healthy", "stage": 2, "max_stage": 4,
            "first_send_at": "2026-11-14T09:00:00.000Z", "label": "Warming up",
            "summary": "Stage 2 of 4: 300 recipients an hour and 2,000 a day. Limits rise automatically as you send.",
            "reason": "warming_up", "cause": null, "sending": true,
            "hourly": { "limit": 300, "used": 25, "remaining": 275, "resets_at": "2026-11-18T09:12:40.000Z" },
            "daily": { "limit": 2000, "used": 98, "remaining": 1902, "resets_at": "2026-11-18T10:02:11.000Z" },
            "next_stage": {
              "stage": 3, "hourly_limit": 1000, "daily_limit": 10000,
              "requires": { "days_since_first_send": 7, "accepted_emails": 2000 },
              "progress": { "days_since_first_send": 4, "accepted_emails": 1025 }
            },
            "lifted_by": "next_stage",
            "lifts_when": "Stage 3 (1,000 recipients an hour and 10,000 a day) starts automatically once the sender is 7 days past its first send and has 2,000 accepted emails (now 4 days and 1,025)."
          },
          "domains": [
            {
              "domain_id": "4ef9a417-02e9-4d39-ad75-9611e0fcc33c", "domain_name": "example.com", "domain_key": "example.com",
              "scope": "domain", "status": "throttled", "stage": 2, "max_stage": 4,
              "first_send_at": "2026-11-14T09:00:00.000Z", "label": "Limited",
              "summary": "Limited to 25 recipients an hour and 100 a day because of a recent spam complaint.",
              "reason": "complaint_throttle", "cause": "complaints", "sending": true,
              "hourly": { "limit": 25, "used": 25, "remaining": 0, "resets_at": "2026-11-18T09:12:40.000Z" },
              "daily": { "limit": 100, "used": 98, "remaining": 2, "resets_at": "2026-11-18T10:02:11.000Z" },
              "next_stage": null,
              "lifted_by": "recovery",
              "lifts_when": "The limit lifts on its own once no spam complaint has come in for 24 hours and, at 1,000 or more emails a week, the 7-day complaint rate is under 0.05%."
            }
          ],
          "support_email": "support@senddart.com"
        }
        """;

    /// <summary>The shared 429 reputation_limit_exceeded fixture (sdk13 spec).</summary>
    private const string ReputationErrorJson = """
        {
          "statusCode": 429,
          "name": "reputation_limit_exceeded",
          "message": "Your account is limited to 25 recipients an hour and 100 a day because of a recent spam complaint. All 25 in the last hour are used. No email was sent. More can be sent from 14:05 UTC on 18 Nov. The limit lifts on its own once no spam complaint has come in for 24 hours and, at 1,000 or more emails a week, the 7-day complaint rate is under 0.05%.",
          "reputation": {
            "retryable": true, "scope": "tenant", "status": "throttled",
            "reason": "complaint_throttle", "cause": "complaints", "stage": 2, "max_stage": 4,
            "hourly_limit": 25, "daily_limit": 100, "hourly_used": 25, "daily_used": 60,
            "requested": 1, "limit_window": "hourly", "retry_at": "2026-11-18T14:05:02.000Z",
            "next_stage": null, "lifted_by": "recovery",
            "lifts_when": "The limit lifts on its own once no spam complaint has come in for 24 hours and, at 1,000 or more emails a week, the 7-day complaint rate is under 0.05%."
          }
        }
        """;

    [Fact]
    public async Task ReputationRetrieve_ParsesAccountAndDomainCapacity()
    {
        var (client, stub) = CreateClient(SendingCapacityJson);
        var cap = await client.ReputationRetrieveAsync();
        AssertRequest(stub, HttpMethod.Get, "/reputation");
        Assert.Null(stub.LastRequestBody);
        Assert.Equal(("sending_capacity", "support@senddart.com"), (cap.Object, cap.SupportEmail));

        var a = cap.Account;
        Assert.Equal(("account", "healthy", "Warming up"), (a.Scope, a.Status, a.Label));
        Assert.StartsWith("Stage 2 of 4", a.Summary);
        Assert.Null(a.DomainId);
        Assert.Null(a.DomainName);
        Assert.Null(a.DomainKey);
        Assert.Equal("warming_up", a.Reason);
        Assert.Null(a.Cause);
        Assert.Equal((2, 4, true), (a.Stage, a.MaxStage, a.Sending));
        Assert.Equal("2026-11-14T09:00:00.000Z", a.FirstSendAt);
        Assert.Equal((300L, 25L, 275L, "2026-11-18T09:12:40.000Z"), (a.Hourly.Limit!.Value, a.Hourly.Used, a.Hourly.Remaining!.Value, a.Hourly.ResetsAt));
        Assert.Equal((2000L, 98L, 1902L, "2026-11-18T10:02:11.000Z"), (a.Daily.Limit!.Value, a.Daily.Used, a.Daily.Remaining!.Value, a.Daily.ResetsAt));
        Assert.NotNull(a.NextStage);
        Assert.Equal((3, 1000L, 10000L), (a.NextStage!.Stage, a.NextStage.HourlyLimit, a.NextStage.DailyLimit));
        Assert.Equal((7, 2000L), (a.NextStage.Requires.DaysSinceFirstSend, a.NextStage.Requires.AcceptedEmails));
        Assert.Equal((4, 1025L), (a.NextStage.Progress.DaysSinceFirstSend, a.NextStage.Progress.AcceptedEmails));
        Assert.Equal("next_stage", a.LiftedBy);
        Assert.StartsWith("Stage 3 (1,000 recipients", a.LiftsWhen);

        var d = Assert.Single(cap.Domains);
        Assert.Equal(("domain", "4ef9a417-02e9-4d39-ad75-9611e0fcc33c", "example.com", "example.com"), (d.Scope, d.DomainId, d.DomainName, d.DomainKey));
        Assert.Equal(("throttled", "Limited", "complaint_throttle", "complaints"), (d.Status, d.Label, d.Reason, d.Cause));
        Assert.Equal((2, 4, true), (d.Stage, d.MaxStage, d.Sending));
        Assert.Equal((25L, 25L, 0L), (d.Hourly.Limit!.Value, d.Hourly.Used, d.Hourly.Remaining!.Value));
        Assert.Equal((100L, 98L, 2L), (d.Daily.Limit!.Value, d.Daily.Used, d.Daily.Remaining!.Value));
        Assert.Null(d.NextStage);
        Assert.Equal("recovery", d.LiftedBy);
        Assert.Contains("24 hours", d.LiftsWhen);
    }

    [Fact]
    public async Task ReputationRetrieve_NullLimitsAndUnknownValuesDecode()
    {
        var (client, _) = CreateClient("""{"object":"sending_capacity","account":{"scope":"account","status":"some_future_status","label":"x","summary":"x","reason":"some_future_reason","cause":null,"stage":4,"max_stage":4,"sending":true,"hourly":{"limit":null,"used":3,"remaining":null,"resets_at":null},"daily":{"limit":null,"used":3,"remaining":null,"resets_at":null},"next_stage":null,"lifted_by":"some_future_lift","lifts_when":null,"first_send_at":null},"domains":[],"support_email":"support@senddart.com"}""");
        var cap = await client.ReputationRetrieveAsync();
        Assert.Null(cap.Account.Hourly.Limit);
        Assert.Null(cap.Account.Hourly.Remaining);
        Assert.Null(cap.Account.Daily.ResetsAt);
        Assert.Equal(("some_future_status", "some_future_reason", "some_future_lift"), (cap.Account.Status, cap.Account.Reason, cap.Account.LiftedBy));
        Assert.Null(cap.Account.FirstSendAt);
        Assert.Null(cap.Account.LiftsWhen);
        Assert.Empty(cap.Domains);
    }

    [Fact]
    public async Task ReputationError_ExposesEveryNewDetailField()
    {
        var (client, _) = CreateClient(ReputationErrorJson, HttpStatusCode.TooManyRequests);
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.EmailRetrieveAsync("em_1"));
        Assert.Equal((429, "reputation_limit_exceeded"), (ex.StatusCode, ex.Name));
        var rep = ex.Reputation;
        Assert.NotNull(rep);
        Assert.True(rep!.Retryable);
        Assert.Equal(("tenant", "throttled"), (rep.Scope, rep.Status));
        Assert.Equal(("complaint_throttle", "complaints"), (rep.Reason, rep.Cause));
        Assert.Equal((2, 4), (rep.Stage!.Value, rep.MaxStage!.Value));
        Assert.Equal((25L, 100L, 25L, 60L), (rep.HourlyLimit!.Value, rep.DailyLimit!.Value, rep.HourlyUsed!.Value, rep.DailyUsed!.Value));
        Assert.Equal(1L, rep.Requested);
        Assert.Equal("hourly", rep.LimitWindow);
        Assert.Equal("2026-11-18T14:05:02.000Z", rep.RetryAt);
        Assert.Null(rep.NextStage);
        Assert.Equal("recovery", rep.LiftedBy);
        Assert.Contains("24 hours", rep.LiftsWhen);
        // The new fields are typed now, so they no longer land in the overflow bag.
        Assert.True(rep.Extra is null || rep.Extra.Count == 0);
        Assert.Null(ex.Limit);
    }

    [Fact]
    public async Task ReputationError_NextStageHasTheCapacityShape()
    {
        var body = ReputationErrorJson
            .Replace("\"next_stage\": null", "\"next_stage\": " + NextStageJson)
            .Replace("\"reason\": \"complaint_throttle\"", "\"reason\": \"warming_up\"")
            .Replace("\"limit_window\": \"hourly\"", "\"limit_window\": \"daily\"");
        var (client, _) = CreateClient(body, HttpStatusCode.TooManyRequests);
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.EmailRetrieveAsync("em_1"));
        var rep = ex.Reputation!;
        Assert.Equal(("warming_up", "daily"), (rep.Reason, rep.LimitWindow));
        Assert.NotNull(rep.NextStage);
        Assert.Equal((3, 1000L, 10000L), (rep.NextStage!.Stage, rep.NextStage.HourlyLimit, rep.NextStage.DailyLimit));
        Assert.Equal((7, 2000L), (rep.NextStage.Requires.DaysSinceFirstSend, rep.NextStage.Requires.AcceptedEmails));
        Assert.Equal((4, 1025L), (rep.NextStage.Progress.DaysSinceFirstSend, rep.NextStage.Progress.AcceptedEmails));
    }

    [Fact]
    public async Task DomainRetrieve_DecodesTrackingActive()
    {
        var (client, stub) = CreateClient("""{"object":"domain","id":"d_1","name":"example.com","status":"verified","created_at":"2026-11-01T00:00:00.000Z","records":[],"open_tracking":true,"click_tracking":true,"tracking_subdomain":"links","tracking_domain":"links.example.com","tracking_verified":true,"tracking_active":true}""");
        var on = await client.DomainRetrieveAsync("d_1");
        AssertRequest(stub, HttpMethod.Get, "/domains/d_1");
        Assert.True(on.TrackingActive);

        stub.ResponseBody = """{"object":"domain","id":"d_2","name":"example.org","status":"verified","created_at":"2026-11-01T00:00:00.000Z","records":[],"open_tracking":true,"tracking_subdomain":null,"tracking_active":false}""";
        Assert.False((await client.DomainRetrieveAsync("d_2")).TrackingActive);

        // A server that predates the field leaves it null.
        stub.ResponseBody = """{"object":"domain","id":"d_3","name":"example.net","status":"verified","created_at":"2026-11-01T00:00:00.000Z","records":[]}""";
        Assert.Null((await client.DomainRetrieveAsync("d_3")).TrackingActive);
    }

    [Fact]
    public async Task DomainTrackingHealth_AcceptsNone()
    {
        var (client, stub) = CreateClient("""{"custom_host":null,"status":"none","checked_at":"2026-11-27T00:00:00.000Z"}""");
        var health = await client.DomainTrackingHealthAsync("d_2");
        AssertRequest(stub, HttpMethod.Get, "/domains/d_2/tracking-health");
        Assert.Equal("none", health.Status);
        Assert.Null(health.CustomHost);
    }

    [Fact]
    public async Task EventRetrieve_ByName()
    {
        var (client, stub) = CreateClient("""{"object":"event","id":"ev_1","name":"signup.completed","schema":null,"created_at":"2026-11-01T00:00:00Z","updated_at":null}""");
        var ev = await client.EventRetrieveAsync("signup.completed");
        AssertRequest(stub, HttpMethod.Get, "/events/signup.completed");
        Assert.Equal(("ev_1", "signup.completed"), (ev.Id, ev.Name));
    }

    [Fact]
    public async Task CampaignRecipientsAndClickedLinks()
    {
        var (client, stub) = CreateClient("""{"object":"list","has_more":true,"data":[{"object":"campaign_recipient","id":"301","email":"a@b.com","contact_id":null,"status":"opened","sent_at":"2026-11-01T00:00:00Z","opened_at":"2026-11-01T01:00:00Z","clicked_at":null,"open_count":2,"click_count":0}]}""");
        var rec = await client.CampaignListRecipientsAsync("cmp_1", new CampaignListRecipientsOptions { Type = "opened", Limit = 50, After = "300" });
        AssertRequest(stub, HttpMethod.Get, "/campaigns/cmp_1/recipients?type=opened&limit=50&after=300");
        Assert.Equal(("301", "opened", 2), (rec.Data[0].Id, rec.Data[0].Status, rec.Data[0].OpenCount));
        await client.CampaignListRecipientsAsync("cmp_1");
        AssertRequest(stub, HttpMethod.Get, "/campaigns/cmp_1/recipients");

        stub.ResponseBody = """{"object":"list","data":[{"object":"campaign_link","url":"https://acme.com","clicks":7}]}""";
        var links = await client.CampaignListClickedLinksAsync("cmp_1");
        AssertRequest(stub, HttpMethod.Get, "/campaigns/cmp_1/clicked-links");
        Assert.Equal(("https://acme.com", 7L), (links.Data[0].Url, links.Data[0].Clicks));
        await client.CampaignListClickedLinksAsync("cmp_1", 10);
        AssertRequest(stub, HttpMethod.Get, "/campaigns/cmp_1/clicked-links?limit=10");
    }

    [Fact]
    public async Task NewResponseFields_Decode()
    {
        var (client, _) = CreateClient("""{"object":"campaign","id":"cmp_1","domain":"acme.com","name":"Launch","status":"draft","created_at":"2026-11-01T00:00:00Z","updated_at":"2026-11-02T00:00:00Z"}""");
        Assert.Equal("2026-11-02T00:00:00Z", (await client.CampaignRetrieveAsync("cmp_1")).UpdatedAt);

        var (c2, _) = CreateClient("""{"object":"template","id":"t_1","name":"W","status":"draft","folder_id":"f_1","created_by":"a@b.com","created_at":"2026-11-01T00:00:00Z"}""");
        var t = await c2.TemplateRetrieveAsync("t_1");
        Assert.Equal(("f_1", "a@b.com"), (t.FolderId, t.CreatedBy));

        var (c3, _) = CreateClient("""{"object":"list","has_more":false,"data":[{"object":"automation","id":"a_1","name":"W","status":"draining","created_at":"2026-11-01T00:00:00Z"}]}""");
        Assert.Equal("draining", (await c3.AutomationListAsync()).Data[0].Status);
    }

    [Fact]
    public async Task TemplateList_FolderFilter()
    {
        var (client, stub) = CreateClient("""{"object":"list","has_more":false,"data":[{"id":"t_1","name":"W","status":"draft","folder_id":"f_1","created_at":"2026-11-01T00:00:00Z"}]}""");
        var page = await client.TemplateListAsync(new TemplateListOptions { Limit = 5, FolderId = "f_1" });
        AssertRequest(stub, HttpMethod.Get, "/templates?limit=5&folder_id=f_1");
        Assert.Equal("f_1", page.Data[0].FolderId);
        await client.TemplateListAsync(new TemplateListOptions { FolderId = TemplateListOptions.RootFolder });
        AssertRequest(stub, HttpMethod.Get, "/templates?folder_id=root");
    }

    /// <summary>Search (name, alias or subject) and Status combine with FolderId; null filters are not sent.</summary>
    [Fact]
    public async Task TemplateList_SearchAndStatusFilters()
    {
        var (client, stub) = CreateClient("""{"object":"list","has_more":false,"data":[]}""");
        await client.TemplateListAsync(new TemplateListOptions { Limit = 5, FolderId = "f_1", Search = "welcome mail", Status = "published" });
        AssertRequest(stub, HttpMethod.Get, "/templates?limit=5&folder_id=f_1&search=welcome%20mail&status=published");
        await client.TemplateListAsync(new TemplateListOptions { Status = "draft" });
        AssertRequest(stub, HttpMethod.Get, "/templates?status=draft");
        await client.TemplateListAsync(new TemplateListOptions());
        AssertRequest(stub, HttpMethod.Get, "/templates");
    }

    [Fact]
    public async Task AutomationRuns_CancelAndDateFilters()
    {
        var (client, stub) = CreateClient("""{"object":"automation_run","id":"run_1","automation_id":"auto_1","status":"cancelled","cancelled":true}""");
        var r = await client.AutomationCancelRunAsync("auto_1", "run_1");
        AssertRequest(stub, HttpMethod.Post, "/automations/auto_1/runs/run_1/cancel");
        Assert.Null(stub.LastRequestBody);
        Assert.Equal(("cancelled", true), (r.Status, r.Cancelled));

        stub.ResponseBody = """{"object":"list","has_more":false,"data":[]}""";
        await client.AutomationListRunsAsync("auto_1", new AutomationRunListOptions
        {
            Status = new[] { "failed", "cancelled" }, CreatedAfter = "2026-11-01", CreatedBefore = "2026-11-02",
        });
        AssertRequest(stub, HttpMethod.Get, "/automations/auto_1/runs?status=failed%2Ccancelled&created_after=2026-11-01&created_before=2026-11-02");
    }

    [Fact]
    public async Task WebhookEvents_ListGetAttemptsReplay()
    {
        const string ev = """{"object":"webhook_event","id":"msg_1","webhook_id":"5","type":"email.bounced","status":"failed","attempts":5,"response_status":500,"error":null,"created_at":"2026-11-01T00:00:00Z","last_attempt_at":"2026-11-01T02:00:00Z"}""";
        var (client, stub) = CreateClient($$"""{"object":"list","has_more":false,"data":[{{ev}}]}""");
        var list = await client.WebhookListEventsAsync("5", new WebhookListEventsOptions { Limit = 5, After = "msg_0", Status = "failed", Type = "email.bounced" });
        AssertRequest(stub, HttpMethod.Get, "/webhooks/5/events?limit=5&after=msg_0&status=failed&type=email.bounced");
        Assert.Equal(("msg_1", "failed", 500), (list.Data[0].Id, list.Data[0].Status, list.Data[0].ResponseStatus));
        await client.WebhookListEventsAsync("5");
        AssertRequest(stub, HttpMethod.Get, "/webhooks/5/events");

        stub.ResponseBody = ev[..^1] + ""","payload":{"type":"email.bounced"}}""";
        var one = await client.WebhookRetrieveEventAsync("5", "msg_1");
        AssertRequest(stub, HttpMethod.Get, "/webhooks/5/events/msg_1");
        Assert.Equal("email.bounced", one.Payload!.Value.GetProperty("type").GetString());

        stub.ResponseBody = """{"object":"list","has_more":false,"data":[{"object":"webhook_event_attempt","id":"88","event_id":"msg_1","attempt":1,"status":"failed","response_status":500,"error":"HTTP 500","created_at":"2026-11-01T00:00:00Z"}]}""";
        var attempts = await client.WebhookListEventAttemptsAsync("5", "msg_1");
        AssertRequest(stub, HttpMethod.Get, "/webhooks/5/events/msg_1/attempts");
        Assert.Equal((1, "HTTP 500"), (attempts.Data[0].Attempt, attempts.Data[0].Error));

        stub.ResponseBody = $$"""{"object":"webhook_event_replay","id":"msg_1","attempt":{"object":"webhook_event_attempt","id":"89","event_id":"msg_1","attempt":6,"status":"succeeded","response_status":200,"error":null,"created_at":"2026-11-02T00:00:00Z"},"event":{{ev}}}""";
        var replay = await client.WebhookReplayEventAsync("5", "msg_1");
        AssertRequest(stub, HttpMethod.Post, "/webhooks/5/events/msg_1/replay");
        Assert.Equal((6, "succeeded", "msg_1"), (replay.Attempt.Attempt, replay.Attempt.Status, replay.Event.Id));
    }

    [Fact]
    public async Task ContactImport_SendsMappingAndPreviewDecodesIt()
    {
        var (client, stub) = CreateClient("""{"object":"contact_import_preview","header_row":["E-mail","Plan"],"header_is_data":false,"mapping":{"E-mail":"email","Plan":"plan"}}""");
        var mapping = new Dictionary<string, string> { ["E-mail"] = "email", ["Plan"] = "plan" };
        var pv = await client.ContactImportPreviewAsync("aud_1", "uploads/k", mapping);
        AssertRequest(stub, HttpMethod.Post, "/audiences/aud_1/contacts/import/preview");
        Assert.Equal("email", Body(stub).GetProperty("mapping").GetProperty("E-mail").GetString());
        Assert.Equal(new[] { "E-mail", "Plan" }, pv.HeaderRow);
        Assert.False(pv.HeaderIsData);
        Assert.Equal("plan", pv.Mapping["Plan"]);

        await client.ContactImportPreviewAsync("aud_1", "uploads/k");
        Assert.False(Body(stub).TryGetProperty("mapping", out _));

        stub.ResponseBody = """{"imported":1}""";
        await client.ContactImportAsync("aud_1", new ContactImportOptions { StorageKey = "uploads/k", OnConflict = "skip", Mapping = mapping });
        AssertRequest(stub, HttpMethod.Post, "/audiences/aud_1/contacts/import?on_conflict=skip");
        Assert.Equal("uploads/k", Body(stub).GetProperty("storage_key").GetString());
        Assert.Equal("plan", Body(stub).GetProperty("mapping").GetProperty("Plan").GetString());
        await Assert.ThrowsAsync<ArgumentException>(() => client.ContactImportAsync("aud_1", new ContactImportOptions()));
    }
}
