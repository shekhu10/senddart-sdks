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
}
