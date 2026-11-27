package senddart

import (
	"context"
	"errors"
	"net/http"
	"testing"
)

// expectCall asserts the method and escaped path of a request.
func expectCall(t *testing.T, r *http.Request, method, path string) {
	t.Helper()
	if r.Method != method || r.URL.EscapedPath() != path {
		t.Errorf("%s %s, want %s %s", r.Method, r.URL.EscapedPath(), method, path)
	}
	assertAuth(t, r)
}

func TestCampaignsDuplicate(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPost, "/campaigns/cmp_1/duplicate")
		if r.ContentLength > 0 {
			t.Errorf("duplicate must send no body, got %d bytes", r.ContentLength)
		}
		w.WriteHeader(http.StatusCreated)
		w.Write([]byte(`{"object":"campaign","id":"cmp_2","name":"Launch (copy)"}`))
	})

	res, err := client.Campaigns.Duplicate("cmp_1")
	if err != nil {
		t.Fatalf("Duplicate: %v", err)
	}
	if res.Object != "campaign" || res.Id != "cmp_2" || res.Name != "Launch (copy)" {
		t.Errorf("result = %+v", res)
	}
}

func TestCampaignsTestWithIdempotencyKey(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPost, "/campaigns/cmp_1/test")
		if got := r.Header.Get("Idempotency-Key"); got != "test-1" {
			t.Errorf("Idempotency-Key = %q, want test-1", got)
		}
		body := decodeBody(t, r)
		to, ok := body["to"].([]any)
		if !ok || len(to) != 2 || to[0] != "a@yourdomain.com" || to[1] != "b@yourdomain.com" {
			t.Errorf("to = %#v", body["to"])
		}
		w.Write([]byte(`{"object":"email","id":"em_1","to":["a@yourdomain.com","b@yourdomain.com"]}`))
	})

	res, err := client.Campaigns.TestWithOptions(context.Background(), "cmp_1",
		&CampaignTestRequest{To: []string{"a@yourdomain.com", "b@yourdomain.com"}},
		&RequestOptions{IdempotencyKey: "test-1"})
	if err != nil {
		t.Fatalf("TestWithOptions: %v", err)
	}
	if res.Object != "email" || res.Id != "em_1" || len(res.To) != 2 {
		t.Errorf("result = %+v", res)
	}
}

func TestCampaignsTestWithoutKeySendsNoHeader(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if _, present := r.Header["Idempotency-Key"]; present {
			t.Error("Idempotency-Key sent without RequestOptions")
		}
		w.Write([]byte(`{"object":"email","id":"em_1","to":["a@yourdomain.com"]}`))
	})
	if _, err := client.Campaigns.Test("cmp_1", &CampaignTestRequest{To: []string{"a@yourdomain.com"}}); err != nil {
		t.Fatalf("Test: %v", err)
	}
}

func TestCampaignsSaveAsTemplate(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPost, "/campaigns/cmp_1/template")
		w.WriteHeader(http.StatusCreated)
		w.Write([]byte(`{"object":"template","id":"tmpl_1","name":"Launch"}`))
	})

	res, err := client.Campaigns.SaveAsTemplate("cmp_1")
	if err != nil {
		t.Fatalf("SaveAsTemplate: %v", err)
	}
	if res.Object != "template" || res.Id != "tmpl_1" || res.Name != "Launch" {
		t.Errorf("result = %+v", res)
	}
}

func TestCampaignsContinueSending(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPost, "/campaigns/cmp_1/continue")
		w.Write([]byte(`{"id":"cmp_1","status":"queued","remaining":420}`))
	})

	res, err := client.Campaigns.ContinueSending("cmp_1")
	if err != nil {
		t.Fatalf("ContinueSending: %v", err)
	}
	if res.Id != "cmp_1" || res.Status != "queued" || res.Remaining != 420 {
		t.Errorf("result = %+v", res)
	}
}

// A campaign that is not paused answers 409 validation_error; it must not be
// retried (409 is not a retryable status).
func TestCampaignsContinueSendingNotPaused(t *testing.T) {
	calls := 0
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		calls++
		w.WriteHeader(http.StatusConflict)
		w.Write([]byte(`{"statusCode":409,"name":"validation_error","message":"Only a paused campaign can continue."}`))
	})

	_, err := client.Campaigns.ContinueSending("cmp_1")
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) || apiErr.StatusCode != 409 || apiErr.Name != "validation_error" {
		t.Fatalf("err = %v, want 409 validation_error", err)
	}
	if calls != 1 {
		t.Errorf("server calls = %d, want 1", calls)
	}
}

func TestCampaignsBouncedContactsReviewThenRemove(t *testing.T) {
	version := "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.Method {
		case http.MethodGet:
			expectCall(t, r, http.MethodGet, "/campaigns/cmp_1/bounced-contacts")
			w.Write([]byte(`{"count":2,"sample":["x@b.com","y@b.com"],"version":"` + version + `"}`))
		case http.MethodPost:
			expectCall(t, r, http.MethodPost, "/campaigns/cmp_1/bounced-contacts")
			body := decodeBody(t, r)
			if body["version"] != version || len(body) != 1 {
				t.Errorf("body = %#v, want only the version", body)
			}
			w.Write([]byte(`{"removed":2}`))
		}
	})

	review, err := client.Campaigns.BouncedContacts("cmp_1")
	if err != nil {
		t.Fatalf("BouncedContacts: %v", err)
	}
	if review.Count != 2 || len(review.Sample) != 2 || review.Version != version {
		t.Errorf("review = %+v", review)
	}
	removed, err := client.Campaigns.RemoveBouncedContacts("cmp_1", review.Version)
	if err != nil {
		t.Fatalf("RemoveBouncedContacts: %v", err)
	}
	if removed.Removed != 2 {
		t.Errorf("Removed = %d, want 2", removed.Removed)
	}
}

func TestCampaignsBatches(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodGet, "/campaigns/cmp_1/batches")
		w.Write([]byte(`{"remaining_count":50,"current_batch_id":null,"can_send":true,` +
			`"history_complete":true,"in_progress":false,"data":[{"id":"bat_1","requested_count":100,` +
			`"selected_count":90,"created_at":"2026-11-01T00:00:00.000Z","attempted_count":90,` +
			`"sent_count":88,"failed_count":2}]}`))
	})

	res, err := client.Campaigns.Batches("cmp_1")
	if err != nil {
		t.Fatalf("Batches: %v", err)
	}
	if res.RemainingCount != 50 || res.CurrentBatchId != nil || !res.CanSend || !res.HistoryComplete || res.InProgress {
		t.Errorf("result = %+v", res)
	}
	if len(res.Data) != 1 {
		t.Fatalf("Data = %+v, want one batch", res.Data)
	}
	b := res.Data[0]
	if b.Id != "bat_1" || b.RequestedCount != 100 || b.SelectedCount != 90 || b.AttemptedCount != 90 || b.SentCount != 88 || b.FailedCount != 2 {
		t.Errorf("batch = %+v", b)
	}
}

// delay_days and delay_hours are required by the API, so a zero value must
// still be sent rather than omitted.
func TestCampaignsCreateFollowupSendsZeroDelays(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPost, "/campaigns/cmp_1/followups")
		body := decodeBody(t, r)
		if body["condition"] != "opened" || body["html"] != "<p>Hi again</p>" {
			t.Errorf("body = %#v", body)
		}
		if body["delay_days"] != float64(0) || body["delay_hours"] != float64(6) {
			t.Errorf("delays = %#v / %#v, want 0 / 6", body["delay_days"], body["delay_hours"])
		}
		for _, k := range []string{"subject", "auto_followup"} {
			if _, present := body[k]; present {
				t.Errorf("%s must be omitted when unset", k)
			}
		}
		w.WriteHeader(http.StatusCreated)
		w.Write([]byte(`{"object":"campaign_followup","id":"fu_1","recipients":12,"status":201}`))
	})

	res, err := client.Campaigns.CreateFollowup("cmp_1", &CampaignFollowupRequest{
		Condition: "opened", DelayHours: 6, Html: "<p>Hi again</p>",
	})
	if err != nil {
		t.Fatalf("CreateFollowup: %v", err)
	}
	if res.Object != "campaign_followup" || res.Id != "fu_1" || res.Recipients != 12 {
		t.Errorf("result = %+v", res)
	}
}

func TestCampaignsGetFollowup(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodGet, "/campaigns/cmp_1/followups/fu_1")
		w.Write([]byte(`{"object":"campaign_followup","id":"fu_1","condition":"clicked","delay":"1 day",` +
			`"subject":null,"html":"<p>x</p>","status":"active","run_at":null,"sent_count":3,` +
			`"created_at":"2026-11-01T00:00:00.000Z","updated_at":"2026-11-02T00:00:00.000Z",` +
			`"mode":"auto","auto_followup":true,"delay_days":1,"delay_hours":0,"content_version":2,` +
			`"active":true,"pending_count":1,"delivery_counts":{"pending":1,"sending":0,"sent":3,"failed":0,"canceled":1}}`))
	})

	f, err := client.Campaigns.GetFollowup("cmp_1", "fu_1")
	if err != nil {
		t.Fatalf("GetFollowup: %v", err)
	}
	if f.Object != "campaign_followup" || f.Id != "fu_1" || f.Condition != "clicked" || f.Subject != "" || f.RunAt != "" {
		t.Errorf("followup = %+v", f)
	}
	if f.Mode != "auto" || !f.AutoFollowup || f.DelayDays != 1 || f.ContentVersion != 2 || !f.Active || f.UpdatedAt == "" {
		t.Errorf("managed fields = %+v", f)
	}
	if f.DeliveryCounts == nil || f.DeliveryCounts.Sent != 3 || f.DeliveryCounts.Pending != 1 || f.DeliveryCounts.Canceled != 1 {
		t.Errorf("DeliveryCounts = %+v", f.DeliveryCounts)
	}
}

func TestCampaignsUpdateFollowupSendsFullBody(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPatch, "/campaigns/cmp_1/followups/fu_1")
		body := decodeBody(t, r)
		want := map[string]any{
			"condition": "replied", "delay_days": float64(2), "delay_hours": float64(0),
			"html": "<p>v2</p>", "subject": "Still there?", "auto_followup": true,
			"resend_previously_sent": true,
		}
		for k, v := range want {
			if body[k] != v {
				t.Errorf("%s = %#v, want %#v", k, body[k], v)
			}
		}
		if len(body) != len(want) {
			t.Errorf("body = %#v, want exactly %d keys", body, len(want))
		}
		w.Write([]byte(`{"object":"campaign_followup","id":"fu_1","recipients":4}`))
	})

	res, err := client.Campaigns.UpdateFollowup("cmp_1", "fu_1", &UpdateCampaignFollowupRequest{
		CampaignFollowupRequest: CampaignFollowupRequest{
			Condition: "replied", DelayDays: 2, Html: "<p>v2</p>", Subject: "Still there?", AutoFollowup: true,
		},
		ResendPreviouslySent: true,
	})
	if err != nil {
		t.Fatalf("UpdateFollowup: %v", err)
	}
	if res.Recipients != 4 {
		t.Errorf("result = %+v", res)
	}
}

func TestCampaignsRemoveFollowupCancels(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodDelete, "/campaigns/cmp_1/followups/fu%2F1")
		w.Write([]byte(`{"object":"campaign_followup","id":"fu/1","canceled":true}`))
	})

	res, err := client.Campaigns.RemoveFollowup("cmp_1", "fu/1")
	if err != nil {
		t.Fatalf("RemoveFollowup: %v", err)
	}
	if res.Object != "campaign_followup" || res.Id != "fu/1" || !res.Canceled {
		t.Errorf("result = %+v", res)
	}
}

func TestCampaignsRetryFollowup(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPost, "/campaigns/cmp_1/followups/fu%2F1/retry")
		if r.Header.Get("Idempotency-Key") != "" {
			t.Errorf("retry sent an Idempotency-Key")
		}
		w.Write([]byte(`{"object":"campaign_followup","id":"fu/1","status":"scheduled"}`))
	})

	res, err := client.Campaigns.RetryFollowup("cmp_1", "fu/1")
	if err != nil {
		t.Fatalf("RetryFollowup: %v", err)
	}
	if res.Object != "campaign_followup" || res.Id != "fu/1" || res.Status != "scheduled" {
		t.Errorf("result = %+v", res)
	}
}

// Campaign create and follow-up create carry an optional Idempotency-Key, the
// way email send does; without options no header is sent.
func TestCampaignCreateAndFollowupCreateWithIdempotencyKey(t *testing.T) {
	var keys []string
	var present []bool
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		_, ok := r.Header["Idempotency-Key"]
		present = append(present, ok)
		keys = append(keys, r.Header.Get("Idempotency-Key"))
		if r.URL.Path == "/campaigns" {
			w.Write([]byte(`{"id":"cmp_1"}`))
			return
		}
		expectCall(t, r, http.MethodPost, "/campaigns/cmp_1/followups")
		w.Write([]byte(`{"object":"campaign_followup","id":"fu_1"}`))
	})
	ctx := context.Background()
	create := &CreateCampaignRequest{Domain: "yourdomain.com", Name: "Launch", Send: true}
	if res, err := client.Campaigns.CreateWithOptions(ctx, create, &RequestOptions{IdempotencyKey: "launch-1"}); err != nil || res.Id != "cmp_1" {
		t.Fatalf("CreateWithOptions = %+v, %v", res, err)
	}
	followup := &CampaignFollowupRequest{Condition: "opened", Subject: "More", Html: "<p>x</p>"}
	if res, err := client.Campaigns.CreateFollowupWithOptions(ctx, "cmp_1", followup, &RequestOptions{IdempotencyKey: "fu-1"}); err != nil || res.Id != "fu_1" {
		t.Fatalf("CreateFollowupWithOptions = %+v, %v", res, err)
	}
	if _, err := client.Campaigns.Create(create); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Campaigns.CreateFollowup("cmp_1", followup); err != nil {
		t.Fatal(err)
	}
	if keys[0] != "launch-1" || keys[1] != "fu-1" {
		t.Errorf("Idempotency-Key = %q, %q, want launch-1, fu-1", keys[0], keys[1])
	}
	if present[2] || present[3] {
		t.Error("Idempotency-Key sent without RequestOptions")
	}
}

// Campaign send, campaign continue and event send carry an optional
// Idempotency-Key, the way campaign create does; without options no header is
// sent.
func TestCampaignSendContinueAndEventSendWithIdempotencyKey(t *testing.T) {
	type call struct {
		path, key string
		present   bool
	}
	var calls []call
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		_, ok := r.Header["Idempotency-Key"]
		calls = append(calls, call{r.URL.Path, r.Header.Get("Idempotency-Key"), ok})
		if r.Method != http.MethodPost {
			t.Errorf("method = %s", r.Method)
		}
		w.Write([]byte(`{"id":"cmp_1","object":"campaign","status":"queued"}`))
	})
	ctx := context.Background()
	key := func(k string) *RequestOptions { return &RequestOptions{IdempotencyKey: k} }
	batch := &SendCampaignRequest{RecipientLimit: 500}
	if _, err := client.Campaigns.SendWithOptions(ctx, "cmp_1", batch, key("send-1")); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Campaigns.SendDetailedWithOptions(ctx, "cmp_1", nil, key("send-2")); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Campaigns.ContinueSendingWithOptions(ctx, "cmp_1", key("continue-1")); err != nil {
		t.Fatal(err)
	}
	event := &SendEventRequest{Event: "signup.completed", Domain: "yourdomain.com", Email: "a@yourdomain.com"}
	if _, err := client.Events.SendWithOptions(ctx, event, key("event-1")); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Campaigns.Send("cmp_1", nil); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Campaigns.SendDetailed("cmp_1", batch); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Campaigns.ContinueSending("cmp_1"); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Events.Send(event); err != nil {
		t.Fatal(err)
	}
	want := []call{
		{"/campaigns/cmp_1/send", "send-1", true},
		{"/campaigns/cmp_1/send", "send-2", true},
		{"/campaigns/cmp_1/continue", "continue-1", true},
		{"/events/send", "event-1", true},
		{"/campaigns/cmp_1/send", "", false},
		{"/campaigns/cmp_1/send", "", false},
		{"/campaigns/cmp_1/continue", "", false},
		{"/events/send", "", false},
	}
	if len(calls) != len(want) {
		t.Fatalf("calls = %+v", calls)
	}
	for i := range want {
		if calls[i] != want[i] {
			t.Errorf("call %d = %+v, want %+v", i, calls[i], want[i])
		}
	}
}

// With a key, a 503 on campaign send, continue or event send is retried like
// a keyed email send; without one it is not, and POST /events (an event
// definition) is never retried on a 503 even with a key.
func TestKeyedCampaignAndEventSendsRetryA503(t *testing.T) {
	attempts := func(run func(*Client) error) int {
		calls := 0
		client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
			calls++
			if calls == 1 {
				w.Header().Set("Retry-After", "0")
				w.WriteHeader(http.StatusServiceUnavailable)
				w.Write([]byte(`proxy unavailable`))
				return
			}
			w.Write([]byte(`{"id":"cmp_1","object":"event"}`))
		})
		_ = run(client)
		return calls
	}
	ctx := context.Background()
	key := &RequestOptions{IdempotencyKey: "k1"}
	event := &SendEventRequest{Event: "signup.completed", Domain: "yourdomain.com", Email: "a@yourdomain.com"}
	cases := []struct {
		name string
		want int
		run  func(*Client) error
	}{
		{"keyed send", 2, func(c *Client) error { _, err := c.Campaigns.SendWithOptions(ctx, "cmp_1", nil, key); return err }},
		{"keyed continue", 2, func(c *Client) error { _, err := c.Campaigns.ContinueSendingWithOptions(ctx, "cmp_1", key); return err }},
		{"keyed event send", 2, func(c *Client) error { _, err := c.Events.SendWithOptions(ctx, event, key); return err }},
		{"unkeyed send", 1, func(c *Client) error { _, err := c.Campaigns.Send("cmp_1", nil); return err }},
		{"unkeyed continue", 1, func(c *Client) error { _, err := c.Campaigns.ContinueSending("cmp_1"); return err }},
		{"unkeyed event send", 1, func(c *Client) error { _, err := c.Events.Send(event); return err }},
		{"keyed event definition", 1, func(c *Client) error {
			_, err := request[IdResponse](ctx, c, http.MethodPost, "/events", map[string]string{"name": "x"}, key)
			return err
		}},
	}
	for _, c := range cases {
		if got := attempts(c.run); got != c.want {
			t.Errorf("%s: attempts = %d, want %d", c.name, got, c.want)
		}
	}
}
