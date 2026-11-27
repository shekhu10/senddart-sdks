# frozen_string_literal: true
require_relative "retry_test"

class RetryTest
  def test_shared_recovery_corpus
    cases = JSON.parse(File.read(File.expand_path("../../scripts/http-recovery-corpus.json", __dir__)))
    cases.each do |c|
      @waits.clear
      stub_sequence!([FakeResp.new(c["status"], body: JSON.generate(c["body"]), headers: {"Retry-After"=>"0"}),
                      FakeResp.new(200, body: '{"id":"em_retry"}')])
      invoke = -> { SendDart::Client.request(c["method"].downcase.to_sym, c["path"], body: {}, options: {idempotency_key:c["key"]}) }
      if c["attempts"] == 1
        error = assert_raises(SendDart::Error, c["name"], &invoke)
        assert_equal c["status"], error.status_code
      else
        assert_equal "em_retry", invoke.call["id"]
      end
      assert_equal c["attempts"], @calls.length, c["name"]
      assert @calls.all? { |req, _uri| req["Idempotency-Key"] == c["key"] } if c["key"]
    end
  end

  def test_reply_forward_keys_health_and_metadata
    stub_sequence!([FakeResp.new(200),FakeResp.new(200),FakeResp.new(200,body:'{"custom_host":null,"status":"shared","checked_at":"2026-09-10T00:00:00Z"}')])
    SendDart::Emails::Receiving.reply("rcv_one", {text:"a  b\n\n c"}, idempotency_key:"reply-1")
    SendDart::Emails::Receiving.forward("rcv_one", {}, idempotency_key:"forward-1")
    assert_equal "shared", SendDart::Domains.tracking_health("domain one")["status"]
    assert_equal "reply-1", @calls[0][0]["Idempotency-Key"]
    assert_equal "forward-1", @calls[1][0]["Idempotency-Key"]
    assert_equal "/api/domains/domain%20one/tracking-health", @calls[2][1].path
    assert_equal "a  b\n\n c", JSON.parse(@calls[0][0].body)["text"]
    stub_sequence!([FakeResp.new(422,body:'{"statusCode":503,"name":"validation_error","id":"em_one","reserved":[{"id":"em_one"}],"unsent_count":0}')])
    error=assert_raises(SendDart::Error) { SendDart::Client.request(:post,"/emails",body:{}) }
    assert_equal 422,error.status_code
    assert_equal "em_one",error.id
    assert_equal [{"id"=>"em_one"}],error.reserved
    assert_equal 0,error.unsent_count
  end

  # Inbox reply, forward and draft send honour Idempotency-Key (one send per
  # key for 24h), so a generic 503 on them is retried exactly like POST
  # /emails: only when a non-blank key was sent.
  INBOX_SENDS = {
    "reply" => ["/api/inboxes/inb_1/threads/thr_1/emails/msg_1/reply",
                ->(o) { SendDart::Inboxes::Threads.reply("inb_1", "thr_1", "msg_1", { text: "a  b\n\n c" }, o) }],
    "forward" => ["/api/inboxes/inb_1/threads/thr_1/emails/msg_1/forward",
                  ->(o) { SendDart::Inboxes::Threads.forward("inb_1", "thr_1", "msg_1", { to: ["c@x.com"] }, o) }],
    "draft send" => ["/api/inboxes/inb_1/drafts/drf_1/send",
                     ->(o) { SendDart::Inboxes::Drafts.send("inb_1", "drf_1", o) }]
  }.freeze

  def outage_then_sent!
    stub_sequence!([FakeResp.new(503, body: "proxy unavailable", headers: { "Retry-After" => "0" }),
                    FakeResp.new(200, body: '{"object":"email","id":"em_1","inbox_id":"inb_1","thread_id":"thr_1"}')])
  end

  def test_keyed_inbox_sends_retry_once_after_a_503_and_succeed
    INBOX_SENDS.each do |name, (path, send)|
      outage_then_sent!
      assert_equal "em_1", send.call({ idempotency_key: "#{name}-1" })["id"], name
      assert_equal 2, @calls.length, name
      @calls.each do |req, uri|
        assert_equal "POST", req.method, name
        assert_equal path, uri.path, name
        assert_equal "#{name}-1", req["Idempotency-Key"], name
        assert @calls[0][0].body == req.body, "#{name}: the retry resends the same payload"
      end
    end
  end

  def test_unkeyed_inbox_sends_are_not_retried_after_a_503
    INBOX_SENDS.each do |name, (_path, send)|
      [{}, { idempotency_key: nil }, { idempotency_key: "   " }].each do |options|
        outage_then_sent!
        error = assert_raises(SendDart::Error, name) { send.call(options) }
        assert_equal 503, error.status_code, name
        assert_equal 1, @calls.length, "#{name} #{options.inspect}"
      end
    end
  end

  def test_inbox_send_paths_treat_trailing_slash_and_query_like_emails
    attempts = lambda do |path|
      outage_then_sent!
      begin
        SendDart::Client.request(:post, path, body: {}, options: { idempotency_key: "operation-1" })
      rescue SendDart::Error
        nil
      end
      @calls.length
    end
    assert_equal 2, attempts.call("/emails")
    ["", "/", "?trace=1"].each do |suffix|
      expected = attempts.call("/emails#{suffix}")
      ["/inboxes/inb_1/threads/thr_1/emails/msg_1/reply", "/inboxes/inb_1/threads/thr_1/emails/msg_1/forward",
       "/inboxes/inb_1/drafts/idr_1/send", "/inboxes/inb%2F1/drafts/idr%201/send"].each do |path|
        assert_equal expected, attempts.call("#{path}#{suffix}"), "#{path}#{suffix}"
      end
    end
  end

  # Campaign send / continue and event send are keyed sends too: a generic 503
  # is retried with a key, never without, and only on the exact API path.
  def test_keyed_campaign_sends_and_event_send_retry_after_a_503
    event = { event: "signup.completed", domain: "yourdomain.com", email: "a@b.com" }
    {
      "send" => ->(o) { SendDart::Campaigns.send("c_1", {}, o) },
      "continue" => ->(o) { SendDart::Campaigns.continue_sending("c_1", o) },
      "event send" => ->(o) { SendDart::Events.send(event, o) }
    }.each do |name, call|
      outage_then_sent!
      call.call({ idempotency_key: "#{name}-1" })
      assert_equal 2, @calls.length, name
      assert(@calls.all? { |req, _uri| req["Idempotency-Key"] == "#{name}-1" }, name)
      outage_then_sent!
      assert_raises(SendDart::Error, name) { call.call({}) }
      assert_equal 1, @calls.length, name
    end
  end

  def test_only_the_api_path_itself_counts_as_a_keyed_send
    { "/campaigns" => 2, "/campaigns/c_1/test" => 2, "/events/send" => 2, "/events" => 1,
      "/automations/a_1/events/send" => 1, "/audiences/a_1/campaigns" => 1, "/campaigns/c_1/cancel" => 1 }.each do |path, n|
      outage_then_sent!
      begin
        SendDart::Client.request(:post, path, body: {}, options: { idempotency_key: "operation-1" })
      rescue SendDart::Error
        nil
      end
      assert_equal n, @calls.length, path
    end
    # A base URL with its own path is removed before matching.
    SendDart.base_url = "https://proxy.test/v2/api/"
    outage_then_sent!
    SendDart::Client.request(:post, "/campaigns/c_1/send", body: {}, options: { idempotency_key: "operation-1" })
    assert_equal 2, @calls.length
  end
end
