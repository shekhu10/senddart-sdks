package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Body of {@code POST /templates}. */
public final class CreateTemplateRequest extends RequestBody {

    private CreateTemplateRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final TemplateFields fields = new TemplateFields(m);

        public Builder name(String name) { fields.name(name); return this; }
        /** Optional stable handle for sending by alias. */
        public Builder alias(String alias) { fields.alias(alias); return this; }
        public Builder subject(String subject) { fields.subject(subject); return this; }
        public Builder from(String from) { fields.from(from); return this; }
        public Builder replyTo(String... replyTo) { fields.replyTo(replyTo); return this; }
        public Builder html(String html) { fields.html(html); return this; }
        public Builder text(String text) { fields.text(text); return this; }

        public Builder variable(TemplateVariable variable) { fields.variable(variable); return this; }

        public Builder variables(List<TemplateVariable> variables) { fields.variables(variables); return this; }

        public CreateTemplateRequest build() { return new CreateTemplateRequest(m); }
    }
}
