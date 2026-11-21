# frozen_string_literal: true

module SendDart
  # The account that owns the API key.
  module Account
    class << self
      # GET /user (read scope) — { "id" => Integer, "email", "plan" (the
      # effective plan, so a lapsed paid plan reads as its fallback),
      # "stored_plan", "plan_expires_at" (String|nil), "account_status"
      # ("active" | "suspended" | "closed"), "timezone_name" (String|nil),
      # "timezone_offset" (Integer|nil), "created_at" }.
      #   SendDart::Account.get["plan"] # => "pro"
      def get
        Client.request(:get, "/user")
      end
    end
  end
end
