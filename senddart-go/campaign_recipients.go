package senddart

import (
	"context"
	"net/http"
	"net/url"
	"strconv"
)

// Recipient outcomes accepted by ListCampaignRecipientsRequest.Type.
const (
	CampaignRecipientDelivered  = "delivered"
	CampaignRecipientOpened     = "opened"
	CampaignRecipientClicked    = "clicked"
	CampaignRecipientBounced    = "bounced"
	CampaignRecipientComplained = "complained"
	CampaignRecipientFailed     = "failed"
	CampaignRecipientSuppressed = "suppressed"
)

// CampaignRecipient is one person a campaign went to.
type CampaignRecipient struct {
	// Object is "campaign_recipient".
	Object string `json:"object"`
	// Id is the row id; pass the last one as After for the next page.
	Id    string `json:"id"`
	Email string `json:"email"`
	// ContactId is empty when the recipient is not a contact.
	ContactId  string `json:"contact_id"`
	Status     string `json:"status"`
	SentAt     string `json:"sent_at"`
	OpenedAt   string `json:"opened_at"`
	ClickedAt  string `json:"clicked_at"`
	OpenCount  int    `json:"open_count"`
	ClickCount int    `json:"click_count"`
}

// CampaignLink is a tracked link with its click total.
type CampaignLink struct {
	// Object is "campaign_link".
	Object string `json:"object"`
	Url    string `json:"url"`
	Clicks int    `json:"clicks"`
}

// ListCampaignRecipientsRequest filters GET /campaigns/:id/recipients.
type ListCampaignRecipientsRequest struct {
	// Type keeps only one outcome (the CampaignRecipient* constants).
	Type string
	// Limit is 1-100 (default 20).
	Limit int
	// After is the Id of the last recipient of the previous page.
	After string
}

// Recipients lists one page of the people a campaign went to, oldest first;
// params may be nil. Needs marketing analytics on billing-v2 plans.
// GET /campaigns/:id/recipients
func (s *CampaignsService) Recipients(id string, params *ListCampaignRecipientsRequest) (*ListResponse[CampaignRecipient], error) {
	return s.RecipientsWithContext(context.Background(), id, params)
}

// RecipientsWithContext lists a campaign's recipients.
// GET /campaigns/:id/recipients
func (s *CampaignsService) RecipientsWithContext(ctx context.Context, id string, params *ListCampaignRecipientsRequest) (*ListResponse[CampaignRecipient], error) {
	q := url.Values{}
	if params != nil {
		if params.Type != "" {
			q.Set("type", params.Type)
		}
		if params.Limit > 0 {
			q.Set("limit", strconv.Itoa(params.Limit))
		}
		if params.After != "" {
			q.Set("after", params.After)
		}
	}
	path := "/campaigns/" + esc(id) + "/recipients"
	if enc := q.Encode(); enc != "" {
		path += "?" + enc
	}
	return request[ListResponse[CampaignRecipient]](ctx, s.client, http.MethodGet, path, nil, nil)
}

// ClickedLinks lists a campaign's tracked links with their click totals,
// most-clicked first (the server's default of 50 links; see
// ClickedLinksWithLimit). GET /campaigns/:id/clicked-links
func (s *CampaignsService) ClickedLinks(id string) (*ListResponse[CampaignLink], error) {
	return s.ClickedLinksWithLimit(context.Background(), id, 0)
}

// ClickedLinksWithContext lists a campaign's clicked links.
// GET /campaigns/:id/clicked-links
func (s *CampaignsService) ClickedLinksWithContext(ctx context.Context, id string) (*ListResponse[CampaignLink], error) {
	return s.ClickedLinksWithLimit(ctx, id, 0)
}

// ClickedLinksWithLimit lists up to limit (1-100) links; 0 uses the server
// default of 50. GET /campaigns/:id/clicked-links?limit=
func (s *CampaignsService) ClickedLinksWithLimit(ctx context.Context, id string, limit int) (*ListResponse[CampaignLink], error) {
	path := "/campaigns/" + esc(id) + "/clicked-links"
	if limit > 0 {
		path += "?limit=" + strconv.Itoa(limit)
	}
	return request[ListResponse[CampaignLink]](ctx, s.client, http.MethodGet, path, nil, nil)
}
