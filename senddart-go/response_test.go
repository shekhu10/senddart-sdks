package senddart

import (
	"context"
	"errors"
	"fmt"
	"go/ast"
	"go/parser"
	"go/token"
	"net/http"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

func setRateLimitHeaders(w http.ResponseWriter, limit, remaining, reset string) {
	w.Header().Set("RateLimit-Limit", limit)
	w.Header().Set("RateLimit-Remaining", remaining)
	w.Header().Set("RateLimit-Reset", reset)
}

func TestWithResponseCapturesSuccessHeaders(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		setRateLimitHeaders(w, "30", "29", "60")
		w.Header().Set("X-Request-Id", "req_1")
		w.Write([]byte(`{"id":"em_1"}`))
	})

	var resp Response
	ctx := WithResponse(context.Background(), &resp)
	if _, err := client.Emails.SendWithContext(ctx, &SendEmailRequest{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"}); err != nil {
		t.Fatalf("Send: %v", err)
	}
	if resp.StatusCode != 200 {
		t.Errorf("StatusCode = %d, want 200", resp.StatusCode)
	}
	if got := resp.Header.Get("X-Request-Id"); got != "req_1" {
		t.Errorf("X-Request-Id = %q, want req_1", got)
	}
	rl := resp.RateLimit()
	if rl.Limit == nil || *rl.Limit != 30 || rl.Remaining == nil || *rl.Remaining != 29 || rl.Reset == nil || *rl.Reset != 60 {
		t.Errorf("RateLimit = %+v, want 30/29/60", rl)
	}
	if rl.RetryAfter != nil {
		t.Errorf("RetryAfter = %v, want nil without the header", *rl.RetryAfter)
	}
}

// Raw/binary downloads share the chokepoint, so they record headers too.
func TestWithResponseCapturesRawHeaders(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/csv")
		w.Write([]byte("type,name\n"))
	})
	var resp Response
	if _, err := client.Domains.RecordsCSVWithContext(WithResponse(context.Background(), &resp), "dom_1"); err != nil {
		t.Fatalf("RecordsCSV: %v", err)
	}
	if resp.StatusCode != 200 || resp.Header.Get("Content-Type") != "text/csv" {
		t.Errorf("resp = %d %v", resp.StatusCode, resp.Header)
	}
}

func TestErrorCarriesRateLimitHeaders(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		setRateLimitHeaders(w, "30", "0", "42")
		w.Header().Set("Retry-After", "42")
		w.WriteHeader(http.StatusTooManyRequests)
		w.Write([]byte(`{"statusCode":429,"name":"rate_limit_exceeded","message":"Too many requests."}`))
	})
	client.MaxRetries = 0

	var resp Response
	_, err := client.Emails.SendWithContext(WithResponse(context.Background(), &resp),
		&SendEmailRequest{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if got := apiErr.Header.Get("RateLimit-Remaining"); got != "0" {
		t.Errorf("Header[RateLimit-Remaining] = %q, want 0", got)
	}
	rl := apiErr.RateLimit()
	if rl.Limit == nil || *rl.Limit != 30 || rl.Remaining == nil || *rl.Remaining != 0 || rl.Reset == nil || *rl.Reset != 42 {
		t.Errorf("RateLimit = %+v, want 30/0/42", rl)
	}
	if rl.RetryAfter == nil || *rl.RetryAfter != 42*time.Second {
		t.Errorf("RetryAfter = %v, want 42s", rl.RetryAfter)
	}
	// The per-call Response is filled on errors too.
	if resp.StatusCode != 429 {
		t.Errorf("resp.StatusCode = %d, want 429", resp.StatusCode)
	}
}

// After a retried 429 the Response describes the final (successful) attempt.
func TestWithResponseRecordsFinalAttempt(t *testing.T) {
	var calls atomic.Int32
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if calls.Add(1) == 1 {
			w.Header().Set("Retry-After", "0")
			setRateLimitHeaders(w, "30", "0", "1")
			w.WriteHeader(http.StatusTooManyRequests)
			w.Write([]byte(`{"statusCode":429,"name":"rate_limit_exceeded","message":"slow down"}`))
			return
		}
		setRateLimitHeaders(w, "30", "29", "60")
		w.Write([]byte(`{"object":"email","id":"em_1"}`))
	})

	var resp Response
	if _, err := client.Emails.GetWithContext(WithResponse(context.Background(), &resp), "em_1"); err != nil {
		t.Fatalf("Get: %v", err)
	}
	if resp.StatusCode != 200 {
		t.Errorf("StatusCode = %d, want 200 from the retried attempt", resp.StatusCode)
	}
	if rl := resp.RateLimit(); rl.Remaining == nil || *rl.Remaining != 29 {
		t.Errorf("Remaining = %v, want 29 from the final attempt", rl.Remaining)
	}
}

// One shared client, concurrent calls: each Response gets its own call's
// headers (the destination travels with the context, not the client).
func TestWithResponseIsPerCallUnderConcurrency(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		id := strings.TrimPrefix(r.URL.Path, "/emails/")
		w.Header().Set("X-Echo", id)
		w.Write([]byte(`{"object":"email","id":"` + id + `"}`))
	})

	const n = 20
	resps := make([]Response, n)
	var wg sync.WaitGroup
	for i := 0; i < n; i++ {
		wg.Add(1)
		go func(i int) {
			defer wg.Done()
			ctx := WithResponse(context.Background(), &resps[i])
			if _, err := client.Emails.GetWithContext(ctx, fmt.Sprintf("em_%d", i)); err != nil {
				t.Errorf("Get %d: %v", i, err)
			}
		}(i)
	}
	wg.Wait()
	for i := range resps {
		if got, want := resps[i].Header.Get("X-Echo"), fmt.Sprintf("em_%d", i); got != want {
			t.Errorf("resps[%d] X-Echo = %q, want %q", i, got, want)
		}
	}
}

func TestRateLimitParsing(t *testing.T) {
	var nilResp *Response
	if rl := nilResp.RateLimit(); rl != (RateLimit{}) {
		t.Errorf("nil Response RateLimit = %+v, want zero", rl)
	}
	h := http.Header{}
	h.Set("RateLimit-Limit", "abc")
	h.Set("Retry-After", time.Now().Add(-time.Minute).UTC().Format(http.TimeFormat))
	rl := parseRateLimit(h)
	if rl.Limit != nil {
		t.Errorf("Limit = %v, want nil for an unparseable value", *rl.Limit)
	}
	if rl.RetryAfter == nil || *rl.RetryAfter != 0 {
		t.Errorf("RetryAfter = %v, want 0 for a past HTTP-date", rl.RetryAfter)
	}
	h.Set("Retry-After", "1.5")
	if rl := parseRateLimit(h); rl.RetryAfter == nil || *rl.RetryAfter != 1500*time.Millisecond {
		t.Errorf("RetryAfter = %v, want 1.5s", rl.RetryAfter)
	}
}

// Enabling an automation whose contacts waited > 1h answers 409
// waiting_enrollments with the count and the oldest due time. Not retried.
func TestErrorCarriesWaitingEnrollments(t *testing.T) {
	var calls atomic.Int32
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		calls.Add(1)
		w.WriteHeader(http.StatusConflict)
		w.Write([]byte(`{"statusCode":409,"name":"waiting_enrollments","message":"12 contacts have been waiting.",` +
			`"waiting":12,"oldest":"2026-11-20T08:00:00.000Z"}`))
	})

	_, err := client.Automations.Update("aut_1", &UpdateAutomationRequest{Status: "enabled"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) {
		t.Fatalf("expected *SendDartError, got %T: %v", err, err)
	}
	if apiErr.StatusCode != 409 || apiErr.Name != "waiting_enrollments" {
		t.Errorf("envelope = %d %s", apiErr.StatusCode, apiErr.Name)
	}
	if apiErr.Waiting == nil || *apiErr.Waiting != 12 {
		t.Errorf("Waiting = %v, want 12", apiErr.Waiting)
	}
	if apiErr.Oldest == nil || *apiErr.Oldest != "2026-11-20T08:00:00.000Z" {
		t.Errorf("Oldest = %v, want the ISO due time", apiErr.Oldest)
	}
	if got := calls.Load(); got != 1 {
		t.Errorf("server calls = %d, want 1 (409 is not retryable)", got)
	}
}

func TestErrorWaitingEnrollmentsNullOldest(t *testing.T) {
	apiErr := parseAPIError(409, []byte(`{"statusCode":409,"name":"waiting_enrollments","message":"m","waiting":1,"oldest":null}`))
	if apiErr.Waiting == nil || *apiErr.Waiting != 1 || apiErr.Oldest != nil {
		t.Errorf("Waiting/Oldest = %v/%v, want 1/nil", apiErr.Waiting, apiErr.Oldest)
	}
	plain := parseAPIError(404, []byte(`{"statusCode":404,"name":"not_found","message":"m"}`))
	if plain.Waiting != nil || plain.Oldest != nil {
		t.Errorf("ordinary error carries Waiting/Oldest: %+v", plain)
	}
}

func TestForEachWalksEveryPage(t *testing.T) {
	var queries []string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		queries = append(queries, r.URL.RawQuery)
		switch r.URL.Query().Get("after") {
		case "":
			w.Write([]byte(`{"object":"list","has_more":true,"data":[{"id":"cmp_1"},{"id":"cmp_2"}]}`))
		case "cmp_2":
			w.Write([]byte(`{"object":"list","has_more":false,"data":[{"id":"cmp_3"}]}`))
		default:
			t.Errorf("unexpected cursor %q", r.URL.Query().Get("after"))
		}
	})

	params := &ListParams{Limit: 2, Before: "ignored"}
	var ids []string
	err := ForEach(context.Background(), params, client.Campaigns.ListWithContext, func(c CampaignListItem) error {
		ids = append(ids, c.Id)
		return nil
	})
	if err != nil {
		t.Fatalf("ForEach: %v", err)
	}
	if strings.Join(ids, ",") != "cmp_1,cmp_2,cmp_3" {
		t.Errorf("ids = %v", ids)
	}
	if len(queries) != 2 || queries[0] != "limit=2" || queries[1] != "after=cmp_2&limit=2" {
		t.Errorf("queries = %v", queries)
	}
	if params.After != "" || params.Before != "ignored" {
		t.Errorf("caller params modified: %+v", params)
	}
}

func TestForEachStopsEarlyAndPropagatesErrors(t *testing.T) {
	var calls atomic.Int32
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		calls.Add(1)
		w.Write([]byte(`{"object":"list","has_more":true,"data":[{"id":"dom_1"},{"id":"dom_2"}]}`))
	})

	seen := 0
	err := ForEach(context.Background(), nil, client.Domains.ListWithContext, func(d Domain) error {
		seen++
		return ErrStopPaging
	})
	if err != nil || seen != 1 || calls.Load() != 1 {
		t.Errorf("stop: err=%v seen=%d calls=%d, want nil/1/1", err, seen, calls.Load())
	}

	boom := errors.New("boom")
	err = ForEach(context.Background(), nil, client.Domains.ListWithContext, func(d Domain) error { return boom })
	if !errors.Is(err, boom) {
		t.Errorf("err = %v, want the callback's error", err)
	}

	failing := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusNotFound)
		w.Write([]byte(`{"statusCode":404,"name":"not_found","message":"m"}`))
	})
	var apiErr *SendDartError
	err = ForEach(context.Background(), nil, failing.Domains.ListWithContext, func(d Domain) error { return nil })
	if !errors.As(err, &apiErr) || apiErr.StatusCode != 404 {
		t.Errorf("err = %v, want the list's *SendDartError", err)
	}
}

// has_more with a repeated cursor must not loop forever.
func TestForEachStopsOnRepeatedCursor(t *testing.T) {
	var calls atomic.Int32
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		calls.Add(1)
		w.Write([]byte(`{"object":"list","has_more":true,"data":[{"id":"dom_1"}]}`))
	})
	err := ForEach(context.Background(), nil, client.Domains.ListWithContext, func(d Domain) error { return nil })
	if err != nil || calls.Load() != 2 {
		t.Errorf("err=%v calls=%d, want nil/2", err, calls.Load())
	}
}

// The four retired DNS auto-setup methods (and their WithContext variants)
// carry a "Deprecated:" paragraph so gopls, staticcheck and pkg.go.dev flag
// every call site.
func TestDnsSetupMethodsAreDeprecated(t *testing.T) {
	fset := token.NewFileSet()
	f, err := parser.ParseFile(fset, "domains.go", nil, parser.ParseComments)
	if err != nil {
		t.Fatalf("parse domains.go: %v", err)
	}
	want := map[string]bool{
		"DetectDns": false, "DetectDnsWithContext": false,
		"ApplyCloudflareDns": false, "ApplyCloudflareDnsWithContext": false,
		"ApplyGoDaddyDns": false, "ApplyGoDaddyDnsWithContext": false,
		"ApplyNamecheapDns": false, "ApplyNamecheapDnsWithContext": false,
	}
	for _, decl := range f.Decls {
		fn, ok := decl.(*ast.FuncDecl)
		if !ok {
			continue
		}
		if _, tracked := want[fn.Name.Name]; !tracked {
			continue
		}
		doc := fn.Doc.Text()
		if !strings.Contains(doc, "\n\nDeprecated: ") || !strings.Contains(doc, "410 dns_setup_disabled") {
			t.Errorf("%s doc lacks a Deprecated paragraph:\n%s", fn.Name.Name, doc)
		}
		want[fn.Name.Name] = true
	}
	for name, found := range want {
		if !found {
			t.Errorf("%s not found in domains.go", name)
		}
	}
}

// The retired endpoints answer 410 dns_setup_disabled; it surfaces as an
// ordinary *SendDartError.
func TestDnsSetupGoneError(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusGone)
		w.Write([]byte(`{"statusCode":410,"name":"dns_setup_disabled","message":"Automatic DNS setup is retired."}`))
	})
	//lint:ignore SA1019 exercising the deprecated method on purpose
	_, err := client.Domains.DetectDns("dom_1")
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) || apiErr.StatusCode != 410 || apiErr.Name != "dns_setup_disabled" {
		t.Errorf("err = %v, want 410 dns_setup_disabled", err)
	}
}

// Poll rows have no id: they are keyed, and paged, by email_id.
func TestForEachPagesPollsByEmailId(t *testing.T) {
	var cursors []string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		after := r.URL.Query().Get("after")
		cursors = append(cursors, after)
		if after == "" {
			w.Write([]byte(`{"object":"list","has_more":true,"data":[{"object":"poll","email_id":"em_1"},{"object":"poll","email_id":"em_2"}]}`))
			return
		}
		w.Write([]byte(`{"object":"list","has_more":false,"data":[{"object":"poll","email_id":"em_3"}]}`))
	})
	var seen []string
	err := ForEach(context.Background(), nil, client.Polls.ListWithContext, func(p Poll) error {
		seen = append(seen, p.EmailId)
		return nil
	})
	if err != nil || strings.Join(seen, ",") != "em_1,em_2,em_3" || strings.Join(cursors, ",") != ",em_2" {
		t.Errorf("err=%v seen=%v cursors=%q, want every poll paged by email_id", err, seen, cursors)
	}
}

// has_more with nothing to continue from is an error, not a quiet end: the
// caller would otherwise take a truncated walk for the whole list.
func TestForEachErrorsWhenMoreRowsHaveNoCursor(t *testing.T) {
	for name, page := range map[string]string{
		"blank id":       `{"object":"list","has_more":true,"data":[{"id":"dom_1"},{"id":""}]}`,
		"empty page":     `{"object":"list","has_more":true,"data":[]}`,
		"id key missing": `{"object":"list","has_more":true,"data":[{"name":"example.com"}]}`,
	} {
		var calls atomic.Int32
		client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
			calls.Add(1)
			w.Write([]byte(page))
		})
		err := ForEach(context.Background(), nil, client.Domains.ListWithContext, func(d Domain) error { return nil })
		var apiErr *SendDartError
		if !errors.As(err, &apiErr) || apiErr.Name != "pagination_error" || apiErr.StatusCode != 0 {
			t.Errorf("%s: err = %v, want a pagination_error", name, err)
		}
		if calls.Load() != 1 {
			t.Errorf("%s: %d requests, want 1", name, calls.Load())
		}
	}
}

// A batch that sent some emails and left out the ones it could not mail
// answers 200 with Errors; a batch stopped part way through carries
// FailedIndex and Errors on the error; one where nothing could be mailed is
// a 422 with Errors.
func TestBatchItemErrorsOnResultAndError(t *testing.T) {
	answers := []struct {
		status int
		body   string
	}{
		{200, `{"data":[{"id":"em_1"},{"id":"em_3"}],"errors":[{"index":1,"name":"validation_error","message":"Recipient is suppressed."}]}`},
		{429, `{"statusCode":429,"name":"daily_quota_exceeded","message":"Daily send limit reached.","sent":[{"id":"em_1"}],"sent_count":1,"failed_index":2,"errors":[{"index":1,"name":"validation_error","message":"Recipient is suppressed."}]}`},
		{422, `{"statusCode":422,"name":"validation_error","message":"None of the emails in this batch could be sent.","errors":[{"index":0,"name":"validation_error","message":"a"},{"index":1,"name":"validation_error","message":"b"}]}`},
		{422, `{"statusCode":422,"name":"validation_error","message":"bad","errors":["not","items"]}`},
	}
	calls := 0
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		a := answers[calls]
		calls++
		w.WriteHeader(a.status)
		w.Write([]byte(a.body))
	})
	client.MaxRetries = 0
	items := []*BatchEmailRequest{{From: "a@b.com", To: []string{"c@d.com"}, Subject: "x"}}

	res, err := client.Batch.SendEmails(items)
	if err != nil || len(res.Data) != 2 || len(res.Errors) != 1 || res.Errors[0].Index != 1 || res.Errors[0].Name != "validation_error" {
		t.Fatalf("partial 200 = %+v, %v", res, err)
	}

	_, err = client.Batch.SendEmails(items)
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) || apiErr.FailedIndex == nil || *apiErr.FailedIndex != 2 || len(apiErr.Errors) != 1 || apiErr.SentCount != 1 {
		t.Fatalf("stopped batch error = %+v", err)
	}

	_, err = client.Batch.SendEmails(items)
	if !errors.As(err, &apiErr) || apiErr.FailedIndex != nil || len(apiErr.Errors) != 2 || apiErr.Errors[1].Message != "b" {
		t.Fatalf("nothing-sent error = %+v", err)
	}

	// An "errors" of another shape is left out rather than half decoded.
	_, err = client.Batch.SendEmails(items)
	if !errors.As(err, &apiErr) || apiErr.Errors != nil {
		t.Fatalf("other-shaped errors = %+v", apiErr.Errors)
	}
}

// A received-email forward names the original files it could not attach.
func TestReceivedForwardSkippedAttachments(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.Write([]byte(`{"object":"email","id":"em_9","skipped_attachments":["scan.pdf"]}`))
	})
	res, err := client.Emails.Receiving.Forward("rcv_1", &ForwardReceivedEmailRequest{From: "a@b.com", To: []string{"c@d.com"}})
	if err != nil || res.Id != "em_9" || len(res.SkippedAttachments) != 1 || res.SkippedAttachments[0] != "scan.pdf" {
		t.Fatalf("Forward = %+v, %v", res, err)
	}
}
