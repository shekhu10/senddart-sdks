# frozen_string_literal: true

module SendDart
  # The addresses SendDart will not send to. A suppression is
  # { "object" => "suppression", "id" (a number as text), "email", "origin"
  # ("bounce" | "complaint" | "manual" | "unsubscribe"), "domain" (nil for an
  # account-wide row, else the sending domain), "created_at" }. Adding and
  # removing raise the `suppression.added` / `suppression.removed` webhooks.
  module Suppressions
    class << self
      # Suppress one address (origin "manual"): 201 when new, 200 with the
      # existing row when already listed. POST /suppressions — params: { email: }
      def create(params)
        Client.request(:post, "/suppressions", body: params)
      end

      # Newest first. Filters origin:, search:, created_after: /
      # created_before: (ISO 8601; malformed is a 422); paging limit: / after:
      # / before:. GET /suppressions
      def list(params = {})
        query = Client.pagination(params).merge(
          Client.filters(params, :origin, :search, :created_after, :created_before)
        )
        Client.request(:get, "/suppressions", query: query)
      end

      # By id or by address (the account-wide row first).
      # GET /suppressions/:id_or_email
      def get(id_or_email)
        Client.request(:get, "/suppressions/#{Client.path_escape(id_or_email)}")
      end

      # By address removes every row for it. Returns { "object" =>
      # "suppression", "id", "email", "deleted" => true }.
      # DELETE /suppressions/:id_or_email
      def delete(id_or_email)
        Client.request(:delete, "/suppressions/#{Client.path_escape(id_or_email)}")
      end

      # Up to 1,000 addresses. Returns { "object" => "list", "data" =>
      # [suppression], "skipped" => [{ "email", "reason" ("invalid" |
      # "duplicate" | "already_listed") }] }.
      # POST /suppressions/batch/add — params: { emails: [...] }
      def batch_add(params)
        Client.request(:post, "/suppressions/batch/add", body: params)
      end

      # Up to 1,000 ids and/or emails. Returns { "object" => "list", "data" =>
      # [removed suppression] }. POST /suppressions/batch/remove — params:
      # { ids: [...], emails: [...] }
      def batch_remove(params)
        Client.request(:post, "/suppressions/batch/remove", body: params)
      end
    end
  end
end
