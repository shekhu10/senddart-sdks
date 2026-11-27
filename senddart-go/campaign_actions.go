package senddart

import (
	"context"
	"net/http"
)

// NamedObjectRef is the slim acknowledgement { object, id, name } returned
// when a call creates a new resource from an existing one — e.g.
// Campaigns.Duplicate ("campaign") and Campaigns.SaveAsTemplate ("template").
type NamedObjectRef struct {
	Object string `json:"object"`
	Id     string `json:"id"`
	Name   string `json:"name"`
}

// CampaignTestRequest is the payload for Campaigns.Test.
type CampaignTestRequest struct {
	// To is 1-5 recipient addresses.
	To []string `json:"to"`
}

// CampaignTestSend is the result of Campaigns.Test: the id of the ordinary
// email that carried the test, and the addresses it went to.
type CampaignTestSend struct {
	Object string   `json:"object"`
	Id     string   `json:"id"`
	To     []string `json:"to"`
}

// CampaignContinueResult is the result of Campaigns.ContinueSending.
type CampaignContinueResult struct {
	Id string `json:"id"`
	// Status is "queued".
	Status string `json:"status"`
	// Remaining is how many unsent recipients were queued.
	Remaining int `json:"remaining"`
}

// CampaignBouncedContacts is the review step of removing a campaign's bounced
// recipients from its audience (GET /campaigns/:id/bounced-contacts).
type CampaignBouncedContacts struct {
	Count int `json:"count"`
	// Sample is up to 25 of the bounced addresses.
	Sample []string `json:"sample"`
	// Version fingerprints the list (64 hex characters); pass it to
	// Campaigns.RemoveBouncedContacts.
	Version string `json:"version"`
}

// CampaignBouncedContactsRemoved is the result of
// Campaigns.RemoveBouncedContacts.
type CampaignBouncedContactsRemoved struct {
	Removed int `json:"removed"`
}

// CampaignBatch is one manual send batch of a campaign.
type CampaignBatch struct {
	Id             string `json:"id"`
	RequestedCount int    `json:"requested_count"`
	SelectedCount  int    `json:"selected_count"`
	CreatedAt      string `json:"created_at"`
	AttemptedCount int    `json:"attempted_count"`
	SentCount      int    `json:"sent_count"`
	FailedCount    int    `json:"failed_count"`
}

// CampaignBatches is the send-batch overview from GET /campaigns/:id/batches.
// It is not a paginated list: Data is the newest 100 batches, newest first.
type CampaignBatches struct {
	// RemainingCount is how many audience members have not been sent to yet.
	RemainingCount int `json:"remaining_count"`
	// CurrentBatchId is the batch in flight; nil when none.
	CurrentBatchId *string `json:"current_batch_id"`
	// CanSend reports whether another batch can be sent now.
	CanSend bool `json:"can_send"`
	// HistoryComplete is false for older campaigns whose per-recipient send
	// history was not recorded.
	HistoryComplete bool            `json:"history_complete"`
	InProgress      bool            `json:"in_progress"`
	Data            []CampaignBatch `json:"data"`
}

// CampaignFollowupRequest is the payload for Campaigns.CreateFollowup: a
// follow-up sent DelayDays+DelayHours after the campaign email to recipients
// matching Condition. Every field except Subject and AutoFollowup is required,
// and DelayDays/DelayHours are always sent (0 is a valid value).
type CampaignFollowupRequest struct {
	// Condition is "delivered" | "opened" | "clicked" | "replied".
	Condition string `json:"condition"`
	// DelayDays is 0-7.
	DelayDays int `json:"delay_days"`
	// DelayHours is 0-23.
	DelayHours int `json:"delay_hours"`
	// Html is the follow-up body (required).
	Html string `json:"html"`
	// Subject is optional; empty reuses the campaign's subject.
	Subject string `json:"subject,omitempty"`
	// AutoFollowup keeps the follow-up active for recipients who qualify
	// later, instead of a one-time send.
	AutoFollowup bool `json:"auto_followup,omitempty"`
}

// UpdateCampaignFollowupRequest is the payload for Campaigns.UpdateFollowup.
// The update is a full replacement validated exactly like create, so send
// every required field again.
type UpdateCampaignFollowupRequest struct {
	CampaignFollowupRequest
	// ResendPreviouslySent also re-sends to recipients who already received
	// an earlier version of this follow-up.
	ResendPreviouslySent bool `json:"resend_previously_sent,omitempty"`
}

// CampaignFollowupWriteResult is the result of creating or updating a
// follow-up.
type CampaignFollowupWriteResult struct {
	// Object is "campaign_followup".
	Object string `json:"object"`
	Id     string `json:"id"`
	// Recipients is how many recipients the follow-up was scheduled for.
	Recipients int `json:"recipients"`
}

// CampaignFollowupCanceled is the result of Campaigns.RemoveFollowup. The
// follow-up is canceled, not hard-deleted.
type CampaignFollowupCanceled struct {
	// Object is "campaign_followup".
	Object   string `json:"object"`
	Id       string `json:"id"`
	Canceled bool   `json:"canceled"`
}

// CampaignFollowupDeliveryCounts tallies a follow-up's deliveries by state.
type CampaignFollowupDeliveryCounts struct {
	Pending  int `json:"pending"`
	Sending  int `json:"sending"`
	Sent     int `json:"sent"`
	Failed   int `json:"failed"`
	Canceled int `json:"canceled"`
}

// Duplicate copies a campaign (in any status) into a new draft; follow-up
// rules are copied too. POST /campaigns/:id/duplicate
func (s *CampaignsService) Duplicate(id string) (*NamedObjectRef, error) {
	return s.DuplicateWithContext(context.Background(), id)
}

// DuplicateWithContext copies a campaign into a new draft.
// POST /campaigns/:id/duplicate
func (s *CampaignsService) DuplicateWithContext(ctx context.Context, id string) (*NamedObjectRef, error) {
	return request[NamedObjectRef](ctx, s.client, http.MethodPost, "/campaigns/"+esc(id)+"/duplicate", nil, nil)
}

// Test sends the campaign's saved content as one ordinary email to 1-5
// addresses (send scope). The subject is prefixed "[Test] ", merge tags render
// sample/fallback values, and the campaign's status does not change.
// POST /campaigns/:id/test
func (s *CampaignsService) Test(id string, params *CampaignTestRequest) (*CampaignTestSend, error) {
	return s.TestWithOptions(context.Background(), id, params, nil)
}

// TestWithContext sends a test of the campaign. POST /campaigns/:id/test
func (s *CampaignsService) TestWithContext(ctx context.Context, id string, params *CampaignTestRequest) (*CampaignTestSend, error) {
	return s.TestWithOptions(ctx, id, params, nil)
}

// TestWithOptions sends a test of the campaign with per-request options: an
// IdempotencyKey (1-255 characters) makes a repeated call replay the first
// result instead of sending again. POST /campaigns/:id/test
func (s *CampaignsService) TestWithOptions(ctx context.Context, id string, params *CampaignTestRequest, opts *RequestOptions) (*CampaignTestSend, error) {
	return request[CampaignTestSend](ctx, s.client, http.MethodPost, "/campaigns/"+esc(id)+"/test", params, opts)
}

// SaveAsTemplate saves the campaign's content as a new DRAFT template; the
// campaign is unchanged. A campaign with no content is a 422
// validation_error. POST /campaigns/:id/template
func (s *CampaignsService) SaveAsTemplate(id string) (*NamedObjectRef, error) {
	return s.SaveAsTemplateWithContext(context.Background(), id)
}

// SaveAsTemplateWithContext saves the campaign's content as a new draft
// template. POST /campaigns/:id/template
func (s *CampaignsService) SaveAsTemplateWithContext(ctx context.Context, id string) (*NamedObjectRef, error) {
	return request[NamedObjectRef](ctx, s.client, http.MethodPost, "/campaigns/"+esc(id)+"/template", nil, nil)
}

// ContinueSending resumes a campaign that was paused (by a reputation or
// plan-limit pause) after the server re-checks it (send scope). A campaign
// that is not paused, changed meanwhile or has nobody left is a 409
// validation_error; quota, plan-limit and reputation gates answer with their
// usual names. POST /campaigns/:id/continue
func (s *CampaignsService) ContinueSending(id string) (*CampaignContinueResult, error) {
	return s.ContinueSendingWithContext(context.Background(), id)
}

// ContinueSendingWithContext resumes a paused campaign.
// POST /campaigns/:id/continue
func (s *CampaignsService) ContinueSendingWithContext(ctx context.Context, id string) (*CampaignContinueResult, error) {
	return s.ContinueSendingWithOptions(ctx, id, nil)
}

// ContinueSendingWithOptions resumes a paused campaign with per-request
// options: an IdempotencyKey (1-255 characters) makes a repeat with the same
// key return the first answer instead of resuming again.
// POST /campaigns/:id/continue
func (s *CampaignsService) ContinueSendingWithOptions(ctx context.Context, id string, opts *RequestOptions) (*CampaignContinueResult, error) {
	return request[CampaignContinueResult](ctx, s.client, http.MethodPost, "/campaigns/"+esc(id)+"/continue", nil, opts)
}

// BouncedContacts lists the campaign's bounced recipients still in its
// audience — the review step before RemoveBouncedContacts.
// GET /campaigns/:id/bounced-contacts
func (s *CampaignsService) BouncedContacts(id string) (*CampaignBouncedContacts, error) {
	return s.BouncedContactsWithContext(context.Background(), id)
}

// BouncedContactsWithContext lists the campaign's bounced recipients.
// GET /campaigns/:id/bounced-contacts
func (s *CampaignsService) BouncedContactsWithContext(ctx context.Context, id string) (*CampaignBouncedContacts, error) {
	return request[CampaignBouncedContacts](ctx, s.client, http.MethodGet, "/campaigns/"+esc(id)+"/bounced-contacts", nil, nil)
}

// RemoveBouncedContacts removes the reviewed bounced recipients from the
// campaign's audience. version is CampaignBouncedContacts.Version; if the list
// changed since, the API answers 409 validation_error — fetch it again.
// POST /campaigns/:id/bounced-contacts
func (s *CampaignsService) RemoveBouncedContacts(id, version string) (*CampaignBouncedContactsRemoved, error) {
	return s.RemoveBouncedContactsWithContext(context.Background(), id, version)
}

// RemoveBouncedContactsWithContext removes the reviewed bounced recipients.
// POST /campaigns/:id/bounced-contacts
func (s *CampaignsService) RemoveBouncedContactsWithContext(ctx context.Context, id, version string) (*CampaignBouncedContactsRemoved, error) {
	body := map[string]string{"version": version}
	return request[CampaignBouncedContactsRemoved](ctx, s.client, http.MethodPost, "/campaigns/"+esc(id)+"/bounced-contacts", body, nil)
}

// Batches returns the campaign's manual send batches (newest 100) and how
// many recipients remain. GET /campaigns/:id/batches
func (s *CampaignsService) Batches(id string) (*CampaignBatches, error) {
	return s.BatchesWithContext(context.Background(), id)
}

// BatchesWithContext returns the campaign's send batches.
// GET /campaigns/:id/batches
func (s *CampaignsService) BatchesWithContext(ctx context.Context, id string) (*CampaignBatches, error) {
	return request[CampaignBatches](ctx, s.client, http.MethodGet, "/campaigns/"+esc(id)+"/batches", nil, nil)
}

// CreateFollowup adds a follow-up to a campaign that is sending or sent
// (write + send scope). At most 5 follow-ups can be active; a sixth is a 422.
// POST /campaigns/:id/followups
func (s *CampaignsService) CreateFollowup(id string, params *CampaignFollowupRequest) (*CampaignFollowupWriteResult, error) {
	return s.CreateFollowupWithContext(context.Background(), id, params)
}

// CreateFollowupWithContext adds a follow-up to a campaign.
// POST /campaigns/:id/followups
func (s *CampaignsService) CreateFollowupWithContext(ctx context.Context, id string, params *CampaignFollowupRequest) (*CampaignFollowupWriteResult, error) {
	return s.CreateFollowupWithOptions(ctx, id, params, nil)
}

// CreateFollowupWithOptions adds a follow-up with per-request options: an
// IdempotencyKey (1-255 characters) makes a repeat with the same key and body
// return the first answer instead of adding a second follow-up to the same
// people. POST /campaigns/:id/followups
func (s *CampaignsService) CreateFollowupWithOptions(ctx context.Context, id string, params *CampaignFollowupRequest, opts *RequestOptions) (*CampaignFollowupWriteResult, error) {
	return request[CampaignFollowupWriteResult](ctx, s.client, http.MethodPost, "/campaigns/"+esc(id)+"/followups", params, opts)
}

// GetFollowup retrieves one follow-up of a campaign. Only follow-ups created
// with CreateFollowup (CampaignFollowup.Mode "manual" or "auto") can be
// addressed here, in UpdateFollowup and in RemoveFollowup; one created inline
// with the campaign (Mode "legacy") answers 404 not_found.
// GET /campaigns/:id/followups/:followupId
func (s *CampaignsService) GetFollowup(id, followupId string) (*CampaignFollowup, error) {
	return s.GetFollowupWithContext(context.Background(), id, followupId)
}

// GetFollowupWithContext retrieves one follow-up of a campaign.
// GET /campaigns/:id/followups/:followupId
func (s *CampaignsService) GetFollowupWithContext(ctx context.Context, id, followupId string) (*CampaignFollowup, error) {
	return request[CampaignFollowup](ctx, s.client, http.MethodGet, "/campaigns/"+esc(id)+"/followups/"+esc(followupId), nil, nil)
}

// UpdateFollowup replaces a follow-up (write + send scope). Send the full
// payload again — it is validated exactly like CreateFollowup.
// PATCH /campaigns/:id/followups/:followupId
func (s *CampaignsService) UpdateFollowup(id, followupId string, params *UpdateCampaignFollowupRequest) (*CampaignFollowupWriteResult, error) {
	return s.UpdateFollowupWithContext(context.Background(), id, followupId, params)
}

// UpdateFollowupWithContext replaces a follow-up.
// PATCH /campaigns/:id/followups/:followupId
func (s *CampaignsService) UpdateFollowupWithContext(ctx context.Context, id, followupId string, params *UpdateCampaignFollowupRequest) (*CampaignFollowupWriteResult, error) {
	return request[CampaignFollowupWriteResult](ctx, s.client, http.MethodPatch, "/campaigns/"+esc(id)+"/followups/"+esc(followupId), params, nil)
}

// RemoveFollowup cancels a follow-up; unsent deliveries are canceled, and the
// result is { object, id, canceled: true } rather than a deletion.
// DELETE /campaigns/:id/followups/:followupId
func (s *CampaignsService) RemoveFollowup(id, followupId string) (*CampaignFollowupCanceled, error) {
	return s.RemoveFollowupWithContext(context.Background(), id, followupId)
}

// RemoveFollowupWithContext cancels a follow-up.
// DELETE /campaigns/:id/followups/:followupId
func (s *CampaignsService) RemoveFollowupWithContext(ctx context.Context, id, followupId string) (*CampaignFollowupCanceled, error) {
	return request[CampaignFollowupCanceled](ctx, s.client, http.MethodDelete, "/campaigns/"+esc(id)+"/followups/"+esc(followupId), nil, nil)
}

// CampaignFollowupRetried is the result of Campaigns.RetryFollowup.
type CampaignFollowupRetried struct {
	// Object is "campaign_followup".
	Object string `json:"object"`
	Id     string `json:"id"`
	// Status is the follow-up's new status: "scheduled", or "active" for an
	// automatic one.
	Status string `json:"status"`
}

// RetryFollowup sends a "failed" follow-up again, once the cause of its failure is
// fixed, to the recipients it has not reached (nobody gets it twice). Works
// for inline and managed follow-ups; write + send scope. A 409
// validation_error when it is not failed, nothing is left, or the campaign
// can no longer send follow-ups; 422 when the From domain is not verified or
// it needs opens with open tracking off. It takes no idempotency key: after a
// timeout, check Get before calling again.
// POST /campaigns/:id/followups/:followupId/retry
func (s *CampaignsService) RetryFollowup(id, followupId string) (*CampaignFollowupRetried, error) {
	return s.RetryFollowupWithContext(context.Background(), id, followupId)
}

// RetryFollowupWithContext sends a failed follow-up again.
// POST /campaigns/:id/followups/:followupId/retry
func (s *CampaignsService) RetryFollowupWithContext(ctx context.Context, id, followupId string) (*CampaignFollowupRetried, error) {
	return request[CampaignFollowupRetried](ctx, s.client, http.MethodPost, "/campaigns/"+esc(id)+"/followups/"+esc(followupId)+"/retry", nil, nil)
}
