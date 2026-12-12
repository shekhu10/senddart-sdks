package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of {@code POST /events} — a custom-event definition (name + optional
 * flat payload schema). The name cannot start with the reserved
 * {@code senddart:} prefix.
 */
public final class CreateEventRequest extends RequestBody {

    private CreateEventRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder name(String name) { m.put("name", name); return this; }

        /** Add one schema field; {@code type} is 'string' | 'number' | 'boolean' | 'date'. */
        @SuppressWarnings("unchecked")
        public Builder schema(String key, String type) {
            ((Map<String, Object>) m.computeIfAbsent("schema", k -> new LinkedHashMap<String, Object>()))
                    .put(key, type);
            return this;
        }

        public Builder schema(Map<String, String> schema) {
            m.put("schema", new LinkedHashMap<>(schema));
            return this;
        }

        public CreateEventRequest build() { return new CreateEventRequest(m); }
    }
}
