package com.senddart;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Thrown for every non-2xx API response (and for transport failures, with
 * {@code statusCode == 0} and {@code name == "network_error"}).
 *
 * <p>Mirrors the API's error envelope {@code { statusCode, name, message }}.
 * Some errors add fields on top of it, reachable via {@link #getBody()} or the
 * dotted-path {@link #get(String)}:
 *
 * <ul>
 *   <li>{@code limit} — on plan/quota errors ({@code plan_limit_reached},
 *       {@code daily_quota_exceeded}, {@code monthly_quota_exceeded},
 *       {@code contact_limit_reached}, {@code ai_credits_exceeded},
 *       {@code automation_quota_exceeded}). See {@link #getLimit()}.</li>
 *   <li>{@code reputation} — on reputation-gate errors. See
 *       {@link #getReputation()}.</li>
 *   <li>{@code sent} + {@code sent_count} — on a partial
 *       {@code POST /emails/batch} failure made with an {@code Idempotency-Key}.
 *       See {@link #getSent()} / {@link #getSentCount()}.</li>
 *   <li>{@code waiting} + {@code oldest} — on {@code 409 waiting_enrollments}
 *       when enabling an automation. See {@link #getWaiting()} /
 *       {@link #getOldest()}.</li>
 * </ul>
 *
 * <p>The response headers are on {@link #getHeaders()}; on a 429,
 * {@link #getRateLimit()} reads {@code Retry-After} and the
 * {@code RateLimit-*} headers.
 *
 * <p>Always branch on {@link #getName()} together with {@link #getStatusCode()},
 * never on {@link #getMessage()}: message text is scrubbed of provider
 * identifiers server-side and is not a stable contract, and a handler may
 * return a status that differs from the name's usual one (for example
 * {@code validation_error} is 403 for a missing {@code User-Agent} and 409 for
 * a duplicate contact-property key).
 */
public class SendDartException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final int statusCode;
    private final String name;
    /**
     * Parsed JSON — only Strings, Booleans, Numbers, Lists and Maps, all of
     * which serialize; the declared interface type is what {@code -Xlint:serial}
     * flags, not the actual contents.
     */
    @SuppressWarnings("serial")
    private final Map<String, Object> body;
    /** Read-only case-insensitive String map (serializable TreeMap underneath). */
    @SuppressWarnings("serial")
    private final Map<String, String> headers;

    public SendDartException(int statusCode, String name, String message) {
        this(statusCode, name, message, null);
    }

    public SendDartException(int statusCode, String name, String message, Map<String, Object> body) {
        this(statusCode, name, message, body, null);
    }

    /**
     * @param body the full parsed error body, or {@code null} when the response
     *             was not a JSON object
     * @param headers the response headers, or {@code null} when there was no
     *                response (network errors) or none were captured
     */
    public SendDartException(int statusCode, String name, String message, Map<String, Object> body,
                             Map<String, String> headers) {
        super(message);
        this.headers = ResponseMeta.normalize(headers);
        this.statusCode = statusCode;
        this.name = name == null ? "application_error" : name;
        this.body = body == null
                ? Collections.<String, Object>emptyMap()
                : Collections.unmodifiableMap(body);
    }

    /** HTTP status of the failed request (0 for transport/network failures). */
    public int getStatusCode() { return statusCode; }

    /** Machine-readable error name, e.g. {@code validation_error}. */
    public String getName() { return name; }

    /**
     * The full parsed error body — never {@code null}, but empty when the
     * response was not a JSON object. Use it to read the additive
     * {@code limit} / {@code reputation} / {@code sent} fields.
     */
    public Map<String, Object> getBody() { return body; }

    /**
     * Response headers of the failed request, read-only and case-insensitive;
     * empty (never {@code null}) for network errors.
     */
    public Map<String, String> getHeaders() { return headers; }

    /**
     * The {@code RateLimit-*} / {@code Retry-After} headers, typed — most
     * useful on a 429 once the transport's automatic retries are spent.
     */
    public RateLimit getRateLimit() { return RateLimit.from(headers); }

    /**
     * On {@code 409 waiting_enrollments}: how many contacts were left waiting
     * while the automation was off, else {@code null}. Not retryable as is —
     * repeat the update with
     * {@code UpdateAutomationRequest.Builder#onWaiting("resume" | "skip_waiting")}.
     */
    public Integer getWaiting() {
        Object v = body.get("waiting");
        return v instanceof Number ? ((Number) v).intValue() : null;
    }

    /**
     * On {@code 409 waiting_enrollments}: the oldest waiting contact's due
     * time (ISO 8601), else {@code null}.
     */
    public String getOldest() {
        Object v = body.get("oldest");
        return v instanceof String ? (String) v : null;
    }

    /** Original logical email for a failed/unconfirmed send. Inspect before resending. */
    public String getId() { return body.get("id") instanceof String ? (String) body.get("id") : null; }

    /** Reserved prefix, including unconfirmed provider handoffs. */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> getReserved() {
        Object value = body.get("reserved");
        return value instanceof List ? (List<Map<String, Object>>) value : null;
    }

    /** Count of never-attempted items, not unconfirmed reserved items. */
    public Integer getUnsentCount() {
        Object value = body.get("unsent_count");
        return value instanceof Number ? ((Number) value).intValue() : null;
    }

    /**
     * Navigate {@link #getBody()} with a dotted path; numeric segments index
     * into lists (e.g. {@code "limit.next_plan.id"}, {@code "sent.0.id"}).
     * Returns {@code null} when any segment is missing.
     */
    public Object get(String path) {
        Object cur = body;
        if (path == null || path.isEmpty()) return cur;
        for (String seg : path.split("\\.")) {
            if (cur instanceof Map) {
                cur = ((Map<?, ?>) cur).get(seg);
            } else if (cur instanceof List) {
                try {
                    int idx = Integer.parseInt(seg);
                    List<?> l = (List<?>) cur;
                    cur = (idx >= 0 && idx < l.size()) ? l.get(idx) : null;
                } catch (NumberFormatException e) {
                    return null;
                }
            } else {
                return null;
            }
            if (cur == null) return null;
        }
        return cur;
    }

    /**
     * The plan/quota {@code limit} object when this is a limit error, else
     * {@code null}. Carries {@code kind}, {@code used}, {@code limit},
     * {@code remaining}, {@code plan} and {@code next_plan}.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getLimit() {
        Object v = body.get("limit");
        return v instanceof Map ? (Map<String, Object>) v : null;
    }

    /**
     * The reputation-gate detail on {@code reputation_paused} /
     * {@code reputation_limit_exceeded}, else {@code null}. Carries at least
     * {@code retryable} and {@code scope}
     * ({@code "tenant"} | {@code "domain"} | {@code "platform"}), and may carry
     * {@code status}, {@code scope_key}, {@code hourly_limit},
     * {@code daily_limit}, {@code hourly_used}, {@code daily_used},
     * {@code retry_at} (ISO 8601), {@code support_email}, and:
     *
     * <ul>
     *   <li>{@code reason} — why sending is limited: {@code warming_up},
     *       {@code top_stage}, {@code complaint_throttle},
     *       {@code bounce_throttle}, {@code review_throttle}, {@code paused},
     *       {@code blocked}, {@code platform_safety},
     *       {@code domain_unavailable} or {@code duplicate_send}.</li>
     *   <li>{@code cause} — {@code complaints}, {@code bounces},
     *       {@code review}, or {@code null}.</li>
     *   <li>{@code stage} / {@code max_stage} — the warm-up stage and the
     *       highest one.</li>
     *   <li>{@code requested} — how many recipients this request asked for.</li>
     *   <li>{@code limit_window} — the window that ran out:
     *       {@code hourly} or {@code daily}.</li>
     *   <li>{@code next_stage} — {@code stage}, {@code hourly_limit},
     *       {@code daily_limit}, {@code requires} and {@code progress} (each
     *       {@code days_since_first_send}, {@code accepted_emails}), or
     *       {@code null} — the same shape as on
     *       {@code reputation().get()}.</li>
     *   <li>{@code lifted_by} — {@code next_stage}, {@code window},
     *       {@code recovery}, {@code review} or {@code retry}.</li>
     *   <li>{@code lifts_when} — a sentence saying when the limit lifts.</li>
     * </ul>
     *
     * <p>Every value above is a plain string, number, boolean or map: treat the
     * listed values as open sets. Read one with {@link #get(String)}, e.g.
     * {@code e.get("reputation.reason")} or
     * {@code e.get("reputation.next_stage.requires.accepted_emails")}.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getReputation() {
        Object v = body.get("reputation");
        return v instanceof Map ? (Map<String, Object>) v : null;
    }

    /**
     * The emails that were already sent before a {@code POST /emails/batch}
     * failed part way through (with or without an {@code Idempotency-Key}),
     * else {@code null}. Do NOT resend these.
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> getSent() {
        Object v = body.get("sent");
        return v instanceof List ? (List<Map<String, Object>>) v : null;
    }

    /**
     * How many emails went out before a batch failed part way through, else
     * {@code null}. Falls back to {@link #getSent()}'s size when the body
     * carried the list but not the count.
     */
    public Integer getSentCount() {
        Object v = body.get("sent_count");
        if (v instanceof Number) return ((Number) v).intValue();
        List<Map<String, Object>> sent = getSent();
        return sent == null ? null : sent.size();
    }

    /**
     * The request position of the email that stopped a batch part way
     * through, else {@code null}.
     */
    public Integer getFailedIndex() {
        Object v = body.get("failed_index");
        return v instanceof Number ? ((Number) v).intValue() : null;
    }

    /**
     * The batch emails left out because they could not be mailed, by request
     * position — each {@code { index, name, message }} — on a batch that failed
     * part way through and on the 422 when none could be sent; else
     * {@code null}. (A batch that succeeds with some left out answers 200 with
     * the same {@code errors} list in its body.) Also {@code null} when the
     * body's {@code errors} has another shape.
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> getErrors() {
        Object v = body.get("errors");
        if (!(v instanceof List)) return null;
        for (Object item : (List<?>) v) {
            if (!(item instanceof Map)) return null;
        }
        return (List<Map<String, Object>>) v;
    }

    @Override
    public String toString() {
        return "SendDartException{statusCode=" + statusCode + ", name=" + name
                + ", message=" + getMessage() + "}";
    }
}
