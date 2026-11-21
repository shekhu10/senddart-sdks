package com.senddart.requests;

import com.senddart.http.Query;

import java.util.Arrays;
import java.util.List;

/**
 * Query for {@code GET /inboxes/:id/threads}: one page of conversations, most
 * recently active first. {@code folder} ({@code inbox} by default,
 * {@code sent}, {@code archive}, {@code spam}, {@code trash}), {@code label}
 * (a label id), {@code query} (the dashboard's search syntax:
 * {@code from: to: label: has:attachment is:unread after: before:}),
 * {@code from} / {@code to} (addresses, sent comma-separated),
 * {@code start_date} / {@code end_date} ({@code YYYY-MM-DD}, end exclusive),
 * {@code unread}, {@code limit} 1–100 and {@code after} (the last thread id).
 * Threads page forward only — there is no {@code before}.
 */
public final class ListInboxThreadsParams {
    private final ThreadQuery q;

    private ListInboxThreadsParams(ThreadQuery q) { this.q = q; }

    public static Builder builder() { return new Builder(); }

    /** Append these params to a query string being built. */
    public void applyTo(Query query) { q.applyTo(query); }

    public static final class Builder {
        private final ThreadQuery q = new ThreadQuery();

        public Builder folder(String folder) { q.folder = folder; return this; }
        public Builder label(String labelId) { q.label = labelId; return this; }
        public Builder query(String query) { q.query = query; return this; }
        public Builder from(String... from) { return from(Arrays.asList(from)); }
        public Builder from(List<String> from) { q.from = ThreadQuery.joined(from); return this; }
        public Builder to(String... to) { return to(Arrays.asList(to)); }
        public Builder to(List<String> to) { q.to = ThreadQuery.joined(to); return this; }
        public Builder startDate(String startDate) { q.startDate = startDate; return this; }
        public Builder endDate(String endDate) { q.endDate = endDate; return this; }
        public Builder unread(boolean unread) { q.unread = unread; return this; }
        public Builder limit(int limit) { q.limit = limit; return this; }
        public Builder after(String after) { q.after = after; return this; }

        public ListInboxThreadsParams build() { return new ListInboxThreadsParams(q.copy()); }
    }
}
