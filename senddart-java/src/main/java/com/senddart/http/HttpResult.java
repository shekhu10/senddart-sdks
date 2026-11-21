package com.senddart.http;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/** Raw outcome of a transport call: status code + body bytes + response headers. */
public final class HttpResult {
    private final int statusCode;
    private final byte[] body;
    private final Map<String, String> headers;

    public HttpResult(int statusCode, byte[] body) {
        this(statusCode, body, null);
    }

    public HttpResult(int statusCode, String body) {
        this(statusCode, body == null ? null : body.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @param headers response headers (one value per name; join repeats with
     *                {@code ", "}), or {@code null} for none
     */
    public HttpResult(int statusCode, byte[] body, Map<String, String> headers) {
        this.statusCode = statusCode;
        this.body = body == null ? new byte[0] : body;
        TreeMap<String, String> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) m.put(e.getKey(), e.getValue());
            }
        }
        this.headers = Collections.unmodifiableMap(m);
    }

    public int statusCode() { return statusCode; }

    public byte[] body() { return body; }

    public String bodyText() { return new String(body, StandardCharsets.UTF_8); }

    /** Response headers, read-only and case-insensitive; empty (never {@code null}) when the transport supplied none. */
    public Map<String, String> headers() { return headers; }
}
