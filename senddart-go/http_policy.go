// Generated from contracts/http-retry.json by scripts/generate-http-policy.mjs.
package senddart

import (
	"regexp"
	"time"
)

var timeoutFloors = []struct {
	path  *regexp.Regexp
	floor time.Duration
}{
	{regexp.MustCompile("/emails/batch$"), 120 * time.Second},
	{regexp.MustCompile("/contacts/batch$"), 120 * time.Second},
	{regexp.MustCompile("/audiences/[^/]+/contacts/batch$"), 120 * time.Second},
	{regexp.MustCompile("/audiences/[^/]+/contacts/import-sheet$"), 120 * time.Second},
	{regexp.MustCompile("/audiences/[^/]+/contacts/import$"), 300 * time.Second},
	{regexp.MustCompile("/audiences/[^/]+/contacts/import/preview$"), 300 * time.Second},
	{regexp.MustCompile("/automations/[^/]+/ai$"), 120 * time.Second},
	{regexp.MustCompile("/segments/[^/]+/move$"), 300 * time.Second},
}

var idempotentSendPath = regexp.MustCompile("^(?:/emails|/emails/batch|/emails/receiving/[^/]+/reply|/emails/receiving/[^/]+/forward|/campaigns|/campaigns/[^/]+/test|/campaigns/[^/]+/followups|/campaigns/[^/]+/send|/campaigns/[^/]+/continue|/events/send|/inboxes/[^/]+/drafts/[^/]+/send|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/reply|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/forward)$")

const maxBackoff = 30 * time.Second

func preApplicationError(name string) bool {
	switch name {
	case "service_unavailable", "sending_service_unavailable", "sending_configuration_unavailable", "contacts_busy", "contacts_timeout":
		return true
	}
	return false
}
