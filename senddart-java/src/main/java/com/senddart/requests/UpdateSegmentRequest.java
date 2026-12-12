package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/** Body of {@code PATCH /segments/:id}. */
public final class UpdateSegmentRequest extends RequestBody {

    private UpdateSegmentRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder name(String name) { m.put("name", name); return this; }
        public Builder filter(SegmentFilter filter) { m.put("filter", filter); return this; }

        public UpdateSegmentRequest build() { return new UpdateSegmentRequest(m); }
    }
}
