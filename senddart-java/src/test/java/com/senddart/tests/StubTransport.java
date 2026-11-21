package com.senddart.tests;

import com.senddart.http.HttpResult;
import com.senddart.http.HttpTransport;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

/**
 * Injectable {@link HttpTransport} stub: records the last request
 * (method / URL / headers / body) and returns a canned response.
 */
public final class StubTransport implements HttpTransport {
    public String lastMethod;
    public String lastUrl;
    public Map<String, String> lastHeaders;
    public String lastBody;

    private int status = 200;
    private byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
    private Map<String, String> headers;
    /** Bodies served once each, in order, before falling back to the canned response. */
    private final Deque<String> queued = new ArrayDeque<>();
    /** Every URL requested, oldest first. */
    public final java.util.List<String> urls = new java.util.ArrayList<>();

    /** Set the canned response for the next call(s). */
    public void respond(int status, String body) {
        this.headers = null;
        this.status = status;
        this.body = body.getBytes(StandardCharsets.UTF_8);
    }

    /** Set the canned response, with response headers, for the next call(s). */
    public void respond(int status, String body, Map<String, String> headers) {
        respond(status, body);
        this.headers = headers;
    }

    /** Serve these 200 bodies one per call, in order (then the canned response). */
    public void queue(String... bodies) {
        for (String b : bodies) queued.add(b);
    }

    public void respondBytes(int status, byte[] body) {
        this.status = status;
        this.body = body;
    }

    @Override
    public HttpResult execute(String method, String url, Map<String, String> headers, String requestBody) {
        this.lastMethod = method;
        this.lastUrl = url;
        this.lastHeaders = headers;
        this.lastBody = requestBody;
        this.urls.add(url);
        if (!queued.isEmpty()) {
            return new HttpResult(200, queued.poll().getBytes(StandardCharsets.UTF_8), this.headers);
        }
        return new HttpResult(status, body, this.headers);
    }
}
