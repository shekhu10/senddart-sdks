package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/** Body of {@code PATCH /inboxes/:id/labels/:label_id}: {@code name} and/or {@code color}. */
public final class UpdateInboxLabelRequest extends RequestBody {

    private UpdateInboxLabelRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder name(String name) { m.put("name", name); return this; }
        /** See {@link CreateInboxLabelRequest} for the colours. */
        public Builder color(String color) { m.put("color", color); return this; }

        public UpdateInboxLabelRequest build() { return new UpdateInboxLabelRequest(m); }
    }
}
