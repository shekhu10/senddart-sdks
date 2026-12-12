// Generated from contracts/http-retry.json by scripts/generate-http-policy.mjs.
export const TIMEOUT_FLOORS_MS: ReadonlyArray<readonly [RegExp, number]> = [
  [new RegExp('^/emails/batch$'), 120000],
  [new RegExp('^/contacts/batch$'), 120000],
  [new RegExp('^/audiences/[^/]+/contacts/batch$'), 120000],
  [new RegExp('^/audiences/[^/]+/contacts/import-sheet$'), 120000],
  [new RegExp('^/audiences/[^/]+/contacts/import$'), 300000],
  [new RegExp('^/audiences/[^/]+/contacts/import/preview$'), 300000],
  [new RegExp('^/automations/[^/]+/ai$'), 120000],
  [new RegExp('^/segments/[^/]+/move$'), 300000],
];
export const KEYED_SEND_PATH = new RegExp("^(?:/emails|/emails/batch|/emails/receiving/[^/]+/reply|/emails/receiving/[^/]+/forward|/campaigns|/campaigns/[^/]+/test|/campaigns/[^/]+/followups|/campaigns/[^/]+/send|/campaigns/[^/]+/continue|/events/send|/inboxes/[^/]+/drafts/[^/]+/send|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/reply|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/forward)$");
export const MAX_RETRY_WAIT_MS = 30000;
export const PRE_APPLICATION_ERRORS = new Set(["service_unavailable", "sending_service_unavailable", "sending_configuration_unavailable", "contacts_busy", "contacts_timeout"]);
