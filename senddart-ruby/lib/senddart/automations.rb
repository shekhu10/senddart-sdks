# frozen_string_literal: true

module SendDart
  # Automations are DOMAIN-FIRST: `domain` is required on create, and only
  # Events.send calls naming the same domain trigger them.
  module Automations
    class << self
      # POST /automations
      #   SendDart::Automations.create({ name: "Welcome series", domain: "yourdomain.com",
      #                                    trigger: "contact.created" })
      # The built-in "senddart:schedule" trigger fires once at
      # `trigger_config` ({ at: ISO 8601 instant, timezone: IANA name }),
      # enrolling every contact of the domain's pool — `trigger_config` is
      # required with that trigger and not accepted on any other.
      def create(params)
        Client.require_domain!(params, "Automations.create")
        Client.request(:post, "/automations", body: params)
      end

      # GET /automations/:id
      def get(automation_id)
        Client.request(:get, "/automations/#{Client.path_escape(automation_id)}")
      end

      # GET /automations — list rows also carry "runs" (the automation's run
      # count); a single get does not. "status" may also read "draining"
      # (being switched off while in-flight runs finish).
      def list(params = {})
        Client.request(:get, "/automations", query: Client.pagination(params))
      end

      # PATCH /automations/:id — params: { name:, status: "enabled"|"disabled", ... }
      # `trigger_config` ({ at:, timezone: }) updates the "senddart:schedule"
      # trigger's schedule (only valid on automations with that trigger).
      #
      # Enabling an automation whose contacts have been waiting more than an
      # hour answers 409 `waiting_enrollments` (not retried) — the error's
      # #waiting / #oldest say how many and since when. Repeat the call with
      # `on_waiting:` "resume" (run their next step now) or "skip_waiting"
      # (skip them; enable for new contacts only):
      #   Automations.update(id, { status: "enabled", on_waiting: "resume" })
      #
      # Enabling a "senddart:schedule" automation whose contact pool is larger
      # than the automation runs your plan has left answers 409
      # `insufficient_automation_runs` (not retried): e.body["contacts"] and
      # e.body["runs_left"] give the numbers. Upgrade, or repeat the call with
      # `allow_partial: true` to enable it anyway (contacts past the limit are
      # skipped when it fires):
      #   Automations.update(id, { status: "enabled", allow_partial: true })
      def update(automation_id, params)
        Client.request(:patch, "/automations/#{Client.path_escape(automation_id)}", body: params)
      end

      # Append a step. POST /automations/:id/steps — params: { type:, config:, key: }
      # The automation must be disabled first, and `type: "trigger"` is
      # rejected here (the trigger lives on the automation, not in `steps`).
      def add_step(automation_id, params)
        Client.request(:post, "/automations/#{Client.path_escape(automation_id)}/steps", body: params)
      end

      # Edit a step in place (automation must be disabled).
      # PATCH /automations/:id/steps/:step_id — params: { type:, config: }
      # `type` is REQUIRED: the server re-validates the whole step, so omitting
      # it is a validation_error naming the valid types. `config` REPLACES the
      # stored config wholesale (there is no merge) — resend every key you want
      # to keep. `key` is not accepted here; a step's graph key is create-only
      # (set on add_step), so delete and re-add a step to re-key it.
      def update_step(automation_id, step_id, params)
        Client.request(
          :patch,
          "/automations/#{Client.path_escape(automation_id)}/steps/#{Client.path_escape(step_id)}",
          body: params
        )
      end

      # Delete a step. DELETE /automations/:id/steps/:step_id
      def delete_step(automation_id, step_id)
        Client.request(:delete, "/automations/#{Client.path_escape(automation_id)}/steps/#{Client.path_escape(step_id)}")
      end

      # Build (or extend) the automation's steps from a prompt.
      # POST /automations/:id/ai — params: { prompt:, template_ids:, events:, attach: }
      # `prompt` is required and capped at 2000 characters. Without `attach` the
      # automation must have no steps yet; pass `attach` ({ from:, type:,
      # before: }) to append to an existing graph. The automation must be
      # stopped, and the route is limited to 20 requests per minute per account.
      def create_with_ai(automation_id, params)
        Client.request(:post, "/automations/#{Client.path_escape(automation_id)}/ai", body: params)
      end

      # List an automation's runs. `status` filters to specific run statuses
      # ("running", "completed", "failed", "skipped", "cancelled",
      # "quota_exceeded") and accepts an Array or a comma-separated String;
      # `created_after` / `created_before` (ISO 8601) bound the window. A bad
      # status or date is a 422. GET /automations/:id/runs
      def runs(automation_id, params = {})
        query = Client.pagination(params).merge(
          Client.list_filters(params, :status, :created_after, :created_before)
        )
        Client.request(:get, "/automations/#{Client.path_escape(automation_id)}/runs", query: query)
      end

      # Retrieve a single run with its step trace. GET /automations/:id/runs/:run_id
      def get_run(automation_id, run_id)
        Client.request(:get, "/automations/#{Client.path_escape(automation_id)}/runs/#{Client.path_escape(run_id)}")
      end

      # Stop one running run; the contact leaves the flow at the step it was
      # on. Returns { "object" => "automation_run", "id", "automation_id",
      # "status", "cancelled" } — "cancelled", or the run's own status with
      # "cancelled" => false when it had already finished.
      # POST /automations/:id/runs/:run_id/cancel
      def cancel_run(automation_id, run_id)
        Client.request(
          :post,
          "/automations/#{Client.path_escape(automation_id)}/runs/#{Client.path_escape(run_id)}/cancel"
        )
      end

      # Stop an automation — no new runs; in-progress runs finish. POST /automations/:id/stop
      def stop(automation_id)
        Client.request(:post, "/automations/#{Client.path_escape(automation_id)}/stop")
      end

      # DELETE /automations/:id
      def delete(automation_id)
        Client.request(:delete, "/automations/#{Client.path_escape(automation_id)}")
      end

      # Copy an automation with its steps. The copy starts `disabled`.
      # POST /automations/:id/duplicate — returns the full new automation.
      def duplicate(automation_id)
        Client.request(:post, "/automations/#{Client.path_escape(automation_id)}/duplicate")
      end
    end
  end
end
