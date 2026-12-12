package com.senddart.resources;

import com.senddart.ListParams;
import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.requests.CreateEventRequest;
import com.senddart.requests.SendEventRequest;
import com.senddart.requests.UpdateEventRequest;

/**
 * Custom automation events — {@code senddart.events()}. Sending an event
 * REQUIRES a {@code domain} (only that domain's automations trigger).
 *
 * <p>Only {@code POST /events/send} honours {@code Idempotency-Key} (see
 * {@code SendDart.IDEMPOTENCY_KEY_MAX_LENGTH}): send it with
 * {@link #send(SendEventRequest, String)} so a retry replays the first answer
 * instead of ingesting a second event that can enroll the contact twice.
 */
public final class Events extends Resource {
    public Events(ApiClient api) { super(api); }

    /**
     * Send a custom event that automations can trigger on. Answers
     * {@code { object: 'event', id, event, contact_id, enrolled, run_limit_reached }}:
     * {@code run_limit_reached} is true when the plan's automation-run limit
     * kept the contact out of an automation — the event is still recorded and
     * the limit no longer answers 429. {@code POST /events/send}
     */
    public SendDartResponse send(SendEventRequest request) {
        return api.request("POST", "/events/send", request);
    }

    /**
     * {@link #send(SendEventRequest)} with an {@code Idempotency-Key} (1–255
     * characters): a repeat with the same key and body gets the first answer back
     * instead of a second event. {@code null} sends no key.
     */
    public SendDartResponse send(SendEventRequest request, String idempotencyKey) {
        return api.request("POST", "/events/send", request, idempotencyKey);
    }

    /** Create a custom-event definition (name + optional payload schema). {@code POST /events} */
    public SendDartResponse create(CreateEventRequest request) {
        return api.request("POST", "/events", request);
    }

    /**
     * @deprecated {@code POST /events} does not read {@code Idempotency-Key}
     *     (only event send does), so a retry is not de-duplicated. Use
     *     {@link #create(CreateEventRequest)}; a duplicate event name is
     *     already rejected with a {@code 422 validation_error}.
     */
    @Deprecated
    public SendDartResponse create(CreateEventRequest request, String idempotencyKey) {
        return api.request("POST", "/events", request, idempotencyKey);
    }

    /** List custom-event definitions. {@code GET /events} */
    public SendDartResponse list() { return list(null); }

    public SendDartResponse list(ListParams params) {
        return api.request("GET", "/events" + paginate(params));
    }

    /**
     * One custom-event definition, by its id OR its name:
     * {@code { object: 'event', id, name, schema, created_at, updated_at }}.
     * {@code GET /events/:id}
     */
    public SendDartResponse get(String idOrName) {
        return api.request("GET", "/events/" + api.pathSegment(idOrName));
    }

    /**
     * Update a custom-event definition's payload schema. The event NAME is
     * immutable (automations reference it) — create a new event to rename.
     * {@code PATCH /events/:id}
     */
    public SendDartResponse update(String id, UpdateEventRequest request) {
        return api.request("PATCH", "/events/" + api.pathSegment(id), request);
    }

    /** Delete a custom-event definition. {@code DELETE /events/:id} */
    public SendDartResponse remove(String id) {
        return api.request("DELETE", "/events/" + api.pathSegment(id));
    }
}
