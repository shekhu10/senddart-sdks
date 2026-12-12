package com.senddart.requests;

import com.senddart.json.JsonPayload;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Snapshot a builder's ordered body while preserving the values' existing wire types. */
abstract class RequestBody implements JsonPayload {
    private final Map<String, Object> body;

    RequestBody(Map<String, Object> fields) {
        this.body = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    @Override
    public Map<String, Object> toMap() {
        return body;
    }
}
