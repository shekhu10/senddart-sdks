package com.senddart.requests;

import java.util.Arrays;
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
public final class CreateInboxDraftRequest extends RequestBody {
    public static final String MODE_COMPOSE = "compose";
    public static final String MODE_REPLY = "reply";
    public static final String MODE_REPLY_ALL = "reply_all";
    public static final String MODE_FORWARD = "forward";

    private CreateInboxDraftRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final InboxMessageFields inboxMessageFields = new InboxMessageFields(m);

        /** One of the {@code MODE_*} values. */
        public Builder mode(String mode) { m.put("mode", mode); return this; }
        /** The thread email being answered (every mode but compose). */
        public Builder emailId(String emailId) { m.put("email_id", emailId); return this; }
        public Builder to(String... to) { return to(Arrays.asList(to)); }
        public Builder to(List<String> to) { inboxMessageFields.to(to); return this; }
        public Builder cc(String... cc) { return cc(Arrays.asList(cc)); }
        public Builder cc(List<String> cc) { inboxMessageFields.cc(cc); return this; }
        public Builder bcc(String... bcc) { return bcc(Arrays.asList(bcc)); }
        public Builder bcc(List<String> bcc) { inboxMessageFields.bcc(bcc); return this; }
        public Builder subject(String subject) { inboxMessageFields.subject(subject); return this; }
        public Builder html(String html) { inboxMessageFields.html(html); return this; }
        public Builder text(String text) { inboxMessageFields.text(text); return this; }
        /** Up to 20 files, each {@code filename} + base64 {@code content} (+ optional {@code content_type}). */
        public Builder attachments(List<Attachment> attachments) { inboxMessageFields.attachments(attachments); return this; }

        public CreateInboxDraftRequest build() { return new CreateInboxDraftRequest(m); }
    }
}
