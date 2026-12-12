package com.senddart.requests;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /inboxes/:id/threads/:thread_id/emails/:email_id/reply}.
 * {@code html} or {@code text} (or an attachment) is required. The reply goes
 * to the sender — everyone with {@code reply_all} — unless {@code to} is
 * given, and is threaded with {@code In-Reply-To} / {@code References}.
 */
public final class ReplyInboxThreadEmailRequest extends RequestBody {

    private ReplyInboxThreadEmailRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final InboxMessageFields inboxMessageFields = new InboxMessageFields(m);

        public Builder html(String html) { inboxMessageFields.html(html); return this; }
        public Builder text(String text) { inboxMessageFields.text(text); return this; }
        /** Override the recipients (default: the sender of the message answered). */
        public Builder to(String... to) { return to(Arrays.asList(to)); }
        public Builder to(List<String> to) { inboxMessageFields.to(to); return this; }
        public Builder cc(String... cc) { return cc(Arrays.asList(cc)); }
        public Builder cc(List<String> cc) { inboxMessageFields.cc(cc); return this; }
        public Builder bcc(String... bcc) { return bcc(Arrays.asList(bcc)); }
        public Builder bcc(List<String> bcc) { inboxMessageFields.bcc(bcc); return this; }
        public Builder subject(String subject) { inboxMessageFields.subject(subject); return this; }
        /** Reply to everyone on the message, not just its sender. */
        public Builder replyAll(boolean replyAll) { m.put("reply_all", replyAll); return this; }
        /** Up to 20 files ({@code content} or {@code path}), as on {@code POST /emails}. */
        public Builder attachments(List<Attachment> attachments) { inboxMessageFields.attachments(attachments); return this; }

        public ReplyInboxThreadEmailRequest build() { return new ReplyInboxThreadEmailRequest(m); }
    }
}
