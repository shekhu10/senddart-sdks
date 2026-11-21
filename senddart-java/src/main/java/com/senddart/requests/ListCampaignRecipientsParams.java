package com.senddart.requests;

import com.senddart.http.Query;

/**
 * Query for {@code GET /campaigns/:id/recipients}: an optional outcome
 * {@code type} ({@code delivered}, {@code opened}, {@code clicked},
 * {@code bounced}, {@code complained}, {@code failed} or {@code suppressed}),
 * {@code limit} 1–100 (default 20) and {@code after} — the {@code id} of the
 * last row of the previous page. A bad value is a {@code 422 validation_error}.
 */
public final class ListCampaignRecipientsParams {
    private final String type;
    private final Integer limit;
    private final String after;

    private ListCampaignRecipientsParams(Builder b) {
        this.type = b.type;
        this.limit = b.limit;
        this.after = b.after;
    }

    public static Builder builder() { return new Builder(); }

    /** Append these params to a query string being built. */
    public void applyTo(Query q) {
        q.add("type", type).add("limit", limit).add("after", after);
    }

    public static final class Builder {
        private String type;
        private Integer limit;
        private String after;

        /** Only recipients with this outcome. */
        public Builder type(String type) { this.type = type; return this; }
        public Builder limit(int limit) { this.limit = limit; return this; }
        /** The {@code id} of the last recipient on the previous page. */
        public Builder after(String after) { this.after = after; return this; }

        public ListCampaignRecipientsParams build() { return new ListCampaignRecipientsParams(this); }
    }
}
