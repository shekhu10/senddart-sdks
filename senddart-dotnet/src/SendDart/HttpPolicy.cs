// Generated from contracts/http-retry.json by scripts/generate-http-policy.mjs.
namespace SendDart;

internal static class HttpPolicy
{
    internal static readonly (System.Text.RegularExpressions.Regex Route, TimeSpan Floor)[] TimeoutFloors =
    {
        (new(@"/emails/batch$"), TimeSpan.FromSeconds(120)),
        (new(@"/contacts/batch$"), TimeSpan.FromSeconds(120)),
        (new(@"/audiences/[^/]+/contacts/batch$"), TimeSpan.FromSeconds(120)),
        (new(@"/audiences/[^/]+/contacts/import-sheet$"), TimeSpan.FromSeconds(120)),
        (new(@"/audiences/[^/]+/contacts/import$"), TimeSpan.FromSeconds(300)),
        (new(@"/audiences/[^/]+/contacts/import/preview$"), TimeSpan.FromSeconds(300)),
        (new(@"/automations/[^/]+/ai$"), TimeSpan.FromSeconds(120)),
        (new(@"/segments/[^/]+/move$"), TimeSpan.FromSeconds(300)),
    };
    internal static readonly System.Text.RegularExpressions.Regex KeyedSendPath = new("^(?:/emails|/emails/batch|/emails/receiving/[^/]+/reply|/emails/receiving/[^/]+/forward|/campaigns|/campaigns/[^/]+/test|/campaigns/[^/]+/followups|/campaigns/[^/]+/send|/campaigns/[^/]+/continue|/events/send|/inboxes/[^/]+/drafts/[^/]+/send|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/reply|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/forward)$", System.Text.RegularExpressions.RegexOptions.CultureInvariant);
    internal const int MaxWaitSeconds = 30;
    internal static bool IsPreApplicationError(string? name) => name is "service_unavailable" or "sending_service_unavailable" or "sending_configuration_unavailable" or "contacts_busy" or "contacts_timeout";
}
