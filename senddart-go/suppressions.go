package senddart

import (
	"context"
	"net/http"
	"net/url"
	"strconv"
)

// Suppression origins (Suppression.Origin, ListSuppressionsRequest.Origin).
const (
	SuppressionOriginBounce      = "bounce"
	SuppressionOriginComplaint   = "complaint"
	SuppressionOriginManual      = "manual"
	SuppressionOriginUnsubscribe = "unsubscribe"
)

// Reasons an address is listed in BatchAddSuppressionsResponse.Skipped.
const (
	SuppressionSkippedInvalid       = "invalid"
	SuppressionSkippedDuplicate     = "duplicate"
	SuppressionSkippedAlreadyListed = "already_listed"
)

// SuppressionBatchMax is the most entries one batch add or remove accepts.
const SuppressionBatchMax = 1000

// Suppression is an address the account will not send to.
type Suppression struct {
	// Object is "suppression".
	Object string `json:"object"`
	// Id is a string-encoded integer.
	Id    string `json:"id"`
	Email string `json:"email"`
	// Origin is one of the SuppressionOrigin* constants.
	Origin string `json:"origin"`
	// Domain is the sending domain the row applies to; empty for an
	// account-wide suppression.
	Domain    string `json:"domain"`
	CreatedAt string `json:"created_at"`
}

// SuppressionRemovedResponse answers Suppressions.Remove.
type SuppressionRemovedResponse struct {
	Object  string `json:"object"`
	Id      string `json:"id"`
	Email   string `json:"email"`
	Deleted bool   `json:"deleted"`
}

// CreateSuppressionRequest is the payload for POST /suppressions.
type CreateSuppressionRequest struct {
	Email string `json:"email"`
}

// ListSuppressionsRequest filters GET /suppressions (newest first).
type ListSuppressionsRequest struct {
	Limit int
	// After and Before are suppression ids (cursors).
	After  string
	Before string
	// Origin is one of the SuppressionOrigin* constants.
	Origin string
	// Search matches the address.
	Search string
	// CreatedAfter and CreatedBefore are ISO 8601 date-times.
	CreatedAfter  string
	CreatedBefore string
}

// BatchAddSuppressionsRequest adds up to SuppressionBatchMax addresses.
type BatchAddSuppressionsRequest struct {
	Emails []string `json:"emails"`
}

// SkippedSuppression is an address a batch add did not write, and why.
type SkippedSuppression struct {
	Email string `json:"email"`
	// Reason is one of the SuppressionSkipped* constants.
	Reason string `json:"reason"`
}

// BatchAddSuppressionsResponse lists the rows added and the addresses skipped.
type BatchAddSuppressionsResponse struct {
	Object  string               `json:"object"`
	Data    []Suppression        `json:"data"`
	Skipped []SkippedSuppression `json:"skipped"`
}

// BatchRemoveSuppressionsRequest removes suppressions by id and/or address
// (at most SuppressionBatchMax entries in all). An address removes every row
// for it.
type BatchRemoveSuppressionsRequest struct {
	Ids    []string `json:"ids,omitempty"`
	Emails []string `json:"emails,omitempty"`
}

// BatchRemoveSuppressionsResponse lists the rows removed.
type BatchRemoveSuppressionsResponse struct {
	Object string        `json:"object"`
	Data   []Suppression `json:"data"`
}

// SuppressionsService handles the /suppressions endpoints.
type SuppressionsService struct {
	client *Client
}

// Create adds one address (origin "manual"). Adding an address that is
// already listed answers the existing row (200 instead of 201).
// POST /suppressions
func (s *SuppressionsService) Create(params *CreateSuppressionRequest) (*Suppression, error) {
	return s.CreateWithContext(context.Background(), params)
}

// CreateWithContext adds one address. POST /suppressions
func (s *SuppressionsService) CreateWithContext(ctx context.Context, params *CreateSuppressionRequest) (*Suppression, error) {
	return request[Suppression](ctx, s.client, http.MethodPost, "/suppressions", params, nil)
}

// List lists the suppression list, newest first; params may be nil.
// GET /suppressions
func (s *SuppressionsService) List(params *ListSuppressionsRequest) (*ListResponse[Suppression], error) {
	return s.ListWithContext(context.Background(), params)
}

// ListWithContext lists suppressions. GET /suppressions
func (s *SuppressionsService) ListWithContext(ctx context.Context, params *ListSuppressionsRequest) (*ListResponse[Suppression], error) {
	q := url.Values{}
	if params != nil {
		if params.Limit > 0 {
			q.Set("limit", strconv.Itoa(params.Limit))
		}
		for k, v := range map[string]string{
			"after": params.After, "before": params.Before, "origin": params.Origin, "search": params.Search,
			"created_after": params.CreatedAfter, "created_before": params.CreatedBefore,
		} {
			if v != "" {
				q.Set(k, v)
			}
		}
	}
	path := "/suppressions"
	if enc := q.Encode(); enc != "" {
		path += "?" + enc
	}
	return request[ListResponse[Suppression]](ctx, s.client, http.MethodGet, path, nil, nil)
}

// Get retrieves a suppression by its id or by address (the account-wide row
// first). GET /suppressions/:id_or_email
func (s *SuppressionsService) Get(idOrEmail string) (*Suppression, error) {
	return s.GetWithContext(context.Background(), idOrEmail)
}

// GetWithContext retrieves a suppression. GET /suppressions/:id_or_email
func (s *SuppressionsService) GetWithContext(ctx context.Context, idOrEmail string) (*Suppression, error) {
	return request[Suppression](ctx, s.client, http.MethodGet, "/suppressions/"+esc(idOrEmail), nil, nil)
}

// Remove removes a suppression; by address it removes every row for that
// address. DELETE /suppressions/:id_or_email
func (s *SuppressionsService) Remove(idOrEmail string) (*SuppressionRemovedResponse, error) {
	return s.RemoveWithContext(context.Background(), idOrEmail)
}

// RemoveWithContext removes a suppression. DELETE /suppressions/:id_or_email
func (s *SuppressionsService) RemoveWithContext(ctx context.Context, idOrEmail string) (*SuppressionRemovedResponse, error) {
	return request[SuppressionRemovedResponse](ctx, s.client, http.MethodDelete, "/suppressions/"+esc(idOrEmail), nil, nil)
}

// BatchAdd adds up to SuppressionBatchMax addresses (origin "manual").
// POST /suppressions/batch/add
func (s *SuppressionsService) BatchAdd(params *BatchAddSuppressionsRequest) (*BatchAddSuppressionsResponse, error) {
	return s.BatchAddWithContext(context.Background(), params)
}

// BatchAddWithContext adds addresses in bulk. POST /suppressions/batch/add
func (s *SuppressionsService) BatchAddWithContext(ctx context.Context, params *BatchAddSuppressionsRequest) (*BatchAddSuppressionsResponse, error) {
	return request[BatchAddSuppressionsResponse](ctx, s.client, http.MethodPost, "/suppressions/batch/add", params, nil)
}

// BatchRemove removes up to SuppressionBatchMax suppressions by id or address.
// POST /suppressions/batch/remove
func (s *SuppressionsService) BatchRemove(params *BatchRemoveSuppressionsRequest) (*BatchRemoveSuppressionsResponse, error) {
	return s.BatchRemoveWithContext(context.Background(), params)
}

// BatchRemoveWithContext removes suppressions in bulk. POST /suppressions/batch/remove
func (s *SuppressionsService) BatchRemoveWithContext(ctx context.Context, params *BatchRemoveSuppressionsRequest) (*BatchRemoveSuppressionsResponse, error) {
	return request[BatchRemoveSuppressionsResponse](ctx, s.client, http.MethodPost, "/suppressions/batch/remove", params, nil)
}
