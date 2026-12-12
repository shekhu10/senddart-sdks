package com.senddart.requests;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /emails} — a single transactional send.
 *
 * <pre>{@code
 * SendEmailRequest req = SendEmailRequest.builder()
 *     .from("Acme <hi@yourdomain.com>")
 *     .to("a@b.com")
 *     .subject("hello")
 *     .html("<p>hi</p>")
 *     .build();
 * senddart.emails().send(req);
 * }</pre>
 */
public final class SendEmailRequest extends RequestBody {

    private SendEmailRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final EmailFields emailFields = new EmailFields(m);

        public Builder from(String from) { emailFields.from(from); return this; }
        public Builder to(String... to) { emailFields.to(to); return this; }
        public Builder to(List<String> to) { emailFields.to(to); return this; }
        public Builder subject(String subject) { emailFields.subject(subject); return this; }
        public Builder cc(String... cc) { emailFields.cc(cc); return this; }
        public Builder bcc(String... bcc) { emailFields.bcc(bcc); return this; }
        public Builder replyTo(String... replyTo) { emailFields.replyTo(replyTo); return this; }
        /**
         * HTML body. Write ordinary links — every destination becomes a tracked
         * redirect at send time (when the sending domain has click tracking on):
         * anchor targets, markdown-style links, and bare URLs or domains in the
         * body text. Link text is preserved and opt-out links are never wrapped.
         * The content you send is stored and returned UNCHANGED — only the
         * delivered copy carries the tracking URL.
         */
        public Builder html(String html) { emailFields.html(html); return this; }
        /**
         * Plain-text body (the text/plain alternative). URLs in it are rewritten
         * to tracked redirects at send time under the same rule as html, so a
         * click counts whichever alternative the recipient's client renders.
         */
        public Builder text(String text) { emailFields.text(text); return this; }
        /** Inbox preview text (preheader), max 150 characters. */
        public Builder previewText(String previewText) { emailFields.previewText(previewText); return this; }

        /** Set a custom message header. */
        public Builder header(String name, String value) { emailFields.header(name, value); return this; }

        @SuppressWarnings("unchecked")
        public Builder attachment(Attachment attachment) {
            ((List<Object>) m.computeIfAbsent("attachments", k -> new ArrayList<>())).add(attachment);
            return this;
        }

        public Builder attachments(List<Attachment> attachments) {
            m.put("attachments", new ArrayList<>(attachments));
            return this;
        }

        /** ISO 8601 timestamp to schedule the send. */
        public Builder scheduledAt(String scheduledAt) { m.put("scheduled_at", scheduledAt); return this; }
        /** Drop recipients unsubscribed from this topic (topic gating). */
        public Builder topicId(String topicId) { emailFields.topicId(topicId); return this; }
        /** Send using a saved template; its subject/html/text fill any omitted field. */
        public Builder templateId(String templateId) { emailFields.templateId(templateId); return this; }
        /** Nested template reference — provide {@code template} OR {@code html}/{@code text}, not both. */
        public Builder template(TemplateRef template) { emailFields.template(template); return this; }

        /** Set one {{ placeholder }} variable value. */
        public Builder variable(String key, Object value) { emailFields.variable(key, value); return this; }

        public Builder variables(Map<String, Object> variables) { emailFields.variables(variables); return this; }

        public SendEmailRequest build() { return new SendEmailRequest(m); }
    }
}
