package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Create a contact (DOMAIN-FIRST). Pass {@link Builder#domain(String)} to
 * create the contact in that sending domain's contact pool via the flat
 * {@code POST /contacts} API (where {@code domain} is REQUIRED — the same
 * address on two domains is two records with separate consent), or
 * {@link Builder#audienceId(String)} to target a specific audience via the
 * nested {@code POST /audiences/:id/contacts} API instead.
 */
public final class CreateContactRequest extends RequestBody {
    private final String domain;
    private final String audienceId;

    private CreateContactRequest(Map<String, Object> body, String domain, String audienceId) {
        super(body);
        this.domain = domain;
        this.audienceId = audienceId;
    }

    public static Builder builder() { return new Builder(); }

    public String getDomain() { return domain; }
    public String getAudienceId() { return audienceId; }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final ContactFields contactFields = new ContactFields(m);
        private String domain;
        private String audienceId;

        /** The sending domain whose contact pool the contact lands in (REQUIRED unless {@code audienceId} is set). */
        public Builder domain(String domain) { this.domain = domain; return this; }
        /** Target a specific audience via the nested API instead of {@code domain}. */
        public Builder audienceId(String audienceId) { this.audienceId = audienceId; return this; }
        public Builder email(String email) { contactFields.email(email); return this; }
        public Builder firstName(String firstName) { contactFields.firstName(firstName); return this; }
        public Builder lastName(String lastName) { contactFields.lastName(lastName); return this; }
        public Builder unsubscribed(boolean unsubscribed) { contactFields.unsubscribed(unsubscribed); return this; }

        /** Set one custom contact property value (string or number). */
        public Builder property(String key, Object value) { contactFields.property(key, value); return this; }

        public Builder properties(Map<String, Object> properties) { contactFields.properties(properties); return this; }

        public CreateContactRequest build() {
            return new CreateContactRequest(m, domain, audienceId);
        }
    }
}
