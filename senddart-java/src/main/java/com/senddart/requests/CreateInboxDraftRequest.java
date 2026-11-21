package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /inboxes/:id/drafts}. {@code mode} is {@code compose}
 * (the default), {@code reply}, {@code reply_all} or {@code forward}; every
 * mode but {@code compose} needs {@code email_id} — the thread email being
 * answered. A message has at most one open answer: asking again returns that
 * draft. Attachments take {@code content} (base64), never {@code path}.
 */
public final class CreateInboxDraftRequest implements JsonPayload {
    public static final String MODE_COMPOSE = "compose";
    public static final String MODE_REPLY = "reply";
    public static final String MODE_REPLY_ALL = "reply_all";
    public static final String MODE_FORWARD = "forward";

    private final Map<String, Object> body;

    private CreateInboxDraftRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** One of the {@code MODE_*} values. */
        public Builder mode(String mode) { m.put("mode", mode); return this; }
        /** The thread email being answered (every mode but compose). */
        public Builder emailId(String emailId) { m.put("email_id", emailId); return this; }
        public Builder to(String... to) { return to(Arrays.asList(to)); }
        public Builder to(List<String> to) { m.put("to", new ArrayList<>(to)); return this; }
        public Builder cc(String... cc) { return cc(Arrays.asList(cc)); }
        public Builder cc(List<String> cc) { m.put("cc", new ArrayList<>(cc)); return this; }
        public Builder bcc(String... bcc) { return bcc(Arrays.asList(bcc)); }
        public Builder bcc(List<String> bcc) { m.put("bcc", new ArrayList<>(bcc)); return this; }
        public Builder subject(String subject) { m.put("subject", subject); return this; }
        public Builder html(String html) { m.put("html", html); return this; }
        public Builder text(String text) { m.put("text", text); return this; }
        /** Up to 20 files, each {@code filename} + base64 {@code content} (+ optional {@code content_type}). */
        public Builder attachments(List<Attachment> attachments) { m.put("attachments", new ArrayList<>(attachments)); return this; }

        public CreateInboxDraftRequest build() { return new CreateInboxDraftRequest(new LinkedHashMap<>(m)); }
    }
}
