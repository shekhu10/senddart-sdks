package com.senddart.requests;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Body of {@code POST /inboxes/:id/threads/:thread_id/labels}: the label ids to add (at least one). */
public final class AddInboxThreadLabelsRequest extends RequestBody {

    private AddInboxThreadLabelsRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** REQUIRED. Ids of labels of this inbox. */
        public Builder labels(String... labelIds) { return labels(Arrays.asList(labelIds)); }
        public Builder labels(List<String> labelIds) { m.put("labels", new ArrayList<>(labelIds)); return this; }

        public AddInboxThreadLabelsRequest build() { return new AddInboxThreadLabelsRequest(m); }
    }
}
