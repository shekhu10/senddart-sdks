package senddart

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync/atomic"
	"testing"
	"time"
)

const testAPIKey = "mb_test_key"

// newTestClient spins up an httptest server and points a client at it.
func newTestClient(t *testing.T, handler http.HandlerFunc) *Client {
	t.Helper()
	srv := httptest.NewServer(handler)
	t.Cleanup(srv.Close)
	c := NewClient(testAPIKey)
	c.BaseURL = srv.URL
	return c
}

// decodeBody unmarshals the request body into a map for assertions.
func decodeBody(t *testing.T, r *http.Request) map[string]any {
	t.Helper()
	var body map[string]any
	if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
		t.Fatalf("decode request body: %v", err)
	}
	return body
}

func assertAuth(t *testing.T, r *http.Request) {
	t.Helper()
	if got := r.Header.Get("Authorization"); got != "Bearer "+testAPIKey {
		t.Errorf("Authorization = %q, want %q", got, "Bearer "+testAPIKey)
	}
}

// The API rejects any request to a resource route without a non-empty
// User-Agent with a 403 validation_error, before authentication — so the SDK
// must always send one.
func TestUserAgentAlwaysSent(t *testing.T) {
	var gotUA []string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		gotUA = append(gotUA, r.Header.Get("User-Agent"))
		w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
	})

	if _, err := client.Emails.List(nil); err != nil {
		t.Fatalf("List: %v", err)
	}
	// Bodyless and raw/binary paths go through the same chokepoint.
	if _, err := client.Emails.Receiving.GetRaw("rcv_1"); err != nil {
		t.Fatalf("GetRaw: %v", err)
	}

	want := "senddart-go/" + Version
	for i, ua := range gotUA {
		if ua != want {
			t.Errorf("request %d User-Agent = %q, want %q", i, ua, want)
		}
	}
	if len(gotUA) != 2 {
		t.Fatalf("saw %d requests, want 2", len(gotUA))
	}
}

// UserAgent is an exported, mutable field. net/http omits the header entirely
// when its value is "", which would make every request a 403 validation_error
// — so a blank override falls back to the default rather than disabling a
// header the API requires.
func TestBlankUserAgentFallsBackToDefault(t *testing.T) {
	var gotUA string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		gotUA = r.Header.Get("User-Agent")
		w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
	})

	for _, override := range []string{"", "   "} {
		client.UserAgent = override
		if _, err := client.Emails.List(nil); err != nil {
			t.Fatalf("List: %v", err)
		}
		if want := "senddart-go/" + Version; gotUA != want {
			t.Errorf("UserAgent = %q sent %q, want %q", override, gotUA, want)
		}
	}

	// A real override is still honoured verbatim.
	client.UserAgent = "acme-app/2.1 (+https://acme.example)"
	if _, err := client.Emails.List(nil); err != nil {
		t.Fatalf("List: %v", err)
	}
	if gotUA != "acme-app/2.1 (+https://acme.example)" {
		t.Errorf("custom User-Agent = %q, want it sent verbatim", gotUA)
	}
}

func TestErrorParsing(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(http.StatusUnprocessableEntity)
		w.Write([]byte(`{"statusCode":422,"name":"validation_error","message":"domain is required"}`))
	})

	_, err := client.Segments.Create(&CreateSegmentRequest{Name: "VIP"})
	if err == nil {
		t.Fatal("expected an error, got nil")
	}
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.StatusCode != 422 {
		t.Errorf("StatusCode = %d, want 422", apiErr.StatusCode)
	}
	if apiErr.Name != "validation_error" {
		t.Errorf("Name = %q, want validation_error", apiErr.Name)
	}
	if apiErr.Message != "domain is required" {
		t.Errorf("Message = %q, want %q", apiErr.Message, "domain is required")
	}
}

func TestErrorParsingNonJSONBody(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusBadGateway)
		w.Write([]byte("Bad Gateway"))
	})

	_, err := client.Emails.Get("em_1")
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.StatusCode != 502 {
		t.Errorf("StatusCode = %d, want 502", apiErr.StatusCode)
	}
	if apiErr.Name != "application_error" {
		t.Errorf("Name = %q, want application_error", apiErr.Name)
	}
}

// A plan/quota rejection is a superset of the envelope: the `limit` object
// says WHICH allowance ran out. Without it a caller cannot tell a daily cap
// from a monthly one.
func TestErrorCarriesPlanLimitDetail(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(http.StatusTooManyRequests)
		w.Write([]byte(`{"statusCode":429,"name":"daily_quota_exceeded",` +
			`"message":"Daily send limit reached.","limit":{"kind":"emails_daily",` +
			`"used":100,"limit":100,"requested":3,"remaining":0,"period":"24h",` +
			`"plan":{"id":"free","name":"Free"},"next_plan":{"id":"pro","name":"Pro",` +
			`"amount":1400,"currency":"USD","monthly_emails":50000,"daily_emails":2000,` +
			`"domains":10,"contacts":10000,"ai_credits":100,"automation_runs":10000},` +
			`"credits":{"balance":0,"needed":1,"purchasable":true,"unit":1000,` +
			`"amount_per_unit_cents":100}}}`))
	})
	// No retry budget: the 429 here is the assertion subject, not a
	// transient the client should sit through.
	client.MaxRetries = 0

	_, err := client.Emails.Send(&SendEmailRequest{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.Limit == nil {
		t.Fatal("Limit = nil, want the additive limit object")
	}
	if apiErr.Limit.Kind != LimitKindEmailsDaily {
		t.Errorf("Limit.Kind = %q, want %q", apiErr.Limit.Kind, LimitKindEmailsDaily)
	}
	if apiErr.Limit.Used != 100 || apiErr.Limit.Limit != 100 || apiErr.Limit.Requested != 3 {
		t.Errorf("Limit = %+v, want used/limit 100 and requested 3", apiErr.Limit)
	}
	if apiErr.Limit.Period != "24h" {
		t.Errorf("Limit.Period = %q, want 24h", apiErr.Limit.Period)
	}
	if apiErr.Limit.Plan.Id != "free" {
		t.Errorf("Limit.Plan.Id = %q, want free", apiErr.Limit.Plan.Id)
	}
	if apiErr.Limit.NextPlan == nil || apiErr.Limit.NextPlan.Id != "pro" || apiErr.Limit.NextPlan.Amount != 1400 {
		t.Errorf("Limit.NextPlan = %+v, want pro/1400", apiErr.Limit.NextPlan)
	}
	if apiErr.Limit.Credits == nil || !apiErr.Limit.Credits.Purchasable || apiErr.Limit.Credits.Unit != 1000 {
		t.Errorf("Limit.Credits = %+v, want purchasable packs of 1000", apiErr.Limit.Credits)
	}
	// The other extras stay absent.
	if apiErr.Reputation != nil || apiErr.SentCount != 0 {
		t.Errorf("unrelated extras set: reputation=%+v sentCount=%d", apiErr.Reputation, apiErr.SentCount)
	}
}

// next_plan is JSON null when only Enterprise fits; that must decode as a nil
// pointer, not a zero-valued plan a caller would read as "$0 upgrade".
func TestErrorPlanLimitNullNextPlan(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusPaymentRequired)
		w.Write([]byte(`{"statusCode":402,"name":"plan_limit_reached","message":"Domain limit reached.",` +
			`"limit":{"kind":"domains","used":1,"limit":1,"requested":2,"remaining":0,` +
			`"plan":{"id":"free","name":"Free"},"next_plan":null}}`))
	})

	_, err := client.Domains.Create(&CreateDomainRequest{Name: "example.com"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.StatusCode != 402 {
		t.Errorf("StatusCode = %d, want 402", apiErr.StatusCode)
	}
	if apiErr.Limit == nil || apiErr.Limit.Kind != LimitKindDomains {
		t.Fatalf("Limit = %+v, want kind domains", apiErr.Limit)
	}
	if apiErr.Limit.NextPlan != nil {
		t.Errorf("Limit.NextPlan = %+v, want nil for a null next_plan", apiErr.Limit.NextPlan)
	}
	// Not an email-quota kind, so no credits block and no window.
	if apiErr.Limit.Credits != nil || apiErr.Limit.Period != "" {
		t.Errorf("Limit = %+v, want no credits and no period", apiErr.Limit)
	}
}

// Reputation gates carry a `reputation` object saying what was paused and
// whether waiting helps.
func TestErrorCarriesReputationDetail(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusTooManyRequests)
		w.Write([]byte(`{"statusCode":429,"name":"reputation_limit_exceeded","message":"Warm-up capacity reached.",` +
			`"reputation":{"retryable":true,"scope":"domain","status":"warming","scope_key":"example.com",` +
			`"hourly_limit":50,"daily_limit":500,"hourly_used":50,"daily_used":120,` +
			`"retry_at":"2026-08-08T10:00:00.000Z","support_email":"support@senddart.com"}}`))
	})
	// No retry budget: the 429 here is the assertion subject, not a
	// transient the client should sit through.
	client.MaxRetries = 0

	_, err := client.Emails.Send(&SendEmailRequest{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.Reputation == nil {
		t.Fatal("Reputation = nil, want the additive reputation object")
	}
	if !apiErr.Reputation.Retryable {
		t.Error("Reputation.Retryable = false, want true")
	}
	if apiErr.Reputation.Scope != ReputationScopeDomain || apiErr.Reputation.ScopeKey != "example.com" {
		t.Errorf("Reputation scope = %q/%q, want domain/example.com", apiErr.Reputation.Scope, apiErr.Reputation.ScopeKey)
	}
	if apiErr.Reputation.HourlyLimit != 50 || apiErr.Reputation.DailyUsed != 120 {
		t.Errorf("Reputation = %+v, want hourly_limit 50 and daily_used 120", apiErr.Reputation)
	}
	if apiErr.Reputation.RetryAt == "" {
		t.Error("Reputation.RetryAt is empty, want the resume timestamp")
	}
	if apiErr.Limit != nil {
		t.Errorf("Limit = %+v, want nil on a reputation error", apiErr.Limit)
	}
}

// A batch that fails part way through (with an Idempotency-Key) reports the
// emails that DID go out, so a retry does not send them twice.
func TestErrorCarriesPartialBatchSent(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if got := r.Header.Get("Idempotency-Key"); got != "batch-1" {
			t.Errorf("Idempotency-Key = %q, want batch-1", got)
		}
		w.WriteHeader(http.StatusTooManyRequests)
		w.Write([]byte(`{"statusCode":429,"name":"daily_quota_exceeded","message":"Daily send limit reached.",` +
			`"limit":{"kind":"emails_daily","used":100,"limit":100,"plan":{"id":"free","name":"Free"}},` +
			`"sent":[{"id":"em_1"},{"id":"em_2"}],"sent_count":2}`))
	})
	// No retry budget: the 429 here is the assertion subject, not a
	// transient the client should sit through.
	client.MaxRetries = 0

	_, err := client.Batch.SendEmailsWithOptions(
		context.Background(),
		[]*BatchEmailRequest{{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"}},
		&RequestOptions{IdempotencyKey: "batch-1"},
	)
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.SentCount != 2 {
		t.Errorf("SentCount = %d, want 2", apiErr.SentCount)
	}
	if len(apiErr.Sent) != 2 || apiErr.Sent[0].Id != "em_1" || apiErr.Sent[1].Id != "em_2" {
		t.Errorf("Sent = %+v, want em_1 and em_2", apiErr.Sent)
	}
	if apiErr.Limit == nil || apiErr.Limit.Kind != LimitKindEmailsDaily {
		t.Errorf("Limit = %+v, want the quota that stopped the batch", apiErr.Limit)
	}
}

// sent_count is derived from `sent` when the server omits it, so callers can
// always trust SentCount.
func TestErrorPartialBatchSentCountFallsBackToLen(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusUnprocessableEntity)
		w.Write([]byte(`{"statusCode":422,"name":"validation_error","message":"bad item",` +
			`"sent":[{"id":"em_1"}]}`))
	})

	_, err := client.Batch.SendEmails([]*BatchEmailRequest{{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"}})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.SentCount != 1 {
		t.Errorf("SentCount = %d, want 1 derived from Sent", apiErr.SentCount)
	}
}

// An ordinary error carries none of the extras, and the raw body stays
// reachable for fields this version does not model.
func TestErrorExtrasAbsentOnOrdinaryError(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusNotFound)
		w.Write([]byte(`{"statusCode":404,"name":"not_found","message":"Email not found.","future_field":"kept"}`))
	})

	_, err := client.Emails.Get("em_1")
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.Limit != nil || apiErr.Reputation != nil || apiErr.Sent != nil || apiErr.SentCount != 0 {
		t.Errorf("extras set on an ordinary error: %+v", apiErr)
	}
	if got, _ := apiErr.Body["future_field"].(string); got != "kept" {
		t.Errorf("Body[future_field] = %v, want the unmodeled field preserved", apiErr.Body["future_field"])
	}
}

// An additive field in a shape this SDK version does not expect must cost the
// caller that field only — never the envelope, and never the other extras.
func TestErrorUnexpectedExtraShapeKeepsTheEnvelope(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusUnprocessableEntity)
		w.Write([]byte(`{"statusCode":422,"name":"validation_error","message":"bad item",` +
			`"limit":"not-an-object","sent":[{"id":"em_1"}]}`))
	})

	_, err := client.Emails.Get("em_1")
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.StatusCode != 422 || apiErr.Name != "validation_error" || apiErr.Message != "bad item" {
		t.Errorf("envelope lost to a malformed extra: %+v", apiErr)
	}
	if apiErr.Limit != nil {
		t.Errorf("Limit = %+v, want nil for an unparseable limit", apiErr.Limit)
	}
	if apiErr.SentCount != 1 {
		t.Errorf("SentCount = %d, want 1 — a bad `limit` must not drop `sent`", apiErr.SentCount)
	}
}

func TestRetryOn429(t *testing.T) {
	var calls atomic.Int32
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if calls.Add(1) == 1 {
			// Retry-After: 0 makes the retry immediate (keeps the test fast)
			// and exercises the Retry-After delta-seconds path.
			w.Header().Set("Retry-After", "0")
			w.WriteHeader(http.StatusTooManyRequests)
			w.Write([]byte(`{"statusCode":429,"name":"rate_limit_exceeded","message":"slow down"}`))
			return
		}
		w.Write([]byte(`{"object":"email","id":"em_1"}`))
	})

	email, err := client.Emails.Get("em_1")
	if err != nil {
		t.Fatalf("Get after retry: %v", err)
	}
	if got := calls.Load(); got != 2 {
		t.Errorf("server calls = %d, want 2 (one 429 then a successful retry)", got)
	}
	if email == nil || email.Id != "em_1" {
		t.Errorf("email = %+v, want id em_1 from the retried response", email)
	}
}

func TestNoRetryOn500(t *testing.T) {
	var calls atomic.Int32
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		calls.Add(1)
		w.WriteHeader(http.StatusInternalServerError)
		w.Write([]byte(`{"statusCode":500,"name":"server_error","message":"boom"}`))
	})

	if _, err := client.Emails.Get("em_1"); err == nil {
		t.Fatal("expected an error on 500")
	}
	if got := calls.Load(); got != 1 {
		t.Errorf("server calls = %d, want 1 (500 is not retryable)", got)
	}
}

func TestPathEscaping(t *testing.T) {
	var gotPath string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		gotPath = r.URL.EscapedPath()
		w.Write([]byte(`{"object":"email","id":"x"}`))
	})

	if _, err := client.Emails.Get("../api-keys"); err != nil {
		t.Fatalf("Get: %v", err)
	}
	if gotPath != "/emails/..%2Fapi-keys" {
		t.Errorf("path = %q, want escaped id (no traversal)", gotPath)
	}
}

// A 429 is retried only for a throttle that waiting clears. The quota 429s
// are permanent until the plan or the period changes, so sitting through
// Retry-After and asking again only delays the answer.
func TestRetryOn429OnlyForTransientThrottles(t *testing.T) {
	cases := []struct {
		name, body string
		calls      int32
	}{
		{"rate limit", `{"name":"rate_limit_exceeded"}`, 2},
		{"reputation warm-up, retryable", `{"name":"reputation_limit_exceeded","reputation":{"retryable":true,"scope":"domain"}}`, 2},
		{"reputation, not retryable", `{"name":"reputation_limit_exceeded","reputation":{"retryable":false,"scope":"tenant"}}`, 1},
		{"reputation, no detail", `{"name":"reputation_limit_exceeded"}`, 1},
		{"daily quota", `{"name":"daily_quota_exceeded"}`, 1},
		{"monthly quota", `{"name":"monthly_quota_exceeded"}`, 1},
		{"contact limit", `{"name":"contact_limit_reached"}`, 1},
		{"automation quota", `{"name":"automation_quota_exceeded"}`, 1},
		{"ai credits", `{"name":"ai_credits_exceeded"}`, 1},
		{"active key cap", `{"name":"max_active_keys"}`, 1},
		{"unnamed", `{}`, 1},
		{"not JSON", `too many requests`, 1},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			var calls atomic.Int32
			client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
				if calls.Add(1) == 1 {
					w.Header().Set("Retry-After", "0")
					w.WriteHeader(http.StatusTooManyRequests)
					w.Write([]byte(c.body))
					return
				}
				w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
			})
			_, err := client.Domains.List(nil)
			if got := calls.Load(); got != c.calls {
				t.Fatalf("server calls = %d, want %d", got, c.calls)
			}
			var apiErr *SendDartError
			if c.calls == 1 && (!errors.As(err, &apiErr) || apiErr.StatusCode != 429) {
				t.Fatalf("want the original 429, got %v", err)
			}
			if c.calls == 2 && err != nil {
				t.Fatalf("retry failed: %v", err)
			}
		})
	}
}

// A Retry-After longer than the 30s cap is neither waited out nor shortened
// to 30s: the error comes back at once and carries the real wait.
func TestRetryAfterBeyondCapSurfacesTheError(t *testing.T) {
	for _, status := range []int{http.StatusTooManyRequests, http.StatusServiceUnavailable} {
		var calls atomic.Int32
		client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
			calls.Add(1)
			w.Header().Set("Retry-After", "3600")
			w.WriteHeader(status)
			w.Write([]byte(`{"name":"rate_limit_exceeded","message":"slow down"}`))
		})
		started := time.Now()
		_, err := client.Domains.List(nil)
		var apiErr *SendDartError
		if !errors.As(err, &apiErr) || apiErr.StatusCode != status {
			t.Fatalf("status %d: want the original error, got %v", status, err)
		}
		if got := calls.Load(); got != 1 {
			t.Errorf("status %d: server calls = %d, want 1", status, got)
		}
		if time.Since(started) > 5*time.Second {
			t.Errorf("status %d: waited %s instead of returning at once", status, time.Since(started))
		}
		if ra := apiErr.RateLimit().RetryAfter; ra == nil || *ra != time.Hour {
			t.Errorf("status %d: RetryAfter = %v, want 1h (uncapped)", status, ra)
		}
	}
}

func TestBackoffDelayHonoursRetryAfterUpToTheCap(t *testing.T) {
	if d, ok := backoffDelay("30", 0); !ok || d != 30*time.Second {
		t.Errorf("Retry-After 30 = %s/%v, want 30s and a retry", d, ok)
	}
	if _, ok := backoffDelay("31", 0); ok {
		t.Error("Retry-After 31 must not be retried")
	}
	if _, ok := backoffDelay(time.Now().Add(10*time.Minute).UTC().Format(http.TimeFormat), 0); ok {
		t.Error("an HTTP-date 10 minutes away must not be retried")
	}
	if d, ok := backoffDelay(time.Now().Add(-time.Minute).UTC().Format(http.TimeFormat), 0); !ok || d != 0 {
		t.Errorf("a past HTTP-date = %s/%v, want an immediate retry", d, ok)
	}
	if d, ok := backoffDelay("", 1); !ok || d != time.Second {
		t.Errorf("no Retry-After, second retry = %s/%v, want 1s", d, ok)
	}
}

// The long-running routes are given at least their floor, whatever Timeout
// says; every other request, and every non-POST, keeps the configured value.
func TestTimeoutFloorPerRoute(t *testing.T) {
	cases := []struct {
		method, path string
		want         time.Duration
	}{
		{"POST", "/api/emails/batch", 120 * time.Second},
		{"POST", "/api/contacts/batch", 120 * time.Second},
		{"POST", "/api/audiences/aud_1/contacts/batch", 120 * time.Second},
		{"POST", "/api/audiences/aud_1/contacts/import", 300 * time.Second},
		{"POST", "/api/audiences/aud_1/contacts/import/preview", 300 * time.Second},
		{"POST", "/api/audiences/aud_1/contacts/import-sheet", 120 * time.Second},
		{"POST", "/api/automations/aut_1/ai", 120 * time.Second},
		{"POST", "/api/segments/seg_1/move", 300 * time.Second},
		{"POST", "/api/emails", 0},
		{"POST", "/api/audiences/aud_1/contacts/import/upload", 0},
		{"POST", "/api/suppressions/batch/add", 0},
		{"GET", "/api/emails/batch", 0},
		{"GET", "/api/segments/seg_1/move", 0},
	}
	for _, c := range cases {
		if got := timeoutFloor(c.method, c.path); got != c.want {
			t.Errorf("timeoutFloor(%s %s) = %s, want %s", c.method, c.path, got, c.want)
		}
	}
}

// deadlineRecorder is a fake transport: it records the deadline each request
// carried and answers 200 without touching the network.
type deadlineRecorder struct {
	left []time.Duration
	body string
}

func (d *deadlineRecorder) RoundTrip(r *http.Request) (*http.Response, error) {
	left := time.Duration(0)
	if deadline, ok := r.Context().Deadline(); ok {
		left = time.Until(deadline)
	}
	d.left = append(d.left, left)
	return &http.Response{StatusCode: 200, Header: http.Header{}, Body: io.NopCloser(strings.NewReader(d.body)), Request: r}, nil
}

func TestLongRoutesUseTheFloorNotTheConfiguredTimeout(t *testing.T) {
	near := func(got, want time.Duration) bool { return got > want-5*time.Second && got <= want }

	rec := &deadlineRecorder{body: `{"data":[]}`}
	client := NewClient(testAPIKey)
	client.HTTPClient.Transport = rec
	client.Timeout = 5 * time.Second

	if _, err := client.Batch.SendEmails([]*BatchEmailRequest{{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"}}); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Segments.Move("seg_1", &MoveSegmentContactsRequest{DestinationId: "seg_2", All: true}); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Domains.List(nil); err != nil {
		t.Fatal(err)
	}
	if !near(rec.left[0], 120*time.Second) {
		t.Errorf("batch send deadline = %s, want the 120s floor", rec.left[0])
	}
	if !near(rec.left[1], 300*time.Second) {
		t.Errorf("segment move deadline = %s, want the 300s floor", rec.left[1])
	}
	if !near(rec.left[2], 5*time.Second) {
		t.Errorf("ordinary request deadline = %s, want the configured 5s", rec.left[2])
	}

	// A configured timeout above the floor is kept.
	rec.left = nil
	client.Timeout = 10 * time.Minute
	if _, err := client.Batch.SendEmails([]*BatchEmailRequest{{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"}}); err != nil {
		t.Fatal(err)
	}
	if !near(rec.left[0], 10*time.Minute) {
		t.Errorf("batch send deadline = %s, want the configured 10m", rec.left[0])
	}

	// Timeout 0 means no deadline, on the long routes too.
	rec.left = nil
	client.Timeout = 0
	if _, err := client.Batch.SendEmails([]*BatchEmailRequest{{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"}}); err != nil {
		t.Fatal(err)
	}
	if rec.left[0] != 0 {
		t.Errorf("Timeout 0 still set a deadline of %s", rec.left[0])
	}
}

// Client.Timeout is the one setting to change: raising it past the default
// must not be undercut by the default http.Client.
func TestTimeoutAloneRaisesTheLimit(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		time.Sleep(150 * time.Millisecond)
		w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
	})
	if client.HTTPClient.Timeout != 0 {
		t.Fatalf("default HTTPClient.Timeout = %s, want unset", client.HTTPClient.Timeout)
	}
	client.Timeout = 50 * time.Millisecond
	if _, err := client.Domains.List(nil); !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("a 50ms Timeout against a 150ms answer: got %v, want a deadline error", err)
	}
	client.Timeout = 5 * time.Second
	if _, err := client.Domains.List(nil); err != nil {
		t.Fatalf("a raised Timeout still failed: %v", err)
	}
}

// A caller's own http.Client keeps the no-redirect policy, and its Timeout is
// lifted to the floor on a long route — without the client being modified.
func TestCustomHTTPClientKeepsRedirectPolicyAndFloor(t *testing.T) {
	var redirected atomic.Int32
	target := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		redirected.Add(1)
		w.Write([]byte(`{"id":"redirected"}`))
	}))
	defer target.Close()
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Location", target.URL)
		w.WriteHeader(http.StatusTemporaryRedirect)
	})
	custom := &http.Client{Timeout: 7 * time.Second}
	client.HTTPClient = custom

	_, err := client.Emails.Send(&SendEmailRequest{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x", Text: "y"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) || apiErr.StatusCode != 307 || redirected.Load() != 0 {
		t.Fatalf("redirect followed with a custom client: %v; target requests %d", err, redirected.Load())
	}
	if got := client.httpClient(120 * time.Second).Timeout; got != 120*time.Second {
		t.Errorf("custom client Timeout on a long route = %s, want the 120s floor", got)
	}
	if got := client.httpClient(0).Timeout; got != 7*time.Second {
		t.Errorf("custom client Timeout on an ordinary route = %s, want its own 7s", got)
	}
	if custom.Timeout != 7*time.Second || custom.CheckRedirect != nil {
		t.Error("the caller's http.Client was modified")
	}

	// A client that brings its own redirect policy keeps it.
	var asked atomic.Int32
	client.HTTPClient = &http.Client{CheckRedirect: func(*http.Request, []*http.Request) error {
		asked.Add(1)
		return http.ErrUseLastResponse
	}}
	client.Emails.Get("em_1")
	if asked.Load() != 1 {
		t.Errorf("the caller's CheckRedirect ran %d times, want 1", asked.Load())
	}
}

// An empty id, "." or ".." would address the collection or the parent
// resource, so the call fails before anything is sent.
func TestPathSegmentRefusesEmptyAndDotIds(t *testing.T) {
	var calls atomic.Int32
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		calls.Add(1)
		w.Write([]byte(`{}`))
	})
	for _, id := range []string{"", ".", ".."} {
		_, err := client.Emails.Get(id)
		var apiErr *SendDartError
		if !errors.As(err, &apiErr) || apiErr.Name != "validation_error" || apiErr.StatusCode != 0 {
			t.Errorf("Emails.Get(%q) = %v, want a local validation_error", id, err)
		}
		if _, err := client.Segments.Remove(id); err == nil {
			t.Errorf("Segments.Remove(%q) was sent", id)
		}
		if _, err := client.Inboxes.Threads.Get("inb_1", id); err == nil {
			t.Errorf("Inboxes.Threads.Get(inb_1, %q) was sent", id)
		}
		if _, err := client.Emails.Receiving.GetAttachment("rcv_1", id); err == nil {
			t.Errorf("Receiving.GetAttachment(rcv_1, %q) was sent", id)
		}
	}
	if got := calls.Load(); got != 0 {
		t.Fatalf("%d requests reached the server, want 0", got)
	}
	// Dots inside a longer id are an ordinary id.
	for _, id := range []string{"...", ".a", "a..b", "em_1"} {
		if _, err := client.Emails.Get(id); err != nil {
			t.Errorf("Emails.Get(%q): %v", id, err)
		}
	}
	if got := calls.Load(); got != 4 {
		t.Errorf("%d ordinary ids reached the server, want 4", got)
	}
}
