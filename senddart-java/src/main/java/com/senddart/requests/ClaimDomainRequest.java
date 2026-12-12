package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/** Body of {@code POST /domains/claim} — claim a domain already verified elsewhere. */
public final class ClaimDomainRequest extends RequestBody {

    private ClaimDomainRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final DomainFields domainFields = new DomainFields(m);

        public Builder name(String name) { domainFields.name(name); return this; }
        public Builder region(String region) { domainFields.region(region); return this; }

        public ClaimDomainRequest build() { return new ClaimDomainRequest(m); }
    }
}
