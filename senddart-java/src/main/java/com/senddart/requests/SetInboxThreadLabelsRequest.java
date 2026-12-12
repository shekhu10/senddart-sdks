package com.senddart.requests;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code PUT /inboxes/:id/threads/:thread_id/labels}: the thread's
 * complete label set — an empty list clears every label.
 */
public final class SetInboxThreadLabelsRequest extends RequestBody {

    private SetInboxThreadLabelsRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** REQUIRED. Ids of labels of this inbox; none clears the thread's labels. */
        public Builder labels(String... labelIds) { return labels(Arrays.asList(labelIds)); }
        public Builder labels(List<String> labelIds) { m.put("labels", new ArrayList<>(labelIds)); return this; }

        public SetInboxThreadLabelsRequest build() { return new SetInboxThreadLabelsRequest(m); }
    }
}
