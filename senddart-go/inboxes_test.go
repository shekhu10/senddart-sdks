package senddart

import (
	"context"
	"io"
	"net/http"
	"testing"
)

const inboxJSON = `{"object":"inbox","id":"inb_1","address":"support@yourdomain.com","name":"Support","from_name":null,"view_mode":"list","domain_id":"dom_1","domain":"yourdomain.com","receiving":"ready","forward_address":null,"unread":2,"drafts":1,"last_received_at":"2026-11-20T00:00:00.000Z","created_at":"2026-11-01T00:00:00.000Z"}`

func TestInboxesCreate(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPost, "/inboxes")
		body := decodeBody(t, r)
		if body["email_address"] != "support@yourdomain.com" || body["name"] != "Support" || body["from_name"] != "Support team" || len(body) != 3 {
			t.Errorf("body = %#v", body)
		}
		w.WriteHeader(http.StatusCreated)
		w.Write([]byte(inboxJSON))
	})

	inbox, err := client.Inboxes.Create(&CreateInboxRequest{EmailAddress: "support@yourdomain.com", Name: "Support", FromName: "Support team"})
	if err != nil {
		t.Fatalf("Create: %v", err)
	}
	if inbox.Id != "inb_1" || inbox.Receiving != InboxReceivingReady || inbox.Unread != 2 || inbox.FromName != "" || inbox.Domain != "yourdomain.com" {
		t.Errorf("inbox = %+v", inbox)
	}
}

func TestInboxesListGetUpdateRemove(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.Method + " " + r.URL.Path {
		case "GET /inboxes":
			if r.URL.RawQuery != "after=inb_0&limit=5" {
				t.Errorf("query = %q", r.URL.RawQuery)
			}
			w.Write([]byte(`{"object":"list","has_more":true,"data":[` + inboxJSON + `]}`))
		case "GET /inboxes/inb_1":
			w.Write([]byte(inboxJSON))
		case "PATCH /inboxes/inb_1":
			body := decodeBody(t, r)
			if body["name"] != "Customer support" || body["view_mode"] != "board" || len(body) != 2 {
				t.Errorf("body = %#v", body)
			}
			w.Write([]byte(inboxJSON))
		case "DELETE /inboxes/inb_1":
			w.Write([]byte(`{"object":"inbox","id":"inb_1","deleted":true}`))
		default:
			t.Errorf("unexpected %s %s", r.Method, r.URL.Path)
		}
	})

	list, err := client.Inboxes.List(&ListInboxesRequest{Limit: 5, After: "inb_0"})
	if err != nil || !list.HasMore || len(list.Data) != 1 {
		t.Fatalf("List = %+v, %v", list, err)
	}
	if got, err := client.Inboxes.Get("inb_1"); err != nil || got.Address != "support@yourdomain.com" {
		t.Errorf("Get = %+v, %v", got, err)
	}
	if _, err := client.Inboxes.Update("inb_1", &UpdateInboxRequest{Name: "Customer support", ViewMode: InboxViewBoard}); err != nil {
		t.Errorf("Update: %v", err)
	}
	if res, err := client.Inboxes.Remove("inb_1"); err != nil || !res.Deleted {
		t.Errorf("Remove = %+v, %v", res, err)
	}
}

func TestInboxesListNilSendsNoQuery(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if r.URL.RawQuery != "" {
			t.Errorf("query = %q", r.URL.RawQuery)
		}
		w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
	})
	if _, err := client.Inboxes.List(nil); err != nil {
		t.Fatal(err)
	}
}

func TestInboxLabels(t *testing.T) {
	label := `{"object":"inbox_label","id":"lbl_1","inbox_id":"inb_1","name":"Billing","color":"gray","threads":4}`
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.Method + " " + r.URL.EscapedPath() {
		case "POST /inboxes/inb_1/labels":
			body := decodeBody(t, r)
			if body["name"] != "Billing" || len(body) != 1 {
				t.Errorf("create body = %#v", body)
			}
			w.WriteHeader(http.StatusCreated)
			w.Write([]byte(label))
		case "GET /inboxes/inb_1/labels":
			w.Write([]byte(`{"object":"list","has_more":false,"data":[` + label + `]}`))
		case "PATCH /inboxes/inb_1/labels/lbl_1":
			body := decodeBody(t, r)
			if body["name"] != "Invoices" || body["color"] != "blue" {
				t.Errorf("update body = %#v", body)
			}
			w.Write([]byte(label))
		case "DELETE /inboxes/inb_1/labels/lbl_1":
			w.Write([]byte(`{"object":"inbox_label","id":"lbl_1","inbox_id":"inb_1","deleted":true}`))
		default:
			t.Errorf("unexpected %s %s", r.Method, r.URL.EscapedPath())
		}
	})

	created, err := client.Inboxes.Labels.Create("inb_1", &CreateInboxLabelRequest{Name: "Billing"})
	if err != nil || created.Threads != 4 || created.InboxId != "inb_1" {
		t.Fatalf("Create = %+v, %v", created, err)
	}
	if list, err := client.Inboxes.Labels.List("inb_1"); err != nil || list.Data[0].Name != "Billing" {
		t.Errorf("List = %+v, %v", list, err)
	}
	if _, err := client.Inboxes.Labels.Update("inb_1", "lbl_1", &UpdateInboxLabelRequest{Name: "Invoices", Color: "blue"}); err != nil {
		t.Errorf("Update: %v", err)
	}
	if res, err := client.Inboxes.Labels.Remove("inb_1", "lbl_1"); err != nil || !res.Deleted || res.InboxId != "inb_1" {
		t.Errorf("Remove = %+v, %v", res, err)
	}
}

func TestInboxAgent(t *testing.T) {
	agent := `{"object":"inbox_agent","inbox_id":"inb_1","instructions":"Be kind.","actions":["draft_reply","apply_label"],"tone":{"length":30,"register":20},"available_actions":["draft_reply","apply_label","assign","archive","mark_spam","forward"],"updated_at":null}`
	var bodies []map[string]any
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/inboxes/inb_1/agent" {
			t.Errorf("path = %s", r.URL.Path)
		}
		if r.Method == http.MethodPatch {
			bodies = append(bodies, decodeBody(t, r))
		}
		w.Write([]byte(agent))
	})

	got, err := client.Inboxes.Agent.Get("inb_1")
	if err != nil || got.Tone.Length != 30 || got.Tone.Register != 20 || len(got.AvailableActions) != 6 || got.UpdatedAt != "" {
		t.Fatalf("Get = %+v, %v", got, err)
	}
	_, err = client.Inboxes.Agent.Update("inb_1", &UpdateInboxAgentRequest{
		Instructions: "Answer billing questions politely.",
		Actions:      []string{"draft_reply", "apply_label"},
		Tone:         &InboxAgentTone{Length: 0, Register: 20},
	})
	if err != nil {
		t.Fatalf("Update: %v", err)
	}
	if _, err := client.Inboxes.Agent.Update("inb_1", &UpdateInboxAgentRequest{Actions: []string{}}); err != nil {
		t.Fatalf("Update: %v", err)
	}
	tone, _ := bodies[0]["tone"].(map[string]any)
	if bodies[0]["instructions"] != "Answer billing questions politely." || tone["length"] != float64(0) || tone["register"] != float64(20) {
		t.Errorf("body = %#v", bodies[0])
	}
	if a, ok := bodies[1]["actions"].([]any); !ok || len(a) != 0 || len(bodies[1]) != 1 {
		t.Errorf("clearing body = %#v", bodies[1])
	}
}

const threadJSON = `{"object":"inbox_thread","id":"thr_1","inbox_id":"inb_1","subject":"Invoice","snippet":"Hi","participants":[{"a":"jane@example.com","n":"Jane"}],"folder":"archive","unread":false,"assignee":null,"messages":3,"sent_only":false,"has_attachments":true,"has_draft":false,"labels":[{"id":"lbl_1","name":"Billing","color":"gray"}],"column":null,"last_message_at":"2026-11-20T00:00:00.000Z","trashed_at":null}`

func TestInboxThreadsListAndSearchQuery(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/inboxes/inb_1/threads":
			if got := r.URL.RawQuery; got != "after=thr_0&end_date=2026-11-08&folder=archive&label=lbl_1&limit=10&start_date=2026-11-01&unread=true" {
				t.Errorf("list query = %q", got)
			}
		case "/inboxes/inb_1/threads/search":
			if got := r.URL.RawQuery; got != "from=jane%40example.com&query=invoice" {
				t.Errorf("search query = %q", got)
			}
		default:
			t.Errorf("path = %s", r.URL.Path)
		}
		w.Write([]byte(`{"object":"list","has_more":false,"data":[` + threadJSON + `]}`))
	})

	list, err := client.Inboxes.Threads.List("inb_1", &ListInboxThreadsRequest{
		Limit: 10, After: "thr_0", Folder: InboxFolderArchive, Label: "lbl_1",
		StartDate: "2026-11-01", EndDate: "2026-11-08", Unread: Bool(true),
	})
	if err != nil {
		t.Fatalf("List: %v", err)
	}
	th := list.Data[0]
	if th.Participants[0].Address != "jane@example.com" || th.Participants[0].Name != "Jane" || th.Labels[0].Id != "lbl_1" || th.Messages != 3 || th.Assignee != "" {
		t.Errorf("thread = %+v", th)
	}
	if _, err := client.Inboxes.Threads.Search("inb_1", &SearchInboxThreadsRequest{Query: "invoice", From: "jane@example.com"}); err != nil {
		t.Fatalf("Search: %v", err)
	}
}

func TestInboxThreadsUpdateAndLabels(t *testing.T) {
	var bodies []map[string]any
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		got := r.Method + " " + r.URL.Path
		switch got {
		case "GET /inboxes/inb_1/threads/thr_1", "DELETE /inboxes/inb_1/threads/thr_1/labels/lbl_1":
		case "PATCH /inboxes/inb_1/threads/thr_1", "POST /inboxes/inb_1/threads/thr_1/labels", "PUT /inboxes/inb_1/threads/thr_1/labels":
			bodies = append(bodies, decodeBody(t, r))
		case "DELETE /inboxes/inb_1/threads/thr_1":
			w.Write([]byte(`{"object":"inbox_thread","id":"thr_1","inbox_id":"inb_1","deleted":false,"folder":"trash"}`))
			return
		default:
			t.Errorf("unexpected %s", got)
		}
		w.Write([]byte(threadJSON))
	})

	threads := client.Inboxes.Threads
	if th, err := threads.Get("inb_1", "thr_1"); err != nil || th.Folder != "archive" {
		t.Fatalf("Get = %+v, %v", th, err)
	}
	if _, err := threads.Update("inb_1", "thr_1", &UpdateInboxThreadRequest{Folder: "archive", Read: Bool(true), Assignee: Clear[string]()}); err != nil {
		t.Fatal(err)
	}
	if _, err := threads.AddLabels("inb_1", "thr_1", &AddInboxThreadLabelsRequest{Labels: []string{"lbl_1"}}); err != nil {
		t.Fatal(err)
	}
	if _, err := threads.SetLabels("inb_1", "thr_1", &SetInboxThreadLabelsRequest{}); err != nil {
		t.Fatal(err)
	}
	if _, err := threads.RemoveLabel("inb_1", "thr_1", "lbl_1"); err != nil {
		t.Fatal(err)
	}
	removed, err := threads.Remove("inb_1", "thr_1")
	if err != nil || removed.Deleted || removed.Folder != "trash" {
		t.Errorf("Remove = %+v, %v", removed, err)
	}

	if b := bodies[0]; b["folder"] != "archive" || b["read"] != true || b["assignee"] != nil || len(b) != 3 {
		t.Errorf("update body = %#v", b)
	}
	if l, _ := bodies[1]["labels"].([]any); len(l) != 1 || l[0] != "lbl_1" {
		t.Errorf("add body = %#v", bodies[1])
	}
	if l, ok := bodies[2]["labels"].([]any); !ok || len(l) != 0 {
		t.Errorf("set body = %#v, want labels: []", bodies[2])
	}
}

func TestInboxThreadEmails(t *testing.T) {
	email := `{"object":"inbox_email","id":"msg_1","direction":"in","source_id":"rcv_1","stored":true,"from":"jane@example.com","from_name":"Jane","reply_to":null,"to":["support@yourdomain.com"],"cc":[],"bcc":[],"subject":"Invoice","html":"<p>Hi</p>","text":"Hi","message_id":"<a@b>","flagged":false,"status":null,"error":null,"attachments":[{"id":"0","filename":"a.pdf","content_type":"application/pdf","size":12,"url":"/api/emails/receiving/rcv_1/attachments/0"}],"created_at":"2026-11-20T00:00:00.000Z","inbox_id":"inb_1","thread_id":"thr_1"}`
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/inboxes/inb_1/threads/thr_1/emails":
			w.Write([]byte(`{"object":"list","has_more":false,"data":[` + email + `]}`))
		case "/inboxes/inb_1/threads/thr_1/emails/msg_1":
			w.Write([]byte(email))
		default:
			t.Errorf("path = %s", r.URL.Path)
		}
	})

	list, err := client.Inboxes.Threads.ListEmails("inb_1", "thr_1")
	if err != nil || len(list.Data) != 1 {
		t.Fatalf("ListEmails = %+v, %v", list, err)
	}
	m, err := client.Inboxes.Threads.GetEmail("inb_1", "thr_1", "msg_1")
	if err != nil {
		t.Fatal(err)
	}
	if m.Direction != "in" || m.SourceId != "rcv_1" || !m.Stored || m.Attachments[0].Size != 12 || m.Attachments[0].Url == "" || m.ThreadId != "thr_1" {
		t.Errorf("email = %+v", m)
	}
}

// ListEmailsWithParams sends limit and after only when set, and the answer's
// has_more says whether another page follows.
func TestInboxThreadEmailsPaging(t *testing.T) {
	var queries []string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodGet, "/inboxes/inb_1/threads/thr_1/emails")
		queries = append(queries, r.URL.RawQuery)
		w.Write([]byte(`{"object":"list","has_more":true,"data":[{"object":"inbox_email","id":"msg_2"}]}`))
	})
	ctx := context.Background()
	page, err := client.Inboxes.Threads.ListEmailsWithParams(ctx, "inb_1", "thr_1", &ListInboxThreadEmailsRequest{Limit: 1, After: "msg_1"})
	if err != nil || !page.HasMore || page.Data[0].Id != "msg_2" {
		t.Fatalf("ListEmailsWithParams = %+v, %v", page, err)
	}
	if _, err := client.Inboxes.Threads.ListEmailsWithParams(ctx, "inb_1", "thr_1", &ListInboxThreadEmailsRequest{Limit: 50}); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Inboxes.Threads.ListEmailsWithParams(ctx, "inb_1", "thr_1", nil); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Inboxes.Threads.ListEmails("inb_1", "thr_1"); err != nil {
		t.Fatal(err)
	}
	want := []string{"after=msg_1&limit=1", "limit=50", "", ""}
	for i := range want {
		if queries[i] != want[i] {
			t.Errorf("query %d = %q, want %q", i, queries[i], want[i])
		}
	}
}

func TestInboxThreadReplyAndForward(t *testing.T) {
	var bodies []map[string]any
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/inboxes/inb_1/threads/thr_1/emails/msg_1/reply":
			if got := r.Header.Get("Idempotency-Key"); got != "reply-1" {
				t.Errorf("Idempotency-Key = %q", got)
			}
		case "/inboxes/inb_1/threads/thr_1/emails/msg_1/forward":
		default:
			t.Errorf("path = %s", r.URL.Path)
		}
		if r.Method != http.MethodPost {
			t.Errorf("method = %s", r.Method)
		}
		bodies = append(bodies, decodeBody(t, r))
		w.Write([]byte(`{"object":"email","id":"em_9","inbox_id":"inb_1","thread_id":"thr_1"}`))
	})

	res, err := client.Inboxes.Threads.ReplyWithOptions(context.Background(), "inb_1", "thr_1", "msg_1",
		&ReplyInboxThreadEmailRequest{Html: "<p>Thanks</p>", ReplyAll: true},
		&RequestOptions{IdempotencyKey: "reply-1"})
	if err != nil || res.Id != "em_9" || res.ThreadId != "thr_1" || res.Object != "email" {
		t.Fatalf("Reply = %+v, %v", res, err)
	}
	if _, err := client.Inboxes.Threads.Forward("inb_1", "thr_1", "msg_1", &ForwardInboxThreadEmailRequest{To: []string{"teammate@example.com"}}); err != nil {
		t.Fatal(err)
	}
	if b := bodies[0]; b["html"] != "<p>Thanks</p>" || b["reply_all"] != true || len(b) != 2 {
		t.Errorf("reply body = %#v", b)
	}
	if to, _ := bodies[1]["to"].([]any); len(to) != 1 || len(bodies[1]) != 1 {
		t.Errorf("forward body = %#v", bodies[1])
	}
}

// Inbox sends honour Idempotency-Key, so a 503 on one is retried when a key
// is set — like POST /emails.
func TestInboxDraftSendRetriesWithIdempotencyKey(t *testing.T) {
	calls := 0
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		calls++
		expectCall(t, r, http.MethodPost, "/inboxes/inb_1/drafts/drf_1/send")
		if calls == 1 {
			w.Header().Set("Retry-After", "0")
			w.WriteHeader(http.StatusServiceUnavailable)
			w.Write([]byte(`{"statusCode":503,"name":"application_error","message":"busy"}`))
			return
		}
		w.Write([]byte(`{"object":"email","id":"em_1","inbox_id":"inb_1","thread_id":"thr_2"}`))
	})

	res, err := client.Inboxes.Drafts.SendWithOptions(context.Background(), "inb_1", "drf_1", &RequestOptions{IdempotencyKey: "k1"})
	if err != nil || calls != 2 || res.ThreadId != "thr_2" {
		t.Fatalf("SendWithOptions = %+v, %v after %d calls", res, err, calls)
	}
}

func TestInboxDrafts(t *testing.T) {
	draft := `{"object":"inbox_draft","id":"drf_1","mode":"compose","thread_id":null,"reply_to_id":null,"to":["jane@example.com"],"cc":[],"bcc":[],"subject":"Following up","html":"<p>Hi Jane</p>","text":"","attachments":[{"id":"att_1","filename":"a.txt","content_type":"text/plain","size":3}],"author":"me@yourdomain.com","updated_at":"2026-11-20T00:00:00.000Z","inbox_id":"inb_1"}`
	var bodies []map[string]any
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		got := r.Method + " " + r.URL.Path
		switch got {
		case "POST /inboxes/inb_1/drafts", "PATCH /inboxes/inb_1/drafts/drf_1":
			bodies = append(bodies, decodeBody(t, r))
			w.Write([]byte(draft))
		case "GET /inboxes/inb_1/drafts":
			if r.URL.RawQuery != "limit=2" {
				t.Errorf("query = %q", r.URL.RawQuery)
			}
			w.Write([]byte(`{"object":"list","has_more":false,"data":[` + draft + `]}`))
		case "GET /inboxes/inb_1/drafts/drf_1":
			w.Write([]byte(draft))
		case "DELETE /inboxes/inb_1/drafts/drf_1":
			w.Write([]byte(`{"object":"inbox_draft","id":"drf_1","inbox_id":"inb_1","deleted":true}`))
		case "POST /inboxes/inb_1/drafts/drf_1/send":
			if r.ContentLength > 0 {
				t.Errorf("send must have no body")
			}
			w.Write([]byte(`{"object":"email","id":"em_1","inbox_id":"inb_1","thread_id":"thr_9"}`))
		default:
			t.Errorf("unexpected %s", got)
		}
	})

	drafts := client.Inboxes.Drafts
	d, err := drafts.Create("inb_1", &CreateInboxDraftRequest{
		Mode: InboxDraftCompose, To: []string{"jane@example.com"}, Subject: "Following up", Html: "<p>Hi Jane</p>",
		Attachments: []InboxDraftAttachmentInput{{Filename: "a.txt", Content: "YWJj"}},
	})
	if err != nil || d.Attachments[0].Size != 3 || d.ThreadId != "" || d.Author != "me@yourdomain.com" {
		t.Fatalf("Create = %+v, %v", d, err)
	}
	if _, err := drafts.List("inb_1", &ListInboxDraftsRequest{Limit: 2}); err != nil {
		t.Fatal(err)
	}
	if _, err := drafts.Get("inb_1", "drf_1"); err != nil {
		t.Fatal(err)
	}
	if _, err := drafts.Update("inb_1", "drf_1", &UpdateInboxDraftRequest{Subject: "Following up on your order"}); err != nil {
		t.Fatal(err)
	}
	if res, err := drafts.Remove("inb_1", "drf_1"); err != nil || !res.Deleted {
		t.Fatalf("Remove = %+v, %v", res, err)
	}
	if res, err := drafts.Send("inb_1", "drf_1"); err != nil || res.ThreadId != "thr_9" {
		t.Fatalf("Send = %+v, %v", res, err)
	}

	att, _ := bodies[0]["attachments"].([]any)
	if bodies[0]["mode"] != "compose" || len(att) != 1 || bodies[0]["subject"] != "Following up" {
		t.Errorf("create body = %#v", bodies[0])
	}
	if len(bodies[1]) != 1 || bodies[1]["subject"] != "Following up on your order" {
		t.Errorf("update body = %#v", bodies[1])
	}
}

// Ids are path-escaped so they cannot change the route.
func TestInboxIdsArePathEscaped(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if got := r.URL.EscapedPath(); got != "/inboxes/a%2F..%2Fb/threads/t%2F1" {
			t.Errorf("path = %s", got)
		}
		w.Write([]byte(threadJSON))
	})
	if _, err := client.Inboxes.Threads.Get("a/../b", "t/1"); err != nil {
		t.Fatal(err)
	}
}

// Updating a draft can remove recipients and blank text: a non-nil empty
// slice is sent as [], a Clear flag as "", and everything unset is left out.
func TestInboxDraftUpdateCanClearFields(t *testing.T) {
	var bodies []string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		bodies = append(bodies, string(raw))
		w.Write([]byte(`{"object":"inbox_draft","id":"drf_1"}`))
	})
	updates := []*UpdateInboxDraftRequest{
		{To: []string{}, Cc: []string{}, Bcc: []string{}},
		{ClearSubject: true, ClearHtml: true, ClearText: true},
		{To: []string{"jane@example.com"}, Subject: "Hello", ClearSubject: true},
		{Text: "kept short"},
		{},
	}
	want := []string{
		`{"bcc":[],"cc":[],"to":[]}`,
		`{"html":"","subject":"","text":""}`,
		`{"subject":"Hello","to":["jane@example.com"]}`,
		`{"text":"kept short"}`,
		`{}`,
	}
	for i, u := range updates {
		if _, err := client.Inboxes.Drafts.Update("inb_1", "drf_1", u); err != nil {
			t.Fatal(err)
		}
		if bodies[i] != want[i] {
			t.Errorf("update %d body = %s, want %s", i, bodies[i], want[i])
		}
	}
}

// Updating an inbox can blank its name or reply-as name through the Clear
// flags; an empty string alone still leaves the field as it is.
func TestInboxUpdateCanClearNames(t *testing.T) {
	var bodies []string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		bodies = append(bodies, string(raw))
		w.Write([]byte(`{"object":"inbox","id":"inb_1"}`))
	})
	updates := []*UpdateInboxRequest{
		{ClearFromName: true},
		{ClearName: true, ViewMode: InboxViewBoard},
		{Name: "Support", FromName: "Acme", ClearFromName: true},
		{Name: "Support"},
	}
	want := []string{
		`{"from_name":""}`,
		`{"name":"","view_mode":"board"}`,
		`{"from_name":"Acme","name":"Support"}`,
		`{"name":"Support"}`,
	}
	for i, u := range updates {
		if _, err := client.Inboxes.Update("inb_1", u); err != nil {
			t.Fatal(err)
		}
		if bodies[i] != want[i] {
			t.Errorf("update %d body = %s, want %s", i, bodies[i], want[i])
		}
	}
}

// Import answers how many messages it filed and whether to call again; send
// results carry the suppressed recipients and any skipped files; an inbox
// reports its domain's status.
func TestInboxImportSendExtrasAndDomainStatus(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.Method + " " + r.URL.Path {
		case "POST /inboxes/inb_1/import":
			w.Write([]byte(`{"object":"inbox_import","inbox_id":"inb_1","imported":40,"more":true}`))
		case "POST /inboxes/inb_1/threads/thr_1/emails/msg_1/forward":
			w.Write([]byte(`{"object":"email","id":"em_1","inbox_id":"inb_1","thread_id":"thr_1","suppressed":["gone@example.com"],"skipped_attachments":["big.zip"]}`))
		case "POST /inboxes/inb_1/drafts/drf_1/send":
			w.Write([]byte(`{"object":"email","id":"em_2","inbox_id":"inb_1","thread_id":"thr_2","suppressed":[]}`))
		case "GET /inboxes/inb_1":
			w.Write([]byte(`{"object":"inbox","id":"inb_1","address":"support@yourdomain.com","domain_status":"verified"}`))
		case "GET /inboxes/inb_2":
			w.Write([]byte(`{"object":"inbox","id":"inb_2","address":"help@other.com","domain_status":null}`))
		default:
			t.Errorf("unexpected %s %s", r.Method, r.URL.Path)
		}
	})
	imp, err := client.Inboxes.Import("inb_1")
	if err != nil || imp.Object != "inbox_import" || imp.InboxId != "inb_1" || imp.Imported != 40 || !imp.More {
		t.Fatalf("Import = %+v, %v", imp, err)
	}
	fwd, err := client.Inboxes.Threads.Forward("inb_1", "thr_1", "msg_1", &ForwardInboxThreadEmailRequest{To: []string{"a@example.com"}})
	if err != nil || len(fwd.Suppressed) != 1 || fwd.Suppressed[0] != "gone@example.com" || len(fwd.SkippedAttachments) != 1 || fwd.SkippedAttachments[0] != "big.zip" {
		t.Fatalf("Forward = %+v, %v", fwd, err)
	}
	sent, err := client.Inboxes.Drafts.Send("inb_1", "drf_1")
	if err != nil || sent.Suppressed == nil || len(sent.Suppressed) != 0 || sent.SkippedAttachments != nil {
		t.Fatalf("Drafts.Send = %+v, %v", sent, err)
	}
	if in, err := client.Inboxes.Get("inb_1"); err != nil || in.DomainStatus != "verified" {
		t.Errorf("Get = %+v, %v", in, err)
	}
	if in, err := client.Inboxes.Get("inb_2"); err != nil || in.DomainStatus != "" {
		t.Errorf("Get (null domain_status) = %+v, %v", in, err)
	}
}
