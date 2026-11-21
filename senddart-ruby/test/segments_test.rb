# frozen_string_literal: true

require "test_helper"

class SegmentsTest < Minitest::Test
  include ClientStubHelper

  def test_create_requires_domain
    err = assert_raises(ArgumentError) { SendDart::Segments.create({ name: "VIP" }) }
    assert_match(/domain/, err.message)
    assert_empty @requests
  end

  def test_create_posts_domain_and_filter
    SendDart::Segments.create({ domain: "yourdomain.com", name: "VIP", filter: { status: "subscribed" } })
    assert_request :post, "/segments"
    assert_equal "yourdomain.com", last_body["domain"]
    assert_equal "VIP", last_body["name"]
    assert_equal "subscribed", last_body.dig("filter", "status")
  end

  def test_list_requires_domain_and_paginates
    assert_raises(ArgumentError) { SendDart::Segments.list({}) }

    SendDart::Segments.list({ domain: "yourdomain.com", limit: 10 })
    assert_request :get, "/segments?domain=yourdomain.com&limit=10"
  end

  def test_get_contacts_update_delete
    SendDart::Segments.get("seg_1")
    assert_request :get, "/segments/seg_1"

    SendDart::Segments.contacts("seg_1")
    assert_request :get, "/segments/seg_1/contacts"

    SendDart::Segments.contacts("seg_1", { limit: 50, after: "cont_9" })
    assert_request :get, "/segments/seg_1/contacts?limit=50&after=cont_9"

    SendDart::Segments.update("seg_1", { name: "VIP customers" })
    assert_request :patch, "/segments/seg_1"
    assert_equal "VIP customers", last_body["name"]

    SendDart::Segments.delete("seg_1")
    assert_request :delete, "/segments/seg_1"
  end

  def test_move_preview_then_all
    stub_response!(200, { "source_id" => "seg_1", "destination_id" => "seg_2", "source_name" => "Trial",
                          "destination_name" => "Paid", "count" => 40, "preview" => true, "moved" => 0 })
    preview = SendDart::Segments.move("seg_1", { destination_id: "seg_2", all: true, preview: true })
    assert_request :post, "/segments/seg_1/move"
    assert_equal({ "destination_id" => "seg_2", "all" => true, "preview" => true }, last_body)
    assert_equal 40, preview["count"]
    assert_equal true, preview["preview"]

    stub_response!(200, { "source_id" => "seg_1", "destination_id" => "seg_2", "count" => 40,
                          "preview" => false, "moved" => 40 })
    out = SendDart::Segments.move("seg_1", { destination_id: "seg_2", all: true, expected_count: 40 })
    assert_equal 40, last_body["expected_count"]
    assert_equal 40, out["moved"]
  end

  def test_move_one_contact
    SendDart::Segments.move("seg_1", { destination_id: "seg_2", contact_id: "cont_1" })
    assert_request :post, "/segments/seg_1/move"
    assert_equal({ "destination_id" => "seg_2", "contact_id" => "cont_1" }, last_body)
  end
end
