package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code PATCH /api-keys/:id} — metadata only (the secret never
 * changes). Send at least one field. Absent fields stay as they are;
 * switching a key to {@code full_access} clears its domain restriction.
 * Needs a full-access key (a sending-only key gets {@code 401 restricted_api_key}).
 */
public final class UpdateApiKeyRequest implements JsonPayload {
    private final Map<String, Object> body;

    private UpdateApiKeyRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        public Builder name(String name) { m.put("name", name); return this; }
        /** {@code full_access} or {@code sending_access}. */
        public Builder permission(String permission) { m.put("permission", permission); return this; }
        /** Restrict a sending-access key to one domain. Send this or {@link #domainIds}, not both. */
        public Builder domainId(String domainId) { m.put("domain_id", domainId); return this; }
        /** Restrict a sending-access key to these domains. */
        public Builder domainIds(String... domainIds) { return domainIds(Arrays.asList(domainIds)); }
        public Builder domainIds(List<String> domainIds) { m.put("domain_ids", new ArrayList<>(domainIds)); return this; }
        /** Remove the domain restriction (sends {@code "domain_ids": null}). */
        public Builder clearDomainIds() { m.put("domain_ids", null); return this; }

        public UpdateApiKeyRequest build() { return new UpdateApiKeyRequest(new LinkedHashMap<>(m)); }
    }
}
