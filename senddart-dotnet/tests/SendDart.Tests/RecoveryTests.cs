using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Text;
using System.Text.Json;
using Xunit;

namespace SendDart.Tests;

public class RecoveryTests
{
    private sealed class MutatingHandler : HttpMessageHandler
    {
        private readonly Action _mutate;
        public List<string> Bodies { get; } = new();
        public MutatingHandler(Action mutate) { _mutate = mutate; }
        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Bodies.Add(await request.Content!.ReadAsStringAsync(cancellationToken));
            var first = Bodies.Count == 1;
            if (first) _mutate();
            var response = new HttpResponseMessage(first ? HttpStatusCode.TooManyRequests : HttpStatusCode.OK) {
                Content = new StringContent(first ? "{\"name\":\"rate_limit_exceeded\"}" : "{\"id\":\"em_one\"}") };
            response.Headers.TryAddWithoutValidation("Retry-After", "0");
            return response;
        }
    }

    [Fact]
    public async Task RetryKeepsOriginalSerializedPayloadWhenCallerChangesOptions()
    {
        var options = new ReceivedEmailReplyOptions { TextBody = "a  b\n\n c" };
        var handler = new MutatingHandler(() => options.TextBody = "changed by caller");
        using var client = new SendDartClient("mb_test", new SendDartClientOptions { HttpMessageHandler = handler });
        await client.ReceivedEmailReplyWithIdempotencyKeyAsync("rcv_one", options, "operation-1");
        Assert.Equal(2, handler.Bodies.Count);
        Assert.Equal(handler.Bodies[0], handler.Bodies[1]);
        Assert.Equal("changed by caller", options.TextBody);
    }

    private static string CorpusPath()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir is not null)
        {
            var path = Path.Combine(dir.FullName, "scripts", "http-recovery-corpus.json");
            if (File.Exists(path)) return path;
            dir = dir.Parent;
        }
        throw new FileNotFoundException("Shared recovery corpus is required");
    }

    [Fact]
    public async Task SharedRecoveryCorpus()
    {
        using var cases = JsonDocument.Parse(File.ReadAllText(CorpusPath()));
        foreach (var c in cases.RootElement.EnumerateArray())
        {
            var status = c.GetProperty("status").GetInt32();
            var attempts = c.GetProperty("attempts").GetInt32();
            var stub = new StubHttpMessageHandler { ResponseBody = "{\"id\":\"em_retry\"}" };
            stub.ScriptedResponses.Enqueue(((HttpStatusCode)status, c.GetProperty("body").GetRawText(), "0"));
            using var client = new SendDartClient("mb_test", new SendDartClientOptions { HttpMessageHandler = stub });
            var key = c.TryGetProperty("key", out var keyValue) ? keyValue.GetString() : null;
            // Drive the common executor to cover arbitrary methods/paths, including
            // a key supplied to an endpoint which does not implement idempotency.
            var request = typeof(SendDartClient).GetMethod("RequestAsync", BindingFlags.Instance | BindingFlags.NonPublic)!.MakeGenericMethod(typeof(JsonElement));
            var task = (Task<JsonElement>)request.Invoke(client, new object?[] {
                new HttpMethod(c.GetProperty("method").GetString()!), c.GetProperty("path").GetString(), new { text = "a  b\n\n c" }, key, CancellationToken.None
            })!;
            if (attempts == 1)
            {
                var error = await Assert.ThrowsAsync<SendDartException>(async () => await task);
                Assert.Equal(status, error.StatusCode);
            }
            else await task;
            Assert.True(stub.Requests.Count == attempts, c.GetProperty("name").GetString());
            if (key is not null) Assert.All(stub.Requests, req => Assert.Equal(key, req.Headers.GetValues("Idempotency-Key").Single()));
        }
    }

    [Fact]
    public async Task ReplyForwardAndHealthContracts()
    {
        var stub = new StubHttpMessageHandler { ResponseBody = "{\"object\":\"email\",\"id\":\"em_one\"}" };
        using var client = new SendDartClient("mb_test", new SendDartClientOptions { HttpMessageHandler = stub });
        await client.ReceivedEmailReplyWithIdempotencyKeyAsync("rcv_one", new ReceivedEmailReplyOptions { TextBody = "a  b\n\n c" }, "reply-1");
        Assert.Equal("reply-1", stub.LastRequest.Headers.GetValues("Idempotency-Key").Single());
        using var body = JsonDocument.Parse(stub.LastRequestBody!);
        Assert.Equal("a  b\n\n c", body.RootElement.GetProperty("text").GetString());
        await client.ReceivedEmailForwardWithIdempotencyKeyAsync("rcv_one", new ReceivedEmailForwardOptions(), "forward-1");
        Assert.Equal("forward-1", stub.LastRequest.Headers.GetValues("Idempotency-Key").Single());
        stub.ResponseBody = "{\"custom_host\":null,\"status\":\"shared\",\"checked_at\":\"2026-09-10T00:00:00Z\"}";
        var health = await client.DomainTrackingHealthAsync("domain one");
        Assert.Equal("shared", health.Status);
        Assert.Null(health.CustomHost);
        Assert.EndsWith("/domains/domain%20one/tracking-health", stub.LastRequest.RequestUri!.AbsoluteUri);
    }

    private static async Task RespondOnce(TcpListener listener, string response, Task? holdBody = null)
    {
        using var connection = await listener.AcceptTcpClientAsync();
        using var stream = connection.GetStream();
        using var reader = new StreamReader(stream, Encoding.ASCII, false, 1024, leaveOpen: true);
        int length = 0;
        while (await reader.ReadLineAsync() is { Length: > 0 } line)
            if (line.StartsWith("Content-Length:", StringComparison.OrdinalIgnoreCase)) length = int.Parse(line.Split(':')[1]);
        var data = new char[length];
        await reader.ReadBlockAsync(data);
        await stream.WriteAsync(Encoding.ASCII.GetBytes(response));
        if (holdBody is not null) await holdBody;
    }

    [Fact]
    public async Task DefaultClientRefusesRedirects()
    {
        using var target = new TcpListener(IPAddress.Loopback, 0);
        using var origin = new TcpListener(IPAddress.Loopback, 0);
        target.Start(); origin.Start();
        var response = RespondOnce(origin, $"HTTP/1.1 307 Temporary Redirect\r\nLocation: http://127.0.0.1:{((IPEndPoint)target.LocalEndpoint).Port}/collect\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{{}}");
        using var client = new SendDartClient("mb_test", new SendDartClientOptions {
            BaseUrl = $"http://127.0.0.1:{((IPEndPoint)origin.LocalEndpoint).Port}", Timeout = TimeSpan.FromSeconds(1) });
        var error = await Assert.ThrowsAsync<SendDartException>(() => client.ReceivedEmailReplyAsync("rcv_one", new ReceivedEmailReplyOptions { TextBody = "private body" }));
        Assert.Equal(307, error.StatusCode);
        Assert.False(target.Pending());
        await response;
    }

    [Fact]
    public async Task DefaultTimeoutIncludesResponseBody()
    {
        using var origin = new TcpListener(IPAddress.Loopback, 0);
        origin.Start();
        var release = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var response = RespondOnce(origin, "HTTP/1.1 200 OK\r\nContent-Length: 100\r\nConnection: close\r\n\r\n{", release.Task);
        using var client = new SendDartClient("mb_test", new SendDartClientOptions {
            BaseUrl = $"http://127.0.0.1:{((IPEndPoint)origin.LocalEndpoint).Port}", Timeout = TimeSpan.FromMilliseconds(100) });
        try {
            var call = client.EmailRetrieveAsync("em_one");
            var error = await Assert.ThrowsAsync<SendDartException>(async () => await call.WaitAsync(TimeSpan.FromSeconds(3)));
            // network_error like every other SDK (it was "timeout" before 1.2.0);
            // IsTimeout / the inner TimeoutException tell a timeout apart.
            Assert.Equal(0, error.StatusCode); Assert.Equal("network_error", error.Name);
            Assert.True(error.IsTimeout); Assert.IsType<TimeoutException>(error.InnerException);
        } finally { release.TrySetResult(); await response; }
    }

    [Fact]
    public async Task RecoveryDetailsUseActualStatusAndTolerateUnknownShapes()
    {
        var stub = new StubHttpMessageHandler { StatusCode = HttpStatusCode.UnprocessableEntity,
            ResponseBody = "{\"statusCode\":503,\"name\":\"validation_error\",\"id\":\"em_one\",\"reserved\":[{\"id\":\"em_one\"}],\"unsent_count\":0}" };
        using var client = new SendDartClient("mb_test", new SendDartClientOptions { HttpMessageHandler = stub });
        var error = await Assert.ThrowsAsync<SendDartException>(() => client.EmailRetrieveAsync("em_one"));
        Assert.Equal(422, error.StatusCode); Assert.Equal("em_one", error.Id);
        Assert.Equal("em_one", Assert.Single(error.Reserved!).Id); Assert.Equal(0, error.UnsentCount);
        stub.ResponseBody = "{\"id\":{},\"reserved\":7,\"unsent_count\":\"unexpected\"}";
        error = await Assert.ThrowsAsync<SendDartException>(() => client.EmailRetrieveAsync("em_one"));
        Assert.Null(error.Id); Assert.Null(error.Reserved); Assert.Null(error.UnsentCount);
        Assert.True(error.Extra.ContainsKey("reserved"));
    }

    // Inbox reply, forward and draft send honour Idempotency-Key (one send per
    // key for 24h), so a generic 503 on them is retried exactly like POST
    // /emails: only when a non-blank key was sent.
    private static readonly (string Name, string Path, Func<SendDartClient, string?, Task<InboxSendResult>> Send)[] InboxSends =
    {
        ("reply", "/api/inboxes/inb_1/threads/thr_1/emails/msg_1/reply",
            (c, key) => c.InboxThreadReplyAsync("inb_1", "thr_1", "msg_1", new InboxThreadReplyOptions { TextBody = "a  b\n\n c" }, key)),
        ("forward", "/api/inboxes/inb_1/threads/thr_1/emails/msg_1/forward",
            (c, key) => c.InboxThreadForwardAsync("inb_1", "thr_1", "msg_1", new InboxThreadForwardOptions { To = "c@x.com" }, key)),
        ("draft send", "/api/inboxes/inb_1/drafts/drf_1/send",
            (c, key) => c.InboxDraftSendAsync("inb_1", "drf_1", key)),
    };

    /// <summary>First answer is a proxy 503 (Retry-After: 0), later ones the send result.</summary>
    private static (SendDartClient Client, StubHttpMessageHandler Stub) OutageThenSent()
    {
        var stub = new StubHttpMessageHandler { ResponseBody = "{\"object\":\"email\",\"id\":\"em_1\",\"inbox_id\":\"inb_1\",\"thread_id\":\"thr_1\"}" };
        stub.ScriptedResponses.Enqueue((HttpStatusCode.ServiceUnavailable, "proxy unavailable", "0"));
        return (new SendDartClient("mb_test", new SendDartClientOptions { HttpMessageHandler = stub }), stub);
    }

    [Fact]
    public async Task KeyedInboxSendsRetryOnceAfterA503AndSucceed()
    {
        foreach (var (name, path, send) in InboxSends)
        {
            var (client, stub) = OutageThenSent();
            using (client)
            {
                var sent = await send(client, name + "-1");
                Assert.Equal("em_1", sent.Id);
            }
            Assert.True(stub.Requests.Count == 2, name);
            for (var i = 0; i < stub.Requests.Count; i++)
            {
                Assert.Equal(HttpMethod.Post, stub.Requests[i].Method);
                Assert.Equal(path, stub.Requests[i].RequestUri!.AbsolutePath);
                Assert.Equal(name + "-1", stub.Requests[i].Headers.GetValues("Idempotency-Key").Single());
                Assert.Equal(stub.RequestBodies[0], stub.RequestBodies[i]);
            }
        }
    }

    [Fact]
    public async Task UnkeyedInboxSendsAreNotRetriedAfterA503()
    {
        foreach (var (name, _, send) in InboxSends)
        {
            foreach (var key in new[] { null, "", "   " })
            {
                var (client, stub) = OutageThenSent();
                using (client)
                {
                    var error = await Assert.ThrowsAsync<SendDartException>(() => send(client, key));
                    Assert.Equal(503, error.StatusCode);
                }
                Assert.True(stub.Requests.Count == 1, $"{name} key='{key}'");
            }
        }
    }

    // Campaign send and continue and event send honour Idempotency-Key like
    // campaign create, so a generic 503 on them is retried only with a key.
    private static readonly (string Name, string Path, Func<SendDartClient, string?, Task> Send)[] CampaignAndEventSends =
    {
        ("campaign send", "/api/campaigns/cmp_1/send",
            (c, key) => c.CampaignSendWithIdempotencyKeyAsync("cmp_1", new CampaignSendOptions { RecipientLimit = 500 }, key)),
        ("campaign continue", "/api/campaigns/cmp_1/continue",
            (c, key) => c.CampaignContinueSendingWithIdempotencyKeyAsync("cmp_1", key)),
        ("event send", "/api/events/send",
            (c, key) => c.EventSendAsync(new EventSendOptions { Name = "signup.completed", Domain = "acme.com", Email = "a@acme.com" }, key)),
        ("campaign create", "/api/campaigns",
            (c, key) => c.CampaignCreateWithIdempotencyKeyAsync(new CampaignCreateOptions { Domain = "acme.com", Name = "Launch" }, key)),
    };

    [Fact]
    public async Task KeyedCampaignAndEventSendsCarryTheKeyAndRetryOnceAfterA503()
    {
        foreach (var (name, path, send) in CampaignAndEventSends)
        {
            var (client, stub) = OutageThenSent();
            using (client) await send(client, name + "-1");
            Assert.True(stub.Requests.Count == 2, name);
            for (var i = 0; i < stub.Requests.Count; i++)
            {
                Assert.Equal(path, stub.Requests[i].RequestUri!.AbsolutePath);
                Assert.Equal(name + "-1", stub.Requests[i].Headers.GetValues("Idempotency-Key").Single());
                Assert.Equal(stub.RequestBodies[0], stub.RequestBodies[i]);
            }
        }
    }

    [Fact]
    public async Task UnkeyedCampaignAndEventSendsSendNoKeyAndAreNotRetriedAfterA503()
    {
        foreach (var (name, _, send) in CampaignAndEventSends)
        {
            foreach (var key in new[] { null, "" })
            {
                var (client, stub) = OutageThenSent();
                using (client)
                {
                    var error = await Assert.ThrowsAsync<SendDartException>(() => send(client, key));
                    Assert.Equal(503, error.StatusCode);
                }
                Assert.True(stub.Requests.Count == 1, $"{name} key='{key}'");
                Assert.False(stub.Requests[0].Headers.Contains("Idempotency-Key"), name);
            }
        }
        // The plain methods send no key either.
        var (plainClient, plain) = OutageThenSent();
        using (plainClient)
        {
            await Assert.ThrowsAsync<SendDartException>(() => plainClient.CampaignContinueSendingAsync("cmp_1"));
        }
        Assert.Single(plain.Requests);
        Assert.False(plain.Requests[0].Headers.Contains("Idempotency-Key"));
    }

    [Fact]
    public async Task AKeyOnEventCreateBuysNoRetry()
    {
        var (client, stub) = OutageThenSent();
        using (client)
        {
            await Assert.ThrowsAsync<SendDartException>(() => client.EventCreateAsync(new EventCreateOptions { Name = "signup.completed" }, "k1"));
        }
        Assert.Single(stub.Requests);
    }

    [Fact]
    public async Task InboxSendPathsTreatTrailingSlashAndQueryLikeEmails()
    {
        var request = typeof(SendDartClient).GetMethod("RequestAsync", BindingFlags.Instance | BindingFlags.NonPublic)!.MakeGenericMethod(typeof(JsonElement));
        async Task<int> Attempts(string path)
        {
            var (client, stub) = OutageThenSent();
            using (client)
            {
                try
                {
                    await (Task<JsonElement>)request.Invoke(client, new object?[] { HttpMethod.Post, path, new { }, "operation-1", CancellationToken.None })!;
                }
                catch (SendDartException) { }
            }
            return stub.Requests.Count;
        }
        Assert.Equal(2, await Attempts("/emails"));
        foreach (var suffix in new[] { "", "/", "?trace=1" })
        {
            var expected = await Attempts("/emails" + suffix);
            foreach (var path in new[] { "/inboxes/inb_1/threads/thr_1/emails/msg_1/reply", "/inboxes/inb_1/threads/thr_1/emails/msg_1/forward",
                "/inboxes/inb_1/drafts/idr_1/send", "/inboxes/inb%2F1/drafts/idr%201/send" })
            {
                Assert.True(expected == await Attempts(path + suffix), path + suffix);
            }
        }
    }
}
