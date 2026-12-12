package com.senddart.requests;

import com.senddart.ListParams;
import com.senddart.http.Query;

/** Query for {@code GET /inboxes}: cursor pagination ({@code limit} 1–100, {@code after} / {@code before} inbox ids). */
public final class ListInboxesParams extends InboxPage {

    private ListInboxesParams(Builder b) {
        super(b.page);
    }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final ListParams.Builder page = ListParams.builder();

        public Builder limit(int limit) { page.limit(limit); return this; }
        public Builder after(String after) { page.after(after); return this; }
        public Builder before(String before) { page.before(before); return this; }

        public ListInboxesParams build() { return new ListInboxesParams(this); }
    }
}
