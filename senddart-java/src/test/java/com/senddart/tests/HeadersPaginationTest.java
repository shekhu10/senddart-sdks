package com.senddart.tests;

import com.senddart.ListParams;
import com.senddart.Pages;
import com.senddart.RateLimit;
import com.senddart.ResponseMeta;
import com.senddart.SendDart;
import com.senddart.SendDartException;
import com.senddart.SendDartResponse;
import com.senddart.http.DefaultHttpTransport;
import com.senddart.http.HttpResult;
import com.senddart.http.HttpTransport;
import com.senddart.requests.ListEmailsParams;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Response-header exposure (per result, on errors, lastResponse) and the Pages auto-paginator. */
public final class HeadersPaginationTest {
    public static void run() throws Exception {
        Check.suite("HeadersPaginationTest");
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test_key", "https://api.test", t);

        Check.isNull("lastResponse null before any request", mb.lastResponse());

        // --- success: headers on the result + typed RateLimit + lastResponse ---
        Map<String, String> h = new LinkedHashMap<>();
        h.put("ratelimit-limit", "30");
        h.put("RateLimit-Remaining", "29");
        h.put("RateLimit-Reset", "41");
        h.put("X-Request-Id", "req_1");
        t.respond(200, "{\"id\":\"em_1\"}", h);
        SendDartResponse res = mb.emails().get("em_1");
        Check.eq("result header (case-insensitive)", "req_1", res.header("x-request-id"));
        Check.eq("result headers map case-insensitive", "30", res.headers().get("RATELIMIT-LIMIT"));
        RateLimit rl = res.rateLimit();
        Check.eq("rateLimit limit", Integer.valueOf(30), rl.limit());
        Check.eq("rateLimit remaining", Integer.valueOf(29), rl.remaining());
        Check.eq("rateLimit reset", Integer.valueOf(41), rl.reset());
        Check.isNull("rateLimit no retryAfter on 200", rl.retryAfter());
        ResponseMeta last = mb.lastResponse();
        Check.eq("lastResponse status", 200, last.statusCode());
        Check.eq("lastResponse header", "req_1", last.header("X-REQUEST-ID"));
        Check.eq("lastResponse rateLimit", Integer.valueOf(29), last.rateLimit().remaining());
        Check.isTrue("result headers are read-only", throwsUnsupported(() -> res.headers().put("a", "b")));

        // --- no headers: empty maps and all-null RateLimit, never null ---
        t.respond(200, "{}");
        SendDartResponse bare = mb.emails().get("em_2");
        Check.isTrue("bare result headers empty", bare.headers().isEmpty());
        Check.isNull("bare rateLimit limit", bare.rateLimit().limit());
        Check.isTrue("legacy constructor has empty headers", new SendDartResponse(200, "{}").headers().isEmpty());

        // --- 429: headers + Retry-After on the exception, and on lastResponse ---
        Map<String, String> h429 = new LinkedHashMap<>();
        h429.put("Retry-After", "12");
        h429.put("RateLimit-Limit", "30");
        h429.put("RateLimit-Remaining", "0");
        h429.put("RateLimit-Reset", "12");
        t.respond(429, "{\"statusCode\":429,\"name\":\"rate_limit_exceeded\",\"message\":\"Too many requests.\"}", h429);
        try {
            mb.emails().send(com.senddart.requests.SendEmailRequest.builder()
                    .from("a@x.com").to("delivered@test.senddart.com").subject("s").html("<p>h</p>").build());
            Check.isTrue("429 throws", false);
        } catch (SendDartException e) {
            Check.eq("429 name", "rate_limit_exceeded", e.getName());
            Check.eq("429 Retry-After header", "12", e.getHeaders().get("retry-after"));
            Check.eq("429 rateLimit retryAfter", "12", e.getRateLimit().retryAfter());
            Check.eq("429 rateLimit retryAfterSeconds", Long.valueOf(12), e.getRateLimit().retryAfterSeconds());
            Check.eq("429 rateLimit remaining", Integer.valueOf(0), e.getRateLimit().remaining());
            Check.eq("429 rateLimit reset", Integer.valueOf(12), e.getRateLimit().reset());
        }
        Check.eq("lastResponse records the error status", 429, mb.lastResponse().statusCode());
        Check.eq("lastResponse records the error headers", "12", mb.lastResponse().header("Retry-After"));

        // An HTTP-date Retry-After stays raw; malformed numbers read as null.
        Map<String, String> odd = new LinkedHashMap<>();
        odd.put("Retry-After", "Wed, 21 Oct 2026 07:28:00 GMT");
        odd.put("RateLimit-Limit", "lots");
        RateLimit oddRl = RateLimit.from(odd);
        Check.eq("http-date retryAfter raw", "Wed, 21 Oct 2026 07:28:00 GMT", oddRl.retryAfter());
        Check.isNull("http-date retryAfterSeconds null", oddRl.retryAfterSeconds());
        Check.isNull("malformed RateLimit-Limit null", oddRl.limit());
        Check.isNull("RateLimit.from(null) is empty", RateLimit.from(null).remaining());

        // --- headers reach lastResponse for byte[]/String-returning calls too ---
        Map<String, String> csvHeaders = new LinkedHashMap<>();
        csvHeaders.put("Content-Type", "text/csv");
        t.respond(200, "Type,Host\r\n", csvHeaders);
        mb.domains().recordsCsv("dom_1");
        Check.eq("lastResponse after recordsCsv", "text/csv", mb.lastResponse().header("content-type"));

        // --- network errors: no response, so empty headers on the exception ---
        HttpTransport broken = (method, url, headers, body) -> { throw new java.io.IOException("refused"); };
        SendDart offline = new SendDart("mb_test_key", "https://api.test", broken);
        try {
            offline.emails().get("em_1");
        } catch (SendDartException e) {
            Check.eq("network error name", "network_error", e.getName());
            Check.isTrue("network error headers empty", e.getHeaders().isEmpty());
        }
        Check.isNull("no lastResponse after only a network error", offline.lastResponse());

        // --- existing 4-arg exception constructor still works, with empty headers ---
        Check.isTrue("legacy exception constructor headers empty",
                new SendDartException(400, "x", "m", null).getHeaders().isEmpty());

        // --- the real DefaultHttpTransport carries the server's headers through ---
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] out = "{\"id\":\"em_real\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("RateLimit-Limit", "30");
            exchange.getResponseHeaders().set("RateLimit-Remaining", "7");
            exchange.getResponseHeaders().set("RateLimit-Reset", "9");
            exchange.sendResponseHeaders(200, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            HttpResult raw = new DefaultHttpTransport(Duration.ofSeconds(2), 0)
                    .execute("GET", base + "/emails/em_real", Collections.emptyMap(), null);
            Check.eq("transport result header", "7", raw.headers().get("ratelimit-remaining"));
            SendDart real = new SendDart("mb_test_key", base, Duration.ofSeconds(2), 0);
            SendDartResponse r = real.emails().get("em_real");
            Check.eq("real transport rateLimit.remaining", Integer.valueOf(7), r.rateLimit().remaining());
            Check.eq("real transport lastResponse reset", Integer.valueOf(9), real.lastResponse().rateLimit().reset());
        } finally {
            server.stop(0);
        }

        // --- Pages: walks every page with after=<last id> until has_more=false ---
        StubTransport p = new StubTransport();
        SendDart pg = new SendDart("mb_test_key", "https://api.test", p);
        p.queue("{\"object\":\"list\",\"has_more\":true,\"data\":[{\"id\":\"c_1\"},{\"id\":\"c_2\"}]}",
                "{\"object\":\"list\",\"has_more\":true,\"data\":[{\"id\":\"c_3\"}]}",
                "{\"object\":\"list\",\"has_more\":false,\"data\":[{\"id\":\"c_4\"}]}");
        Iterable<Map<String, Object>> all = Pages.iterate(after ->
                pg.campaigns().list(ListParams.builder().limit(2).after(after).build()));
        Check.eq("Pages is lazy (no request before iterating)", 0, p.urls.size());
        List<Object> ids = new ArrayList<>();
        for (Map<String, Object> c : all) ids.add(c.get("id"));
        Check.eq("Pages yields every item in order", "[c_1, c_2, c_3, c_4]", ids.toString());
        Check.eq("Pages page requests", "[https://api.test/campaigns?limit=2, "
                        + "https://api.test/campaigns?limit=2&after=c_2, "
                        + "https://api.test/campaigns?limit=2&after=c_3]",
                p.urls.toString());

        // Works with filtered param types; an empty first page ends at once.
        p.urls.clear();
        p.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[]}");
        Iterator<Map<String, Object>> none = Pages.iterate(after -> pg.emails().list(ListEmailsParams.builder()
                .engagement(ListEmailsParams.ENGAGEMENT_BOUNCED).limit(100).after(after).build())).iterator();
        Check.isTrue("Pages empty list has no items", !none.hasNext());
        Check.eq("Pages empty list makes one request",
                "[https://api.test/emails?limit=100&engagement=bounced]", p.urls.toString());
        Check.isTrue("Pages next() past the end throws", throwsNoSuchElement(none::next));

        // has_more=true but an empty page must not loop forever — and must not
        // pass for the end of the list either: it is a pagination_error.
        p.urls.clear();
        p.respond(200, "{\"object\":\"list\",\"has_more\":true,\"data\":[]}");
        Iterator<Map<String, Object>> stuck = Pages.iterate(after -> pg.campaigns().list()).iterator();
        try {
            stuck.hasNext();
            Check.isTrue("Pages empty has_more page throws", false);
        } catch (SendDartException e) {
            Check.eq("Pages empty has_more page: pagination_error", "pagination_error", e.getName());
            Check.eq("Pages empty has_more page: status 0", 0, e.getStatusCode());
        }
        Check.eq("Pages empty has_more page: one request", 1, p.urls.size());
        Check.isTrue("Pages after the pagination_error: ended", !stuck.hasNext());

        // A last row with a blank id: its page is still handed out, then the walk fails.
        p.urls.clear();
        p.respond(200, "{\"object\":\"list\",\"has_more\":true,\"data\":[{\"id\":\"c_1\"},{\"id\":\"\"}]}");
        List<Object> got = new ArrayList<>();
        try {
            for (Map<String, Object> c : Pages.iterate(after -> pg.campaigns().list())) got.add(c.get("id"));
            Check.isTrue("Pages blank cursor throws", false);
        } catch (SendDartException e) {
            Check.eq("Pages blank cursor: pagination_error", "pagination_error", e.getName());
        }
        Check.eq("Pages blank cursor: the page's rows came first", "[c_1, ]", got.toString());
        Check.eq("Pages blank cursor: one request", 1, p.urls.size());

        // Poll rows have no id: they are keyed, and paged, by email_id.
        p.urls.clear();
        p.queue("{\"object\":\"list\",\"has_more\":true,\"data\":[{\"object\":\"poll\",\"email_id\":\"em_1\"},{\"object\":\"poll\",\"email_id\":\"em_2\"}]}",
                "{\"object\":\"list\",\"has_more\":false,\"data\":[{\"object\":\"poll\",\"email_id\":\"em_3\"}]}");
        List<Object> polls = new ArrayList<>();
        for (Map<String, Object> row : Pages.iterate(after ->
                pg.polls().list(ListParams.builder().limit(2).after(after).build()))) polls.add(row.get("email_id"));
        Check.eq("Pages walks polls by email_id", "[em_1, em_2, em_3]", polls.toString());
        Check.eq("Pages polls cursor", "[https://api.test/polls?limit=2, https://api.test/polls?limit=2&after=em_2]",
                p.urls.toString());

        // The same cursor twice in a row still stops instead of looping.
        p.urls.clear();
        p.respond(200, "{\"object\":\"list\",\"has_more\":true,\"data\":[{\"id\":\"c_9\"}]}");
        int n = 0;
        for (Map<String, Object> ignored : Pages.iterate(after -> pg.campaigns().list())) n++;
        Check.eq("Pages same cursor again: stops", 2, n);
        Check.eq("Pages same cursor again: two requests", 2, p.urls.size());

        // An API error surfaces from the iterator as SendDartException.
        p.respond(401, "{\"statusCode\":401,\"name\":\"missing_api_key\",\"message\":\"no\"}");
        try {
            Pages.iterate(after -> pg.campaigns().list()).iterator().hasNext();
            Check.isTrue("Pages error throws", false);
        } catch (SendDartException e) {
            Check.eq("Pages error name", "missing_api_key", e.getName());
        }
    }

    private static boolean throwsUnsupported(Runnable r) {
        try {
            r.run();
            return false;
        } catch (UnsupportedOperationException e) {
            return true;
        }
    }

    private static boolean throwsNoSuchElement(Runnable r) {
        try {
            r.run();
            return false;
        } catch (java.util.NoSuchElementException e) {
            return true;
        }
    }

    public static void main(String[] args) throws Exception {
        run();
        Check.finish();
    }
}
