//! Tests for the 1.1 campaign actions — duplicate, test send, save as
//! template, continue, bounced-contact cleanup, batches and managed
//! follow-ups.

mod common;

use common::{assert_line, body_of, client, stub};
use senddart::{CampaignFollowupOptions, ManagedFollowupCondition, UpdateCampaignFollowupOptions};

#[tokio::test]
async fn campaign_duplicate_and_save_as_template_return_named_refs() {
    let (url, h) = stub(
        201,
        r#"{"object":"campaign","id":"cmp_2","name":"Launch (copy)"}"#,
        "",
    );
    let copy = client(url).campaigns.duplicate("cmp_1").await.unwrap();
    assert_eq!(
        (copy.object.as_str(), copy.id.as_str()),
        ("campaign", "cmp_2")
    );
    assert_eq!(copy.name.as_deref(), Some("Launch (copy)"));
    assert_line(&h.join().unwrap(), "POST /campaigns/cmp_1/duplicate");

    let (url, h) = stub(
        201,
        r#"{"object":"template","id":"tpl_9","name":"Launch"}"#,
        "",
    );
    let tpl = client(url)
        .campaigns
        .save_as_template("cmp_1")
        .await
        .unwrap();
    assert_eq!(
        (tpl.object.as_str(), tpl.id.as_str()),
        ("template", "tpl_9")
    );
    assert_line(&h.join().unwrap(), "POST /campaigns/cmp_1/template");
}

#[tokio::test]
async fn campaign_test_sends_an_array_and_the_idempotency_key() {
    let (url, h) = stub(
        200,
        r#"{"object":"email","id":"em_t","to":["a@x.com","b@x.com"]}"#,
        "",
    );
    let sent = client(url)
        .campaigns
        .test_with_idempotency_key("cmp_1", ["a@x.com", "b@x.com"], "test-1")
        .await
        .unwrap();
    assert_eq!(sent.id, "em_t");
    assert_eq!(sent.to, vec!["a@x.com", "b@x.com"]);
    let req = h.join().unwrap();
    assert_line(&req, "POST /campaigns/cmp_1/test");
    assert!(
        req.to_lowercase().contains("idempotency-key: test-1"),
        "got: {req}"
    );
    assert_eq!(
        body_of(&req),
        serde_json::json!({ "to": ["a@x.com", "b@x.com"] })
    );

    let (url, h) = stub(
        200,
        r#"{"object":"email","id":"em_u","to":["a@x.com"]}"#,
        "",
    );
    client(url)
        .campaigns
        .test("cmp_1", ["a@x.com"])
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert!(
        !req.to_lowercase().contains("idempotency-key"),
        "got: {req}"
    );
}

#[tokio::test]
async fn campaign_continue_sending_decodes_remaining() {
    let (url, h) = stub(
        200,
        r#"{"id":"cmp_1","status":"queued","remaining":420}"#,
        "",
    );
    let res = client(url)
        .campaigns
        .continue_sending("cmp_1")
        .await
        .unwrap();
    assert_eq!((res.status.as_str(), res.remaining), ("queued", 420));
    assert_line(&h.join().unwrap(), "POST /campaigns/cmp_1/continue");
}

#[tokio::test]
async fn campaign_bounced_contacts_get_then_remove_with_version() {
    let (url, h) = stub(
        200,
        r#"{"count":2,"sample":["x@b.com","y@b.com"],"version":"ab12"}"#,
        "",
    );
    let list = client(url)
        .campaigns
        .bounced_contacts("cmp_1")
        .await
        .unwrap();
    assert_eq!((list.count, list.version.as_str()), (2, "ab12"));
    assert_eq!(list.sample.len(), 2);
    assert_line(&h.join().unwrap(), "GET /campaigns/cmp_1/bounced-contacts");

    let (url, h) = stub(200, r#"{"removed":2}"#, "");
    let removed = client(url)
        .campaigns
        .remove_bounced_contacts("cmp_1", "ab12")
        .await
        .unwrap();
    assert_eq!(removed.removed, 2);
    let req = h.join().unwrap();
    assert_line(&req, "POST /campaigns/cmp_1/bounced-contacts");
    assert_eq!(body_of(&req), serde_json::json!({ "version": "ab12" }));
}

#[tokio::test]
async fn campaign_batches_decode_the_unpaginated_shape() {
    let (url, h) = stub(
        200,
        r#"{"remaining_count":50,"current_batch_id":null,"can_send":true,"history_complete":true,
            "in_progress":false,"data":[{"id":"bat_1","requested_count":100,"selected_count":100,
            "created_at":"2026-11-01T00:00:00.000Z","attempted_count":100,"sent_count":98,"failed_count":2}]}"#,
        "",
    );
    let b = client(url).campaigns.batches("cmp_1").await.unwrap();
    assert_eq!(b.remaining_count, 50);
    assert!(b.current_batch_id.is_none() && b.can_send && !b.in_progress);
    assert_eq!((b.data[0].sent_count, b.data[0].failed_count), (98, 2));
    assert_line(&h.join().unwrap(), "GET /campaigns/cmp_1/batches");
}

#[tokio::test]
async fn campaign_followup_create_get_update_remove() {
    let opts = CampaignFollowupOptions::new(ManagedFollowupCondition::Opened, 2, 6, "<p>Hi</p>")
        .with_auto_followup(true);

    let (url, h) = stub(
        201,
        r#"{"object":"campaign_followup","id":"cfu_1","recipients":12,"status":201}"#,
        "",
    );
    let created = client(url)
        .campaigns
        .create_followup("cmp_1", opts.clone())
        .await
        .unwrap();
    assert_eq!((created.id.as_str(), created.recipients), ("cfu_1", 12));
    let req = h.join().unwrap();
    assert_line(&req, "POST /campaigns/cmp_1/followups");
    assert_eq!(
        body_of(&req),
        serde_json::json!({"condition":"opened","delay_days":2,"delay_hours":6,
                           "html":"<p>Hi</p>","auto_followup":true})
    );

    let (url, h) = stub(
        200,
        r#"{"object":"campaign_followup","id":"cfu_1","condition":"opened","delay":null,"subject":null,
            "html":"<p>Hi</p>","status":"scheduled","run_at":null,"sent_count":3,
            "created_at":"2026-11-01T00:00:00.000Z","updated_at":"2026-11-02T00:00:00.000Z","mode":"auto",
            "auto_followup":true,"delay_days":2,"delay_hours":6,"content_version":2,"active":true,
            "pending_count":4,"sending_count":0,"delivered_count":3,"failed_count":1,"canceled_count":0,
            "delivery_counts":{"pending":4,"sending":0,"sent":3,"failed":1,"canceled":0}}"#,
        "",
    );
    let f = client(url)
        .campaigns
        .get_followup("cmp_1", "cfu_1")
        .await
        .unwrap();
    assert_eq!(
        (f.mode.as_str(), f.delay_days, f.content_version),
        ("auto", Some(2), 2)
    );
    assert!(f.auto_followup && f.active);
    assert_eq!((f.delivery_counts.pending, f.delivery_counts.sent), (4, 3));
    assert_eq!(f.delivered_count, Some(3));
    assert_line(&h.join().unwrap(), "GET /campaigns/cmp_1/followups/cfu_1");

    let (url, h) = stub(
        200,
        r#"{"object":"campaign_followup","id":"cfu_1","recipients":12}"#,
        "",
    );
    let update = UpdateCampaignFollowupOptions::new(opts.with_subject("Again"))
        .with_resend_previously_sent(true);
    client(url)
        .campaigns
        .update_followup("cmp_1", "cfu_1", update)
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /campaigns/cmp_1/followups/cfu_1");
    let body = body_of(&req);
    assert_eq!(
        (body["condition"].as_str(), body["subject"].as_str()),
        (Some("opened"), Some("Again"))
    );
    assert_eq!(
        (
            body["html"].as_str(),
            body["resend_previously_sent"].as_bool()
        ),
        (Some("<p>Hi</p>"), Some(true))
    );

    let (url, h) = stub(
        200,
        r#"{"object":"campaign_followup","id":"cfu_1","canceled":true}"#,
        "",
    );
    let canceled = client(url)
        .campaigns
        .remove_followup("cmp_1", "cfu_1")
        .await
        .unwrap();
    assert!(canceled.canceled);
    assert_line(
        &h.join().unwrap(),
        "DELETE /campaigns/cmp_1/followups/cfu_1",
    );

    let (url, h) = stub(
        200,
        r#"{"object":"campaign_followup","id":"cfu_1","status":"scheduled"}"#,
        "",
    );
    let retried = client(url)
        .campaigns
        .retry_followup("cmp_1", "cfu/1")
        .await
        .unwrap();
    assert_eq!(retried.status, "scheduled");
    assert_line(
        &h.join().unwrap(),
        "POST /campaigns/cmp_1/followups/cfu%2F1/retry",
    );
}
