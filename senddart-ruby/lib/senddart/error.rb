# frozen_string_literal: true

module SendDart
  # Raised for every non-2xx API response (and, as the subclass
  # SendDart::NetworkError, when no response arrived). Mirrors the API error
  # shape { statusCode, name, message }:
  #
  #   begin
  #     SendDart::Emails.send(params)
  #   rescue SendDart::Error => e
  #     e.status_code # => 422
  #     e.name        # => "validation_error"
  #     e.message     # => "The `from` address must use a verified domain."
  #   end
  #
  # Match on #name, never on #message — messages are scrubbed of provider
  # identifiers server-side and are not a stable contract. A handler may also
  # answer with a status other than the one a name usually maps to, so read
  # #status_code rather than assuming one from the name.
  #
  # Some errors carry additive fields on top of those three. The whole parsed
  # body is kept on #body, with the common extras surfaced as readers that
  # return nil on an ordinary error:
  #
  #   rescue SendDart::Error => e
  #     if (cap = e.limit)                   # WHICH quota ran out
  #       cap["kind"]                        # => "emails_daily"
  #       cap["used"]; cap["limit"]          # => 100, 100
  #       cap.dig("next_plan", "name")       # => "Pro"
  #     end
  #     e.reputation                         # reputation gates
  #     e.sent                               # a batch that failed part way through
  #     e.sent_count                         #   — do NOT resend these
  #     e.failed_index; e.errors             # which email stopped it; [{ "index", "name", "message" }]
  #     e.waiting; e.oldest                  # 409 waiting_enrollments
  #     e.rate_limit&.retry_after            # parsed response headers
  #     e.retry_after                        # the same Retry-After, in seconds
  #   end
  class Error < StandardError
    attr_reader :status_code, :error_name

    # The full parsed error body ({} when the response was not a JSON object).
    # Read it for any additive field newer than this SDK version.
    attr_reader :body

    # The SendDart::Response (status + headers) of the failed request, or nil
    # for an error raised before any request went out (e.g. missing_api_key).
    attr_reader :response

    def initialize(message = nil, status_code: nil, error_name: nil, body: nil, response: nil)
      super(message)
      @status_code = status_code
      @error_name = error_name
      @body = body.is_a?(Hash) ? body : {}
      @response = response
    end

    # The failed response's headers (lower-cased keys), {} when there was none.
    def headers
      @response ? @response.headers : {}
    end

    # The parsed RateLimit-* / Retry-After headers (a SendDart::RateLimit),
    # or nil when there was no response. Most useful on a 429:
    #
    #   rescue SendDart::Error => e
    #     sleep(e.rate_limit.retry_after || 1) if e.status_code == 429
    def rate_limit
      @response&.rate_limit
    end

    # Seconds the server asked the caller to wait (the Retry-After header, a
    # delta or an HTTP-date converted; never capped), or nil when it sent none.
    # Set on a 429/503 the SDK did not retry — including one whose Retry-After
    # is longer than the 30 s the SDK is willing to sleep, which is raised at
    # once instead of being retried early.
    def retry_after
      rate_limit&.retry_after
    end

    # How many contacts are waiting, on a 409 `waiting_enrollments` (enabling
    # an automation whose contacts have waited over an hour), else nil.
    # Repeat Automations.update with `on_waiting: "resume"` (run their next
    # step now) or `"skip_waiting"` (skip them; enable for new contacts only).
    def waiting
      value = @body["waiting"]
      value.is_a?(Integer) ? value : nil
    end

    # ISO 8601 time the longest-waiting contact started waiting, on a 409
    # `waiting_enrollments`, else nil (also nil when the API sent null).
    def oldest
      value = @body["oldest"]
      value.is_a?(String) ? value : nil
    end

    # The API error `name` (e.g. "validation_error", "not_found").
    def name
      @error_name
    end

    # Original email for a failed or unconfirmed send; inspect before resending.
    def id
      value = @body["id"]
      value.is_a?(String) ? value : nil
    end

    # Reserved prefix, including uncertain sends. Never automatically resend it.
    def reserved
      value = @body["reserved"]
      value.is_a?(Array) ? value : nil
    end

    # The never-attempted tail; distinct from uncertain reserved items.
    def unsent_count
      value = @body["unsent_count"]
      value.is_a?(Integer) ? value : nil
    end

    # The plan/quota cap this request hit, else nil. Carried by
    # plan_limit_reached, every *_quota_exceeded, contact_limit_reached and
    # ai_credits_exceeded — it says WHICH quota ran out, how much of it was
    # used, and the cheapest plan that would fit.
    def limit
      hash_field("limit")
    end

    # The reputation-gate detail on reputation_paused /
    # reputation_limit_exceeded, else nil. Carries at least "retryable" and
    # "scope" ("tenant" | "domain" | "platform"); every other key is
    # optional: "status", "scope_key", "hourly_limit", "daily_limit",
    # "hourly_used", "daily_used", "retry_at", "support_email" and, from
    # 1.3.0, "reason" (see SendDart::Reputation::REASONS), "cause"
    # ("complaints" | "bounces" | "review" | nil), "stage", "max_stage",
    # "requested", "limit_window" ("hourly" | "daily"), "next_stage" (the
    # SendDart::Reputation.get shape, or nil), "lifted_by" and "lifts_when".
    # Enum-like values are plain Strings, so a value newer than this SDK
    # reads through.
    def reputation
      hash_field("reputation")
    end

    # The emails that were already sent before a batch failed part way through
    # (POST /emails/batch with an idempotency_key), else nil. Do NOT resend them.
    def sent
      value = @body["sent"]
      value.is_a?(Array) ? value : nil
    end

    # How many emails went out before a batch failed part way through, else nil.
    # Falls back to #sent's size when the body carried the list but not the count.
    def sent_count
      count = @body["sent_count"]
      return count if count.is_a?(Integer)

      sent&.size
    end

    # POST /emails/batch: the emails left out because they could not be mailed
    # at all, as [{ "index", "name", "message" }] by position in the request
    # (on a batch that failed part way, or the 422 when none could be sent),
    # else nil. A batch that SUCCEEDED with some left out answers 200 and
    # carries the same "errors" list in its result instead.
    def errors
      value = @body["errors"]
      value.is_a?(Array) ? value : nil
    end

    # POST /emails/batch failed part way through: the position (0-based) of
    # the email that stopped it, else nil. Emails after it were not sent.
    def failed_index
      index = @body["failed_index"]
      index.is_a?(Integer) ? index : nil
    end

    private

    def hash_field(key)
      value = @body[key]
      value.is_a?(Hash) ? value : nil
    end
  end

  # Raised when a request got no HTTP response at all: a connect or read
  # timeout, a DNS failure, a refused or reset connection, a TLS failure. It is
  # a SendDart::Error, so one `rescue SendDart::Error` covers API errors and
  # network failures alike:
  #
  #   begin
  #     SendDart::Emails.send(params)
  #   rescue SendDart::NetworkError => e
  #     e.name        # => "network_error"
  #     e.status_code # => 0 (no response)
  #     e.cause       # => #<Net::ReadTimeout ...> — the original exception
  #   rescue SendDart::Error => e
  #     # an API error (4xx/5xx)
  #   end
  #
  # Never retried automatically: the server may have received — and applied —
  # the request before the connection failed. For a send, repeat it with the
  # SAME `idempotency_key` so it cannot go out twice.
  class NetworkError < Error
    def initialize(message = nil, status_code: 0, error_name: "network_error", body: nil, response: nil)
      super
    end
  end
end
