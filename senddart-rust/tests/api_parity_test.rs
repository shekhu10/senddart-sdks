//! Tests for the 1.1 additions outside campaigns — automation
//! duplicate/on_waiting, segment moves, import preview, inbound read state,
//! `account`, the new email-list filters, response headers, and the retired
//! DNS methods.

mod common;

use std::time::Duration;

use common::{assert_line, body_of, client, stub};
use senddart::{
    ImportSheetOptions, ListEmailsParams, OnWaiting, SegmentMoveOptions, SendDart,
    SendEmailOptions, UpdateAutomationOptions, UpdateReceivedEmailOptions,
    CAMPAIGN_SCOPE_DIRECT,
};

const AUTOMATION: &str = r#"{"object":"automation","id":"aut_2","audience_id":"aud_1","name":"Nudge (copy)",
    "trigger":"contact.created","domain":"example.com","status":"disabled","created_at":null,"updated_at":null}"#;

#[tokio::test]
async fn automation_duplicate_returns_a_disabled_copy() {
    let (url, h) = stub(201, AUTOMATION, "");
    let copy = client(url).automations.duplicate("aut_1").await.unwrap();
    assert_eq!(
        (copy.id.as_str(), copy.status.as_str()),
        ("aut_2", "disabled")
    );
    assert!(copy.runs.is_none(), "runs is a list-row-only field");
    assert_line(&h.join().unwrap(), "POST /automations/aut_1/duplicate");
}

#[tokio::test]
async fn automation_list_rows_carry_runs() {
    let (url, _h) = stub(
        200,
        r#"{"object":"list","has_more":false,"data":[{"object":"automation","id":"aut_1","audience_id":"aud_1",
            "name":"N","trigger":"t","domain":null,"status":"enabled","created_at":null,"updated_at":null,"runs":7}]}"#,
        "",
    );
    let page = client(url).automations.list(None).await.unwrap();
    assert_eq!(page.data[0].runs, Some(7));
}

#[tokio::test]
async fn automation_waiting_enrollments_409_exposes_the_extras() {
    let (url, _h) = stub(
        409,
        r#"{"statusCode":409,"name":"waiting_enrollments","message":"3 contacts have been waiting",
            "waiting":3,"oldest":"2026-11-20T08:00:00.000Z"}"#,
        "",
    );
    let err = client(url)
        .automations
        .update(
            "aut_1",
            UpdateAutomationOptions::new().with_status("enabled"),
        )
        .await
        .expect_err("409");
    let api = err.api().expect("api error");
    assert_eq!(
        (api.status_code, api.name.as_str()),
        (409, "waiting_enrollments")
    );
    assert_eq!(api.waiting(), Some(3));
    assert_eq!(api.oldest(), Some("2026-11-20T08:00:00.000Z"));

    // The repeat carries on_waiting.
    let (url, h) = stub(200, AUTOMATION, "");
    let opts = UpdateAutomationOptions::new()
        .with_status("enabled")
        .with_on_waiting(OnWaiting::SkipWaiting);
    client(url).automations.update("aut_1", opts).await.unwrap();
    let body = body_of(&h.join().unwrap());
    assert_eq!(body["on_waiting"], "skip_waiting");
}

#[tokio::test]
async fn an_ordinary_error_has_no_waiting_extras() {
    let (url, _h) = stub(
        404,
        r#"{"statusCode":404,"name":"not_found","message":"nope"}"#,
        "",
    );
    let err = client(url).automations.get("aut_x").await.expect_err("404");
    let api = err.api().unwrap();
    assert!(api.waiting().is_none() && api.oldest().is_none());
}

#[tokio::test]
async fn segment_move_sends_exactly_one_selector() {
    let (url, h) = stub(
        200,
        r#"{"source_id":"seg_1","destination_id":"seg_2","source_name":"A","destination_name":"B",
            "count":40,"preview":true,"moved":0}"#,
        "",
    );
    let opts = SegmentMoveOptions::all("seg_2").with_preview(true);
    let res = client(url)
        .segments
        .move_contacts("seg_1", opts)
        .await
        .unwrap();
    assert_eq!((res.count, res.moved, res.preview), (40, 0, true));
    let req = h.join().unwrap();
    assert_line(&req, "POST /segments/seg_1/move");
    assert_eq!(
        body_of(&req),
        serde_json::json!({"destination_id":"seg_2","all":true,"preview":true})
    );

    let opts = SegmentMoveOptions::contact("seg_2", "con_1").with_expected_count(1);
    let json = serde_json::to_value(&opts).unwrap();
    assert_eq!(
        json,
        serde_json::json!({"destination_id":"seg_2","contact_id":"con_1","expected_count":1})
    );
}

#[tokio::test]
async fn contact_import_preview_posts_the_storage_key() {
    let (url, h) = stub(
        200,
        r#"{"object":"contact_import_preview","file_name":"c.csv","size_bytes":120,"has_header":true,
            "columns":["email","plan"],"property_keys":["plan"],"source_rows":3,"valid_rows":2,
            "unique_contacts":2,"duplicate_rows":0,"invalid_rows":1,"existing_contacts":1,"new_contacts":1,
            "sample":[{"email":"a@x.com","properties":{"plan":"pro"}}],"warnings":[]}"#,
        "",
    );
    let p = client(url)
        .contacts
        .preview_import("aud_1", "imports/k.csv")
        .await
        .unwrap();
    assert_eq!((p.valid_rows, p.invalid_rows, p.new_contacts), (2, 1, 1));
    assert_eq!(p.sample[0].email, "a@x.com");
    assert_eq!(p.sample[0].properties.as_ref().unwrap()["plan"], "pro");
    let req = h.join().unwrap();
    assert_line(&req, "POST /audiences/aud_1/contacts/import/preview");
    assert_eq!(
        body_of(&req),
        serde_json::json!({ "storage_key": "imports/k.csv" })
    );
}

#[tokio::test]
async fn received_email_update_patches_read_state() {
    let (url, h) = stub(
        200,
        r#"{"object":"received_email","id":"rcv_1","from":"a@x.com","from_name":"Ada","to":["me@y.com"],
            "domain_id":null,"subject":"Hi","read":true,"read_at":"2026-11-21T10:00:00.000Z",
            "created_at":"2026-11-21T09:00:00.000Z"}"#,
        "",
    );
    let email = client(url)
        .emails
        .receiving
        .update("rcv_1", UpdateReceivedEmailOptions::new().with_read(true))
        .await
        .unwrap();
    assert_eq!(email.read, Some(true));
    assert_eq!(email.read_at.as_deref(), Some("2026-11-21T10:00:00.000Z"));
    assert_eq!(email.from_name.as_deref(), Some("Ada"));
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /emails/receiving/rcv_1");
    assert_eq!(body_of(&req), serde_json::json!({ "read": true }));
}

#[tokio::test]
async fn account_get_reads_user() {
    let (url, h) = stub(
        200,
        r#"{"id":42,"email":"me@x.com","plan":"free","stored_plan":"pro","plan_expires_at":"2026-10-01T00:00:00.000Z",
            "account_status":"active","timezone_name":"Europe/London","timezone_offset":0,
            "created_at":"2026-01-01T00:00:00.000Z"}"#,
        "",
    );
    let account = client(url).account.get().await.unwrap();
    assert_eq!((account.id, account.plan.as_str()), (42, "free"));
    assert_eq!(account.stored_plan.as_deref(), Some("pro"));
    assert_eq!(account.timezone_offset, Some(0));
    assert_line(&h.join().unwrap(), "GET /user");
}

#[tokio::test]
async fn email_list_sends_the_new_filters() {
    let (url, h) = stub(200, r#"{"object":"list","has_more":false,"data":[]}"#, "");
    let params = ListEmailsParams::new()
        .with_engagement("opened")
        .with_campaign_scope(CAMPAIGN_SCOPE_DIRECT)
        .with_created_after("2026-01-01T00:00:00Z")
        .with_created_before("2026-01-31T00:00:00Z");
    client(url)
        .emails
        .list_filtered(Some(params))
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /emails?engagement=opened&campaign_scope=direct\
         &created_after=2026-01-01T00%3A00%3A00Z&created_before=2026-01-31T00%3A00%3A00Z",
    );
}

#[tokio::test]
async fn api_key_rows_carry_usage_and_creator() {
    let (url, _h) = stub(
        200,
        r#"{"object":"list","has_more":false,"data":[{"id":"7","name":"CI","token":"mb_ab12",
            "permission":"sending_access","domain_id":null,"domain_ids":null,"created_at":"2026-01-01T00:00:00.000Z",
            "last_used_at":null,"total_uses":1234,"created_by":null}]}"#,
        "",
    );
    let keys = client(url).api_keys.list(None).await.unwrap();
    assert_eq!(keys.data[0].total_uses, Some(1234));
    assert!(keys.data[0].created_by.is_none());
}

#[tokio::test]
async fn rate_limit_headers_are_reachable_after_a_success() {
    let (url, _h) = stub(
        200,
        r#"{"id":"em_1"}"#,
        "RateLimit-Limit: 30\r\nRateLimit-Remaining: 29\r\nRateLimit-Reset: 60\r\nX-Request-Id: req_1\r\n",
    );
    let mb = client(url);
    assert!(
        mb.last_response().is_none(),
        "nothing recorded before a call"
    );
    let email = SendEmailOptions::new("a@x.com", ["b@y.com"], "Hi").with_text("x");
    mb.emails.send(email).await.unwrap();
    let meta = mb.last_response().expect("recorded");
    assert_eq!(meta.status, 200);
    assert_eq!(meta.header("x-request-id"), Some("req_1"));
    assert_eq!(
        meta.header("X-REQUEST-ID"),
        Some("req_1"),
        "case-insensitive"
    );
    let rl = meta.rate_limit();
    assert_eq!(
        (rl.limit, rl.remaining, rl.reset),
        (Some(30), Some(29), Some(60))
    );
    assert!(rl.retry_after.is_none());
}

#[tokio::test]
async fn rate_limit_headers_ride_on_a_429_error() {
    let (url, _h) = stub(
        429,
        r#"{"statusCode":429,"name":"rate_limit_exceeded","message":"slow down"}"#,
        "RateLimit-Limit: 30\r\nRateLimit-Remaining: 0\r\nRateLimit-Reset: 42\r\nRetry-After: 42\r\n",
    );
    let mb = SendDart::builder("mb_test_key")
        .base_url(url)
        .max_retries(0)
        .build();
    let email = SendEmailOptions::new("a@x.com", ["b@y.com"], "Hi").with_text("x");
    let err = mb.emails.send(email).await.expect_err("429");
    let api = err.api().expect("api error");
    let rl = api.rate_limit();
    assert_eq!(
        (rl.limit, rl.remaining, rl.reset),
        (Some(30), Some(0), Some(42))
    );
    // Uncapped, unlike the client's own 30s retry ceiling.
    assert_eq!(rl.retry_after, Some(Duration::from_secs(42)));
    assert_eq!(api.header("retry-after"), Some("42"));
    assert_eq!(mb.last_response().expect("recorded").status, 429);
}

/// The DNS auto-setup methods are `#[deprecated]` (a compile-time marker) but
/// still callable; the API answers `410 dns_setup_disabled`.
#[tokio::test]
#[allow(deprecated)]
async fn retired_dns_methods_still_compile_and_surface_the_410() {
    let (url, h) = stub(
        410,
        r#"{"statusCode":410,"name":"dns_setup_disabled","message":"Automatic DNS setup was retired."}"#,
        "",
    );
    let err = client(url)
        .domains
        .detect_dns("dom_1")
        .await
        .expect_err("410");
    let api = err.api().unwrap();
    assert_eq!(
        (api.status_code, api.name.as_str()),
        (410, "dns_setup_disabled")
    );
    assert_line(&h.join().unwrap(), "GET /domains/dom_1/dns/detect");
}

/// A sheet import names its first skipped rows and counts repeated emails,
/// like a CSV import — also when the plan's segment limit left it without a
/// segment (`segment_id: null`).
#[tokio::test]
async fn sheet_import_carries_bad_rows_and_duplicate_rows() {
    let (url, h) = stub(
        201,
        r#"{"object":"sheet_import","imported":2,"updated":0,"skipped":2,"total":4,"segment_id":"seg_1",
            "segment_name":"Sheet import","segment_added":2,"variables":["plan"],
            "bad_rows":[{"row":3,"reason":"Not a valid email."}],"duplicate_rows":1}"#,
        "",
    );
    let res = client(url)
        .audiences
        .import_sheet("aud_1", ImportSheetOptions::new("https://docs.google.com/x"))
        .await
        .unwrap();
    let bad = res.bad_rows.unwrap();
    assert_eq!(
        (bad[0].row, bad[0].reason.as_str()),
        (3, "Not a valid email.")
    );
    assert_eq!(res.duplicate_rows, Some(1));
    assert_line(&h.join().unwrap(), "POST /audiences/aud_1/contacts/import-sheet");

    let (url, h) = stub(
        201,
        r#"{"object":"sheet_import","imported":2,"updated":0,"skipped":0,"total":2,"segment_id":null,
            "segment_name":null,"segment_added":0,"variables":[],"bad_rows":[],"duplicate_rows":0,
            "segment_skipped":{"reason":"segment_limit_reached","message":"Your plan's segment limit is reached."}}"#,
        "",
    );
    let res = client(url)
        .audiences
        .import_sheet("aud_1", ImportSheetOptions::new("https://docs.google.com/x"))
        .await
        .unwrap();
    assert_eq!(
        (res.segment_id.as_str(), res.imported, res.duplicate_rows),
        ("", 2, Some(0))
    );
    assert_eq!(res.bad_rows.map(|rows| rows.len()), Some(0));
    let skipped = res.segment_skipped.unwrap();
    assert_eq!(skipped.reason, "segment_limit_reached");
    assert!(res.segment_name.is_empty());
    h.join().unwrap();
}
