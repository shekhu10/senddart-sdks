# frozen_string_literal: true
# Generated from contracts/http-retry.json by scripts/generate-http-policy.mjs.
module SendDart
  module HttpPolicy
    TIMEOUT_FLOORS = [
      [%r{/emails/batch\z}, 120],
      [%r{/contacts/batch\z}, 120],
      [%r{/audiences/[^/]+/contacts/batch\z}, 120],
      [%r{/audiences/[^/]+/contacts/import-sheet\z}, 120],
      [%r{/audiences/[^/]+/contacts/import\z}, 300],
      [%r{/audiences/[^/]+/contacts/import/preview\z}, 300],
      [%r{/automations/[^/]+/ai\z}, 120],
      [%r{/segments/[^/]+/move\z}, 300],
    ].freeze
    KEYED_SEND_PATH = Regexp.new('\A' + "(?:/emails|/emails/batch|/emails/receiving/[^/]+/reply|/emails/receiving/[^/]+/forward|/campaigns|/campaigns/[^/]+/test|/campaigns/[^/]+/followups|/campaigns/[^/]+/send|/campaigns/[^/]+/continue|/events/send|/inboxes/[^/]+/drafts/[^/]+/send|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/reply|/inboxes/[^/]+/threads/[^/]+/emails/[^/]+/forward)" + '\z')
    MAX_BACKOFF_SECONDS = 30.0
    PRE_APPLICATION_ERRORS = ["service_unavailable", "sending_service_unavailable", "sending_configuration_unavailable", "contacts_busy", "contacts_timeout"].freeze
  end
end
