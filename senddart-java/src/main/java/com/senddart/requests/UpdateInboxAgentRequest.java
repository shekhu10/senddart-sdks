package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code PATCH /inboxes/:id/agent}: {@code instructions},
 * {@code actions} and/or {@code tone} (at least one). These are settings only —
 * nothing acts on them by itself. Actions are any of {@code draft_reply},
 * {@code apply_label}, {@code assign}, {@code archive}, {@code mark_spam},
 * {@code forward}; a bad value is a {@code 422 validation_error}.
 */
public final class UpdateInboxAgentRequest implements JsonPayload {
    private final Map<String, Object> body;

    private UpdateInboxAgentRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder instructions(String instructions) { m.put("instructions", instructions); return this; }
        /** The actions the agent may take (replaces the whole list). */
        public Builder actions(String... actions) { return actions(Arrays.asList(actions)); }
        public Builder actions(List<String> actions) { m.put("actions", new ArrayList<>(actions)); return this; }
        public Builder tone(InboxAgentTone tone) { m.put("tone", tone); return this; }

        public UpdateInboxAgentRequest build() { return new UpdateInboxAgentRequest(new LinkedHashMap<>(m)); }
    }
}
