package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A single email in a batch send ({@code POST /emails/batch}). Identical to
 * {@link SendEmailRequest} minus {@code attachments} and {@code scheduled_at}
 * — the batch endpoint rejects both per item; send those individually via
 * {@code POST /emails}.
 */
public final class BatchEmailRequest extends RequestBody {

    private BatchEmailRequest(Map<String, Object> body) { super(body); }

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
         * HTML body. Ordinary links become tracked redirects at send time; so do
         * URLs in the {@code text} body. Your stored content is never modified.
         */
        public Builder html(String html) { emailFields.html(html); return this; }
        public Builder text(String text) { emailFields.text(text); return this; }
        /** Inbox preview text (preheader), max 150 characters. */
        public Builder previewText(String previewText) { emailFields.previewText(previewText); return this; }

        /** Set a custom message header. */
        public Builder header(String name, String value) { emailFields.header(name, value); return this; }

        /** Drop recipients unsubscribed from this topic (topic gating). */
        public Builder topicId(String topicId) { emailFields.topicId(topicId); return this; }
        /** Send using a saved template; its subject/html/text fill any omitted field. */
        public Builder templateId(String templateId) { emailFields.templateId(templateId); return this; }
        /** Nested template reference — provide {@code template} OR {@code html}/{@code text}, not both. */
        public Builder template(TemplateRef template) { emailFields.template(template); return this; }

        /** Set one {{ placeholder }} variable value. */
        public Builder variable(String key, Object value) { emailFields.variable(key, value); return this; }

        public Builder variables(Map<String, Object> variables) { emailFields.variables(variables); return this; }

        public BatchEmailRequest build() { return new BatchEmailRequest(m); }
    }
}
