//! Tests for `senddart.inboxes.drafts`.

mod common;

use common::{assert_line, body_of, client, stub};
use senddart::{CreateInboxDraftOptions, UpdateInboxDraftOptions};
use serde_json::json;

const DRAFT: &str = r#"{"object":"inbox_draft","id":"drf_1","mode":"compose","thread_id":null,"reply_to_id":null,"to":["jane@example.com"],"cc":[],"bcc":[],"subject":"Following up","html":"<p>Hi Jane</p>","text":"","attachments":[{"id":"att_1","filename":"a.txt","content_type":"text/plain","size":3}],"author":"me@yourdomain.com","updated_at":"2026-11-20T00:00:00.000Z","inbox_id":"inb_1"}"#;
const SENT: &str = r#"{"object":"email","id":"em_9","inbox_id":"inb_1","thread_id":"thr_1"}"#;

#[tokio::test]
async fn drafts_round_trip_and_send() {
    let (url, h) = stub(201, DRAFT, "");
    let draft = client(url)
        .inboxes
        .drafts
        .create(
            "inb_1",
            CreateInboxDraftOptions::new()
                .with_to(["jane@example.com"])
                .with_subject("Following up")
                .with_html("<p>Hi Jane</p>"),
        )
        .await
        .unwrap();
    assert_eq!(
        (draft.mode.as_str(), draft.attachments[0].size),
        ("compose", 3)
    );
    assert!(draft.thread_id.is_none());
    let req = h.join().unwrap();
    assert_line(&req, "POST /inboxes/inb_1/drafts");
    assert_eq!(
        body_of(&req),
        json!({"to":["jane@example.com"],"subject":"Following up","html":"<p>Hi Jane</p>"})
    );

    let (url, h) = stub(200, r#"{"object":"list","has_more":false,"data":[]}"#, "");
    client(url)
        .inboxes
        .drafts
        .list("inb_1", None)
        .await
        .unwrap();
    assert_line(&h.join().unwrap(), "GET /inboxes/inb_1/drafts");

    let (url, h) = stub(200, DRAFT, "");
    client(url)
        .inboxes
        .drafts
        .get("inb_1", "drf_1")
        .await
        .unwrap();
    assert_line(&h.join().unwrap(), "GET /inboxes/inb_1/drafts/drf_1");

    let (url, h) = stub(200, DRAFT, "");
    client(url)
        .inboxes
        .drafts
        .update(
            "inb_1",
            "drf_1",
            UpdateInboxDraftOptions::new().with_subject("Following up on your order"),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /inboxes/inb_1/drafts/drf_1");
    assert_eq!(
        body_of(&req),
        json!({"subject":"Following up on your order"})
    );

    let (url, h) = stub(
        200,
        r#"{"object":"inbox_draft","id":"drf_1","inbox_id":"inb_1","deleted":true}"#,
        "",
    );
    assert!(
        client(url)
            .inboxes
            .drafts
            .remove("inb_1", "drf_1")
            .await
            .unwrap()
            .deleted
    );
    assert_line(&h.join().unwrap(), "DELETE /inboxes/inb_1/drafts/drf_1");

    let (url, h) = stub(200, SENT, "");
    let sent = client(url)
        .inboxes
        .drafts
        .send_with_idempotency_key("inb_1", "drf_1", "send-1")
        .await
        .unwrap();
    assert_eq!(sent.object, "email");
    let req = h.join().unwrap();
    assert_line(&req, "POST /inboxes/inb_1/drafts/drf_1/send");
    assert!(
        req.to_lowercase().contains("idempotency-key: send-1"),
        "got: {req}"
    );
}
