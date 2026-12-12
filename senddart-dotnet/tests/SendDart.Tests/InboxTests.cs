using System.Net;
using System.Text.Json;
using Xunit;

namespace SendDart.Tests;

/// <summary>The 29 Inboxes API calls: inboxes, labels, threads, thread emails, drafts and the agent.</summary>
public class InboxTests
{
    private const string B = "https://www.senddart.com/api/inboxes";

    private const string InboxJson = """{"object":"inbox","id":"inb_1","address":"support@acme.com","name":"Support","from_name":null,"view_mode":"list","domain_id":"d_1","domain":"acme.com","receiving":"ready","forward_address":null,"unread":2,"drafts":0,"last_received_at":null,"created_at":"2026-11-21T00:00:00Z"}""";

    private const string ThreadJson = """{"object":"inbox_thread","id":"thr_1","inbox_id":"inb_1","subject":"Hi","snippet":"Hello","participants":[{"a":"a@b.com","n":"Ann"}],"folder":"inbox","unread":true,"assignee":null,"messages":2,"sent_only":false,"has_attachments":false,"has_draft":true,"labels":[{"id":"lbl_1","name":"VIP","color":"red"}],"column":null,"last_message_at":"2026-11-21T00:00:00Z","trashed_at":null}""";

    private const string SentJson = """{"object":"email","id":"em_9","inbox_id":"inb_1","thread_id":"thr_1"}""";

    private static (ISendDart Client, StubHttpMessageHandler Stub) CreateClient(string responseBody = "{}", HttpStatusCode status = HttpStatusCode.OK)
    {
        var stub = new StubHttpMessageHandler { ResponseBody = responseBody, StatusCode = status };
        var client = SendDartClient.Create("mb_test_key", new SendDartClientOptions { HttpMessageHandler = stub, MaxRetries = 0 });
        return (client, stub);
    }

    private static void AssertRequest(StubHttpMessageHandler stub, HttpMethod method, string url)
    {
        Assert.Equal(method, stub.LastRequest.Method);
        Assert.Equal(url, stub.LastRequest.RequestUri!.AbsoluteUri);
    }

    // Public models also support default System.Text.Json serialization outside the SDK.
    [Theory]
    [InlineData(typeof(EmailMessage), "from,to,subject,cc,bcc,reply_to,html,text,preview_text,headers,attachments,scheduled_at,topic_id,template_id,template,variables")]
    [InlineData(typeof(BatchEmailMessage), "from,to,subject,cc,bcc,reply_to,html,text,preview_text,headers,topic_id,template_id,template,variables")]
    [InlineData(typeof(InboxThreadReplyOptions), "html,text,to,cc,bcc,subject,reply_all,attachments")]
    [InlineData(typeof(InboxThreadForwardOptions), "to,cc,bcc,subject,html,text,attachments")]
    [InlineData(typeof(InboxDraftCreateOptions), "mode,email_id,to,cc,bcc,subject,html,text,attachments")]
    [InlineData(typeof(InboxDraftUpdateOptions), "to,cc,bcc,subject,html,text")]
    public void MessageFieldsPreserveTheExistingWireShape(Type type, string expected)
    {
        var json = JsonSerializer.SerializeToElement(Activator.CreateInstance(type), type);
        Assert.Equal(expected, string.Join(",", json.EnumerateObject().Select(field => field.Name)));
    }

    [Fact]
    public async Task Inboxes_CrudAndDecode()
    {
        var (client, stub) = CreateClient(InboxJson, HttpStatusCode.Created);
        var inbox = await client.InboxCreateAsync(new InboxCreateOptions { EmailAddress = "support@acme.com", Name = "Support", Receiving = "domain" });
        AssertRequest(stub, HttpMethod.Post, B);
        Assert.Equal("""{"email_address":"support@acme.com","name":"Support","receiving":"domain"}""", stub.LastRequestBody);
        Assert.Equal(("inb_1", "ready", 2), (inbox.Id, inbox.Receiving, inbox.Unread));

        await client.InboxCreateAsync(new InboxCreateOptions { Local = "help", DomainId = "d_1" });
        Assert.Equal("""{"local":"help","domain_id":"d_1"}""", stub.LastRequestBody);

        stub.ResponseBody = $$"""{"object":"list","has_more":false,"data":[{{InboxJson}}]}""";
        var list = await client.InboxListAsync(new InboxListOptions { Limit = 10, After = "inb_0" });
        AssertRequest(stub, HttpMethod.Get, B + "?limit=10&after=inb_0");
        Assert.Equal("support@acme.com", list.Data[0].Address);
        await client.InboxListAsync();
        AssertRequest(stub, HttpMethod.Get, B);

        stub.ResponseBody = InboxJson;
        await client.InboxRetrieveAsync("inb_1");
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1");
        await client.InboxUpdateAsync("inb_1", new InboxUpdateOptions { Name = "Help", ViewMode = "board" });
        AssertRequest(stub, HttpMethod.Patch, B + "/inb_1");
        Assert.Equal("""{"name":"Help","view_mode":"board"}""", stub.LastRequestBody);

        stub.ResponseBody = """{"object":"inbox","id":"inb_1","deleted":true}""";
        var gone = await client.InboxDeleteAsync("inb_1");
        AssertRequest(stub, HttpMethod.Delete, B + "/inb_1");
        Assert.Null(stub.LastRequestBody);
        Assert.True(gone.Deleted);
    }

    [Fact]
    public async Task InboxError_ExposesMachineCode()
    {
        var (client, _) = CreateClient("""{"statusCode":422,"name":"validation_error","message":"Choose how this inbox should receive.","code":"receiving_choice_required"}""", HttpStatusCode.UnprocessableEntity);
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.InboxCreateAsync(new InboxCreateOptions { EmailAddress = "x@acme.com" }));
        Assert.Equal("validation_error", ex.Name);
        Assert.Equal("receiving_choice_required", ex.Extra["code"].GetString());
    }

    [Fact]
    public async Task Labels_Crud()
    {
        var (client, stub) = CreateClient("""{"object":"inbox_label","id":"lbl_1","inbox_id":"inb_1","name":"VIP","color":"red","threads":0}""", HttpStatusCode.Created);
        var label = await client.InboxLabelCreateAsync("inb_1", new InboxLabelCreateOptions { Name = "VIP", Color = "red" });
        AssertRequest(stub, HttpMethod.Post, B + "/inb_1/labels");
        Assert.Equal("""{"name":"VIP","color":"red"}""", stub.LastRequestBody);
        Assert.Equal(("lbl_1", "red"), (label.Id, label.Color));

        stub.ResponseBody = """{"object":"list","has_more":false,"data":[]}""";
        await client.InboxLabelListAsync("inb_1");
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/labels");
        await client.InboxLabelListAsync("inb_1", new PaginationOptions { Limit = 5 });
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/labels?limit=5");

        stub.ResponseBody = """{"object":"inbox_label","id":"lbl_1","inbox_id":"inb_1","name":"VIP","color":"blue","threads":3}""";
        await client.InboxLabelUpdateAsync("inb_1", "lbl_1", new InboxLabelUpdateOptions { Color = "blue" });
        AssertRequest(stub, HttpMethod.Patch, B + "/inb_1/labels/lbl_1");
        Assert.Equal("""{"color":"blue"}""", stub.LastRequestBody);

        stub.ResponseBody = """{"object":"inbox_label","id":"lbl_1","inbox_id":"inb_1","deleted":true}""";
        var del = await client.InboxLabelDeleteAsync("inb_1", "lbl_1");
        AssertRequest(stub, HttpMethod.Delete, B + "/inb_1/labels/lbl_1");
        Assert.Equal(("inb_1", true), (del.InboxId, del.Deleted));
    }

    [Fact]
    public async Task Threads_ListSearchGetUpdateDelete()
    {
        var (client, stub) = CreateClient($$"""{"object":"list","has_more":true,"data":[{{ThreadJson}}]}""");
        var page = await client.InboxThreadListAsync("inb_1", new InboxThreadListOptions
        {
            Folder = "archive", Label = "lbl_1", From = new[] { "a@b.com", "c@d.com" }, StartDate = "2026-11-01",
            EndDate = "2026-11-08", Unread = true, Limit = 25, After = "thr_0",
        });
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads?folder=archive&label=lbl_1&from=a%40b.com%2Cc%40d.com&start_date=2026-11-01&end_date=2026-11-08&unread=true&limit=25&after=thr_0");
        var t = page.Data[0];
        Assert.Equal(("VIP", "a@b.com", "Ann", true), (t.Labels[0].Name, t.Participants[0].Address, t.Participants[0].Name, t.HasDraft));
        await client.InboxThreadListAsync("inb_1");
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads");

        await client.InboxThreadSearchAsync("inb_1", new InboxThreadSearchOptions { Query = "invoice is:unread", To = new[] { "ops@acme.com" } });
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads/search?query=invoice%20is%3Aunread&to=ops%40acme.com");

        stub.ResponseBody = ThreadJson;
        await client.InboxThreadRetrieveAsync("inb_1", "thr_1");
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads/thr_1");
        await client.InboxThreadUpdateAsync("inb_1", "thr_1", new InboxThreadUpdateOptions { Folder = "archive", Read = true, Assignee = Patch.Clear<string>() });
        AssertRequest(stub, HttpMethod.Patch, B + "/inb_1/threads/thr_1");
        Assert.Equal("""{"folder":"archive","read":true,"assignee":null}""", stub.LastRequestBody);
        await client.InboxThreadUpdateAsync("inb_1", "thr_1", new InboxThreadUpdateOptions { Assignee = "me@acme.com" });
        Assert.Equal("""{"assignee":"me@acme.com"}""", stub.LastRequestBody);

        stub.ResponseBody = """{"object":"inbox_thread","id":"thr_1","inbox_id":"inb_1","deleted":false,"folder":"trash"}""";
        var trashed = await client.InboxThreadDeleteAsync("inb_1", "thr_1");
        AssertRequest(stub, HttpMethod.Delete, B + "/inb_1/threads/thr_1");
        Assert.Equal((false, "trash"), (trashed.Deleted, trashed.Folder));
    }

    [Fact]
    public async Task ThreadLabels_AddSetRemove()
    {
        var (client, stub) = CreateClient(ThreadJson);
        await client.InboxThreadAddLabelsAsync("inb_1", "thr_1", new InboxThreadAddLabelsOptions { Labels = new[] { "lbl_1", "lbl_2" } });
        AssertRequest(stub, HttpMethod.Post, B + "/inb_1/threads/thr_1/labels");
        Assert.Equal("""{"labels":["lbl_1","lbl_2"]}""", stub.LastRequestBody);
        await client.InboxThreadSetLabelsAsync("inb_1", "thr_1", new InboxThreadSetLabelsOptions());
        AssertRequest(stub, HttpMethod.Put, B + "/inb_1/threads/thr_1/labels");
        Assert.Equal("""{"labels":[]}""", stub.LastRequestBody);
        var t = await client.InboxThreadRemoveLabelAsync("inb_1", "thr_1", "lbl_1");
        AssertRequest(stub, HttpMethod.Delete, B + "/inb_1/threads/thr_1/labels/lbl_1");
        Assert.Equal("thr_1", t.Id);
    }

    [Fact]
    public async Task ThreadEmails_ListGetReplyForward()
    {
        var (client, stub) = CreateClient("""{"object":"list","has_more":false,"data":[{"object":"inbox_email","id":"msg_1","inbox_id":"inb_1","thread_id":"thr_1","direction":"in","source_id":"r_1","stored":true,"from":"a@b.com","from_name":"Ann","reply_to":null,"to":["support@acme.com"],"cc":[],"bcc":[],"subject":"Hi","html":"<p>Hi</p>","text":"Hi","message_id":"<x@y>","flagged":false,"status":null,"error":null,"attachments":[{"id":"0","filename":"a.pdf","content_type":"application/pdf","size":10,"url":"/api/emails/receiving/r_1/attachments/0"}],"created_at":"2026-11-21T00:00:00Z"}]}""");
        var emails = await client.InboxThreadListEmailsAsync("inb_1", "thr_1");
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads/thr_1/emails");
        var m = emails.Data[0];
        Assert.Equal(("in", "<p>Hi</p>", "a.pdf", 10L), (m.Direction, m.HtmlBody, m.Attachments[0].Filename, m.Attachments[0].Size));
        Assert.False(emails.HasMore);

        // Paged: limit / after go on the query only when set; has_more is read.
        stub.ResponseBody = """{"object":"list","has_more":true,"data":[{"object":"inbox_email","id":"msg_2","inbox_id":"inb_1","thread_id":"thr_1","direction":"out","to":[],"cc":[],"bcc":[],"attachments":[]}]}""";
        var page = await client.InboxThreadListEmailsAsync("inb_1", "thr_1", new PaginationOptions { Limit = 1, After = "msg_1" });
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads/thr_1/emails?limit=1&after=msg_1");
        Assert.True(page.HasMore);
        Assert.Equal("msg_2", page.Data[0].Id);
        await client.InboxThreadListEmailsAsync("inb_1", "thr_1", new PaginationOptions { Limit = 50 });
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads/thr_1/emails?limit=50");
        await client.InboxThreadListEmailsAsync("inb_1", "thr_1", null);
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads/thr_1/emails");
        await client.InboxThreadListEmailsAsync("inb_1", "thr_1", CancellationToken.None);
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads/thr_1/emails");

        stub.ResponseBody = """{"object":"inbox_email","id":"msg_1","inbox_id":"inb_1","thread_id":"thr_1","direction":"out","stored":true,"to":[],"cc":[],"bcc":[],"attachments":[]}""";
        await client.InboxThreadRetrieveEmailAsync("inb_1", "thr_1", "msg_1");
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/threads/thr_1/emails/msg_1");

        stub.ResponseBody = SentJson;
        var sent = await client.InboxThreadReplyAsync("inb_1", "thr_1", "msg_1", new InboxThreadReplyOptions { TextBody = "Thanks!", ReplyAll = true }, idempotencyKey: "idem-1");
        AssertRequest(stub, HttpMethod.Post, B + "/inb_1/threads/thr_1/emails/msg_1/reply");
        Assert.Equal("""{"text":"Thanks!","reply_all":true}""", stub.LastRequestBody);
        Assert.Equal("idem-1", stub.LastRequest.Headers.GetValues("Idempotency-Key").Single());
        Assert.Equal(("em_9", "thr_1"), (sent.Id, sent.ThreadId));

        await client.InboxThreadForwardAsync("inb_1", "thr_1", "msg_1", new InboxThreadForwardOptions
        {
            To = "ops@acme.com", TextBody = "FYI",
            Attachments = new List<EmailAttachment> { new() { Filename = "a.txt", Content = "YQ==" } },
        });
        AssertRequest(stub, HttpMethod.Post, B + "/inb_1/threads/thr_1/emails/msg_1/forward");
        Assert.Equal("""{"to":["ops@acme.com"],"text":"FYI","attachments":[{"filename":"a.txt","content":"YQ=="}]}""", stub.LastRequestBody);
        Assert.False(stub.LastRequest.Headers.Contains("Idempotency-Key"));
    }

    [Fact]
    public async Task Drafts_CrudAndSend()
    {
        const string draft = """{"object":"inbox_draft","id":"drf_1","inbox_id":"inb_1","mode":"reply","thread_id":"thr_1","reply_to_id":"msg_1","to":["a@b.com"],"cc":[],"bcc":[],"subject":"Re: Hi","html":"","text":"Draft","attachments":[],"author":"me@acme.com","updated_at":"2026-11-21T00:00:00Z"}""";
        var (client, stub) = CreateClient(draft, HttpStatusCode.Created);
        var d = await client.InboxDraftCreateAsync("inb_1", new InboxDraftCreateOptions { Mode = "reply", EmailId = "msg_1", TextBody = "Draft" });
        AssertRequest(stub, HttpMethod.Post, B + "/inb_1/drafts");
        Assert.Equal("""{"mode":"reply","email_id":"msg_1","text":"Draft"}""", stub.LastRequestBody);
        Assert.Equal(("reply", "msg_1", "Draft"), (d.Mode, d.ReplyToId, d.TextBody));

        stub.ResponseBody = $$"""{"object":"list","has_more":false,"data":[{{draft}}]}""";
        await client.InboxDraftListAsync("inb_1", new InboxDraftListOptions { Limit = 5 });
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/drafts?limit=5");
        await client.InboxDraftListAsync("inb_1");
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/drafts");

        stub.ResponseBody = draft;
        await client.InboxDraftRetrieveAsync("inb_1", "drf_1");
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/drafts/drf_1");
        await client.InboxDraftUpdateAsync("inb_1", "drf_1", new InboxDraftUpdateOptions { To = new[] { "a@b.com", "c@d.com" }, Subject = "Re: Hi", HtmlBody = "<p>x</p>" });
        AssertRequest(stub, HttpMethod.Patch, B + "/inb_1/drafts/drf_1");
        var patch = JsonDocument.Parse(stub.LastRequestBody!).RootElement;
        Assert.Equal(2, patch.GetProperty("to").GetArrayLength());
        Assert.Equal(("Re: Hi", "<p>x</p>"), (patch.GetProperty("subject").GetString(), patch.GetProperty("html").GetString()));
        Assert.False(patch.TryGetProperty("text", out _));

        stub.ResponseBody = """{"object":"inbox_draft","id":"drf_1","inbox_id":"inb_1","deleted":true}""";
        var del = await client.InboxDraftDeleteAsync("inb_1", "drf_1");
        AssertRequest(stub, HttpMethod.Delete, B + "/inb_1/drafts/drf_1");
        Assert.True(del.Deleted);

        stub.ResponseBody = SentJson;
        var sent = await client.InboxDraftSendAsync("inb_1", "drf_1", "idem-2");
        AssertRequest(stub, HttpMethod.Post, B + "/inb_1/drafts/drf_1/send");
        Assert.Null(stub.LastRequestBody);
        Assert.Equal("idem-2", stub.LastRequest.Headers.GetValues("Idempotency-Key").Single());
        Assert.Equal("em_9", sent.Id);
    }

    [Fact]
    public async Task Agent_RetrieveAndUpdateWithTone()
    {
        var (client, stub) = CreateClient("""{"object":"inbox_agent","inbox_id":"inb_1","instructions":"Be brief.","actions":["draft_reply"],"tone":{"length":20,"register":50},"available_actions":["draft_reply","apply_label"],"updated_at":null}""");
        var agent = await client.InboxAgentRetrieveAsync("inb_1");
        AssertRequest(stub, HttpMethod.Get, B + "/inb_1/agent");
        Assert.Equal((20, 50, 2), (agent.Tone.Length!.Value, agent.Tone.Register!.Value, agent.AvailableActions.Count));

        await client.InboxAgentUpdateAsync("inb_1", new InboxAgentUpdateOptions
        {
            Instructions = "Be brief.", Actions = new[] { "draft_reply", "archive" }, Tone = new InboxAgentTone { Length = 20, Register = 80 },
        });
        AssertRequest(stub, HttpMethod.Patch, B + "/inb_1/agent");
        var body = JsonDocument.Parse(stub.LastRequestBody!).RootElement;
        Assert.Equal(2, body.GetProperty("actions").GetArrayLength());
        Assert.Equal(80, body.GetProperty("tone").GetProperty("register").GetInt32());
        await client.InboxAgentUpdateAsync("inb_1", new InboxAgentUpdateOptions { Tone = new InboxAgentTone { Length = 10 } });
        Assert.Equal("""{"tone":{"length":10}}""", stub.LastRequestBody);
    }

    [Fact]
    public async Task Import_IsCalledAgainWhileMore()
    {
        var stub = new StubHttpMessageHandler();
        stub.ScriptedResponses.Enqueue((HttpStatusCode.OK, """{"object":"inbox_import","inbox_id":"inb_1","imported":40,"more":true}""", null));
        stub.ScriptedResponses.Enqueue((HttpStatusCode.OK, """{"object":"inbox_import","inbox_id":"inb_1","imported":3,"more":false}""", null));
        var client = SendDartClient.Create("mb_test_key", new SendDartClientOptions { HttpMessageHandler = stub });

        var total = 0;
        InboxImportResult page;
        do
        {
            page = await client.InboxImportAsync("inb_1");
            total += page.Imported;
        } while (page.More);

        Assert.Equal(43, total);
        Assert.Equal(2, stub.Requests.Count);
        AssertRequest(stub, HttpMethod.Post, "https://www.senddart.com/api/inboxes/inb_1/import");
        Assert.Null(stub.LastRequestBody);
        Assert.Equal("inb_1", page.InboxId);
    }

    [Fact]
    public async Task SendResults_CarrySuppressedAndSkippedAttachments_AndInboxDomainStatus()
    {
        var (client, stub) = CreateClient("""
            {"object":"email","id":"em_9","inbox_id":"inb_1","thread_id":"thr_1","suppressed":["gone@example.com"],"skipped_attachments":["big.pdf"]}
            """);
        var sent = await client.InboxThreadForwardAsync("inb_1", "thr_1", "msg_1", new InboxThreadForwardOptions { To = "a@example.com" });
        Assert.Equal(new[] { "gone@example.com" }, sent.Suppressed);
        Assert.Equal(new[] { "big.pdf" }, sent.SkippedAttachments);

        stub.ResponseBody = """{"object":"email","id":"em_9","inbox_id":"inb_1","thread_id":"thr_1","suppressed":[]}""";
        sent = await client.InboxDraftSendAsync("inb_1", "drf_1");
        Assert.Empty(sent.Suppressed);
        Assert.Null(sent.SkippedAttachments);

        stub.ResponseBody = """{"object":"email","id":"em_2","skipped_attachments":["a.zip"]}""";
        var forwarded = await client.ReceivedEmailForwardAsync("rcv_1", new ReceivedEmailForwardOptions { From = "a@acme.com", To = "b@example.com" });
        Assert.Equal(new[] { "a.zip" }, forwarded.SkippedAttachments);

        stub.ResponseBody = InboxJson.Replace("\"domain\":\"acme.com\",", "\"domain\":\"acme.com\",\"domain_status\":\"verified\",");
        Assert.Contains("domain_status", stub.ResponseBody);
        Assert.Equal("verified", (await client.InboxRetrieveAsync("inb_1")).DomainStatus);
        stub.ResponseBody = InboxJson;
        Assert.Null((await client.InboxRetrieveAsync("inb_1")).DomainStatus);
    }

    [Fact]
    public async Task Batch_ItemErrorsAndFailedIndex()
    {
        var (client, stub) = CreateClient("""
            {"data":[{"id":"em_1"}],"errors":[{"index":1,"name":"validation_error","message":"bad address"}]}
            """);
        var messages = new[]
        {
            new BatchEmailMessage { From = "a@acme.com", To = "b@example.com", Subject = "1" },
            new BatchEmailMessage { From = "a@acme.com", To = "bad", Subject = "2" },
        };
        var batch = await client.EmailBatchSendAsync(messages);
        var item = Assert.Single(batch.Errors!);
        Assert.Equal((1, "validation_error", "bad address"), (item.Index, item.Name, item.Message));

        stub.StatusCode = HttpStatusCode.TooManyRequests;
        stub.ResponseBody = """
            {"statusCode":429,"name":"daily_quota_exceeded","message":"x","sent":[{"id":"em_1"}],"sent_count":1,
             "failed_index":2,"errors":[{"index":1,"name":"validation_error","message":"bad address"}]}
            """;
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.EmailBatchSendAsync(messages, idempotencyKey: "b-1"));
        Assert.Equal(2, ex.FailedIndex);
        Assert.Equal(1, ex.SentCount);
        Assert.Equal(1, Assert.Single(ex.Errors!).Index);
        Assert.Equal(2, stub.Requests.Count); // one request for each call

        stub.StatusCode = HttpStatusCode.NotFound;
        stub.ResponseBody = """{"statusCode":404,"name":"not_found","message":"x"}""";
        ex = await Assert.ThrowsAsync<SendDartException>(() => client.EmailRetrieveAsync("em_1"));
        Assert.Null(ex.Errors);
        Assert.Null(ex.FailedIndex);
    }

    [Fact]
    public async Task ContactSegmentAndTopicCalls_ByEmail_TakeADomain()
    {
        var (client, stub) = CreateClient("""{"id":"c_1","object":"list","has_more":false,"data":[]}""");
        const string C = "https://www.senddart.com/api/contacts/ada%40example.com";

        await client.ContactAddToSegmentInDomainAsync("ada@example.com", "seg_1", "yourdomain.com");
        AssertRequest(stub, HttpMethod.Post, C + "/segments/seg_1?domain=yourdomain.com");
        Assert.Null(stub.LastRequestBody);
        await client.ContactRemoveFromSegmentInDomainAsync("ada@example.com", "seg_1", "yourdomain.com");
        AssertRequest(stub, HttpMethod.Delete, C + "/segments/seg_1?domain=yourdomain.com");
        await client.ContactListSegmentsInDomainAsync("ada@example.com", "yourdomain.com", new PaginationOptions { Limit = 5 });
        AssertRequest(stub, HttpMethod.Get, C + "/segments?limit=5&domain=yourdomain.com");
        await client.ContactRetrieveTopicsInDomainAsync("ada@example.com", "yourdomain.com");
        AssertRequest(stub, HttpMethod.Get, C + "/topics?domain=yourdomain.com");

        await client.ContactUpdateTopicsAsync("ada@example.com", new ContactTopicsUpdateOptions { Domain = "yourdomain.com" });
        AssertRequest(stub, HttpMethod.Patch, C + "/topics");
        Assert.Equal("""{"topics":[],"domain":"yourdomain.com"}""", stub.LastRequestBody);
        await client.ContactUpdateTopicsAsync("c_1", new ContactTopicsUpdateOptions());
        Assert.Equal("""{"topics":[]}""", stub.LastRequestBody);
    }

    [Fact]
    public async Task ImportEventAndAutomation_NewFields()
    {
        var (client, stub) = CreateClient("""
            {"object":"contact_import","imported":8,"updated":0,"skipped":2,"total":10,"invalid_rows":1,
             "bad_rows":[{"row":7,"reason":"Not a valid email address."}],"duplicate_rows":1}
            """);
        var imported = await client.ContactImportAsync("aud_1", "email\na@b.com");
        var bad = Assert.Single(imported.BadRows!);
        Assert.Equal((7, "Not a valid email address."), (bad.Row, bad.Reason));
        Assert.Equal(1, imported.DuplicateRows);

        stub.ResponseBody = """{"object":"sheet_import","imported":2,"updated":0,"skipped":2,"total":4,"segment_id":null,"segment_name":null,"segment_added":0,"variables":[],"bad_rows":[{"row":3,"reason":"Not a valid email."}],"duplicate_rows":1}""";
        var sheet = await client.AudienceImportSheetAsync("aud_1", "https://docs.google.com/x");
        var sheetBad = Assert.Single(sheet.BadRows!);
        Assert.Equal((3, "Not a valid email."), (sheetBad.Row, sheetBad.Reason));
        Assert.Equal(1, sheet.DuplicateRows);
        Assert.Null(sheet.SegmentSkipped);

        stub.ResponseBody = """{"object":"sheet_import","imported":2,"updated":0,"skipped":0,"total":2,"segment_id":null,"segment_name":null,"segment_added":0,"variables":[],"bad_rows":[],"duplicate_rows":0,"segment_skipped":{"reason":"segment_limit_reached","message":"Your plan's segment limit is reached."}}""";
        var limited = await client.AudienceImportSheetAsync("aud_1", "https://docs.google.com/x");
        Assert.Null(limited.SegmentId);
        Assert.Null(limited.SegmentName);
        Assert.Equal("segment_limit_reached", limited.SegmentSkipped!.Reason);

        stub.ResponseBody = """{"object":"event","id":"ev_1","event":"signup.completed","contact_id":"c_1","enrolled":0,"run_limit_reached":true}""";
        var ev = await client.EventSendAsync(new EventSendOptions { Name = "signup.completed", Domain = "yourdomain.com", Email = "a@b.com" });
        Assert.True(ev.RunLimitReached);

        stub.StatusCode = HttpStatusCode.Conflict;
        stub.ResponseBody = """{"statusCode":409,"name":"insufficient_automation_runs","message":"x","contacts":1200,"runs_left":200}""";
        var before = stub.Requests.Count;
        var ex = await Assert.ThrowsAsync<SendDartException>(() => client.AutomationUpdateAsync("auto_1", new AutomationUpdateOptions { Status = "enabled" }));
        Assert.Equal(("insufficient_automation_runs", 409), (ex.Name, ex.StatusCode));
        Assert.Equal(1200, ex.Extra["contacts"].GetInt32());
        Assert.Equal(200, ex.Extra["runs_left"].GetInt32());
        Assert.Equal(before + 1, stub.Requests.Count);

        stub.StatusCode = HttpStatusCode.OK;
        stub.ResponseBody = """{"object":"automation","id":"auto_1","name":"A","status":"enabled"}""";
        await client.AutomationUpdateAsync("auto_1", new AutomationUpdateOptions { Status = "enabled", AllowPartial = true });
        using var body = System.Text.Json.JsonDocument.Parse(stub.LastRequestBody!);
        Assert.True(body.RootElement.GetProperty("allow_partial").GetBoolean());
        await client.AutomationUpdateAsync("auto_1", new AutomationUpdateOptions { Status = "enabled" });
        Assert.DoesNotContain("allow_partial", stub.LastRequestBody);
    }
}
