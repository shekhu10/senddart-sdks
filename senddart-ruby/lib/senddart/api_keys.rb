# frozen_string_literal: true

module SendDart
  # API keys. Creating, updating and revoking a key needs a FULL-ACCESS key
  # (or a signed-in dashboard session): a sending-only key is refused with
  # 401 `restricted_api_key`, so a leaked sending key cannot mint itself a
  # full-access one.
  module ApiKeys
    class << self
      # Create a key. POST /api-keys — params: { name: (required, at most 50
      # characters), permission: ("full_access" default | "sending_access"),
      # domain_id: / domain_ids: (a restriction, sending_access keys only) }.
      # Returns { "id", "object" => "api_key", "token" (the secret, shown
      # ONCE), "domain_id", "domain_ids" }.
      def create(params)
        Client.request(:post, "/api-keys", body: params)
      end

      # GET /api-keys — with no pagination params one page carries up to 1,000
      # non-revoked keys and `has_more` reports any truncation. `token` here is
      # the 8-character display prefix, never the secret. Each row also
      # carries "total_uses" (requests it has authenticated) and "created_by"
      # (the creator's email, or nil when not recorded).
      def list(params = {})
        Client.request(:get, "/api-keys", query: Client.pagination(params))
      end

      # Change name:, permission: (switching to full_access clears a domain
      # restriction) or domain_id: / domain_ids:. The secret never changes.
      # Returns the "api_key" row. PATCH /api-keys/:id
      def update(key_id, params)
        Client.request(:patch, "/api-keys/#{Client.path_escape(key_id)}", body: params)
      end

      # Revoke a key. Returns { "object" => "api_key", "id", "deleted" => true }.
      # DELETE /api-keys/:id
      def delete(key_id)
        Client.request(:delete, "/api-keys/#{Client.path_escape(key_id)}")
      end
    end
  end
end
