# frozen_string_literal: true

module SendDart
  # Segments are DOMAIN-FIRST: `domain` is required on create and list. Names
  # are unique within a domain (reusable across domains); every domain also
  # carries an auto-created "General" (all contacts) segment.
  module Segments
    class << self
      # POST /segments
      #   SendDart::Segments.create({ domain: "yourdomain.com", name: "VIP",
      #                                 filter: { status: "subscribed" } })
      def create(params)
        Client.require_domain!(params, "Segments.create")
        Client.request(:post, "/segments", body: params)
      end

      # GET /segments/:id
      def get(segment_id)
        Client.request(:get, "/segments/#{Client.path_escape(segment_id)}")
      end

      # List a domain's segments (`domain` required). GET /segments?domain=
      def list(params)
        domain = Client.require_domain!(params, "Segments.list")
        Client.request(:get, "/segments", query: { domain: domain }.merge(Client.pagination(params)))
      end

      # Preview the contacts a segment currently resolves to (filter matches
      # plus explicit memberships). With no pagination params the response is
      # capped at 1,000 contacts and sets `has_more` — a segment can hold far
      # more than that, so page with `limit` + `after` to read all of it.
      # GET /segments/:id/contacts
      def contacts(segment_id, params = {})
        Client.request(
          :get,
          "/segments/#{Client.path_escape(segment_id)}/contacts",
          query: Client.pagination(params)
        )
      end

      # PATCH /segments/:id
      def update(segment_id, params)
        Client.request(:patch, "/segments/#{Client.path_escape(segment_id)}", body: params)
      end

      # DELETE /segments/:id
      def delete(segment_id)
        Client.request(:delete, "/segments/#{Client.path_escape(segment_id)}")
      end

      # Move one contact, or every contact, from this segment to another.
      # POST /segments/:id/move — params: { destination_id:, contact_id: } or
      # { destination_id:, all: true } (exactly one of the two), plus optional
      # `preview: true` (count only, nothing moves) and `expected_count:` (the
      # count you previewed; a mismatch is a 409, as is a source that changed).
      # Returns { "source_id", "destination_id", "source_name",
      # "destination_name", "count", "preview", "moved" }. A 422
      # validation_error covers bad input or incompatible segment rules; a 503
      # application_error means the segment is busy — try again shortly.
      #   Segments.move("seg_1", { destination_id: "seg_2", all: true, preview: true })
      def move(segment_id, params)
        Client.request(:post, "/segments/#{Client.path_escape(segment_id)}/move", body: params)
      end
    end
  end
end
