# frozen_string_literal: true

require "net/http"
require "json"
require "uri"
require "cgi"
require "time"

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

    # Only 429/503 are candidates; retry_allowed? also checks progress and
    # whether a write was rejected before processing or protected by a key.
    RETRYABLE_STATUSES = [429, 503].freeze

    # Sends the server deduplicates by Idempotency-Key (one send per key for
    # 24h): POST /emails, /emails/batch, received-email reply/forward, inbox
    # reply/forward and inbox draft send. A generic 503 on a write is retried
    # only for these, and only when a non-blank key was sent.
    KEYED_SEND_PATH = %r{/(?:emails(?:/batch|/receiving/[^/]+/(?:reply|forward))?|inboxes/[^/]+/(?:drafts/[^/]+/send|threads/[^/]+/emails/[^/]+/(?:reply|forward)))\z}

    # Upper bound (seconds) on any single backoff wait.
    MAX_BACKOFF_SECONDS = 30.0

    # `Idempotency-Key` is stored in a VARCHAR(255) column, so the API accepts
    # 1-255 characters measured after it trims the value — 255, not 256 — and
    # answers anything else with 400 invalid_idempotency_key. Only
    # POST /emails, POST /emails/batch, received-email reply/forward, campaign test sends, and inbox
    # reply/forward/draft send read the header; every other endpoint ignores it, so a retry there
    # creates a second resource.
    #
    # Exposed for discoverability only: the SDK sends the key as given and lets
    # the server be the authority.
    IDEMPOTENCY_KEY_MAX_LENGTH = 255

    # Thread.current key behind SendDart.last_response. Thread.current[] is
    # fiber-local, so concurrent threads (and fibers) never see each other's.
    LAST_RESPONSE_KEY = :senddart_last_response

    # Perform an API request and return the parsed JSON body (a Hash/Array),
    # or the raw body String when `raw: true` (binary download endpoints).
    # Raises SendDart::Error on any non-2xx response.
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
    # bounded 429/503 retry loop. Non-retryable responses return immediately;
    # network/timeout errors are NOT caught here (they propagate as before).
    def deliver_with_retries(req, uri)
      max = SendDart.max_retries.to_i
      attempt = 0
      loop do
        resp = deliver(req, uri)
        code = resp.code.to_i
        return resp unless RETRYABLE_STATUSES.include?(code) && attempt < max && retry_allowed?(req, uri, code, resp.body)

        wait = retry_after_seconds(response_header(resp, "Retry-After"))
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
      return true if status != 503 || %w[GET HEAD].include?(req.method)
      return true if %w[service_unavailable sending_service_unavailable sending_configuration_unavailable contacts_busy contacts_timeout].include?(body["name"])

      req.method == "POST" && !req["Idempotency-Key"].to_s.strip.empty? &&
        KEYED_SEND_PATH.match?(uri.path)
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
    # Negative is treated as 0, and the wait is capped at 30 seconds.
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
      seconds = 0.0 if seconds.negative?
      [seconds.to_f, MAX_BACKOFF_SECONDS].min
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
    # Applies the configured open/read timeout; 0 or nil means "no timeout".
    def deliver(req, uri)
      opts = { use_ssl: uri.scheme == "https" }
      t = SendDart.timeout
      if !t.nil? && t.to_f > 0
        opts[:open_timeout] = t
        opts[:read_timeout] = t
      end
      Net::HTTP.start(uri.host, uri.port, **opts) do |http|
        http.request(req)
      end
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
    def path_escape(value)
      CGI.escape(value.to_s).gsub("+", "%20")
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

    # Read a hash param by symbol or string key.
    def opt(params, key)
      return nil unless params.is_a?(Hash)

      params.key?(key) ? params[key] : params[key.to_s]
    end

    # A copy of `params` without the given keys (symbol or string forms).
    def without(params, *keys)
      strs = keys.map(&:to_s)
      params.reject { |k, _| strs.include?(k.to_s) }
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
