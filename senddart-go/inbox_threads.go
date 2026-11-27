package senddart

import (
	"context"
	"encoding/json"
	"net/http"
	"net/url"
	"strconv"
)

// Inbox folders (InboxThread.Folder, ListInboxThreadsRequest.Folder,
// UpdateInboxThreadRequest.Folder). InboxFolderSent can be listed but not
// filed into.
const (
	InboxFolderInbox   = "inbox"
	InboxFolderSent    = "sent"
	InboxFolderArchive = "archive"
	InboxFolderSpam    = "spam"
	InboxFolderTrash   = "trash"
)

// InboxParticipant is one person in a conversation.
type InboxParticipant struct {
	Address string `json:"a"`
	// Name is empty when unknown.
	Name string `json:"n"`
}

// InboxThreadLabel is a label as carried on a thread.
type InboxThreadLabel struct {
	Id    string `json:"id"`
	Name  string `json:"name"`
	Color string `json:"color"`
}

// InboxThread is one conversation of an inbox.
type InboxThread struct {
	// Object is "inbox_thread".
	Object       string             `json:"object"`
	Id           string             `json:"id"`
	InboxId      string             `json:"inbox_id"`
	Subject      string             `json:"subject"`
	Snippet      string             `json:"snippet"`
	Participants []InboxParticipant `json:"participants"`
	// Folder is one of the InboxFolder* constants (never "sent").
	Folder string `json:"folder"`
	Unread bool   `json:"unread"`
	// Assignee is a teammate's email address; empty when unassigned.
	Assignee string `json:"assignee"`
	// Messages counts the conversation's messages.
	Messages int `json:"messages"`
	// SentOnly is true when every message is one the inbox sent.
	SentOnly       bool               `json:"sent_only"`
	HasAttachments bool               `json:"has_attachments"`
	HasDraft       bool               `json:"has_draft"`
	Labels         []InboxThreadLabel `json:"labels"`
	// Column is the board column id; empty when none.
	Column        string `json:"column"`
	LastMessageAt string `json:"last_message_at"`
	// TrashedAt is when the thread went to Trash (kept 30 days).
	TrashedAt string `json:"trashed_at"`
}

// InboxThreadRemovedResponse answers Threads.Remove. A thread not in Trash
// moves there (Deleted false); one already in Trash is removed for good.
type InboxThreadRemovedResponse struct {
	Object  string `json:"object"`
	Id      string `json:"id"`
	InboxId string `json:"inbox_id"`
	Deleted bool   `json:"deleted"`
	// Folder is "trash".
	Folder string `json:"folder"`
}

// InboxEmailAttachment is one file of an inbox email.
type InboxEmailAttachment struct {
	Id          string `json:"id"`
	Filename    string `json:"filename"`
	ContentType string `json:"content_type"`
	Size        int    `json:"size"`
	// Url downloads a received file (relative to the API); empty for sent
	// mail, whose files are listed by name only.
	Url string `json:"url"`
}

// InboxEmail is one message of a conversation.
type InboxEmail struct {
	// Object is "inbox_email".
	Object   string `json:"object"`
	Id       string `json:"id"`
	InboxId  string `json:"inbox_id"`
	ThreadId string `json:"thread_id"`
	// Direction is "in" (received) or "out" (sent).
	Direction string `json:"direction"`
	// SourceId is the received-email or sent-email id, where Emails shows it.
	SourceId string `json:"source_id"`
	// Stored is false when the message was deleted from Emails or aged out.
	Stored    bool     `json:"stored"`
	From      string   `json:"from"`
	FromName  string   `json:"from_name"`
	ReplyTo   string   `json:"reply_to"`
	To        []string `json:"to"`
	Cc        []string `json:"cc"`
	Bcc       []string `json:"bcc"`
	Subject   string   `json:"subject"`
	Html      string   `json:"html"`
	Text      string   `json:"text"`
	MessageId string   `json:"message_id"`
	// Flagged is true when a received message failed the spam check.
	Flagged bool `json:"flagged"`
	// Status is the delivery state of a sent message; empty for received mail.
	Status      string                 `json:"status"`
	Error       string                 `json:"error"`
	Attachments []InboxEmailAttachment `json:"attachments"`
	CreatedAt   string                 `json:"created_at"`
}

// InboxSendResult answers a reply, forward or draft send.
type InboxSendResult struct {
	// Object is "email".
	Object   string `json:"object"`
	Id       string `json:"id"`
	InboxId  string `json:"inbox_id"`
	ThreadId string `json:"thread_id"`
	// Suppressed lists the recipients left out because they are on the
	// suppression list; empty when none were.
	Suppressed []string `json:"suppressed"`
	// SkippedAttachments names the original files a forward could not
	// attach; empty when every file went.
	SkippedAttachments []string `json:"skipped_attachments,omitempty"`
}

// ListInboxThreadsRequest filters GET /inboxes/:id/threads. Threads page
// forward only (After, the last thread id of the previous page).
type ListInboxThreadsRequest struct {
	Limit int
	After string
	// Folder is inbox (default), sent, archive, spam or trash.
	Folder string
	// Label is a label id.
	Label string
	// Query uses the dashboard's search syntax: from: to: label:
	// has:attachment is:unread after: before:.
	Query string
	// From and To are comma-separated addresses.
	From string
	To   string
	// StartDate and EndDate are YYYY-MM-DD; EndDate is exclusive.
	StartDate string
	EndDate   string
	Unread    *bool
}

// ListInboxThreadEmailsRequest pages GET /inboxes/:id/threads/:thread_id/emails.
// Messages come oldest first and page forward only: After is the Id of the
// last message of the previous page; keep calling while HasMore is true.
// Zero values are omitted (the API then answers up to 100 messages).
type ListInboxThreadEmailsRequest struct {
	// Limit is 1-100 (default 100).
	Limit int
	After string
}

// SearchInboxThreadsRequest filters GET /inboxes/:id/threads/search. A search
// looks across Inbox, Sent and Archive unless Folder is spam or trash.
type SearchInboxThreadsRequest ListInboxThreadsRequest

func (p *ListInboxThreadsRequest) path(base string) string {
	q := url.Values{}
	if p != nil {
		if p.Limit > 0 {
			q.Set("limit", strconv.Itoa(p.Limit))
		}
		set := func(k, v string) {
			if v != "" {
				q.Set(k, v)
			}
		}
		set("after", p.After)
		set("folder", p.Folder)
		set("label", p.Label)
		set("query", p.Query)
		set("from", p.From)
		set("to", p.To)
		set("start_date", p.StartDate)
		set("end_date", p.EndDate)
		if p.Unread != nil {
			q.Set("unread", strconv.FormatBool(*p.Unread))
		}
	}
	if enc := q.Encode(); enc != "" {
		return base + "?" + enc
	}
	return base
}

// UpdateInboxThreadRequest is the payload for PATCH /inboxes/:id/threads/:thread_id.
// Labels have their own calls (AddLabels, SetLabels, RemoveLabel).
type UpdateInboxThreadRequest struct {
	// Folder is inbox, archive, spam or trash.
	Folder string `json:"folder,omitempty"`
	// Read marks the conversation read (true) or unread (false).
	Read *bool `json:"read,omitempty"`
	// Assignee is a teammate's address: Set(addr) assigns, Clear[string]()
	// unassigns, nil leaves it.
	Assignee *Null[string] `json:"assignee,omitempty"`
}

// AddInboxThreadLabelsRequest adds labels (label ids) to a thread.
type AddInboxThreadLabelsRequest struct {
	Labels []string `json:"labels"`
}

// SetInboxThreadLabelsRequest makes these labels (label ids) the thread's
// only labels; an empty list clears them.
type SetInboxThreadLabelsRequest struct {
	Labels []string `json:"labels"`
}

// MarshalJSON sends a nil Labels as [] (clears every label).
func (r SetInboxThreadLabelsRequest) MarshalJSON() ([]byte, error) {
	labels := r.Labels
	if labels == nil {
		labels = []string{}
	}
	return json.Marshal(map[string]any{"labels": labels})
}

// ReplyInboxThreadEmailRequest answers one message of a thread. It goes to the
// sender (everyone with ReplyAll) unless To is given. Html, Text or
// Attachments is required.
type ReplyInboxThreadEmailRequest struct {
	To       []string `json:"to,omitempty"`
	Cc       []string `json:"cc,omitempty"`
	Bcc      []string `json:"bcc,omitempty"`
	Subject  string   `json:"subject,omitempty"`
	Html     string   `json:"html,omitempty"`
	Text     string   `json:"text,omitempty"`
	ReplyAll bool     `json:"reply_all,omitempty"`
	// Attachments take Content (base64) or Path, as on Emails.Send; at most 20.
	Attachments []Attachment `json:"attachments,omitempty"`
}

// ForwardInboxThreadEmailRequest forwards one message of a thread. To is
// required.
type ForwardInboxThreadEmailRequest struct {
	To          []string     `json:"to"`
	Cc          []string     `json:"cc,omitempty"`
	Bcc         []string     `json:"bcc,omitempty"`
	Subject     string       `json:"subject,omitempty"`
	Html        string       `json:"html,omitempty"`
	Text        string       `json:"text,omitempty"`
	Attachments []Attachment `json:"attachments,omitempty"`
}

// InboxThreadsService handles /inboxes/:id/threads — client.Inboxes.Threads.
type InboxThreadsService struct {
	client *Client
}

func threadPath(inboxId, threadId string) string {
	return inboxPath(inboxId) + "/threads/" + esc(threadId)
}

// List lists one page of conversations, most recently active first; params
// may be nil. GET /inboxes/:id/threads
func (s *InboxThreadsService) List(inboxId string, params *ListInboxThreadsRequest) (*ListResponse[InboxThread], error) {
	return s.ListWithContext(context.Background(), inboxId, params)
}

// ListWithContext lists conversations. GET /inboxes/:id/threads
func (s *InboxThreadsService) ListWithContext(ctx context.Context, inboxId string, params *ListInboxThreadsRequest) (*ListResponse[InboxThread], error) {
	return request[ListResponse[InboxThread]](ctx, s.client, http.MethodGet, params.path(inboxPath(inboxId)+"/threads"), nil, nil)
}

// Search searches conversations. GET /inboxes/:id/threads/search
func (s *InboxThreadsService) Search(inboxId string, params *SearchInboxThreadsRequest) (*ListResponse[InboxThread], error) {
	return s.SearchWithContext(context.Background(), inboxId, params)
}

// SearchWithContext searches conversations. GET /inboxes/:id/threads/search
func (s *InboxThreadsService) SearchWithContext(ctx context.Context, inboxId string, params *SearchInboxThreadsRequest) (*ListResponse[InboxThread], error) {
	path := (*ListInboxThreadsRequest)(params).path(inboxPath(inboxId) + "/threads/search")
	return request[ListResponse[InboxThread]](ctx, s.client, http.MethodGet, path, nil, nil)
}

// Get retrieves one conversation (its messages: ListEmails).
// GET /inboxes/:id/threads/:thread_id
func (s *InboxThreadsService) Get(inboxId, threadId string) (*InboxThread, error) {
	return s.GetWithContext(context.Background(), inboxId, threadId)
}

// GetWithContext retrieves one conversation. GET /inboxes/:id/threads/:thread_id
func (s *InboxThreadsService) GetWithContext(ctx context.Context, inboxId, threadId string) (*InboxThread, error) {
	return request[InboxThread](ctx, s.client, http.MethodGet, threadPath(inboxId, threadId), nil, nil)
}

// Update files a conversation, marks it read or unread, or (un)assigns it.
// PATCH /inboxes/:id/threads/:thread_id
func (s *InboxThreadsService) Update(inboxId, threadId string, params *UpdateInboxThreadRequest) (*InboxThread, error) {
	return s.UpdateWithContext(context.Background(), inboxId, threadId, params)
}

// UpdateWithContext updates a conversation. PATCH /inboxes/:id/threads/:thread_id
func (s *InboxThreadsService) UpdateWithContext(ctx context.Context, inboxId, threadId string, params *UpdateInboxThreadRequest) (*InboxThread, error) {
	return request[InboxThread](ctx, s.client, http.MethodPatch, threadPath(inboxId, threadId), params, nil)
}

// Remove moves a conversation to Trash; one already in Trash is removed for
// good. DELETE /inboxes/:id/threads/:thread_id
func (s *InboxThreadsService) Remove(inboxId, threadId string) (*InboxThreadRemovedResponse, error) {
	return s.RemoveWithContext(context.Background(), inboxId, threadId)
}

// RemoveWithContext trashes or deletes a conversation.
// DELETE /inboxes/:id/threads/:thread_id
func (s *InboxThreadsService) RemoveWithContext(ctx context.Context, inboxId, threadId string) (*InboxThreadRemovedResponse, error) {
	return request[InboxThreadRemovedResponse](ctx, s.client, http.MethodDelete, threadPath(inboxId, threadId), nil, nil)
}

// AddLabels adds labels to a conversation. POST /inboxes/:id/threads/:thread_id/labels
func (s *InboxThreadsService) AddLabels(inboxId, threadId string, params *AddInboxThreadLabelsRequest) (*InboxThread, error) {
	return s.AddLabelsWithContext(context.Background(), inboxId, threadId, params)
}

// AddLabelsWithContext adds labels to a conversation.
func (s *InboxThreadsService) AddLabelsWithContext(ctx context.Context, inboxId, threadId string, params *AddInboxThreadLabelsRequest) (*InboxThread, error) {
	return request[InboxThread](ctx, s.client, http.MethodPost, threadPath(inboxId, threadId)+"/labels", params, nil)
}

// SetLabels replaces a conversation's labels. PUT /inboxes/:id/threads/:thread_id/labels
func (s *InboxThreadsService) SetLabels(inboxId, threadId string, params *SetInboxThreadLabelsRequest) (*InboxThread, error) {
	return s.SetLabelsWithContext(context.Background(), inboxId, threadId, params)
}

// SetLabelsWithContext replaces a conversation's labels.
func (s *InboxThreadsService) SetLabelsWithContext(ctx context.Context, inboxId, threadId string, params *SetInboxThreadLabelsRequest) (*InboxThread, error) {
	if params == nil {
		params = &SetInboxThreadLabelsRequest{}
	}
	return request[InboxThread](ctx, s.client, http.MethodPut, threadPath(inboxId, threadId)+"/labels", params, nil)
}

// RemoveLabel takes one label off a conversation.
// DELETE /inboxes/:id/threads/:thread_id/labels/:label_id
func (s *InboxThreadsService) RemoveLabel(inboxId, threadId, labelId string) (*InboxThread, error) {
	return s.RemoveLabelWithContext(context.Background(), inboxId, threadId, labelId)
}

// RemoveLabelWithContext takes one label off a conversation.
func (s *InboxThreadsService) RemoveLabelWithContext(ctx context.Context, inboxId, threadId, labelId string) (*InboxThread, error) {
	return request[InboxThread](ctx, s.client, http.MethodDelete, threadPath(inboxId, threadId)+"/labels/"+esc(labelId), nil, nil)
}

// ListEmails lists the first page (up to 100) of a conversation's messages,
// oldest first; HasMore says more follow (ListEmailsWithParams pages on).
// GET /inboxes/:id/threads/:thread_id/emails
func (s *InboxThreadsService) ListEmails(inboxId, threadId string) (*ListResponse[InboxEmail], error) {
	return s.ListEmailsWithContext(context.Background(), inboxId, threadId)
}

// ListEmailsWithContext lists a conversation's messages.
func (s *InboxThreadsService) ListEmailsWithContext(ctx context.Context, inboxId, threadId string) (*ListResponse[InboxEmail], error) {
	return s.ListEmailsWithParams(ctx, inboxId, threadId, nil)
}

// ListEmailsWithParams lists one page of a conversation's messages, oldest
// first; params may be nil. While HasMore is true, call again with After set
// to the last message's Id. GET /inboxes/:id/threads/:thread_id/emails
func (s *InboxThreadsService) ListEmailsWithParams(ctx context.Context, inboxId, threadId string, params *ListInboxThreadEmailsRequest) (*ListResponse[InboxEmail], error) {
	path := threadPath(inboxId, threadId) + "/emails"
	if params != nil {
		path = listPath(path, &ListParams{Limit: params.Limit, After: params.After})
	}
	return request[ListResponse[InboxEmail]](ctx, s.client, http.MethodGet, path, nil, nil)
}

// GetEmail retrieves one message of a conversation.
// GET /inboxes/:id/threads/:thread_id/emails/:email_id
func (s *InboxThreadsService) GetEmail(inboxId, threadId, emailId string) (*InboxEmail, error) {
	return s.GetEmailWithContext(context.Background(), inboxId, threadId, emailId)
}

// GetEmailWithContext retrieves one message of a conversation.
func (s *InboxThreadsService) GetEmailWithContext(ctx context.Context, inboxId, threadId, emailId string) (*InboxEmail, error) {
	return request[InboxEmail](ctx, s.client, http.MethodGet, threadPath(inboxId, threadId)+"/emails/"+esc(emailId), nil, nil)
}

// Reply answers a message from the inbox address (needs a full-access key).
// POST /inboxes/:id/threads/:thread_id/emails/:email_id/reply
func (s *InboxThreadsService) Reply(inboxId, threadId, emailId string, params *ReplyInboxThreadEmailRequest) (*InboxSendResult, error) {
	return s.ReplyWithOptions(context.Background(), inboxId, threadId, emailId, params, nil)
}

// ReplyWithContext answers a message.
func (s *InboxThreadsService) ReplyWithContext(ctx context.Context, inboxId, threadId, emailId string, params *ReplyInboxThreadEmailRequest) (*InboxSendResult, error) {
	return s.ReplyWithOptions(ctx, inboxId, threadId, emailId, params, nil)
}

// ReplyWithOptions answers a message with an Idempotency-Key: a retry with the
// same key and body returns the first answer and sends nothing.
func (s *InboxThreadsService) ReplyWithOptions(ctx context.Context, inboxId, threadId, emailId string, params *ReplyInboxThreadEmailRequest, opts *RequestOptions) (*InboxSendResult, error) {
	return request[InboxSendResult](ctx, s.client, http.MethodPost, threadPath(inboxId, threadId)+"/emails/"+esc(emailId)+"/reply", params, opts)
}

// Forward forwards a message from the inbox address (needs a full-access key).
// POST /inboxes/:id/threads/:thread_id/emails/:email_id/forward
func (s *InboxThreadsService) Forward(inboxId, threadId, emailId string, params *ForwardInboxThreadEmailRequest) (*InboxSendResult, error) {
	return s.ForwardWithOptions(context.Background(), inboxId, threadId, emailId, params, nil)
}

// ForwardWithContext forwards a message.
func (s *InboxThreadsService) ForwardWithContext(ctx context.Context, inboxId, threadId, emailId string, params *ForwardInboxThreadEmailRequest) (*InboxSendResult, error) {
	return s.ForwardWithOptions(ctx, inboxId, threadId, emailId, params, nil)
}

// ForwardWithOptions forwards a message with an Idempotency-Key.
func (s *InboxThreadsService) ForwardWithOptions(ctx context.Context, inboxId, threadId, emailId string, params *ForwardInboxThreadEmailRequest, opts *RequestOptions) (*InboxSendResult, error) {
	return request[InboxSendResult](ctx, s.client, http.MethodPost, threadPath(inboxId, threadId)+"/emails/"+esc(emailId)+"/forward", params, opts)
}
