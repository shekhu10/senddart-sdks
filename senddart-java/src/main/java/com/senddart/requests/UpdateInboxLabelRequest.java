package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Body of {@code PATCH /inboxes/:id/labels/:label_id}: {@code name} and/or {@code color}. */
public final class UpdateInboxLabelRequest implements JsonPayload {
    private final Map<String, Object> body;

    private UpdateInboxLabelRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder name(String name) { m.put("name", name); return this; }
        /** See {@link CreateInboxLabelRequest} for the colours. */
        public Builder color(String color) { m.put("color", color); return this; }

        public UpdateInboxLabelRequest build() { return new UpdateInboxLabelRequest(new LinkedHashMap<>(m)); }
    }
}
