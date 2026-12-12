package com.senddart;

import com.senddart.http.ApiClient;
import com.senddart.http.DefaultHttpTransport;
import com.senddart.http.HttpTransport;
import com.senddart.resources.Account;
import com.senddart.resources.ApiKeys;
import com.senddart.resources.Audiences;
import com.senddart.resources.Automations;
import com.senddart.resources.Batch;
import com.senddart.resources.Campaigns;
import com.senddart.resources.ContactProperties;
import com.senddart.resources.Contacts;
import com.senddart.resources.Domains;
import com.senddart.resources.Emails;
import com.senddart.resources.Events;
import com.senddart.resources.Inboxes;
import com.senddart.resources.Logs;
import com.senddart.resources.Polls;
import com.senddart.resources.Reputation;
import com.senddart.resources.Segments;
import com.senddart.resources.Suppressions;
import com.senddart.resources.Templates;
import com.senddart.resources.Topics;
import com.senddart.resources.Usage;
import com.senddart.resources.Webhooks;

import java.time.Duration;

/**
 * The SendDart API client.
 *
 * <pre>{@code
 * SendDart senddart = new SendDart("mb_xxxxxxxxx");
 *
 * SendEmailRequest req = SendEmailRequest.builder()
 *     .from("Acme <hi@yourdomain.com>")
 *     .to("a@b.com")
 *     .subject("hello")
 *     .html("<p>hi</p>")
 *     .build();
 *
 * SendDartResponse res = senddart.emails().send(req);
 * String id = res.getString("id");
 * }</pre>
 *
 * <p>Every method returns a {@link SendDartResponse} (binary downloads
 * return {@code byte[]}); non-2xx responses throw {@link SendDartException}.
 *
 * <p>Every request carries {@code Authorization: Bearer <your mb_ key>} and a
 * non-empty {@code User-Agent} — the API rejects a request without the latter
 * with HTTP 403 {@code validation_error}, before it even authenticates.
 */
public class SendDart {
    public static final String DEFAULT_BASE_URL = "https://www.senddart.com/api";
    public static final String VERSION = "1.3.0";
    public static final String USER_AGENT = "senddart-java/" + VERSION;

    /**
     * Longest {@code Idempotency-Key} the API accepts. The accepted range is
     * <strong>1&ndash;255</strong> characters measured after the server trims the
     * value (the storage column is {@code VARCHAR(255)}) — not 256. Anything
     * outside it is a {@code 400 invalid_idempotency_key}.
     *
     * <p>The header is honoured by {@code POST /emails} and
     * {@code POST /emails/batch}, plus received-email reply/forward, the
     * inbox sends (thread reply/forward, draft send), campaign test sends,
     * campaign create, campaign follow-up create, campaign send and continue, and
     * event send. Every other endpoint ignores it, so a retry there creates a
     * second resource. With a key, a generic 503 on these is retried
     * automatically; without one it is not.
     *
     * <p>This SDK does not check the length itself — the server is the
     * authority. The constant is exported so the rule is discoverable.
     */
    public static final int IDEMPOTENCY_KEY_MAX_LENGTH = 255;

    private final Emails emails;
    private final Batch batch;
    private final Domains domains;
    private final Audiences audiences;
    private final Contacts contacts;
    private final ContactProperties contactProperties;
    private final Campaigns campaigns;
    private final Segments segments;
    private final Topics topics;
    private final Templates templates;
    private final Automations automations;
    private final Webhooks webhooks;
    private final Logs logs;
    private final Events events;
    private final ApiKeys apiKeys;
    private final Polls polls;
    private final Account account;
    private final Suppressions suppressions;
    private final Inboxes inboxes;
    private final Usage usage;
    private final Reputation reputation;
    private final ApiClient api;

    public SendDart(String apiKey) {
        this(apiKey, DEFAULT_BASE_URL);
    }

    /** Override the API host, e.g. for a self-hosted deployment. */
    public SendDart(String apiKey, String baseUrl) {
        this(apiKey, baseUrl, new DefaultHttpTransport());
    }

    /**
     * Override the API host and the HTTP-core robustness policy.
     *
     * @param timeout    per-request (and connect) timeout; {@code null} or a non-positive
     *                   value means "no timeout". Defaults to 30 seconds. The long-running
     *                   routes use {@code max(timeout, floor)} — 120s for batch sends,
     *                   contacts batch, sheet import and AI automation creation; 300s for
     *                   contact import, import preview and segment move (see
     *                   {@link DefaultHttpTransport#timeoutFor}).
     * @param maxRetries extra automatic attempts on HTTP 429/503 (0 disables retries).
     *                   Defaults to 2 (up to 3 total attempts).
     */
    public SendDart(String apiKey, String baseUrl, Duration timeout, int maxRetries) {
        this(apiKey, baseUrl, new DefaultHttpTransport(timeout, maxRetries));
    }

    /**
     * Inject a custom {@link HttpTransport} (used by the test suite). Your transport
     * receives each request as it is: timeouts, the long-route floors and retries are
     * all its own to apply ({@link DefaultHttpTransport#timeoutFor} gives the floor of a
     * route). The default transport never follows a redirect (the API never sends
     * one, and following it would replay the request elsewhere); yours should not either.
     */
    public SendDart(String apiKey, String baseUrl, HttpTransport transport) {
        this(apiKey, baseUrl, transport, null);
    }

    public SendDart(String apiKey, String baseUrl, HttpTransport transport, String locale) {
        ApiClient api = new ApiClient(apiKey, baseUrl, USER_AGENT, transport, locale);
        this.api = api;
        this.emails = new Emails(api);
        this.batch = new Batch(api);
        this.domains = new Domains(api);
        this.audiences = new Audiences(api);
        this.contacts = new Contacts(api);
        this.contactProperties = new ContactProperties(api);
        this.campaigns = new Campaigns(api);
        this.segments = new Segments(api);
        this.topics = new Topics(api);
        this.templates = new Templates(api);
        this.automations = new Automations(api);
        this.webhooks = new Webhooks(api);
        this.logs = new Logs(api);
        this.events = new Events(api);
        this.apiKeys = new ApiKeys(api);
        this.polls = new Polls(api);
        this.account = new Account(api);
        this.suppressions = new Suppressions(api);
        this.inboxes = new Inboxes(api);
        this.usage = new Usage(api);
        this.reputation = new Reputation(api);
    }

    /** Sent email (send / batch / list / get / attachments / reschedule / cancel) + {@code emails().receiving()}. */
    public Emails emails() { return emails; }

    /** Batch send — alias surface for {@code POST /emails/batch}. */
    public Batch batch() { return batch; }

    /** Sending/receiving domains, incl. claims and one-click DNS applies. */
    public Domains domains() { return domains; }

    public Audiences audiences() { return audiences; }

    /** Domain-first contacts (flat + nested APIs, batch/CSV import, segments, topics). */
    public Contacts contacts() { return contacts; }

    /** Custom contact properties (merge tags). */
    public ContactProperties contactProperties() { return contactProperties; }

    /** Domain-first campaigns (bulk sends, A/B, follow-ups, recurrence). */
    public Campaigns campaigns() { return campaigns; }

    /** Domain-first segments. */
    public Segments segments() { return segments; }

    /** Domain-first topics (granular subscription preferences). */
    public Topics topics() { return topics; }

    public Templates templates() { return templates; }

    /** Domain-first automations (steps, connections, runs). */
    public Automations automations() { return automations; }

    /** Webhooks, incl. the local {@code verifyWebhookSignature} helper. */
    public Webhooks webhooks() { return webhooks; }

    /** API request logs (read-only). */
    public Logs logs() { return logs; }

    /** Custom automation events — {@code domain} is REQUIRED on send. */
    public Events events() { return events; }

    /** API keys: list, plus create / update / revoke with a full-access key. */
    public ApiKeys apiKeys() { return apiKeys; }

    /** Read-only in-email poll results. */
    public Polls polls() { return polls; }

    /** The account that owns the API key (plan, status, timezone). */
    public Account account() { return account; }

    /** The suppression list (addresses SendDart will not send to). */
    public Suppressions suppressions() { return suppressions; }

    /** Shared inboxes, with {@code labels()}, {@code threads()}, {@code drafts()} and {@code agent()}. */
    public Inboxes inboxes() { return inboxes; }

    /** The account's usage meters and limits. */
    public Usage usage() { return usage; }

    /** The account's sending capacity: warm-up stage, hourly/daily limits and any throttle. */
    public Reputation reputation() { return reputation; }

    /**
     * Status and headers ({@code RateLimit-*}, {@code Retry-After}, …) of the
     * most recent HTTP response this client received, success or error, or
     * {@code null} before the first request. Thread-safe; when several threads
     * share a client it is whichever response landed last, so prefer
     * {@link SendDartResponse#headers()} / {@link SendDartException#getHeaders()}
     * for one specific call. Also the only way to read headers of the calls
     * that return {@code byte[]} or {@code String}.
     */
    public ResponseMeta lastResponse() { return api.lastResponse(); }
}
