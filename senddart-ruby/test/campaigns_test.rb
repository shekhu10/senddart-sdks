# frozen_string_literal: true

require "test_helper"

class CampaignsTest < Minitest::Test
  include ClientStubHelper

  def test_create_requires_domain
    assert_raises(ArgumentError) do
      SendDart::Campaigns.create({ from: "a@b.com", subject: "s", html: "<p>x</p>" })
    end
    assert_empty @requests
  end

  def test_create_posts_domain_first_body
    SendDart::Campaigns.create({
                                   domain: "yourdomain.com",
                                   from: "Acme <hello@yourdomain.com>",
                                   subject: "Big news",
                                   html: "<p>Hello</p>",
                                   segment_id: "seg_1"
                                 })
    assert_request :post, "/campaigns"
    assert_equal "yourdomain.com", last_body["domain"]
    assert_equal "seg_1", last_body["segment_id"]
  end

  def test_send_now_and_scheduled
    SendDart::Campaigns.send("camp_1")
    assert_request :post, "/campaigns/camp_1/send"
    assert_equal({}, last_body)

    SendDart::Campaigns.send("camp_1", { scheduled_at: "2026-08-01T09:00:00Z" })
    assert_request :post, "/campaigns/camp_1/send"
    assert_equal "2026-08-01T09:00:00Z", last_body["scheduled_at"]
  end

  # POST /campaigns and POST /campaigns/:id/followups honour Idempotency-Key:
  # a retried create with the same key cannot create (or send) a second one.
  # The key is optional and never invented by the SDK.
  def test_create_and_create_followup_send_an_optional_idempotency_key
    campaign = { domain: "yourdomain.com", from: "a@yourdomain.com", subject: "s", html: "<p>x</p>" }
    followup = { condition: "opened", delay_days: 2, delay_hours: 0, html: "<p>x</p>" }

    SendDart::Campaigns.create(campaign, { idempotency_key: "launch-1" })
    assert_request :post, "/campaigns"
    assert_equal "launch-1", last_request["Idempotency-Key"]
    assert_equal "yourdomain.com", last_body["domain"]
    refute last_body.key?("idempotency_key")

    SendDart::Campaigns.create_followup("camp_1", followup, { idempotencyKey: "launch-1-fu" })
    assert_request :post, "/campaigns/camp_1/followups"
    assert_equal "launch-1-fu", last_request["Idempotency-Key"]
    assert_equal "opened", last_body["condition"]

    # Existing calls without options keep working and send no key.
    SendDart::Campaigns.create(campaign)
    assert_nil last_request["Idempotency-Key"]
    SendDart::Campaigns.create_followup("camp_1", followup)
    assert_nil last_request["Idempotency-Key"]
  end

  # A manual batch: `recipient_limit` rides in the body, and whatever the API
  # answers (today's batch fields or the settled status/recipients ones) comes
  # back untouched.
  def test_send_a_manual_batch_with_recipient_limit
    stub_response!(200, { "id" => "camp_1", "status" => "queued", "scheduled_at" => nil, "recipients" => 500,
                          "batch_id" => "cb_1", "selected_count" => 500 })
    sent = SendDart::Campaigns.send("camp_1", { recipient_limit: 500 })
    assert_request :post, "/campaigns/camp_1/send"
    assert_equal({ "recipient_limit" => 500 }, last_body)
    assert_equal "camp_1", sent["id"]
    assert_equal "queued", sent["status"]
    assert_nil sent["scheduled_at"]
    assert_equal 500, sent["recipients"]
    assert_equal "cb_1", sent["batch_id"]
    assert_equal 500, sent["selected_count"]

    stub_response!(200, { "id" => "camp_1", "status" => "scheduled", "scheduled_at" => "2026-12-01T09:00:00.000Z",
                          "recipients" => 50 })
    sent = SendDart::Campaigns.send("camp_1", { recipient_limit: 50, scheduled_at: "2026-12-01T09:00:00Z",
                                                schedule_timezone: "Asia/Kolkata" })
    assert_equal({ "recipient_limit" => 50, "scheduled_at" => "2026-12-01T09:00:00Z",
                   "schedule_timezone" => "Asia/Kolkata" }, last_body)
    assert_equal "scheduled", sent["status"]
    assert_equal "2026-12-01T09:00:00.000Z", sent["scheduled_at"]

    # An ordinary send still answers just the id; the new keys are then absent.
    stub_response!(200, { "id" => "camp_1" })
    assert_equal({ "id" => "camp_1" }, SendDart::Campaigns.send("camp_1"))
  end

  # GET /campaigns/:id lists every follow-up with its mode; only manual/auto
  # ones are addressable through the follow-up methods.
  def test_get_exposes_the_mode_of_each_follow_up
    stub_response!(200, { "object" => "campaign", "id" => "camp_1", "followups" => [
                     { "id" => "fu_inline", "mode" => "legacy", "condition" => "not_opened", "delay" => "2 days" },
                     { "id" => "fu_managed", "mode" => "auto", "condition" => "opened", "auto_followup" => true }
                   ] })
    campaign = SendDart::Campaigns.get("camp_1")
    assert_equal %w[legacy auto], campaign["followups"].map { |f| f["mode"] }
    addressable = campaign["followups"].reject { |f| f["mode"] == "legacy" }
    assert_equal ["fu_managed"], addressable.map { |f| f["id"] }
  end

  def test_lifecycle_and_analytics_routes
    SendDart::Campaigns.get("camp_1")
    assert_request :get, "/campaigns/camp_1"

    SendDart::Campaigns.list({ limit: 25, after: "camp_0" })
    assert_request :get, "/campaigns?limit=25&after=camp_0"

    SendDart::Campaigns.update("camp_1", { subject: "Bigger news" })
    assert_request :patch, "/campaigns/camp_1"

    SendDart::Campaigns.cancel("camp_1")
    assert_request :post, "/campaigns/camp_1/cancel"

    SendDart::Campaigns.stats("camp_1")
    assert_request :get, "/campaigns/camp_1/stats"

    SendDart::Campaigns.engagement("camp_1")
    assert_request :get, "/campaigns/camp_1/engagement"

    SendDart::Campaigns.ab("camp_1")
    assert_request :get, "/campaigns/camp_1/ab"

    SendDart::Campaigns.delete("camp_1")
    assert_request :delete, "/campaigns/camp_1"
  end

  def test_rename_only_update_sends_just_the_name
    SendDart::Campaigns.update("camp_1", { name: "Spring launch" })
    assert_request :patch, "/campaigns/camp_1"
    assert_equal({ "name" => "Spring launch" }, last_body)
  end

  def test_duplicate_posts_without_a_body_and_decodes_the_ref
    stub_response!(201, { "object" => "campaign", "id" => "camp_2", "name" => "Big news (copy)" })
    copy = SendDart::Campaigns.duplicate("camp_1")
    assert_request :post, "/campaigns/camp_1/duplicate"
    assert_nil last_request.body
    assert_equal({ "object" => "campaign", "id" => "camp_2", "name" => "Big news (copy)" }, copy)
  end

  def test_test_send_posts_recipients_with_optional_idempotency_key
    stub_response!(200, { "object" => "email", "id" => "em_1", "to" => ["a@yourdomain.com", "b@yourdomain.com"] })
    sent = SendDart::Campaigns.test("camp_1", { to: ["a@yourdomain.com", "b@yourdomain.com"] },
                                    { idempotency_key: "test-1" })
    assert_request :post, "/campaigns/camp_1/test"
    assert_equal ["a@yourdomain.com", "b@yourdomain.com"], last_body["to"]
    assert_equal "test-1", last_request["Idempotency-Key"]
    assert_equal "em_1", sent["id"]
    assert_equal 2, sent["to"].size

    SendDart::Campaigns.test("camp_1", { to: "a@yourdomain.com, b@yourdomain.com" })
    assert_equal "a@yourdomain.com, b@yourdomain.com", last_body["to"]
    assert_nil last_request["Idempotency-Key"]
  end

  def test_save_as_template
    stub_response!(201, { "object" => "template", "id" => "tmpl_9", "name" => "Big news" })
    tmpl = SendDart::Campaigns.save_as_template("camp_1")
    assert_request :post, "/campaigns/camp_1/template"
    assert_nil last_request.body
    assert_equal "template", tmpl["object"]
    assert_equal "tmpl_9", tmpl["id"]
  end

  def test_continue_sending
    stub_response!(200, { "id" => "camp_1", "status" => "queued", "remaining" => 420 })
    out = SendDart::Campaigns.continue_sending("camp_1")
    assert_request :post, "/campaigns/camp_1/continue"
    assert_equal "queued", out["status"]
    assert_equal 420, out["remaining"]
  end

  # POST /campaigns/:id/send, /campaigns/:id/continue and /events/send honour
  # Idempotency-Key the same way: optional, either spelling, never invented.
  def test_send_continue_and_event_send_take_an_optional_idempotency_key
    SendDart::Campaigns.send("camp_1", { recipient_limit: 500 }, { idempotency_key: "camp_1-batch-3" })
    assert_request :post, "/campaigns/camp_1/send"
    assert_equal "camp_1-batch-3", last_request["Idempotency-Key"]
    assert_equal({ "recipient_limit" => 500 }, last_body)

    SendDart::Campaigns.continue_sending("camp_1", { idempotencyKey: "camp_1-continue-1" })
    assert_request :post, "/campaigns/camp_1/continue"
    assert_equal "camp_1-continue-1", last_request["Idempotency-Key"]

    SendDart::Events.send({ event: "signup.completed", domain: "yourdomain.com", email: "a@b.com" },
                          { idempotency_key: "evt-1" })
    assert_request :post, "/events/send"
    assert_equal "evt-1", last_request["Idempotency-Key"]
    refute last_body.key?("idempotency_key")

    SendDart::Campaigns.send("camp_1")
    assert_nil last_request["Idempotency-Key"]
    SendDart::Campaigns.continue_sending("camp_1")
    assert_nil last_request["Idempotency-Key"]
    SendDart::Events.send({ event: "signup.completed", domain: "yourdomain.com", email: "a@b.com" })
    assert_nil last_request["Idempotency-Key"]
  end

  def test_continue_sending_surfaces_the_409
    stub_response!(409, { "statusCode" => 409, "name" => "validation_error", "message" => "Campaign is not paused." })
    err = assert_raises(SendDart::Error) { SendDart::Campaigns.continue_sending("camp_1") }
    assert_equal 409, err.status_code
    assert_equal "validation_error", err.name
  end

  def test_bounced_contacts_round_trip
    version = "a" * 64
    stub_response!(200, { "count" => 3, "sample" => ["x@b.com"], "version" => version })
    found = SendDart::Campaigns.bounced_contacts("camp_1")
    assert_request :get, "/campaigns/camp_1/bounced-contacts"
    assert_equal 3, found["count"]
    assert_equal ["x@b.com"], found["sample"]

    stub_response!(200, { "removed" => 3 })
    removed = SendDart::Campaigns.remove_bounced_contacts("camp_1", { version: found["version"] })
    assert_request :post, "/campaigns/camp_1/bounced-contacts"
    assert_equal({ "version" => version }, last_body)
    assert_equal 3, removed["removed"]
  end

  def test_batches_is_a_plain_object_not_a_list
    stub_response!(200, {
                     "remaining_count" => 100, "current_batch_id" => nil, "can_send" => true,
                     "history_complete" => true, "in_progress" => false,
                     "data" => [{ "id" => "b_1", "requested_count" => 50, "selected_count" => 50,
                                  "created_at" => "2026-11-01T00:00:00Z", "attempted_count" => 50,
                                  "sent_count" => 49, "failed_count" => 1 }]
                   })
    out = SendDart::Campaigns.batches("camp_1")
    assert_request :get, "/campaigns/camp_1/batches"
    assert_equal 100, out["remaining_count"]
    assert_nil out["current_batch_id"]
    assert_equal 49, out["data"].first["sent_count"]
  end

  def test_followup_create_get_update_delete
    payload = { condition: "opened", delay_days: 2, delay_hours: 3, html: "<p>Still there?</p>",
                subject: "", auto_followup: true }

    stub_response!(201, { "object" => "campaign_followup", "id" => "fu_1", "recipients" => 12, "status" => 201 })
    created = SendDart::Campaigns.create_followup("camp_1", payload)
    assert_request :post, "/campaigns/camp_1/followups"
    assert_equal({ "condition" => "opened", "delay_days" => 2, "delay_hours" => 3,
                   "html" => "<p>Still there?</p>", "subject" => "", "auto_followup" => true }, last_body)
    assert_equal "fu_1", created["id"]
    assert_equal 12, created["recipients"]

    stub_response!(200, { "object" => "campaign_followup", "id" => "fu_1", "mode" => "auto",
                          "delivery_counts" => { "pending" => 2, "sending" => 0, "sent" => 10, "failed" => 0,
                                                 "canceled" => 0 } })
    got = SendDart::Campaigns.get_followup("camp_1", "fu_1")
    assert_request :get, "/campaigns/camp_1/followups/fu_1"
    assert_equal 10, got.dig("delivery_counts", "sent")

    stub_response!(200, { "object" => "campaign_followup", "id" => "fu_1", "recipients" => 5 })
    SendDart::Campaigns.update_followup("camp_1", "fu_1", payload.merge(resend_previously_sent: true))
    assert_request :patch, "/campaigns/camp_1/followups/fu_1"
    assert_equal true, last_body["resend_previously_sent"]
    assert_equal "opened", last_body["condition"]

    stub_response!(200, { "object" => "campaign_followup", "id" => "fu_1", "canceled" => true })
    canceled = SendDart::Campaigns.delete_followup("camp_1", "fu_1")
    assert_request :delete, "/campaigns/camp_1/followups/fu_1"
    assert_equal true, canceled["canceled"]

    stub_response!(200, { "object" => "campaign_followup", "id" => "fu_1", "status" => "active" })
    retried = SendDart::Campaigns.retry_followup("camp_1", "fu/1")
    assert_request :post, "/campaigns/camp_1/followups/fu%2F1/retry"
    assert_equal "active", retried["status"]
  end

  def test_followup_ids_are_escaped
    SendDart::Campaigns.get_followup("camp 1", "fu/../x")
    assert_request :get, "/campaigns/camp%201/followups/fu%2F..%2Fx"
  end
end
