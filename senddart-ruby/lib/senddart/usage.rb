# frozen_string_literal: true

module SendDart
  # The account's usage meters and limits.
  module Usage
    class << self
      # GET /usage (any key that can read) — { "object" => "usage",
      # "transactional" => { "plan" => { "id", "name" }, "monthly" => { "used",
      # "limit", "received" }, "daily" => {...}, "webhook_endpoints" => {
      # "used", "limit" } | nil }, "marketing" => { "plan", "contacts", "segments",
      # "broadcasts" => "unlimited" }, "team" => { "ai_credits",
      # "automation_runs", "domains", "inboxes", "retention_days" } }.
      # A "limit" of nil means unlimited.
      def get
        Client.request(:get, "/usage")
      end
    end
  end
end
