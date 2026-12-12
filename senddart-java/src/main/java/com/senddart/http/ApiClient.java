package com.senddart.http;

import com.senddart.ResponseMeta;
import com.senddart.SendDartException;
import com.senddart.SendDartResponse;
import com.senddart.json.Json;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Internal request executor shared by all resources. Adds the standard
 * headers (Bearer auth, Content-Type, User-Agent, optional Idempotency-Key),
 * serializes bodies to JSON, and converts every non-2xx response into a
 * {@link SendDartException} built from the API's
 * {@code { statusCode, name, message }} error envelope (keeping the full body
 * for the additive {@code limit} / {@code reputation} / {@code sent} fields).
 *
 * <p>The {@code User-Agent} header is mandatory on every SendDart endpoint —
 * a missing or blank one is rejected with HTTP 403 {@code validation_error}
 * before authentication even runs — so it is validated at construction time.
 */
public final class ApiClient {
    private final String apiKey;
    private final String baseUrl;
    private final String userAgent;
    private final String locale;
    private final HttpTransport transport;
    /** Status + headers of the most recent HTTP response on this client (any thread). */
    private final AtomicReference<ResponseMeta> lastResponse = new AtomicReference<>();

    public ApiClient(String apiKey, String baseUrl, String userAgent, HttpTransport transport) {
        this(apiKey, baseUrl, userAgent, transport, null);
    }

    public ApiClient(String apiKey, String baseUrl, String userAgent, HttpTransport transport, String locale) {
        this.locale = locale;
        if (apiKey == null || apiKey.isEmpty()) {
            throw new IllegalArgumentException(
                    LocaleMessages.message(locale, "auth.missingKey", "SendDart: an API key is required, e.g. new SendDart(\"mb_...\")."));
        }
        if (userAgent == null || userAgent.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "SendDart: a non-empty User-Agent is required — the API rejects "
                            + "requests without one with 403 validation_error.");
        }
        this.apiKey = apiKey;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.userAgent = userAgent;
        this.transport = transport;
    }

    public String pathSegment(String id) { return Urls.segment(id, locale); }

    public SendDartResponse request(String method, String path) {
        return request(method, path, null, null);
    }

    public SendDartResponse request(String method, String path, Object body) {
        return request(method, path, body, null);
    }

    public SendDartResponse request(String method, String path, Object body, String idempotencyKey) {
        HttpResult res = exec(method, path, body, idempotencyKey, true);
        return new SendDartResponse(res.statusCode(), res.bodyText(), res.headers());
    }

    /**
     * Status and headers of the most recent HTTP response this client received
     * (success or error), or {@code null} before the first one. Updated
     * atomically, but with several threads sharing a client it is whichever
     * response landed last — read {@link SendDartResponse#headers()} or
     * {@link SendDartException#getHeaders()} for a specific call.
     */
    public ResponseMeta lastResponse() { return lastResponse.get(); }

    /** For endpoints that stream raw bytes (attachment downloads, raw MIME). */
    public byte[] requestRaw(String method, String path) {
        return exec(method, path, null, null, false).body();
    }

    private HttpResult exec(String method, String path, Object body, String idempotencyKey, boolean json) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + apiKey);
        if (json) headers.put("Content-Type", "application/json");
        headers.put("User-Agent", userAgent);
        if (locale != null) headers.put("Accept-Language", locale);
        if (idempotencyKey != null) headers.put("Idempotency-Key", idempotencyKey);

        String serialized = body == null ? null : Json.write(body);
        HttpResult res;
        try {
            res = transport.executeRoute(method, baseUrl, path, headers, serialized);
        } catch (Exception e) {
            throw new SendDartException(0, "network_error",
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        lastResponse.set(new ResponseMeta(res.statusCode(), res.headers()));
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw errorFrom(res);
        }
        return res;
    }

    @SuppressWarnings("unchecked")
    private SendDartException errorFrom(HttpResult res) {
        int statusCode = res.statusCode();
        String name = "application_error";
        String message = LocaleMessages.message(locale, "http.failure", "Request failed with status " + res.statusCode())
                .replace("{status}", Integer.toString(res.statusCode()));
        Map<String, Object> body = null;
        try {
            Object parsed = Json.parse(res.bodyText());
            if (parsed instanceof Map) {
                Map<String, Object> m = (Map<String, Object>) parsed;
                body = m;
                // The real HTTP status wins: the envelope's `statusCode` always
                // mirrors it, and a handler may override the status a given
                // error name usually maps to.
                Object n = m.get("name");
                if (n instanceof String) name = (String) n;
                Object msg = m.get("message");
                if (msg instanceof String && !((String) msg).trim().isEmpty()) {
                    message = (String) msg;
                } else {
                    // CSRF rejections use a non-envelope body: {"error":"csrf_failed"}.
                    Object err = m.get("error");
                    if (err instanceof String) {
                        name = (String) err;
                        message = LocaleMessages.message(locale, "http.rejected", "Request rejected: {code}").replace("{code}", (String) err);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Non-JSON error body — keep the fallbacks.
        }
        return new SendDartException(statusCode, name, message, body, res.headers());
    }
}
