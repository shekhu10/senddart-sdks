# frozen_string_literal: true

require "test_helper"

# Response headers (SendDart.last_response / Error#response) and the
# SendDart.paginate auto-pager.
class ResponseTest < Minitest::Test
  include ClientStubHelper

  RATE_HEADERS = {
    "RateLimit-Limit" => "30",
    "RateLimit-Remaining" => "0",
    "RateLimit-Reset" => "41",
    "Retry-After" => "7"
  }.freeze

  def teardown
    SendDart.max_retries = nil
    super
  end

  def test_last_response_is_nil_before_any_call
    assert_nil SendDart.last_response
  end

  def test_last_response_exposes_status_headers_and_rate_limit_on_success
    stub_response!(200, { "id" => "em_1" }, RATE_HEADERS.merge("RateLimit-Remaining" => "29", "X-Request-Id" => "req_1"))
    SendDart::Emails.send({ from: "a@yourdomain.com", to: ["delivered@test.senddart.com"], subject: "s", html: "h" })

    res = SendDart.last_response
    assert_instance_of SendDart::Response, res
    assert_equal 200, res.status_code
    assert_equal "29", res["RateLimit-Remaining"]
    assert_equal "29", res["ratelimit-remaining"]
    assert_equal "req_1", res.headers["x-request-id"]
    assert res.headers.frozen?

    rl = res.rate_limit
    assert_equal 30, rl.limit
    assert_equal 29, rl.remaining
    assert_equal 41, rl.reset
    assert_equal 7.0, rl.retry_after
  end

  def test_rate_limit_fields_are_nil_when_headers_are_absent
    SendDart::Domains.list
    rl = SendDart.last_response.rate_limit
    assert_equal({}, SendDart.last_response.headers)
    assert_nil rl.limit
    assert_nil rl.remaining
    assert_nil rl.reset
    assert_nil rl.retry_after
  end

  def test_error_carries_the_failed_response_headers_on_a_429
    SendDart.max_retries = 0
    stub_response!(429, { "statusCode" => 429, "name" => "rate_limit_exceeded", "message" => "Slow down." },
                   RATE_HEADERS)
    err = assert_raises(SendDart::Error) do
      SendDart::Emails.send({ from: "a@yourdomain.com", to: ["b@c.com"], subject: "s", html: "h" })
    end
    assert_equal 429, err.status_code
    assert_equal 429, err.response.status_code
    assert_equal "0", err.headers["ratelimit-remaining"]
    assert_equal 0, err.rate_limit.remaining
    assert_equal 41, err.rate_limit.reset
    assert_equal 7.0, err.rate_limit.retry_after
    assert_same err.response, SendDart.last_response
  end

  def test_error_raised_before_a_request_has_no_response
    SendDart::Domains.list
    refute_nil SendDart.last_response
    SendDart.api_key = nil
    err = assert_raises(SendDart::Error) { SendDart::Emails.list }
    assert_nil err.response
    assert_equal({}, err.headers)
    assert_nil err.rate_limit
    assert_nil SendDart.last_response, "a call without a response must not leave stale headers"
  end

  def test_retry_after_http_date_is_parsed_to_seconds
    future = (Time.now + 120).httpdate
    stub_response!(200, {}, { "Retry-After" => future })
    SendDart::Domains.list
    secs = SendDart.last_response.rate_limit.retry_after
    assert_in_delta 120, secs, 5
  end

  def test_last_response_is_per_thread
    stub_response!(200, {}, { "RateLimit-Remaining" => "5" })
    SendDart::Domains.list
    other = Thread.new { SendDart.last_response }.value
    assert_nil other
    assert_equal 5, SendDart.last_response.rate_limit.remaining
  end

  # --- SendDart.paginate ---------------------------------------------------

  # Script a sequence of list pages; each deliver call returns the next one.
  def stub_pages!(pages)
    queue = pages.map { |p| FakeResponse.new("200", JSON.generate(p), {}) }
    requests = @requests
    @original_deliver ||= SendDart::Client.method(:deliver)
    SendDart::Client.define_singleton_method(:deliver) do |req, uri|
      requests << { request: req, uri: uri }
      queue.shift
    end
  end

  def page(ids, has_more)
    { "object" => "list", "has_more" => has_more, "data" => ids.map { |id| { "id" => id } } }
  end

  def request_paths
    @requests.map { |r| r[:request].path.delete_prefix("/api") }
  end

  def test_paginate_walks_every_page_with_the_last_id_as_after
    stub_pages!([page(%w[c1 c2], true), page(%w[c3 c4], true), page(%w[c5], false)])
    ids = SendDart.paginate(SendDart::Campaigns.method(:list), { limit: 2 }).map { |c| c["id"] }
    assert_equal %w[c1 c2 c3 c4 c5], ids
    assert_equal ["/campaigns?limit=2", "/campaigns?limit=2&after=c2", "/campaigns?limit=2&after=c4"], request_paths
  end

  def test_paginate_is_lazy
    stub_pages!([page(%w[c1 c2], true), page(%w[c3], false)])
    enum = SendDart.paginate(SendDart::Campaigns.method(:list), { limit: 2 })
    assert_instance_of Enumerator, enum
    assert_empty @requests
    assert_equal %w[c1], enum.first(1).map { |c| c["id"] }
    assert_equal 1, @requests.size
  end

  def test_paginate_block_form_and_starting_cursor
    stub_pages!([page(%w[k5 k6], true), page([], false)])
    items = SendDart.paginate({ limit: 2, after: "k4" }) { |p| SendDart::Segments.contacts("seg_1", p) }.to_a
    assert_equal %w[k5 k6], items.map { |c| c["id"] }
    assert_equal ["/segments/seg_1/contacts?limit=2&after=k4", "/segments/seg_1/contacts?limit=2&after=k6"],
                 request_paths
  end

  def test_paginate_keeps_filters_and_string_keyed_params
    stub_pages!([page(%w[e1], true), page(%w[e2], false)])
    SendDart.paginate(SendDart::Emails.method(:list), { "limit" => 1, "status" => "bounced" }).to_a
    assert_equal ["/emails?limit=1&status=bounced", "/emails?limit=1&after=e1&status=bounced"], request_paths
  end

  # Poll rows have no "id"; they are keyed (and paged) by "email_id".
  def test_paginate_falls_back_to_email_id_for_rows_without_an_id
    poll = ->(email_id) { { "object" => "poll", "email_id" => email_id, "responses" => 3 } }
    stub_pages!([{ "object" => "list", "has_more" => true, "data" => [poll.call("em_1"), poll.call("em_2")] },
                 { "object" => "list", "has_more" => false, "data" => [poll.call("em_3")] }])
    rows = SendDart.paginate(SendDart::Polls.method(:list), { limit: 2 }).to_a
    assert_equal %w[em_1 em_2 em_3], rows.map { |r| r["email_id"] }
    assert_equal ["/polls?limit=2", "/polls?limit=2&after=em_2"], request_paths
  end

  def test_paginate_prefers_id_over_email_id
    stub_pages!([{ "has_more" => true, "data" => [{ "id" => "row_1", "email_id" => "em_9" }] }, page([], false)])
    SendDart.paginate(SendDart::Campaigns.method(:list), { limit: 1 }).to_a
    assert_equal ["/campaigns?limit=1", "/campaigns?limit=1&after=row_1"], request_paths
  end

  # has_more with nothing to continue from used to end the walk quietly,
  # handing back a partial list as though it were complete.
  def test_paginate_raises_when_has_more_but_no_cursor
    [[{ "name" => "no id here" }], [{ "id" => "" }], [{ "id" => nil, "email_id" => nil }], ["not a row"], []].each do |data|
      stub_pages!([{ "object" => "list", "has_more" => true, "data" => data }, page(%w[never], false)])
      yielded = []
      err = assert_raises(SendDart::Error, data.inspect) do
        SendDart.paginate(SendDart::Campaigns.method(:list), { limit: 1 }).each { |row| yielded << row }
      end
      assert_equal "pagination_error", err.name
      assert_equal 0, err.status_code
      assert_equal data, yielded, "the rows of the page that did arrive are still yielded first"
      assert_equal 1, @requests.size
      @requests.clear
    end
  end

  # A server that ignores `after` would hand back the same page for ever.
  def test_paginate_stops_when_the_cursor_repeats
    stub_pages!([page(%w[c1 c2], true), page(%w[c1 c2], true), page(%w[c1 c2], true)])
    ids = SendDart.paginate(SendDart::Campaigns.method(:list), { limit: 2 }).map { |c| c["id"] }
    assert_equal %w[c1 c2 c1 c2], ids
    assert_equal 2, @requests.size

    @requests.clear
    stub_pages!([page(%w[k4], true), page(%w[k9], false)])
    SendDart.paginate(SendDart::Campaigns.method(:list), { limit: 1, after: "k4" }).to_a
    assert_equal 1, @requests.size, "a first page ending on the starting cursor is not requested again"
  end

  def test_paginate_ends_quietly_when_has_more_is_false
    stub_pages!([{ "object" => "list", "has_more" => false, "data" => [{ "name" => "no id" }] }])
    assert_equal 1, SendDart.paginate(SendDart::Campaigns.method(:list)).to_a.size
    stub_pages!([{ "object" => "list", "data" => [] }])
    assert_empty SendDart.paginate(SendDart::Campaigns.method(:list)).to_a
  end

  def test_paginate_rejects_before_and_bad_arguments
    assert_raises(ArgumentError) { SendDart.paginate(SendDart::Campaigns.method(:list), { before: "c9" }) }
    assert_raises(ArgumentError) { SendDart.paginate }
    assert_raises(ArgumentError) { SendDart.paginate(SendDart::Campaigns.method(:list)) { |p| p } }
    assert_empty @requests
  end
end
