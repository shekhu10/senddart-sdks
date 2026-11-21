package senddart

import (
	"context"
	"math"
	"net/http"
	"strconv"
	"strings"
	"time"
)

// Response is the HTTP metadata of one API call: the status code and the
// response headers of the final attempt (after any 429/503 retries).
//
// Every method returns only the decoded body, so the metadata is opt-in and
// per call — pass a context built with WithResponse to the method's
// ...WithContext (or ...WithOptions) variant:
//
//	var resp senddart.Response
//	sent, err := client.Emails.SendWithContext(senddart.WithResponse(ctx, &resp), params)
//	rl := resp.RateLimit()
//	if rl.Remaining != nil && *rl.Remaining < 5 {
//		// slow down before the API answers 429
//	}
//
// Because the destination travels with the context, concurrent calls on one
// shared Client never see each other's headers.
type Response struct {
	// StatusCode is the HTTP status of the final attempt.
	StatusCode int
	// Header holds the response headers of the final attempt.
	Header http.Header
}

// RateLimit parses the rate-limit headers of this response.
func (r *Response) RateLimit() RateLimit {
	if r == nil {
		return RateLimit{}
	}
	return parseRateLimit(r.Header)
}

type responseKey struct{}

// WithResponse returns a copy of ctx that makes the call it is passed to
// record its status code and response headers into resp. resp is written on
// every completed HTTP exchange, 2xx or not; a network error or a canceled
// context before any response leaves it untouched. Use one Response per call.
func WithResponse(ctx context.Context, resp *Response) context.Context {
	if ctx == nil {
		ctx = context.Background()
	}
	return context.WithValue(ctx, responseKey{}, resp)
}

// recordResponse fills the caller's Response, when the context carries one.
func recordResponse(ctx context.Context, status int, header http.Header) {
	if resp, ok := ctx.Value(responseKey{}).(*Response); ok && resp != nil {
		resp.StatusCode = status
		resp.Header = header
	}
}

// RateLimit is the parsed form of the IETF RateLimit headers
// (RateLimit-Limit, RateLimit-Remaining, RateLimit-Reset) plus Retry-After.
// Each field is nil when its header is absent or unparseable.
//
// The API sends the RateLimit-* headers on the rate-limited send routes
// (POST /emails, POST /emails/batch), on successful responses too, and
// Retry-After on a 429 and on retryable 503s.
type RateLimit struct {
	// Limit is the number of requests allowed in the current window.
	Limit *int
	// Remaining is how many requests are left in the current window.
	Remaining *int
	// Reset is how many seconds until the window resets.
	Reset *int
	// RetryAfter is how long to wait before retrying, from Retry-After
	// (delta-seconds or an HTTP-date, measured from when it was parsed).
	RetryAfter *time.Duration
}

func parseRateLimit(h http.Header) RateLimit {
	var rl RateLimit
	if h == nil {
		return rl
	}
	rl.Limit = headerInt(h, "RateLimit-Limit")
	rl.Remaining = headerInt(h, "RateLimit-Remaining")
	rl.Reset = headerInt(h, "RateLimit-Reset")
	if v := strings.TrimSpace(h.Get("Retry-After")); v != "" {
		if secs, err := strconv.ParseFloat(v, 64); err == nil && secs >= 0 && !math.IsInf(secs, 0) {
			d := time.Duration(secs * float64(time.Second))
			rl.RetryAfter = &d
		} else if t, err := http.ParseTime(v); err == nil {
			d := time.Until(t)
			if d < 0 {
				d = 0
			}
			rl.RetryAfter = &d
		}
	}
	return rl
}

func headerInt(h http.Header, name string) *int {
	v := strings.TrimSpace(h.Get(name))
	if v == "" {
		return nil
	}
	n, err := strconv.Atoi(v)
	if err != nil {
		return nil
	}
	return &n
}
