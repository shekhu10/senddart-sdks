package senddart

import (
	"context"
	"net/http"
	"net/url"
)

// Email metric dimensions (EmailMetricsRequest.Dimensions).
const (
	EmailMetricsByPeriod   = "period"
	EmailMetricsByDomain   = "domain"
	EmailMetricsByCampaign = "campaign"
)

// EmailMetricsMaxDays is the widest window Emails.Metrics accepts.
const EmailMetricsMaxDays = 92

// EmailMetricsRequest is the query for GET /emails/metrics. Every field is
// optional; the default window is the last 7 UTC days.
type EmailMetricsRequest struct {
	// StartDate and EndDate are UTC days, YYYY-MM-DD, inclusive.
	StartDate string
	EndDate   string
	// Dimensions is a comma-separated list of period, domain and campaign
	// ("broadcast" is accepted for campaign). Empty gives one total row.
	Dimensions string
	// DomainId narrows to these domains (comma-separated ids).
	DomainId string
	// CampaignId narrows to these campaigns (comma-separated ids).
	CampaignId string
}

// EmailMetricsRow is one row of counters. Period, DomainId and CampaignId are
// set only for the dimensions asked for.
type EmailMetricsRow struct {
	// Period is the UTC day, YYYY-MM-DD.
	Period string `json:"period,omitempty"`
	// DomainId is nil for mail with no domain, or when not split by domain.
	DomainId *string `json:"domain_id,omitempty"`
	// CampaignId is nil for one-off mail, or when not split by campaign.
	CampaignId      *string `json:"campaign_id,omitempty"`
	Sent            int     `json:"sent"`
	Delivered       int     `json:"delivered"`
	DeliveryDelayed int     `json:"delivery_delayed"`
	Opened          int     `json:"opened"`
	Clicked         int     `json:"clicked"`
	Bounced         int     `json:"bounced"`
	Complained      int     `json:"complained"`
	Failed          int     `json:"failed"`
}

// EmailMetrics answers Emails.Metrics.
type EmailMetrics struct {
	// Object is "list".
	Object     string            `json:"object"`
	StartDate  string            `json:"start_date"`
	EndDate    string            `json:"end_date"`
	Dimensions []string          `json:"dimensions"`
	Data       []EmailMetricsRow `json:"data"`
}

// EmailShare is a public, read-only link to one sent email.
type EmailShare struct {
	// Object is "email_share".
	Object  string `json:"object"`
	EmailId string `json:"email_id"`
	// Url is returned only here; only a hash of its token is stored.
	Url string `json:"url"`
	// ExpiresAt is 48 hours after creation.
	ExpiresAt string `json:"expires_at"`
}

// Metrics counts what happened to the account's email in a window of UTC
// days, optionally split by day, domain and campaign; params may be nil.
// GET /emails/metrics
func (s *EmailsService) Metrics(params *EmailMetricsRequest) (*EmailMetrics, error) {
	return s.MetricsWithContext(context.Background(), params)
}

// MetricsWithContext counts what happened to the account's email.
// GET /emails/metrics
func (s *EmailsService) MetricsWithContext(ctx context.Context, params *EmailMetricsRequest) (*EmailMetrics, error) {
	q := url.Values{}
	if params != nil {
		for k, v := range map[string]string{
			"start_date": params.StartDate, "end_date": params.EndDate, "dimensions": params.Dimensions,
			"domain_id": params.DomainId, "campaign_id": params.CampaignId,
		} {
			if v != "" {
				q.Set(k, v)
			}
		}
	}
	path := "/emails/metrics"
	if enc := q.Encode(); enc != "" {
		path += "?" + enc
	}
	return request[EmailMetrics](ctx, s.client, http.MethodGet, path, nil, nil)
}

// Share creates the public, read-only link to one sent email, valid 48 hours.
// A new link revokes the previous one. Needs a full-access key.
// POST /emails/:id/share
func (s *EmailsService) Share(id string) (*EmailShare, error) {
	return s.ShareWithContext(context.Background(), id)
}

// ShareWithContext creates a share link. POST /emails/:id/share
func (s *EmailsService) ShareWithContext(ctx context.Context, id string) (*EmailShare, error) {
	return request[EmailShare](ctx, s.client, http.MethodPost, "/emails/"+esc(id)+"/share", nil, nil)
}
