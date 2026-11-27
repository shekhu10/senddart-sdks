//! Tests for `senddart.inboxes` and its `labels`, `threads`, `drafts` and
//! `agent` services: method, path, query / body, and response decoding.

mod common;

use common::{assert_line, body_of, client, stub};
use senddart::{
    AddInboxThreadLabelsOptions, CreateInboxLabelOptions, CreateInboxOptions,
    ForwardInboxThreadEmailOptions, InboxAgentTone, ListInboxThreadEmailsParams,
    ListInboxThreadsParams, ListInboxesParams, ReplyInboxThreadEmailOptions,
    SearchInboxThreadsParams, SetInboxThreadLabelsOptions, UpdateInboxAgentOptions,
    UpdateInboxLabelOptions, UpdateInboxOptions, UpdateInboxThreadOptions,
};
use serde_json::json;

const INBOX: &str = r#"{"object":"inbox","id":"inb_1","address":"support@yourdomain.com","name":"Support","from_name":null,"view_mode":"list","domain_id":"dom_1","domain":"yourdomain.com","receiving":"ready","forward_address":null,"unread":2,"drafts":1,"last_received_at":null,"created_at":"2026-11-01T00:00:00.000Z"}"#;
const THREAD: &str = r#"{"object":"inbox_thread","id":"thr_1","inbox_id":"inb_1","subject":"Invoice","snippet":"Hi","participants":[{"a":"jane@example.com","n":"Jane"}],"folder":"archive","unread":false,"assignee":null,"messages":3,"sent_only":false,"has_attachments":true,"has_draft":false,"labels":[{"id":"lbl_1","name":"Billing","color":"gray"}],"column":null,"last_message_at":"2026-11-20T00:00:00.000Z","trashed_at":null}"#;
const SENT: &str = r#"{"object":"email","id":"em_9","inbox_id":"inb_1","thread_id":"thr_1"}"#;

#[tokio::test]
async fn inbox_create_list_get_update_remove() {
    let (url, h) = stub(201, INBOX, "");
    let inbox = client(url)
        .inboxes
        .create(
            CreateInboxOptions::new()
                .with_email_address("support@yourdomain.com")
                .with_name("Support")
                .with_from_name("Support team"),
        )
        .await
        .unwrap();
    assert_eq!(
        (inbox.id.as_str(), inbox.receiving.as_str()),
        ("inb_1", "ready")
    );
    assert_eq!((inbox.unread, inbox.from_name), (2, None));
    let req = h.join().unwrap();
    assert_line(&req, "POST /inboxes");
    assert_eq!(
        body_of(&req),
        json!({"email_address":"support@yourdomain.com","name":"Support","from_name":"Support team"})
    );

    let body: &'static str = Box::leak(
        format!(r#"{{"object":"list","has_more":true,"data":[{INBOX}]}}"#).into_boxed_str(),
    );
    let (url, h) = stub(200, body, "");
    let list = client(url)
        .inboxes
        .list(Some(
            ListInboxesParams::new().with_limit(5).with_after("inb_0"),
        ))
        .await
        .unwrap();
    assert!(list.has_more);
    assert_line(&h.join().unwrap(), "GET /inboxes?limit=5&after=inb_0");

    let (url, h) = stub(200, INBOX, "");
    client(url).inboxes.get("inb_1").await.unwrap();
    assert_line(&h.join().unwrap(), "GET /inboxes/inb_1");

    let (url, h) = stub(200, INBOX, "");
    client(url)
        .inboxes
        .update(
            "inb_1",
            UpdateInboxOptions::new().with_name("Customer support"),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /inboxes/inb_1");
    assert_eq!(body_of(&req), json!({"name":"Customer support"}));

    let (url, h) = stub(200, r#"{"object":"inbox","id":"inb_1","deleted":true}"#, "");
    assert!(client(url).inboxes.remove("inb_1").await.unwrap().deleted);
    assert_line(&h.join().unwrap(), "DELETE /inboxes/inb_1");
}

#[tokio::test]
async fn inbox_labels_round_trip() {
    let label = r#"{"object":"inbox_label","id":"lbl_1","inbox_id":"inb_1","name":"Billing","color":"gray","threads":4}"#;
    let (url, h) = stub(201, label, "");
    let created = client(url)
        .inboxes
        .labels
        .create("inb_1", CreateInboxLabelOptions::new("Billing"))
        .await
        .unwrap();
    assert_eq!(created.threads, 4);
    let req = h.join().unwrap();
    assert_line(&req, "POST /inboxes/inb_1/labels");
    assert_eq!(body_of(&req), json!({"name":"Billing"}));

    let (url, h) = stub(200, r#"{"object":"list","has_more":false,"data":[]}"#, "");
    client(url).inboxes.labels.list("inb_1").await.unwrap();
    assert_line(&h.join().unwrap(), "GET /inboxes/inb_1/labels");

    let (url, h) = stub(200, label, "");
    client(url)
        .inboxes
        .labels
        .update(
            "inb_1",
            "lbl_1",
            UpdateInboxLabelOptions::new()
                .with_name("Invoices")
                .with_color("blue"),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /inboxes/inb_1/labels/lbl_1");
    assert_eq!(body_of(&req), json!({"name":"Invoices","color":"blue"}));

    let (url, h) = stub(
        200,
        r#"{"object":"inbox_label","id":"lbl_1","inbox_id":"inb_1","deleted":true}"#,
        "",
    );
    let removed = client(url)
        .inboxes
        .labels
        .remove("inb_1", "lbl_1")
        .await
        .unwrap();
    assert!(removed.deleted && removed.inbox_id == "inb_1");
    assert_line(&h.join().unwrap(), "DELETE /inboxes/inb_1/labels/lbl_1");
}

#[tokio::test]
async fn inbox_agent_get_and_partial_tone_update() {
    let agent = r#"{"object":"inbox_agent","inbox_id":"inb_1","instructions":"","actions":["draft_reply"],"tone":{"length":50,"register":50},"available_actions":["draft_reply","apply_label","assign","archive","mark_spam","forward"],"updated_at":null}"#;
    let (url, h) = stub(200, agent, "");
    let got = client(url).inboxes.agent.get("inb_1").await.unwrap();
    assert_eq!(
        (got.tone.length, got.available_actions.len()),
        (Some(50), 6)
    );
    assert!(got.updated_at.is_none());
    assert_line(&h.join().unwrap(), "GET /inboxes/inb_1/agent");

    let (url, h) = stub(200, agent, "");
    client(url)
        .inboxes
        .agent
        .update(
            "inb_1",
            UpdateInboxAgentOptions::new()
                .with_instructions("Answer billing questions politely.")
                .with_actions(["draft_reply", "apply_label"])
                .with_tone(InboxAgentTone::new().with_length(0)),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /inboxes/inb_1/agent");
    assert_eq!(
        body_of(&req),
        json!({"instructions":"Answer billing questions politely.","actions":["draft_reply","apply_label"],"tone":{"length":0}})
    );
}

#[tokio::test]
async fn threads_list_and_search_send_their_queries() {
    let body: &'static str = Box::leak(
        format!(r#"{{"object":"list","has_more":false,"data":[{THREAD}]}}"#).into_boxed_str(),
    );
    let (url, h) = stub(200, body, "");
    let list = client(url)
        .inboxes
        .threads
        .list(
            "inb_1",
            Some(
                ListInboxThreadsParams::new()
                    .with_limit(10)
                    .with_folder("archive")
                    .with_label("lbl_1")
                    .with_unread(true),
            ),
        )
        .await
        .unwrap();
    let thread = &list.data[0];
    assert_eq!(thread.participants[0].address, "jane@example.com");
    assert_eq!(thread.participants[0].name.as_deref(), Some("Jane"));
    assert_eq!(
        (thread.messages, thread.labels[0].id.as_str()),
        (3, "lbl_1")
    );
    assert!(thread.assignee.is_none());
    assert_line(
        &h.join().unwrap(),
        "GET /inboxes/inb_1/threads?limit=10&folder=archive&label=lbl_1&unread=true",
    );

    let (url, h) = stub(200, body, "");
    client(url)
        .inboxes
        .threads
        .search(
            "inb_1",
            SearchInboxThreadsParams::new()
                .with_query("invoice")
                .with_from("jane@example.com"),
        )
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /inboxes/inb_1/threads/search?query=invoice&from=jane%40example.com",
    );

    let (url, h) = stub(200, body, "");
    client(url)
        .inboxes
        .threads
        .list("inb_1", None)
        .await
        .unwrap();
    assert_line(&h.join().unwrap(), "GET /inboxes/inb_1/threads");
}

#[tokio::test]
async fn threads_get_update_labels_and_remove() {
    let (url, h) = stub(200, THREAD, "");
    let th = client(url)
        .inboxes
        .threads
        .get("inb_1", "thr_1")
        .await
        .unwrap();
    assert_eq!(th.folder, "archive");
    assert_line(&h.join().unwrap(), "GET /inboxes/inb_1/threads/thr_1");

    let (url, h) = stub(200, THREAD, "");
    client(url)
        .inboxes
        .threads
        .update(
            "inb_1",
            "thr_1",
            UpdateInboxThreadOptions::new()
                .with_folder("archive")
                .with_read(true)
                .clear_assignee(),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "PATCH /inboxes/inb_1/threads/thr_1");
    assert_eq!(
        body_of(&req),
        json!({"folder":"archive","read":true,"assignee":null})
    );

    let (url, h) = stub(200, THREAD, "");
    client(url)
        .inboxes
        .threads
        .add_labels(
            "inb_1",
            "thr_1",
            AddInboxThreadLabelsOptions::new(["lbl_1"]),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "POST /inboxes/inb_1/threads/thr_1/labels");
    assert_eq!(body_of(&req), json!({"labels":["lbl_1"]}));

    let (url, h) = stub(200, THREAD, "");
    client(url)
        .inboxes
        .threads
        .set_labels(
            "inb_1",
            "thr_1",
            SetInboxThreadLabelsOptions::new(Vec::<String>::new()),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(&req, "PUT /inboxes/inb_1/threads/thr_1/labels");
    assert_eq!(body_of(&req), json!({"labels":[]}));

    let (url, h) = stub(200, THREAD, "");
    client(url)
        .inboxes
        .threads
        .remove_label("inb_1", "thr_1", "lbl_1")
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "DELETE /inboxes/inb_1/threads/thr_1/labels/lbl_1",
    );

    let (url, h) = stub(
        200,
        r#"{"object":"inbox_thread","id":"thr_1","inbox_id":"inb_1","deleted":false,"folder":"trash"}"#,
        "",
    );
    let removed = client(url)
        .inboxes
        .threads
        .remove("inb_1", "thr_1")
        .await
        .unwrap();
    assert!(!removed.deleted && removed.folder == "trash");
    assert_line(&h.join().unwrap(), "DELETE /inboxes/inb_1/threads/thr_1");
}

#[tokio::test]
async fn thread_emails_decode() {
    let email = r#"{"object":"inbox_email","id":"msg_1","direction":"in","source_id":"rcv_1","stored":true,"from":"jane@example.com","from_name":"Jane","reply_to":null,"to":["support@yourdomain.com"],"cc":[],"bcc":[],"subject":"Invoice","html":"<p>Hi</p>","text":"Hi","message_id":"<a@b>","flagged":false,"status":null,"error":null,"attachments":[{"id":"0","filename":"a.pdf","content_type":"application/pdf","size":12,"url":"/api/emails/receiving/rcv_1/attachments/0"}],"created_at":"2026-11-20T00:00:00.000Z","inbox_id":"inb_1","thread_id":"thr_1"}"#;
    let (url, h) = stub(200, email, "");
    let m = client(url)
        .inboxes
        .threads
        .get_email("inb_1", "thr_1", "msg_1")
        .await
        .unwrap();
    assert_eq!(
        (m.direction.as_str(), m.source_id.as_str()),
        ("in", "rcv_1")
    );
    assert_eq!(m.attachments[0].size, 12);
    assert!(m.stored && m.status.is_none());
    assert_line(
        &h.join().unwrap(),
        "GET /inboxes/inb_1/threads/thr_1/emails/msg_1",
    );

    let (url, h) = stub(200, r#"{"object":"list","has_more":false,"data":[]}"#, "");
    client(url)
        .inboxes
        .threads
        .list_emails("inb_1", "thr_1")
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /inboxes/inb_1/threads/thr_1/emails",
    );
}

/// `limit` and `after` go out only when set, and `has_more` says whether
/// another page of the conversation follows.
#[tokio::test]
async fn thread_emails_page_with_limit_and_after() {
    let (url, h) = stub(
        200,
        r#"{"object":"list","has_more":true,"data":[{"object":"inbox_email","id":"msg_2","inbox_id":"inb_1","thread_id":"thr_1","direction":"out","source_id":"em_2","stored":true,"from":"support@yourdomain.com","from_name":null,"reply_to":null,"to":["jane@example.com"],"cc":[],"bcc":[],"subject":"Re: Invoice","html":null,"text":"Hi","message_id":null,"flagged":false,"status":"delivered","error":null,"attachments":[],"created_at":"2026-11-20T00:00:00.000Z"}]}"#,
        "",
    );
    let page = client(url)
        .inboxes
        .threads
        .list_emails_with_params(
            "inb_1",
            "thr_1",
            Some(
                ListInboxThreadEmailsParams::new()
                    .with_limit(1)
                    .with_after("msg_1"),
            ),
        )
        .await
        .unwrap();
    assert!(page.has_more);
    assert_eq!(page.data[0].id, "msg_2");
    assert_line(
        &h.join().unwrap(),
        "GET /inboxes/inb_1/threads/thr_1/emails?limit=1&after=msg_1",
    );

    let (url, h) = stub(200, r#"{"object":"list","has_more":false,"data":[]}"#, "");
    client(url)
        .inboxes
        .threads
        .list_emails_with_params(
            "inb_1",
            "thr_1",
            Some(ListInboxThreadEmailsParams::new().with_limit(50)),
        )
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /inboxes/inb_1/threads/thr_1/emails?limit=50",
    );

    let (url, h) = stub(200, r#"{"object":"list","has_more":false,"data":[]}"#, "");
    client(url)
        .inboxes
        .threads
        .list_emails_with_params("inb_1", "thr_1", None)
        .await
        .unwrap();
    assert_line(
        &h.join().unwrap(),
        "GET /inboxes/inb_1/threads/thr_1/emails",
    );
}

#[tokio::test]
async fn thread_reply_and_forward() {
    let (url, h) = stub(200, SENT, "");
    let sent = client(url)
        .inboxes
        .threads
        .reply_with_idempotency_key(
            "inb_1",
            "thr_1",
            "msg_1",
            ReplyInboxThreadEmailOptions::new()
                .with_html("<p>Thanks</p>")
                .with_reply_all(true),
            "reply-1",
        )
        .await
        .unwrap();
    assert_eq!(
        (sent.id.as_str(), sent.thread_id.as_deref()),
        ("em_9", Some("thr_1"))
    );
    let req = h.join().unwrap();
    assert_line(&req, "POST /inboxes/inb_1/threads/thr_1/emails/msg_1/reply");
    assert!(
        req.to_lowercase().contains("idempotency-key: reply-1"),
        "got: {req}"
    );
    assert_eq!(
        body_of(&req),
        json!({"html":"<p>Thanks</p>","reply_all":true})
    );

    let (url, h) = stub(200, SENT, "");
    client(url)
        .inboxes
        .threads
        .forward(
            "inb_1",
            "thr_1",
            "msg_1",
            ForwardInboxThreadEmailOptions::new(["teammate@example.com"]),
        )
        .await
        .unwrap();
    let req = h.join().unwrap();
    assert_line(
        &req,
        "POST /inboxes/inb_1/threads/thr_1/emails/msg_1/forward",
    );
    assert!(
        !req.to_lowercase().contains("idempotency-key"),
        "got: {req}"
    );
    assert_eq!(body_of(&req), json!({"to":["teammate@example.com"]}));
}

#[tokio::test]
async fn inbox_ids_are_path_escaped() {
    let (url, h) = stub(200, THREAD, "");
    client(url)
        .inboxes
        .threads
        .get("a/../b", "t/1")
        .await
        .unwrap();
    assert_line(&h.join().unwrap(), "GET /inboxes/a%2F..%2Fb/threads/t%2F1");
}
