package com.senddart.requests;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of {@code PATCH /webhooks/:id}. All fields optional; the response is the
 * slim {@code { "object": "webhook", "id": … }} ack.
 */
public final class UpdateWebhookRequest extends RequestBody {

    private UpdateWebhookRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** HTTPS URL; re-runs the same URL-safety check as create. */
        public Builder endpoint(String endpoint) { m.put("endpoint", endpoint); return this; }
        /**
         * FULL replacement of the subscribed events — the list is not merged.
         * See {@link CreateWebhookRequest.Builder#events(String...)} for the
         * accepted names.
         */
        public Builder events(String... events) { m.put("events", Arrays.asList(events)); return this; }
        /** {@code "enabled"} or {@code "disabled"}. Re-enabling resets {@code failure_count}. */
        public Builder status(String status) { m.put("status", status); return this; }

        public UpdateWebhookRequest build() { return new UpdateWebhookRequest(m); }
    }
}
