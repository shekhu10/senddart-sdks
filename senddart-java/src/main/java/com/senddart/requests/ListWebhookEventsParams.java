package com.senddart.requests;

import com.senddart.http.Query;

/**
 * Query for {@code GET /webhooks/:id/events}: {@code limit} 1–100 (default
 * 20), {@code after} (the last event id, {@code msg_…}, of the previous page),
 * {@code status} ({@code delivered}, {@code failed} or {@code retrying}) and
 * {@code type} (an event name such as {@code email.delivered}). Pages forward
 * only. A bad value is a {@code 422 validation_error}.
 */
public final class ListWebhookEventsParams {
    public static final String STATUS_DELIVERED = "delivered";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_RETRYING = "retrying";

    private final Integer limit;
    private final String after;
    private final String status;
    private final String type;

    private ListWebhookEventsParams(Builder b) {
        this.limit = b.limit;
        this.after = b.after;
        this.status = b.status;
        this.type = b.type;
    }

    public static Builder builder() { return new Builder(); }

    /** Append these params to a query string being built. */
    public void applyTo(Query q) {
        q.add("limit", limit).add("after", after).add("status", status).add("type", type);
    }

    public static final class Builder {
        private Integer limit;
        private String after;
        private String status;
        private String type;

        public Builder limit(int limit) { this.limit = limit; return this; }
        public Builder after(String after) { this.after = after; return this; }
        /** One of the {@code STATUS_*} values. */
        public Builder status(String status) { this.status = status; return this; }
        /** Only events of this name, e.g. {@code email.bounced}. */
        public Builder type(String type) { this.type = type; return this; }

        public ListWebhookEventsParams build() { return new ListWebhookEventsParams(this); }
    }
}
