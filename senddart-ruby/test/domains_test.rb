# frozen_string_literal: true

require "test_helper"

class DomainsTest < Minitest::Test
  include ClientStubHelper

  def test_crud_and_verify
    SendDart::Domains.create({ name: "yourdomain.com", region: "us-east-1" })
    assert_request :post, "/domains"
    assert_equal "yourdomain.com", last_body["name"]

    SendDart::Domains.get("dom_1")
    assert_request :get, "/domains/dom_1"

    SendDart::Domains.list({ limit: 5 })
    assert_request :get, "/domains?limit=5"

    SendDart::Domains.update("dom_1", { click_tracking: true })
    assert_request :patch, "/domains/dom_1"
    assert_equal true, last_body["click_tracking"]

    SendDart::Domains.verify("dom_1")
    assert_request :post, "/domains/dom_1/verify"

    SendDart::Domains.delete("dom_1")
    assert_request :delete, "/domains/dom_1"
  end

  def test_claim_flow
    SendDart::Domains.claim({ name: "yourdomain.com" })
    assert_request :post, "/domains/claim"
    assert_equal "yourdomain.com", last_body["name"]

    SendDart::Domains.get_claim("dom_1")
    assert_request :get, "/domains/dom_1/claim"

    SendDart::Domains.verify_claim("dom_1")
    assert_request :post, "/domains/dom_1/claim/verify"
  end

  # The four DNS helpers are deprecated (each prints a warning, see below);
  # capture_io keeps that noise out of the test output.
  def test_dns_helpers
    capture_io do
      SendDart::Domains.detect_dns("dom_1")
      assert_request :get, "/domains/dom_1/dns/detect"

      SendDart::Domains.apply_cloudflare_dns("dom_1", { token: "cf_token" })
      assert_request :post, "/domains/dom_1/dns/cloudflare"
      assert_equal "cf_token", last_body["token"]

      SendDart::Domains.apply_godaddy_dns("dom_1", { key: "k", secret: "s" })
      assert_request :post, "/domains/dom_1/dns/godaddy"
      assert_equal "s", last_body["secret"]

      SendDart::Domains.apply_namecheap_dns("dom_1", { apiUser: "u", apiKey: "k" })
      assert_request :post, "/domains/dom_1/dns/namecheap"
      assert_equal "u", last_body["apiUser"]
    end
  end

  # Retired on 2026-10-15 (the API answers 410 dns_setup_disabled). Each call
  # warns on $stderr but still sends the request, so nothing breaks before 2.0.
  def test_dns_helpers_warn_deprecation_but_still_send
    calls = {
      detect_dns: -> { SendDart::Domains.detect_dns("dom_1") },
      apply_cloudflare_dns: -> { SendDart::Domains.apply_cloudflare_dns("dom_1", { token: "t" }) },
      apply_godaddy_dns: -> { SendDart::Domains.apply_godaddy_dns("dom_1", { key: "k", secret: "s" }) },
      apply_namecheap_dns: -> { SendDart::Domains.apply_namecheap_dns("dom_1", { apiUser: "u", apiKey: "k" }) }
    }
    calls.each_with_index do |(name, call), i|
      _out, err = capture_io(&call)
      assert_match(/\[DEPRECATION\] SendDart::Domains\.#{name} is deprecated/, err)
      assert_match(/410 dns_setup_disabled/, err)
      assert_match(/removed in 2\.0/, err)
      assert_equal i + 1, @requests.size, "#{name} must still send its request"
    end
  end

  def test_dns_deprecation_reaches_the_caller_as_a_410
    stub_response!(410, { "statusCode" => 410, "name" => "dns_setup_disabled", "message" => "Retired." })
    err = nil
    capture_io do
      err = assert_raises(SendDart::Error) { SendDart::Domains.detect_dns("dom_1") }
    end
    assert_equal 410, err.status_code
    assert_equal "dns_setup_disabled", err.name
  end

  # The API reads the Namecheap credentials as `apiUser`/`apiKey` (with
  # `api_user`/`api_key` as aliases) and the optional username as `userName` or
  # `username` — there is NO `user_name` alias, so the gem must transmit these
  # keys byte-for-byte rather than rewriting them into a snake_case spelling
  # the server would ignore.
  def test_namecheap_credentials_are_transmitted_verbatim
    capture_io do
      SendDart::Domains.apply_namecheap_dns("dom_1", { apiUser: "u", apiKey: "k", userName: "acme-sub" })
      assert_equal "acme-sub", last_body["userName"]

      SendDart::Domains.apply_namecheap_dns("dom_1", { api_user: "u", api_key: "k", username: "acme-sub" })
      assert_equal({ "api_user" => "u", "api_key" => "k", "username" => "acme-sub" }, last_body)
    end
  end

  def test_mx_check_and_records_csv
    SendDart::Domains.mx_check("yourdomain.com")
    assert_request :get, "/domains/mx-check?name=yourdomain.com"

    # records.csv is CSV text, not JSON — it must come back as a raw String.
    stub_response!(200, "Type,Host,Full name,Value,Priority,TTL,Purpose,Status\r\nTXT,@,...")
    csv = SendDart::Domains.records_csv("dom_1")
    assert_request :get, "/domains/dom_1/records.csv"
    assert csv.start_with?("Type,Host,Full name")
  end

  def test_domain_id_is_escaped_in_paths
    SendDart::Domains.get("dom x/../../admin")
    assert_request :get, "/domains/dom%20x%2F..%2F..%2Fadmin"
  end
end
