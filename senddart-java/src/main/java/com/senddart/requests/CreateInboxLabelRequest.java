package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of {@code POST /inboxes/:id/labels}: {@code name} (required) and an
 * optional {@code color} — {@code gray} (the default), {@code red},
 * {@code orange}, {@code amber}, {@code green}, {@code teal}, {@code blue},
 * {@code violet} or {@code pink}.
 */
public final class CreateInboxLabelRequest implements JsonPayload {
    private final Map<String, Object> body;

    private CreateInboxLabelRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** REQUIRED. Unique within the inbox. */
        public Builder name(String name) { m.put("name", name); return this; }
        public Builder color(String color) { m.put("color", color); return this; }

        public CreateInboxLabelRequest build() { return new CreateInboxLabelRequest(new LinkedHashMap<>(m)); }
    }
}
