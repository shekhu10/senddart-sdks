package com.senddart.tests;

import com.senddart.SendDart;
import com.senddart.SendDartException;
import com.senddart.SendDartResponse;
import com.senddart.http.DefaultHttpTransport;
import com.senddart.http.HttpResult;
import com.senddart.json.Json;
import com.senddart.requests.BatchEmailRequest;
import com.senddart.requests.CampaignFollowupRequest;
import com.senddart.requests.CreateCampaignRequest;
import com.senddart.requests.CreateDomainRequest;
import com.senddart.requests.ForwardEmailRequest;
import com.senddart.requests.ImportContactsRequest;
import com.senddart.requests.SendEventRequest;
import com.senddart.requests.UpdateAutomationRequest;
import com.senddart.requests.UpdateContactTopicsRequest;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

/**
 * The 1.2.0 fixes: per-route timeout floors, the 429 retry rule and the
 * Retry-After cap, refused path ids, manual campaign batches, campaign
 * idempotency keys, and custom tracking on domain create.
 */
public final class SdkFixesTest {
    public static void run() throws Exception {
        Check.suite("SdkFixes");
        timeoutFloors();
        retryRules();
        pathIds();
        campaigns();
        domains();
        inboxAndBatchExtras();
        contactsAutomationsEvents();
    }

    /** POST to a long-running route gets max(configured, floor); nothing else changes. */
    private static void timeoutFloors() throws Exception {
        Duration five = Duration.ofSeconds(5);
        String[][] floors = {
            {"/api/emails/batch", "120"},
            {"/api/contacts/batch", "120"},
            {"/api/audiences/aud_1/contacts/batch", "120"},
            {"/api/audiences/aud_1/contacts/import", "300"},
            {"/api/audiences/aud_1/contacts/import/preview", "300"},
            {"/api/audiences/aud_1/contacts/import-sheet", "120"},
            {"/api/automations/aut_1/ai", "120"},
            {"/api/segments/seg_1/move", "300"},
            {"/api/contacts/batch?on_conflict=skip", "120"},
        };
        for (String[] f : floors) {
            Check.eq("floor " + f[0], Duration.ofSeconds(Long.parseLong(f[1])),
                    DefaultHttpTransport.timeoutFor("POST", "https://x.test" + f[0], five));
        }
        for (String path : new String[] {"/api/emails", "/api/audiences/aud_1/contacts/import/upload",
                "/api/suppressions/batch/add", "/api/campaigns/cmp_1/send"}) {
            Check.eq("no floor " + path, five, DefaultHttpTransport.timeoutFor("POST", "https://x.test" + path, five));
        }
        Check.eq("no floor on GET", five, DefaultHttpTransport.timeoutFor("GET", "https://x.test/api/emails/batch", five));
        Check.eq("above the floor kept", Duration.ofMinutes(10),
                DefaultHttpTransport.timeoutFor("POST", "https://x.test/api/emails/batch", Duration.ofMinutes(10)));
        Check.isNull("no timeout stays none",
                DefaultHttpTransport.timeoutFor("POST", "https://x.test/api/segments/s/move", null));

        // The real transport puts that timeout on the request it sends.
        FakeClient client = new FakeClient();
        DefaultHttpTransport transport = new DefaultHttpTransport(client, five, 0);
        transport.execute("POST", "https://x.test/api/segments/seg_1/move", Collections.emptyMap(), "{}");
        transport.execute("POST", "https://x.test/api/emails", Collections.emptyMap(), "{}");
        Check.eq("move request timeout", Optional.of(Duration.ofSeconds(300)), client.sent.get(0).timeout());
        Check.eq("send request timeout", Optional.of(five), client.sent.get(1).timeout());
        new DefaultHttpTransport(client, null, 0)
                .execute("POST", "https://x.test/api/emails/batch", Collections.emptyMap(), "{}");
        Check.eq("no timeout on the batch route either", Optional.empty(), client.sent.get(2).timeout());
    }

    /** A 429 retries only for a throttle; a Retry-After over 30s is returned, not slept. */
    private static void retryRules() throws Exception {
        String[][] cases = {
            {"rate_limit_exceeded", "{\"name\":\"rate_limit_exceeded\"}", "2"},
            {"reputation retryable", "{\"name\":\"reputation_limit_exceeded\",\"reputation\":{\"retryable\":true,\"scope\":\"domain\"}}", "2"},
            {"reputation not retryable", "{\"name\":\"reputation_limit_exceeded\",\"reputation\":{\"retryable\":false,\"scope\":\"tenant\"}}", "1"},
            {"reputation without detail", "{\"name\":\"reputation_limit_exceeded\"}", "1"},
            {"daily quota", "{\"name\":\"daily_quota_exceeded\"}", "1"},
            {"monthly quota", "{\"name\":\"monthly_quota_exceeded\"}", "1"},
            {"contact limit", "{\"name\":\"contact_limit_reached\"}", "1"},
            {"automation quota", "{\"name\":\"automation_quota_exceeded\"}", "1"},
            {"ai credits", "{\"name\":\"ai_credits_exceeded\"}", "1"},
            {"active key cap", "{\"name\":\"max_active_keys\"}", "1"},
            {"unnamed", "{}", "1"},
            {"not JSON", "too many requests", "1"},
        };
        for (String[] c : cases) {
            for (String method : new String[] {"GET", "POST"}) {
                FakeClient client = new FakeClient();
                client.answer(429, c[1], "0");
                HttpResult res = new DefaultHttpTransport(client, Duration.ofSeconds(2), 2)
                        .execute(method, "https://x.test/api/domains", Collections.emptyMap(), method.equals("GET") ? null : "{}");
                Check.eq("429 " + c[0] + " " + method + " attempts", Integer.parseInt(c[2]), client.sent.size());
                Check.eq("429 " + c[0] + " " + method + " final status", c[2].equals("2") ? 200 : 429, res.statusCode());
            }
        }

        // Retry-After beyond the 30s cap: one attempt, at once, the header intact.
        for (int status : new int[] {429, 503}) {
            FakeClient client = new FakeClient();
            client.answer(status, "{\"name\":\"rate_limit_exceeded\",\"message\":\"slow down\"}", "3600");
            SendDart mb = new SendDart("mb_test", "https://x.test/api", new DefaultHttpTransport(client, Duration.ofSeconds(2), 2));
            long started = System.nanoTime();
            try {
                mb.domains().list();
                Check.isTrue(status + " long Retry-After throws", false);
            } catch (SendDartException e) {
                Check.eq(status + " long Retry-After: original status", status, e.getStatusCode());
                Check.eq(status + " long Retry-After: full wait", Long.valueOf(3600), e.getRateLimit().retryAfterSeconds());
            }
            Check.eq(status + " long Retry-After: one attempt", 1, client.sent.size());
            Check.isTrue(status + " long Retry-After: no sleep", System.nanoTime() - started < 5_000_000_000L);
        }
        // Exactly 30s is still waited out (the cap itself is allowed) — checked via the parser.
        Check.eq("Retry-After 30 still a wait", 30_000L, DefaultHttpTransport.parseRetryAfterMs("30"));

        // The keyed campaign and event writes are de-duplicated by the server, so a
        // generic 503 on them is retried like POST /emails — only with a key.
        // Recording an event definition (POST /events) ignores the key: never retried.
        String[][] keyed = {
            {"/campaigns", "2"}, {"/campaigns/cmp_1/send", "2"}, {"/campaigns/cmp_1/continue", "2"},
            {"/campaigns/cmp_1/followups", "2"}, {"/campaigns/cmp_1/test", "2"}, {"/events/send", "2"},
            {"/events", "1"}, {"/campaigns//send", "1"}, {"/campaigns/cmp_1/send/", "1"},
            {"/campaigns/cmp_1/cancel", "1"},
        };
        for (String[] c : keyed) {
            for (boolean withKey : new boolean[] {true, false}) {
                FakeClient client = new FakeClient();
                client.answer(503, "proxy unavailable", "0");
                new DefaultHttpTransport(client, Duration.ofSeconds(2), 2).execute("POST", "https://x.test/api" + c[0],
                        withKey ? Map.of("Idempotency-Key", "op-1") : Collections.emptyMap(), "{}");
                Check.eq((withKey ? "keyed " : "unkeyed ") + c[0] + " 503 attempts",
                        withKey ? Integer.parseInt(c[1]) : 1, client.sent.size());
            }
        }
    }

    /** "", "." and ".." never reach a URL path; dots inside an id are fine. */
    private static void pathIds() {
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test", "https://api.test", t);
        for (String id : new String[] {"", ".", ".."}) {
            try {
                mb.emails().get(id);
                Check.isTrue("emails.get(\"" + id + "\") refused", false);
            } catch (SendDartException e) {
                Check.eq("emails.get(\"" + id + "\") validation_error", "validation_error", e.getName());
                Check.eq("emails.get(\"" + id + "\") status 0", 0, e.getStatusCode());
            }
            Check.isTrue("segments.remove(\"" + id + "\") refused", refused(() -> mb.segments().remove(id)));
            Check.isTrue("threads.get(inb_1, \"" + id + "\") refused", refused(() -> mb.inboxes().threads().get("inb_1", id)));
            Check.isTrue("receiving attachment \"" + id + "\" refused",
                    refused(() -> mb.emails().receiving().getAttachment("rcv_1", id)));
        }
        Check.eq("refused ids sent nothing", 0, t.urls.size());
        for (String id : new String[] {"...", ".a", "a..b", "em_1"}) mb.emails().get(id);
        Check.eq("ordinary ids sent", "[https://api.test/emails/..., https://api.test/emails/.a, "
                + "https://api.test/emails/a..b, https://api.test/emails/em_1]", t.urls.toString());
    }

    private static boolean refused(Runnable call) {
        try {
            call.run();
            return false;
        } catch (SendDartException e) {
            return "validation_error".equals(e.getName()) && e.getStatusCode() == 0;
        }
    }

    /** Manual batches, the six-field send answer, and the optional idempotency keys. */
    private static void campaigns() {
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test", "https://api.test", t);
        t.respond(200, "{\"id\":\"cmp_1\",\"batch_id\":\"cb_1\",\"selected_count\":250,\"status\":\"queued\","
                + "\"scheduled_at\":null,\"recipients\":250}");
        SendDartResponse batch = mb.campaigns().sendBatch("cmp_1", 500);
        Check.eq("sendBatch url", "https://api.test/campaigns/cmp_1/send", t.lastUrl);
        Check.eq("sendBatch body", "{\"recipient_limit\":500}", t.lastBody);
        Check.eq("sendBatch id", "cmp_1", batch.getString("id"));
        Check.eq("sendBatch batch_id", "cb_1", batch.getString("batch_id"));
        Check.eq("sendBatch selected_count", Integer.valueOf(250), batch.getInt("selected_count"));
        Check.eq("sendBatch status", "queued", batch.getString("status"));
        Check.isNull("sendBatch scheduled_at", batch.getString("scheduled_at"));
        Check.eq("sendBatch recipients", Integer.valueOf(250), batch.getInt("recipients"));

        mb.campaigns().sendBatch("cmp_1", 10, "2026-12-01T09:00:00Z", "Europe/London");
        Map<?, ?> body = (Map<?, ?>) Json.parse(t.lastBody);
        Check.eq("scheduled sendBatch scheduled_at", "2026-12-01T09:00:00Z", body.get("scheduled_at"));
        Check.eq("scheduled sendBatch timezone", "Europe/London", body.get("schedule_timezone"));
        Check.eq("scheduled sendBatch limit", 10L, body.get("recipient_limit"));
        mb.campaigns().send("cmp_1");
        Check.eq("plain send has no recipient_limit", "{}", t.lastBody);

        CreateCampaignRequest create = CreateCampaignRequest.builder().domain("example.com").name("Launch").build();
        t.respond(200, "{\"id\":\"cmp_2\"}");
        mb.campaigns().create(create, "launch-1");
        Check.eq("create key", "launch-1", t.lastHeaders.get("Idempotency-Key"));
        Check.eq("create url", "https://api.test/campaigns", t.lastUrl);
        mb.campaigns().create(create);
        Check.isNull("create without key", t.lastHeaders.get("Idempotency-Key"));

        CampaignFollowupRequest fu = CampaignFollowupRequest.builder()
                .condition("opened").delayDays(2).delayHours(0).build();
        mb.campaigns().createFollowup("cmp_1", fu, "fu-1");
        Check.eq("followup key", "fu-1", t.lastHeaders.get("Idempotency-Key"));
        Check.eq("followup url", "https://api.test/campaigns/cmp_1/followups", t.lastUrl);
        mb.campaigns().createFollowup("cmp_1", fu);
        Check.isNull("followup without key", t.lastHeaders.get("Idempotency-Key"));

        // Inline follow-ups are told apart by mode.
        t.respond(200, "{\"object\":\"campaign\",\"id\":\"cmp_1\",\"followups\":["
                + "{\"id\":\"fu_1\",\"condition\":\"not_opened\",\"mode\":\"legacy\"},"
                + "{\"id\":\"fu_2\",\"condition\":\"opened\",\"mode\":\"auto\"}]}");
        SendDartResponse c = mb.campaigns().get("cmp_1");
        Check.eq("inline follow-up mode", "legacy", c.getString("followups.0.mode"));
        Check.eq("managed follow-up mode", "auto", c.getString("followups.1.mode"));
    }

    private static void domains() {
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test", "https://api.test", t);
        mb.domains().create(CreateDomainRequest.builder().name("example.com").customTracking(true).build());
        Check.eq("domain create custom_tracking", "{\"name\":\"example.com\",\"custom_tracking\":true}", t.lastBody);
    }

    /**
     * Inbox import, the send extras (suppressed, skipped_attachments), the
     * inbox's domain_status, and the batch item errors on a result and on an
     * error.
     */
    private static void inboxAndBatchExtras() {
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test", "https://api.test", t);
        t.respond(200, "{\"object\":\"inbox_import\",\"inbox_id\":\"inb_1\",\"imported\":40,\"more\":true}");
        SendDartResponse imp = mb.inboxes().importMail("inb_1");
        Check.eq("inbox import method", "POST", t.lastMethod);
        Check.eq("inbox import url", "https://api.test/inboxes/inb_1/import", t.lastUrl);
        Check.eq("inbox import imported", Integer.valueOf(40), imp.getInt("imported"));
        Check.eq("inbox import more", Boolean.TRUE, imp.getBoolean("more"));

        t.respond(200, "{\"object\":\"email\",\"id\":\"em_2\",\"inbox_id\":\"inb_1\",\"thread_id\":\"thr_2\","
                + "\"suppressed\":[\"gone@example.com\"],\"skipped_attachments\":[\"big.zip\"]}");
        SendDartResponse sent = mb.inboxes().drafts().send("inb_1", "drf_1");
        Check.eq("inbox send suppressed", "gone@example.com", sent.getString("suppressed.0"));
        Check.eq("inbox send skipped", "big.zip", sent.getString("skipped_attachments.0"));
        t.respond(200, "{\"object\":\"inbox\",\"id\":\"inb_1\",\"domain_status\":\"verified\"}");
        Check.eq("inbox domain_status", "verified", mb.inboxes().get("inb_1").getString("domain_status"));
        t.respond(200, "{\"object\":\"email\",\"id\":\"em_9\",\"skipped_attachments\":[\"scan.pdf\"]}");
        SendDartResponse fwd = mb.emails().receiving().forward("rcv_1",
                ForwardEmailRequest.builder().from("a@yourdomain.com").to("c@example.com").build());
        Check.eq("received forward skipped", "scan.pdf", fwd.getString("skipped_attachments.0"));

        java.util.List<BatchEmailRequest> items = Collections.singletonList(BatchEmailRequest.builder()
                .from("a@yourdomain.com").to("b@example.com").subject("Hi").text("x").build());
        t.respond(200, "{\"data\":[{\"id\":\"em_1\"}],\"errors\":[{\"index\":1,\"name\":\"validation_error\","
                + "\"message\":\"Recipient is suppressed.\"}]}");
        SendDartResponse batch = mb.batch().sendEmails(items);
        Check.eq("batch 200 errors index", Integer.valueOf(1), batch.getInt("errors.0.index"));
        t.respond(429, "{\"statusCode\":429,\"name\":\"daily_quota_exceeded\",\"message\":\"Daily send limit reached.\","
                + "\"sent\":[{\"id\":\"em_1\"}],\"sent_count\":1,\"failed_index\":2,\"errors\":[{\"index\":1,"
                + "\"name\":\"validation_error\",\"message\":\"Recipient is suppressed.\"}]}");
        try {
            mb.batch().sendEmails(items);
            Check.isTrue("stopped batch throws", false);
        } catch (SendDartException e) {
            Check.eq("batch error failed_index", Integer.valueOf(2), e.getFailedIndex());
            Check.eq("batch error errors", 1, e.getErrors().size());
            Check.eq("batch error errors name", "validation_error", e.getErrors().get(0).get("name"));
        }
        t.respond(422, "{\"statusCode\":422,\"name\":\"validation_error\",\"message\":\"bad\",\"errors\":[\"not\",\"items\"]}");
        try {
            mb.batch().sendEmails(items);
            Check.isTrue("other-shaped errors throws", false);
        } catch (SendDartException e) {
            Check.isTrue("other-shaped errors read as null", e.getErrors() == null && e.getFailedIndex() == null);
        }
    }

    /**
     * Domain-pinned contact segment/topic calls, CSV import rows, the event
     * run-limit flag, and allow_partial with its 409.
     */
    private static void contactsAutomationsEvents() {
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test", "https://api.test", t);
        t.respond(200, "{\"id\":\"seg_1\"}");
        mb.contacts().addToSegment("jane@example.com", "seg_1", "example.com");
        Check.eq("add to segment in domain url",
                "https://api.test/contacts/jane%40example.com/segments/seg_1?domain=example.com", t.lastUrl);
        mb.contacts().removeFromSegment("jane@example.com", "seg_1", null);
        Check.eq("remove from segment, no domain", "https://api.test/contacts/jane%40example.com/segments/seg_1", t.lastUrl);
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[]}");
        mb.contacts().listSegments("jane@example.com", com.senddart.ListParams.builder().limit(5).build(), "example.com");
        Check.eq("list segments in domain url",
                "https://api.test/contacts/jane%40example.com/segments?limit=5&domain=example.com", t.lastUrl);
        mb.contacts().getTopics("jane@example.com", null, "example.com");
        Check.eq("get topics in domain url", "https://api.test/contacts/jane%40example.com/topics?domain=example.com", t.lastUrl);
        t.respond(200, "{\"id\":\"con_1\"}");
        mb.contacts().updateTopics("jane@example.com", UpdateContactTopicsRequest.builder().optOut("top_1").domain("example.com").build());
        Check.eq("update topics domain body",
                "{\"topics\":[{\"id\":\"top_1\",\"subscription\":\"opt_out\"}],\"domain\":\"example.com\"}", t.lastBody);

        t.respond(201, "{\"object\":\"contact_import\",\"imported\":2,\"bad_rows\":[{\"row\":3,\"reason\":\"Not a valid email.\"}],"
                + "\"duplicate_rows\":1}");
        SendDartResponse imp = mb.contacts().importCsv(ImportContactsRequest.builder().audienceId("aud_1").csv("email\na@b.com").build());
        Check.eq("import bad row", Integer.valueOf(3), imp.getInt("bad_rows.0.row"));
        Check.eq("import duplicate rows", Integer.valueOf(1), imp.getInt("duplicate_rows"));
        t.respond(201, "{\"object\":\"sheet_import\",\"imported\":2,\"segment_id\":null,\"bad_rows\":[{\"row\":3,\"reason\":\"Not a valid email.\"}],"
                + "\"duplicate_rows\":1}");
        SendDartResponse sheet = mb.audiences().importSheet("aud_1", "https://docs.google.com/x");
        Check.eq("sheet import bad row", Integer.valueOf(3), sheet.getInt("bad_rows.0.row"));
        Check.eq("sheet import duplicate rows", Integer.valueOf(1), sheet.getInt("duplicate_rows"));
        t.respond(201, "{\"object\":\"sheet_import\",\"imported\":2,\"segment_id\":null,\"segment_name\":null,"
                + "\"segment_skipped\":{\"reason\":\"segment_limit_reached\",\"message\":\"Limit reached.\"}}");
        SendDartResponse limited = mb.audiences().importSheet("aud_1", "https://docs.google.com/x");
        Check.eq("sheet import segment_skipped", "segment_limit_reached", limited.getString("segment_skipped.reason"));
        Check.eq("sheet import null segment_id", null, limited.getString("segment_id"));

        t.respond(200, "{\"object\":\"event\",\"id\":\"evt_1\",\"enrolled\":0,\"run_limit_reached\":true}");
        SendDartResponse ev = mb.events().send(SendEventRequest.builder().event("signup").domain("example.com").email("jane@example.com").build());
        Check.eq("event run_limit_reached", Boolean.TRUE, ev.getBoolean("run_limit_reached"));

        t.respond(409, "{\"statusCode\":409,\"name\":\"insufficient_automation_runs\",\"message\":\"Upgrade.\",\"contacts\":500,\"runs_left\":120}");
        try {
            mb.automations().update("aut_1", UpdateAutomationRequest.builder().status("enabled").build());
            Check.isTrue("run shortfall throws", false);
        } catch (SendDartException e) {
            Check.eq("run shortfall name", "insufficient_automation_runs", e.getName());
            Check.eq("run shortfall runs_left", 120L, ((Number) e.get("runs_left")).longValue());
        }
        t.respond(200, "{\"object\":\"automation\",\"id\":\"aut_1\"}");
        mb.automations().update("aut_1", UpdateAutomationRequest.builder().status("enabled").allowPartial(true).build());
        Check.eq("allow_partial body", "{\"status\":\"enabled\",\"allow_partial\":true}", t.lastBody);
    }

    /** A java.net.http.HttpClient that records each request and answers from a queue, no I/O. */
    private static final class FakeClient extends HttpClient {
        final List<HttpRequest> sent = new ArrayList<>();
        private final Deque<Object[]> answers = new ArrayDeque<>();

        /** Answer the next call with this; every call after the queue runs dry gets 200 {}. */
        void answer(int status, String body, String retryAfter) { answers.add(new Object[] {status, body, retryAfter}); }

        @Override
        @SuppressWarnings("unchecked")
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) throws IOException {
            sent.add(request);
            Object[] a = answers.isEmpty() ? new Object[] {200, "{}", null} : answers.poll();
            Map<String, List<String>> headers = a[2] == null
                    ? Collections.emptyMap() : Map.of("Retry-After", List.of((String) a[2]));
            byte[] body = ((String) a[1]).getBytes(StandardCharsets.UTF_8);
            return (HttpResponse<T>) new FakeResponse(request, (Integer) a[0], body, HttpHeaders.of(headers, (k, v) -> true));
        }

        @Override public Optional<CookieHandler> cookieHandler() { return Optional.empty(); }
        @Override public Optional<Duration> connectTimeout() { return Optional.empty(); }
        @Override public Redirect followRedirects() { return Redirect.NEVER; }
        @Override public Optional<ProxySelector> proxy() { return Optional.empty(); }
        @Override public SSLContext sslContext() { return null; }
        @Override public SSLParameters sslParameters() { return null; }
        @Override public Optional<Authenticator> authenticator() { return Optional.empty(); }
        @Override public Version version() { return Version.HTTP_1_1; }
        @Override public Optional<Executor> executor() { return Optional.empty(); }
        @Override public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest r, HttpResponse.BodyHandler<T> h) {
            throw new UnsupportedOperationException();
        }
        @Override public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest r, HttpResponse.BodyHandler<T> h,
                                                                        HttpResponse.PushPromiseHandler<T> p) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeResponse implements HttpResponse<byte[]> {
        private final HttpRequest request;
        private final int status;
        private final byte[] body;
        private final HttpHeaders headers;

        FakeResponse(HttpRequest request, int status, byte[] body, HttpHeaders headers) {
            this.request = request;
            this.status = status;
            this.body = body;
            this.headers = headers;
        }

        @Override public int statusCode() { return status; }
        @Override public HttpRequest request() { return request; }
        @Override public Optional<HttpResponse<byte[]>> previousResponse() { return Optional.empty(); }
        @Override public HttpHeaders headers() { return headers; }
        @Override public byte[] body() { return body; }
        @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
        @Override public URI uri() { return request.uri(); }
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    }

    public static void main(String[] args) throws Exception {
        run();
        Check.finish();
    }
}
