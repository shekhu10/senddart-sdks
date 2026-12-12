<?php
// Generated from contracts/http-retry.json by scripts/generate-http-policy.mjs.
declare(strict_types=1);

namespace SendDart\Transport;

final class HttpPolicy
{
    public const TIMEOUT_FLOORS = [
        '~/emails/batch$~' => 120,
        '~/contacts/batch$~' => 120,
        '~/audiences/[^/]+/contacts/batch$~' => 120,
        '~/audiences/[^/]+/contacts/import-sheet$~' => 120,
        '~/audiences/[^/]+/contacts/import$~' => 300,
        '~/audiences/[^/]+/contacts/import/preview$~' => 300,
        '~/automations/[^/]+/ai$~' => 120,
        '~/segments/[^/]+/move$~' => 300,
    ];
    public const KEYED_SEND_PATH = '~^(?:/emails|/emails/batch|/emails/receiving/[^/]+/reply|/emails/receiving/[^/]+/forward|/campaigns|/campaigns/[^/]+/test|/campaigns/[^/]+/followups|/campaigns/[^/]+/send|/campaigns/[^/]+/continue|/events/send|/inboxes/[^/]+/drafts/[^/]+/send|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/reply|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/forward)$~D';
    public const MAX_BACKOFF_SECONDS = 30.0;
    public const PRE_APPLICATION_ERRORS = ["service_unavailable", "sending_service_unavailable", "sending_configuration_unavailable", "contacts_busy", "contacts_timeout"];
}
