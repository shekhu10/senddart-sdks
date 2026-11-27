# frozen_string_literal: true

require "test_helper"

# Route-level sweep of the remaining resources: audiences, contact properties,
# topics, templates, automations, events, api keys, logs, polls.
class ResourcesTest < Minitest::Test
  include ClientStubHelper

  def test_audiences
    SendDart::Audiences.create({ name: "Newsletter" })
    assert_request :post, "/audiences"

    SendDart::Audiences.get("aud_1")
    assert_request :get, "/audiences/aud_1"

    SendDart::Audiences.list({ limit: 3 })
    assert_request :get, "/audiences?limit=3"

    SendDart::Audiences.update("aud_1", { name: "Weekly" })
    assert_request :patch, "/audiences/aud_1"

    SendDart::Audiences.import_sheet("aud_1", { url: "https://docs.google.com/x", segment_name: "June" })
    assert_request :post, "/audiences/aud_1/contacts/import-sheet"
    assert_equal "June", last_body["segment_name"]

    SendDart::Audiences.delete("aud_1")
    assert_request :delete, "/audiences/aud_1"
  end

  def test_contact_properties
    SendDart::ContactProperties.create({ key: "plan", type: "string", fallback_value: "free" })
    assert_request :post, "/contact-properties"
    assert_equal "plan", last_body["key"]

    SendDart::ContactProperties.get("prop_1")
    assert_request :get, "/contact-properties/prop_1"

    SendDart::ContactProperties.list
    assert_request :get, "/contact-properties"

    SendDart::ContactProperties.update("prop_1", { fallback_value: "pro" })
    assert_request :patch, "/contact-properties/prop_1"

    SendDart::ContactProperties.delete("prop_1")
    assert_request :delete, "/contact-properties/prop_1"
  end

  def test_topics_domain_required
    assert_raises(ArgumentError) { SendDart::Topics.create({ name: "Updates" }) }
    assert_raises(ArgumentError) { SendDart::Topics.list({}) }

    SendDart::Topics.create({ domain: "yourdomain.com", name: "Updates", default_subscription: "opt_in" })
    assert_request :post, "/topics"
    assert_equal "yourdomain.com", last_body["domain"]

    SendDart::Topics.list({ domain: "yourdomain.com", limit: 50 })
    assert_request :get, "/topics?domain=yourdomain.com&limit=50"

    SendDart::Topics.get("top_1")
    assert_request :get, "/topics/top_1"

    SendDart::Topics.update("top_1", { description: "News" })
    assert_request :patch, "/topics/top_1"

    SendDart::Topics.delete("top_1")
    assert_request :delete, "/topics/top_1"
  end

  def test_templates
    SendDart::Templates.create({ name: "Welcome", subject: "Hi", html: "<p>Hi</p>" })
    assert_request :post, "/templates"

    SendDart::Templates.get("tmpl_1")
    assert_request :get, "/templates/tmpl_1"

    SendDart::Templates.list
    assert_request :get, "/templates"

    SendDart::Templates.update("tmpl_1", { subject: "Hello" })
    assert_request :patch, "/templates/tmpl_1"

    SendDart::Templates.duplicate("tmpl_1", { name: "Welcome v2" })
    assert_request :post, "/templates/tmpl_1/duplicate"
    assert_equal "Welcome v2", last_body["name"]

    SendDart::Templates.duplicate("tmpl_1")
    assert_equal({}, last_body)

    SendDart::Templates.publish("tmpl_1")
    assert_request :post, "/templates/tmpl_1/publish"

    SendDart::Templates.delete("tmpl_1")
    assert_request :delete, "/templates/tmpl_1"
  end

  def test_automations_domain_required_and_full_surface
    assert_raises(ArgumentError) { SendDart::Automations.create({ name: "Welcome" }) }

    SendDart::Automations.create({ name: "Welcome", domain: "yourdomain.com", trigger: "contact.created" })
    assert_request :post, "/automations"
    assert_equal "yourdomain.com", last_body["domain"]

    SendDart::Automations.get("auto_1")
    assert_request :get, "/automations/auto_1"

    SendDart::Automations.list({ limit: 10 })
    assert_request :get, "/automations?limit=10"

    SendDart::Automations.update("auto_1", { status: "enabled" })
    assert_request :patch, "/automations/auto_1"

    SendDart::Automations.add_step("auto_1", { type: "send_email", config: { template_id: "tmpl_1" } })
    assert_request :post, "/automations/auto_1/steps"
    assert_equal "send_email", last_body["type"]

    # `type` must ride along: the server re-validates the whole step, so a
    # type-less body is a 422 no matter how valid the config is.
    SendDart::Automations.update_step("auto_1", "step_1",
                                        { type: "send_email", config: { template_id: "tmpl_1", subject: "Hi" } })
    assert_request :patch, "/automations/auto_1/steps/step_1"
    assert_equal "send_email", last_body["type"]
    assert_equal({ "template_id" => "tmpl_1", "subject" => "Hi" }, last_body["config"])

    SendDart::Automations.delete_step("auto_1", "step_1")
    assert_request :delete, "/automations/auto_1/steps/step_1"

    SendDart::Automations.create_with_ai("auto_1", { prompt: "Wait 2 days then send the welcome email" })
    assert_request :post, "/automations/auto_1/ai"
    assert_equal "Wait 2 days then send the welcome email", last_body["prompt"]

    SendDart::Automations.runs("auto_1", { limit: 25 })
    assert_request :get, "/automations/auto_1/runs?limit=25"

    SendDart::Automations.get_run("auto_1", "run_1")
    assert_request :get, "/automations/auto_1/runs/run_1"

    SendDart::Automations.stop("auto_1")
    assert_request :post, "/automations/auto_1/stop"

    SendDart::Automations.delete("auto_1")
    assert_request :delete, "/automations/auto_1"
  end

  def test_events_domain_required_on_send
    assert_raises(ArgumentError) { SendDart::Events.send({ event: "signup.completed", email: "a@b.com" }) }

    SendDart::Events.send(
      { event: "signup.completed", domain: "yourdomain.com", email: "a@b.com", payload: { plan: "pro" } },
      { idempotency_key: "evt-1" }
    )
    assert_request :post, "/events/send"
    assert_equal "yourdomain.com", last_body["domain"]
    assert_equal "evt-1", last_request["Idempotency-Key"]

    SendDart::Events.create({ name: "signup.completed", schema: { plan: "string" } })
    assert_request :post, "/events"

    SendDart::Events.list
    assert_request :get, "/events"

    SendDart::Events.update("evt_1", { schema: { plan: "string", seats: "number" } })
    assert_request :patch, "/events/evt_1"
    assert_equal({ "plan" => "string", "seats" => "number" }, last_body["schema"])

    SendDart::Events.delete("evt_1")
    assert_request :delete, "/events/evt_1"
  end

  def test_api_keys
    SendDart::ApiKeys.list
    assert_request :get, "/api-keys"

    SendDart::ApiKeys.list({ limit: 10 })
    assert_request :get, "/api-keys?limit=10"
  end

  # Since D3 a full-access key may create, update and revoke keys, so the SDK
  # exposes create / update / delete (Ruby's verb) and nothing else.
  def test_api_key_lifecycle_methods
    %i[create update delete].each do |name|
      assert_respond_to SendDart::ApiKeys, name, "SendDart::ApiKeys.#{name} must exist"
    end
    %i[remove revoke].each do |name|
      refute_respond_to SendDart::ApiKeys, name, "SendDart::ApiKeys.#{name} must not exist"
    end
  end

  def test_logs_with_filters
    SendDart::Logs.list({ limit: 100, method: "POST", status: 429 })
    assert_request :get, "/logs?limit=100&method=POST&status=429"

    SendDart::Logs.get("log_1")
    assert_request :get, "/logs/log_1"
  end

  def test_automation_runs_status_filter_accepts_a_string_or_an_array
    SendDart::Automations.runs("auto_1", { status: "failed" })
    assert_request :get, "/automations/auto_1/runs?status=failed"

    # The server takes a comma-separated list; an Array is joined for you.
    SendDart::Automations.runs("auto_1", { limit: 5, status: %w[failed skipped] })
    assert_request :get, "/automations/auto_1/runs?limit=5&status=failed%2Cskipped"
  end

  def test_polls
    SendDart::Polls.list({ limit: 10 })
    assert_request :get, "/polls?limit=10"

    SendDart::Polls.get("email_1")
    assert_request :get, "/polls/email_1"
  end

  def test_automation_duplicate_returns_the_disabled_copy
    stub_response!(201, { "object" => "automation", "id" => "auto_2", "status" => "disabled", "steps" => [] })
    copy = SendDart::Automations.duplicate("auto_1")
    assert_request :post, "/automations/auto_1/duplicate"
    assert_nil last_request.body
    assert_equal "auto_2", copy["id"]
    assert_equal "disabled", copy["status"]
  end

  def test_automation_update_forwards_on_waiting
    SendDart::Automations.update("auto_1", { status: "enabled", on_waiting: "skip_waiting" })
    assert_request :patch, "/automations/auto_1"
    assert_equal({ "status" => "enabled", "on_waiting" => "skip_waiting" }, last_body)
  end

  # Enabling a scheduled automation bigger than the runs left: 409
  # insufficient_automation_runs (not retried); allow_partial: true goes through.
  def test_insufficient_automation_runs_and_allow_partial
    stub_response!(409, { "statusCode" => 409, "name" => "insufficient_automation_runs", "message" => "x",
                          "contacts" => 1200, "runs_left" => 200 })
    err = assert_raises(SendDart::Error) { SendDart::Automations.update("auto_1", { status: "enabled" }) }
    assert_equal ["insufficient_automation_runs", 409, 1200, 200],
                 [err.name, err.status_code, err.body["contacts"], err.body["runs_left"]]
    assert_equal 1, @requests.size

    stub_response!(200, { "object" => "automation", "id" => "auto_1", "status" => "enabled" })
    SendDart::Automations.update("auto_1", { status: "enabled", allow_partial: true })
    assert_request :patch, "/automations/auto_1"
    assert_equal({ "status" => "enabled", "allow_partial" => true }, last_body)
  end

  # The event is always recorded; the run limit is reported, not a 429.
  def test_event_send_reports_run_limit_reached
    stub_response!(200, { "object" => "event", "id" => "ev_1", "event" => "signup.completed", "contact_id" => "c_1",
                          "enrolled" => 0, "run_limit_reached" => true })
    result = SendDart::Events.send({ event: "signup.completed", domain: "yourdomain.com", email: "a@b.com" })
    assert_equal true, result["run_limit_reached"]
    assert_equal 0, result["enrolled"]
  end

  def test_waiting_enrollments_409_exposes_waiting_and_oldest_and_is_not_retried
    stub_response!(409, { "statusCode" => 409, "name" => "waiting_enrollments",
                          "message" => "12 contacts have been waiting.", "waiting" => 12,
                          "oldest" => "2026-11-20T08:00:00.000Z" })
    err = assert_raises(SendDart::Error) { SendDart::Automations.update("auto_1", { status: "enabled" }) }
    assert_equal 409, err.status_code
    assert_equal "waiting_enrollments", err.name
    assert_equal 12, err.waiting
    assert_equal "2026-11-20T08:00:00.000Z", err.oldest
    assert_equal 1, @requests.size

    stub_response!(409, { "name" => "waiting_enrollments", "waiting" => 3, "oldest" => nil })
    err = assert_raises(SendDart::Error) { SendDart::Automations.update("auto_1", { status: "enabled" }) }
    assert_equal 3, err.waiting
    assert_nil err.oldest
  end

  def test_waiting_and_oldest_are_nil_on_other_errors
    stub_response!(422, { "name" => "validation_error", "message" => "Bad." })
    err = assert_raises(SendDart::Error) { SendDart::Automations.get("auto_1") }
    assert_nil err.waiting
    assert_nil err.oldest
  end

  def test_list_rows_carry_the_new_fields
    stub_response!(200, { "object" => "list", "has_more" => false,
                          "data" => [{ "id" => "auto_1", "runs" => 7 }] })
    assert_equal 7, SendDart::Automations.list["data"].first["runs"]

    stub_response!(200, { "object" => "list", "has_more" => false,
                          "data" => [{ "id" => "key_1", "total_uses" => 41, "created_by" => nil }] })
    key = SendDart::ApiKeys.list["data"].first
    assert_equal 41, key["total_uses"]
    assert key.key?("created_by")
    assert_nil key["created_by"]
  end

  def test_account_get
    stub_response!(200, { "id" => 42, "email" => "you@yourdomain.com", "plan" => "free", "stored_plan" => "pro",
                          "plan_expires_at" => "2026-10-01T00:00:00Z", "account_status" => "active",
                          "timezone_name" => nil, "timezone_offset" => nil, "created_at" => "2025-01-01T00:00:00Z" })
    account = SendDart::Account.get
    assert_request :get, "/user"
    assert_nil last_request.body
    assert_equal 42, account["id"]
    assert_equal "free", account["plan"]
    assert_equal "pro", account["stored_plan"]
    assert_equal "active", account["account_status"]
  end
end
