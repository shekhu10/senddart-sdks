package senddart

import (
	"context"
	"net/http"
)

// UsageMeter is one allowance: how much is used and the limit. Limit is nil
// when the allowance is unlimited.
type UsageMeter struct {
	Used  int  `json:"used"`
	Limit *int `json:"limit"`
}

// UsageMailMeter is an email allowance; Received counts inbound mail in the
// same window.
type UsageMailMeter struct {
	Used     int  `json:"used"`
	Limit    *int `json:"limit"`
	Received int  `json:"received"`
}

// UsageTransactional is the transactional email plan and its meters.
type UsageTransactional struct {
	Plan    PlanRef        `json:"plan"`
	Monthly UsageMailMeter `json:"monthly"`
	Daily   UsageMailMeter `json:"daily"`
	// WebhookEndpoints is nil on accounts without a webhook endpoint
	// allowance.
	WebhookEndpoints *UsageMeter `json:"webhook_endpoints"`
}

// UsageMarketing is the marketing plan and its meters.
type UsageMarketing struct {
	Plan     PlanRef    `json:"plan"`
	Contacts UsageMeter `json:"contacts"`
	Segments UsageMeter `json:"segments"`
	// Broadcasts is "unlimited".
	Broadcasts string `json:"broadcasts"`
}

// UsageTeam holds the account-wide meters.
type UsageTeam struct {
	AiCredits      UsageMeter `json:"ai_credits"`
	AutomationRuns UsageMeter `json:"automation_runs"`
	Domains        UsageMeter `json:"domains"`
	Inboxes        UsageMeter `json:"inboxes"`
	// RetentionDays is how long email data is kept; nil when not reported.
	RetentionDays *int `json:"retention_days"`
}

// Usage is the account's usage meters and limits (GET /usage). It has one
// shape under every billing model; a nil Limit means unlimited.
type Usage struct {
	// Object is "usage".
	Object        string             `json:"object"`
	Transactional UsageTransactional `json:"transactional"`
	Marketing     UsageMarketing     `json:"marketing"`
	Team          UsageTeam          `json:"team"`
}

// UsageService handles the /usage endpoint — client.Usage.
type UsageService struct {
	client *Client
}

// Get retrieves the account's usage meters (any key that can read).
// GET /usage
func (s *UsageService) Get() (*Usage, error) {
	return s.GetWithContext(context.Background())
}

// GetWithContext retrieves the account's usage meters. GET /usage
func (s *UsageService) GetWithContext(ctx context.Context) (*Usage, error) {
	return request[Usage](ctx, s.client, http.MethodGet, "/usage", nil, nil)
}
