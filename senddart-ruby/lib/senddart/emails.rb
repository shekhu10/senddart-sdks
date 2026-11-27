# frozen_string_literal: true

module SendDart
  # Send and inspect emails. Inbound mail lives under SendDart::Emails::Receiving.
  module Emails
    class << self
      # Send a single email. POST /emails
      #   SendDart::Emails.send({ from: "...", to: ["..."], subject: "...", html: "..." })
      #
      # Write ordinary links. Anchors, markdown links and bare URLs/domains in
      # BOTH the :html and :text bodies are converted to tracked redirects at
      # send time (when the sending domain has click tracking on), so a click is
      # recorded whichever alternative the recipient's mail client renders.
      # Opt-out links are never wrapped, and the content you send is stored and
      # returned UNCHANGED — only the delivered copy carries the tracking URL.
      # Pass { idempotency_key: "order-123" } as the second argument to retry safely.
      def send(params, options = {})
        Client.request(:post, "/emails", body: params, options: options)
      end

      # Send up to 100 emails in one request. POST /emails/batch (alias of Batch.send).
      # Batch items reject `attachments` and `scheduled_at` — send those
      # individually via Emails.send.
      #
      # A batch is served one of two ways, chosen by SIZE alone, and BOTH are
      # successes — branch on the result, never on "nothing was raised":
      #  - 1-40 emails are sent INLINE (HTTP 200). The result has NO "queued"
      #    key at all — absent, never false. Every id in result["data"] has
      #    already been handed to the mail service.
      #  - 41-100 emails are QUEUED for the worker (HTTP 202). The result then
      #    also carries "queued" => true and "queued_count" (the number of
      #    "data" rows). The ids are real, but the emails are still
      #    "scheduled" and NOTHING has been transmitted yet; the worker sends
      #    them on its next tick. Test it with `result["queued"] == true`.
      # A batch carrying an @test.senddart.com simulator recipient (in to, cc
      # or bcc) stays inline at any size.
      #
      # Returns { "data" => [{ "id" }, ...] }, plus "queued" and
      # "queued_count" when queued. An inline batch that left some emails out
      # (they could not be mailed at all) still answers 200: "data" holds the
      # ones sent, in request order, and "errors" => [{ "index", "name",
      # "message" }] the rest. A batch that fails part way raises
      # SendDart::Error with #sent, #sent_count, #failed_index and #errors. Pass { idempotency_key: "..." } as the
      # second argument to retry safely. The request is given at least 120 s
      # to answer (see SendDart::Client::TIMEOUT_FLOORS).
      def batch(payloads, options = {})
        Client.request(:post, "/emails/batch", body: payloads, options: options)
      end

      # List sent emails (trimmed list items) — cursor pagination plus optional
      # server-side filters: `campaign_id`, `automation_id`, `source`
      # ("individual" for all one-off sends with no campaign/automation origin,
      # "api" for one-off sends made with an API key — which also covers mail
      # sent before the send origin was recorded — or "dashboard" for one-off
      # mail composed in the dashboard: the composer and inbox replies/forwards;
      # honoured only when neither `campaign_id` nor `automation_id` is
      # supplied), `domain_id`, `status` (matched case-insensitively
      # against the row's `last_event`), `folder` (one of "outbox", "sent",
      # "scheduled" or "failed" — any other value is rejected with a 422) and
      # `search` (recipients, subject and sender). `q` is the server's alias
      # for `search`, honoured only when `search` is absent.
      # Also: `engagement` ("delivered", "opened", "clicked", "replied",
      # "bounced" or "complained"), `campaign_scope` ("direct" — one-off sends
      # only, no campaign mail), and `created_after` / `created_before` (ISO
      # 8601 date-times such as "2026-01-31T00:00:00Z"; after must be earlier
      # than before, and a malformed value is a 422). They are `created_*`
      # because `after`/`before` are the pagination cursors.
      # `statuses` (an Array or comma list of bounced, canceled, clicked,
      # complained, delivered, delivery_delayed, failed, opened, queued,
      # replied, scheduled, sent, suppressed — merged with `status`; an unknown
      # one is a 422), `api_key_id` (the key that sent it) and `query` (alias
      # of `search`) narrow it further. GET /emails
      def list(params = {})
        query = Client.pagination(params).merge(
          Client.list_filters(params, :campaign_id, :automation_id, :source, :domain_id, :status, :statuses,
                              :api_key_id, :search, :query, :q, :folder, :engagement, :campaign_scope,
                              :created_after, :created_before)
        )
        Client.request(:get, "/emails", query: query)
      end

      # Per-source send metrics, one row per origin. `kind` is "campaign",
      # "automation", "api" (one-off API-key sends, including mail sent before
      # the send origin was recorded) or "individual" (dashboard-composed
      # one-offs); `id`, `name`, `subject` and `status` are null for both the
      # "api" and "individual" rows. Not paginated. GET /emails/sources
      def sources
        Client.request(:get, "/emails/sources")
      end

      # What happened to the account's email over a window of UTC days.
      # GET /emails/metrics — params: { start_date:, end_date: (YYYY-MM-DD;
      # default the last 7 days, at most 92), dimensions: (Array or comma list
      # of "period", "domain", "campaign"), domain_id:, campaign_id: (Array or
      # comma list) }. Returns { "object" => "list", "start_date", "end_date",
      # "dimensions", "data" => [{ "period"?, "domain_id"?, "campaign_id"?,
      # "sent", "delivered", "delivery_delayed", "opened", "clicked",
      # "bounced", "complained", "failed" }] }.
      def metrics(params = {})
        query = Client.list_filters(params, :start_date, :end_date, :dimensions, :domain_id, :campaign_id,
                                    :broadcast_id)
        Client.request(:get, "/emails/metrics", query: query)
      end

      # Create a public, read-only link to one sent email, valid 48 hours (a
      # new link revokes the previous one; the URL is only in this answer).
      # Needs write access. Returns { "object" => "email_share", "email_id",
      # "url", "expires_at" }. POST /emails/:id/share
      def share(email_id)
        Client.request(:post, "/emails/#{Client.path_escape(email_id)}/share")
      end

      # Retrieve a sent email and its events. GET /emails/:id
      def get(email_id)
        Client.request(:get, "/emails/#{Client.path_escape(email_id)}")
      end

      # List a sent email's attachments. GET /emails/:id/attachments
      def list_attachments(email_id)
        Client.request(:get, "/emails/#{Client.path_escape(email_id)}/attachments")
      end

      # Retrieve one attachment's metadata. GET /emails/:id/attachments/:attachment_id
      def get_attachment(email_id, attachment_id)
        Client.request(:get, "/emails/#{Client.path_escape(email_id)}/attachments/#{Client.path_escape(attachment_id)}")
      end

      # Reschedule a scheduled email. PATCH /emails/:id
      #   SendDart::Emails.update("email_id", { scheduled_at: "2026-08-01T09:00:00Z" })
      def update(email_id, params)
        Client.request(:patch, "/emails/#{Client.path_escape(email_id)}", body: params)
      end

      # Cancel a scheduled email. POST /emails/:id/cancel
      def cancel(email_id)
        Client.request(:post, "/emails/#{Client.path_escape(email_id)}/cancel")
      end
    end

    # Inbound (received) email.
    module Receiving
      class << self
        # List received emails — cursor pagination plus optional filters:
        # `received_for` (only messages received for that address), `search`
        # (or its alias `query`) and `created_after` / `created_before` (ISO
        # 8601; a malformed date is a 422).
        # With no `limit` and no cursor the endpoint returns up to 1000 rows in
        # one response; pass `limit` to get normal 1-100 pages.
        # GET /emails/receiving
        def list(params = {})
          query = Client.pagination(params).merge(
            Client.filters(params, :received_for, :search, :query, :created_after, :created_before)
          )
          Client.request(:get, "/emails/receiving", query: query)
        end

        # Per-address inbound stats (totals, replies, last received).
        # Not paginated. GET /emails/receiving/addresses
        def list_addresses
          Client.request(:get, "/emails/receiving/addresses")
        end

        # Retrieve a received email. GET /emails/receiving/:id
        def get(email_id)
          Client.request(:get, "/emails/receiving/#{Client.path_escape(email_id)}")
        end

        # Mark a received email read or unread (write scope).
        # PATCH /emails/receiving/:id — params: { read: true | false }
        # Returns the full received email, including "read" and "read_at".
        def update(email_id, params)
          Client.request(:patch, "/emails/receiving/#{Client.path_escape(email_id)}", body: params)
        end

        # List a received email's attachments. With no `limit` and no `after`
        # one page carries up to 1,000 of them and `has_more` reports any
        # truncation; supplying either paginates normally.
        # GET /emails/receiving/:id/attachments
        def list_attachments(email_id, params = {})
          Client.request(
            :get,
            "/emails/receiving/#{Client.path_escape(email_id)}/attachments",
            query: Client.pagination(params)
          )
        end

        # Download one attachment as raw bytes (binary String).
        # GET /emails/receiving/:id/attachments/:attachment_id
        def get_attachment(email_id, attachment_id)
          Client.request(
            :get,
            "/emails/receiving/#{Client.path_escape(email_id)}/attachments/#{Client.path_escape(attachment_id)}",
            raw: true
          )
        end

        # Download the original RFC822/MIME message as raw bytes (binary String).
        # GET /emails/receiving/:id/raw
        def get_raw(email_id)
          Client.request(:get, "/emails/receiving/#{Client.path_escape(email_id)}/raw", raw: true)
        end

        # Forward a received email. Needs a full-access key (a sending-only key
        # is a 401 restricted_api_key). Returns { "object" => "email", "id" },
        # plus "skipped_attachments" (the original files that could not be
        # attached, by name) when there were any.
        # POST /emails/receiving/:id/forward
        #   Receiving.forward(id, { from: "you@yourdomain.com", to: "team@you.com" })
        def forward(email_id, params, options = {})
          Client.request(:post, "/emails/receiving/#{Client.path_escape(email_id)}/forward", body: params, options: options)
        end

        # Reply to a received email's sender, threaded into the conversation.
        # Needs a full-access key (a sending-only key is a 401
        # restricted_api_key). POST /emails/receiving/:id/reply
        def reply(email_id, params, options = {})
          Client.request(:post, "/emails/receiving/#{Client.path_escape(email_id)}/reply", body: params, options: options)
        end

        # Delete a received email. DELETE /emails/receiving/:id
        def delete(email_id)
          Client.request(:delete, "/emails/receiving/#{Client.path_escape(email_id)}")
        end
      end
    end
  end

  # Batch send — SendDart::Batch.send([...]). POST /emails/batch
  # Batch items reject `attachments` and `scheduled_at` — send those
  # individually via SendDart::Emails.send.
  #
  # Up to 40 emails are sent inline (HTTP 200, no "queued" key in the result);
  # 41-100 are QUEUED for the worker (HTTP 202): the result then carries
  # "queued" => true and "queued_count", and nothing has been transmitted yet.
  # Both are successes — check `result["queued"] == true` before treating the
  # emails as sent. Details on SendDart::Emails.batch.
  module Batch
    class << self
      def send(payloads, options = {})
        Client.request(:post, "/emails/batch", body: payloads, options: options)
      end
    end
  end
end
