package com.senddart.tests;

import com.senddart.SendDart;
import com.senddart.SendDartException;
import com.senddart.http.DefaultHttpTransport;
import com.senddart.http.HttpResult;
import com.senddart.json.Json;
import com.senddart.SendDartResponse;
import com.senddart.requests.ForwardEmailRequest;
import com.senddart.requests.ForwardInboxThreadEmailRequest;
import com.senddart.requests.ReplyEmailRequest;
import com.senddart.requests.ReplyInboxThreadEmailRequest;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class RecoveryTest {
    public static void run() throws Exception {
        Check.suite("Recovery");
        Path root = Path.of("").toAbsolutePath();
        while (!Files.exists(root.resolve("scripts/http-recovery-corpus.json"))) root = root.getParent();
        List<?> cases = (List<?>) Json.parse(Files.readString(root.resolve("scripts/http-recovery-corpus.json")));
        for (Object item : cases) {
            Map<?, ?> c = (Map<?, ?>) item;
            int status = ((Number) c.get("status")).intValue();
            int attempts = ((Number) c.get("attempts")).intValue();
            String key = (String) c.get("key");
            List<String> keys = Collections.synchronizedList(new ArrayList<>());
            List<String> bodies = Collections.synchronizedList(new ArrayList<>());
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                keys.add(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
                bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] response = (keys.size() == 1 ? Json.write(c.get("body")) : "{\"id\":\"em_retry\"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Retry-After", "0");
                exchange.sendResponseHeaders(keys.size() == 1 ? status : 200, response.length);
                exchange.getResponseBody().write(response);
                exchange.close();
            });
            server.start();
            try {
                String payload = "{\"text\":\"a  b\\n\\n c\"}";
                HttpResult result = new DefaultHttpTransport(Duration.ofSeconds(2), 1).execute(
                    (String) c.get("method"), "http://127.0.0.1:" + server.getAddress().getPort() + c.get("path"),
                    key == null ? Collections.emptyMap() : Map.of("Idempotency-Key", key), payload);
                Check.eq(c.get("name") + " attempts", attempts, keys.size());
                Check.eq(c.get("name") + " status", attempts == 1 ? status : 200, result.statusCode());
                Check.isTrue(c.get("name") + " same payload", bodies.stream().allMatch(payload::equals));
                if (key != null) Check.isTrue(c.get("name") + " same key", keys.stream().allMatch(key::equals));
            } finally { server.stop(0); }
        }

        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test", "https://api.test", t);
        t.respond(200, "{\"id\":\"em_one\"}");
        mb.emails().receiving().reply("rcv_one", ReplyEmailRequest.builder().text("a  b\n\n c").build(), "reply-1");
        Check.eq("reply key", "reply-1", t.lastHeaders.get("Idempotency-Key"));
        Check.eq("reply whitespace", "a  b\n\n c", ((Map<?, ?>) Json.parse(t.lastBody)).get("text"));
        mb.emails().receiving().forward("rcv_one", ForwardEmailRequest.builder().build(), "forward-1");
        Check.eq("forward key", "forward-1", t.lastHeaders.get("Idempotency-Key"));
        t.respond(200, "{\"custom_host\":null,\"status\":\"shared\",\"checked_at\":\"2026-09-10T00:00:00Z\"}");
        Check.eq("tracking health", "shared", mb.domains().trackingHealth("domain one").getString("status"));
        Check.eq("tracking health path", "https://api.test/domains/domain%20one/tracking-health", t.lastUrl);
        t.respond(422, "{\"statusCode\":503,\"name\":\"validation_error\",\"id\":\"em_one\",\"reserved\":[{\"id\":\"em_one\"}],\"unsent_count\":0}");
        try { mb.emails().get("em_one"); Check.isTrue("expected API error", false); }
        catch (SendDartException e) {
            Check.eq("actual HTTP status", 422, e.getStatusCode());
            Check.eq("original ID", "em_one", e.getId());
            Check.eq("reserved ID", "em_one", e.getReserved().get(0).get("id"));
            Check.eq("never attempted count", 0, e.getUnsentCount());
        }
        inboxSendsRetryOnlyWithAKey();
        inboxSendPathsMatchLikeEmails();
    }

    /** A trailing slash or query string changes inbox-send retries exactly as it does for /emails. */
    private static void inboxSendPathsMatchLikeEmails() throws Exception {
        Check.eq("keyed /emails retried", 2, keyedAttempts("/emails"));
        for (String suffix : new String[] {"", "/", "?trace=1"}) {
            int expected = keyedAttempts("/emails" + suffix);
            for (String path : new String[] {"/inboxes/inb_1/threads/thr_1/emails/msg_1/reply",
                    "/inboxes/inb_1/threads/thr_1/emails/msg_1/forward", "/inboxes/inb_1/drafts/idr_1/send",
                    "/inboxes/inb%2F1/drafts/idr%201/send"}) {
                Check.eq(path + suffix + " retried like /emails" + suffix, expected, keyedAttempts(path + suffix));
            }
        }
    }

    private static int keyedAttempts(String path) throws Exception {
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            seen.add(exchange.getRequestURI().getRawPath());
            exchange.getRequestBody().readAllBytes();
            byte[] response = (seen.size() == 1 ? "proxy unavailable" : "{\"id\":\"em_retry\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Retry-After", "0");
            exchange.sendResponseHeaders(seen.size() == 1 ? 503 : 200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            new DefaultHttpTransport(Duration.ofSeconds(2), 2).execute("POST",
                "http://127.0.0.1:" + server.getAddress().getPort() + path, Map.of("Idempotency-Key", "operation-1"), "{}");
            return seen.size();
        } finally { server.stop(0); }
    }

    /** One inbox send through the public API; {@code key} null means unkeyed. */
    private interface InboxSend { SendDartResponse send(SendDart mb, String key); }

    /**
     * Inbox reply, forward and draft send honour Idempotency-Key (one send per key
     * for 24h), so a generic 503 on them is retried exactly like POST /emails: only
     * when a non-blank key was sent.
     */
    private static void inboxSendsRetryOnlyWithAKey() throws Exception {
        Map<String, Object[]> sends = new java.util.LinkedHashMap<>();
        sends.put("reply", new Object[] {"/inboxes/inb_1/threads/thr_1/emails/msg_1/reply", (InboxSend) (mb, key) -> mb.inboxes().threads()
                .reply("inb_1", "thr_1", "msg_1", ReplyInboxThreadEmailRequest.builder().text("a  b\n\n c").build(), key)});
        sends.put("forward", new Object[] {"/inboxes/inb_1/threads/thr_1/emails/msg_1/forward", (InboxSend) (mb, key) -> mb.inboxes().threads()
                .forward("inb_1", "thr_1", "msg_1", ForwardInboxThreadEmailRequest.builder().to("c@x.com").build(), key)});
        sends.put("draft send", new Object[] {"/inboxes/inb_1/drafts/drf_1/send", (InboxSend) (mb, key) -> mb.inboxes().drafts()
                .send("inb_1", "drf_1", key)});
        for (Map.Entry<String, Object[]> entry : sends.entrySet()) {
            String name = entry.getKey();
            String path = (String) entry.getValue()[0];
            InboxSend send = (InboxSend) entry.getValue()[1];
            List<String[]> seen = outageThenSent(send, name + "-1");
            Check.eq("keyed inbox " + name + " retried once", 2, seen.size() - 1);
            Check.eq("keyed inbox " + name + " succeeds after a 503", "em_1", seen.get(seen.size() - 1)[0]);
            for (String[] request : seen.subList(0, seen.size() - 1)) {
                Check.eq("keyed inbox " + name + " request", "POST " + path, request[0]);
                Check.eq("keyed inbox " + name + " key", name + "-1", request[1]);
                Check.eq("keyed inbox " + name + " same payload", seen.get(0)[2], request[2]);
            }
            for (String key : new String[] {null, "   "}) {
                List<String[]> unkeyed = outageThenSent(send, key);
                Check.eq("unkeyed inbox " + name + " not retried (key=" + key + ")", 1, unkeyed.size() - 1);
                Check.eq("unkeyed inbox " + name + " raises the 503", "503", unkeyed.get(unkeyed.size() - 1)[0]);
            }
        }
    }

    /**
     * Serve a proxy 503 (Retry-After: 0), then the send result, to one call made
     * through the real transport. Returns each request as {method + path, key,
     * body}, then a final row holding the result id or the error status.
     */
    private static List<String[]> outageThenSent(InboxSend send, String key) throws Exception {
        List<String[]> seen = Collections.synchronizedList(new ArrayList<>());
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            seen.add(new String[] {exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawPath(),
                exchange.getRequestHeaders().getFirst("Idempotency-Key"),
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)});
            boolean first = seen.size() == 1;
            byte[] response = (first ? "proxy unavailable" : "{\"object\":\"email\",\"id\":\"em_1\",\"inbox_id\":\"inb_1\",\"thread_id\":\"thr_1\"}")
                .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Retry-After", "0");
            exchange.sendResponseHeaders(first ? 503 : 200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            SendDart mb = new SendDart("mb_test", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2), 2);
            String outcome;
            try {
                outcome = send.send(mb, key).getString("id");
            } catch (SendDartException e) {
                outcome = String.valueOf(e.getStatusCode());
            }
            List<String[]> out = new ArrayList<>(seen);
            out.add(new String[] {outcome});
            return out;
        } finally { server.stop(0); }
    }
}
