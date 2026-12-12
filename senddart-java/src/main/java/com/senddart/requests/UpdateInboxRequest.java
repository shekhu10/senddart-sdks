package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/** Body of {@code PATCH /inboxes/:id}: {@code name}, {@code from_name} and/or {@code view_mode}. Send at least one. */
public final class UpdateInboxRequest extends RequestBody {

    private UpdateInboxRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder name(String name) { m.put("name", name); return this; }
        public Builder fromName(String fromName) { m.put("from_name", fromName); return this; }
        /** {@code list}, {@code grouped}, {@code board}, {@code swimlanes} or {@code cards}. */
        public Builder viewMode(String viewMode) { m.put("view_mode", viewMode); return this; }

        public UpdateInboxRequest build() { return new UpdateInboxRequest(m); }
    }
}
