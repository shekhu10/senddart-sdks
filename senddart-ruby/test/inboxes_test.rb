# frozen_string_literal: true

require "test_helper"

# SendDart::Inboxes and its nested Labels / Threads / Drafts / Agent modules.
class InboxesTest < Minitest::Test
  include ClientStubHelper

  SENT = { "object" => "email", "id" => "em_9", "inbox_id" => "7", "thread_id" => "t_1" }.freeze

  def test_inbox_crud
    stub_response!(201, { "object" => "inbox", "id" => "7", "receiving" => "ready" })
    inbox = SendDart::Inboxes.create({ email_address: "support@acme.com", name: "Support" })
    assert_request :post, "/inboxes"
    assert_equal({ "email_address" => "support@acme.com", "name" => "Support" }, last_body)
    assert_equal "ready", inbox["receiving"]

    SendDart::Inboxes.list
    assert_request :get, "/inboxes"
    SendDart::Inboxes.list({ limit: 5, after: "3" })
    assert_request :get, "/inboxes?limit=5&after=3"
    SendDart::Inboxes.get("7")
    assert_request :get, "/inboxes/7"
    SendDart::Inboxes.update("7", { view_mode: "board" })
    assert_request :patch, "/inboxes/7"
    assert_equal({ "view_mode" => "board" }, last_body)

    stub_response!(200, { "object" => "inbox", "id" => "7", "deleted" => true })
    assert SendDart::Inboxes.delete("7")["deleted"]
    assert_request :delete, "/inboxes/7"
  end

  def test_ids_are_escaped
    SendDart::Inboxes::Threads.get("7", "../x")
    assert_request :get, "/inboxes/7/threads/..%2Fx"
  end

  def test_labels
    stub_response!(201, { "object" => "inbox_label", "id" => "l_1", "threads" => 0 })
    label = SendDart::Inboxes::Labels.create("7", { name: "Billing", color: "amber" })
    assert_request :post, "/inboxes/7/labels"
    assert_equal({ "name" => "Billing", "color" => "amber" }, last_body)
    assert_equal 0, label["threads"]
    SendDart::Inboxes::Labels.list("7")
    assert_request :get, "/inboxes/7/labels"
    SendDart::Inboxes::Labels.update("7", "l_1", { color: "red" })
    assert_request :patch, "/inboxes/7/labels/l_1"
    SendDart::Inboxes::Labels.delete("7", "l_1")
    assert_request :delete, "/inboxes/7/labels/l_1"
  end

  def test_thread_list_and_search_serialise_filters
    stub_response!(200, { "object" => "list", "has_more" => false, "data" => [{ "id" => "t_1" }] })
    page = SendDart::Inboxes::Threads.list("7", { folder: "archive", from: ["a@x.com", "b@x.com"],
                                                  unread: true, limit: 10, after: "t_0" })
    assert_request :get, "/inboxes/7/threads?folder=archive&from=a%40x.com%2Cb%40x.com&unread=true&limit=10&after=t_0"
    assert_equal "t_1", page["data"][0]["id"]

    SendDart::Inboxes::Threads.list("7", { unread: false })
    assert_request :get, "/inboxes/7/threads?unread=false"

    SendDart::Inboxes::Threads.search("7", { query: "refund", start_date: "2026-11-01" })
    assert_request :get, "/inboxes/7/threads/search?query=refund&start_date=2026-11-01"
  end

  def test_thread_get_update_delete_and_labels
    SendDart::Inboxes::Threads.get("7", "t_1")
    assert_request :get, "/inboxes/7/threads/t_1"
    SendDart::Inboxes::Threads.update("7", "t_1", { read: true, assignee: nil })
    assert_request :patch, "/inboxes/7/threads/t_1"
    assert_equal({ "read" => true, "assignee" => nil }, last_body)

    stub_response!(200, { "object" => "inbox_thread", "id" => "t_1", "deleted" => false, "folder" => "trash" })
    assert_equal "trash", SendDart::Inboxes::Threads.delete("7", "t_1")["folder"]
    assert_request :delete, "/inboxes/7/threads/t_1"

    SendDart::Inboxes::Threads.add_labels("7", "t_1", { labels: ["l_1"] })
    assert_request :post, "/inboxes/7/threads/t_1/labels"
    assert_equal({ "labels" => ["l_1"] }, last_body)
    SendDart::Inboxes::Threads.set_labels("7", "t_1", { labels: [] })
    assert_request :put, "/inboxes/7/threads/t_1/labels"
    assert_equal({ "labels" => [] }, last_body)
    SendDart::Inboxes::Threads.remove_label("7", "t_1", "l_1")
    assert_request :delete, "/inboxes/7/threads/t_1/labels/l_1"
  end

  def test_thread_emails_reply_forward
    SendDart::Inboxes::Threads.list_emails("7", "t_1")
    assert_request :get, "/inboxes/7/threads/t_1/emails"
    SendDart::Inboxes::Threads.get_email("7", "t_1", "m_1")
    assert_request :get, "/inboxes/7/threads/t_1/emails/m_1"

    stub_response!(200, SENT)
    out = SendDart::Inboxes::Threads.reply("7", "t_1", "m_1", { html: "<p>Hi</p>", reply_all: true },
                                           { idempotency_key: "r-1" })
    assert_request :post, "/inboxes/7/threads/t_1/emails/m_1/reply"
    assert_equal "r-1", last_request["Idempotency-Key"]
    assert_equal({ "html" => "<p>Hi</p>", "reply_all" => true }, last_body)
    assert_equal "t_1", out["thread_id"]

    SendDart::Inboxes::Threads.forward("7", "t_1", "m_1", { to: ["b@acme.com"] })
    assert_request :post, "/inboxes/7/threads/t_1/emails/m_1/forward"
    assert_equal({ "to" => ["b@acme.com"] }, last_body)
  end

  def test_drafts
    SendDart::Inboxes::Drafts.create("7")
    assert_request :post, "/inboxes/7/drafts"
    assert_equal({}, last_body)
    SendDart::Inboxes::Drafts.create("7", { mode: "reply", email_id: "m_1" })
    assert_equal({ "mode" => "reply", "email_id" => "m_1" }, last_body)
    SendDart::Inboxes::Drafts.list("7", { limit: 2 })
    assert_request :get, "/inboxes/7/drafts?limit=2"
    SendDart::Inboxes::Drafts.get("7", "d_1")
    assert_request :get, "/inboxes/7/drafts/d_1"
    SendDart::Inboxes::Drafts.update("7", "d_1", { subject: "Re: hi" })
    assert_request :patch, "/inboxes/7/drafts/d_1"
    SendDart::Inboxes::Drafts.delete("7", "d_1")
    assert_request :delete, "/inboxes/7/drafts/d_1"

    stub_response!(200, SENT)
    out = SendDart::Inboxes::Drafts.send("7", "d_1", { idempotency_key: "s-1" })
    assert_request :post, "/inboxes/7/drafts/d_1/send"
    assert_nil last_request.body
    assert_equal "s-1", last_request["Idempotency-Key"]
    assert_equal "em_9", out["id"]
  end

  def test_agent
    stub_response!(200, { "object" => "inbox_agent", "tone" => { "length" => 50, "register" => 50 } })
    assert_equal 50, SendDart::Inboxes::Agent.get("7")["tone"]["length"]
    assert_request :get, "/inboxes/7/agent"
    SendDart::Inboxes::Agent.update("7", { instructions: "Be brief.", tone: { register: 20 } })
    assert_request :patch, "/inboxes/7/agent"
    assert_equal({ "instructions" => "Be brief.", "tone" => { "register" => 20 } }, last_body)
  end
end
