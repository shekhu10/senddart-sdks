package senddart

import (
	"context"
	"net/http"
)

// Account statuses reported by Account.AccountStatus.
const (
	AccountStatusActive    = "active"
	AccountStatusSuspended = "suspended"
	AccountStatusClosed    = "closed"
)

// Account is the authenticated account, as returned by GET /user.
type Account struct {
	// Id is the numeric account id.
	Id    int    `json:"id"`
	Email string `json:"email"`
	// Plan is the EFFECTIVE plan — what limits are enforced at right now. It
	// already accounts for a lapsed paid plan, so it can differ from
	// StoredPlan.
	Plan string `json:"plan"`
	// StoredPlan is the plan on record (the last purchase), kept for display.
	StoredPlan string `json:"stored_plan"`
	// PlanExpiresAt is when a paid plan lapses (ISO 8601); nil when it does
	// not expire.
	PlanExpiresAt *string `json:"plan_expires_at"`
	// AccountStatus is AccountStatusActive, AccountStatusSuspended or
	// AccountStatusClosed.
	AccountStatus string `json:"account_status"`
	// TimezoneName is the account's IANA timezone; nil when not set.
	TimezoneName *string `json:"timezone_name"`
	// TimezoneOffset is the account's UTC offset in minutes; nil when not set.
	TimezoneOffset *int   `json:"timezone_offset"`
	CreatedAt      string `json:"created_at"`
}

// AccountService handles the /user endpoint — client.Account.
type AccountService struct {
	client *Client
}

// Get retrieves the authenticated account (read scope). GET /user
func (s *AccountService) Get() (*Account, error) {
	return s.GetWithContext(context.Background())
}

// GetWithContext retrieves the authenticated account. GET /user
func (s *AccountService) GetWithContext(ctx context.Context) (*Account, error) {
	return request[Account](ctx, s.client, http.MethodGet, "/user", nil, nil)
}
