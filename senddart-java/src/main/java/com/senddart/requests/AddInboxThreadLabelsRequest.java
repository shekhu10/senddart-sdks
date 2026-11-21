package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Body of {@code POST /inboxes/:id/threads/:thread_id/labels}: the label ids to add (at least one). */
public final class AddInboxThreadLabelsRequest implements JsonPayload {
    private final Map<String, Object> body;

    private AddInboxThreadLabelsRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** REQUIRED. Ids of labels of this inbox. */
        public Builder labels(String... labelIds) { return labels(Arrays.asList(labelIds)); }
        public Builder labels(List<String> labelIds) { m.put("labels", new ArrayList<>(labelIds)); return this; }

        public AddInboxThreadLabelsRequest build() { return new AddInboxThreadLabelsRequest(new LinkedHashMap<>(m)); }
    }
}
