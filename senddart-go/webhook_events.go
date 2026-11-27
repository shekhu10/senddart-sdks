package senddart

import (
	"context"
	"net/http"
	"net/url"
	"strconv"
)

// Webhook event delivery states (WebhookEvent.Status,
// ListWebhookEventsRequest.Status).
const (
	WebhookEventDelivered = "delivered"
	WebhookEventFailed    = "failed"
	WebhookEventRetrying  = "retrying"
)

// WebhookEvent is one event an endpoint was sent, across all its attempts.
type WebhookEvent struct {
	// Object is "webhook_event".
	Object string `json:"object"`
	// Id is the message id, "msg_…".
	Id        string `json:"id"`
	WebhookId string `json:"webhook_id"`
	// Type is the event name, e.g. EventEmailDelivered.
	Type string `json:"type"`
	// Status is WebhookEventDelivered, WebhookEventFailed or
	// WebhookEventRetrying.
	Status   string `json:"status"`
	Attempts int    `json:"attempts"`
	// ResponseStatus is the last attempt's HTTP status; nil when none came
	// back.
	ResponseStatus *int   `json:"response_status"`
	Error          string `json:"error"`
	CreatedAt      string `json:"created_at"`
	LastAttemptAt  string `json:"last_attempt_at"`
	// Payload is the exact JSON body that was posted to the endpoint — the
	// envelope {"type", "created_at", "data"}, with the event's fields under
	// "data". Set by Webhooks.GetEvent only.
	Payload map[string]any `json:"payload,omitempty"`
}

// WebhookEventAttempt is one try at delivering an event.
type WebhookEventAttempt struct {
	// Object is "webhook_event_attempt".
	Object  string `json:"object"`
	Id      string `json:"id"`
	EventId string `json:"event_id"`
	Attempt int    `json:"attempt"`
	// Status is "succeeded" or "failed".
	Status         string `json:"status"`
	ResponseStatus *int   `json:"response_status"`
	Error          string `json:"error"`
	CreatedAt      string `json:"created_at"`
}

// WebhookEventReplay answers Webhooks.ReplayEvent when the endpoint took the
// replay: the new attempt and the event as it stands after it. A replay the
// endpoint did not take is returned as an error instead (see ReplayEvent).
type WebhookEventReplay struct {
	// Object is "webhook_event_replay".
	Object string `json:"object"`
	Id     string `json:"id"`
	// Delivered is true on a returned replay.
	Delivered bool                `json:"delivered"`
	Attempt   WebhookEventAttempt `json:"attempt"`
	Event     WebhookEvent        `json:"event"`
}

// ListWebhookEventsRequest filters GET /webhooks/:id/events (newest first).
type ListWebhookEventsRequest struct {
	// Limit is 1-100 (default 20).
	Limit int
	// After is the last event id of the previous page.
	After string
	// Status is one of the WebhookEvent* states.
	Status string
	// Type is an event name such as EventEmailBounced.
	Type string
}

func webhookEventPath(id, eventId string) string {
	return "/webhooks/" + esc(id) + "/events/" + esc(eventId)
}

// ListEvents lists what an endpoint was sent, one event per message id;
// params may be nil. GET /webhooks/:id/events
func (s *WebhooksService) ListEvents(id string, params *ListWebhookEventsRequest) (*ListResponse[WebhookEvent], error) {
	return s.ListEventsWithContext(context.Background(), id, params)
}

// ListEventsWithContext lists an endpoint's events. GET /webhooks/:id/events
func (s *WebhooksService) ListEventsWithContext(ctx context.Context, id string, params *ListWebhookEventsRequest) (*ListResponse[WebhookEvent], error) {
	q := url.Values{}
	if params != nil {
		if params.Limit > 0 {
			q.Set("limit", strconv.Itoa(params.Limit))
		}
		for k, v := range map[string]string{"after": params.After, "status": params.Status, "type": params.Type} {
			if v != "" {
				q.Set(k, v)
			}
		}
	}
	path := "/webhooks/" + esc(id) + "/events"
	if enc := q.Encode(); enc != "" {
		path += "?" + enc
	}
	return request[ListResponse[WebhookEvent]](ctx, s.client, http.MethodGet, path, nil, nil)
}

// GetEvent retrieves one event with the payload that was sent.
// GET /webhooks/:id/events/:event_id
func (s *WebhooksService) GetEvent(id, eventId string) (*WebhookEvent, error) {
	return s.GetEventWithContext(context.Background(), id, eventId)
}

// GetEventWithContext retrieves one event. GET /webhooks/:id/events/:event_id
func (s *WebhooksService) GetEventWithContext(ctx context.Context, id, eventId string) (*WebhookEvent, error) {
	return request[WebhookEvent](ctx, s.client, http.MethodGet, webhookEventPath(id, eventId), nil, nil)
}

// ListEventAttempts lists every try at delivering one event, oldest first.
// GET /webhooks/:id/events/:event_id/attempts
func (s *WebhooksService) ListEventAttempts(id, eventId string) (*ListResponse[WebhookEventAttempt], error) {
	return s.ListEventAttemptsWithContext(context.Background(), id, eventId)
}

// ListEventAttemptsWithContext lists an event's delivery attempts.
func (s *WebhooksService) ListEventAttemptsWithContext(ctx context.Context, id, eventId string) (*ListResponse[WebhookEventAttempt], error) {
	return request[ListResponse[WebhookEventAttempt]](ctx, s.client, http.MethodGet, webhookEventPath(id, eventId)+"/attempts", nil, nil)
}

// ReplayEvent sends one event again now: same payload and message id, one
// attempt, no automatic retries. A disabled endpoint, one that no longer
// listens for the type, or a test event is a 422 validation_error. When the
// endpoint does not take the replay, the error is a *SendDartError (422)
// named "webhook_delivery_failed" whose Body holds "delivered": false, the
// new "attempt" and the "event".
// POST /webhooks/:id/events/:event_id/replay
func (s *WebhooksService) ReplayEvent(id, eventId string) (*WebhookEventReplay, error) {
	return s.ReplayEventWithContext(context.Background(), id, eventId)
}

// ReplayEventWithContext sends one event again.
func (s *WebhooksService) ReplayEventWithContext(ctx context.Context, id, eventId string) (*WebhookEventReplay, error) {
	return request[WebhookEventReplay](ctx, s.client, http.MethodPost, webhookEventPath(id, eventId)+"/replay", nil, nil)
}
