package com.senddart.requests;

import com.senddart.http.Query;

import java.util.Arrays;
import java.util.List;

/**
 * Query for {@code GET /inboxes/:id/threads/search} — the same filters as
 * {@link ListInboxThreadsParams}, but a search looks across Inbox, Sent and
 * Archive unless {@code folder} is {@code spam} or {@code trash}.
 */
public final class SearchInboxThreadsParams {
    private final ThreadQuery q;

    private SearchInboxThreadsParams(ThreadQuery q) { this.q = q; }

    public static Builder builder() { return new Builder(); }

    /** Append these params to a query string being built. */
    public void applyTo(Query query) { q.applyTo(query); }

    public static final class Builder {
        private final ThreadQuery q = new ThreadQuery();

        /** The search text, in the dashboard's syntax (e.g. {@code "invoice is:unread"}). */
        public Builder query(String query) { q.query = query; return this; }
        public Builder folder(String folder) { q.folder = folder; return this; }
        public Builder label(String labelId) { q.label = labelId; return this; }
        public Builder from(String... from) { return from(Arrays.asList(from)); }
        public Builder from(List<String> from) { q.from = ThreadQuery.joined(from); return this; }
        public Builder to(String... to) { return to(Arrays.asList(to)); }
        public Builder to(List<String> to) { q.to = ThreadQuery.joined(to); return this; }
        public Builder startDate(String startDate) { q.startDate = startDate; return this; }
        public Builder endDate(String endDate) { q.endDate = endDate; return this; }
        public Builder unread(boolean unread) { q.unread = unread; return this; }
        public Builder limit(int limit) { q.limit = limit; return this; }
        public Builder after(String after) { q.after = after; return this; }

        public SearchInboxThreadsParams build() { return new SearchInboxThreadsParams(q.copy()); }
    }
}
