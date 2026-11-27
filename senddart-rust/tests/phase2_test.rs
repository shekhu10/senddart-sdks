//! Tests for the SDK phase-2 endpoints outside inboxes: suppressions, usage,
//! reputation (and its error detail), domain tracking, email metrics / share, webhook events, campaign recipients / links, event
//! get, run cancel, API key writes and the new list params and fields.

mod common;

use std::collections::HashMap;

use common::{assert_line, body_of, client, stub};
use senddart::{
    BatchAddSuppressionsOptions, BatchRemoveSuppressionsOptions, CreateSuppressionOptions,
    EmailMetricsParams, ImportCsvOptions, ListAutomationRunsParams, ListCampaignRecipientsParams,
    ListEmailsParams, ListReceivedEmailsParams, ListSuppressionsParams, ListTemplatesParams,
    ListWebhookEventsParams, NextStageCounts, SendDart, SendEmailOptions, REPUTATION_CAUSES,
    REPUTATION_LIFTED_BY, REPUTATION_REASONS, SENDING_CAPACITY_STATUSES, TEMPLATE_FOLDER_ROOT,
};
use serde_json::json;

const SUPPRESSION: &str = r#"{"object":"suppression","id":"42","email":"jane@example.com","origin":"manual","domain":null,"created_at":"2026-11-20T00:00:00.000Z"}"#;

#[tokio::test]
async fn suppressions_create_list_get_remove() {
    let (url, h) = stub(201, SUPPRESSION, "");
    let s = client(url)
        .suppressions
        .create(CreateSuppressionOptions::new("jane@example.com"))
        .await
        .unwrap();
    assert_eq!(
        (s.id.as_str(), s.origin.as_str(), s.domain),
        ("42", "manual", None)
    );
    let req = h.join().unwrap();
    assert_line(&req, "POST /suppressions");
    assert_eq!(body_of(&req), json!({"email":"jane@example.com"}));

    let (url, h) = stub(200, r#"{"object":"list","has_more":true,"data":[]}"#, "");
    let list = client(url)
        .suppressions
        .list(Some(
            ListSuppressionsParams::new()
                .with_limit(10)
                .with_origin("bounce")
                .with_search("example.com")
                .with_created_after("2026-01-01T00:00:00Z"),
        ))
        .await
        .unwrap();
    assert!(list.has_more);
    assert_line(
        &h.join().unwrap(),
        "GET /suppressions?limit=10&origin=bounce&search=example.com&created_after=2026-01-01T00%3A00%3A00Z",
    );

    let (url, h) = stub(200, SUPPRESSION, "");
    client(url)
        .suppressions
        .get("jane@example.com")
        .await
        .unwrap();
    assert_line(&h.join().unwrap(), "GET /suppressions/jane%40example.com");

    let (url, h) = stub(
        200,
        r#"{"object":"suppression","id":"42","email":"jane@example.com","deleted":true}"#,
        "",
    );
    let removed = client(url).suppressions.remove("42").await.unwrap();
    assert!(removed.deleted && removed.email == "jane@example.com");
    assert_line(&h.join().unwrap(), "DELETE /suppressions/42");
}

#[tokio::test]
async fn suppressions_batch_add_and_remove() {
    let (url, h) = stub(
        200,
        r#"{"object":"list","data":[],"skipped":[{"email":"bad","reason":"invalid"}]}"#,
        "",
    );
    let added = client(url)
        .suppressions
        .batch_add(BatchAddSuppressionsOptions::new([
            "jane@example.com",
            "bad",
        ]))
        .await
        .unwrap();
    assert_eq!(added.skipped[0].reason, "invalid");
    let req = h.join().unwrap();
    assert_line(&req, "POST /suppressions/batch/add");
    assert_eq!(body_of(&req), json!({"emails":["jane@example.com","bad"]}));

    let body = r#"{"object":"list","data":[{"object":"suppression","id":"42","email":"jane@example.com","origin":"bounce","domain":"yourdomain.com","created_at":null}]}"#;
    let (url, h) = stub(200, body, "");
    let removed = client(url)
        .suppressions
        .batch_remove(BatchRemoveSuppressionsOptions::new(Vec::<String>::new()).with_ids(["42"]))
        .await
        .unwrap();
    assert_eq!(removed.data[0].domain.as_deref(), Some("yourdomain.com"));
    let req = h.join().unwrap();
    assert_line(&req, "POST /suppressions/batch/remove");
    assert_eq!(body_of(&req), json!({"ids":["42"]}));
}

#[tokio::test]
async fn usage_get_decodes_null_limits() {
    let body = r#"{"object":"usage","transactional":{"plan":{"id":"pro","name":"Pro"},"monthly":{"used":10,"limit":50000,"received":3},"daily":{"used":1,"limit":null,"received":0},"webhook_endpoints":null},"marketing":{"plan":{"id":"free","name":"Free"},"contacts":{"used":5,"limit":1000},"segments":{"used":0,"limit":null},"broadcasts":"unlimited"},"team":{"ai_credits":{"used":1,"limit":10},"automation_runs":{"used":0,"limit":100},"domains":{"used":1,"limit":3},"inboxes":{"used":1,"limit":3},"retention_days":30}}"#;
    let (url, h) = stub(200, body, "");
    let u = client(url).usage.get().await.unwrap();
    assert_eq!(u.transactional.plan.id, "pro");
    assert_eq!(u.transactional.monthly.limit, Some(50000));
    assert!(u.transactional.daily.limit.is_none() && u.transactional.webhook_endpoints.is_none());
    assert_eq!(
        (u.marketing.broadcasts.as_str(), u.team.retention_days),
        ("unlimited", Some(30))
    );
    assert_line(&h.join().unwrap(), "GET /usage");
}

#[tokio::test]
async fn reputation_get_decodes_account_and_domain() {
    let (url, h) = stub(200, include_str!("fixtures/reputation_get.json"), "");
    let c = client(url).reputation.get().await.unwrap();
    assert_line(&h.join().unwrap(), "GET /reputation");
    assert_eq!(
        (c.object.as_str(), c.support_email.as_str(), c.domains.len()),
        ("sending_capacity", "support@senddart.com", 1)
    );

    let a = &c.account;
    assert_eq!(
        (a.scope.as_str(), a.status.as_str(), a.label.as_str()),
        ("account", "healthy", "Warming up")
    );
    assert!(a.domain_id.is_none() && a.domain_name.is_none() && a.domain_key.is_none());
    assert!(!a.summary.is_empty() && a.sending);
    assert_eq!(
        (a.reason.as_deref(), a.cause.as_deref()),
        (Some("warming_up"), None)
    );
    assert_eq!((a.stage, a.max_stage), (2, 4));
    assert_eq!(
        (a.hourly.limit, a.hourly.used, a.hourly.remaining),
        (Some(300), 25, Some(275))
    );
    assert_eq!(
        a.hourly.resets_at.as_deref(),
        Some("2026-11-18T09:12:40.000Z")
    );
    assert_eq!(
        (a.daily.limit, a.daily.used, a.daily.remaining),
        (Some(2000), 98, Some(1902))
    );
    assert_eq!(
        a.daily.resets_at.as_deref(),
        Some("2026-11-18T10:02:11.000Z")
    );
    let next = a.next_stage.as_ref().expect("next_stage while warming up");
    assert_eq!(
        (next.stage, next.hourly_limit, next.daily_limit),
        (3, 1000, 10000)
    );
    assert_eq!(
        next.requires,
        NextStageCounts {
            days_since_first_send: 7,
            accepted_emails: 2000
        }
    );
    assert_eq!(
        next.progress,
        NextStageCounts {
            days_since_first_send: 4,
            accepted_emails: 1025
        }
    );
    assert_eq!(a.lifted_by.as_deref(), Some("next_stage"));
    assert!(a
        .lifts_when
        .as_deref()
        .is_some_and(|s| s.starts_with("Stage 3")));
    assert_eq!(a.first_send_at.as_deref(), Some("2026-11-14T09:00:00.000Z"));

    let d = &c.domains[0];
    assert_eq!(
        (
            d.scope.as_str(),
            d.domain_id.as_deref(),
            d.domain_name.as_deref(),
            d.domain_key.as_deref()
        ),
        (
            "domain",
            Some("4ef9a417-02e9-4d39-ad75-9611e0fcc33c"),
            Some("example.com"),
            Some("example.com")
        )
    );
    assert_eq!(
        (
            d.status.as_str(),
            d.label.as_str(),
            d.reason.as_deref(),
            d.cause.as_deref()
        ),
        (
            "throttled",
            "Limited",
            Some("complaint_throttle"),
            Some("complaints")
        )
    );
    assert_eq!((d.hourly.limit, d.hourly.remaining), (Some(25), Some(0)));
    assert_eq!((d.daily.limit, d.daily.remaining), (Some(100), Some(2)));
    assert!(d.next_stage.is_none() && d.lifts_when.is_some() && d.first_send_at.is_some());
    assert_eq!(d.lifted_by.as_deref(), Some("recovery"));
    assert!(SENDING_CAPACITY_STATUSES.contains(&d.status.as_str()));
    assert!(REPUTATION_REASONS.contains(&d.reason.as_deref().unwrap()));
    assert!(
        REPUTATION_CAUSES.contains(&"complaints") && REPUTATION_LIFTED_BY.contains(&"recovery")
    );
}

/// A `null` limit (no limit applies) reads as `None`, never `0`; unknown
/// fields are ignored.
#[tokio::test]
async fn reputation_get_decodes_null_windows() {
    let body = r#"{"object":"sending_capacity","account":{"scope":"account","status":"healthy","label":"No limit","summary":"x","reason":null,"cause":null,"stage":0,"max_stage":4,"sending":true,"hourly":{"limit":null,"used":3,"remaining":null,"resets_at":null},"daily":{"limit":null,"used":3,"remaining":null,"resets_at":null},"next_stage":null,"lifted_by":null,"lifts_when":null,"first_send_at":null,"new_field":1},"domains":[],"support_email":"support@senddart.com"}"#;
    let (url, _h) = stub(200, body, "");
    let a = client(url).reputation.get().await.unwrap().account;
    assert_eq!(
        (a.hourly.limit, a.hourly.remaining, a.hourly.used),
        (None, None, 3)
    );
    assert!(a.hourly.resets_at.is_none() && a.daily.limit.is_none());
    assert!(a.reason.is_none() && a.lifted_by.is_none() && a.lifts_when.is_none());
    assert!(a.next_stage.is_none() && a.first_send_at.is_none());
}

/// The documented `429 reputation_limit_exceeded` body exposes every 1.3.0
/// reputation field on the error.
#[tokio::test]
async fn reputation_limit_error_exposes_every_field() {
    let (url, _h) = stub(
        429,
        include_str!("fixtures/reputation_limit_exceeded.json"),
        "",
    );
    let mb = SendDart::builder("mb_test_key")
        .base_url(url)
        .max_retries(0)
        .build();
    let err = mb
        .emails
        .send(SendEmailOptions::new("a@b.com", ["c@d.com"], "x"))
        .await
        .expect_err("429");
    let api = err.api().expect("ApiError");
    assert_eq!(
        (api.status_code, api.name.as_str()),
        (429, "reputation_limit_exceeded")
    );
    let rep = api.reputation.as_ref().expect("reputation detail");
    assert!(rep.retryable);
    assert_eq!(
        (rep.scope.as_str(), rep.status.as_deref()),
        ("tenant", Some("throttled"))
    );
    assert_eq!(
        (rep.reason.as_deref(), rep.cause.as_deref()),
        (Some("complaint_throttle"), Some("complaints"))
    );
    assert_eq!(
        (rep.stage, rep.max_stage, rep.requested),
        (Some(2), Some(4), Some(1))
    );
    assert_eq!(rep.limit_window.as_deref(), Some("hourly"));
    assert_eq!(
        (
            rep.hourly_limit,
            rep.daily_limit,
            rep.hourly_used,
            rep.daily_used
        ),
        (Some(25), Some(100), Some(25), Some(60))
    );
    assert_eq!(rep.retry_at.as_deref(), Some("2026-11-18T14:05:02.000Z"));
    assert!(rep.next_stage.is_none());
    assert_eq!(rep.lifted_by.as_deref(), Some("recovery"));
    assert!(rep
        .lifts_when
        .as_deref()
        .is_some_and(|s| s.contains("24 hours")));
}

/// A warming-up refusal carries the next stage on the error too.
#[tokio::test]
async fn reputation_error_carries_next_stage() {
    let body = r#"{"statusCode":429,"name":"reputation_limit_exceeded","message":"x","reputation":{"retryable":true,"scope":"domain","reason":"warming_up","cause":null,"stage":1,"max_stage":4,"limit_window":"daily","next_stage":{"stage":2,"hourly_limit":300,"daily_limit":2000,"requires":{"days_since_first_send":3,"accepted_emails":500},"progress":{"days_since_first_send":1,"accepted_emails":20}},"lifted_by":"next_stage","lifts_when":"Stage 2 starts automatically."}}"#;
    let (url, _h) = stub(429, body, "");
    let mb = SendDart::builder("mb_test_key")
        .base_url(url)
        .max_retries(0)
        .build();
    let err = mb
        .emails
        .send(SendEmailOptions::new("a@b.com", ["c@d.com"], "x"))
        .await
        .expect_err("429");
    let rep = err
        .api()
        .and_then(|a| a.reputation.clone())
        .expect("reputation");
    assert!(rep.cause.is_none());
    assert_eq!(
        (rep.limit_window.as_deref(), rep.lifted_by.as_deref()),
        (Some("daily"), Some("next_stage"))
    );
    let next = rep.next_stage.expect("next_stage");
    assert_eq!(
        (
            next.stage,
            next.requires.accepted_emails,
            next.progress.days_since_first_send
        ),
        (2, 500, 1)
    );
}

#[tokio::test]
async fn domain_tracking_active_and_health_none_decode() {
    let domain = r#"{"object":"domain","id":"d_1","name":"example.com","status":"verified","region":"us-east-1","created_at":"2026-11-01T00:00:00.000Z","records":[],"open_tracking":true,"click_tracking":false,"tracking_subdomain":"email","tracking_verified":true,"tracking_active":true}"#;
    let (url, h) = stub(200, domain, "");
    let d = client(url).domains.get("d_1").await.unwrap();
    assert_line(&h.join().unwrap(), "GET /domains/d_1");
    assert_eq!(
        (
            d.tracking_active,
            d.tracking_verified,
            d.tracking_subdomain.as_deref()
        ),
        (Some(true), Some(true), Some("email"))
    );

    let (url, h) = stub(
        200,
        r#"{"custom_host":null,"status":"none","checked_at":"2026-11-27T00:00:00.000Z"}"#,
        "",
    );
    let health = client(url).domains.tracking_health("d_1").await.unwrap();
    assert_line(&h.join().unwrap(), "GET /domains/d_1/tracking-health");
    assert_eq!((health.status.as_str(), health.custom_host), ("none", None));
}

#[tokio::test]
async fn email_metrics_and_share() {
    let body = r#"{"object":"list","start_date":"2026-11-01","end_date":"2026-11-07","dimensions":["period"],"data":[{"sent":5,"failed":1,"delivered":4,"delivery_delayed":0,"opened":2,"clicked":1,"bounced":0,"complained":0,"period":"2026-11-01"}]}"#;
    let (url, h) = stub(200, body, "");
    let m = client(url)
        .emails
        .metrics(
            EmailMetricsParams::new()
                .with_start_date("2026-11-01")
                .with_end_date("2026-11-07")
                .with_dimensions("period"),
        )
        .await
        .unwrap();
    let row = &m.data[0];
    assert_eq!(
        (row.sent, row.delivered, row.period.as_deref()),
        (5, 4, Some("2026-11-01"))
    );
    assert!(row.domain_id.is_none());
    assert_line(
        &h.join().unwrap(),
        "GET /emails/metrics?start_date=2026-11-01&end_date=2026-11-07&dimensions=period",
    );

    let (url, h) = stub(
        200,
        r#"{"object":"email_share","email_id":"em_1","url":"https://www.senddart.com/share/t","expires_at":"2026-11-23T00:00:00.000Z"}"#,
        "",
    );
    let share = client(url).emails.share("em_1").await.unwrap();
    assert_eq!(share.email_id, "em_1");
    assert_line(&h.join().unwrap(), "POST /emails/em_1/share");
}

#[tokio::test]
async fn list_filters_send_the_new_params() {
    let empty = r#"{"object":"list","has_more":false,"data":[]}"#;
    let (url, h) = stub(200, empty, "");
    client(url)
        .emails
        .list_filtered(Some(
            ListEmailsParams::new()
                .with_statuses(["bounced", "failed"])
                .with_api_key_id("7")
                .with_query("invoice"),
        ))
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /emails?statuses=bounced%2Cfailed&api_key_id=7&query=invoice",
    );

    let (url, h) = stub(200, empty, "");
    client(url)
        .emails
        .receiving
        .list_filtered(Some(
            ListReceivedEmailsParams::new()
                .with_search("invoice")
                .with_created_before("2026-11-02T00:00:00Z"),
        ))
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /emails/receiving?search=invoice&created_before=2026-11-02T00%3A00%3A00Z",
    );

    let (url, h) = stub(200, empty, "");
    client(url)
        .automations
        .runs_filtered(
            "aut_1",
            Some(
                ListAutomationRunsParams::new()
                    .with_status(["cancelled", "quota_exceeded"])
                    .with_created_after("2026-11-01T00:00:00Z"),
            ),
        )
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /automations/aut_1/runs?status=cancelled%2Cquota_exceeded&created_after=2026-11-01T00%3A00%3A00Z",
    );

    let body = r#"{"object":"list","has_more":false,"data":[{"id":"t1","name":"A","created_at":"x","updated_at":"y","folder_id":null},{"id":"t2","name":"B","created_at":"x","updated_at":"y","folder_id":"fld_1"}]}"#;
    let (url, h) = stub(200, body, "");
    let list = client(url)
        .templates
        .list_filtered(Some(
            ListTemplatesParams::new()
                .with_limit(10)
                .with_folder_id(TEMPLATE_FOLDER_ROOT),
        ))
        .await
        .unwrap();
    assert_eq!(
        (
            list.data[0].folder_id.as_deref(),
            list.data[1].folder_id.as_deref()
        ),
        (None, Some("fld_1"))
    );
    assert_line(&h.join().unwrap(), "GET /templates?limit=10&folder_id=root");
}

#[tokio::test]
async fn webhook_events_list_get_attempts_replay() {
    let event = r#"{"object":"webhook_event","id":"msg_1","webhook_id":"9","type":"email.bounced","status":"failed","attempts":5,"response_status":500,"error":"boom","created_at":"a","last_attempt_at":"b","payload":{"type":"email.bounced","created_at":"a","data":{"email_id":"em_1"}}}"#;
    let (url, h) = stub(200, event, "");
    let ev = client(url).webhooks.get_event("9", "msg_1").await.unwrap();
    assert_eq!(
        (ev.event_type.as_str(), ev.response_status),
        ("email.bounced", Some(500))
    );
    let payload = ev.payload.unwrap();
    assert_eq!(payload["type"], "email.bounced");
    assert_eq!(payload["data"]["email_id"], "em_1");
    assert_line(&h.join().unwrap(), "GET /webhooks/9/events/msg_1");

    let (url, h) = stub(200, r#"{"object":"list","has_more":true,"data":[]}"#, "");
    client(url)
        .webhooks
        .list_events(
            "9",
            Some(
                ListWebhookEventsParams::new()
                    .with_limit(50)
                    .with_status("failed")
                    .with_type("email.bounced"),
            ),
        )
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /webhooks/9/events?limit=50&status=failed&type=email.bounced",
    );

    let attempt = r#"{"object":"webhook_event_attempt","id":"77","event_id":"msg_1","attempt":6,"status":"succeeded","response_status":200,"error":null,"created_at":"c"}"#;
    let (url, h) = stub(
        200,
        r#"{"object":"list","has_more":false,"data":[{"object":"webhook_event_attempt","id":"77","event_id":"msg_1","attempt":6,"status":"succeeded","response_status":200,"error":null,"created_at":"c"}]}"#,
        "",
    );
    let attempts = client(url)
        .webhooks
        .list_event_attempts("9", "msg_1")
        .await
        .unwrap();
    assert_eq!(attempts.data[0].attempt, 6);
    assert_line(&h.join().unwrap(), "GET /webhooks/9/events/msg_1/attempts");

    let replay: &'static str = Box::leak(
        format!(r#"{{"object":"webhook_event_replay","id":"msg_1","delivered":true,"attempt":{attempt},"event":{event}}}"#)
            .into_boxed_str(),
    );
    let (url, h) = stub(200, replay, "");
    let r = client(url)
        .webhooks
        .replay_event("9", "msg_1")
        .await
        .unwrap();
    assert_eq!(
        (r.attempt.status.as_str(), r.event.id.as_str()),
        ("succeeded", "msg_1")
    );
    assert_eq!(r.delivered, Some(true));
    assert_line(&h.join().unwrap(), "POST /webhooks/9/events/msg_1/replay");

    // A replay the endpoint did not take is the same 422 error, with the new
    // attempt and the event in its body.
    let failed: &'static str = Box::leak(
        format!(r#"{{"statusCode":422,"name":"webhook_delivery_failed","message":"The endpoint timed out. The replay was not delivered.","object":"webhook_event_replay","id":"msg_1","delivered":false,"attempt":{attempt},"event":{event}}}"#)
            .into_boxed_str(),
    );
    let (url, h) = stub(422, failed, "");
    let err = client(url)
        .webhooks
        .replay_event("9", "msg_1")
        .await
        .expect_err("a failed replay is an Err");
    let api = err.api().expect("an API error");
    assert_eq!(
        (api.status_code, api.name.as_str()),
        (422, "webhook_delivery_failed")
    );
    let body = api.body.as_ref().expect("the body is kept");
    assert_eq!(body["delivered"], false);
    assert_eq!(body["attempt"]["attempt"], 6);
    h.join().unwrap();
}

#[tokio::test]
async fn campaign_recipients_links_event_get_and_cancel_run() {
    let (url, h) = stub(
        200,
        r#"{"object":"list","has_more":true,"data":[{"object":"campaign_recipient","id":"11","email":"jane@example.com","contact_id":null,"status":"opened","sent_at":null,"opened_at":"x","clicked_at":null,"open_count":2,"click_count":0}]}"#,
        "",
    );
    let rec = client(url)
        .campaigns
        .recipients(
            "cmp_1",
            Some(
                ListCampaignRecipientsParams::new()
                    .with_type("opened")
                    .with_limit(5),
            ),
        )
        .await
        .unwrap();
    assert_eq!(
        (rec.data[0].open_count, rec.data[0].contact_id.clone()),
        (2, None)
    );
    assert_line(
        &h.join().unwrap(),
        "GET /campaigns/cmp_1/recipients?type=opened&limit=5",
    );

    let links = r#"{"object":"list","data":[{"object":"campaign_link","url":"https://yourdomain.com/a","clicks":7}]}"#;
    let (url, h) = stub(200, links, "");
    let got = client(url).campaigns.clicked_links("cmp_1").await.unwrap();
    assert_eq!(got.data[0].clicks, 7);
    assert_line(&h.join().unwrap(), "GET /campaigns/cmp_1/clicked-links");
    let (url, h) = stub(200, links, "");
    client(url)
        .campaigns
        .clicked_links_with_limit("cmp_1", 100)
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /campaigns/cmp_1/clicked-links?limit=100",
    );

    let (url, h) = stub(
        200,
        r#"{"object":"event","id":"evt_1","name":"signup.completed","schema":{"plan":"string"},"created_at":"x","updated_at":"y"}"#,
        "",
    );
    let ev = client(url).events.get("signup.completed").await.unwrap();
    assert_eq!(ev.id, "evt_1");
    assert_line(&h.join().unwrap(), "GET /events/signup.completed");

    let (url, h) = stub(
        200,
        r#"{"object":"automation_run","id":"run_1","automation_id":"aut_1","status":"cancelled","cancelled":true}"#,
        "",
    );
    let run = client(url)
        .automations
        .cancel_run("aut_1", "run_1")
        .await
        .unwrap();
    assert!(run.cancelled && run.status == "cancelled");
    assert_line(
        &h.join().unwrap(),
        "POST /automations/aut_1/runs/run_1/cancel",
    );
}

#[tokio::test]
async fn import_mapping_and_preview_fields() {
    let (url, h) = stub(
        200,
        r#"{"object":"contact_import_preview","file_name":"a.csv","header_row":["E-mail","Notes"],"header_is_data":false,"mapping":{"E-mail":"email","Notes":"ignore"}}"#,
        "",
    );
    let mapping = HashMap::from([
        ("E-mail".to_string(), "email".to_string()),
        ("Notes".to_string(), "ignore".to_string()),
    ]);
    let p = client(url)
        .contacts
        .preview_import_with_mapping("aud_1", "k", mapping)
        .await
        .unwrap();
    assert_eq!(p.header_row, vec!["E-mail", "Notes"]);
    assert!(!p.header_is_data);
    assert_eq!(p.mapping["E-mail"], "email");
    let req = h.join().unwrap();
    assert_line(&req, "POST /audiences/aud_1/contacts/import/preview");
    assert_eq!(
        body_of(&req),
        json!({"storage_key":"k","mapping":{"E-mail":"email","Notes":"ignore"}})
    );

    let (url, h) = stub(
        200,
        r#"{"object":"contact_import","imported":1,"updated":0,"skipped":0,"total":1}"#,
        "",
    );
    client(url)
        .contacts
        .import_from_storage_key(
            "aud_1",
            "k",
            ImportCsvOptions::new().with_mapping("E-mail", "email"),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "POST /audiences/aud_1/contacts/import");
    assert_eq!(
        body_of(&req),
        json!({"storage_key":"k","mapping":{"E-mail":"email"}})
    );
}

#[tokio::test]
async fn campaign_and_template_new_fields_decode() {
    let (url, h) = stub(
        200,
        r#"{"object":"campaign","id":"c1","audience_id":"a1","status":"draft","updated_at":"2026-11-21T00:00:00.000Z"}"#,
        "",
    );
    let c = client(url).campaigns.get("c1").await.unwrap();
    assert_eq!(c.updated_at.as_deref(), Some("2026-11-21T00:00:00.000Z"));
    h.join().unwrap();

    let (url, h) = stub(
        200,
        r#"{"object":"template","id":"t2","name":"B","created_at":"x","updated_at":"y","folder_id":"fld_1","created_by":"me@yourdomain.com"}"#,
        "",
    );
    let t = client(url).templates.get("t2").await.unwrap();
    assert_eq!(
        (t.folder_id.as_deref(), t.created_by.as_deref()),
        (Some("fld_1"), Some("me@yourdomain.com"))
    );
    h.join().unwrap();

    let (url, h) = stub(
        200,
        r#"{"object":"list","has_more":false,"data":[{"object":"automation","id":"aut_1","audience_id":"a1","name":"N","trigger":"x","status":"draining"}]}"#,
        "",
    );
    let list = client(url).automations.list(None).await.unwrap();
    assert_eq!(list.data[0].status, "draining");
    h.join().unwrap();
}
