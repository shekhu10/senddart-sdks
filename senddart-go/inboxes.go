package senddart

import (
	"context"
	"encoding/json"
	"net/http"
)

// How mail reaches an inbox, reported by Inbox.Receiving.
const (
	// InboxReceivingForward is a platform address the owner forwards to.
	InboxReceivingForward = "forward"
	// InboxReceivingReady means the domain's MX record is verified.
	InboxReceivingReady = "ready"
	// InboxReceivingPending means receiving is on but the MX record is not
	// verified yet.
	InboxReceivingPending = "pending"
	// InboxReceivingOff means receiving was turned off on the domain after the
	// inbox was made.
	InboxReceivingOff = "off"
)

// Values for CreateInboxRequest.Receiving, consulted only when the domain can
// send but does not receive yet.
const (
	// InboxReceiveViaDomain turns receiving on for the domain (add the MX
	// record it then shows).
	InboxReceiveViaDomain = "domain"
	// InboxReceiveViaForward gives the inbox a platform address to forward to.
	InboxReceiveViaForward = "forward"
)

// Inbox view modes (Inbox.ViewMode, UpdateInboxRequest.ViewMode).
const (
	InboxViewList      = "list"
	InboxViewGrouped   = "grouped"
	InboxViewBoard     = "board"
	InboxViewSwimlanes = "swimlanes"
	InboxViewCards     = "cards"
)

// InboxLabelColors are the colours a label can have (default "gray").
var InboxLabelColors = []string{"gray", "red", "orange", "amber", "green", "teal", "blue", "violet", "pink"}

// InboxAgentActions are the actions an inbox agent may suggest (the same list
// every InboxAgent carries as AvailableActions).
var InboxAgentActions = []string{"draft_reply", "apply_label", "assign", "archive", "mark_spam", "forward"}

// Inbox is one shared address on a domain the workspace can send from.
type Inbox struct {
	// Object is "inbox".
	Object  string `json:"object"`
	Id      string `json:"id"`
	Address string `json:"address"`
	// Name is the display name; empty when unset.
	Name string `json:"name"`
	// FromName is the "reply as" name; empty when unset.
	FromName string `json:"from_name"`
	// ViewMode is one of the InboxView* constants.
	ViewMode string `json:"view_mode"`
	DomainId string `json:"domain_id"`
	Domain   string `json:"domain"`
	// Receiving is one of the InboxReceiving* constants.
	Receiving string `json:"receiving"`
	// ForwardAddress is the platform address to forward to when Receiving is
	// InboxReceivingForward; empty otherwise.
	ForwardAddress string `json:"forward_address"`
	// Unread counts unread conversations in the Inbox folder.
	Unread int `json:"unread"`
	// Drafts counts unsent drafts.
	Drafts         int    `json:"drafts"`
	LastReceivedAt string `json:"last_received_at"`
	CreatedAt      string `json:"created_at"`
	// DomainStatus is the status of the inbox's domain (e.g. "verified");
	// empty when the server reports none.
	DomainStatus string `json:"domain_status"`
}

// InboxImportResult answers Inboxes.Import.
type InboxImportResult struct {
	// Object is "inbox_import".
	Object  string `json:"object"`
	InboxId string `json:"inbox_id"`
	// Imported is how many messages this call filed into the inbox.
	Imported int `json:"imported"`
	// More is true while mail is left to import: call Import again.
	More bool `json:"more"`
}

// CreateInboxRequest is the payload for POST /inboxes. Give EmailAddress (its
// domain must be one of yours), or Local together with DomainId.
type CreateInboxRequest struct {
	// EmailAddress is the full address, e.g. "support@yourdomain.com".
	EmailAddress string `json:"email_address,omitempty"`
	// Local is the part before the @, used with DomainId.
	Local    string `json:"local,omitempty"`
	DomainId string `json:"domain_id,omitempty"`
	Name     string `json:"name,omitempty"`
	FromName string `json:"from_name,omitempty"`
	// Receiving is InboxReceiveViaDomain or InboxReceiveViaForward. Needed
	// only when the domain can send but does not receive yet; without it that
	// case is a 422 whose error Body carries code "receiving_choice_required".
	Receiving string `json:"receiving,omitempty"`
}

// ListInboxesRequest pages GET /inboxes. Nil returns every inbox.
type ListInboxesRequest struct {
	Limit  int
	After  string
	Before string
}

// UpdateInboxRequest is the payload for PATCH /inboxes/:id. Only the fields
// that are set are changed; an empty string is omitted, not cleared — to
// blank Name or FromName, set ClearName or ClearFromName.
type UpdateInboxRequest struct {
	Name     string `json:"name,omitempty"`
	FromName string `json:"from_name,omitempty"`
	// ViewMode is one of the InboxView* constants.
	ViewMode string `json:"view_mode,omitempty"`
	// ClearName and ClearFromName blank the field (it is sent as ""). Each
	// is ignored when its field carries a value.
	ClearName     bool `json:"-"`
	ClearFromName bool `json:"-"`
}

// MarshalJSON sends only what is set, and a text field flagged by its Clear
// field as "" so it can be blanked.
func (r UpdateInboxRequest) MarshalJSON() ([]byte, error) {
	body := map[string]any{}
	if r.Name != "" || r.ClearName {
		body["name"] = r.Name
	}
	if r.FromName != "" || r.ClearFromName {
		body["from_name"] = r.FromName
	}
	if r.ViewMode != "" {
		body["view_mode"] = r.ViewMode
	}
	return json.Marshal(body)
}

// InboxLabel is a name and a colour, per inbox, unique ignoring case.
type InboxLabel struct {
	// Object is "inbox_label".
	Object  string `json:"object"`
	Id      string `json:"id"`
	InboxId string `json:"inbox_id"`
	Name    string `json:"name"`
	// Color is one of InboxLabelColors.
	Color string `json:"color"`
	// Threads counts the conversations that carry the label.
	Threads int `json:"threads"`
}

// CreateInboxLabelRequest is the payload for POST /inboxes/:id/labels.
type CreateInboxLabelRequest struct {
	Name string `json:"name"`
	// Color is one of InboxLabelColors; the server defaults to "gray".
	Color string `json:"color,omitempty"`
}

// UpdateInboxLabelRequest is the payload for PATCH /inboxes/:id/labels/:label_id.
type UpdateInboxLabelRequest struct {
	Name  string `json:"name,omitempty"`
	Color string `json:"color,omitempty"`
}

// InboxRemovedResponse acknowledges deleting a label or a draft.
type InboxRemovedResponse struct {
	Object  string `json:"object"`
	Id      string `json:"id"`
	InboxId string `json:"inbox_id"`
	Deleted bool   `json:"deleted"`
}

// InboxAgentTone is the agent's tone as a point on a pad: Length 0 (concise)
// to 100 (expanded), Register 0 (professional) to 100 (casual).
//
// Both values are always sent, so read the current tone with Agent.Get
// before changing only one of them.
type InboxAgentTone struct {
	Length   int `json:"length"`
	Register int `json:"register"`
}

// InboxAgent is an inbox's AI agent settings. They are stored and shown only;
// nothing acts on them by itself.
type InboxAgent struct {
	// Object is "inbox_agent".
	Object       string `json:"object"`
	InboxId      string `json:"inbox_id"`
	Instructions string `json:"instructions"`
	// Actions are the InboxAgentActions the agent may suggest.
	Actions          []string       `json:"actions"`
	Tone             InboxAgentTone `json:"tone"`
	AvailableActions []string       `json:"available_actions"`
	// UpdatedAt is empty until the settings are first saved.
	UpdatedAt string `json:"updated_at"`
}

// UpdateInboxAgentRequest is the payload for PATCH /inboxes/:id/agent. Only
// what is set is changed; at least one field is required.
type UpdateInboxAgentRequest struct {
	// Instructions are at most 4,000 characters. An empty string is omitted.
	Instructions string
	// Actions replaces the allowed actions (see InboxAgentActions). Nil is
	// omitted; a non-nil empty slice clears them.
	Actions []string
	Tone    *InboxAgentTone
}

// MarshalJSON sends a non-nil empty Actions as [] so it can clear the list.
func (r UpdateInboxAgentRequest) MarshalJSON() ([]byte, error) {
	body := map[string]any{}
	if r.Instructions != "" {
		body["instructions"] = r.Instructions
	}
	if r.Actions != nil {
		body["actions"] = r.Actions
	}
	if r.Tone != nil {
		body["tone"] = r.Tone
	}
	return json.Marshal(body)
}

// InboxesService handles the /inboxes endpoints: shared inboxes, their labels,
// conversations (threads), drafts and AI agent settings.
type InboxesService struct {
	client *Client
	// Labels manages an inbox's labels.
	Labels *InboxLabelsService
	// Threads reads and files an inbox's conversations, and answers them.
	Threads *InboxThreadsService
	// Drafts manages an inbox's unsent messages.
	Drafts *InboxDraftsService
	// Agent reads and changes an inbox's AI agent settings.
	Agent *InboxAgentService
}

func newInboxesService(c *Client) *InboxesService {
	return &InboxesService{
		client:  c,
		Labels:  &InboxLabelsService{client: c},
		Threads: &InboxThreadsService{client: c},
		Drafts:  &InboxDraftsService{client: c},
		Agent:   &InboxAgentService{client: c},
	}
}

func inboxPath(id string) string { return "/inboxes/" + esc(id) }

func pagePath(base string, limit int, after, before string) string {
	return listPath(base, &ListParams{Limit: limit, After: after, Before: before})
}

// Create creates an inbox (201). POST /inboxes
func (s *InboxesService) Create(params *CreateInboxRequest) (*Inbox, error) {
	return s.CreateWithContext(context.Background(), params)
}

// CreateWithContext creates an inbox. POST /inboxes
func (s *InboxesService) CreateWithContext(ctx context.Context, params *CreateInboxRequest) (*Inbox, error) {
	return request[Inbox](ctx, s.client, http.MethodPost, "/inboxes", params, nil)
}

// List lists the workspace's inboxes, newest first; nil returns every inbox.
// GET /inboxes
func (s *InboxesService) List(params *ListInboxesRequest) (*ListResponse[Inbox], error) {
	return s.ListWithContext(context.Background(), params)
}

// ListWithContext lists inboxes. GET /inboxes
func (s *InboxesService) ListWithContext(ctx context.Context, params *ListInboxesRequest) (*ListResponse[Inbox], error) {
	path := "/inboxes"
	if params != nil {
		path = pagePath(path, params.Limit, params.After, params.Before)
	}
	return request[ListResponse[Inbox]](ctx, s.client, http.MethodGet, path, nil, nil)
}

// Get retrieves an inbox. GET /inboxes/:id
func (s *InboxesService) Get(id string) (*Inbox, error) {
	return s.GetWithContext(context.Background(), id)
}

// GetWithContext retrieves an inbox. GET /inboxes/:id
func (s *InboxesService) GetWithContext(ctx context.Context, id string) (*Inbox, error) {
	return request[Inbox](ctx, s.client, http.MethodGet, inboxPath(id), nil, nil)
}

// Update renames an inbox or changes its "reply as" name or view mode.
// PATCH /inboxes/:id
func (s *InboxesService) Update(id string, params *UpdateInboxRequest) (*Inbox, error) {
	return s.UpdateWithContext(context.Background(), id, params)
}

// UpdateWithContext updates an inbox. PATCH /inboxes/:id
func (s *InboxesService) UpdateWithContext(ctx context.Context, id string, params *UpdateInboxRequest) (*Inbox, error) {
	return request[Inbox](ctx, s.client, http.MethodPatch, inboxPath(id), params, nil)
}

// Import files mail sent to the inbox's address that is not in it yet —
// mail from before the inbox existed, and anything the live filing missed —
// into its conversations. Each call files what fits in a few seconds; call
// again while More is true. Safe to repeat: mail already in the inbox is
// skipped. POST /inboxes/:id/import
func (s *InboxesService) Import(id string) (*InboxImportResult, error) {
	return s.ImportWithContext(context.Background(), id)
}

// ImportWithContext files earlier mail into an inbox. POST /inboxes/:id/import
func (s *InboxesService) ImportWithContext(ctx context.Context, id string) (*InboxImportResult, error) {
	return request[InboxImportResult](ctx, s.client, http.MethodPost, inboxPath(id)+"/import", nil, nil)
}

// Remove deletes an inbox with its threads, labels and drafts; the messages
// themselves stay under Emails. DELETE /inboxes/:id
func (s *InboxesService) Remove(id string) (*RemovedResponse, error) {
	return s.RemoveWithContext(context.Background(), id)
}

// RemoveWithContext deletes an inbox. DELETE /inboxes/:id
func (s *InboxesService) RemoveWithContext(ctx context.Context, id string) (*RemovedResponse, error) {
	return request[RemovedResponse](ctx, s.client, http.MethodDelete, inboxPath(id), nil, nil)
}

// InboxLabelsService handles /inboxes/:id/labels — client.Inboxes.Labels.
type InboxLabelsService struct {
	client *Client
}

// Create creates a label (201). POST /inboxes/:id/labels
func (s *InboxLabelsService) Create(inboxId string, params *CreateInboxLabelRequest) (*InboxLabel, error) {
	return s.CreateWithContext(context.Background(), inboxId, params)
}

// CreateWithContext creates a label. POST /inboxes/:id/labels
func (s *InboxLabelsService) CreateWithContext(ctx context.Context, inboxId string, params *CreateInboxLabelRequest) (*InboxLabel, error) {
	return request[InboxLabel](ctx, s.client, http.MethodPost, inboxPath(inboxId)+"/labels", params, nil)
}

// List lists every label of the inbox with how many threads carry it.
// GET /inboxes/:id/labels
func (s *InboxLabelsService) List(inboxId string) (*ListResponse[InboxLabel], error) {
	return s.ListWithContext(context.Background(), inboxId)
}

// ListWithContext lists an inbox's labels. GET /inboxes/:id/labels
func (s *InboxLabelsService) ListWithContext(ctx context.Context, inboxId string) (*ListResponse[InboxLabel], error) {
	return request[ListResponse[InboxLabel]](ctx, s.client, http.MethodGet, inboxPath(inboxId)+"/labels", nil, nil)
}

// Update renames or recolours a label. PATCH /inboxes/:id/labels/:label_id
func (s *InboxLabelsService) Update(inboxId, labelId string, params *UpdateInboxLabelRequest) (*InboxLabel, error) {
	return s.UpdateWithContext(context.Background(), inboxId, labelId, params)
}

// UpdateWithContext updates a label. PATCH /inboxes/:id/labels/:label_id
func (s *InboxLabelsService) UpdateWithContext(ctx context.Context, inboxId, labelId string, params *UpdateInboxLabelRequest) (*InboxLabel, error) {
	return request[InboxLabel](ctx, s.client, http.MethodPatch, inboxPath(inboxId)+"/labels/"+esc(labelId), params, nil)
}

// Remove deletes a label; it comes off every thread, the threads stay.
// DELETE /inboxes/:id/labels/:label_id
func (s *InboxLabelsService) Remove(inboxId, labelId string) (*InboxRemovedResponse, error) {
	return s.RemoveWithContext(context.Background(), inboxId, labelId)
}

// RemoveWithContext deletes a label. DELETE /inboxes/:id/labels/:label_id
func (s *InboxLabelsService) RemoveWithContext(ctx context.Context, inboxId, labelId string) (*InboxRemovedResponse, error) {
	return request[InboxRemovedResponse](ctx, s.client, http.MethodDelete, inboxPath(inboxId)+"/labels/"+esc(labelId), nil, nil)
}

// InboxAgentService handles /inboxes/:id/agent — client.Inboxes.Agent.
type InboxAgentService struct {
	client *Client
}

// Get retrieves the inbox's AI agent settings (defaults until first saved).
// GET /inboxes/:id/agent
func (s *InboxAgentService) Get(inboxId string) (*InboxAgent, error) {
	return s.GetWithContext(context.Background(), inboxId)
}

// GetWithContext retrieves the agent settings. GET /inboxes/:id/agent
func (s *InboxAgentService) GetWithContext(ctx context.Context, inboxId string) (*InboxAgent, error) {
	return request[InboxAgent](ctx, s.client, http.MethodGet, inboxPath(inboxId)+"/agent", nil, nil)
}

// Update changes some of the agent settings. PATCH /inboxes/:id/agent
func (s *InboxAgentService) Update(inboxId string, params *UpdateInboxAgentRequest) (*InboxAgent, error) {
	return s.UpdateWithContext(context.Background(), inboxId, params)
}

// UpdateWithContext changes the agent settings. PATCH /inboxes/:id/agent
func (s *InboxAgentService) UpdateWithContext(ctx context.Context, inboxId string, params *UpdateInboxAgentRequest) (*InboxAgent, error) {
	return request[InboxAgent](ctx, s.client, http.MethodPatch, inboxPath(inboxId)+"/agent", params, nil)
}
