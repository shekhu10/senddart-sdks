package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The inbox agent's tone, as a point on a pad: {@code length} 0 (concise) to
 * 100 (expanded) and {@code register} 0 (professional) to 100 (casual). Whole
 * numbers; set either or both.
 */
public final class InboxAgentTone implements JsonPayload {
    private final Map<String, Object> body;

    private InboxAgentTone(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder length(int length) { m.put("length", length); return this; }
        public Builder register(int register) { m.put("register", register); return this; }

        public InboxAgentTone build() { return new InboxAgentTone(new LinkedHashMap<>(m)); }
    }
}
