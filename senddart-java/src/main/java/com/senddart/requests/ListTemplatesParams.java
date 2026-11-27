package com.senddart.requests;

import com.senddart.http.Query;

/**
 * Query for {@code GET /templates}: cursor pagination plus {@code folder_id}
 * — a folder id, or {@code "root"} ({@link #FOLDER_ROOT}) for templates in no
 * folder; {@code search} (name, alias or subject, up to 200 characters — a
 * longer one is cut); and {@code status} ({@link #STATUS_DRAFT} or
 * {@link #STATUS_PUBLISHED}). The filters combine; an unset one is not sent.
 * An unknown folder or status is a {@code 422 validation_error}.
 */
public final class ListTemplatesParams {
    /** {@code folder_id} value for templates that are in no folder. */
    public static final String FOLDER_ROOT = "root";
    /** {@code status} value: templates not published yet. */
    public static final String STATUS_DRAFT = "draft";
    /** {@code status} value: published templates. */
    public static final String STATUS_PUBLISHED = "published";

    private final Integer limit;
    private final String after;
    private final String before;
    private final String folderId;
    private final String search;
    private final String status;

    private ListTemplatesParams(Builder b) {
        this.limit = b.limit;
        this.after = b.after;
        this.before = b.before;
        this.folderId = b.folderId;
        this.search = b.search;
        this.status = b.status;
    }

    public static Builder builder() { return new Builder(); }

    /** Append these params to a query string being built. */
    public void applyTo(Query q) {
        q.add("limit", limit).add("after", after).add("before", before).add("folder_id", folderId)
                .add("search", search).add("status", status);
    }

    public static final class Builder {
        private Integer limit;
        private String after;
        private String before;
        private String folderId;
        private String search;
        private String status;

        public Builder limit(int limit) { this.limit = limit; return this; }
        public Builder after(String after) { this.after = after; return this; }
        public Builder before(String before) { this.before = before; return this; }
        /** A folder id, or {@link ListTemplatesParams#FOLDER_ROOT}. */
        public Builder folderId(String folderId) { this.folderId = folderId; return this; }
        /** Keep templates whose name, alias or subject contains this. */
        public Builder search(String search) { this.search = search; return this; }
        /** {@link ListTemplatesParams#STATUS_DRAFT} or {@link ListTemplatesParams#STATUS_PUBLISHED}. */
        public Builder status(String status) { this.status = status; return this; }

        public ListTemplatesParams build() { return new ListTemplatesParams(this); }
    }
}
