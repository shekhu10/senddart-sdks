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
 * item's {@code id} as {@code after} until {@code has_more} is false.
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

        PageIterator(Function<String, SendDartResponse> fetch) { this.fetch = fetch; }

        @Override
        public boolean hasNext() {
            while (page == null || index >= page.size()) {
                if (!more) return false;
                SendDartResponse res = fetch.apply(cursor);
                List<Object> data = res == null ? null : res.getList("data");
                page = data == null ? java.util.Collections.emptyList() : data;
                index = 0;
                Object last = page.isEmpty() ? null : page.get(page.size() - 1);
                Object lastId = last instanceof Map ? ((Map<?, ?>) last).get("id") : null;
                // Stop on has_more=false, an empty page, or a page whose last
                // item has no id (no cursor to continue from).
                more = res != null && Boolean.TRUE.equals(res.getBoolean("has_more"))
                        && lastId != null && !String.valueOf(lastId).equals(cursor);
                cursor = lastId == null ? null : String.valueOf(lastId);
            }
            return true;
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
