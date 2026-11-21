package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /suppressions/batch/remove}: suppression {@code ids},
 * {@code emails}, or both — at most 1,000 entries in total, at least one.
 * Removing by address removes every row for it (account-wide and per sending
 * domain). The answer lists the rows removed in {@code data}.
 */
public final class BatchRemoveSuppressionsRequest implements JsonPayload {
    private final Map<String, Object> body;

    private BatchRemoveSuppressionsRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** Suppression ids to remove. */
        public Builder ids(String... ids) { return ids(Arrays.asList(ids)); }
        public Builder ids(List<String> ids) { m.put("ids", new ArrayList<>(ids)); return this; }
        /** Addresses to remove. */
        public Builder emails(String... emails) { return emails(Arrays.asList(emails)); }
        public Builder emails(List<String> emails) { m.put("emails", new ArrayList<>(emails)); return this; }

        public BatchRemoveSuppressionsRequest build() { return new BatchRemoveSuppressionsRequest(new LinkedHashMap<>(m)); }
    }
}
