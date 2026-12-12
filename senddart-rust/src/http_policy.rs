// Generated from contracts/http-retry.json by scripts/generate-http-policy.mjs.
pub(crate) const TIMEOUT_FLOORS: &[(&str, u64)] = &[
    ("/emails/batch", 120),
    ("/contacts/batch", 120),
    ("/audiences/:id/contacts/batch", 120),
    ("/audiences/:id/contacts/import-sheet", 120),
    ("/audiences/:id/contacts/import", 300),
    ("/audiences/:id/contacts/import/preview", 300),
    ("/automations/:id/ai", 120),
    ("/segments/:id/move", 300),
];
pub(crate) const KEYED_POST_ROUTES: &[&str] = &[
    "/emails",
    "/emails/batch",
    "/emails/receiving/:id/reply",
    "/emails/receiving/:id/forward",
    "/campaigns",
    "/campaigns/:id/test",
    "/campaigns/:id/followups",
    "/campaigns/:id/send",
    "/campaigns/:id/continue",
    "/events/send",
    "/inboxes/:id/drafts/:id/send",
    "/inboxes/:id/threads/:id/emails/:id/reply",
    "/inboxes/:id/threads/:id/emails/:id/forward",
];
pub(crate) const MAX_BACKOFF_SECS: f64 = 30.0;
pub(crate) fn pre_application_error(name: Option<&str>) -> bool {
    matches!(
        name,
        Some(
            "service_unavailable"
                | "sending_service_unavailable"
                | "sending_configuration_unavailable"
                | "contacts_busy"
                | "contacts_timeout"
        )
    )
}
