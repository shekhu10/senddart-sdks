package com.senddart;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Function;

/**
 * Auto-pagination over any cursor list. You supply how to fetch one page
 * given the {@code after} cursor ({@code null} for the first page); the
 * iterator walks {@code data[]} lazily, fetching the next page with the last
 * item's {@code id} as {@code after} until {@code has_more} is false. Rows
 * without an {@code id} are keyed by {@code email_id} instead (poll rows), so
 * {@code senddart.polls().list(...)} pages too.
 *
 * <p>A page that says {@code has_more} but offers no cursor — it is empty, or
 * its last row has neither id — makes {@code hasNext()} throw a
 * {@link SendDartException} named {@code pagination_error} (status 0) once that
 * page's rows are used up, rather than pass a truncated walk off as the whole
 * list.
 *
 * <pre>{@code
 * for (Map<String, Object> c : Pages.iterate(after ->
 *         senddart.campaigns().list(ListParams.builder().limit(100).after(after).build()))) {
 *     System.out.println(c.get("id"));
 * }
 *
 * // Works with the filtered param types too:
 * Pages.iterate(after -> senddart.emails().list(ListEmailsParams.builder()
 *         .engagement(ListEmailsParams.ENGAGEMENT_BOUNCED).limit(100).after(after).build()));
 * }</pre>
 *
 * <p>Each page is one request, made only when the previous page is used up;
 * an API error is thrown from {@code hasNext()} / {@code next()} as a
 * {@link SendDartException}. Pass an explicit {@code limit}: several routes
 * answer an unpaged call with up to 1,000 rows at once.
 */
public final class Pages {
    private Pages() {}

    /** Lazily iterate every item of a cursor list, one page request at a time. */
    public static Iterable<Map<String, Object>> iterate(Function<String, SendDartResponse> fetchAfter) {
        if (fetchAfter == null) throw new IllegalArgumentException("fetchAfter is required");
        return () -> new PageIterator(fetchAfter);
    }

    private static final class PageIterator implements Iterator<Map<String, Object>> {
        private final Function<String, SendDartResponse> fetch;
        private List<Object> page;
        private int index;
        private String cursor;
        private boolean more = true;
        /** The last page said has_more but gave no cursor; thrown once its rows are used up. */
        private boolean noCursor;

        PageIterator(Function<String, SendDartResponse> fetch) { this.fetch = fetch; }

        @Override
        public boolean hasNext() {
            while (page == null || index >= page.size()) {
                if (noCursor) {
                    noCursor = false;
                    throw new SendDartException(0, "pagination_error",
                            "The list reported more rows but the page has no cursor (id or email_id) to continue from.");
                }
                if (!more) return false;
                SendDartResponse res = fetch.apply(cursor);
                List<Object> data = res == null ? null : res.getList("data");
                page = data == null ? java.util.Collections.emptyList() : data;
                index = 0;
                Object last = page.isEmpty() ? null : page.get(page.size() - 1);
                String lastId = cursorOf(last);
                boolean hasMore = res != null && Boolean.TRUE.equals(res.getBoolean("has_more"));
                // More rows exist but nothing says where they start: hand out
                // this page's rows, then fail instead of ending quietly.
                noCursor = hasMore && lastId == null;
                // Stop on has_more=false, or on the same cursor again (no progress).
                more = hasMore && lastId != null && !lastId.equals(cursor);
                cursor = lastId;
            }
            return true;
        }

        /** A row's cursor: its {@code id}, else its {@code email_id}; null when blank or absent. */
        private static String cursorOf(Object row) {
            if (!(row instanceof Map)) return null;
            for (String key : new String[] {"id", "email_id"}) {
                Object v = ((Map<?, ?>) row).get(key);
                if (v != null && !String.valueOf(v).isEmpty()) return String.valueOf(v);
            }
            return null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Map<String, Object> next() {
            if (!hasNext()) throw new NoSuchElementException();
            Object item = page.get(index++);
            return item instanceof Map ? (Map<String, Object>) item : null;
        }
    }
}
