# frozen_string_literal: true

require "time"

module SendDart
  # The rate-limit headers of one response, parsed. Every field is nil when
  # the response did not carry that header.
  #
  #   rl = SendDart.last_response.rate_limit
  #   rl.limit       # => 30   (RateLimit-Limit: requests allowed in the window)
  #   rl.remaining   # => 29   (RateLimit-Remaining)
  #   rl.reset       # => 41   (RateLimit-Reset: seconds until the window resets)
  #   rl.retry_after # => 2.0  (Retry-After, in seconds; also parses an HTTP-date)
  RateLimit = Struct.new(:limit, :remaining, :reset, :retry_after) do
    # Build from a { "lowercase-name" => "value" } header hash.
    def self.from_headers(headers)
      new(
        integer(headers["ratelimit-limit"]),
        integer(headers["ratelimit-remaining"]),
        integer(headers["ratelimit-reset"]),
        seconds(headers["retry-after"])
      )
    end

    def self.integer(value)
      return nil if value.nil?

      Integer(value.to_s.strip, 10)
    rescue ArgumentError
      nil
    end

    # Retry-After is delta-seconds or an HTTP-date; both become seconds from
    # now (never negative). Unlike the retry loop, this is NOT capped.
    def self.seconds(value)
      return nil if value.nil? || value.to_s.strip.empty?

      str = value.to_s.strip
      secs = begin
        Float(str)
      rescue ArgumentError
        begin
          Time.httpdate(str) - Time.now
        rescue ArgumentError
          return nil
        end
      end
      return nil unless secs.finite?

      secs.negative? ? 0.0 : secs.to_f
    end
    private_class_method :integer, :seconds
  end

  # Status and headers of one HTTP response. Read the most recent one on the
  # current thread with SendDart.last_response, or from a raised error with
  # SendDart::Error#response.
  #
  #   SendDart::Emails.send(params)
  #   res = SendDart.last_response
  #   res.status_code             # => 200
  #   res["RateLimit-Remaining"]  # => "29" (case-insensitive lookup)
  #   res.headers                 # => { "ratelimit-remaining" => "29", ... }
  #   res.rate_limit.remaining    # => 29
  class Response
    # The HTTP status as an Integer.
    attr_reader :status_code

    # Every response header, keys lower-cased, values as Strings (repeated
    # headers are joined with ", "). Frozen.
    attr_reader :headers

    def initialize(status_code, headers = {})
      @status_code = status_code
      @headers = headers.each_with_object({}) { |(k, v), h| h[k.to_s.downcase] = v.to_s }.freeze
    end

    # Case-insensitive single-header lookup; nil when absent.
    def [](name)
      @headers[name.to_s.downcase]
    end

    # The parsed RateLimit-* and Retry-After headers (see SendDart::RateLimit).
    def rate_limit
      @rate_limit ||= RateLimit.from_headers(@headers)
    end

    # Build from a Net::HTTPResponse (or any object exposing #code and,
    # optionally, #each_header).
    def self.from_http(resp)
      headers = {}
      if resp.respond_to?(:each_header)
        resp.each_header { |k, v| headers[k] = v }
      elsif resp.respond_to?(:to_hash)
        resp.to_hash.each { |k, v| headers[k] = Array(v).join(", ") }
      end
      new(resp.code.to_i, headers)
    end
  end
end
