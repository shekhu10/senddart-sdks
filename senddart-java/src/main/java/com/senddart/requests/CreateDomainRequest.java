package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/** Body of {@code POST /domains}. */
public final class CreateDomainRequest extends RequestBody {

    private CreateDomainRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final DomainFields domainFields = new DomainFields(m);

        public Builder name(String name) { domainFields.name(name); return this; }
        public Builder region(String region) { domainFields.region(region); return this; }
        /** MAIL FROM subdomain (Return-Path); defaults to {@code send}. */
        public Builder customReturnPath(String customReturnPath) { domainFields.customReturnPath(customReturnPath); return this; }
        public Builder openTracking(boolean openTracking) { domainFields.openTracking(openTracking); return this; }
        public Builder clickTracking(boolean clickTracking) { domainFields.clickTracking(clickTracking); return this; }
        /** Serve open/click tracking from the domain's own host instead of the shared one. */
        public Builder customTracking(boolean customTracking) { domainFields.customTracking(customTracking); return this; }
        /** Custom tracking host label, e.g. {@code email} → email.&lt;domain&gt;. */
        public Builder trackingSubdomain(String trackingSubdomain) { domainFields.trackingSubdomain(trackingSubdomain); return this; }
        /** Outbound TLS policy: {@code opportunistic} or {@code enforced}. */
        public Builder tls(String tls) { domainFields.tls(tls); return this; }

        /** Enable/disable inbound receiving for this domain. */
        public Builder receiving(boolean enabled) { domainFields.receiving(enabled); return this; }

        public CreateDomainRequest build() { return new CreateDomainRequest(m); }
    }
}
