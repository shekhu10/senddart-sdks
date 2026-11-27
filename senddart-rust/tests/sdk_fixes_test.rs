//! Tests for the 1.2.0 fixes: manual batch sends, idempotent campaign and
//! follow-up creates, follow-up `mode`, numeric attachment ids, the domain
//! options, poll paging and refused path ids.

mod common;

use common::{assert_line, body_of, client, stub};
use senddart::{
    CampaignFollowupOptions, CreateCampaignOptions, CreateDomainOptions, ListTemplatesParams,
    ManagedFollowupCondition, PaginationParams, SendCampaignOptions, SendDart, SendEventOptions,
    UpdateDomainOptions,
};

/// `recipient_limit` is sent only when set, and `send_detailed` reads every
/// field of the batch answer.
#[tokio::test]
async fn campaign_send_detailed_carries_the_manual_batch() {
    let (url, h) = stub(
        200,
        r#"{"id":"cmp_1","batch_id":"cb_1","selected_count":250,"status":"queued","scheduled_at":null,"recipients":250}"#,
        "",
    );
    let sent = client(url)
        .campaigns
        .send_detailed(
            "cmp_1",
            SendCampaignOptions::new().with_recipient_limit(250),
        )
        .await
        .unwrap();
    assert_eq!(sent.id, "cmp_1");
    assert_eq!(sent.batch_id.as_deref(), Some("cb_1"));
    assert_eq!(sent.selected_count, Some(250));
    assert_eq!(sent.status.as_deref(), Some("queued"));
    assert_eq!(sent.scheduled_at, None);
    assert_eq!(sent.recipients, Some(250));
    let req = h.join().unwrap();
    assert_line(&req, "POST /campaigns/cmp_1/send");
    assert_eq!(body_of(&req), serde_json::json!({ "recipient_limit": 250 }));

    // Without a limit nothing about batches is sent, and an id-only answer
    // still decodes.
    let (url, h) = stub(200, r#"{"id":"cmp_1"}"#, "");
    let sent = client(url)
        .campaigns
        .send_detailed(
            "cmp_1",
            SendCampaignOptions::new().with_scheduled_at("in 1 hour"),
        )
        .await
        .unwrap();
    assert_eq!(
        (sent.batch_id, sent.selected_count, sent.recipients),
        (None, None, None)
    );
    assert_eq!(
        body_of(&h.join().unwrap()),
        serde_json::json!({ "scheduled_at": "in 1 hour" })
    );
}

/// Campaign create and follow-up create carry an optional Idempotency-Key,
/// the way email send does; the plain methods send none.
#[tokio::test]
async fn campaign_and_followup_create_take_an_idempotency_key() {
    let options =
        || CreateCampaignOptions::new("yourdomain.com", "a@yourdomain.com", "Hi").with_send(true);
    let followup =
        || CampaignFollowupOptions::new(ManagedFollowupCondition::Opened, 1, 0, "<p>More</p>");

    let (url, h) = stub(200, r#"{"id":"cmp_1"}"#, "");
    let created = client(url)
        .campaigns
        .create_with_idempotency_key(options(), "launch-1")
        .await
        .unwrap();
    assert_eq!(created.id, "cmp_1");
    let req = h.join().unwrap();
    assert_line(&req, "POST /campaigns");
    assert!(
        req.to_lowercase().contains("idempotency-key: launch-1"),
        "got: {req}"
    );

    let (url, h) = stub(
        201,
        r#"{"object":"campaign_followup","id":"fu_1","recipients":3}"#,
        "",
    );
    let fu = client(url)
        .campaigns
        .create_followup_with_idempotency_key("cmp_1", followup(), "fu-1")
        .await
        .unwrap();
    assert_eq!(fu.id, "fu_1");
    let req = h.join().unwrap();
    assert_line(&req, "POST /campaigns/cmp_1/followups");
    assert!(
        req.to_lowercase().contains("idempotency-key: fu-1"),
        "got: {req}"
    );

    let (url, h) = stub(200, r#"{"id":"cmp_1"}"#, "");
    client(url).campaigns.create(options()).await.unwrap();
    assert!(!h.join().unwrap().to_lowercase().contains("idempotency-key"));
    let (url, h) = stub(201, r#"{"object":"campaign_followup","id":"fu_1"}"#, "");
    client(url)
        .campaigns
        .create_followup("cmp_1", followup())
        .await
        .unwrap();
    assert!(!h.join().unwrap().to_lowercase().contains("idempotency-key"));
}

/// Campaign send (both forms), campaign continue and event send carry an
/// optional `Idempotency-Key`, the way campaign create does; the plain
/// methods send none.
#[tokio::test]
async fn campaign_send_continue_and_event_send_take_an_idempotency_key() {
    let keyed = |req: &str, key: &str| {
        assert!(
            req.to_lowercase()
                .contains(&format!("idempotency-key: {key}")),
            "got: {req}"
        );
    };
    let event =
        || SendEventOptions::new("signup.completed", "yourdomain.com").with_email("a@x.com");

    let (url, h) = stub(200, r#"{"id":"cmp_1"}"#, "");
    let sent = client(url)
        .campaigns
        .send_with_idempotency_key(
            "cmp_1",
            SendCampaignOptions::new().with_recipient_limit(500),
            "send-1",
        )
        .await
        .unwrap();
    assert_eq!(sent.id, "cmp_1");
    let req = h.join().unwrap();
    assert_line(&req, "POST /campaigns/cmp_1/send");
    keyed(&req, "send-1");
    assert_eq!(body_of(&req)["recipient_limit"], 500);

    let (url, h) = stub(200, r#"{"id":"cmp_1","status":"queued"}"#, "");
    let detailed = client(url)
        .campaigns
        .send_detailed_with_idempotency_key("cmp_1", SendCampaignOptions::new(), "send-2")
        .await
        .unwrap();
    assert_eq!(detailed.status.as_deref(), Some("queued"));
    let req = h.join().unwrap();
    assert_line(&req, "POST /campaigns/cmp_1/send");
    keyed(&req, "send-2");

    let (url, h) = stub(
        200,
        r#"{"object":"campaign","id":"cmp_1","status":"queued"}"#,
        "",
    );
    client(url)
        .campaigns
        .continue_sending_with_idempotency_key("cmp_1", "continue-1")
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "POST /campaigns/cmp_1/continue");
    keyed(&req, "continue-1");

    let (url, h) = stub(200, r#"{"object":"event","id":"ev_1"}"#, "");
    client(url)
        .events
        .send_with_idempotency_key(event(), "event-1")
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "POST /events/send");
    keyed(&req, "event-1");

    // Without a key nothing is invented.
    let (url, h) = stub(200, r#"{"id":"cmp_1"}"#, "");
    client(url)
        .campaigns
        .send_with_options("cmp_1", SendCampaignOptions::new())
        .await
        .unwrap();
    assert!(!h.join().unwrap().to_lowercase().contains("idempotency-key"));
    let (url, h) = stub(200, r#"{"id":"cmp_1"}"#, "");
    client(url)
        .campaigns
        .send_detailed("cmp_1", SendCampaignOptions::new())
        .await
        .unwrap();
    assert!(!h.join().unwrap().to_lowercase().contains("idempotency-key"));
    let (url, h) = stub(
        200,
        r#"{"object":"campaign","id":"cmp_1","status":"queued"}"#,
        "",
    );
    client(url)
        .campaigns
        .continue_sending("cmp_1")
        .await
        .unwrap();
    assert!(!h.join().unwrap().to_lowercase().contains("idempotency-key"));
    let (url, h) = stub(200, r#"{"object":"event","id":"ev_1"}"#, "");
    client(url).events.send(event()).await.unwrap();
    assert!(!h.join().unwrap().to_lowercase().contains("idempotency-key"));
}

/// Inline follow-ups come back marked `legacy`, so a caller can tell them
/// from the ones the follow-up methods can address.
#[tokio::test]
async fn campaign_followups_carry_their_mode() {
    let (url, h) = stub(
        200,
        r#"{"object":"campaign","id":"cmp_1","name":null,"audience_id":"aud_1","segment_id":null,"topic_id":null,"from":null,"subject":null,"html":null,"text":null,"reply_to":null,"preview_text":null,"status":"sent","scheduled_at":null,"schedule_timezone":null,"daily_batch_size":null,"sent_at":null,"created_at":null,"failure_reason":null,"ab_test":null,"followups":[{"id":"fu_1","condition":"not_opened","delay":"2 days","subject":null,"html":"<p>x</p>","status":"pending","run_at":null,"sent_count":0,"created_at":null,"mode":"legacy","delivery_counts":{}},{"id":"fu_2","condition":"opened","delay":"1d 0h","subject":null,"html":"<p>y</p>","status":"scheduled","run_at":null,"sent_count":0,"created_at":null,"mode":"auto","auto_followup":true}],"list_address":null,"unsubscribe_policy":"account","recurrence":null,"parent_campaign_id":null,"statistics":null}"#,
        "",
    );
    let campaign = client(url).campaigns.get("cmp_1").await.unwrap();
    let followups = campaign.followups.unwrap();
    let modes: Vec<Option<&str>> = followups.iter().map(|f| f.mode.as_deref()).collect();
    assert_eq!(modes, vec![Some("legacy"), Some("auto")]);
    h.join().unwrap();
}

/// A received-email attachment id arrives as a string, or as a number on mail
/// stored before ids were strings; either way it reads as a string.
#[tokio::test]
async fn received_attachment_id_accepts_a_number_or_a_string() {
    let (url, h) = stub(
        200,
        r#"{"object":"email","id":"rcv_1","from":"a@x.com","to":["b@y.com"],"domain_id":null,"created_at":"2026-11-27T00:00:00.000Z","attachments":[{"id":7,"filename":"a.pdf","content_type":"application/pdf","size":12,"downloadable":true},{"id":"att_2","filename":"b.png","size":3},{"id":null,"filename":"c.txt","size":null}]}"#,
        "",
    );
    let email = client(url).emails.receiving.get("rcv_1").await.unwrap();
    let ids: Vec<Option<&str>> = email
        .attachments
        .as_ref()
        .unwrap()
        .iter()
        .map(|a| a.id.as_deref())
        .collect();
    assert_eq!(ids, vec![Some("7"), Some("att_2"), None]);
    assert_eq!(email.attachments.unwrap()[0].size, 12);
    h.join().unwrap();
}

/// `custom_tracking` on create and `custom_return_path` on update are sent
/// only when set.
#[tokio::test]
async fn domain_options_send_custom_tracking_and_return_path() {
    let create =
        serde_json::to_value(CreateDomainOptions::new("example.com").with_custom_tracking(true))
            .unwrap();
    assert_eq!(
        create,
        serde_json::json!({ "name": "example.com", "custom_tracking": true })
    );
    let update =
        serde_json::to_value(UpdateDomainOptions::new().with_custom_return_path("mail")).unwrap();
    assert_eq!(update, serde_json::json!({ "custom_return_path": "mail" }));
    let empty = serde_json::to_value(UpdateDomainOptions::new()).unwrap();
    assert_eq!(empty, serde_json::json!({}));

    let (url, h) = stub(200, r#"{"object":"domain","id":"dom_1"}"#, "");
    client(url)
        .domains
        .update(
            "dom_1",
            UpdateDomainOptions::new().with_custom_return_path("mail"),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /domains/dom_1");
    assert_eq!(body_of(&req), update);
}

/// Poll rows have no `id`: the next page starts after the last row's
/// `email_id`, which the list type exposes along with `has_more`.
#[tokio::test]
async fn polls_page_by_email_id() {
    let (url, h) = stub(
        200,
        r#"{"object":"list","has_more":true,"data":[{"object":"poll","email_id":"em_1","subject":null,"responses":1,"distinct_answers":1,"last_response_at":null},{"object":"poll","email_id":"em_2","subject":null,"responses":2,"distinct_answers":1,"last_response_at":null}]}"#,
        "",
    );
    let page = client(url)
        .polls
        .list(Some(PaginationParams::new().with_limit(2)))
        .await
        .unwrap();
    assert!(page.has_more);
    let last = page.data.last().unwrap().email_id.clone();
    assert_line(&h.join().unwrap(), "GET /polls?limit=2");

    let (url, h) = stub(200, r#"{"object":"list","has_more":false,"data":[]}"#, "");
    client(url)
        .polls
        .list(Some(PaginationParams::new().with_limit(2).with_after(last)))
        .await
        .unwrap();
    assert_line(&h.join().unwrap(), "GET /polls?limit=2&after=em_2");
}

/// An empty id, `.` or `..` would address the collection or the parent
/// resource: the call fails locally with `validation_error` (status 0). The
/// base URL has nothing listening, so a request that was sent would surface
/// as a transport error instead.
#[tokio::test]
async fn empty_and_dot_ids_are_refused_before_any_request() {
    let mb = SendDart::builder("mb_test_key")
        .base_url("http://127.0.0.1:9")
        .max_retries(0)
        .build();
    for id in ["", ".", ".."] {
        let err = mb.emails.get(id).await.expect_err("refused");
        let api = err
            .api()
            .unwrap_or_else(|| panic!("{id:?}: a local ApiError, got {err:?}"));
        assert_eq!(
            (api.status_code, api.name.as_str()),
            (0, "validation_error"),
            "{id:?}"
        );
        let err = mb.campaigns.remove(id).await.expect_err("refused");
        assert_eq!(err.api().map(|a| a.status_code), Some(0), "{id:?}");
        let err = mb
            .webhooks
            .replay_event("9", id)
            .await
            .expect_err("refused");
        assert_eq!(err.api().map(|a| a.status_code), Some(0), "{id:?}");
    }
}

/// `search` and `status` narrow the template list on the server and combine
/// with the folder filter; unset ones are not sent.
#[tokio::test]
async fn templates_list_filtered_sends_search_and_status() {
    let empty = r#"{"object":"list","has_more":false,"data":[]}"#;
    let (url, h) = stub(200, empty, "");
    client(url)
        .templates
        .list_filtered(Some(
            ListTemplatesParams::new()
                .with_folder_id("fld_1")
                .with_search("order receipt")
                .with_status("published"),
        ))
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /templates?folder_id=fld_1&search=order+receipt&status=published",
    );

    let (url, h) = stub(200, empty, "");
    client(url)
        .templates
        .list_filtered(Some(ListTemplatesParams::new().with_limit(5)))
        .await
        .unwrap();
    assert_line(&h.join().unwrap(), "GET /templates?limit=5");
}

/// Import answers how many messages it filed and whether to call again; send
/// results carry the suppressed recipients and any skipped files; an inbox
/// reports its domain's status.
#[tokio::test]
async fn inbox_import_send_extras_and_domain_status() {
    let (url, h) = stub(
        200,
        r#"{"object":"inbox_import","inbox_id":"inb_1","imported":40,"more":true}"#,
        "",
    );
    let imp = client(url).inboxes.import("inb_1").await.unwrap();
    assert_eq!(
        (imp.inbox_id.as_str(), imp.imported, imp.more),
        ("inb_1", 40, true)
    );
    assert_line(&h.join().unwrap(), "POST /inboxes/inb_1/import");

    let (url, h) = stub(
        200,
        r#"{"object":"email","id":"em_2","inbox_id":"inb_1","thread_id":"thr_2","suppressed":["gone@example.com"],"skipped_attachments":["big.zip"]}"#,
        "",
    );
    let sent = client(url)
        .inboxes
        .drafts
        .send("inb_1", "drf_1")
        .await
        .unwrap();
    assert_eq!(sent.suppressed, vec!["gone@example.com"]);
    assert_eq!(sent.skipped_attachments, vec!["big.zip"]);
    h.join().unwrap();

    let (url, h) = stub(
        200,
        r#"{"object":"inbox","id":"inb_1","address":"support@yourdomain.com","name":null,"from_name":null,"view_mode":"list","domain_id":"dom_1","domain":"yourdomain.com","receiving":"ready","forward_address":null,"last_received_at":null,"created_at":null,"domain_status":"verified"}"#,
        "",
    );
    let inbox = client(url).inboxes.get("inb_1").await.unwrap();
    assert_eq!(inbox.domain_status.as_deref(), Some("verified"));
    h.join().unwrap();
}

/// A batch that left some emails out answers 200 with `errors`; a batch
/// stopped part way through carries `failed_index` and `errors` on the error;
/// a received-email forward names the files it could not attach.
#[tokio::test]
async fn batch_item_errors_and_forward_skipped_attachments() {
    let email = || {
        senddart::BatchEmailOptions::new("a@yourdomain.com", ["b@example.com"], "Hi").with_text("x")
    };
    let (url, h) = stub(
        200,
        r#"{"data":[{"id":"em_1"},{"id":"em_3"}],"errors":[{"index":1,"name":"validation_error","message":"Recipient is suppressed."}]}"#,
        "",
    );
    let res = client(url)
        .batch
        .send_emails(vec![email(), email(), email()])
        .await
        .unwrap();
    assert_eq!(res.data.len(), 2);
    assert_eq!(
        (res.errors[0].index, res.errors[0].name.as_str()),
        (1, "validation_error")
    );
    h.join().unwrap();

    let (url, h) = stub(
        429,
        r#"{"statusCode":429,"name":"daily_quota_exceeded","message":"Daily send limit reached.","sent":[{"id":"em_1"}],"sent_count":1,"failed_index":2,"errors":[{"index":1,"name":"validation_error","message":"Recipient is suppressed."}]}"#,
        "",
    );
    let mb = SendDart::builder("mb_test_key")
        .base_url(url)
        .max_retries(0)
        .build();
    let err = mb
        .batch
        .send_emails(vec![email(), email(), email()])
        .await
        .unwrap_err();
    let api = err.api().expect("an API error");
    assert_eq!(api.failed_index(), Some(2));
    assert_eq!(api.errors().map(|e| e.len()), Some(1));
    assert_eq!(api.sent_count, 1);
    h.join().unwrap();

    let (url, h) = stub(
        200,
        r#"{"object":"email","id":"em_9","skipped_attachments":["scan.pdf"]}"#,
        "",
    );
    let fwd = client(url)
        .emails
        .receiving
        .forward(
            "rcv_1",
            senddart::ForwardReceivedEmailOptions::new("a@yourdomain.com", ["c@example.com"]),
        )
        .await
        .unwrap();
    assert_eq!(fwd.skipped_attachments, vec!["scan.pdf"]);
    h.join().unwrap();
}

/// A contact addressed by email can be pinned to one domain on the segment
/// and topic calls.
#[tokio::test]
async fn contact_segment_and_topic_calls_take_a_domain() {
    let (url, h) = stub(200, r#"{"id":"seg_1"}"#, "");
    client(url)
        .contacts
        .add_to_segment_in_domain("jane@example.com", "seg_1", "example.com")
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "POST /contacts/jane%40example.com/segments/seg_1?domain=example.com",
    );

    let (url, h) = stub(200, r#"{"object":"list","has_more":false,"data":[]}"#, "");
    client(url)
        .contacts
        .list_segments_in_domain(
            "jane@example.com",
            "example.com",
            Some(PaginationParams::new().with_limit(5)),
        )
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /contacts/jane%40example.com/segments?limit=5&domain=example.com",
    );

    let (url, h) = stub(200, r#"{"id":"con_1"}"#, "");
    client(url)
        .contacts
        .update_topics(
            "jane@example.com",
            senddart::UpdateContactTopicsOptions::new()
                .with_topic("top_1", senddart::SubscriptionState::OptOut)
                .with_domain("example.com"),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /contacts/jane%40example.com/topics");
    assert_eq!(body_of(&req)["domain"], "example.com");
}

/// CSV import results name the first skipped rows and count repeated emails;
/// an event send says when the run limit kept the contact out; enabling with
/// `allow_partial` sends it, and the shortfall 409 keeps its numbers.
#[tokio::test]
async fn import_rows_event_run_limit_and_allow_partial() {
    let (url, h) = stub(
        201,
        r#"{"object":"contact_import","imported":2,"updated":0,"skipped":2,"total":4,"bad_rows":[{"row":3,"reason":"Not a valid email."}],"duplicate_rows":1}"#,
        "",
    );
    let res = client(url)
        .contacts
        .import("aud_1", "email\na@b.com", senddart::ImportCsvOptions::new())
        .await
        .unwrap();
    let bad = res.bad_rows.unwrap();
    assert_eq!(
        (bad[0].row, bad[0].reason.as_str()),
        (3, "Not a valid email.")
    );
    assert_eq!(res.duplicate_rows, Some(1));
    h.join().unwrap();

    let (url, h) = stub(
        200,
        r#"{"object":"event","id":"evt_1","event":"signup","contact_id":"con_1","enrolled":0,"run_limit_reached":true}"#,
        "",
    );
    let sent = client(url)
        .events
        .send(
            senddart::SendEventOptions::new("signup", "example.com").with_email("jane@example.com"),
        )
        .await
        .unwrap();
    assert!(sent.run_limit_reached);
    h.join().unwrap();

    let (url, h) = stub(
        409,
        r#"{"statusCode":409,"name":"insufficient_automation_runs","message":"Upgrade your plan, or repeat the request with allow_partial.","contacts":500,"runs_left":120}"#,
        "",
    );
    let err = client(url)
        .automations
        .update(
            "aut_1",
            senddart::UpdateAutomationOptions::new().with_status("enabled"),
        )
        .await
        .unwrap_err();
    let api = err.api().expect("an API error");
    assert_eq!(
        (api.status_code, api.name.as_str()),
        (409, "insufficient_automation_runs")
    );
    let body = api.body.as_ref().unwrap();
    assert_eq!(
        (body["contacts"].as_u64(), body["runs_left"].as_u64()),
        (Some(500), Some(120))
    );
    h.join().unwrap();

    let (url, h) = stub(200, r#"{"object":"automation","id":"aut_1"}"#, "");
    let _ = client(url)
        .automations
        .update(
            "aut_1",
            senddart::UpdateAutomationOptions::new()
                .with_status("enabled")
                .with_allow_partial(true),
        )
        .await;
    assert_eq!(
        body_of(&h.join().unwrap()),
        serde_json::json!({ "status": "enabled", "allow_partial": true })
    );
}
