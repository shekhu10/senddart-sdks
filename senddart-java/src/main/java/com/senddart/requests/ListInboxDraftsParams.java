package com.senddart.requests;

import com.senddart.http.Query;

/** Query for {@code GET /inboxes/:id/drafts}: cursor pagination ({@code limit} 1–100, {@code after} / {@code before} draft ids); most recently edited first. */
public final class ListInboxDraftsParams {
    private final Integer limit;
    private final String after;
    private final String before;

    private ListInboxDraftsParams(Builder b) {
        this.limit = b.limit;
        this.after = b.after;
        this.before = b.before;
    }

    public static Builder builder() { return new Builder(); }

    /** Append these params to a query string being built. */
    public void applyTo(Query q) {
        q.add("limit", limit).add("after", after).add("before", before);
    }

    public static final class Builder {
        private Integer limit;
        private String after;
        private String before;

        public Builder limit(int limit) { this.limit = limit; return this; }
        public Builder after(String after) { this.after = after; return this; }
        public Builder before(String before) { this.before = before; return this; }

        public ListInboxDraftsParams build() { return new ListInboxDraftsParams(this); }
    }
}
