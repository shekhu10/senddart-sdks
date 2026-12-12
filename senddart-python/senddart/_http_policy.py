# Generated from contracts/http-retry.json by scripts/generate-http-policy.mjs.
import re

TIMEOUT_FLOORS = (
    (re.compile(r"^/emails/batch$"), 120.0),
    (re.compile(r"^/contacts/batch$"), 120.0),
    (re.compile(r"^/audiences/[^/]+/contacts/batch$"), 120.0),
    (re.compile(r"^/audiences/[^/]+/contacts/import-sheet$"), 120.0),
    (re.compile(r"^/audiences/[^/]+/contacts/import$"), 300.0),
    (re.compile(r"^/audiences/[^/]+/contacts/import/preview$"), 300.0),
    (re.compile(r"^/automations/[^/]+/ai$"), 120.0),
    (re.compile(r"^/segments/[^/]+/move$"), 300.0),
)
KEYED_SEND_PATH = re.compile("^(?:/emails|/emails/batch|/emails/receiving/[^/]+/reply|/emails/receiving/[^/]+/forward|/campaigns|/campaigns/[^/]+/test|/campaigns/[^/]+/followups|/campaigns/[^/]+/send|/campaigns/[^/]+/continue|/events/send|/inboxes/[^/]+/drafts/[^/]+/send|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/reply|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/forward)$")
MAX_RETRY_WAIT = 30.0
PRE_APPLICATION_ERRORS = ("service_unavailable", "sending_service_unavailable", "sending_configuration_unavailable", "contacts_busy", "contacts_timeout",)
