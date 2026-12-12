package com.senddart.requests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class TemplateFields extends MessageFields {

    TemplateFields(Map<String, Object> fields) { super(fields); }

    void alias(String alias) {
        values.put("alias", alias);
    }

    void name(String name) {
        values.put("name", name);
    }

    void variable(TemplateVariable variable) {
        append("variables", variable);
    }

    void variables(List<TemplateVariable> variables) {
        values.put("variables", new ArrayList<>(variables));
    }
}
