package senddart

import (
	"context"
	"encoding/json"
	"net/http"
)

// Draft modes (InboxDraft.Mode, CreateInboxDraftRequest.Mode).
const (
	InboxDraftCompose  = "compose"
	InboxDraftReply    = "reply"
	InboxDraftReplyAll = "reply_all"
	InboxDraftForward  = "forward"
)

// InboxDraftAttachment is a file saved on a draft.
type InboxDraftAttachment struct {
	Id          string `json:"id"`
	Filename    string `json:"filename"`
	ContentType string `json:"content_type"`
	Size        int    `json:"size"`
}

// InboxDraftAttachmentInput is a file to save on a new draft. Drafts take
// base64 Content, not a Path.
type InboxDraftAttachmentInput struct {
	Filename string `json:"filename"`
	// Content is the base64-encoded file content.
	Content     string `json:"content"`
	ContentType string `json:"content_type,omitempty"`
}

// InboxDraft is an unsent message of an inbox.
type InboxDraft struct {
	// Object is "inbox_draft".
	Object  string `json:"object"`
	Id      string `json:"id"`
	InboxId string `json:"inbox_id"`
	// Mode is one of the InboxDraft* constants.
	Mode string `json:"mode"`
	// ThreadId and ReplyToId are empty for a new message (compose).
	ThreadId    string                 `json:"thread_id"`
	ReplyToId   string                 `json:"reply_to_id"`
	To          []string               `json:"to"`
	Cc          []string               `json:"cc"`
	Bcc         []string               `json:"bcc"`
	Subject     string                 `json:"subject"`
	Html        string                 `json:"html"`
	Text        string                 `json:"text"`
	Attachments []InboxDraftAttachment `json:"attachments"`
	// Author is who wrote the draft.
	Author    string `json:"author"`
	UpdatedAt string `json:"updated_at"`
}

// CreateInboxDraftRequest is the payload for POST /inboxes/:id/drafts. Every
// mode but compose answers EmailId, a message of one of the inbox's threads; a
// message has at most one open answer, and asking again returns that draft.
type CreateInboxDraftRequest struct {
	// Mode is compose (default), reply, reply_all or forward.
	Mode    string   `json:"mode,omitempty"`
	EmailId string   `json:"email_id,omitempty"`
	To      []string `json:"to,omitempty"`
	Cc      []string `json:"cc,omitempty"`
	Bcc     []string `json:"bcc,omitempty"`
	Subject string   `json:"subject,omitempty"`
	Html    string   `json:"html,omitempty"`
	Text    string   `json:"text,omitempty"`
	// Attachments are at most 20 files.
	Attachments []InboxDraftAttachmentInput `json:"attachments,omitempty"`
}

// ListInboxDraftsRequest pages GET /inboxes/:id/drafts; nil returns every
// draft.
type ListInboxDraftsRequest struct {
	Limit  int
	After  string
	Before string
}

// UpdateInboxDraftRequest is the payload for PATCH /inboxes/:id/drafts/:draft_id.
// Only the fields that are set are changed. Recipients are checked when the
// draft is sent.
type UpdateInboxDraftRequest struct {
	// To, Cc and Bcc replace that recipient list. Nil leaves it as it is; a
	// non-nil empty slice ([]string{}) removes every address from it.
	To  []string `json:"to,omitempty"`
	Cc  []string `json:"cc,omitempty"`
	Bcc []string `json:"bcc,omitempty"`
	// Subject, Html and Text replace that text. An empty string leaves it as
	// it is; to blank it, set the matching Clear field below.
	Subject string `json:"subject,omitempty"`
	Html    string `json:"html,omitempty"`
	Text    string `json:"text,omitempty"`
	// ClearSubject, ClearHtml and ClearText blank the field (it is sent as
	// ""). Each is ignored when its field carries a value.
	ClearSubject bool `json:"-"`
	ClearHtml    bool `json:"-"`
	ClearText    bool `json:"-"`
}

// MarshalJSON sends only what is set: a non-nil empty To, Cc or Bcc as [] so
// it can clear the list, and a text field flagged by its Clear field as "".
func (r UpdateInboxDraftRequest) MarshalJSON() ([]byte, error) {
	body := map[string]any{}
	if r.To != nil {
		body["to"] = r.To
	}
	if r.Cc != nil {
		body["cc"] = r.Cc
	}
	if r.Bcc != nil {
		body["bcc"] = r.Bcc
	}
	if r.Subject != "" || r.ClearSubject {
		body["subject"] = r.Subject
	}
	if r.Html != "" || r.ClearHtml {
		body["html"] = r.Html
	}
	if r.Text != "" || r.ClearText {
		body["text"] = r.Text
	}
	return json.Marshal(body)
}

// InboxDraftsService handles /inboxes/:id/drafts — client.Inboxes.Drafts.
type InboxDraftsService struct {
	client *Client
}

func draftPath(inboxId, draftId string) string {
	return inboxPath(inboxId) + "/drafts/" + esc(draftId)
}

// Create opens a draft (201). POST /inboxes/:id/drafts
func (s *InboxDraftsService) Create(inboxId string, params *CreateInboxDraftRequest) (*InboxDraft, error) {
	return s.CreateWithContext(context.Background(), inboxId, params)
}

// CreateWithContext opens a draft. POST /inboxes/:id/drafts
func (s *InboxDraftsService) CreateWithContext(ctx context.Context, inboxId string, params *CreateInboxDraftRequest) (*InboxDraft, error) {
	if params == nil {
		params = &CreateInboxDraftRequest{}
	}
	return request[InboxDraft](ctx, s.client, http.MethodPost, inboxPath(inboxId)+"/drafts", params, nil)
}

// List lists the inbox's drafts, most recently edited first; params may be
// nil. GET /inboxes/:id/drafts
func (s *InboxDraftsService) List(inboxId string, params *ListInboxDraftsRequest) (*ListResponse[InboxDraft], error) {
	return s.ListWithContext(context.Background(), inboxId, params)
}

// ListWithContext lists drafts. GET /inboxes/:id/drafts
func (s *InboxDraftsService) ListWithContext(ctx context.Context, inboxId string, params *ListInboxDraftsRequest) (*ListResponse[InboxDraft], error) {
	path := inboxPath(inboxId) + "/drafts"
	if params != nil {
		path = pagePath(path, params.Limit, params.After, params.Before)
	}
	return request[ListResponse[InboxDraft]](ctx, s.client, http.MethodGet, path, nil, nil)
}

// Get retrieves a draft. GET /inboxes/:id/drafts/:draft_id
func (s *InboxDraftsService) Get(inboxId, draftId string) (*InboxDraft, error) {
	return s.GetWithContext(context.Background(), inboxId, draftId)
}

// GetWithContext retrieves a draft. GET /inboxes/:id/drafts/:draft_id
func (s *InboxDraftsService) GetWithContext(ctx context.Context, inboxId, draftId string) (*InboxDraft, error) {
	return request[InboxDraft](ctx, s.client, http.MethodGet, draftPath(inboxId, draftId), nil, nil)
}

// Update edits a draft. PATCH /inboxes/:id/drafts/:draft_id
func (s *InboxDraftsService) Update(inboxId, draftId string, params *UpdateInboxDraftRequest) (*InboxDraft, error) {
	return s.UpdateWithContext(context.Background(), inboxId, draftId, params)
}

// UpdateWithContext edits a draft. PATCH /inboxes/:id/drafts/:draft_id
func (s *InboxDraftsService) UpdateWithContext(ctx context.Context, inboxId, draftId string, params *UpdateInboxDraftRequest) (*InboxDraft, error) {
	return request[InboxDraft](ctx, s.client, http.MethodPatch, draftPath(inboxId, draftId), params, nil)
}

// Remove discards a draft. DELETE /inboxes/:id/drafts/:draft_id
func (s *InboxDraftsService) Remove(inboxId, draftId string) (*InboxRemovedResponse, error) {
	return s.RemoveWithContext(context.Background(), inboxId, draftId)
}

// RemoveWithContext discards a draft. DELETE /inboxes/:id/drafts/:draft_id
func (s *InboxDraftsService) RemoveWithContext(ctx context.Context, inboxId, draftId string) (*InboxRemovedResponse, error) {
	return request[InboxRemovedResponse](ctx, s.client, http.MethodDelete, draftPath(inboxId, draftId), nil, nil)
}

// Send sends the draft from the inbox address, files it in its conversation
// and removes the draft (needs a full-access key).
// POST /inboxes/:id/drafts/:draft_id/send
func (s *InboxDraftsService) Send(inboxId, draftId string) (*InboxSendResult, error) {
	return s.SendWithOptions(context.Background(), inboxId, draftId, nil)
}

// SendWithContext sends a draft. POST /inboxes/:id/drafts/:draft_id/send
func (s *InboxDraftsService) SendWithContext(ctx context.Context, inboxId, draftId string) (*InboxSendResult, error) {
	return s.SendWithOptions(ctx, inboxId, draftId, nil)
}

// SendWithOptions sends a draft with an Idempotency-Key, so a retried request
// never sends the message twice.
func (s *InboxDraftsService) SendWithOptions(ctx context.Context, inboxId, draftId string, opts *RequestOptions) (*InboxSendResult, error) {
	return request[InboxSendResult](ctx, s.client, http.MethodPost, draftPath(inboxId, draftId)+"/send", nil, opts)
}
