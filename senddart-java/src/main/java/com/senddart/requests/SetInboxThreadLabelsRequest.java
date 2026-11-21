package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code PUT /inboxes/:id/threads/:thread_id/labels}: the thread's
 * complete label set — an empty list clears every label.
 */
public final class SetInboxThreadLabelsRequest implements JsonPayload {
    private final Map<String, Object> body;

    private SetInboxThreadLabelsRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** REQUIRED. Ids of labels of this inbox; none clears the thread's labels. */
        public Builder labels(String... labelIds) { return labels(Arrays.asList(labelIds)); }
        public Builder labels(List<String> labelIds) { m.put("labels", new ArrayList<>(labelIds)); return this; }

        public SetInboxThreadLabelsRequest build() { return new SetInboxThreadLabelsRequest(new LinkedHashMap<>(m)); }
    }
}
