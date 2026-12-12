package com.senddart.requests;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class AutomationFields extends RequestFields {

    AutomationFields(Map<String, Object> fields) { super(fields); }

    void name(String name) {
        values.put("name", name);
    }

    void domain(String domain) {
        values.put("domain", domain);
    }

    void trigger(String trigger) {
        values.put("trigger", trigger);
    }

    void triggerConfig(String at, String timezone) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("at", at);
        config.put("timezone", timezone);
        values.put("trigger_config", config);
    }

    void status(String status) {
        values.put("status", status);
    }

    void connection(AutomationConnection connection) {
        append("connections", connection);
    }

    void connections(List<AutomationConnection> connections) {
        values.put("connections", new ArrayList<>(connections));
    }

    void type(String type) {
        values.put("type", type);
    }

    void config(String key, Object value) {
        putEntry("config", key, value);
    }

    void config(Map<String, Object> config) {
        values.put("config", new LinkedHashMap<>(config));
    }
}
