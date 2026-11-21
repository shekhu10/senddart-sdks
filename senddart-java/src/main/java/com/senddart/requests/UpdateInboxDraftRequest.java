package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code PATCH /inboxes/:id/drafts/:draft_id}: any of {@code to},
 * {@code cc}, {@code bcc}, {@code subject}, {@code html}, {@code text} (at
 * least one). Recipients are checked when the draft is sent.
 */
public final class UpdateInboxDraftRequest implements JsonPayload {
    private final Map<String, Object> body;

    private UpdateInboxDraftRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder to(String... to) { return to(Arrays.asList(to)); }
        public Builder to(List<String> to) { m.put("to", new ArrayList<>(to)); return this; }
        public Builder cc(String... cc) { return cc(Arrays.asList(cc)); }
        public Builder cc(List<String> cc) { m.put("cc", new ArrayList<>(cc)); return this; }
        public Builder bcc(String... bcc) { return bcc(Arrays.asList(bcc)); }
        public Builder bcc(List<String> bcc) { m.put("bcc", new ArrayList<>(bcc)); return this; }
        public Builder subject(String subject) { m.put("subject", subject); return this; }
        public Builder html(String html) { m.put("html", html); return this; }
        public Builder text(String text) { m.put("text", text); return this; }

        public UpdateInboxDraftRequest build() { return new UpdateInboxDraftRequest(new LinkedHashMap<>(m)); }
    }
}
