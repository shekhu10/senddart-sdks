package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of {@code POST /segments/:id/move}: move one contact
 * ({@link Builder#contactId(String)}) or every member ({@link Builder#all()})
 * from this segment to {@code destination_id}. Exactly one of the two is
 * required — {@link Builder#build()} throws {@link IllegalStateException}
 * otherwise.
 */
public final class SegmentMoveRequest implements JsonPayload {
    private final Map<String, Object> body;

    private SegmentMoveRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** Required. The segment the contacts move to. */
        public Builder destinationId(String destinationId) { m.put("destination_id", destinationId); return this; }
        /** Move just this contact. */
        public Builder contactId(String contactId) { m.put("contact_id", contactId); return this; }
        /** Move every contact the segment currently holds. */
        public Builder all() { m.put("all", true); return this; }
        /** {@code true} only counts what would move ({@code moved} stays 0). */
        public Builder preview(boolean preview) { m.put("preview", preview); return this; }
        /**
         * The {@code count} a preview reported; the move answers 409 if the
         * segment changed since, instead of moving a different set.
         */
        public Builder expectedCount(int expectedCount) { m.put("expected_count", expectedCount); return this; }

        public SegmentMoveRequest build() {
            boolean one = m.containsKey("contact_id");
            boolean all = Boolean.TRUE.equals(m.get("all"));
            if (one == all) {
                throw new IllegalStateException("SegmentMoveRequest: set exactly one of contactId(...) or all().");
            }
            return new SegmentMoveRequest(new LinkedHashMap<>(m));
        }
    }
}
