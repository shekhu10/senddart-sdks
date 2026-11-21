package com.senddart;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * Status and headers of one HTTP response, success or error. Returned by
 * {@link SendDart#lastResponse()}; the same headers are on every
 * {@link SendDartResponse#headers()} and {@link SendDartException#getHeaders()}.
 *
 * <p>Header names are matched case-insensitively. A header sent more than
 * once is joined with {@code ", "}.
 */
public final class ResponseMeta {
    private final int statusCode;
    private final Map<String, String> headers;

    public ResponseMeta(int statusCode, Map<String, String> headers) {
        this.statusCode = statusCode;
        this.headers = normalize(headers);
    }

    /** HTTP status of the response. */
    public int statusCode() { return statusCode; }

    /** Every response header, read-only and case-insensitive; never {@code null}. */
    public Map<String, String> headers() { return headers; }

    /** One header's value, matched case-insensitively, or {@code null}. */
    public String header(String name) { return name == null ? null : headers.get(name); }

    /** The {@code RateLimit-*} / {@code Retry-After} headers, typed. */
    public RateLimit rateLimit() { return RateLimit.from(headers); }

    /** Copy into a read-only, case-insensitive map ({@code null} becomes empty). */
    static Map<String, String> normalize(Map<String, String> headers) {
        TreeMap<String, String> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) m.put(e.getKey(), e.getValue());
            }
        }
        return Collections.unmodifiableMap(m);
    }

    @Override
    public String toString() {
        return "ResponseMeta{statusCode=" + statusCode + ", headers=" + headers + "}";
    }
}
