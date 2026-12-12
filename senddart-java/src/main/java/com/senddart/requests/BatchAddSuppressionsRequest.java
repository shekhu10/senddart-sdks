package com.senddart.requests;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /suppressions/batch/add}: up to 1,000 addresses. The
 * answer lists the rows added in {@code data} and, in {@code skipped}, every
 * address that was not with its {@code reason} ({@code invalid},
 * {@code duplicate} or {@code already_listed}).
 */
public final class BatchAddSuppressionsRequest extends RequestBody {

    private BatchAddSuppressionsRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final SuppressionFields suppressionFields = new SuppressionFields(m);

        /** REQUIRED. The addresses to suppress (at most 1,000). */
        public Builder emails(String... emails) { return emails(Arrays.asList(emails)); }
        public Builder emails(List<String> emails) { suppressionFields.emails(emails); return this; }

        public BatchAddSuppressionsRequest build() { return new BatchAddSuppressionsRequest(m); }
    }
}
