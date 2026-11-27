# frozen_string_literal: true

require "test_helper"

# Exercises the 429/503 retry loop and timeout wiring at the single request
# chokepoint (SendDart::Client.deliver_with_retries). Stubs deliver to hand
# back a scripted sequence of responses, and stubs backoff_sleep so the loop
# runs instantly while recording the waits it chose.
class RetryTest < Minitest::Test
  # A minimal stand-in for Net::HTTPResponse: code, body, and header lookup.
  class FakeResp
    def initialize(code, body: "{}", headers: {})
      @code = code.to_s
      @body = body
      @headers = headers
    end

    attr_reader :code, :body

    def [](name)
      @headers[name]
    end

    # Like Net::HTTPResponse: lets the raised error carry the response headers.
    def each_header
      @headers.each { |name, value| yield name.to_s.downcase, value }
    end
  end

  def setup
    SendDart.api_key = "mb_test_key_123"
    SendDart.base_url = nil
    SendDart.timeout = nil
    SendDart.max_retries = nil
    @original_deliver = SendDart::Client.method(:deliver)
    @original_sleep = SendDart::Client.method(:backoff_sleep)
    @waits = []
    waits = @waits
    SendDart::Client.define_singleton_method(:backoff_sleep) { |s| waits << s }
  end

  def teardown
    orig_deliver = @original_deliver
    orig_sleep = @original_sleep
    SendDart::Client.define_singleton_method(:deliver) { |req, uri| orig_deliver.call(req, uri) }
    SendDart::Client.define_singleton_method(:backoff_sleep) { |s| orig_sleep.call(s) }
    SendDart.api_key = nil
    SendDart.base_url = nil
    SendDart.timeout = nil
    SendDart.max_retries = nil
  end

  # Queue a list of FakeResp; each deliver call pops the next one.
  def stub_sequence!(responses)
    queue = responses.dup
    calls = []
    @calls = calls
    SendDart::Client.define_singleton_method(:deliver) do |req, uri|
      calls << [req, uri]
      queue.shift
    end
  end

  def test_retries_503_then_succeeds
    stub_sequence!([FakeResp.new(503), FakeResp.new(200, body: '{"id":"ok"}')])
    result = SendDart::Client.request(:get, "/emails/e_1")
    assert_equal "ok", result["id"]
    assert_equal 2, @calls.length            # one retry
    assert_equal [0.5], @waits               # exp backoff, attempt 0 => 0.5s
  end

  RATE_LIMITED = '{"statusCode":429,"name":"rate_limit_exceeded","message":"Slow down."}'

  def test_retries_429_and_honors_retry_after_header
    stub_sequence!([FakeResp.new(429, body: RATE_LIMITED, headers: { "Retry-After" => "2" }),
                    FakeResp.new(200, body: '{"id":"ok"}')])
    SendDart::Client.request(:get, "/emails/e_1")
    assert_equal [2.0], @waits               # numeric Retry-After honored
  end

  # A Retry-After of exactly the 30 s cap is still waited out and retried.
  def test_retry_after_at_the_cap_is_honored
    stub_sequence!([FakeResp.new(503, headers: { "Retry-After" => "30" }),
                    FakeResp.new(200)])
    SendDart::Client.request(:get, "/emails/e_1")
    assert_equal [30.0], @waits
    assert_equal 2, @calls.length
  end

  # Past the cap the SDK neither sleeps 30 s nor retries early (which would
  # only be refused again): the error comes back at once, carrying the wait.
  def test_retry_after_over_the_cap_surfaces_the_error_without_sleeping
    [[429, RATE_LIMITED], [503, "{}"]].each do |status, body|
      @waits.clear
      stub_sequence!([FakeResp.new(status, body: body, headers: { "Retry-After" => "999" }),
                      FakeResp.new(200, body: '{"id":"ok"}')])
      err = assert_raises(SendDart::Error) { SendDart::Client.request(:get, "/emails/e_1") }
      assert_equal status, err.status_code
      assert_equal 999.0, err.retry_after
      assert_equal 999.0, err.rate_limit.retry_after
      assert_equal 1, @calls.length, "#{status}: not retried"
      assert_empty @waits, "#{status}: no sleep"
    end
  end

  # Waiting cannot cure a quota or a cap: the same request would only be
  # refused again, twice more, before the caller hears about it.
  PERMANENT_429S = %w[daily_quota_exceeded monthly_quota_exceeded contact_limit_reached
                      automation_quota_exceeded ai_credits_exceeded max_active_keys].freeze

  def test_permanent_quota_429s_are_never_retried
    PERMANENT_429S.each do |name|
      stub_sequence!([FakeResp.new(429, body: JSON.generate("statusCode" => 429, "name" => name, "message" => "x"),
                                   headers: { "Retry-After" => "1" }),
                      FakeResp.new(200, body: '{"id":"ok"}')])
      err = assert_raises(SendDart::Error, name) { SendDart::Client.request(:post, "/emails", body: {}) }
      assert_equal name, err.name
      assert_equal 429, err.status_code
      assert_equal 1, @calls.length, name
    end
    assert_empty @waits
  end

  def test_a_429_without_a_rate_limit_name_is_not_retried
    ["{}", "proxy says no", '{"name":"something_new"}'].each do |body|
      stub_sequence!([FakeResp.new(429, body: body), FakeResp.new(200)])
      assert_raises(SendDart::Error) { SendDart::Client.request(:get, "/emails/e_1") }
      assert_equal 1, @calls.length, body
    end
    assert_empty @waits
  end

  def test_reputation_limit_429_is_retried_only_when_marked_retryable
    limited = lambda do |reputation|
      JSON.generate({ "statusCode" => 429, "name" => "reputation_limit_exceeded", "message" => "x" }
                      .merge(reputation ? { "reputation" => reputation } : {}))
    end
    stub_sequence!([FakeResp.new(429, body: limited.call({ "retryable" => true, "scope" => "domain" })),
                    FakeResp.new(200, body: '{"id":"ok"}')])
    assert_equal "ok", SendDart::Client.request(:post, "/emails", body: {})["id"]
    assert_equal 2, @calls.length

    [{ "retryable" => false }, { "retryable" => "true" }, { "scope" => "tenant" }, nil].each do |reputation|
      stub_sequence!([FakeResp.new(429, body: limited.call(reputation)), FakeResp.new(200)])
      assert_raises(SendDart::Error) { SendDart::Client.request(:post, "/emails", body: {}) }
      assert_equal 1, @calls.length, reputation.inspect
    end
  end

  # --- network failures ----------------------------------------------------

  def stub_raising!(error)
    calls = []
    @calls = calls
    SendDart::Client.define_singleton_method(:deliver) do |req, uri|
      calls << [req, uri]
      raise error
    end
  end

  def test_network_failures_raise_network_error_and_are_never_retried
    [Net::ReadTimeout.new, Net::OpenTimeout.new("execution expired"), SocketError.new("getaddrinfo: nodename nor servname provided"),
     Errno::ECONNRESET.new, Errno::ECONNREFUSED.new, EOFError.new("end of file reached"),
     OpenSSL::SSL::SSLError.new("handshake failed")].each do |failure|
      stub_raising!(failure)
      err = assert_raises(SendDart::NetworkError, failure.class.name) do
        SendDart::Emails.send({ from: "a@yourdomain.com", to: ["b@yourdomain.com"], subject: "s", html: "h" },
                              { idempotency_key: "order-1" })
      end
      assert_kind_of SendDart::Error, err    # `rescue SendDart::Error` catches it
      assert_equal "network_error", err.name
      assert_equal "network_error", err.error_name
      assert_equal 0, err.status_code
      assert_nil err.response
      assert_same failure, err.cause         # the original exception is kept
      assert_includes err.message, failure.class.name
      assert_equal 1, @calls.length, "#{failure.class}: a keyed POST is still not re-sent after a network error"
      assert_nil SendDart.last_response
    end
    assert_empty @waits
  end

  def test_rescue_senddart_error_catches_a_timeout
    stub_raising!(Net::ReadTimeout.new)
    caught = begin
      SendDart::Emails.get("em_1")
    rescue SendDart::Error => e
      e
    end
    assert_instance_of SendDart::NetworkError, caught
  end

  def test_errors_that_are_not_network_failures_pass_through_unchanged
    stub_raising!(ArgumentError.new("a bug, not the network"))
    assert_raises(ArgumentError) { SendDart::Emails.get("em_1") }
  end

  # A real socket, because the re-send being ruled out is Net::HTTP's own:
  # with its default max_retries (1) it transparently repeats GET, PUT and
  # DELETE once after a read timeout. The server below accepts every
  # connection, reads the request and never answers.
  def test_a_timed_out_delete_is_attempted_exactly_once
    require "socket"
    begin
      server = TCPServer.new("127.0.0.1", 0)
    rescue SystemCallError => e
      skip "cannot listen on the loopback interface here (#{e.class})"
    end
    received = Queue.new
    held = []
    acceptor = Thread.new do
      loop do
        socket = server.accept
        held << socket
        request_line = socket.gets.to_s
        nil while (line = socket.gets) && line != "\r\n"
        received << request_line
      end
    rescue IOError, SystemCallError
      nil # the listener was closed by the ensure below
    end

    SendDart.base_url = "http://127.0.0.1:#{server.addr[1]}/api"
    SendDart.timeout = 0.3
    err = assert_raises(SendDart::NetworkError) { SendDart::Inboxes::Threads.delete("inb_1", "thr_1") }
    assert_kind_of Timeout::Error, err.cause
    sleep 0.2 # a second attempt, had there been one, has reached the server by now
    assert_equal 1, received.size, "the DELETE reached the server exactly once"
    assert_match %r{\ADELETE /api/inboxes/inb_1/threads/thr_1 }, received.pop
  ensure
    server&.close
    acceptor&.kill
    held&.each { |socket| socket.close unless socket.closed? }
  end

  # --- timeouts ------------------------------------------------------------

  # Capture the options the SDK hands Net::HTTP.start, without connecting.
  def capture_http_options
    captured = []
    Net::HTTP.singleton_class.send(:alias_method, :__orig_start, :start)
    Net::HTTP.define_singleton_method(:start) do |_host, _port, *_args, **opts, &_blk|
      captured << opts
      RetryTest::FakeResp.new(200, body: '{"id":"ok"}')
    end
    yield
    captured
  ensure
    Net::HTTP.singleton_class.send(:alias_method, :start, :__orig_start)
  end

  def test_net_http_transparent_retry_is_switched_off
    opts = capture_http_options { SendDart::Inboxes::Threads.delete("inb_1", "thr_1") }.last
    assert_equal 0, opts[:max_retries]
    assert_respond_to Net::HTTP.new("127.0.0.1"), :max_retries= # the option is a real Net::HTTP setter
  end

  def test_timeout_zero_disables_the_timeout
    [0, 0.0].each do |off|
      SendDart.timeout = off
      opts = capture_http_options { SendDart::Client.request(:post, "/emails/batch", body: []) }.last
      assert opts.key?(:open_timeout) && opts.key?(:read_timeout), "nil must be passed, not left to Net::HTTP's 60 s default"
      assert_nil opts[:open_timeout]
      assert_nil opts[:read_timeout]
      assert_nil opts[:write_timeout]
    end
  end

  def test_timeout_nil_restores_the_default
    SendDart.timeout = 5
    SendDart.timeout = nil
    assert_equal SendDart::DEFAULT_TIMEOUT, SendDart.timeout
    opts = capture_http_options { SendDart::Client.request(:get, "/emails/e_1") }.last
    assert_equal 30, opts[:open_timeout]
    assert_equal 30, opts[:read_timeout]
  end

  LONG_RUNNING = {
    "/emails/batch" => 120,
    "/contacts/batch" => 120,
    "/audiences/aud_1/contacts/batch" => 120,
    "/audiences/aud_1/contacts/import" => 300,
    "/audiences/aud_1/contacts/import/preview" => 300,
    "/audiences/aud_1/contacts/import-sheet" => 120,
    "/automations/auto_1/ai" => 120,
    "/segments/seg_1/move" => 300
  }.freeze

  def test_long_running_routes_read_with_a_timeout_floor
    LONG_RUNNING.each do |path, floor|
      opts = capture_http_options { SendDart::Client.request(:post, path, body: {}, query: { on_conflict: "skip" }) }.last
      assert_equal floor, opts[:read_timeout], path
      assert_equal 30, opts[:open_timeout], "#{path}: connecting keeps the configured timeout"
    end
  end

  def test_a_longer_configured_timeout_wins_over_the_floor
    SendDart.timeout = 600
    LONG_RUNNING.each_key do |path|
      opts = capture_http_options { SendDart::Client.request(:post, path, body: {}) }.last
      assert_equal 600, opts[:read_timeout], path
    end
  end

  def test_the_floor_applies_to_those_posts_only
    SendDart.timeout = 12
    { get: ["/emails/batch", "/segments/seg_1/move", "/audiences/aud_1/contacts/import"],
      post: ["/emails", "/audiences/aud_1/contacts/import/upload", "/audiences/aud_1/contacts", "/segments",
             "/automations/auto_1/steps", "/contacts/c_1/segments/move"] }.each do |verb, paths|
      paths.each do |path|
        opts = capture_http_options { SendDart::Client.request(verb, path, body: verb == :post ? {} : nil) }.last
        assert_equal 12, opts[:read_timeout], "#{verb} #{path}"
      end
    end
  end

  def test_resource_methods_reach_the_floored_routes
    calls = {
      -> { SendDart::Batch.send([{ to: "a@yourdomain.com" }]) } => 120,
      -> { SendDart::Emails.batch([{ to: "a@yourdomain.com" }]) } => 120,
      -> { SendDart::Contacts.batch({ domain: "yourdomain.com", contacts: [] }) } => 120,
      -> { SendDart::Contacts.batch({ audience_id: "aud_1", contacts: [], on_conflict: "skip" }) } => 120,
      -> { SendDart::Contacts.import({ audience_id: "aud_1", csv: "email\na@b.com", segment_id: "seg_1" }) } => 300,
      -> { SendDart::Contacts.preview_import({ audience_id: "aud_1", storage_key: "k" }) } => 300,
      -> { SendDart::Audiences.import_sheet("aud_1", { url: "https://docs.google.com/x" }) } => 120,
      -> { SendDart::Automations.create_with_ai("auto_1", { prompt: "welcome series" }) } => 120,
      -> { SendDart::Segments.move("seg_1", { destination_id: "seg_2", all: true }) } => 300
    }
    calls.each do |call, floor|
      assert_equal floor, capture_http_options(&call).last[:read_timeout]
    end
  end

  def test_exhausts_retries_and_raises_last_error
    stub_sequence!([FakeResp.new(503), FakeResp.new(503), FakeResp.new(503)])
    err = assert_raises(SendDart::Error) { SendDart::Client.request(:get, "/emails/e_1") }
    assert_equal 503, err.status_code
    assert_equal 3, @calls.length            # default max_retries 2 => 3 attempts
    assert_equal [0.5, 1.0], @waits          # exponential backoff between tries
  end

  def test_max_retries_zero_disables_retry
    SendDart.max_retries = 0
    stub_sequence!([FakeResp.new(503)])
    assert_raises(SendDart::Error) { SendDart::Client.request(:get, "/emails/e_1") }
    assert_equal 1, @calls.length            # no retry
    assert_empty @waits
  end

  def test_non_retryable_status_is_not_retried
    stub_sequence!([FakeResp.new(500, body: '{"message":"boom"}')])
    assert_raises(SendDart::Error) { SendDart::Client.request(:get, "/emails/e_1") }
    assert_equal 1, @calls.length            # 500 is not retryable
    assert_empty @waits
  end

  def test_timeout_applied_to_deliver_options
    # Verify the timeout reaches Net::HTTP.start by intercepting it.
    SendDart.timeout = 12
    captured = {}
    Net::HTTP.singleton_class.send(:alias_method, :__orig_start, :start)
    Net::HTTP.define_singleton_method(:start) do |host, port, *args, **opts, &blk|
      captured.merge!(opts)
      # Do not actually connect; return a fake success response.
      RetryTest::FakeResp.new(200, body: '{"id":"ok"}')
    end
    SendDart::Client.request(:get, "/emails/e_1")
    assert_equal 12, captured[:open_timeout]
    assert_equal 12, captured[:read_timeout]
  ensure
    Net::HTTP.singleton_class.send(:alias_method, :start, :__orig_start)
  end
end
