# frozen_string_literal: true

module SendDart
  # Campaigns are DOMAIN-FIRST: `domain` (required on create) picks the
  # contact pool the campaign targets; `from` may be any verified domain.
  module Campaigns
    class << self
      # POST /campaigns
      #   SendDart::Campaigns.create({ domain: "yourdomain.com", from: "you@yourdomain.com",
      #                                  subject: "Hello", html: "<p>Hi</p>", segment_id: "seg_1" })
      # Optional scheduling params: `schedule_timezone` (IANA zone the schedule +
      # daily batching are evaluated in, e.g. "America/New_York") and
      # `daily_batch_size` (max recipients per batch-day, 1-100000).
      # Pass { idempotency_key: "..." } as the second argument: a retried
      # create with the same key cannot create or send a second campaign.
      def create(params, options = {})
        Client.require_domain!(params, "Campaigns.create")
        Client.request(:post, "/campaigns", body: params, options: options)
      end

      # GET /campaigns/:id (carries "updated_at"). "followups" lists every
      # follow-up with its "mode": "manual" / "auto" ones were added with
      # create_followup and are the only ones get_followup, update_followup
      # and delete_followup can address; a "legacy" one was created inline
      # (the `followups` param of create/update) and answers 404 there —
      # replace those through `update(id, { followups: [...] })` instead.
      def get(campaign_id)
        Client.request(:get, "/campaigns/#{Client.path_escape(campaign_id)}")
      end

      # GET /campaigns (rows carry "updated_at")
      def list(params = {})
        Client.request(:get, "/campaigns", query: Client.pagination(params))
      end

      # PATCH /campaigns/:id. A `{ name: }`-only rename is accepted in any
      # status; every other change is draft-only. Accepts the create-side
      # fields plus `followups` (replace pending follow-ups, [] clears),
      # `list_to` (true/false), `unsubscribe_policy` ("account" | "domain" |
      # "ignore"), `schedule_timezone` (IANA zone; nil clears), and
      # `daily_batch_size` (1-100000; nil clears).
      def update(campaign_id, params)
        Client.request(:patch, "/campaigns/#{Client.path_escape(campaign_id)}", body: params)
      end

      # Send now, or schedule with { scheduled_at: "..." }. An optional
      # `schedule_timezone` (IANA name) is persisted onto the campaign so daily
      # batching evaluates batch-days in that zone. POST /campaigns/:id/send
      #
      # Pass `recipient_limit:` (an Integer, 1-100000) to send a manual batch:
      # only that many of the recipients not mailed yet, now or at
      # `scheduled_at`. Repeat it to work through the audience batch by batch
      # (a `sent` campaign accepts another batch; `batches` shows the history).
      # Not available on A/B or recurring campaigns.
      #   SendDart::Campaigns.send(id, { recipient_limit: 500 })
      #
      # Returns { "id" } — plus, as the API reports them, "status" ("queued",
      # or "scheduled" for a future `scheduled_at`), "scheduled_at" (nil unless
      # scheduled) and "recipients" (how many this send covers), and for a
      # manual batch "batch_id" and "selected_count". Read the extras with
      # `result["status"]` etc.; a key the server did not send is absent.
      #
      # Pass { idempotency_key: "..." } as the third argument: a retried send
      # with the same key and params gets the first answer back, so it cannot
      # send the NEXT batch. Without a key, read `batches` after a timeout
      # before calling again.
      def send(campaign_id, params = {}, options = {})
        Client.request(:post, "/campaigns/#{Client.path_escape(campaign_id)}/send", body: params, options: options)
      end

      # Stop a campaign's remaining work. Accepted on `scheduled`, `recurring`,
      # `paused` and `queued`; anything else is a validation_error.
      # `scheduled`/`recurring`/`paused` return to `draft` (editable, re-sendable);
      # a `queued` campaign already fanning out becomes the TERMINAL `canceled`,
      # which can never be edited, re-sent or deleted. Copies already handed to
      # the mail service cannot be recalled; what stops is every remaining
      # recipient (for a staggered campaign, every future batch-day).
      # Read the returned `status` to see which happened.
      # POST /campaigns/:id/cancel
      def cancel(campaign_id)
        Client.request(:post, "/campaigns/#{Client.path_escape(campaign_id)}/cancel")
      end

      # Per-campaign analytics (counts, engagement rates, top links). GET /campaigns/:id/stats
      def stats(campaign_id)
        Client.request(:get, "/campaigns/#{Client.path_escape(campaign_id)}/stats")
      end

      # Who opened, clicked and replied, contact by contact. Each list is
      # capped at 500 rows and there is no pagination.
      # GET /campaigns/:id/engagement
      def engagement(campaign_id)
        Client.request(:get, "/campaigns/#{Client.path_escape(campaign_id)}/engagement")
      end

      # A/B winner evaluation for an A/B campaign. GET /campaigns/:id/ab
      def ab(campaign_id)
        Client.request(:get, "/campaigns/#{Client.path_escape(campaign_id)}/ab")
      end

      # DELETE /campaigns/:id
      def delete(campaign_id)
        Client.request(:delete, "/campaigns/#{Client.path_escape(campaign_id)}")
      end

      # Copy any campaign (whatever its status) into a new DRAFT, follow-up
      # rules included. POST /campaigns/:id/duplicate
      # Returns { "object" => "campaign", "id", "name" }.
      def duplicate(campaign_id)
        Client.request(:post, "/campaigns/#{Client.path_escape(campaign_id)}/duplicate")
      end

      # Send the campaign to 1-5 addresses to check it in a real inbox.
      # POST /campaigns/:id/test (send scope) — params: { to: } (an Array, or
      # one String; a comma-separated String is accepted). The subject gets a
      # "[Test] " prefix, merge tags render sample/fallback values, and the
      # campaign's status is unchanged. Pass { idempotency_key: "..." } as the
      # third argument so a double submit cannot send twice.
      # Returns { "object" => "email", "id", "to" => [...] }.
      def test(campaign_id, params, options = {})
        Client.request(:post, "/campaigns/#{Client.path_escape(campaign_id)}/test", body: params, options: options)
      end

      # Save the campaign's content as a new DRAFT template (422
      # validation_error when the campaign has no content).
      # POST /campaigns/:id/template — returns { "object" => "template", "id", "name" }.
      def save_as_template(campaign_id)
        Client.request(:post, "/campaigns/#{Client.path_escape(campaign_id)}/template")
      end

      # Resume a campaign the server `paused` (reputation or limit pause) once
      # its checks pass. POST /campaigns/:id/continue (send scope)
      # Returns { "id", "status" => "queued", "remaining" => Integer }. A 409
      # validation_error means it is not paused, changed, or has nothing left;
      # a 429 carries daily_quota_exceeded / plan-limit / reputation names.
      # (`continue` is a Ruby keyword, hence the name.) Pass
      # { idempotency_key: "..." } as the second argument: a retry with the
      # same key gets the first answer back instead of resuming twice.
      def continue_sending(campaign_id, options = {})
        Client.request(:post, "/campaigns/#{Client.path_escape(campaign_id)}/continue", options: options)
      end

      # Recipients of this campaign that are now bounced.
      # GET /campaigns/:id/bounced-contacts — { "count", "sample" (up to 25
      # emails), "version" (64-hex) }. Pass `version` to remove_bounced_contacts.
      def bounced_contacts(campaign_id)
        Client.request(:get, "/campaigns/#{Client.path_escape(campaign_id)}/bounced-contacts")
      end

      # Remove the bounced contacts counted by bounced_contacts.
      # POST /campaigns/:id/bounced-contacts — params: { version: } (from
      # bounced_contacts). Returns { "removed" => Integer }. A 409
      # validation_error means the list changed since — fetch it again.
      def remove_bounced_contacts(campaign_id, params)
        Client.request(:post, "/campaigns/#{Client.path_escape(campaign_id)}/bounced-contacts", body: params)
      end

      # Batch-by-batch send history. GET /campaigns/:id/batches
      # Returns { "remaining_count", "current_batch_id", "can_send",
      # "history_complete", "in_progress", "data" => [{ "id",
      # "requested_count", "selected_count", "created_at", "attempted_count",
      # "sent_count", "failed_count" }] } — newest first, at most 100, and NOT
      # a paginated list (no "object"/"has_more").
      def batches(campaign_id)
        Client.request(:get, "/campaigns/#{Client.path_escape(campaign_id)}/batches")
      end

      # Add a follow-up to a `sending`/`sent` campaign (at most 5 active).
      # These follow-ups ("mode" "manual" or "auto") are the ones the
      # get/update/delete_followup methods address; a follow-up created inline
      # with the campaign ("mode" "legacy") is not — see `get`.
      # POST /campaigns/:id/followups (write + send scope) — params:
      #   { condition: "delivered" | "opened" | "clicked" | "replied",
      #     delay_days: 0-7, delay_hours: 0-23, html: "...",
      #     subject: "..." (omit or "" to reuse the campaign's),
      #     auto_followup: true | false }
      # Returns { "object" => "campaign_followup", "id", "recipients" }.
      # Pass { idempotency_key: "..." } as the third argument: a retried
      # create with the same key cannot create or send a second follow-up.
      def create_followup(campaign_id, params, options = {})
        Client.request(:post, "/campaigns/#{Client.path_escape(campaign_id)}/followups", body: params, options: options)
      end

      # GET /campaigns/:id/followups/:followup_id — the follow-up with its
      # "condition", "delay_days", "delay_hours", "subject", "html", "status",
      # "mode" ("manual" | "auto"), "run_at", "sent_count", "active" and
      # "delivery_counts" ({ "pending", "sending", "sent", "failed", "canceled" }).
      # A 404 `not_found` for an id taken from Campaigns.get means that
      # follow-up is a "legacy" (inline) one — see `get`.
      def get_followup(campaign_id, followup_id)
        Client.request(:get, "/campaigns/#{Client.path_escape(campaign_id)}/followups/#{Client.path_escape(followup_id)}")
      end

      # Replace a follow-up. PATCH /campaigns/:id/followups/:followup_id
      # Takes the FULL create_followup params again (validated the same way)
      # plus optional `resend_previously_sent: true`.
      # Returns { "object" => "campaign_followup", "id", "recipients" }.
      def update_followup(campaign_id, followup_id, params)
        Client.request(
          :patch,
          "/campaigns/#{Client.path_escape(campaign_id)}/followups/#{Client.path_escape(followup_id)}",
          body: params
        )
      end

      # One page of the people the campaign went to, optionally only one
      # outcome. GET /campaigns/:id/recipients — params: { type: ("delivered",
      # "opened", "clicked", "bounced", "complained", "failed", "suppressed"),
      # limit: (1-100, 20), after: (the last row's "id") }. Rows: { "object" =>
      # "campaign_recipient", "id", "email", "contact_id", "status",
      # "sent_at", "opened_at", "clicked_at", "open_count", "click_count" }.
      # Marketing analytics: paid marketing plans only.
      def recipients(campaign_id, params = {})
        query = Client.filters(params, :type, :limit, :after)
        Client.request(:get, "/campaigns/#{Client.path_escape(campaign_id)}/recipients", query: query)
      end

      # Every tracked link with its click total, most-clicked first:
      # { "object" => "list", "data" => [{ "object" => "campaign_link", "url",
      # "clicks" }] }. GET /campaigns/:id/clicked-links — params: { limit:
      # (1-100, 50) }. Marketing analytics: paid marketing plans only.
      def clicked_links(campaign_id, params = {})
        query = Client.filters(params, :limit)
        Client.request(:get, "/campaigns/#{Client.path_escape(campaign_id)}/clicked-links", query: query)
      end

      # Cancel a follow-up (it is not hard-deleted).
      # DELETE /campaigns/:id/followups/:followup_id
      # Returns { "object" => "campaign_followup", "id", "canceled" => true }.
      def delete_followup(campaign_id, followup_id)
        Client.request(:delete, "/campaigns/#{Client.path_escape(campaign_id)}/followups/#{Client.path_escape(followup_id)}")
      end

      # Send a "failed" follow-up again, once its "failure_reason" is fixed, to
      # the recipients it has not reached (nobody gets it twice). Works for
      # inline and managed follow-ups; write + send scope.
      # POST /campaigns/:id/followups/:followup_id/retry
      # Returns { "object" => "campaign_followup", "id", "status" } ("scheduled",
      # or "active" for an automatic one). 409 `validation_error` when it is not
      # failed, nothing is left, or the campaign can no longer send follow-ups;
      # 422 when the From domain is not verified or it needs opens with open
      # tracking off. Takes no idempotency key: after a timeout, check `get`
      # before calling again.
      def retry_followup(campaign_id, followup_id)
        Client.request(:post, "/campaigns/#{Client.path_escape(campaign_id)}/followups/#{Client.path_escape(followup_id)}/retry")
      end
    end
  end
end
