package com.senddart.requests;

import com.senddart.http.Query;

/**
 * Query for {@code GET /suppressions}: cursor pagination ({@code limit} 1–100,
 * {@code after} / {@code before} are suppression ids) plus {@code origin}
 * ({@code bounce}, {@code complaint}, {@code manual} or {@code unsubscribe};
 * anything else is a 422), a substring {@code search} on the address, and an
 * ISO 8601 {@code created_after} / {@code created_before} window.
 */
public final class ListSuppressionsParams {
    public static final String ORIGIN_BOUNCE = "bounce";
    public static final String ORIGIN_COMPLAINT = "complaint";
    public static final String ORIGIN_MANUAL = "manual";
    public static final String ORIGIN_UNSUBSCRIBE = "unsubscribe";

    private final Integer limit;
    private final String after;
    private final String before;
    private final String origin;
    private final String search;
    private final String createdAfter;
    private final String createdBefore;

    private ListSuppressionsParams(Builder b) {
        this.limit = b.limit;
        this.after = b.after;
        this.before = b.before;
        this.origin = b.origin;
        this.search = b.search;
        this.createdAfter = b.createdAfter;
        this.createdBefore = b.createdBefore;
    }

    public static Builder builder() { return new Builder(); }

    /** Append these params to a query string being built. */
    public void applyTo(Query q) {
        q.add("limit", limit).add("after", after).add("before", before).add("origin", origin)
         .add("search", search).add("created_after", createdAfter).add("created_before", createdBefore);
    }

    public static final class Builder {
        private Integer limit;
        private String after;
        private String before;
        private String origin;
        private String search;
        private String createdAfter;
        private String createdBefore;

        public Builder limit(int limit) { this.limit = limit; return this; }
        public Builder after(String after) { this.after = after; return this; }
        public Builder before(String before) { this.before = before; return this; }
        /** One of the {@code ORIGIN_*} values. */
        public Builder origin(String origin) { this.origin = origin; return this; }
        /** Substring match on the address. */
        public Builder search(String search) { this.search = search; return this; }
        /** ISO 8601 date or date-time (a malformed value is a 422). */
        public Builder createdAfter(String createdAfter) { this.createdAfter = createdAfter; return this; }
        public Builder createdBefore(String createdBefore) { this.createdBefore = createdBefore; return this; }

        public ListSuppressionsParams build() { return new ListSuppressionsParams(this); }
    }
}
