package com.senddart.requests;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /inboxes/:id/threads/:thread_id/emails/:email_id/forward}.
 * {@code to} is required. The original is quoted under your text and its
 * stored files are attached.
 */
public final class ForwardInboxThreadEmailRequest extends RequestBody {

    private ForwardInboxThreadEmailRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final InboxMessageFields inboxMessageFields = new InboxMessageFields(m);

        /** REQUIRED. */
        public Builder to(String... to) { return to(Arrays.asList(to)); }
        public Builder to(List<String> to) { inboxMessageFields.to(to); return this; }
        public Builder cc(String... cc) { return cc(Arrays.asList(cc)); }
        public Builder cc(List<String> cc) { inboxMessageFields.cc(cc); return this; }
        public Builder bcc(String... bcc) { return bcc(Arrays.asList(bcc)); }
        public Builder bcc(List<String> bcc) { inboxMessageFields.bcc(bcc); return this; }
        public Builder subject(String subject) { inboxMessageFields.subject(subject); return this; }
        public Builder html(String html) { inboxMessageFields.html(html); return this; }
        public Builder text(String text) { inboxMessageFields.text(text); return this; }
        /** Up to 20 extra files ({@code content} or {@code path}). */
        public Builder attachments(List<Attachment> attachments) { inboxMessageFields.attachments(attachments); return this; }

        public ForwardInboxThreadEmailRequest build() { return new ForwardInboxThreadEmailRequest(m); }
    }
}
