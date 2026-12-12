package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/** Nested template reference on a send: select by {@code id} OR {@code alias}. */
public final class TemplateRef extends RequestBody {

    private TemplateRef(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final TemplateFields templateFields = new TemplateFields(m);
        private final EmailFields emailFields = new EmailFields(m);

        public Builder id(String id) { m.put("id", id); return this; }
        public Builder alias(String alias) { templateFields.alias(alias); return this; }

        public Builder variable(String key, Object value) { emailFields.variable(key, value); return this; }

        public Builder variables(Map<String, Object> variables) { emailFields.variables(variables); return this; }

        public TemplateRef build() { return new TemplateRef(m); }
    }
}
