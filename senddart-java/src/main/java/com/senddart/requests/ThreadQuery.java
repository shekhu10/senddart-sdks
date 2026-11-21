package com.senddart.requests;

import com.senddart.http.Query;

import java.util.List;

/** The shared thread-list query behind {@link ListInboxThreadsParams} and {@link SearchInboxThreadsParams}. */
final class ThreadQuery {
    String folder;
    String label;
    String query;
    String from;
    String to;
    String startDate;
    String endDate;
    Boolean unread;
    Integer limit;
    String after;

    void applyTo(Query q) {
        q.add("folder", folder).add("label", label).add("query", query).add("from", from).add("to", to)
         .add("start_date", startDate).add("end_date", endDate).add("unread", unread)
         .add("limit", limit).add("after", after);
    }

    ThreadQuery copy() {
        ThreadQuery c = new ThreadQuery();
        c.folder = folder; c.label = label; c.query = query; c.from = from; c.to = to;
        c.startDate = startDate; c.endDate = endDate; c.unread = unread; c.limit = limit; c.after = after;
        return c;
    }

    static String joined(List<String> values) {
        return values == null || values.isEmpty() ? null : String.join(",", values);
    }
}
