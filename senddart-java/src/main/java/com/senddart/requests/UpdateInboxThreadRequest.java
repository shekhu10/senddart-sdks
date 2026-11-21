package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of {@code PATCH /inboxes/:id/threads/:thread_id}: move it to a
 * {@code folder} ({@code inbox}, {@code archive}, {@code spam},
 * {@code trash}), mark it {@code read}, and/or set its {@code assignee} (a
 * teammate's address, or {@link Builder#unassign()}). Labels have their own
 * calls ({@code addLabels} / {@code setLabels} / {@code removeLabel}).
 */
public final class UpdateInboxThreadRequest implements JsonPayload {
    private final Map<String, Object> body;

    private UpdateInboxThreadRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder folder(String folder) { m.put("folder", folder); return this; }
        /** {@code true} marks it read, {@code false} unread. */
        public Builder read(boolean read) { m.put("read", read); return this; }
        /** A teammate's address (an active member of the workspace). */
        public Builder assignee(String assignee) { m.put("assignee", assignee); return this; }
        /** Clear the assignee (sends {@code "assignee": null}). */
        public Builder unassign() { m.put("assignee", null); return this; }

        public UpdateInboxThreadRequest build() { return new UpdateInboxThreadRequest(new LinkedHashMap<>(m)); }
    }
}
