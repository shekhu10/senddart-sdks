package com.senddart;

import java.util.Map;

/**
 * Typed view of the rate-limit headers on one API response:
 * {@code RateLimit-Limit}, {@code RateLimit-Remaining}, {@code RateLimit-Reset}
 * and {@code Retry-After}. Every getter returns {@code null} when the header
 * was absent or not a number — most routes send none of them; the
 * {@code /emails} send routes and every 429 do.
 *
 * <pre>{@code
 * RateLimit rl = senddart.emails().send(req).rateLimit();
 * if (rl.remaining() != null && rl.remaining() == 0) {
 *     // the next send in this window will be a 429; wait rl.reset() seconds
 * }
 * }</pre>
 */
public final class RateLimit {
    private final Integer limit;
    private final Integer remaining;
    private final Integer reset;
    private final String retryAfter;

    private RateLimit(Integer limit, Integer remaining, Integer reset, String retryAfter) {
        this.limit = limit;
        this.remaining = remaining;
        this.reset = reset;
        this.retryAfter = retryAfter;
    }

    /** Read the four headers from a (case-insensitive) header map; {@code null} reads as empty. */
    public static RateLimit from(Map<String, String> headers) {
        Map<String, String> h = ResponseMeta.normalize(headers);
        String ra = h.get("Retry-After");
        return new RateLimit(intOrNull(h.get("RateLimit-Limit")),
                intOrNull(h.get("RateLimit-Remaining")),
                intOrNull(h.get("RateLimit-Reset")),
                ra == null || ra.trim().isEmpty() ? null : ra.trim());
    }

    /** {@code RateLimit-Limit}: requests allowed in the current window. */
    public Integer limit() { return limit; }

    /** {@code RateLimit-Remaining}: requests left in the current window. */
    public Integer remaining() { return remaining; }

    /** {@code RateLimit-Reset}: seconds until the window resets. */
    public Integer reset() { return reset; }

    /**
     * The raw {@code Retry-After} value — delta-seconds or an HTTP-date. The
     * default transport already waits it out (capped at 30s) before retrying a
     * 429/503, so you only see it once those retries are spent.
     */
    public String retryAfter() { return retryAfter; }

    /** {@code Retry-After} as whole seconds when it is delta-seconds, else {@code null} (absent or an HTTP-date). */
    public Long retryAfterSeconds() {
        if (retryAfter == null || !retryAfter.matches("\\d+")) return null;
        try {
            return Long.parseLong(retryAfter);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer intOrNull(String v) {
        if (v == null) return null;
        try {
            return Integer.valueOf(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public String toString() {
        return "RateLimit{limit=" + limit + ", remaining=" + remaining + ", reset=" + reset
                + ", retryAfter=" + retryAfter + "}";
    }
}
