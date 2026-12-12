package com.senddart.requests;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ordered JSON fields owned by a single request builder. */
class RequestFields {
    final Map<String, Object> values;

    RequestFields(Map<String, Object> values) { this.values = values; }

    @SuppressWarnings("unchecked")
    void putEntry(String field, String key, Object value) {
        Map<String, Object> entries = (Map<String, Object>) values.computeIfAbsent(field, unused -> new LinkedHashMap<>());
        entries.put(key, value);
    }

    @SuppressWarnings("unchecked")
    void append(String field, Object value) {
        List<Object> entries = (List<Object>) values.computeIfAbsent(field, unused -> new ArrayList<>());
        entries.add(value);
    }
}
