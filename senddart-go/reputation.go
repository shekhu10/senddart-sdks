package senddart

import (
	"context"
	"net/http"
)

// Sending-capacity states reported by SendingCapacityScope.Status. Treat the
// field as an open string — new states may appear without an SDK release.
const (
	SendingCapacityStatusHealthy   = "healthy"
	SendingCapacityStatusWatch     = "watch"
	SendingCapacityStatusThrottled = "throttled"
	SendingCapacityStatusPaused    = "paused"
	SendingCapacityStatusBlocked   = "blocked"
)

// Reasons reported by SendingCapacityScope.Reason and ReputationDetail.Reason.
// Treat the field as an open string.
const (
	ReputationReasonWarmingUp         = "warming_up"
	ReputationReasonTopStage          = "top_stage"
	ReputationReasonComplaintThrottle = "complaint_throttle"
	ReputationReasonBounceThrottle    = "bounce_throttle"
	ReputationReasonReviewThrottle    = "review_throttle"
	ReputationReasonPaused            = "paused"
	ReputationReasonBlocked           = "blocked"
	ReputationReasonPlatformSafety    = "platform_safety"
	ReputationReasonDomainUnavailable = "domain_unavailable"
	ReputationReasonDuplicateSend     = "duplicate_send"
)

// Causes of a reduced limit (Cause on SendingCapacityScope and
// ReputationDetail). Treat the field as an open string.
const (
	ReputationCauseComplaints = "complaints"
	ReputationCauseBounces    = "bounces"
	ReputationCauseReview     = "review"
)

// What lifts a limit (LiftedBy on SendingCapacityScope and ReputationDetail).
// Treat the field as an open string.
const (
	ReputationLiftedByNextStage = "next_stage"
	ReputationLiftedByWindow    = "window"
	ReputationLiftedByRecovery  = "recovery"
	ReputationLiftedByReview    = "review"
	ReputationLiftedByRetry     = "retry"
)

// Windows reported by ReputationDetail.LimitWindow.
const (
	ReputationLimitWindowHourly = "hourly"
	ReputationLimitWindowDaily  = "daily"
)

// NextStageCounts is the sender's age and accepted volume, as required for or
// reached towards the next warm-up stage.
type NextStageCounts struct {
	DaysSinceFirstSend int `json:"days_since_first_send"`
	AcceptedEmails     int `json:"accepted_emails"`
}

// NextStage is the next warm-up stage, its limits, and what it takes to get
// there.
type NextStage struct {
	Stage       int `json:"stage"`
	HourlyLimit int `json:"hourly_limit"`
	DailyLimit  int `json:"daily_limit"`
	// Requires is what the stage needs; Progress is where the sender is now.
	Requires NextStageCounts `json:"requires"`
	Progress NextStageCounts `json:"progress"`
}

// CapacityWindow is one rolling window (the last 60 minutes or the last 24
// hours). Limit and Remaining are nil when no limit applies; Limit is 0 while
// sending is paused or blocked.
type CapacityWindow struct {
	Limit     *int `json:"limit"`
	Used      int  `json:"used"`
	Remaining *int `json:"remaining"`
	// ResetsAt is the ISO 8601 time the oldest send leaves the window (room
	// starts to free up); nil when the window is empty.
	ResetsAt *string `json:"resets_at"`
}

// SendingCapacityScope is the sending capacity of the account or of one
// sending domain.
type SendingCapacityScope struct {
	// Scope is "account" or "domain".
	Scope string `json:"scope"`
	// DomainId, DomainName and DomainKey are set only when Scope is "domain".
	DomainId   string `json:"domain_id,omitempty"`
	DomainName string `json:"domain_name,omitempty"`
	DomainKey  string `json:"domain_key,omitempty"`
	// Status is healthy, watch, throttled, paused or blocked (see the
	// SendingCapacityStatus* constants).
	Status string `json:"status"`
	// Label is plain words, e.g. "Warming up", "Limited", "No limit".
	Label   string `json:"label"`
	Summary string `json:"summary"`
	// Reason is one of the ReputationReason* constants; nil when no limit
	// applies.
	Reason *string `json:"reason"`
	// Cause is complaints, bounces or review (ReputationCause* constants);
	// nil when the limit is not reduced by feedback.
	Cause *string `json:"cause"`
	// Stage is the warm-up stage (0 before the first send) of MaxStage.
	Stage    int `json:"stage"`
	MaxStage int `json:"max_stage"`
	// Sending is false while sending is paused or blocked.
	Sending bool           `json:"sending"`
	Hourly  CapacityWindow `json:"hourly"`
	Daily   CapacityWindow `json:"daily"`
	// NextStage is set only while warming up; nil otherwise.
	NextStage *NextStage `json:"next_stage"`
	// LiftedBy is one of the ReputationLiftedBy* constants; nil when no limit
	// applies.
	LiftedBy *string `json:"lifted_by"`
	// LiftsWhen says in words when the limit lifts; nil when no limit applies.
	LiftsWhen *string `json:"lifts_when"`
	// FirstSendAt is the ISO 8601 time of the first send; nil before it.
	FirstSendAt *string `json:"first_send_at"`
}

// SendingCapacity is the account's and each sending domain's warm-up stage,
// hourly and daily limits, and what lifts them (GET /reputation).
type SendingCapacity struct {
	// Object is "sending_capacity".
	Object       string                 `json:"object"`
	Account      SendingCapacityScope   `json:"account"`
	Domains      []SendingCapacityScope `json:"domains"`
	SupportEmail string                 `json:"support_email"`
}

// ReputationService handles the /reputation endpoint — client.Reputation.
type ReputationService struct {
	client *Client
}

// Get retrieves the account's sending capacity (any key that can read).
// GET /reputation
func (s *ReputationService) Get() (*SendingCapacity, error) {
	return s.GetWithContext(context.Background())
}

// GetWithContext retrieves the account's sending capacity. GET /reputation
func (s *ReputationService) GetWithContext(ctx context.Context) (*SendingCapacity, error) {
	return request[SendingCapacity](ctx, s.client, http.MethodGet, "/reputation", nil, nil)
}
