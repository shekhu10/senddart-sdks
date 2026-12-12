package com.senddart.requests;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Body of {@code PATCH /domains/:id}. Every field is optional; an empty patch
 * is accepted as a no-op. The response is the slim
 * {@code { "object": "domain", "id": … }} ack, not the full domain.
 */
public final class UpdateDomainRequest extends RequestBody {

    private UpdateDomainRequest(Map<String, Object> body) { super(body); }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();
        private final DomainFields domainFields = new DomainFields(m);

        public Builder openTracking(boolean openTracking) { domainFields.openTracking(openTracking); return this; }
        public Builder clickTracking(boolean clickTracking) { domainFields.clickTracking(clickTracking); return this; }
        public Builder trackingSubdomain(String trackingSubdomain) { domainFields.trackingSubdomain(trackingSubdomain); return this; }
        /** MAIL FROM subdomain (Return-Path) — a single DNS label such as {@code send} or {@code mail}. */
        public Builder customReturnPath(String customReturnPath) { domainFields.customReturnPath(customReturnPath); return this; }
        /** Enable/disable the custom open/click tracking host for this domain. */
        public Builder customTracking(boolean customTracking) { domainFields.customTracking(customTracking); return this; }
        /** Outbound TLS policy: {@code opportunistic} or {@code enforced}. */
        public Builder tls(String tls) { domainFields.tls(tls); return this; }

        /** Enable/disable inbound receiving for this domain. */
        public Builder receiving(boolean enabled) { domainFields.receiving(enabled); return this; }

        public UpdateDomainRequest build() { return new UpdateDomainRequest(m); }
    }
}
