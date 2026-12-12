package com.senddart.requests;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

final class EmailFields extends MessageFields {

    EmailFields(Map<String, Object> fields) { super(fields); }

    void to(String... to) {
        values.put("to", Arrays.asList(to));
    }

    void cc(String... cc) {
        values.put("cc", Arrays.asList(cc));
    }

    void bcc(String... bcc) {
        values.put("bcc", Arrays.asList(bcc));
    }

    void previewText(String previewText) {
        values.put("preview_text", previewText);
    }

    void header(String name, String value) {
        putEntry("headers", name, value);
    }

    void topicId(String topicId) {
        values.put("topic_id", topicId);
    }

    void templateId(String templateId) {
        values.put("template_id", templateId);
    }

    void template(TemplateRef template) {
        values.put("template", template);
    }

    void variable(String key, Object value) {
        putEntry("variables", key, value);
    }

    void variables(Map<String, Object> variables) {
        values.put("variables", new LinkedHashMap<>(variables));
    }
}
