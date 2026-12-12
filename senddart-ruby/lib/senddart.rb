# frozen_string_literal: true

require "senddart/version"
require "senddart/error"
require "senddart/response"
require "senddart/client"
require "senddart/pagination"
require "senddart/emails"
require "senddart/domains"
require "senddart/audiences"
require "senddart/contacts"
require "senddart/contact_properties"
require "senddart/segments"
require "senddart/topics"
require "senddart/campaigns"
require "senddart/templates"
require "senddart/automations"
require "senddart/webhooks"
require "senddart/events"
require "senddart/api_keys"
require "senddart/logs"
require "senddart/polls"
require "senddart/account"
require "senddart/inboxes"
require "senddart/suppressions"
require "senddart/usage"
require "senddart/reputation"

# The SendDart API client.
#
#   SendDart.api_key = "mb_xxxxxxxxx"
#
#   sent = SendDart::Emails.send({
#     from: "Acme <hello@yourdomain.com>",
#     to: ["delivered@test.senddart.com"],
#     subject: "Hello from SendDart",
#     html: "<p>Your first email</p>"
#   })
#   sent["id"] # => "..."
#
# `delivered@test.senddart.com` is the mailbox simulator: the send is accepted and
# produces a real email object without reaching a provider. Swap in a real
# recipient when you go live — an address on a reserved documentation domain
# (example.com, .test, .invalid) is refused with 422 `reserved_recipient`.
module SendDart
  DEFAULT_BASE_URL = "https://www.senddart.com/api"

  # Per-request network timeout, in seconds, applied to both the connect
  # (open) and read phases. 0 means "no timeout"; nil means this default.
  # A few long-running routes read with a longer floor when this is shorter
  # (see SendDart::Client::TIMEOUT_FLOORS).
  DEFAULT_TIMEOUT = 30

  # How many times a retryable response (a 429 rate limit, or a 503) is
  # retried before giving up. 0 disables retries (a single attempt).
  DEFAULT_MAX_RETRIES = 2

  class << self
    # Your API key, e.g. "mb_xxxxxxxxx". Required before any call.
    attr_accessor :api_key, :locale

    # Override the API host (defaults to https://www.senddart.com/api).
    attr_writer :base_url

    # Per-request timeout in seconds (default 30). Set 0 for no timeout at
    # all; nil restores the default. Batch sends, contact imports, AI
    # automation builds and segment moves use at least 120-300 s whatever
    # this is set to (unless it is 0) — see SendDart::Client::TIMEOUT_FLOORS.
    attr_writer :timeout

    # Max automatic retries (default 2, i.e. up to 3 tries) of a 429
    # `rate_limit_exceeded` (or a retryable `reputation_limit_exceeded`) and of
    # a 503. Quota 429s, timeouts and network errors are never retried.
    attr_writer :max_retries

    def base_url
      @base_url || DEFAULT_BASE_URL
    end

    def timeout
      @timeout.nil? ? DEFAULT_TIMEOUT : @timeout
    end

    def max_retries
      @max_retries.nil? ? DEFAULT_MAX_RETRIES : @max_retries
    end

    #   SendDart.configure do |config|
    #     config.api_key = ENV["SENDDART_API_KEY"]
    #   end
    def configure
      yield self
    end

    # Status and headers (a SendDart::Response) of the most recent API
    # response on the CURRENT thread/fiber, success or failure; nil before
    # the first call. Per-thread, so concurrent threads never see each
    # other's. Read it right after the call you care about:
    #
    #   SendDart::Emails.send(params)
    #   SendDart.last_response.rate_limit.remaining # => 29
    def last_response
      Thread.current[Client::LAST_RESPONSE_KEY]
    end
  end
end
