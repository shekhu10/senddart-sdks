# frozen_string_literal: true

require "net/http"
require "json"
require "uri"
require "time"

# Only CGI.escape is used. Ruby 4.0 removed the rest of the cgi library and
# warns on `require "cgi"`, so load the escape part alone where that is enough
# and fall back to the whole library on a Ruby whose cgi/escape lacks it.
begin
  require "cgi/escape"
rescue LoadError
  nil
end
require "cgi" unless defined?(CGI) && CGI.respond_to?(:escape)

module SendDart
  # Internal HTTP layer. Every resource funnels through Client.request;
  # tests stub Client.deliver to avoid the network.
  module Client
    module_function

    VERBS = {
      get: Net::HTTP::Get,
      post: Net::HTTP::Post,
      patch: Net::HTTP::Patch,
      put: Net::HTTP::Put,
      delete: Net::HTTP::Delete
    }.freeze

    # Only 429/503 are candidates; retry_allowed? also checks progress, the
    # error name of a 429, and whether a write was rejected before processing
    # or protected by a key.
    RETRYABLE_STATUSES = [429, 503].freeze

    # A 503 with one of these names was refused before anything was applied.
    PRE_APPLICATION_ERRORS = %w[service_unavailable sending_service_unavailable sending_configuration_unavailable
                                contacts_busy contacts_timeout].freeze

    # What a network failure looks like coming out of Net::HTTP: timeouts
    # (Net::OpenTimeout / Net::ReadTimeout / Net::WriteTimeout are all
    # Timeout::Error), DNS failures (SocketError), refused or reset
    # connections (SystemCallError, i.e. every Errno::*), a connection closed
    # mid-response (IOError / EOFError), TLS failures and malformed replies.
    # `deliver_with_retries` re-raises each as SendDart::NetworkError.
    NETWORK_ERRORS = [
      Timeout::Error, SocketError, SystemCallError, IOError, OpenSSL::SSL::SSLError,
      Net::ProtocolError, Net::HTTPBadResponse, Net::HTTPHeaderSyntaxError
    ].freeze

    # Requests the server works on for longer than the default 30 s timeout.
    # Each uses the larger of SendDart.timeout and its floor (seconds) as its
    # read timeout, so a slow but successful import or batch is not abandoned
    # half way (and then repeated by the caller). POST only; a disabled
    # timeout (0) stays disabled.
    TIMEOUT_FLOORS = [
      [%r{/emails/batch\z}, 120],
      [%r{/contacts/batch\z}, 120], # flat and /audiences/:id/contacts/batch
      [%r{/audiences/[^/]+/contacts/import(?:/preview)?\z}, 300],
      [%r{/audiences/[^/]+/contacts/import-sheet\z}, 120],
      [%r{/automations/[^/]+/ai\z}, 120],
      [%r{/segments/[^/]+/move\z}, 300]
    ].freeze

    # Writes the server deduplicates by Idempotency-Key (one answer per key for
    # 24h): POST /emails, /emails/batch, received-email reply/forward,
    # /campaigns, campaign test, follow-up create, send and continue,
    # /events/send, inbox reply/forward and inbox draft send. A generic 503 on
    # a write is retried only for these, and only when a non-blank key was
    # sent. Matched on the whole API path (the base URL's own path removed), so
    # POST /events (an event definition) and any longer path that merely ends
    # the same way are not retried.
    KEYED_SEND_PATH = %r{\A/(?:emails(?:/batch|/receiving/[^/]+/(?:reply|forward))?|campaigns(?:/[^/]+/(?:test|followups|send|continue))?|events/send|inboxes/[^/]+/(?:drafts/[^/]+/send|threads/[^/]+/emails/[^/]+/(?:reply|forward)))\z}

    # Upper bound (seconds) on any single backoff wait.
    MAX_BACKOFF_SECONDS = 30.0

    # `Idempotency-Key` is stored in a VARCHAR(255) column, so the API accepts
    # 1-255 characters measured after it trims the value — 255, not 256 — and
    # answers anything else with 400 invalid_idempotency_key. The header is
    # read by POST /emails, POST /emails/batch, received-email reply/forward,
    # campaign create, campaign follow-up create, campaign test sends,
    # campaign send and continue, event send (POST /events/send), and inbox
    # reply/forward/draft send. Do not rely on it elsewhere: an endpoint that
    # ignores it (POST /events, for one) creates a second resource on a retry.
    #
    # Exposed for discoverability only: the SDK sends the key as given and lets
    # the server be the authority.
    IDEMPOTENCY_KEY_MAX_LENGTH = 255

    # Thread.current key behind SendDart.last_response. Thread.current[] is
    # fiber-local, so concurrent threads (and fibers) never see each other's.
    LAST_RESPONSE_KEY = :senddart_last_response

    # Perform an API request and return the parsed JSON body (a Hash/Array),
    # or the raw body String when `raw: true` (binary download endpoints).
    # Raises SendDart::Error on any non-2xx response, and its subclass
    # SendDart::NetworkError when no response arrived at all.
    def request(verb, path, body: nil, query: nil, options: {}, raw: false)
      # Cleared first, so a call that fails without a response (missing key,
      # network error) never leaves an older call's headers behind.
      Thread.current[LAST_RESPONSE_KEY] = nil
      key = SendDart.api_key
      if key.nil? || key.to_s.strip.empty?
        raise SendDart::Error.new(
          'SendDart.api_key is not set. Configure it first: SendDart.api_key = "mb_xxxxxxxxx"',
          error_name: "missing_api_key"
        )
      end

      uri = URI.parse("#{SendDart.base_url.to_s.sub(%r{/+\z}, '')}#{path}")
      if query && !query.empty?
        uri.query = [uri.query, URI.encode_www_form(query)].compact.reject(&:empty?).join("&")
      end

      req = build_request(verb, uri, body, options, key)
      resp = deliver_with_retries(req, uri)
      handle_response(resp, raw: raw, response: record_response(resp))
    end

    # Snapshot the final attempt's status + headers as a SendDart::Response
    # and publish it as SendDart.last_response for the current thread.
    def record_response(resp)
      response = Response.from_http(resp)
      Thread.current[LAST_RESPONSE_KEY] = response
      response
    end

    # The single request chokepoint: both the JSON and raw/binary paths funnel
    # through here, so both get the timeout (applied inside deliver) and the
    # bounded 429/503 retry loop. Non-retryable responses return immediately.
    #
    # A network failure (timeout, DNS, refused/reset connection) is NEVER
    # retried — the request may already have been applied — and is re-raised
    # as SendDart::NetworkError with the original exception as its #cause.
    #
    # A Retry-After longer than MAX_BACKOFF_SECONDS is not waited out and not
    # retried early either: the response is returned as it is, so the caller
    # gets the error with the real wait on it (SendDart::Error#retry_after).
    def deliver_with_retries(req, uri)
      max = SendDart.max_retries.to_i
      attempt = 0
      loop do
        resp = begin
          deliver(req, uri)
        rescue *NETWORK_ERRORS => e
          raise SendDart::NetworkError.new("Network error: #{e.message} (#{e.class})")
        end
        code = resp.code.to_i
        return resp unless RETRYABLE_STATUSES.include?(code) && attempt < max && retry_allowed?(req, uri, code, resp.body)

        wait = retry_after_seconds(response_header(resp, "Retry-After"))
        return resp if wait && wait > MAX_BACKOFF_SECONDS

        wait ||= [MAX_BACKOFF_SECONDS, 0.5 * (2**attempt)].min
        backoff_sleep(wait) if wait.positive?
        attempt += 1
      end
    end

    def retry_allowed?(req, uri, status, raw)
      body = begin
        JSON.parse(raw.to_s)
      rescue JSON::ParserError
        {}
      end
      body = {} unless body.is_a?(Hash)
      return false if (body["id"].is_a?(String) && !body["id"].empty?) ||
                      (body["sent_count"].is_a?(Numeric) && body["sent_count"].positive?) ||
                      (body["sent"].is_a?(Array) && !body["sent"].empty?) ||
                      (body["reserved"].is_a?(Array) && !body["reserved"].empty?) ||
                      body["name"] == "batch_incomplete"
      return rate_limit_retryable?(body) if status == 429
      return true if status != 503 || %w[GET HEAD].include?(req.method)
      return true if PRE_APPLICATION_ERRORS.include?(body["name"])

      req.method == "POST" && !req["Idempotency-Key"].to_s.strip.empty? &&
        KEYED_SEND_PATH.match?(api_path(uri))
    end

    # The request's path without the base URL's own path ("/api/campaigns" →
    # "/campaigns"), which is what KEYED_SEND_PATH is written against.
    def api_path(uri)
      base = URI.parse(SendDart.base_url.to_s.sub(%r{/+\z}, "")).path.to_s
      uri.path.start_with?(base) ? uri.path[base.length..] : uri.path
    end

    # Which 429s waiting can cure: the request-rate limit, and a reputation
    # limit the server itself marks retryable. Every other 429 is a quota or
    # cap (daily_quota_exceeded, monthly_quota_exceeded, contact_limit_reached,
    # automation_quota_exceeded, ai_credits_exceeded, max_active_keys ...)
    # that the same request would only hit again.
    def rate_limit_retryable?(body)
      return true if body["name"] == "rate_limit_exceeded"

      body["name"] == "reputation_limit_exceeded" &&
        body["reputation"].is_a?(Hash) && body["reputation"]["retryable"] == true
    end

    # Wraps Kernel#sleep so tests can stub out the wait. Extracted so the
    # retry loop stays deterministic under test.
    def backoff_sleep(seconds)
      sleep(seconds)
    end

    # Read a response header without assuming the response object shape
    # (Net::HTTPResponse supports #[]; test doubles may not).
    def response_header(resp, name)
      return nil unless resp.respond_to?(:[])

      resp[name]
    rescue StandardError
      nil
    end

    # Parse a Retry-After header into a number of seconds to wait:
    # a numeric delta-seconds value, or an HTTP-date to wait until.
    # Negative is treated as 0. Not capped: deliver_with_retries declines to
    # retry at all when the wait exceeds MAX_BACKOFF_SECONDS.
    # Returns nil when the header is absent or unparseable.
    def retry_after_seconds(value)
      return nil if value.nil?

      str = value.to_s.strip
      return nil if str.empty?

      seconds =
        begin
          Float(str)
        rescue ArgumentError, TypeError
          begin
            Time.httpdate(str) - Time.now
          rescue ArgumentError
            return nil
          end
        end

      return nil unless seconds.finite?

      seconds.negative? ? 0.0 : seconds.to_f
    end

    def build_request(verb, uri, body, options, key)
      klass = VERBS.fetch(verb) { raise ArgumentError, "unsupported HTTP verb: #{verb.inspect}" }
      req = klass.new(uri)
      req["Authorization"] = "Bearer #{key}"
      req["User-Agent"] = "senddart-ruby/#{SendDart::VERSION}"
      req["Accept"] = "application/json"
      idem = idempotency_key(opt(options, :idempotency_key))
      req["Idempotency-Key"] = idem if idem
      unless body.nil?
        req["Content-Type"] = "application/json"
        req.body = JSON.generate(body)
      end
      req
    end

    # The single seam that touches the network (stub me in tests).
    #
    # Applies SendDart.timeout to the connect (open) and read phases; a
    # long-running route reads with the larger of that and its floor (see
    # TIMEOUT_FLOORS). A timeout of 0 turns the timeout off — Net::HTTP is told
    # nil, since leaving the options out would mean its own 60 s defaults.
    #
    # `max_retries: 0` switches off Net::HTTP's built-in transparent retry,
    # which re-sends GET/HEAD/PUT/DELETE once after a timeout or a reset
    # connection. A DELETE the server already applied would be applied again
    # (deleting an inbox thread twice purges it for good), so the documented
    # 429/503 policy above is the only retry there is.
    def deliver(req, uri)
      opts = { use_ssl: uri.scheme == "https", max_retries: 0 }
      t = SendDart.timeout
      if t.to_f > 0
        opts[:open_timeout] = t
        opts[:read_timeout] = [t, timeout_floor(req.method, uri.path)].max
      else
        opts[:open_timeout] = nil
        opts[:read_timeout] = nil
        opts[:write_timeout] = nil
      end
      Net::HTTP.start(uri.host, uri.port, **opts) do |http|
        http.request(req)
      end
    end

    # The read-timeout floor (seconds) of a long-running route, else 0.
    def timeout_floor(http_method, path)
      return 0 unless http_method.to_s.casecmp?("POST")

      match = TIMEOUT_FLOORS.find { |pattern, _| pattern.match?(path.to_s) }
      match ? match[1] : 0
    end

    def handle_response(resp, raw: false, response: nil)
      code = resp.code.to_i
      body = resp.body

      if code >= 200 && code < 300
        return body if raw
        return nil if body.nil? || body.empty?

        begin
          JSON.parse(body)
        rescue JSON::ParserError
          body
        end
      else
        parsed = begin
          JSON.parse(body.to_s)
        rescue JSON::ParserError, TypeError
          nil
        end
        parsed = {} unless parsed.is_a?(Hash)
        # The whole body rides along: plan/quota errors add `limit`, reputation
        # gates add `reputation`, and a partial batch failure adds
        # `sent`/`sent_count` (see SendDart::Error).
        raise SendDart::Error.new(
          parsed["message"] || "Request failed with status #{code}",
          status_code: code,
          error_name: parsed["name"] || "application_error",
          body: parsed,
          response: response
        )
      end
    end

    # Percent-encode one path segment so an id like "../api-keys" cannot
    # traverse the URL path (spaces become %20, "/" becomes %2F).
    #
    # An empty id, "." and ".." are refused before any request: none of them
    # survives as a segment ("/campaigns/" is the collection, "/campaigns/.."
    # the parent resource), so the call would land on a different endpoint
    # than the one asked for. Raises SendDart::Error `validation_error`
    # (status_code 0: nothing was sent).
    def path_escape(value)
      segment = value.to_s
      if segment.empty? || segment == "." || segment == ".."
        raise SendDart::Error.new(
          "SendDart: #{value.inspect} is not a usable id — a URL path segment cannot be empty, \".\" or \"..\".",
          status_code: 0,
          error_name: "validation_error"
        )
      end
      CGI.escape(segment).gsub("+", "%20")
    end

    # Normalize an `idempotency_key` option into the header value. nil/absent or
    # an empty string means "no header"; anything else is sent VERBATIM.
    #
    # The 1-255 bound (IDEMPOTENCY_KEY_MAX_LENGTH) is the server's to enforce —
    # it trims the value and answers an out-of-range key with
    # 400 invalid_idempotency_key. Checking here would only risk drifting from
    # the server, and would disagree with the other SendDart SDKs.
    def idempotency_key(value)
      return nil if value.nil?

      key = value.to_s
      key.empty? ? nil : key
    end

    # Read a hash param the SDK itself consumes, by symbol or string key and
    # in either spelling: the documented snake_case (`idempotency_key`,
    # `audience_id`) or the camelCase of the other SendDart SDKs
    # (`idempotencyKey`, `audienceId`). snake_case wins when both are given.
    # Accepting both means a mis-cased `idempotencyKey` can never be dropped
    # silently, which would turn a retry-safe send into a plain one.
    def opt(params, key)
      return nil unless params.is_a?(Hash)

      spellings(key).each do |name|
        return params[name] if params.key?(name)
        return params[name.to_s] if params.key?(name.to_s)
      end
      nil
    end

    # A copy of `params` without the given keys (symbol or string forms, in
    # either spelling — see `opt`).
    def without(params, *keys)
      strs = keys.flat_map { |k| spellings(k) }.map(&:to_s)
      params.reject { |k, _| strs.include?(k.to_s) }
    end

    # [:audience_id, :audienceId] for :audience_id; just [:domain] for :domain.
    def spellings(key)
      snake = key.to_sym
      camel = snake.to_s.gsub(/_([a-z0-9])/) { Regexp.last_match(1).upcase }.to_sym
      camel == snake ? [snake] : [snake, camel]
    end

    # Extract the cursor-pagination params ({ limit, after, before }).
    def pagination(params)
      q = {}
      %i[limit after before].each do |k|
        v = opt(params, k)
        q[k] = v unless v.nil?
      end
      q
    end

    # Copy the given keys out of `params` into a query hash, skipping the
    # ones the caller left out. Used to expose an endpoint's server-side
    # filters without forwarding unrelated params.
    def filters(params, *keys)
      keys.each_with_object({}) do |k, q|
        v = opt(params, k)
        q[k] = v unless v.nil?
      end
    end

    # Like `filters`, for list endpoints that take comma lists: an Array value
    # is sent comma-separated (`statuses`, `dimensions`, `from`...) instead
    # of as a repeated key.
    def list_filters(params, *keys)
      filters(params, *keys).transform_values { |v| v.is_a?(Array) ? v.join(",") : v }
    end

    # Domain-first guard: several resources require the sending domain.
    def require_domain!(params, context)
      v = opt(params, :domain)
      if v.nil? || v.to_s.strip.empty?
        raise ArgumentError,
              "#{context} requires `domain` — the sending domain whose contact pool it targets, " \
              'e.g. { domain: "yourdomain.com", ... }'
      end
      v
    end
  end
end
