package com.senddart.requests;

import com.senddart.http.Query;

/**
 * Query for {@code GET /templates}: cursor pagination plus {@code folder_id}
 * — a folder id, or {@code "root"} ({@link #FOLDER_ROOT}) for templates in no
 * folder. Anything else is a {@code 422 validation_error}.
 */
public final class ListTemplatesParams {
    /** {@code folder_id} value for templates that are in no folder. */
    public static final String FOLDER_ROOT = "root";

    private final Integer limit;
    private final String after;
    private final String before;
    private final String folderId;

    private ListTemplatesParams(Builder b) {
        this.limit = b.limit;
        this.after = b.after;
        this.before = b.before;
        this.folderId = b.folderId;
    }

    public static Builder builder() { return new Builder(); }

    /** Append these params to a query string being built. */
    public void applyTo(Query q) {
        q.add("limit", limit).add("after", after).add("before", before).add("folder_id", folderId);
    }

    public static final class Builder {
        private Integer limit;
        private String after;
        private String before;
        private String folderId;

        public Builder limit(int limit) { this.limit = limit; return this; }
        public Builder after(String after) { this.after = after; return this; }
        public Builder before(String before) { this.before = before; return this; }
        /** A folder id, or {@link ListTemplatesParams#FOLDER_ROOT}. */
        public Builder folderId(String folderId) { this.folderId = folderId; return this; }

        public ListTemplatesParams build() { return new ListTemplatesParams(this); }
    }
}
