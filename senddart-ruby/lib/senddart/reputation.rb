# frozen_string_literal: true

module SendDart
  # What the account and each sending domain may send right now, why, and
  # what raises it.
  module Reputation
    # Known values of the string fields below (and of the same fields on
    # SendDart::Error#reputation). Not exhaustive: every one is a plain
    # String, so a value newer than this SDK reads through unchanged.
    STATUSES = %w[healthy watch throttled paused blocked].freeze
    CAUSES = %w[complaints bounces review].freeze
    LIFTED_BY = %w[next_stage window recovery review retry].freeze
    REASONS = %w[warming_up top_stage complaint_throttle bounce_throttle review_throttle
                 paused blocked platform_safety domain_unavailable duplicate_send].freeze

    class << self
      # GET /reputation (any key that can read) — the sending limits the send
      # gate applies right now: { "object" => "sending_capacity",
      # "account" => scope, "domains" => [scope, ...], "support_email" }.
      #
      # Each scope: "scope" ("account" | "domain"; a domain adds "domain_id",
      # "domain_name", "domain_key"), "status" (see STATUSES), "label",
      # "summary", "reason" (see REASONS, or nil), "cause" (see CAUSES, or
      # nil), "stage", "max_stage", "sending" (true/false), "hourly" and
      # "daily" windows ({ "limit", "used", "remaining", "resets_at" }; a
      # "limit" of nil means no limit), "next_stage" ({ "stage",
      # "hourly_limit", "daily_limit", "requires" => { "days_since_first_send",
      # "accepted_emails" }, "progress" => {...} } or nil), "lifted_by" (see
      # LIFTED_BY, or nil), "lifts_when" (or nil) and "first_send_at"
      # (ISO 8601, or nil). The same words as a refused send's
      # SendDart::Error#reputation.
      def get
        Client.request(:get, "/reputation")
      end
    end
  end
end
