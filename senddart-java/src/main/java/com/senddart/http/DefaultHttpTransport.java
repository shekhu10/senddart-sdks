package com.senddart.http;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Default {@link HttpTransport} backed by {@code java.net.http.HttpClient} (Java 11+).
 *
 * <p>Every request carries a configurable timeout (default 30s, applied as both the
 * client connect timeout and the per-request timeout; a non-positive/null value means
 * "no timeout"). The routes that legitimately run longer are given
 * {@code max(timeout, floor)} — see {@link #timeoutFor} — so a short timeout never
 * abandons a batch send or an import the server is still working on.
 *
 * <p>The single {@link #execute} chokepoint also performs bounded automatic
 * retries — up to {@code maxRetries} extra attempts (default 2, so 3 total) — but ONLY
 * on eligible HTTP {@code 429} and {@code 503} responses. Partial work stops retries;
 * writes need a pre-processing rejection or a supported operation key. A {@code 429}
 * is retried only for a throttle that waiting clears ({@code rate_limit_exceeded}, or
 * {@code reputation_limit_exceeded} whose {@code reputation.retryable} is true), never
 * for a quota. Network errors, timeouts and other 5xx statuses
 * are never retried. Between retries it honors a {@code Retry-After} header (delta-seconds
 * or HTTP-date), falling back to exponential backoff {@code min(30s, 0.5s * 2^attempt)}.
 * A {@code Retry-After} longer than 30s is not waited out: the response is returned at
 * once, header included, so the error carries the real wait.
 */
public final class DefaultHttpTransport implements HttpTransport {
    /** Default connect + per-request timeout. A non-positive/null value disables timeouts. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);
    /** Default number of automatic retries (total attempts = maxRetries + 1). */
    public static final int DEFAULT_MAX_RETRIES = 2;
    /** Upper bound on any single wait between retries. */
    private static final long MAX_BACKOFF_MS = 30_000L;
    /**
     * Writes the server deduplicates by {@code Idempotency-Key} (one answer per key for
     * 24h): POST /emails, /emails/batch, received-email reply/forward, /campaigns,
     * campaign test, follow-up create, send and continue, /events/send, inbox
     * reply/forward and inbox draft send. A generic 503 on a write is retried only for
     * these, and only when a non-blank key was sent. POST /events (an event definition)
     * is not one of them. Matched against the whole raw path.
     */
    private static final java.util.regex.Pattern KEYED_SEND_PATH = java.util.regex.Pattern.compile(
            ".*/(?:emails(?:/batch|/receiving/[^/]+/(?:reply|forward))?"
            + "|campaigns(?:/[^/]+/(?:test|followups|send|continue))?|events/send"
            + "|inboxes/[^/]+/(?:drafts/[^/]+/send|threads/[^/]+/emails/[^/]+/(?:reply|forward)))");
    /**
     * Routes whose server-side budget is longer than the 30s default, with the least
     * time a request to each is given. POST only; matched against the raw path.
     */
    private static final Map<java.util.regex.Pattern, Duration> TIMEOUT_FLOORS = Map.of(
            java.util.regex.Pattern.compile(".*/emails/batch"), Duration.ofSeconds(120),
            // POST /contacts/batch and POST /audiences/:id/contacts/batch
            java.util.regex.Pattern.compile(".*/contacts/batch"), Duration.ofSeconds(120),
            java.util.regex.Pattern.compile(".*/audiences/[^/]+/contacts/import(?:/preview)?"), Duration.ofSeconds(300),
            java.util.regex.Pattern.compile(".*/audiences/[^/]+/contacts/import-sheet"), Duration.ofSeconds(120),
            java.util.regex.Pattern.compile(".*/automations/[^/]+/ai"), Duration.ofSeconds(120),
            java.util.regex.Pattern.compile(".*/segments/[^/]+/move"), Duration.ofSeconds(300));

    private final HttpClient client;
    private final Duration requestTimeout;
    private final int maxRetries;

    /** Default transport: 30s timeout, up to 2 retries on 429/503. */
    public DefaultHttpTransport() {
        this(DEFAULT_TIMEOUT, DEFAULT_MAX_RETRIES);
    }

    /**
     * @param timeout    connect + per-request timeout; {@code null} or non-positive disables it
     * @param maxRetries extra attempts on 429/503 (0 disables retries)
     */
    public DefaultHttpTransport(Duration timeout, int maxRetries) {
        this(buildClient(timeout), timeout, maxRetries);
    }

    /** Kept for back-compat / tests that inject a client; defaults to {@value #DEFAULT_MAX_RETRIES} retries. */
    public DefaultHttpTransport(HttpClient client, Duration requestTimeout) {
        this(client, requestTimeout, DEFAULT_MAX_RETRIES);
    }

    public DefaultHttpTransport(HttpClient client, Duration requestTimeout, int maxRetries) {
        this.client = client;
        this.requestTimeout = requestTimeout;
        this.maxRetries = Math.max(0, maxRetries);
    }

    private static HttpClient buildClient(Duration timeout) {
        HttpClient.Builder b = HttpClient.newBuilder();
        if (isPositive(timeout)) b.connectTimeout(timeout);
        return b.build();
    }

    private static boolean isPositive(Duration d) {
        return d != null && !d.isZero() && !d.isNegative();
    }

    @Override
    public HttpResult execute(String method, String url, Map<String, String> headers, String body) throws Exception {
        for (int attempt = 0; ; attempt++) {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .method(method, body == null
                            ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(body));
            Duration timeout = timeoutFor(method, url, requestTimeout);
            if (isPositive(timeout)) {
                builder.timeout(timeout);
            }
            for (Map.Entry<String, String> e : headers.entrySet()) {
                builder.header(e.getKey(), e.getValue());
            }

            HttpResponse<byte[]> res = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            int status = res.statusCode();

            if (!isRetryable(status) || attempt >= maxRetries || !retryAllowed(method, url, headers, status, res.body())) {
                return new HttpResult(status, res.body(), flatten(res.headers().map()));
            }

            String retryAfter = res.headers().firstValue("Retry-After").orElse(null);
            Long asked = retryAfterMs(retryAfter);
            if (asked != null && asked > MAX_BACKOFF_MS) {
                // The server asked for a longer wait than this client sits through:
                // hand the response back, Retry-After included, rather than retry early.
                return new HttpResult(status, res.body(), flatten(res.headers().map()));
            }
            long wait = waitMs(retryAfter, attempt);
            if (wait > 0) {
                Thread.sleep(wait);
            }
        }
    }

    /** One value per header name; a repeated header is joined with {@code ", "}. */
    private static Map<String, String> flatten(Map<String, java.util.List<String>> raw) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, java.util.List<String>> e : raw.entrySet()) {
            if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                out.put(e.getKey(), String.join(", ", e.getValue()));
            }
        }
        return out;
    }

    private static boolean retryAllowed(String method, String url, Map<String, String> headers, int status, byte[] raw) {
        Map<?, ?> body = java.util.Collections.emptyMap();
        try {
            Object parsed = com.senddart.json.Json.parse(new String(raw, java.nio.charset.StandardCharsets.UTF_8));
            if (parsed instanceof Map) body = (Map<?, ?>) parsed;
        } catch (RuntimeException ignored) { }
        Object count = body.get("sent_count");
        if ((body.get("id") instanceof String && !((String) body.get("id")).isEmpty())
                || (count instanceof Number && ((Number) count).doubleValue() > 0)
                || (body.get("sent") instanceof java.util.List && !((java.util.List<?>) body.get("sent")).isEmpty())
                || (body.get("reserved") instanceof java.util.List && !((java.util.List<?>) body.get("reserved")).isEmpty())
                || "batch_incomplete".equals(body.get("name"))) return false;
        if (status == 429) {
            // Only a throttle that waiting clears. The quota 429s (daily_quota_exceeded,
            // monthly_quota_exceeded, contact_limit_reached, automation_quota_exceeded,
            // ai_credits_exceeded, max_active_keys) and any 429 this version cannot name
            // are returned at once.
            if ("rate_limit_exceeded".equals(body.get("name"))) return true;
            Object reputation = body.get("reputation");
            return "reputation_limit_exceeded".equals(body.get("name")) && reputation instanceof Map
                    && Boolean.TRUE.equals(((Map<?, ?>) reputation).get("retryable"));
        }
        if ("GET".equals(method) || "HEAD".equals(method)) return true;
        if (java.util.Arrays.asList("service_unavailable", "sending_service_unavailable", "sending_configuration_unavailable",
                "contacts_busy", "contacts_timeout").contains(body.get("name"))) return true;
        String key = headers.entrySet().stream().filter(e -> "Idempotency-Key".equalsIgnoreCase(e.getKey()))
                .map(Map.Entry::getValue).findFirst().orElse("");
        return "POST".equals(method) && !key.trim().isEmpty() && KEYED_SEND_PATH.matcher(URI.create(url).getRawPath()).matches();
    }

    /**
     * The timeout one request really uses: {@code configured}, raised to the route's floor
     * on a long-running route. The floors (POST only): 120s for {@code /emails/batch},
     * {@code /contacts/batch}, {@code /audiences/:id/contacts/batch},
     * {@code /audiences/:id/contacts/import-sheet} and {@code /automations/:id/ai}; 300s for
     * {@code /audiences/:id/contacts/import}, {@code .../import/preview} and
     * {@code /segments/:id/move}. A disabled timeout ({@code null} or non-positive) stays
     * disabled, and a configured value above the floor is kept.
     *
     * @param url absolute URL; its query string is ignored
     */
    public static Duration timeoutFor(String method, String url, Duration configured) {
        if (!isPositive(configured) || !"POST".equals(method)) return configured;
        String path = URI.create(url).getRawPath();
        for (Map.Entry<java.util.regex.Pattern, Duration> floor : TIMEOUT_FLOORS.entrySet()) {
            if (floor.getKey().matcher(path).matches()) {
                return configured.compareTo(floor.getValue()) < 0 ? floor.getValue() : configured;
            }
        }
        return configured;
    }

    /** Only 429 (Too Many Requests) and 503 (Service Unavailable) are retried. */
    public static boolean isRetryable(int status) {
        return status == 429 || status == 503;
    }

    /**
     * Milliseconds to wait before the retry after {@code attempt} (0-based): the parsed
     * {@code Retry-After} header when present/parseable, otherwise exponential backoff.
     */
    public static long waitMs(String retryAfter, int attempt) {
        Long fromHeader = parseRetryAfterMs(retryAfter);
        return fromHeader != null ? fromHeader : backoffMs(attempt);
    }

    /** Exponential backoff {@code min(30_000, 500 * 2^attempt)} millis. */
    public static long backoffMs(int attempt) {
        int a = Math.max(0, attempt);
        long ms = a >= 16 ? MAX_BACKOFF_MS : (500L << a);
        return Math.min(MAX_BACKOFF_MS, ms);
    }

    /**
     * Parse a {@code Retry-After} value to millis. Accepts delta-seconds (integer or
     * decimal) or an HTTP-date; caps the result at 30s and treats a negative delta as 0.
     * Returns {@code null} when the header is absent or unparseable. ({@link #execute}
     * does not retry at all when the uncapped value is over 30s.)
     */
    public static Long parseRetryAfterMs(String header) {
        Long ms = retryAfterMs(header);
        return ms == null ? null : capMs(ms);
    }

    /** {@link #parseRetryAfterMs} without the 30s cap (negatives still read as 0). */
    private static Long retryAfterMs(String header) {
        if (header == null) return null;
        String h = header.trim();
        if (h.isEmpty()) return null;

        if (h.matches("-?\\d+(\\.\\d+)?")) {
            double seconds = Double.parseDouble(h);
            return Math.max(0L, Math.round(seconds * 1000.0));
        }

        try {
            ZonedDateTime when = ZonedDateTime.parse(h, DateTimeFormatter.RFC_1123_DATE_TIME);
            long deltaMs = Duration.between(ZonedDateTime.now(when.getZone()), when).toMillis();
            return Math.max(0L, deltaMs);
        } catch (RuntimeException ignored) {
            // Not an HTTP-date either.
        }
        return null;
    }

    private static long capMs(long ms) {
        if (ms < 0) return 0L;
        return Math.min(MAX_BACKOFF_MS, ms);
    }
}
