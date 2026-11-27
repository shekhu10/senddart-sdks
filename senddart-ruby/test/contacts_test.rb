# frozen_string_literal: true

require "test_helper"

class ContactsTest < Minitest::Test
  include ClientStubHelper

  def test_create_flat_requires_domain
    assert_raises(ArgumentError) { SendDart::Contacts.create({ email: "a@b.com" }) }
    assert_empty @requests
  end

  def test_create_flat_sends_domain_in_body
    SendDart::Contacts.create({ domain: "yourdomain.com", email: "a@b.com", first_name: "Ada" })
    assert_request :post, "/contacts"
    assert_equal "yourdomain.com", last_body["domain"]
    assert_equal "a@b.com", last_body["email"]
    assert_equal "Ada", last_body["first_name"]
  end

  def test_create_nested_audience_strips_routing_keys_from_body
    SendDart::Contacts.create({ audience_id: "aud_1", email: "a@b.com" })
    assert_request :post, "/audiences/aud_1/contacts"
    refute last_body.key?("audience_id")
    assert_equal "a@b.com", last_body["email"]
  end

  def test_get_by_id_and_by_email_with_domain
    SendDart::Contacts.get({ id: "cont_1" })
    assert_request :get, "/contacts/cont_1"

    SendDart::Contacts.get({ id: "a@b.com", domain: "yourdomain.com" })
    assert_request :get, "/contacts/a%40b.com?domain=yourdomain.com"

    SendDart::Contacts.get({ id: "cont_1", audience_id: "aud_1" })
    assert_request :get, "/audiences/aud_1/contacts/cont_1"
  end

  def test_list_flat_requires_domain_and_supports_filters
    assert_raises(ArgumentError) { SendDart::Contacts.list }

    SendDart::Contacts.list({ domain: "yourdomain.com", limit: 50, segment_id: "seg_1" })
    assert_request :get, "/contacts?domain=yourdomain.com&limit=50&segment_id=seg_1"
  end

  def test_list_nested_audience
    SendDart::Contacts.list({ audience_id: "aud_1", after: "cont_9" })
    assert_request :get, "/audiences/aud_1/contacts?after=cont_9"
  end

  def test_update_flat_keeps_domain_in_body_but_not_id
    SendDart::Contacts.update({ id: "a@b.com", domain: "yourdomain.com", unsubscribed: true })
    assert_request :patch, "/contacts/a%40b.com"
    assert_equal true, last_body["unsubscribed"]
    assert_equal "yourdomain.com", last_body["domain"]
    refute last_body.key?("id")
  end

  def test_delete_flat_with_domain_query_and_nested
    SendDart::Contacts.delete({ id: "a@b.com", domain: "yourdomain.com" })
    assert_request :delete, "/contacts/a%40b.com?domain=yourdomain.com"

    SendDart::Contacts.delete({ id: "cont_1", audience_id: "aud_1" })
    assert_request :delete, "/audiences/aud_1/contacts/cont_1"
  end

  def test_batch_import
    SendDart::Contacts.batch({ audience_id: "aud_1", contacts: [{ email: "a@b.com" }], on_conflict: "skip" })
    assert_request :post, "/audiences/aud_1/contacts/batch?on_conflict=skip"
    assert_equal [{ "email" => "a@b.com" }], last_body["contacts"]
  end

  def test_batch_import_domain_first
    # The domain-first bulk door: one lock acquisition for the whole batch.
    SendDart::Contacts.batch({ domain: "x.com", contacts: [{ email: "a@b.com" }] })
    assert_request :post, "/contacts/batch"
    assert_equal [{ "email" => "a@b.com" }], last_body["contacts"]
    # `domain` travels in the BODY here, exactly as for POST /contacts.
    assert_equal "x.com", last_body["domain"]

    SendDart::Contacts.batch({ domain: "x.com", contacts: [{ email: "b@b.com" }], on_conflict: "skip" })
    assert_request :post, "/contacts/batch?on_conflict=skip"

    # The audience-scoped form must NOT start sending a domain.
    SendDart::Contacts.batch({ audience_id: "aud_1", contacts: [{ email: "c@b.com" }] })
    assert_request :post, "/audiences/aud_1/contacts/batch"
    assert_nil last_body["domain"]
  end

  def test_batch_empty_string_audience_id_takes_the_flat_route
    # "" is truthy in Ruby but names no audience — it must count as absent,
    # never build POST /audiences//contacts/batch.
    SendDart::Contacts.batch({ audience_id: "", domain: "x.com", contacts: [{ email: "a@b.com" }] })
    assert_request :post, "/contacts/batch"
    assert_equal "x.com", last_body["domain"]
  end

  def test_csv_import_with_strict_properties
    SendDart::Contacts.import({ audience_id: "aud_1", csv: "email\na@b.com", create_properties: false })
    assert_request :post, "/audiences/aud_1/contacts/import?create_properties=false"
    assert_equal "email\na@b.com", last_body["csv"]
  end

  def test_csv_import_forwards_segment_id_and_file_name
    SendDart::Contacts.import({
                                  audience_id: "aud_1",
                                  csv: "email\na@b.com",
                                  file_name: "june.csv",
                                  on_conflict: "skip",
                                  segment_id: "seg_1"
                                })
    assert_request :post, "/audiences/aud_1/contacts/import?on_conflict=skip&segment_id=seg_1"
    assert_equal "june.csv", last_body["file_name"]
  end

  def test_csv_import_by_storage_key_does_not_send_a_null_csv
    SendDart::Contacts.import({ audience_id: "aud_1", storage_key: "imports/abc.csv" })
    assert_request :post, "/audiences/aud_1/contacts/import"
    assert_equal({ "storage_key" => "imports/abc.csv" }, last_body)
  end

  def test_create_import_upload_mints_a_presigned_slot
    SendDart::Contacts.create_import_upload({ audience_id: "aud_1", filename: "list.csv", size: 2048 })
    assert_request :post, "/audiences/aud_1/contacts/import/upload"
    assert_equal "list.csv", last_body["filename"]
    assert_equal 2048, last_body["size"]
    refute last_body.key?("audience_id")
  end

  def test_segment_membership_and_topics
    SendDart::Contacts.add_to_segment("cont_1", "seg_1")
    assert_request :post, "/contacts/cont_1/segments/seg_1"

    SendDart::Contacts.remove_from_segment("cont_1", "seg_1")
    assert_request :delete, "/contacts/cont_1/segments/seg_1"

    SendDart::Contacts.list_segments("cont_1")
    assert_request :get, "/contacts/cont_1/segments"

    SendDart::Contacts.list_segments("cont_1", { limit: 10 })
    assert_request :get, "/contacts/cont_1/segments?limit=10"

    SendDart::Contacts.get_topics("cont_1")
    assert_request :get, "/contacts/cont_1/topics"

    SendDart::Contacts.get_topics("cont_1", { limit: 10 })
    assert_request :get, "/contacts/cont_1/topics?limit=10"

    SendDart::Contacts.update_topics("cont_1", { topics: [{ id: "top_1", subscription: "opt_in" }] })
    assert_request :patch, "/contacts/cont_1/topics"
    assert_equal "opt_in", last_body["topics"].first["subscription"]
  end

  # A contact addressed by EMAIL names its domain; nothing is sent when unset.
  def test_segment_and_topic_calls_by_email_take_a_domain
    SendDart::Contacts.add_to_segment("ada@example.com", "seg_1", { domain: "yourdomain.com" })
    assert_request :post, "/contacts/ada%40example.com/segments/seg_1?domain=yourdomain.com"
    assert_nil last_request.body

    SendDart::Contacts.remove_from_segment("ada@example.com", "seg_1", { "domain" => "yourdomain.com" })
    assert_request :delete, "/contacts/ada%40example.com/segments/seg_1?domain=yourdomain.com"

    SendDart::Contacts.list_segments("ada@example.com", { domain: "yourdomain.com", limit: 5 })
    assert_request :get, "/contacts/ada%40example.com/segments?limit=5&domain=yourdomain.com"

    SendDart::Contacts.get_topics("ada@example.com", { domain: "yourdomain.com" })
    assert_request :get, "/contacts/ada%40example.com/topics?domain=yourdomain.com"

    SendDart::Contacts.update_topics("ada@example.com", { domain: "yourdomain.com", topics: [] })
    assert_request :patch, "/contacts/ada%40example.com/topics"
    assert_equal "yourdomain.com", last_body["domain"]

    SendDart::Contacts.add_to_segment("cont_1", "seg_1", {})
    assert_request :post, "/contacts/cont_1/segments/seg_1"
  end

  # CSV import results carry the first bad rows and the duplicate count.
  def test_csv_import_result_carries_bad_rows_and_duplicate_rows
    stub_response!(200, { "object" => "contact_import", "imported" => 8, "skipped" => 2, "invalid_rows" => 1,
                          "bad_rows" => [{ "row" => 7, "reason" => "Not a valid email address." }],
                          "duplicate_rows" => 1 })
    result = SendDart::Contacts.import({ audience_id: "aud_1", csv: "email\na@b.com" })
    assert_equal [{ "row" => 7, "reason" => "Not a valid email address." }], result["bad_rows"]
    assert_equal 1, result["duplicate_rows"]
  end

  # A sheet import carries them too, with the same meaning.
  def test_sheet_import_result_carries_bad_rows_and_duplicate_rows
    stub_response!(201, { "object" => "sheet_import", "imported" => 2, "segment_id" => nil,
                          "bad_rows" => [{ "row" => 3, "reason" => "Not a valid email." }],
                          "duplicate_rows" => 1 })
    result = SendDart::Audiences.import_sheet("aud_1", { url: "https://docs.google.com/x" })
    assert_equal [{ "row" => 3, "reason" => "Not a valid email." }], result["bad_rows"]
    assert_equal 1, result["duplicate_rows"]

    stub_response!(201, { "object" => "sheet_import", "imported" => 2, "segment_id" => nil, "segment_name" => nil,
                          "segment_skipped" => { "reason" => "segment_limit_reached", "message" => "Limit reached." } })
    result = SendDart::Audiences.import_sheet("aud_1", { url: "https://docs.google.com/x" })
    assert_nil result["segment_id"]
    assert_equal "segment_limit_reached", result["segment_skipped"]["reason"]
  end

  def test_preview_import_posts_the_storage_key_only
    stub_response!(200, { "object" => "contact_import_preview", "file_name" => "list.csv", "valid_rows" => 9,
                          "new_contacts" => 7, "sample" => [{ "email" => "a@b.com" }], "warnings" => [] })
    preview = SendDart::Contacts.preview_import({ audience_id: "aud_1", storage_key: "imports/k1.csv" })
    assert_request :post, "/audiences/aud_1/contacts/import/preview"
    assert_equal({ "storage_key" => "imports/k1.csv" }, last_body)
    assert_equal "contact_import_preview", preview["object"]
    assert_equal 7, preview["new_contacts"]
    assert_equal "a@b.com", preview["sample"].first["email"]
  end

  def test_string_keys_work_like_symbol_keys
    SendDart::Contacts.create({ "domain" => "yourdomain.com", "email" => "a@b.com" })
    assert_request :post, "/contacts"
    assert_equal "yourdomain.com", last_body["domain"]
  end

  # The keys the SDK itself reads (routing ids, query options) are accepted in
  # the camelCase the other SendDart SDKs use as well, so `audienceId:` picks
  # the nested route instead of being posted to the flat one as a stray field.
  def test_routing_and_query_keys_are_accepted_in_camel_case
    SendDart::Contacts.create({ audienceId: "aud_1", domain: "yourdomain.com", email: "a@b.com" })
    assert_request :post, "/audiences/aud_1/contacts"
    assert_equal({ "email" => "a@b.com" }, last_body)

    SendDart::Contacts.create({ "audienceId" => "aud_1", "email" => "a@b.com" })
    assert_request :post, "/audiences/aud_1/contacts"
    assert_equal({ "email" => "a@b.com" }, last_body)

    SendDart::Contacts.update({ id: "cont_1", audienceId: "aud_1", first_name: "Ada" })
    assert_request :patch, "/audiences/aud_1/contacts/cont_1"
    assert_equal({ "first_name" => "Ada" }, last_body)

    SendDart::Contacts.get({ id: "cont_1", audienceId: "aud_1" })
    assert_request :get, "/audiences/aud_1/contacts/cont_1"

    SendDart::Contacts.list({ audienceId: "aud_1", segmentId: "seg_1", limit: 5 })
    assert_request :get, "/audiences/aud_1/contacts?limit=5&segment_id=seg_1"

    SendDart::Contacts.batch({ audienceId: "aud_1", contacts: [{ email: "a@b.com" }], onConflict: "skip" })
    assert_request :post, "/audiences/aud_1/contacts/batch?on_conflict=skip"

    SendDart::Contacts.import({ audienceId: "aud_1", csv: "email\na@b.com", createProperties: false,
                                segmentId: "seg_1", fileName: "list.csv" })
    assert_request :post, "/audiences/aud_1/contacts/import?segment_id=seg_1&create_properties=false"
    assert_equal({ "csv" => "email\na@b.com", "file_name" => "list.csv" }, last_body)

    SendDart::Contacts.preview_import({ audienceId: "aud_1", storage_key: "k" })
    assert_request :post, "/audiences/aud_1/contacts/import/preview"
    assert_equal({ "storage_key" => "k" }, last_body)

    # snake_case stays the documented spelling and wins when both are given.
    SendDart::Contacts.get({ id: "cont_1", audience_id: "aud_snake", audienceId: "aud_camel" })
    assert_request :get, "/audiences/aud_snake/contacts/cont_1"
  end
end
