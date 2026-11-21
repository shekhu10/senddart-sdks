package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of {@code POST /inboxes}. Name the address either as a whole
 * {@link Builder#emailAddress(String)} (its domain must be one of yours) or as
 * {@link Builder#local(String)} + {@link Builder#domainId(String)}.
 *
 * <p>When the domain does not receive mail yet, {@code receiving} is required:
 * {@code "domain"} turns receiving on for the domain, {@code "forward"} gives
 * the inbox a SendDart forwarding address instead. Without it the API answers
 * {@code 422 validation_error} with {@code code: receiving_choice_required}
 * (read it with {@code e.get("code")}).
 */
public final class CreateInboxRequest implements JsonPayload {
    public static final String RECEIVING_DOMAIN = "domain";
    public static final String RECEIVING_FORWARD = "forward";

    private final Map<String, Object> body;

    private CreateInboxRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** The full address, e.g. {@code support@acme.com}. */
        public Builder emailAddress(String emailAddress) { m.put("email_address", emailAddress); return this; }
        /** The part before the {@code @}; use with {@link #domainId(String)}. */
        public Builder local(String local) { m.put("local", local); return this; }
        /** The sending domain the inbox lives on; use with {@link #local(String)}. */
        public Builder domainId(String domainId) { m.put("domain_id", domainId); return this; }
        /** Display name of the inbox in the dashboard. */
        public Builder name(String name) { m.put("name", name); return this; }
        /** Sender name on mail sent from the inbox. */
        public Builder fromName(String fromName) { m.put("from_name", fromName); return this; }
        /** {@link CreateInboxRequest#RECEIVING_DOMAIN} or {@link CreateInboxRequest#RECEIVING_FORWARD}. */
        public Builder receiving(String receiving) { m.put("receiving", receiving); return this; }

        public CreateInboxRequest build() { return new CreateInboxRequest(new LinkedHashMap<>(m)); }
    }
}
