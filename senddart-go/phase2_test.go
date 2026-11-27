package senddart

import (
	"context"
	"errors"
	"net/http"
	"os"
	"testing"
)

const suppressionJSON = `{"object":"suppression","id":"42","email":"jane@example.com","origin":"manual","domain":null,"created_at":"2026-11-20T00:00:00.000Z"}`

func TestSuppressionsCreateGetRemove(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.Method + " " + r.URL.EscapedPath() {
		case "POST /suppressions":
			body := decodeBody(t, r)
			if body["email"] != "jane@example.com" || len(body) != 1 {
				t.Errorf("body = %#v", body)
			}
			w.WriteHeader(http.StatusCreated)
			w.Write([]byte(suppressionJSON))
		case "GET /suppressions/jane@example.com":
			w.Write([]byte(suppressionJSON))
		case "DELETE /suppressions/42":
			w.Write([]byte(`{"object":"suppression","id":"42","email":"jane@example.com","deleted":true}`))
		default:
			t.Errorf("unexpected %s %s", r.Method, r.URL.EscapedPath())
		}
	})

	s, err := client.Suppressions.Create(&CreateSuppressionRequest{Email: "jane@example.com"})
	if err != nil || s.Id != "42" || s.Origin != SuppressionOriginManual || s.Domain != "" {
		t.Fatalf("Create = %+v, %v", s, err)
	}
	if got, err := client.Suppressions.Get("jane@example.com"); err != nil || got.Email != "jane@example.com" {
		t.Errorf("Get = %+v, %v", got, err)
	}
	if res, err := client.Suppressions.Remove("42"); err != nil || !res.Deleted || res.Email != "jane@example.com" {
		t.Errorf("Remove = %+v, %v", res, err)
	}
}

func TestSuppressionsListQuery(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodGet, "/suppressions")
		want := "created_after=2026-01-01T00%3A00%3A00Z&created_before=2026-02-01T00%3A00%3A00Z&limit=10&origin=bounce&search=example.com"
		if r.URL.RawQuery != want {
			t.Errorf("query = %q, want %q", r.URL.RawQuery, want)
		}
		w.Write([]byte(`{"object":"list","has_more":true,"data":[` + suppressionJSON + `]}`))
	})

	list, err := client.Suppressions.List(&ListSuppressionsRequest{
		Limit: 10, Origin: SuppressionOriginBounce, Search: "example.com",
		CreatedAfter: "2026-01-01T00:00:00Z", CreatedBefore: "2026-02-01T00:00:00Z",
	})
	if err != nil || !list.HasMore || list.Data[0].Id != "42" {
		t.Fatalf("List = %+v, %v", list, err)
	}
}

func TestSuppressionsBatch(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		body := decodeBody(t, r)
		switch r.URL.Path {
		case "/suppressions/batch/add":
			if e, _ := body["emails"].([]any); len(e) != 2 {
				t.Errorf("add body = %#v", body)
			}
			w.Write([]byte(`{"object":"list","data":[` + suppressionJSON + `],"skipped":[{"email":"bad","reason":"invalid"}]}`))
		case "/suppressions/batch/remove":
			if _, ok := body["emails"]; ok || len(body) != 1 {
				t.Errorf("remove body = %#v, want ids only", body)
			}
			w.Write([]byte(`{"object":"list","data":[` + suppressionJSON + `]}`))
		default:
			t.Errorf("path = %s", r.URL.Path)
		}
	})

	added, err := client.Suppressions.BatchAdd(&BatchAddSuppressionsRequest{Emails: []string{"jane@example.com", "bad"}})
	if err != nil || len(added.Data) != 1 || added.Skipped[0].Reason != SuppressionSkippedInvalid {
		t.Fatalf("BatchAdd = %+v, %v", added, err)
	}
	removed, err := client.Suppressions.BatchRemove(&BatchRemoveSuppressionsRequest{Ids: []string{"42"}})
	if err != nil || removed.Data[0].Id != "42" {
		t.Fatalf("BatchRemove = %+v, %v", removed, err)
	}
}

func TestUsageGet(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodGet, "/usage")
		w.Write([]byte(`{"object":"usage","transactional":{"plan":{"id":"pro","name":"Pro"},"monthly":{"used":10,"limit":50000,"received":3},"daily":{"used":1,"limit":null,"received":0},"webhook_endpoints":null},"marketing":{"plan":{"id":"free","name":"Free"},"contacts":{"used":5,"limit":1000},"segments":{"used":0,"limit":null},"broadcasts":"unlimited"},"team":{"ai_credits":{"used":1,"limit":10},"automation_runs":{"used":0,"limit":100},"domains":{"used":1,"limit":3},"inboxes":{"used":1,"limit":3},"retention_days":30}}`))
	})

	u, err := client.Usage.Get()
	if err != nil {
		t.Fatal(err)
	}
	tr := u.Transactional
	if u.Object != "usage" || tr.Plan.Id != "pro" || *tr.Monthly.Limit != 50000 || tr.Monthly.Received != 3 || tr.Daily.Limit != nil || tr.WebhookEndpoints != nil {
		t.Errorf("transactional = %+v", tr)
	}
	if u.Marketing.Broadcasts != "unlimited" || u.Marketing.Segments.Limit != nil || *u.Team.Inboxes.Limit != 3 || *u.Team.RetentionDays != 30 {
		t.Errorf("usage = %+v", u)
	}
}

func readFixture(t *testing.T, name string) []byte {
	t.Helper()
	data, err := os.ReadFile("testdata/" + name)
	if err != nil {
		t.Fatal(err)
	}
	return data
}

func TestReputationGet(t *testing.T) {
	body := readFixture(t, "reputation_get.json")
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodGet, "/reputation")
		if r.URL.RawQuery != "" {
			t.Errorf("query = %q, want none", r.URL.RawQuery)
		}
		w.Write(body)
	})

	c, err := client.Reputation.Get()
	if err != nil {
		t.Fatal(err)
	}
	if c.Object != "sending_capacity" || c.SupportEmail != "support@senddart.com" || len(c.Domains) != 1 {
		t.Fatalf("capacity = %+v", c)
	}

	a := c.Account
	if a.Scope != "account" || a.DomainId != "" || a.Status != SendingCapacityStatusHealthy || a.Label != "Warming up" || a.Summary == "" {
		t.Errorf("account = %+v", a)
	}
	if a.Reason == nil || *a.Reason != ReputationReasonWarmingUp || a.Cause != nil || a.Stage != 2 || a.MaxStage != 4 || !a.Sending {
		t.Errorf("account reason/stage = %+v", a)
	}
	if *a.Hourly.Limit != 300 || a.Hourly.Used != 25 || *a.Hourly.Remaining != 275 || *a.Hourly.ResetsAt != "2026-11-18T09:12:40.000Z" {
		t.Errorf("account hourly = %+v", a.Hourly)
	}
	if *a.Daily.Limit != 2000 || a.Daily.Used != 98 || *a.Daily.Remaining != 1902 || *a.Daily.ResetsAt != "2026-11-18T10:02:11.000Z" {
		t.Errorf("account daily = %+v", a.Daily)
	}
	n := a.NextStage
	if n == nil || n.Stage != 3 || n.HourlyLimit != 1000 || n.DailyLimit != 10000 ||
		n.Requires != (NextStageCounts{DaysSinceFirstSend: 7, AcceptedEmails: 2000}) ||
		n.Progress != (NextStageCounts{DaysSinceFirstSend: 4, AcceptedEmails: 1025}) {
		t.Errorf("account next_stage = %+v", n)
	}
	if *a.LiftedBy != ReputationLiftedByNextStage || a.LiftsWhen == nil || *a.FirstSendAt != "2026-11-14T09:00:00.000Z" {
		t.Errorf("account lift = %+v", a)
	}

	d := c.Domains[0]
	if d.Scope != "domain" || d.DomainId != "4ef9a417-02e9-4d39-ad75-9611e0fcc33c" || d.DomainName != "example.com" || d.DomainKey != "example.com" {
		t.Errorf("domain ids = %+v", d)
	}
	if d.Status != SendingCapacityStatusThrottled || d.Label != "Limited" || *d.Reason != ReputationReasonComplaintThrottle || *d.Cause != ReputationCauseComplaints {
		t.Errorf("domain status = %+v", d)
	}
	if *d.Hourly.Limit != 25 || *d.Hourly.Remaining != 0 || *d.Daily.Limit != 100 || *d.Daily.Remaining != 2 {
		t.Errorf("domain windows = %+v / %+v", d.Hourly, d.Daily)
	}
	if d.NextStage != nil || *d.LiftedBy != ReputationLiftedByRecovery || d.LiftsWhen == nil || d.FirstSendAt == nil {
		t.Errorf("domain lift = %+v", d)
	}
}

// A null limit (no limit applies) reads as nil, never 0.
func TestReputationGetNullWindow(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.Write([]byte(`{"object":"sending_capacity","account":{"scope":"account","status":"healthy","label":"No limit","summary":"x","reason":null,"cause":null,"stage":0,"max_stage":4,"sending":true,"hourly":{"limit":null,"used":3,"remaining":null,"resets_at":null},"daily":{"limit":null,"used":3,"remaining":null,"resets_at":null},"next_stage":null,"lifted_by":null,"lifts_when":null,"first_send_at":null,"new_field":1},"domains":[],"support_email":"support@senddart.com"}`))
	})
	c, err := client.Reputation.GetWithContext(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	a := c.Account
	if a.Hourly.Limit != nil || a.Hourly.Remaining != nil || a.Hourly.ResetsAt != nil || a.Hourly.Used != 3 || a.Daily.Limit != nil {
		t.Errorf("windows = %+v / %+v", a.Hourly, a.Daily)
	}
	if a.Reason != nil || a.LiftedBy != nil || a.LiftsWhen != nil || a.FirstSendAt != nil || a.NextStage != nil || len(c.Domains) != 0 {
		t.Errorf("account = %+v", a)
	}
}

// The documented 429 body exposes every 1.3.0 reputation field on the error.
func TestReputationLimitErrorDetail(t *testing.T) {
	body := readFixture(t, "reputation_limit_exceeded.json")
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusTooManyRequests)
		w.Write(body)
	})
	client.MaxRetries = 0

	_, err := client.Emails.Send(&SendEmailRequest{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) || apiErr.Name != "reputation_limit_exceeded" || apiErr.Reputation == nil {
		t.Fatalf("err = %T %v", err, err)
	}
	rep := apiErr.Reputation
	if !rep.Retryable || rep.Scope != ReputationScopeTenant || rep.Status != SendingCapacityStatusThrottled {
		t.Errorf("reputation = %+v", rep)
	}
	if rep.Reason != ReputationReasonComplaintThrottle || rep.Cause == nil || *rep.Cause != ReputationCauseComplaints {
		t.Errorf("reason/cause = %q/%v", rep.Reason, rep.Cause)
	}
	if rep.Stage != 2 || rep.MaxStage != 4 || rep.Requested != 1 || rep.LimitWindow != ReputationLimitWindowHourly {
		t.Errorf("stage/requested/window = %+v", rep)
	}
	if rep.HourlyLimit != 25 || rep.DailyLimit != 100 || rep.HourlyUsed != 25 || rep.DailyUsed != 60 || rep.RetryAt != "2026-11-18T14:05:02.000Z" {
		t.Errorf("counters = %+v", rep)
	}
	if rep.NextStage != nil || rep.LiftedBy != ReputationLiftedByRecovery || rep.LiftsWhen == "" {
		t.Errorf("lift = %+v", rep)
	}
}

// A warming-up refusal carries the next stage on the error too.
func TestReputationErrorNextStage(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusTooManyRequests)
		w.Write([]byte(`{"statusCode":429,"name":"reputation_limit_exceeded","message":"x","reputation":{"retryable":true,"scope":"domain","reason":"warming_up","cause":null,"stage":1,"max_stage":4,"limit_window":"daily","next_stage":{"stage":2,"hourly_limit":300,"daily_limit":2000,"requires":{"days_since_first_send":3,"accepted_emails":500},"progress":{"days_since_first_send":1,"accepted_emails":20}},"lifted_by":"next_stage","lifts_when":"Stage 2 starts automatically."}}`))
	})
	client.MaxRetries = 0

	_, err := client.Emails.Send(&SendEmailRequest{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) || apiErr.Reputation == nil {
		t.Fatalf("err = %T %v", err, err)
	}
	rep := apiErr.Reputation
	if rep.Cause != nil || rep.LimitWindow != ReputationLimitWindowDaily || rep.LiftedBy != ReputationLiftedByNextStage {
		t.Errorf("reputation = %+v", rep)
	}
	if n := rep.NextStage; n == nil || n.Stage != 2 || n.Requires.AcceptedEmails != 500 || n.Progress.DaysSinceFirstSend != 1 {
		t.Errorf("next_stage = %+v", rep.NextStage)
	}
}

func TestDomainTrackingActiveAndHealthNone(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.EscapedPath() {
		case "/domains/d_1":
			w.Write([]byte(`{"object":"domain","id":"d_1","name":"example.com","status":"verified","region":"us-east-1","created_at":"2026-11-01T00:00:00.000Z","records":[],"open_tracking":true,"click_tracking":false,"tracking_subdomain":"email","tracking_verified":true,"tracking_active":true}`))
		case "/domains/d_1/tracking-health":
			w.Write([]byte(`{"custom_host":null,"status":"none","checked_at":"2026-11-27T00:00:00.000Z"}`))
		default:
			t.Errorf("unexpected %s %s", r.Method, r.URL.EscapedPath())
		}
	})

	d, err := client.Domains.Get("d_1")
	if err != nil || !d.TrackingActive || !d.TrackingVerified || d.TrackingSubdomain != "email" {
		t.Fatalf("Get = %+v, %v", d, err)
	}
	h, err := client.Domains.TrackingHealth("d_1")
	if err != nil || h.Status != TrackingHealthNone || h.CustomHost != nil || h.CheckedAt == "" {
		t.Fatalf("TrackingHealth = %+v, %v", h, err)
	}
}

func TestEmailsMetricsAndShare(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.Method + " " + r.URL.Path {
		case "GET /emails/metrics":
			if got := r.URL.RawQuery; got != "dimensions=period%2Cdomain&domain_id=dom_1&end_date=2026-11-07&start_date=2026-11-01" {
				t.Errorf("query = %q", got)
			}
			w.Write([]byte(`{"object":"list","start_date":"2026-11-01","end_date":"2026-11-07","dimensions":["period","domain"],"data":[{"sent":5,"failed":1,"delivered":4,"delivery_delayed":0,"opened":2,"clicked":1,"bounced":0,"complained":0,"period":"2026-11-01","domain_id":null}]}`))
		case "POST /emails/em_1/share":
			w.Write([]byte(`{"object":"email_share","email_id":"em_1","url":"https://www.senddart.com/share/t","expires_at":"2026-11-23T00:00:00.000Z"}`))
		default:
			t.Errorf("unexpected %s %s", r.Method, r.URL.Path)
		}
	})

	m, err := client.Emails.Metrics(&EmailMetricsRequest{StartDate: "2026-11-01", EndDate: "2026-11-07", Dimensions: "period,domain", DomainId: "dom_1"})
	if err != nil {
		t.Fatal(err)
	}
	row := m.Data[0]
	if len(m.Dimensions) != 2 || row.Sent != 5 || row.Delivered != 4 || row.Period != "2026-11-01" || row.DomainId != nil || row.CampaignId != nil {
		t.Errorf("metrics = %+v", m)
	}
	share, err := client.Emails.Share("em_1")
	if err != nil || share.Url == "" || share.EmailId != "em_1" || share.Object != "email_share" {
		t.Fatalf("Share = %+v, %v", share, err)
	}
}

func TestEmailsListFilteredPhase2Params(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if got := r.URL.RawQuery; got != "api_key_id=7&query=invoice&statuses=bounced%2Cfailed" {
			t.Errorf("query = %q", got)
		}
		w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
	})
	if _, err := client.Emails.ListFiltered(&ListEmailsRequest{Statuses: []string{"bounced", "failed"}, ApiKeyId: "7", Query: "invoice"}); err != nil {
		t.Fatal(err)
	}
}

func TestReceivingListFilteredSearchAndDates(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if got := r.URL.RawQuery; got != "created_after=2026-11-01T00%3A00%3A00Z&created_before=2026-11-02T00%3A00%3A00Z&search=invoice" {
			t.Errorf("query = %q", got)
		}
		w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
	})
	if _, err := client.Emails.Receiving.ListFiltered(&ListReceivedEmailsRequest{
		Search: "invoice", CreatedAfter: "2026-11-01T00:00:00Z", CreatedBefore: "2026-11-02T00:00:00Z",
	}); err != nil {
		t.Fatal(err)
	}
}

func TestWebhookEvents(t *testing.T) {
	event := `{"object":"webhook_event","id":"msg_1","webhook_id":"9","type":"email.bounced","status":"failed","attempts":5,"response_status":500,"error":"boom","created_at":"2026-11-20T00:00:00.000Z","last_attempt_at":"2026-11-20T02:00:00.000Z"}`
	attempt := `{"object":"webhook_event_attempt","id":"77","event_id":"msg_1","attempt":6,"status":"succeeded","response_status":200,"error":null,"created_at":"2026-11-21T00:00:00.000Z"}`
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.Method + " " + r.URL.Path {
		case "GET /webhooks/9/events":
			if got := r.URL.RawQuery; got != "after=msg_0&limit=50&status=failed&type=email.bounced" {
				t.Errorf("query = %q", got)
			}
			w.Write([]byte(`{"object":"list","has_more":true,"data":[` + event + `]}`))
		case "GET /webhooks/9/events/msg_1":
			w.Write([]byte(event[:len(event)-1] + `,"payload":{"type":"email.bounced","created_at":"2026-11-20T00:00:00.000Z","data":{"email_id":"em_1"}}}`))
		case "GET /webhooks/9/events/msg_1/attempts":
			w.Write([]byte(`{"object":"list","has_more":false,"data":[` + attempt + `]}`))
		case "POST /webhooks/9/events/msg_1/replay":
			w.Write([]byte(`{"object":"webhook_event_replay","id":"msg_1","delivered":true,"attempt":` + attempt + `,"event":` + event + `}`))
		default:
			t.Errorf("unexpected %s %s", r.Method, r.URL.Path)
		}
	})

	list, err := client.Webhooks.ListEvents("9", &ListWebhookEventsRequest{Limit: 50, After: "msg_0", Status: WebhookEventFailed, Type: EventEmailBounced})
	if err != nil || !list.HasMore || *list.Data[0].ResponseStatus != 500 || list.Data[0].Payload != nil {
		t.Fatalf("ListEvents = %+v, %v", list, err)
	}
	ev, err := client.Webhooks.GetEvent("9", "msg_1")
	if err != nil {
		t.Fatalf("GetEvent: %v", err)
	}
	data, _ := ev.Payload["data"].(map[string]any)
	if ev.Payload["type"] != "email.bounced" || ev.Payload["created_at"] == nil || data["email_id"] != "em_1" || ev.Attempts != 5 {
		t.Fatalf("GetEvent = %+v, %v", ev, err)
	}
	attempts, err := client.Webhooks.ListEventAttempts("9", "msg_1")
	if err != nil || attempts.Data[0].Attempt != 6 || attempts.Data[0].Status != "succeeded" {
		t.Fatalf("ListEventAttempts = %+v, %v", attempts, err)
	}
	replay, err := client.Webhooks.ReplayEvent("9", "msg_1")
	if err != nil || !replay.Delivered || replay.Attempt.Attempt != 6 || replay.Event.Id != "msg_1" || replay.Object != "webhook_event_replay" {
		t.Fatalf("ReplayEvent = %+v, %v", replay, err)
	}
}

func TestWebhookEventNamesIncludeRound6(t *testing.T) {
	have := map[string]bool{}
	for _, e := range WebhookEvents {
		have[e] = true
	}
	for _, e := range []string{
		"contact.topics.updated", "suppression.added", "suppression.removed",
		"topic.created", "topic.updated", "topic.deleted",
		"inbox.created", "inbox.updated", "inbox.deleted",
		"inbox.email.received", "inbox.email.sent",
		"inbox.thread.created", "inbox.thread.assigned", "inbox.thread.unassigned",
		"inbox.thread.folder.updated", "inbox.thread.labels.updated",
		"inbox.draft.created", "inbox.draft.updated", "inbox.draft.deleted", "inbox.draft.sent",
	} {
		if !have[e] {
			t.Errorf("WebhookEvents is missing %q", e)
		}
	}
	if len(WebhookEvents) != 39 {
		t.Errorf("len(WebhookEvents) = %d, want 39", len(WebhookEvents))
	}
}

func TestCampaignRecipientsAndClickedLinks(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/campaigns/cmp_1/recipients":
			if got := r.URL.RawQuery; got != "after=10&limit=5&type=opened" {
				t.Errorf("query = %q", got)
			}
			w.Write([]byte(`{"object":"list","has_more":true,"data":[{"object":"campaign_recipient","id":"11","email":"jane@example.com","contact_id":null,"status":"opened","sent_at":"2026-11-20T00:00:00.000Z","opened_at":"2026-11-20T01:00:00.000Z","clicked_at":null,"open_count":2,"click_count":0}]}`))
		case "/campaigns/cmp_1/clicked-links":
			if r.URL.RawQuery != "" && r.URL.RawQuery != "limit=100" {
				t.Errorf("query = %q", r.URL.RawQuery)
			}
			w.Write([]byte(`{"object":"list","data":[{"object":"campaign_link","url":"https://yourdomain.com/a","clicks":7}]}`))
		default:
			t.Errorf("path = %s", r.URL.Path)
		}
	})

	rec, err := client.Campaigns.Recipients("cmp_1", &ListCampaignRecipientsRequest{Type: CampaignRecipientOpened, Limit: 5, After: "10"})
	if err != nil || !rec.HasMore || rec.Data[0].OpenCount != 2 || rec.Data[0].ContactId != "" {
		t.Fatalf("Recipients = %+v, %v", rec, err)
	}
	links, err := client.Campaigns.ClickedLinks("cmp_1")
	if err != nil || links.Data[0].Clicks != 7 {
		t.Fatalf("ClickedLinks = %+v, %v", links, err)
	}
	if _, err := client.Campaigns.ClickedLinksWithLimit(context.Background(), "cmp_1", 100); err != nil {
		t.Fatal(err)
	}
}

func TestEventsGetByName(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodGet, "/events/signup.completed")
		w.Write([]byte(`{"object":"event","id":"evt_1","name":"signup.completed","schema":{"plan":"string"},"created_at":"x","updated_at":"y"}`))
	})
	ev, err := client.Events.Get("signup.completed")
	if err != nil || ev.Id != "evt_1" || ev.Schema["plan"] != "string" {
		t.Fatalf("Get = %+v, %v", ev, err)
	}
}

func TestAutomationsCancelRunAndRunFilters(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.Method + " " + r.URL.Path {
		case "POST /automations/aut_1/runs/run_1/cancel":
			w.Write([]byte(`{"object":"automation_run","id":"run_1","automation_id":"aut_1","status":"completed","cancelled":false}`))
		case "GET /automations/aut_1/runs":
			if got := r.URL.RawQuery; got != "created_after=2026-11-01T00%3A00%3A00Z&created_before=2026-11-02T00%3A00%3A00Z&status=cancelled%2Cquota_exceeded" {
				t.Errorf("query = %q", got)
			}
			w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
		case "GET /automations":
			w.Write([]byte(`{"object":"list","has_more":false,"data":[{"object":"automation","id":"aut_1","status":"draining"}]}`))
		default:
			t.Errorf("unexpected %s %s", r.Method, r.URL.Path)
		}
	})

	res, err := client.Automations.CancelRun("aut_1", "run_1")
	if err != nil || res.Cancelled || res.Status != "completed" || res.AutomationId != "aut_1" {
		t.Fatalf("CancelRun = %+v, %v", res, err)
	}
	if _, err := client.Automations.RunsFiltered("aut_1", &ListAutomationRunsRequest{
		Status: []string{"cancelled", "quota_exceeded"}, CreatedAfter: "2026-11-01T00:00:00Z", CreatedBefore: "2026-11-02T00:00:00Z",
	}); err != nil {
		t.Fatal(err)
	}
	list, err := client.Automations.List(nil)
	if err != nil || list.Data[0].Status != AutomationStatusDraining {
		t.Fatalf("List = %+v, %v", list, err)
	}
}

func TestTemplatesFolderFilterAndFields(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/templates":
			if got := r.URL.RawQuery; got != "folder_id=root&limit=10" {
				t.Errorf("query = %q", got)
			}
			w.Write([]byte(`{"object":"list","has_more":false,"data":[{"id":"t1","name":"A","folder_id":null},{"id":"t2","name":"B","folder_id":"fld_1"}]}`))
		case "/templates/t2":
			w.Write([]byte(`{"object":"template","id":"t2","folder_id":"fld_1","created_by":"me@yourdomain.com"}`))
		}
	})

	list, err := client.Templates.ListFiltered(&ListTemplatesRequest{Limit: 10, FolderId: TemplateFolderRoot})
	if err != nil || list.Data[0].FolderId != "" || list.Data[1].FolderId != "fld_1" {
		t.Fatalf("ListFiltered = %+v, %v", list, err)
	}
	tmpl, err := client.Templates.Get("t2")
	if err != nil || tmpl.FolderId != "fld_1" || tmpl.CreatedBy != "me@yourdomain.com" {
		t.Fatalf("Get = %+v, %v", tmpl, err)
	}
}

func TestCampaignUpdatedAt(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/campaigns" {
			w.Write([]byte(`{"object":"list","has_more":false,"data":[{"id":"c1","updated_at":"2026-11-21T00:00:00.000Z"}]}`))
			return
		}
		w.Write([]byte(`{"object":"campaign","id":"c1","updated_at":"2026-11-21T00:00:00.000Z"}`))
	})
	c, err := client.Campaigns.Get("c1")
	if err != nil || c.UpdatedAt != "2026-11-21T00:00:00.000Z" {
		t.Fatalf("Get = %+v, %v", c, err)
	}
	list, err := client.Campaigns.List(nil)
	if err != nil || list.Data[0].UpdatedAt != "2026-11-21T00:00:00.000Z" {
		t.Fatalf("List = %+v, %v", list, err)
	}
}

func TestContactImportMapping(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		body := decodeBody(t, r)
		m, _ := body["mapping"].(map[string]any)
		if m["E-mail"] != "email" || m["Notes"] != "ignore" {
			t.Errorf("%s mapping = %#v", r.URL.Path, body["mapping"])
		}
		switch r.URL.Path {
		case "/audiences/aud_1/contacts/import/preview":
			w.Write([]byte(`{"object":"contact_import_preview","header_row":["E-mail","Notes"],"header_is_data":false,"mapping":{"E-mail":"email","Notes":"ignore"}}`))
		case "/audiences/aud_1/contacts/import":
			w.Write([]byte(`{"object":"contact_import","imported":1}`))
		default:
			t.Errorf("path = %s", r.URL.Path)
		}
	})

	mapping := map[string]string{"E-mail": "email", "Notes": "ignore"}
	p, err := client.Contacts.PreviewImport(&PreviewContactImportRequest{AudienceId: "aud_1", StorageKey: "k", Mapping: mapping})
	if err != nil || len(p.HeaderRow) != 2 || p.HeaderIsData || p.Mapping["E-mail"] != "email" {
		t.Fatalf("PreviewImport = %+v, %v", p, err)
	}
	if _, err := client.Contacts.Import(&ImportContactsRequest{AudienceId: "aud_1", StorageKey: "k", Mapping: mapping}); err != nil {
		t.Fatal(err)
	}
}

// A received-email attachment id arrives as a string, or as a number on mail
// stored before ids were strings. Either way Id is the string to download by.
func TestReceivedAttachmentIdAcceptsNumberOrString(t *testing.T) {
	var gotPath string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/emails/receiving/rcv_1":
			w.Write([]byte(`{"object":"email","id":"rcv_1","attachments":[` +
				`{"id":7,"filename":"a.pdf","content_type":"application/pdf","size":12,"downloadable":true},` +
				`{"id":"att_2","filename":"b.png","content_type":"image/png","size":34,"downloadable":true},` +
				`{"filename":null,"content_type":null,"size":0,"downloadable":false}]}`))
		case "/emails/receiving/rcv_1/attachments":
			w.Write([]byte(`{"object":"list","has_more":false,"data":[{"id":0,"filename":"first.txt","size":1,"downloadable":true}]}`))
		default:
			gotPath = r.URL.Path
			w.Write([]byte("bytes"))
		}
	})
	email, err := client.Emails.Receiving.Get("rcv_1")
	if err != nil || len(email.Attachments) != 3 {
		t.Fatalf("Get = %+v, %v", email, err)
	}
	a := email.Attachments
	if a[0].Id != "7" || a[0].Filename != "a.pdf" || a[0].Size != 12 || !a[0].Downloadable {
		t.Errorf("numeric id attachment = %+v", a[0])
	}
	if a[1].Id != "att_2" || a[1].ContentType != "image/png" {
		t.Errorf("string id attachment = %+v", a[1])
	}
	if a[2].Id != "" || a[2].Filename != "" || a[2].Downloadable {
		t.Errorf("id-less attachment = %+v", a[2])
	}
	list, err := client.Emails.Receiving.ListAttachments("rcv_1", nil)
	if err != nil || len(list.Data) != 1 || list.Data[0].Id != "0" {
		t.Fatalf("ListAttachments = %+v, %v", list, err)
	}
	if _, err := client.Emails.Receiving.GetAttachment("rcv_1", a[0].Id); err != nil || gotPath != "/emails/receiving/rcv_1/attachments/7" {
		t.Errorf("download path = %q, %v", gotPath, err)
	}
}
