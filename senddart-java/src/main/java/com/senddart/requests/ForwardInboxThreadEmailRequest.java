package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /inboxes/:id/threads/:thread_id/emails/:email_id/forward}.
 * {@code to} is required. The original is quoted under your text and its
 * stored files are attached.
 */
public final class ForwardInboxThreadEmailRequest implements JsonPayload {
    private final Map<String, Object> body;

    private ForwardInboxThreadEmailRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** REQUIRED. */
        public Builder to(String... to) { return to(Arrays.asList(to)); }
        public Builder to(List<String> to) { m.put("to", new ArrayList<>(to)); return this; }
        public Builder cc(String... cc) { return cc(Arrays.asList(cc)); }
        public Builder cc(List<String> cc) { m.put("cc", new ArrayList<>(cc)); return this; }
        public Builder bcc(String... bcc) { return bcc(Arrays.asList(bcc)); }
        public Builder bcc(List<String> bcc) { m.put("bcc", new ArrayList<>(bcc)); return this; }
        public Builder subject(String subject) { m.put("subject", subject); return this; }
        public Builder html(String html) { m.put("html", html); return this; }
        public Builder text(String text) { m.put("text", text); return this; }
        /** Up to 20 extra files ({@code content} or {@code path}). */
        public Builder attachments(List<Attachment> attachments) { m.put("attachments", new ArrayList<>(attachments)); return this; }

        public ForwardInboxThreadEmailRequest build() { return new ForwardInboxThreadEmailRequest(new LinkedHashMap<>(m)); }
    }
}
