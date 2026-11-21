package com.senddart.requests;

/**
 * Params for {@code GET /emails/receiving}: cursor pagination plus optional
 * {@code received_for} (only messages received for that address),
 * {@code search} (or its alias {@code query}) and an ISO 8601
 * {@code created_after} / {@code created_before} window (a malformed date is
 * a {@code 422 validation_error}).
 */
public final class ListReceivedEmailsParams {
    private final Integer limit;
    private final String after;
    private final String before;
    private final String receivedFor;
    private final String search;
    private final String query;
    private final String createdAfter;
    private final String createdBefore;

    private ListReceivedEmailsParams(Builder b) {
        this.limit = b.limit;
        this.after = b.after;
        this.before = b.before;
        this.receivedFor = b.receivedFor;
        this.search = b.search;
        this.query = b.query;
        this.createdAfter = b.createdAfter;
        this.createdBefore = b.createdBefore;
    }

    public static Builder builder() { return new Builder(); }

    public Integer getLimit() { return limit; }
    public String getAfter() { return after; }
    public String getBefore() { return before; }
    public String getReceivedFor() { return receivedFor; }
    public String getSearch() { return search; }
    public String getQuery() { return query; }
    public String getCreatedAfter() { return createdAfter; }
    public String getCreatedBefore() { return createdBefore; }

    public static final class Builder {
        private Integer limit;
        private String after;
        private String before;
        private String receivedFor;
        private String search;
        private String query;
        private String createdAfter;
        private String createdBefore;

        public Builder limit(int limit) { this.limit = limit; return this; }
        public Builder after(String after) { this.after = after; return this; }
        public Builder before(String before) { this.before = before; return this; }
        /** Only messages received for this address. */
        public Builder receivedFor(String receivedFor) { this.receivedFor = receivedFor; return this; }
        /** Substring search over the received mail. */
        public Builder search(String search) { this.search = search; return this; }
        /** Resend's name for {@link #search(String)}; the server reads {@code search} first. */
        public Builder query(String query) { this.query = query; return this; }
        /** Only mail received at or after this ISO 8601 date-time. */
        public Builder createdAfter(String createdAfter) { this.createdAfter = createdAfter; return this; }
        /** Only mail received before this ISO 8601 date-time. */
        public Builder createdBefore(String createdBefore) { this.createdBefore = createdBefore; return this; }

        public ListReceivedEmailsParams build() { return new ListReceivedEmailsParams(this); }
    }
}
