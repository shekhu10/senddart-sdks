package com.senddart.resources;

import com.senddart.ListParams;
import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.http.Query;
import com.senddart.requests.CampaignFollowupRequest;
import com.senddart.requests.CreateCampaignRequest;
import com.senddart.requests.ListCampaignRecipientsParams;
import com.senddart.requests.UpdateCampaignRequest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Campaigns (DOMAIN-FIRST) — bulk sends to a domain's contact pool or one of
 * its segments. {@code domain} is REQUIRED on create.
 */
public final class Campaigns extends Resource {
    public Campaigns(ApiClient api) { super(api); }

    /** {@code POST /campaigns} */
    public SendDartResponse create(CreateCampaignRequest request) {
        return create(request, null);
    }

    /**
     * {@link #create(CreateCampaignRequest)} with an {@code Idempotency-Key} (1–255
     * characters): a repeat with the same key and body gets the first answer back
     * instead of a second campaign — and, with {@code send(true)}, a second send to
     * the whole audience. {@code null} sends no key.
     */
    public SendDartResponse create(CreateCampaignRequest request, String idempotencyKey) {
        return api.request("POST", "/campaigns", request, idempotencyKey);
    }

    /**
     * The campaign, incl. {@code updated_at} and {@code followups[]}. Each
     * follow-up carries {@code mode}: {@code manual} or {@code auto} (made with
     * {@link #createFollowup}) or {@code legacy} (created inline with the
     * campaign) — a {@code legacy} one answers 404 in {@link #getFollowup},
     * {@link #updateFollowup} and {@link #removeFollowup}.
     * {@code GET /campaigns/:id}
     */
    public SendDartResponse get(String id) {
        return api.request("GET", "/campaigns/" + api.pathSegment(id));
    }

    /**
     * List campaigns. With no pagination params the route skips paging and
     * answers with all of them — capped at <strong>1,000</strong> rows, with
     * {@code has_more} true if that ceiling bites. Rows carry
     * {@code updated_at}. {@code GET /campaigns}
     */
    public SendDartResponse list() { return list(null); }

    public SendDartResponse list(ListParams params) {
        return api.request("GET", "/campaigns" + paginate(params));
    }

    /**
     * A body with only {@code name} renames the campaign in any status;
     * changing anything else needs a {@code draft} campaign.
     * {@code PATCH /campaigns/:id}
     */
    public SendDartResponse update(String id, UpdateCampaignRequest request) {
        return api.request("PATCH", "/campaigns/" + api.pathSegment(id), request);
    }

    /**
     * Send now. Answers {@code { id, status, scheduled_at, recipients }} —
     * {@code status} is {@code queued} (sending has started) or {@code scheduled}.
     * {@code POST /campaigns/:id/send}
     */
    public SendDartResponse send(String id) {
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/send", Collections.emptyMap());
    }

    /** Schedule the send. {@code POST /campaigns/:id/send} with {@code { scheduled_at }}. */
    public SendDartResponse send(String id, String scheduledAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("scheduled_at", scheduledAt);
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/send", body);
    }

    /**
     * Send (or schedule) with an IANA {@code schedule_timezone}, persisted
     * onto the campaign so daily batching evaluates batch-days in that zone.
     * Either argument may be {@code null} to omit it.
     * {@code POST /campaigns/:id/send}
     */
    public SendDartResponse send(String id, String scheduledAt, String scheduleTimezone) {
        return send(id, scheduledAt, scheduleTimezone, null);
    }

    /**
     * {@link #send(String, String, String)} with an {@code Idempotency-Key} (1–255
     * characters): a repeat with the same key and body gets the first answer back
     * instead of a second send. Pass {@code null} for {@code scheduledAt} and
     * {@code scheduleTimezone} to send now; {@code null} key sends no key.
     */
    public SendDartResponse send(String id, String scheduledAt, String scheduleTimezone, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (scheduledAt != null) body.put("scheduled_at", scheduledAt);
        if (scheduleTimezone != null) body.put("schedule_timezone", scheduleTimezone);
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/send", body, idempotencyKey);
    }

    /**
     * Send a manual batch now: only the next {@code recipientLimit} recipients
     * (1–100000) not attempted yet. Works on a {@code draft} campaign and again on
     * a {@code sent} one, so a large audience can go out in steps; one-time
     * campaigns without A/B testing only. Answers
     * {@code { id, batch_id, selected_count, status, scheduled_at, recipients }}
     * ({@code selected_count} can be fewer than asked for); {@link #batches(String)}
     * shows what is left.
     *
     * <p>Without a key, a repeated call after a batch finished sends the NEXT
     * batch: after a timeout or network error, read {@link #batches(String)}
     * before calling again — or pass an idempotency key
     * ({@link #sendBatch(String, int, String, String, String)}).
     * {@code POST /campaigns/:id/send} with {@code { recipient_limit }}
     */
    public SendDartResponse sendBatch(String id, int recipientLimit) {
        return sendBatch(id, recipientLimit, null, null);
    }

    /**
     * {@link #sendBatch(String, int)}, scheduled for {@code scheduledAt} and/or
     * evaluated in the IANA {@code scheduleTimezone}; either may be {@code null}
     * to omit it.
     */
    public SendDartResponse sendBatch(String id, int recipientLimit, String scheduledAt, String scheduleTimezone) {
        return sendBatch(id, recipientLimit, scheduledAt, scheduleTimezone, null);
    }

    /**
     * {@link #sendBatch(String, int, String, String)} with an {@code Idempotency-Key}
     * (1–255 characters): a repeat with the same key and body gets the first answer
     * back, so a retry cannot send the NEXT batch. {@code null} sends no key.
     */
    public SendDartResponse sendBatch(String id, int recipientLimit, String scheduledAt, String scheduleTimezone,
                                      String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (scheduledAt != null) body.put("scheduled_at", scheduledAt);
        if (scheduleTimezone != null) body.put("schedule_timezone", scheduleTimezone);
        body.put("recipient_limit", recipientLimit);
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/send", body, idempotencyKey);
    }

    /**
     * Stop a campaign's remaining work. Accepted only on {@code scheduled},
     * {@code recurring}, {@code paused} and {@code queued}; any other status is
     * a {@code 422 validation_error}.
     *
     * <p>Which of two outcomes you get depends on how far the send had got:
     * <ul>
     *   <li>{@code scheduled} / {@code recurring} / {@code paused} &rarr; back
     *       to {@code draft}: nothing was mailed, so it stays editable and
     *       re-sendable.</li>
     *   <li>{@code queued} (already fanning out) &rarr; {@code canceled}, which
     *       is TERMINAL. Copies already handed to the mail service cannot be
     *       recalled; what this stops is every REMAINING recipient — for a
     *       staggered campaign, every future batch-day. A canceled campaign can
     *       never be edited ({@code PATCH} answers "Only a draft campaign can
     *       be edited.") or re-sent.</li>
     * </ul>
     *
     * <p>Read {@code res.getString("status")} to see which happened rather than
     * assuming.
     * {@code POST /campaigns/:id/cancel}
     */
    public SendDartResponse cancel(String id) {
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/cancel");
    }

    /** Per-campaign analytics (counts, engagement rates, top links). {@code GET /campaigns/:id/stats} */
    public SendDartResponse stats(String id) {
        return api.request("GET", "/campaigns/" + api.pathSegment(id) + "/stats");
    }

    /**
     * Who opened / clicked / replied, per contact. Each of the three lists is
     * hard-capped at 500 rows and this route is not paginated.
     * {@code GET /campaigns/:id/engagement}
     */
    public SendDartResponse engagement(String id) {
        return api.request("GET", "/campaigns/" + api.pathSegment(id) + "/engagement");
    }

    /**
     * A/B winner evaluation for an A/B campaign. A campaign that is not an A/B
     * test answers {@code 422 validation_error}. Note the deliberately
     * camelCase {@code zScore} / {@code pValue} fields in the result.
     * {@code GET /campaigns/:id/ab}
     */
    public SendDartResponse ab(String id) {
        return api.request("GET", "/campaigns/" + api.pathSegment(id) + "/ab");
    }

    /** The first page of a campaign's recipients (20). {@code GET /campaigns/:id/recipients} */
    public SendDartResponse recipients(String id) { return recipients(id, null); }

    /**
     * One page of the people a campaign went to, optionally only those with
     * one outcome. Answers {@code { object: 'list', has_more, data }}; each row
     * is {@code { object: 'campaign_recipient', id, email, contact_id, status,
     * sent_at, opened_at, clicked_at, open_count, click_count }}. Page on with
     * {@code after} = the last row's {@code id}. A marketing-analytics feature:
     * plans without it get the plan-limit error.
     * {@code GET /campaigns/:id/recipients}
     */
    public SendDartResponse recipients(String id, ListCampaignRecipientsParams params) {
        Query q = new Query();
        if (params != null) params.applyTo(q);
        return api.request("GET", "/campaigns/" + api.pathSegment(id) + "/recipients" + q);
    }

    /**
     * Every tracked link of a campaign with its click total, most-clicked
     * first (up to 50): {@code { object: 'list', data: [{ object:
     * 'campaign_link', url, clicks }] }}. {@code GET /campaigns/:id/clicked-links}
     */
    public SendDartResponse clickedLinks(String id) {
        return api.request("GET", "/campaigns/" + api.pathSegment(id) + "/clicked-links");
    }

    /** {@link #clickedLinks(String)} with a {@code limit} of 1–100. */
    public SendDartResponse clickedLinks(String id, int limit) {
        return api.request("GET", "/campaigns/" + api.pathSegment(id) + "/clicked-links" + new Query().add("limit", limit));
    }

    /** {@code DELETE /campaigns/:id} */
    public SendDartResponse remove(String id) {
        return api.request("DELETE", "/campaigns/" + api.pathSegment(id));
    }

    /**
     * Copy a campaign, in any status, into a new {@code draft} (follow-up rules
     * are copied too). Answers 201 {@code { object: 'campaign', id, name }} —
     * the NEW campaign's id. {@code POST /campaigns/:id/duplicate}
     */
    public SendDartResponse duplicate(String id) {
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/duplicate");
    }

    /**
     * Send the campaign's saved content once to 1–5 addresses, to check it in a
     * real inbox. The subject is prefixed {@code [Test] }, merge tags render
     * sample/fallback values, and the campaign's status does not change.
     * Answers {@code { object: 'email', id, to }}. Needs send scope.
     * {@code POST /campaigns/:id/test}
     */
    public SendDartResponse test(String id, List<String> to) {
        return test(id, to, null);
    }

    /**
     * {@link #test(String, List)} with an {@code Idempotency-Key} (1–255
     * characters), so a retried click cannot send the test twice.
     */
    public SendDartResponse test(String id, List<String> to, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("to", to == null ? null : new ArrayList<>(to));
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/test", body, idempotencyKey);
    }

    /** {@link #test(String, List)} for one address, or several comma-separated. */
    public SendDartResponse test(String id, String to) {
        return test(id, to, null);
    }

    /** {@link #test(String, String)} with an {@code Idempotency-Key}. */
    public SendDartResponse test(String id, String to, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("to", to);
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/test", body, idempotencyKey);
    }

    /**
     * Save the campaign's content as a new {@code draft} template. Answers 201
     * {@code { object: 'template', id, name }}; a campaign with no content is a
     * {@code 422 validation_error}. {@code POST /campaigns/:id/template}
     */
    public SendDartResponse saveAsTemplate(String id) {
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/template");
    }

    /**
     * Resume a campaign the server {@code paused} (reputation or sending-limit
     * pause) once its checks pass. Answers
     * {@code { id, status: 'queued', remaining }}. A campaign that is not
     * paused, changed meanwhile, or has nothing left is a
     * {@code 409 validation_error}; quota, plan-limit and reputation gates
     * answer with their usual error names. Needs send scope. Named
     * {@code continueSending} because {@code continue} is a Java keyword.
     * {@code POST /campaigns/:id/continue}
     */
    public SendDartResponse continueSending(String id) {
        return continueSending(id, null);
    }

    /**
     * {@link #continueSending(String)} with an {@code Idempotency-Key} (1–255
     * characters): a repeat with the same key gets the first answer back instead
     * of resuming twice. {@code null} sends no key.
     */
    public SendDartResponse continueSending(String id, String idempotencyKey) {
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/continue", null, idempotencyKey);
    }

    /**
     * Contacts in the campaign's audience that have bounced:
     * {@code { count, sample, version }} — {@code sample} is up to 25 emails,
     * {@code version} a 64-hex fingerprint to pass to
     * {@link #removeBouncedContacts(String, String)}.
     * {@code GET /campaigns/:id/bounced-contacts}
     */
    public SendDartResponse bouncedContacts(String id) {
        return api.request("GET", "/campaigns/" + api.pathSegment(id) + "/bounced-contacts");
    }

    /**
     * Remove the bounced contacts reviewed with {@link #bouncedContacts(String)}.
     * Answers {@code { removed }}. If the list changed since that call it is a
     * {@code 409 validation_error} — fetch again; a {@code version} that is not
     * 64 hex characters is a 422. {@code POST /campaigns/:id/bounced-contacts}
     */
    public SendDartResponse removeBouncedContacts(String id, String version) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", version);
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/bounced-contacts", body);
    }

    /**
     * Daily-batch progress: {@code remaining_count}, {@code current_batch_id},
     * {@code can_send}, {@code history_complete}, {@code in_progress} and
     * {@code data[]} (newest first, at most 100; each with {@code id},
     * {@code requested_count}, {@code selected_count}, {@code created_at},
     * {@code attempted_count}, {@code sent_count}, {@code failed_count}).
     * Not a paginated list — no {@code object} / {@code has_more}.
     * {@code GET /campaigns/:id/batches}
     */
    public SendDartResponse batches(String id) {
        return api.request("GET", "/campaigns/" + api.pathSegment(id) + "/batches");
    }

    /**
     * Add a managed follow-up to a campaign that is {@code sending} or
     * {@code sent} (at most 5 active; more is a 422). Needs write and send
     * scope. Answers 201 {@code { object: 'campaign_followup', id, recipients }}.
     *
     * <p>Only follow-ups made here ({@code mode} {@code manual} / {@code auto})
     * can be read, replaced or canceled one at a time; the inline ones set with
     * {@code CreateCampaignRequest.followup(...)} ({@code mode: "legacy"}) answer
     * 404 in those methods.
     * {@code POST /campaigns/:id/followups}
     */
    public SendDartResponse createFollowup(String id, CampaignFollowupRequest request) {
        return createFollowup(id, request, null);
    }

    /**
     * {@link #createFollowup(String, CampaignFollowupRequest)} with an
     * {@code Idempotency-Key} (1–255 characters): a repeat with the same key and
     * body gets the first answer back instead of a second follow-up to the same
     * people. {@code null} sends no key.
     */
    public SendDartResponse createFollowup(String id, CampaignFollowupRequest request, String idempotencyKey) {
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/followups", request, idempotencyKey);
    }

    /**
     * One follow-up: {@code condition}, {@code delay_days}, {@code delay_hours},
     * {@code delay}, {@code subject}, {@code html}, {@code status},
     * {@code mode} ({@code manual} | {@code auto}; a {@code legacy} inline
     * follow-up is a {@code 404 not_found} here), {@code auto_followup},
     * {@code run_at}, {@code sent_count}, {@code content_version},
     * {@code active}, {@code delivery_counts} ({@code pending}, {@code sending},
     * {@code sent}, {@code failed}, {@code canceled}), {@code created_at},
     * {@code updated_at}. {@code GET /campaigns/:id/followups/:followupId}
     */
    public SendDartResponse getFollowup(String id, String followupId) {
        return api.request("GET", "/campaigns/" + api.pathSegment(id) + "/followups/" + api.pathSegment(followupId));
    }

    /**
     * Replace a follow-up. Send the FULL body again (it is validated like
     * {@link #createFollowup}); set {@code resendPreviouslySent(true)} to also
     * re-send the edited version to contacts who got the old one. Answers
     * {@code { object: 'campaign_followup', id, recipients }}. Follow-ups made
     * with {@link #createFollowup} only; a {@code legacy} one is a 404.
     * {@code PATCH /campaigns/:id/followups/:followupId}
     */
    public SendDartResponse updateFollowup(String id, String followupId, CampaignFollowupRequest request) {
        return api.request("PATCH", "/campaigns/" + api.pathSegment(id) + "/followups/" + api.pathSegment(followupId), request);
    }

    /**
     * Cancel a follow-up: its pending deliveries stop and its sent history is
     * kept. Answers {@code { object: 'campaign_followup', id, canceled: true }}
     * (not the usual {@code deleted} ack). Follow-ups made with
     * {@link #createFollowup} only; a {@code legacy} one is a 404.
     * {@code DELETE /campaigns/:id/followups/:followupId}
     */
    public SendDartResponse removeFollowup(String id, String followupId) {
        return api.request("DELETE", "/campaigns/" + api.pathSegment(id) + "/followups/" + api.pathSegment(followupId));
    }

    /**
     * Send a {@code failed} follow-up again, once the cause of its failure is
     * fixed, to the recipients it has not reached (nobody gets it twice).
     * Works for inline and managed follow-ups; write + send scope. Answers
     * {@code { object: 'campaign_followup', id, status }} ({@code scheduled},
     * or {@code active} for an automatic one). A 409 {@code validation_error}
     * when it is not failed, nothing is left, or the campaign can no longer
     * send follow-ups; 422 when the From domain is not verified or it needs
     * opens with open tracking off. It takes no idempotency key: after a
     * timeout, check {@link #get} before calling again.
     * {@code POST /campaigns/:id/followups/:followupId/retry}
     */
    public SendDartResponse retryFollowup(String id, String followupId) {
        return api.request("POST", "/campaigns/" + api.pathSegment(id) + "/followups/" + api.pathSegment(followupId) + "/retry");
    }
}
