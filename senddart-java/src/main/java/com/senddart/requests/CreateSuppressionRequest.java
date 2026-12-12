package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of {@code POST /suppressions}: one address to add to the account-wide
 * suppression list (origin {@code manual}). Adding an address that is already
 * listed is not an error — the API answers 200 with the row that is there
 * (201 when it was added).
 */
public final class CreateSuppressionRequest extends RequestBody {

    private CreateSuppressionRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** REQUIRED. The address to suppress; anything else is a {@code 422 validation_error}. */
        public Builder email(String email) { m.put("email", email); return this; }

        public CreateSuppressionRequest build() { return new CreateSuppressionRequest(m); }
    }
}
