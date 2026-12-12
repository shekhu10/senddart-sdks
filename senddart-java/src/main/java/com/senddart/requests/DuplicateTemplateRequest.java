package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/** Body of {@code POST /templates/:id/duplicate}. */
public final class DuplicateTemplateRequest extends RequestBody {

    private DuplicateTemplateRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final TemplateFields templateFields = new TemplateFields(m);

        public Builder name(String name) { templateFields.name(name); return this; }
        public Builder alias(String alias) { templateFields.alias(alias); return this; }

        public DuplicateTemplateRequest build() { return new DuplicateTemplateRequest(m); }
    }
}
