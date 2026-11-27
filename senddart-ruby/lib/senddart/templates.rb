# frozen_string_literal: true

module SendDart
  module Templates
    class << self
      # POST /templates — params: { name:, alias:, subject:, html:, text:, variables: [...] }
      def create(params)
        Client.request(:post, "/templates", body: params)
      end

      # GET /templates/:id (an alias works anywhere an id is accepted). Carries
      # "folder_id" and "created_by".
      def get(template_id)
        Client.request(:get, "/templates/#{Client.path_escape(template_id)}")
      end

      # GET /templates — paging plus folder_id: (a folder id, or "root" for
      # templates in no folder), search: (matches name, alias or subject; the
      # server keeps the first 200 characters) and status: ("draft" |
      # "published"; anything else is a 422 validation_error). The filters
      # combine; one left out is not sent. Rows carry "folder_id".
      def list(params = {})
        Client.request(:get, "/templates",
                       query: Client.pagination(params).merge(Client.filters(params, :folder_id, :search, :status)))
      end

      # PATCH /templates/:id
      def update(template_id, params)
        Client.request(:patch, "/templates/#{Client.path_escape(template_id)}", body: params)
      end

      # Duplicate a template. POST /templates/:id/duplicate — params: { name:, alias: }
      def duplicate(template_id, params = {})
        Client.request(:post, "/templates/#{Client.path_escape(template_id)}/duplicate", body: params)
      end

      # Publish a template (make its latest draft live). POST /templates/:id/publish
      def publish(template_id)
        Client.request(:post, "/templates/#{Client.path_escape(template_id)}/publish")
      end

      # DELETE /templates/:id
      def delete(template_id)
        Client.request(:delete, "/templates/#{Client.path_escape(template_id)}")
      end
    end
  end
end
