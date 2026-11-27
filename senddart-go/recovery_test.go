package senddart

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"sync/atomic"
	"testing"
	"time"
)

func TestRecoveryCorpus(t *testing.T) {
	var cases []struct {
		Name, Method, Path, Key string
		Status, Attempts        int
		Body                    json.RawMessage
	}
	data, err := os.ReadFile("testdata/http-recovery-corpus.json")
	if err != nil {
		t.Fatal(err)
	}
	if shared, e := os.ReadFile("../scripts/http-recovery-corpus.json"); e == nil && string(shared) != string(data) {
		t.Fatal("refresh testdata/http-recovery-corpus.json from scripts/http-recovery-corpus.json")
	}
	if err = json.Unmarshal(data, &cases); err != nil {
		t.Fatal(err)
	}
	for _, c := range cases {
		t.Run(c.Name, func(t *testing.T) {
			calls := 0
			client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
				calls++
				if c.Key != "" && r.Header.Get("Idempotency-Key") != c.Key {
					t.Error("operation key changed")
				}
				w.Header().Set("Retry-After", "0")
				if calls == 1 {
					w.WriteHeader(c.Status)
					w.Write(c.Body)
				} else {
					w.Write([]byte(`{"id":"em_retry"}`))
				}
			})
			_, err := request[IdResponse](context.Background(), client, c.Method, c.Path, map[string]string{"text": "a  b\n\n c"}, &RequestOptions{IdempotencyKey: c.Key})
			if calls != c.Attempts {
				t.Fatalf("attempts=%d, want %d", calls, c.Attempts)
			}
			if c.Attempts == 1 {
				var apiErr *SendDartError
				if !errors.As(err, &apiErr) || apiErr.StatusCode != c.Status {
					t.Fatalf("lost original error: %v", err)
				}
			} else if err != nil {
				t.Fatal(err)
			}
		})
	}
}

func TestCanceledBackoffReturnsPromptly(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Retry-After", "0.5")
		w.WriteHeader(429)
		w.Write([]byte(`{"name":"rate_limit_exceeded"}`))
	})
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Millisecond)
	defer cancel()
	started := time.Now()
	_, err := client.Emails.GetWithContext(ctx, "em_one")
	if !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("expected caller deadline, got %v", err)
	}
	if time.Since(started) > 300*time.Millisecond {
		t.Fatal("caller cancellation waited for Retry-After")
	}
}

func TestDefaultClientRefusesRedirects(t *testing.T) {
	var redirected atomic.Int32
	target := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		redirected.Add(1)
		io.Copy(io.Discard, r.Body)
		w.Write([]byte(`{"id":"redirected"}`))
	}))
	defer target.Close()
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		io.Copy(io.Discard, r.Body)
		w.Header().Set("Location", target.URL)
		w.WriteHeader(307)
	})
	_, err := client.Emails.Send(&SendEmailRequest{From: "from@domain.test", To: []string{"to@domain.test"}, Subject: "private", Text: "private body"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) || apiErr.StatusCode != 307 || redirected.Load() != 0 {
		t.Fatalf("redirect followed: %v; target requests %d", err, redirected.Load())
	}
}

func TestRecoveryMetadataUsesTransportStatus(t *testing.T) {
	err := parseAPIError(422, []byte(`{"statusCode":503,"name":"validation_error","id":"em_unknown","reserved":[{"id":"em_unknown"}],"unsent_count":0,"future":{"kept":true}}`))
	if err.StatusCode != 422 || err.Id != "em_unknown" || len(err.Reserved) != 1 || err.UnsentCount == nil || *err.UnsentCount != 0 || err.Body["future"] == nil {
		t.Fatalf("lost recovery information: %+v", err)
	}
}

func TestReplyForwardKeysAndTrackingHealth(t *testing.T) {
	calls := 0
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		calls++
		if r.Method == http.MethodPost {
			if r.Header.Get("Idempotency-Key") != "operation-1" {
				t.Error("missing operation key")
			}
			w.Write([]byte(`{"object":"email","id":"em_one"}`))
			return
		}
		if r.URL.Path != "/domains/domain one/tracking-health" {
			t.Errorf("wrong health path: %s", r.URL.Path)
		}
		w.Write([]byte(`{"custom_host":null,"status":"shared","checked_at":"2026-09-10T00:00:00Z"}`))
	})
	opts := &RequestOptions{IdempotencyKey: "operation-1"}
	if _, err := client.Emails.Receiving.ReplyWithOptions(context.Background(), "rcv_one", &ReplyReceivedEmailRequest{}, opts); err != nil {
		t.Fatal(err)
	}
	if _, err := client.Emails.Receiving.ForwardWithOptions(context.Background(), "rcv_one", &ForwardReceivedEmailRequest{}, opts); err != nil {
		t.Fatal(err)
	}
	health, err := client.Domains.TrackingHealth("domain one")
	if err != nil || health.Status != "shared" || health.CustomHost != nil || calls != 3 {
		t.Fatalf("health mapping failed: %+v %v", health, err)
	}
}

// inboxSends are the three inbox sends that honour Idempotency-Key (one send
// per key for 24h), so a generic 503 on them is retried exactly like POST
// /emails: only when a non-blank key was sent.
var inboxSends = []struct {
	name, path string
	send       func(c *Client, opts *RequestOptions) (*InboxSendResult, error)
}{
	{"reply", "/inboxes/inb_1/threads/thr_1/emails/msg_1/reply", func(c *Client, opts *RequestOptions) (*InboxSendResult, error) {
		return c.Inboxes.Threads.ReplyWithOptions(context.Background(), "inb_1", "thr_1", "msg_1", &ReplyInboxThreadEmailRequest{Text: "a  b\n\n c"}, opts)
	}},
	{"forward", "/inboxes/inb_1/threads/thr_1/emails/msg_1/forward", func(c *Client, opts *RequestOptions) (*InboxSendResult, error) {
		return c.Inboxes.Threads.ForwardWithOptions(context.Background(), "inb_1", "thr_1", "msg_1", &ForwardInboxThreadEmailRequest{To: []string{"c@x.com"}}, opts)
	}},
	{"draft send", "/inboxes/inb_1/drafts/drf_1/send", func(c *Client, opts *RequestOptions) (*InboxSendResult, error) {
		return c.Inboxes.Drafts.SendWithOptions(context.Background(), "inb_1", "drf_1", opts)
	}},
}

type seenRequest struct{ method, path, key, body string }

// outageThenSent answers a proxy 503 (Retry-After: 0) first and the send
// result after that, recording every request.
func outageThenSent(t *testing.T) (*Client, *[]seenRequest) {
	t.Helper()
	var seen []seenRequest
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		seen = append(seen, seenRequest{r.Method, r.URL.EscapedPath(), r.Header.Get("Idempotency-Key"), string(body)})
		w.Header().Set("Retry-After", "0")
		if len(seen) == 1 {
			w.WriteHeader(http.StatusServiceUnavailable)
			w.Write([]byte("proxy unavailable"))
			return
		}
		w.Write([]byte(`{"object":"email","id":"em_1","inbox_id":"inb_1","thread_id":"thr_1"}`))
	})
	return client, &seen
}

func TestKeyedInboxSendsRetryOnceAfterA503(t *testing.T) {
	for _, s := range inboxSends {
		t.Run(s.name, func(t *testing.T) {
			client, seen := outageThenSent(t)
			res, err := s.send(client, &RequestOptions{IdempotencyKey: s.name + "-1"})
			if err != nil || res.Id != "em_1" {
				t.Fatalf("send = %+v, %v", res, err)
			}
			if len(*seen) != 2 {
				t.Fatalf("attempts = %d, want 2", len(*seen))
			}
			for _, r := range *seen {
				if r.method != http.MethodPost || r.path != s.path || r.key != s.name+"-1" || r.body != (*seen)[0].body {
					t.Errorf("request = %+v", r)
				}
			}
		})
	}
}

func TestUnkeyedInboxSendsAreNotRetriedAfterA503(t *testing.T) {
	for _, s := range inboxSends {
		for _, opts := range []*RequestOptions{nil, {}, {IdempotencyKey: "   "}} {
			t.Run(s.name, func(t *testing.T) {
				client, seen := outageThenSent(t)
				_, err := s.send(client, opts)
				var apiErr *SendDartError
				if !errors.As(err, &apiErr) || apiErr.StatusCode != http.StatusServiceUnavailable {
					t.Fatalf("err = %v, want the 503", err)
				}
				if len(*seen) != 1 {
					t.Fatalf("attempts = %d, want 1 (opts %+v)", len(*seen), opts)
				}
			})
		}
	}
}

func TestInboxSendPathsTreatTrailingSlashAndQueryLikeEmails(t *testing.T) {
	attempts := func(path string) int {
		client, seen := outageThenSent(t)
		request[IdResponse](context.Background(), client, http.MethodPost, path, map[string]string{}, &RequestOptions{IdempotencyKey: "operation-1"})
		return len(*seen)
	}
	if n := attempts("/emails"); n != 2 {
		t.Fatalf("/emails attempts = %d, want 2", n)
	}
	for _, suffix := range []string{"", "/", "?trace=1"} {
		want := attempts("/emails" + suffix)
		for _, path := range []string{"/inboxes/inb_1/threads/thr_1/emails/msg_1/reply", "/inboxes/inb_1/threads/thr_1/emails/msg_1/forward",
			"/inboxes/inb_1/drafts/idr_1/send", "/inboxes/inb%2F1/drafts/idr%201/send"} {
			if got := attempts(path + suffix); got != want {
				t.Errorf("%s attempts = %d, want %d like /emails%s", path+suffix, got, want, suffix)
			}
		}
	}
}
