// Generated from contracts/http-retry.json by scripts/generate-http-policy.mjs.
package com.senddart.http;

import java.util.Arrays;
import java.util.List;

final class HttpPolicy {
    static final java.util.Map<java.util.regex.Pattern, java.time.Duration> TIMEOUT_FLOORS = java.util.Map.ofEntries(
        java.util.Map.entry(java.util.regex.Pattern.compile(".*/emails/batch"), java.time.Duration.ofSeconds(120)),
        java.util.Map.entry(java.util.regex.Pattern.compile(".*/contacts/batch"), java.time.Duration.ofSeconds(120)),
        java.util.Map.entry(java.util.regex.Pattern.compile(".*/audiences/[^/]+/contacts/batch"), java.time.Duration.ofSeconds(120)),
        java.util.Map.entry(java.util.regex.Pattern.compile(".*/audiences/[^/]+/contacts/import-sheet"), java.time.Duration.ofSeconds(120)),
        java.util.Map.entry(java.util.regex.Pattern.compile(".*/audiences/[^/]+/contacts/import"), java.time.Duration.ofSeconds(300)),
        java.util.Map.entry(java.util.regex.Pattern.compile(".*/audiences/[^/]+/contacts/import/preview"), java.time.Duration.ofSeconds(300)),
        java.util.Map.entry(java.util.regex.Pattern.compile(".*/automations/[^/]+/ai"), java.time.Duration.ofSeconds(120)),
        java.util.Map.entry(java.util.regex.Pattern.compile(".*/segments/[^/]+/move"), java.time.Duration.ofSeconds(300))
    );
    static final java.util.regex.Pattern KEYED_SEND_PATH = java.util.regex.Pattern.compile("^(?:/emails|/emails/batch|/emails/receiving/[^/]+/reply|/emails/receiving/[^/]+/forward|/campaigns|/campaigns/[^/]+/test|/campaigns/[^/]+/followups|/campaigns/[^/]+/send|/campaigns/[^/]+/continue|/events/send|/inboxes/[^/]+/drafts/[^/]+/send|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/reply|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/forward)$");
    private HttpPolicy() {}
    static final long MAX_BACKOFF_MS = 30000L;
    static final List<String> PRE_APPLICATION_ERRORS = java.util.Collections.unmodifiableList(Arrays.asList("service_unavailable", "sending_service_unavailable", "sending_configuration_unavailable", "contacts_busy", "contacts_timeout"));
}
