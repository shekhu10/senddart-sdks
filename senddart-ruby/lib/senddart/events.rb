# frozen_string_literal: true

module SendDart
  # Custom events that automations trigger on. Events are DOMAIN-FIRST:
  # `domain` is required on send, and only that domain's automations fire.
  module Events
    class << self
      # Send a custom event. POST /events/send
      #   SendDart::Events.send({ event: "signup.completed", domain: "yourdomain.com",
      #                             email: "user@example.com", payload: { plan: "pro" } })
      # Identify the contact by `contact_id` OR `email`. Event names cannot
      # start with the reserved "senddart:" prefix.
      #
      # Returns { "object" => "event", "id", "event", "contact_id", "enrolled",
      # "run_limit_reached" }. The event is always recorded (and wakes the
      # contact's runs already waiting for it); "run_limit_reached" => true
      # means the plan's automation-run limit kept the contact out of at least
      # one NEW enrolment. That is no longer a 429.
      #
      # NOTE: `Idempotency-Key` is honoured by the sends (POST /emails,
      # POST /emails/batch, received-email reply/forward, campaign test sends,
      # inbox reply/forward/draft send) and by campaign / follow-up create.
      # An `idempotency_key` passed here is still forwarded, but the server
      # ignores it, so a retry ingests a SECOND event and can enroll the contact
      # twice — de-duplicate on your side instead.
      def send(params, options = {})
        Client.require_domain!(params, "Events.send")
        Client.request(:post, "/events/send", body: params, options: options)
      end

      # Create a custom-event definition (name + optional payload schema).
      # Schema values are one of "string", "number", "boolean", "date".
      # POST /events
      #   SendDart::Events.create({ name: "signup.completed", schema: { plan: "string" } })
      #
      # NOTE: `options[:idempotency_key]` carries no guarantee here — see
      # `send`. A duplicate event name is already a 422 validation_error.
      def create(params, options = {})
        Client.request(:post, "/events", body: params, options: options)
      end

      # Update a definition's payload schema. PATCH /events/:id
      # The event NAME is immutable (automations reference it) — passing `name`
      # is a 422; pass `schema: nil` to clear the schema.
      #   SendDart::Events.update("evt_1", { schema: { plan: "string" } })
      def update(event_id, params)
        Client.request(:patch, "/events/#{Client.path_escape(event_id)}", body: params)
      end

      # One custom-event definition by its id OR its name: { "object" =>
      # "event", "id", "name", "schema", "created_at", "updated_at" }.
      # GET /events/:id
      def get(event_id)
        Client.request(:get, "/events/#{Client.path_escape(event_id)}")
      end

      # List custom-event definitions. GET /events
      def list(params = {})
        Client.request(:get, "/events", query: Client.pagination(params))
      end

      # Delete a custom-event definition. DELETE /events/:id
      def delete(event_id)
        Client.request(:delete, "/events/#{Client.path_escape(event_id)}")
      end
    end
  end
end
