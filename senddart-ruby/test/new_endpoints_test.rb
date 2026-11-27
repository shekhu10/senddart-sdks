# frozen_string_literal: true

require "test_helper"

# Phase-2 endpoints: suppressions, usage, API-key lifecycle, email metrics and
# share, webhook events, campaign recipients / clicked links, event get, run
# cancel, and the new list filters.
class NewEndpointsTest < Minitest::Test
  include ClientStubHelper

  SUPP = { "object" => "suppression", "id" => "12", "email" => "a@x.com", "origin" => "manual",
           "domain" => nil, "created_at" => "2026-11-21T00:00:00.000Z" }.freeze

  def test_suppressions
    stub_response!(201, SUPP)
    row = SendDart::Suppressions.create({ email: "a@x.com" })
    assert_request :post, "/suppressions"
    assert_equal({ "email" => "a@x.com" }, last_body)
    assert_equal "manual", row["origin"]
    assert_nil row["domain"]

    SendDart::Suppressions.list
    assert_request :get, "/suppressions"
    SendDart::Suppressions.list({ limit: 10, after: "12", origin: "bounce", search: "x.com",
                                  created_after: "2026-11-01T00:00:00Z" })
    assert_request :get, "/suppressions?limit=10&after=12&origin=bounce&search=x.com&created_after=2026-11-01T00%3A00%3A00Z"

    SendDart::Suppressions.get("a+b@x.com")
    assert_request :get, "/suppressions/a%2Bb%40x.com"
    stub_response!(200, { "object" => "suppression", "id" => "12", "email" => "a@x.com", "deleted" => true })
    assert SendDart::Suppressions.delete("12")["deleted"]
    assert_request :delete, "/suppressions/12"
  end

  def test_suppression_batches
    stub_response!(200, { "object" => "list", "data" => [SUPP], "skipped" => [{ "email" => "bad", "reason" => "invalid" }] })
    out = SendDart::Suppressions.batch_add({ emails: ["a@x.com", "bad"] })
    assert_request :post, "/suppressions/batch/add"
    assert_equal({ "emails" => ["a@x.com", "bad"] }, last_body)
    assert_equal "invalid", out["skipped"][0]["reason"]

    SendDart::Suppressions.batch_remove({ ids: ["12"], emails: ["b@x.com"] })
    assert_request :post, "/suppressions/batch/remove"
    assert_equal({ "ids" => ["12"], "emails" => ["b@x.com"] }, last_body)
  end

  def test_usage
    stub_response!(200, { "object" => "usage", "transactional" => { "monthly" => { "used" => 3, "limit" => nil } } })
    out = SendDart::Usage.get
    assert_request :get, "/usage"
    assert_nil out["transactional"]["monthly"]["limit"]
  end

  def test_api_key_create_update_delete
    stub_response!(201, { "id" => "42", "object" => "api_key", "token" => "mb_secret", "domain_ids" => ["d_1"] })
    out = SendDart::ApiKeys.create({ name: "Prod", permission: "sending_access", domain_ids: ["d_1"] })
    assert_request :post, "/api-keys"
    assert_equal({ "name" => "Prod", "permission" => "sending_access", "domain_ids" => ["d_1"] }, last_body)
    assert_equal "mb_secret", out["token"]

    SendDart::ApiKeys.update("42", { name: "Prod EU" })
    assert_request :patch, "/api-keys/42"
    assert_equal({ "name" => "Prod EU" }, last_body)

    stub_response!(200, { "object" => "api_key", "id" => "42", "deleted" => true })
    assert SendDart::ApiKeys.delete("42")["deleted"]
    assert_request :delete, "/api-keys/42"
  end

  def test_sending_only_key_gets_restricted_api_key
    stub_response!(401, { "statusCode" => 401, "name" => "restricted_api_key",
                          "message" => "This API key is restricted to only send emails." })
    err = assert_raises(SendDart::Error) { SendDart::ApiKeys.create({ name: "x" }) }
    assert_equal 401, err.status_code
    assert_equal "restricted_api_key", err.name
  end

  def test_email_list_new_filters
    SendDart::Emails.list({ statuses: %w[bounced failed], api_key_id: "41", query: "acme" })
    assert_request :get, "/emails?statuses=bounced%2Cfailed&api_key_id=41&query=acme"
    SendDart::Emails.list({ status: "sent", statuses: "opened,clicked" })
    assert_request :get, "/emails?status=sent&statuses=opened%2Cclicked"
  end

  def test_email_metrics_and_share
    stub_response!(200, { "object" => "list", "dimensions" => ["period"], "data" => [{ "period" => "2026-11-01", "sent" => 4 }] })
    out = SendDart::Emails.metrics({ start_date: "2026-11-01", end_date: "2026-11-07",
                                     dimensions: %w[period domain], domain_id: %w[d_1 d_2] })
    assert_request :get, "/emails/metrics?start_date=2026-11-01&end_date=2026-11-07&dimensions=period%2Cdomain&domain_id=d_1%2Cd_2"
    assert_equal 4, out["data"][0]["sent"]
    SendDart::Emails.metrics
    assert_request :get, "/emails/metrics"

    stub_response!(200, { "object" => "email_share", "email_id" => "em_1", "url" => "https://x", "expires_at" => "t" })
    assert_equal "email_share", SendDart::Emails.share("em_1")["object"]
    assert_request :post, "/emails/em_1/share"
  end

  def test_receiving_list_filters
    SendDart::Emails::Receiving.list({ received_for: "me@x.com", search: "invoice",
                                       created_after: "2026-11-01", created_before: "2026-11-02" })
    assert_request :get, "/emails/receiving?received_for=me%40x.com&search=invoice&created_after=2026-11-01&created_before=2026-11-02"
    SendDart::Emails::Receiving.list({ limit: 5, query: "refund" })
    assert_request :get, "/emails/receiving?limit=5&query=refund"
  end

  def test_webhook_events
    stub_response!(200, { "object" => "list", "has_more" => true, "data" => [{ "id" => "msg_1", "status" => "failed" }] })
    out = SendDart::Webhooks.list_events("5", { status: "failed", type: "email.bounced", limit: 50, after: "msg_0" })
    assert_request :get, "/webhooks/5/events?limit=50&after=msg_0&status=failed&type=email.bounced"
    assert out["has_more"]
    SendDart::Webhooks.list_events("5")
    assert_request :get, "/webhooks/5/events"

    SendDart::Webhooks.get_event("5", "msg_1")
    assert_request :get, "/webhooks/5/events/msg_1"
    SendDart::Webhooks.list_event_attempts("5", "msg_1")
    assert_request :get, "/webhooks/5/events/msg_1/attempts"
    stub_response!(200, { "object" => "webhook_event_replay", "id" => "msg_1", "attempt" => { "attempt" => 2 } })
    assert_equal 2, SendDart::Webhooks.replay_event("5", "msg_1")["attempt"]["attempt"]
    assert_request :post, "/webhooks/5/events/msg_1/replay"
  end

  def test_campaign_recipients_and_clicked_links
    stub_response!(200, { "object" => "list", "has_more" => false, "data" => [{ "id" => "9", "open_count" => 2 }] })
    out = SendDart::Campaigns.recipients("c_1", { type: "opened", limit: 50, after: "8" })
    assert_request :get, "/campaigns/c_1/recipients?type=opened&limit=50&after=8"
    assert_equal 2, out["data"][0]["open_count"]
    SendDart::Campaigns.recipients("c_1")
    assert_request :get, "/campaigns/c_1/recipients"

    stub_response!(200, { "object" => "list", "data" => [{ "object" => "campaign_link", "url" => "https://a", "clicks" => 3 }] })
    assert_equal 3, SendDart::Campaigns.clicked_links("c_1", { limit: 10 })["data"][0]["clicks"]
    assert_request :get, "/campaigns/c_1/clicked-links?limit=10"
  end

  def test_event_get_cancel_run_and_runs_filters
    SendDart::Events.get("signup.completed")
    assert_request :get, "/events/signup.completed"

    stub_response!(200, { "object" => "automation_run", "id" => "r_1", "status" => "cancelled", "cancelled" => true })
    assert SendDart::Automations.cancel_run("a_1", "r_1")["cancelled"]
    assert_request :post, "/automations/a_1/runs/r_1/cancel"

    SendDart::Automations.runs("a_1", { status: %w[running cancelled], created_after: "2026-11-01",
                                        created_before: "2026-11-02" })
    assert_request :get, "/automations/a_1/runs?status=running%2Ccancelled&created_after=2026-11-01&created_before=2026-11-02"
  end

  def test_templates_folder_filter
    SendDart::Templates.list({ folder_id: "root", limit: 10 })
    assert_request :get, "/templates?limit=10&folder_id=root"
  end

  # search (name, alias or subject) and status (draft | published) combine
  # with folder_id; unset filters are not sent.
  def test_templates_search_and_status_filters
    SendDart::Templates.list({ search: "welcome mail", status: "published", folder_id: "f_1", limit: 5 })
    assert_request :get, "/templates?limit=5&folder_id=f_1&search=welcome+mail&status=published"

    SendDart::Templates.list({ "search" => "promo" })
    assert_request :get, "/templates?search=promo"

    SendDart::Templates.list({ status: "draft", folderId: "root" })
    assert_request :get, "/templates?folder_id=root&status=draft"

    SendDart::Templates.list({ search: nil, status: nil })
    assert_request :get, "/templates"
  end

  def test_import_and_preview_mapping
    mapping = { "E-mail" => "email", "Notes" => "ignore" }
    SendDart::Contacts.preview_import({ audience_id: "aud_1", storage_key: "k", mapping: mapping })
    assert_request :post, "/audiences/aud_1/contacts/import/preview"
    assert_equal({ "storage_key" => "k", "mapping" => mapping }, last_body)

    SendDart::Contacts.import({ audience_id: "aud_1", csv: "E-mail\na@b.com", mapping: mapping })
    assert_request :post, "/audiences/aud_1/contacts/import"
    assert_equal({ "csv" => "E-mail\na@b.com", "mapping" => mapping }, last_body)
  end
end
