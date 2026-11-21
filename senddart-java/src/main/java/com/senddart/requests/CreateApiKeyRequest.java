package com.senddart.requests;

import com.senddart.json.JsonPayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Body of {@code POST /api-keys}. Needs a full-access key (or a dashboard
 * session); a sending-only key is refused with {@code 401 restricted_api_key}.
 * A domain restriction is valid only with {@code sending_access} — full access
 * always means every domain.
 */
public final class CreateApiKeyRequest implements JsonPayload {
    public static final String PERMISSION_FULL_ACCESS = "full_access";
    public static final String PERMISSION_SENDING_ACCESS = "sending_access";

    private final Map<String, Object> body;

    private CreateApiKeyRequest(Map<String, Object> body) { this.body = body; }

    public static Builder builder() { return new Builder(); }

    @Override
    public Map<String, Object> toMap() { return Collections.unmodifiableMap(body); }

    public static final class Builder {
        private final Map<String, Object> m = new LinkedHashMap<>();

        /** REQUIRED. A label for the key (omitting it is {@code 422 missing_required_field}). */
        public Builder name(String name) { m.put("name", name); return this; }
        /** {@code full_access} (the default) or {@code sending_access}. */
        public Builder permission(String permission) { m.put("permission", permission); return this; }
        /** Restrict a sending-access key to one domain. Send this or {@link #domainIds}, not both. */
        public Builder domainId(String domainId) { m.put("domain_id", domainId); return this; }
        /** Restrict a sending-access key to these domains. */
        public Builder domainIds(String... domainIds) { return domainIds(Arrays.asList(domainIds)); }
        public Builder domainIds(List<String> domainIds) { m.put("domain_ids", new ArrayList<>(domainIds)); return this; }

        public CreateApiKeyRequest build() { return new CreateApiKeyRequest(new LinkedHashMap<>(m)); }
    }
}
