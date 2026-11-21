package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /suppressions/batch/add}: up to 1,000 addresses. The
 * answer lists the rows added in {@code data} and, in {@code skipped}, every
 * address that was not with its {@code reason} ({@code invalid},
 * {@code duplicate} or {@code already_listed}).
 */
public final class BatchAddSuppressionsRequest implements JsonPayload {
    private final Map<String, Object> body;

    private BatchAddSuppressionsRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** REQUIRED. The addresses to suppress (at most 1,000). */
        public Builder emails(String... emails) { return emails(Arrays.asList(emails)); }
        public Builder emails(List<String> emails) { m.put("emails", new ArrayList<>(emails)); return this; }

        public BatchAddSuppressionsRequest build() { return new BatchAddSuppressionsRequest(new LinkedHashMap<>(m)); }
    }
}
